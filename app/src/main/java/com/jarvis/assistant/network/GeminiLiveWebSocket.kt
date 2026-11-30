package com.jarvis.assistant.network

import android.util.Base64
import android.util.Log
import com.jarvis.assistant.data.model.*
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Gemini Live (BidiGenerateContent) client with server `goAway` handling and session resumption.
 *
 * Lifecycle rules enforced here:
 *  - At most one socket is current ([generations]); callbacks of any other socket are ignored.
 *  - At most one reconnect/handover owns the connection at a time ([reconnectGate]).
 *  - A new socket is only opened after the old one has closed (or been cancelled), never alongside it.
 *  - [disconnect] is the only intentional end; it also discards the stored resumption handle.
 */
class GeminiLiveWebSocket(
    private val apiKey: String,
    private val model: String,
    private val voiceName: String,
    private val systemPrompt: String,
    private val listener: Listener,
    private val resumptionStore: SessionResumptionStore = SessionResumptionStore(MemoryResumptionStorage()),
    /** Stable description of what defines this session (persona, names). When set it replaces the prompt hash. */
    private val resumptionScope: String? = null
) {
    interface Listener {
        fun onConnectionStateChanged(status: String)
        fun onAudioDataReceived(pcmData: ByteArray)
        fun onAssistantTextReceived(textChunk: String)
        fun onUserTextReceived(textChunk: String)
        fun onInterrupted()
        fun onTurnCompleted()
        fun onError(message: String, isFatal: Boolean = false, errorCode: String? = null)
        fun onToolCall(callId: String, name: String, args: JSONObject)

        /** The server announced it will end this connection. [timeLeftMs] is null if no deadline was given. */
        fun onSessionEnding(timeLeftMs: Long?) {}

        /**
         * The session ended while these tool calls had not been answered. Their responses will be dropped
         * (the new session does not know these ids), so work that has not started should not be started.
         */
        fun onToolCallsAbandoned(callIds: List<String>) {}
    }

    companion object {
        private const val TAG = "GeminiLiveWebSocket"
        // Shared OkHttpClient across all sessions — reuses connection pool, DNS cache, and TLS sessions
        private val sharedClient = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .pingInterval(60, TimeUnit.SECONDS)
            .build()
    }

    private val client = sharedClient

    private var activeModel: String = when (model) {
        GeminiConstants.MODEL_3_8_LIVE -> GeminiConstants.MODEL_3_8_LIVE
        GeminiConstants.MODEL_3_1_FLASH_AGENT -> GeminiConstants.MODEL_3_1_FLASH
        else -> if (model.isNotBlank() && !model.contains("2.5")) model else GeminiConstants.DEFAULT_MODEL
    }

    private val lock = Any()
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }

    @Volatile private var webSocket: WebSocket? = null
    private val isConnected = AtomicBoolean(false)
    /** True only while audio/video/text may be sent. Cleared as soon as a handover starts closing the socket. */
    private val isSetupComplete = AtomicBoolean(false)
    /** True once the current socket has reached setupComplete (or first content). Not cleared by a handover. */
    private val setupCompletedOnConnection = AtomicBoolean(false)
    private val isManuallyStopped = AtomicBoolean(false)
    private val lifecycleActive = AtomicBoolean(false)
    /** Set while the current socket is being closed on purpose so the next one can take over. */
    private val handoverClosing = AtomicBoolean(false)
    private var coroutineScope: CoroutineScope? = null

    private val generations = SocketGenerations()
    private val reconnectGate = ReconnectGate()
    private val handover = SessionHandover(nowMs)
    private val lifecycleEpoch = AtomicInteger(0)
    private val reconnectAttempts = AtomicInteger(0)

    @Volatile private var handleSentOnConnection = false
    @Volatile private var resumptionSupported = true

    private var sessionRenewalJob: Job? = null
    private var reconnectJob: Job? = null
    private var handoverJob: Job? = null
    private var closeWaitJob: Job? = null
    var promptProvider: (() -> String)? = null

    /** True if the most recent setup asked the server to resume a stored session. Not proof it was resumed. */
    @Volatile var lastSetupRequestedResume: Boolean = false
        private set

    fun isSessionReady(): Boolean = isConnected.get() && isSetupComplete.get()

    private fun currentFingerprint(): String =
        if (resumptionScope.isNullOrBlank()) SessionResumptionStore.fingerprint(activeModel, voiceName, systemPrompt)
        else SessionResumptionStore.fingerprintForScope(activeModel, voiceName, resumptionScope)

    fun connect(scope: CoroutineScope) {
        if (!lifecycleActive.compareAndSet(false, true)) {
            Log.w(TAG, "connect() ignored: this client already has an active session lifecycle")
            return
        }
        coroutineScope = scope
        isManuallyStopped.set(false)
        lifecycleEpoch.incrementAndGet()
        reconnectAttempts.set(0)
        if (!reconnectGate.tryAcquire()) {
            Log.w(TAG, "connect() ignored: a connection attempt is already in flight")
            return
        }
        initiateConnection()
    }

    /** Terminal failure: nothing will reconnect, and a later connect() may start again. */
    private fun endLifecycle() {
        reconnectGate.release()
        lifecycleActive.set(false)
    }

    /**
     * Opens exactly one socket. The caller must hold [reconnectGate]; it is released when the session
     * reaches LIVE or the attempt ends.
     */
    private fun initiateConnection() {
        if (isManuallyStopped.get()) {
            reconnectGate.release()
            return
        }
        if (apiKey.isBlank()) {
            Log.e(TAG, "Gemini API Key is empty. Aborting connection.")
            listener.onError("Gemini API Key is missing. Please configure it in Settings.", isFatal = true, errorCode = "API_KEY_MISSING")
            listener.onConnectionStateChanged("OFFLINE")
            endLifecycle()
            return
        }

        val (generation, resumeHandle) = synchronized(lock) {
            val gen = generations.next()
            val handle = if (resumptionSupported) resumptionStore.validHandle(currentFingerprint()) else null
            handleSentOnConnection = handle != null
            lastSetupRequestedResume = handle != null
            setupCompletedOnConnection.set(false)
            isSetupComplete.set(false)
            handoverClosing.set(false)
            handover.endSession()
            Pair(gen, handle)
        }

        listener.onConnectionStateChanged(if (resumeHandle != null) "RESUMING..." else "CONNECTING...")

        try {
            val url = "${GeminiConstants.WS_BASE_URL}?key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .build()

            val newSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (!generations.isCurrent(generation)) {
                        Log.d(TAG, "Stale socket opened (gen=$generation); closing it")
                        try { webSocket.close(1000, "Stale session") } catch (_: Exception) {}
                        return
                    }
                    Log.d(TAG, "WebSocket connected to Gemini Live. Sending BidiSetup...")
                    isConnected.set(true)
                    isSetupComplete.set(false)
                    listener.onConnectionStateChanged("CONFIGURING...")
                    // Send setup message FIRST before enabling audio streaming
                    sendSetupMessage(webSocket, resumeHandle)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (!generations.isCurrent(generation)) return
                    handleIncomingMessage(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (!generations.isCurrent(generation)) return
                    handleIncomingMessage(bytes.utf8())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    Log.d(TAG, "WebSocket closing: $code / $reason")
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    Log.d(TAG, "WebSocket closed: $code / $reason (gen=$generation)")
                    handleSocketEnded(generation, code, reason, null, 0, null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val code = response?.code ?: 0
                    val responseBody = try { response?.body?.string() } catch (_: Exception) { null }
                    Log.e(TAG, "WebSocket failure (gen=$generation): code=$code, errorMsg=${t.message}, body=$responseBody", t)
                    handleSocketEnded(generation, 0, "", t, code, responseBody)
                }
            })

            synchronized(lock) {
                if (generations.isCurrent(generation)) {
                    webSocket = newSocket
                } else {
                    // disconnect() ran while the socket was being created.
                    newSocket.cancel()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error initiating WebSocket connection: ${e.message}", e)
            listener.onError("Connection failed: ${e.message}", isFatal = true, errorCode = "CONNECTION_FAILED")
            listener.onConnectionStateChanged("OFFLINE")
            endLifecycle()
        }
    }

    /**
     * Single entry point for onClosed/onFailure of the socket with [generation]. Only the first end event
     * of the current socket is processed; stale sockets and duplicate events are ignored.
     */
    private fun handleSocketEnded(
        generation: Int,
        closeCode: Int,
        closeReason: String,
        failure: Throwable?,
        httpCode: Int,
        responseBody: String?
    ) {
        if (!generations.claimEnd(generation)) {
            Log.d(TAG, "Ignoring end event for stale/duplicate socket (gen=$generation)")
            return
        }
        val setupDone = setupCompletedOnConnection.get()
        isConnected.set(false)
        isSetupComplete.set(false)
        stopTimers()
        val end = handover.endSession()
        if (end.abandonedCalls.isNotEmpty()) {
            Log.w(TAG, "Session ended with ${end.abandonedCalls.size} unanswered tool call(s); their responses will be dropped")
            listener.onToolCallsAbandoned(end.abandonedCalls)
        }

        // Intentional close for a handover: the old socket is gone, so the replacement may open now.
        if (handoverClosing.compareAndSet(true, false)) {
            closeWaitJob?.cancel()
            Log.i(TAG, "Old session closed; opening the replacement (gate stays held)")
            if (isManuallyStopped.get()) reconnectGate.release() else initiateConnection()
            return
        }

        // This attempt is over; allow exactly one new attempt to be scheduled below.
        reconnectGate.release()

        val reason = closeReasonOrMessage(closeReason, failure)
        val isApiKeyError = if (failure == null) {
            reason.contains("API_KEY_INVALID", ignoreCase = true) ||
                reason.contains("API key not valid", ignoreCase = true) ||
                reason.contains("API key", ignoreCase = true) ||
                reason.contains("key invalid", ignoreCase = true)
        } else {
            httpCode == 400 || httpCode == 401 || httpCode == 403 ||
                reason.contains("400") || reason.contains("403") || reason.contains("401") ||
                reason.contains("API_KEY_INVALID", ignoreCase = true) ||
                reason.contains("API key not valid", ignoreCase = true) ||
                (responseBody?.contains("API_KEY_INVALID", ignoreCase = true) == true) ||
                (responseBody?.contains("API key not valid", ignoreCase = true) == true)
        }
        val isQuotaError = if (failure == null) {
            reason.contains("RESOURCE_EXHAUSTED", ignoreCase = true) || reason.contains("quota", ignoreCase = true)
        } else {
            httpCode == 429 || reason.contains("429") ||
                reason.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                reason.contains("quota", ignoreCase = true) ||
                (responseBody?.contains("RESOURCE_EXHAUSTED", ignoreCase = true) == true)
        }

        if (isApiKeyError) {
            Log.e(TAG, "Fatal: Invalid API Key (code=$closeCode, http=$httpCode, reason=$reason)")
            listener.onError("Invalid API Key: Google rejected the key. Please verify your Gemini API key in Settings.", isFatal = true, errorCode = "API_KEY_INVALID")
            listener.onConnectionStateChanged("ERROR • INVALID KEY")
            endLifecycle()
            return
        }

        if (isQuotaError) {
            Log.w(TAG, "Quota / rate limit hit (code=$closeCode, http=$httpCode, reason=$reason). Retrying in cooldown...")
            listener.onConnectionStateChanged("COOLDOWN • RETRYING")
            scheduleReconnect(end.goAwayReceived)
            return
        }

        if (isManuallyStopped.get()) {
            listener.onConnectionStateChanged("OFFLINE")
            return
        }

        // A close before setupComplete may mean the stored handle (or the resumption field) was rejected.
        // Only real close frames count; a network failure says nothing about the handle.
        if (failure == null) {
            when (ResumptionFailurePolicy.classify(handleSentOnConnection, setupDone, closeCode, reason)) {
                ResumptionFailure.DROP_HANDLE_RETRY_FRESH -> {
                    Log.w(TAG, "Setup with a resumption handle did not complete (code=$closeCode); discarding the handle and starting a fresh session")
                    resumptionStore.invalidate()
                    handleSentOnConnection = false
                    listener.onConnectionStateChanged("RECONNECTING...")
                    scheduleReconnect(goAwayExpected = true)
                    return
                }
                ResumptionFailure.UNSUPPORTED_RETRY_WITHOUT -> {
                    Log.w(TAG, "Server rejected session resumption for model $activeModel (code=$closeCode); continuing without it")
                    resumptionSupported = false
                    resumptionStore.invalidate()
                    listener.onConnectionStateChanged("RECONNECTING...")
                    scheduleReconnect(goAwayExpected = true)
                    return
                }
                ResumptionFailure.UNRELATED -> Unit
            }
        }

        if (failure == null && closeCode == 1008) {
            val isModelError = reason.contains("BidiGenerateContent", ignoreCase = true) ||
                               reason.contains("not found", ignoreCase = true) ||
                               reason.contains("not supported", ignoreCase = true)
            if (isModelError && activeModel != GeminiConstants.MODEL_3_8_LIVE) {
                Log.w(TAG, "Model $activeModel rejected by Gemini ($reason). Auto-falling back to ${GeminiConstants.MODEL_3_8_LIVE}")
                activeModel = GeminiConstants.MODEL_3_8_LIVE
                listener.onConnectionStateChanged("RECONNECTING...")
                scheduleReconnect()
                return
            }
            listener.onError("Gemini setup was rejected: $reason", isFatal = true, errorCode = "SETUP_REJECTED")
            listener.onConnectionStateChanged("OFFLINE")
            endLifecycle()
            return
        }

        if (failure != null) {
            listener.onError("Connection lost: ${failure.message ?: "WebSocket connection failure"}. Retrying...", isFatal = false, errorCode = "CONNECTION_ERROR")
        } else {
            listener.onConnectionStateChanged("RECONNECTING...")
        }
        scheduleReconnect(end.goAwayReceived)
    }

    private fun closeReasonOrMessage(closeReason: String, failure: Throwable?): String =
        if (failure != null) (failure.message ?: "WebSocket connection failure") else closeReason

    private fun markLive() {
        if (!setupCompletedOnConnection.compareAndSet(false, true)) return
        isSetupComplete.set(true)
        reconnectAttempts.set(0) // healthy session: next drop starts from the short delay again
        reconnectGate.release()
        listener.onConnectionStateChanged("LIVE")
        startSessionRenewal()
        // A goAway that arrived while we were still configuring is evaluated now that we can act on it.
        if (handover.isActive()) onHandoverDecision(handover.evaluate())
    }

    private fun handleResumptionUpdate(update: ResumptionUpdate) {
        val stored = resumptionStore.accept(update, currentFingerprint())
        // The handle itself is never logged.
        Log.d(TAG, "sessionResumptionUpdate: resumable=${update.resumable}, hasHandle=${update.newHandle != null}, stored=$stored")
    }

    private fun handleGoAway(info: GoAwayInfo) {
        Log.w(TAG, "goAway received: timeLeftMs=${info.timeLeftMs}")
        listener.onSessionEnding(info.timeLeftMs)
        onHandoverDecision(handover.onGoAway(info.timeLeftMs))
    }

    private fun onTurnEndedForHandover() {
        val decision = handover.onTurnEnded()
        if (decision.action != SessionHandover.Action.NONE) onHandoverDecision(decision)
    }

    /** Registers the calls, then hands them to the listener, unless this socket is already being replaced. */
    private fun dispatchFunctionCalls(functionCalls: JSONArray?) {
        if (functionCalls == null) return
        for (i in 0 until functionCalls.length()) {
            val call = functionCalls.getJSONObject(i)
            val name = call.optString("name", "")
            val id = call.optString("id", "")
            val args = call.optJSONObject("args") ?: JSONObject()
            if (name.isEmpty()) continue
            if (handoverClosing.get()) {
                Log.w(TAG, "Ignoring toolCall $name (id=$id): this session is being replaced")
                continue
            }
            Log.i(TAG, "Gemini invoked toolCall: $name (id=$id)")
            handover.onToolCall(id)
            listener.onToolCall(id, name, args)
        }
    }

    // ------------------------------------------------------------------ handover

    private fun onHandoverDecision(decision: SessionHandover.Decision) {
        when (decision.action) {
            SessionHandover.Action.NONE -> Unit
            SessionHandover.Action.WAIT -> scheduleHandoverCheck(decision.waitMs)
            SessionHandover.Action.SWITCH_NOW -> performHandover()
        }
    }

    private fun scheduleHandoverCheck(waitMs: Long) {
        val epoch = lifecycleEpoch.get()
        val generation = generations.current()
        synchronized(lock) {
            handoverJob?.cancel()
            handoverJob = coroutineScope?.launch(Dispatchers.IO) {
                delay(waitMs)
                if (epoch == lifecycleEpoch.get() && generations.isCurrent(generation) && !isManuallyStopped.get()) {
                    onHandoverDecision(handover.evaluate())
                }
            }
        }
    }

    /**
     * Stops sending, abandons unanswered tool calls, closes the current socket, and lets
     * [handleSocketEnded] open the replacement once the close has completed. Idempotent.
     */
    private fun performHandover() {
        val generation = generations.current()
        var old: WebSocket? = null
        synchronized(lock) {
            if (isManuallyStopped.get() || !isConnected.get() || !setupCompletedOnConnection.get()) return
            if (!handoverClosing.compareAndSet(false, true)) return
            if (!reconnectGate.tryAcquire()) {
                handoverClosing.set(false)
                Log.d(TAG, "Handover skipped: another reconnect already owns the connection")
                return
            }
            old = webSocket
            isSetupComplete.set(false) // no more audio, video, or text on the old session
            sessionRenewalJob?.cancel()
            sessionRenewalJob = null
            handoverJob?.cancel()
            handoverJob = null
        }

        val end = handover.endSession()
        Log.i(TAG, "Handing over to a new session (abandoning ${end.abandonedCalls.size} unanswered tool call(s))")
        listener.onConnectionStateChanged("RECONNECTING...")
        if (end.abandonedCalls.isNotEmpty()) listener.onToolCallsAbandoned(end.abandonedCalls)

        val socket = old
        try {
            socket?.close(1000, "Client handover")
        } catch (e: Exception) {
            Log.e(TAG, "Error closing socket for handover: ${e.message}")
        }
        val epoch = lifecycleEpoch.get()
        synchronized(lock) {
            closeWaitJob?.cancel()
            closeWaitJob = coroutineScope?.launch(Dispatchers.IO) {
                delay(ReconnectPolicy.CLOSE_WAIT_MS)
                if (epoch == lifecycleEpoch.get() && generations.isCurrent(generation) && handoverClosing.get()) {
                    Log.w(TAG, "Old socket did not finish closing in time; cancelling it")
                    socket?.cancel() // delivers onFailure, which continues the handover
                }
            }
        }
    }

    private fun sendSetupMessage(ws: WebSocket, resumeHandle: String?) {
        val effectivePrompt = systemPrompt
        val setup = JSONObject().apply {
            put("setup", JSONObject().apply {
                put("model", activeModel)
                if (resumptionSupported) {
                    // Enables session resumption; a non-null handle asks the server to resume that session.
                    put(LiveProtocol.KEY_SETUP_RESUMPTION, LiveProtocol.sessionResumptionConfig(resumeHandle))
                }
                put("system_instruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", effectivePrompt)))
                })
                put("generation_config", JSONObject().apply {
                    put("response_modalities", JSONArray().put("AUDIO"))
                    put("speech_config", JSONObject().apply {
                        put("voice_config", JSONObject().apply {
                            put("prebuilt_voice_config", JSONObject().apply {
                                put("voice_name", voiceName)
                            })
                        })
                    })
                    put("temperature", 0.6)
                    // Gemini 2.5 Flash native audio has thinking enabled by default (budget=2048),
                    // which causes a 2-3 second delay before generating speech.
                    // Setting thinking_budget to 0 disables chain-of-thought, yielding instant (<1s) conversational response.
                    if (activeModel.contains("2.5")) {
                        put("thinking_config", JSONObject().apply {
                            put("thinking_budget", 0)
                        })
                    }
                })
                put("tools", JSONArray().put(JSONObject().apply {
                    put("functionDeclarations", JSONArray().apply {
                        // Allowlisted registry tools (web search, research, site builder, Facebook share)
                        com.jarvis.assistant.tools.ToolCatalog.declarations().forEach { put(it) }

                        // 1. open_app
                        put(JSONObject().apply {
                            put("name", "open_app")
                            put("description", "Opens an app installed on the user's phone, e.g. YouTube, WhatsApp, Camera, Settings, Facebook (supports English and Bengali names like ফেসবুক, ইউটিউব, হোয়াটসঅ্যাপ, ইত্যাদি). If multiple instances exist, app_number specifies 1 or 2.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("app_name", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The name of the app to open (e.g. \"YouTube\", \"WhatsApp\", \"Instagram\", \"ফেসবুক\").")
                                    })
                                    put("app_number", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Optional 1-based index (1 or 2) when opening a dual/cloned app instance.")
                                    })
                                })
                                put("required", JSONArray().put("app_name"))
                            })
                        })

                        // 1b. uninstall_app
                        put(JSONObject().apply {
                            put("name", "uninstall_app")
                            put("description", "Prompts the user to uninstall an application from their phone (e.g. \"uninstall Facebook\", \"ফেসবুক আনইন্সটল করো\", \"আন ইস্টল করো\", \"ডিলিট করো\").")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("app_name", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The name of the app to uninstall (e.g. \"Facebook\", \"WhatsApp\", \"ফেসবুক\", \"ইউটিউব\").")
                                    })
                                })
                                put("required", JSONArray().put("app_name"))
                            })
                        })

                        // 2. open_website
                        put(JSONObject().apply {
                            put("name", "open_website")
                            put("description", "Opens one or more websites/URLs in Google Chrome in separate tabs. Use whenever the user asks to open a website, visit a URL, or open multiple websites/URLs in different tabs (e.g. \"open github.com and names21st.dev in different tabs\", \"open website google.com\", \"open vercel.com\").")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("urls", JSONObject().apply {
                                        put("type", "ARRAY")
                                        put("description", "Array of website URLs or domain names to open, each in its own tab (e.g. [\"github.com\", \"names21st.dev\"]).")
                                        put("items", JSONObject().apply { put("type", "STRING") })
                                    })
                                    put("query", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Optional string containing the website URL(s) or query.")
                                    })
                                })
                            })
                        })

                        // 3. search_in_chrome
                        put(JSONObject().apply {
                            put("name", "search_in_chrome")
                            put("description", "Opens Google Chrome and searches for a topic/question, or opens a website URL in a tab (e.g. \"search xyz in Chrome\", \"google xyz\").")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("query", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Query or topic to search in Google Chrome, or website URL.")
                                    })
                                })
                                put("required", JSONArray().put("query"))
                            })
                        })

                        // 4. search_and_play_youtube
                        put(JSONObject().apply {
                            put("name", "search_and_play_youtube")
                            put("description", "Searches YouTube and IMMEDIATELY OPENS AND PLAYS the requested video or song. Use whenever the user directly commands you to PLAY a video or song (e.g. \"play Tum Hi Ho\", \"play Believer on YouTube\", \"play XYZ song or youtube\", \"YouTube pe Arijit Singh chalao\", \"Jarvis video play karo\"). CRITICAL RULE: If the user says 'play', ALWAYS use search_and_play_youtube, NEVER use search_youtube. STRICT PROHIBITION: NEVER use this tool when the user is casually conversing or humming without an explicit play command.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("query", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "What video/song to search for and immediately play, e.g. \"Tum Hi Ho Arijit Singh\".")
                                    })
                                })
                                put("required", JSONArray().put("query"))
                            })
                        })

                        // 5. search_youtube
                        put(JSONObject().apply {
                            put("name", "search_youtube")
                            put("description", "Opens YouTube and searches for a topic/query, displaying the SEARCH RESULTS SCREEN ONLY WITHOUT auto-playing or tapping any video. Use ONLY when the user explicitly asks to SEARCH on YouTube without asking to play (e.g. \"search this on YouTube\", \"YouTube pe search karo xyz\", \"search Python tutorial on YouTube\"). NEVER use this tool when the user says to play a video or song.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("query", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The query/topic to search on YouTube, e.g. \"Python tutorial\", \"latest news\".")
                                    })
                                })
                                put("required", JSONArray().put("query"))
                            })
                        })

                        // 6. youtube_accessibility_action
                        put(JSONObject().apply {
                            put("name", "youtube_accessibility_action")
                            put("description", "Performs an in-app YouTube action using accessibility: skipping an ad ('skip_ad'), liking the video ('like'), subscribing to the channel ('subscribe'), opening the channel ('open_channel'), or toggling fullscreen ('fullscreen').")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("action", JSONObject().apply {
                                        put("type", "STRING")
                                        put("enum", JSONArray().apply {
                                            put("skip_ad"); put("like"); put("subscribe"); put("open_channel"); put("fullscreen"); put("click_first")
                                        })
                                    })
                                })
                                put("required", JSONArray().put("action"))
                            })
                        })

                        // 7. media_playback_control
                        put(JSONObject().apply {
                            put("name", "media_playback_control")
                            put("description", "Controls whatever video/audio is currently playing (e.g. YouTube): play, pause, next, previous, stop.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("action", JSONObject().apply {
                                        put("type", "STRING")
                                        put("enum", JSONArray().apply {
                                            put("play"); put("pause"); put("next"); put("previous"); put("stop")
                                        })
                                    })
                                })
                                put("required", JSONArray().put("action"))
                            })
                        })

                        // 8. send_whatsapp_message
                        put(JSONObject().apply {
                            put("name", "send_whatsapp_message")
                            put("description", "Opens WhatsApp and queues sending a text to a named contact (e.g. \"message Rahul that I will be late\"). The tool response distinguishes opening/queuing from a verified send; inspect the current chat before claiming the message was sent. If 2 WhatsApp apps exist and app_number is not specified, ask the user which one.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("recipient_name", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Name of the contact as spoken by the user (e.g. \"Rahul\", \"Priya\", \"Dad\").")
                                    })
                                    put("message", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The text message content to send to the recipient.")
                                    })
                                    put("app_number", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Optional 1-based index (1 or 2) if dual WhatsApp is installed.")
                                    })
                                    put("confirmed", JSONObject().apply {
                                        put("type", "BOOLEAN")
                                        put("description", "True if user already confirmed sending.")
                                    })
                                })
                                put("required", JSONArray().apply { put("recipient_name"); put("message") })
                            })
                        })

                        // 9. whatsapp_call
                        put(JSONObject().apply {
                            put("name", "whatsapp_call")
                            put("description", "Initiates a WhatsApp voice call or WhatsApp video call to a contact (e.g. \"WhatsApp call Mom\", \"WhatsApp video call Rahul\").")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("recipient_name", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Name of the contact to call as spoken by the user.")
                                    })
                                    put("call_type", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "\"voice\" for voice call or \"video\" for video call.")
                                    })
                                    put("app_number", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Optional 1-based index (1 or 2) if dual WhatsApp is installed.")
                                    })
                                    put("confirmed", JSONObject().apply {
                                        put("type", "BOOLEAN")
                                        put("description", "True if user already confirmed calling.")
                                    })
                                })
                                put("required", JSONArray().apply { put("recipient_name"); put("call_type") })
                            })
                        })

                        // 10. call_contact
                        put(JSONObject().apply {
                            put("name", "call_contact")
                            put("description", "Places a standard phone call to a saved contact by spoken name, e.g. \"call mom\", \"call Rahul\", \"phone Dad\".")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("contact_name", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The contact's name as the user said it, e.g. \"mom\", \"Rahul\".")
                                    })
                                })
                                put("required", JSONArray().put("contact_name"))
                            })
                        })

                        // 11. set_volume
                        put(JSONObject().apply {
                            put("name", "set_volume")
                            put("description", "Adjusts media volume on device. Supports relative commands ('increase', 'decrease') or exact level ('set').")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("action", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Action to perform: 'increase', 'decrease', or 'set'.")
                                    })
                                    put("percentage", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Target percentage level from 0 to 100 if specified.")
                                    })
                                })
                                put("required", JSONArray().put("action"))
                            })
                        })

                        // 12. set_brightness
                        put(JSONObject().apply {
                            put("name", "set_brightness")
                            put("description", "Adjusts screen brightness on device. Supports relative commands ('increase', 'decrease') or exact level ('set').")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("action", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Action to perform: 'increase', 'decrease', or 'set'.")
                                    })
                                    put("percentage", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Target percentage level from 0 to 100 if specified.")
                                    })
                                })
                                put("required", JSONArray().put("action"))
                            })
                        })

                        // 13. builtin_chrome_search
                        put(JSONObject().apply {
                            put("name", "builtin_chrome_search")
                            put("description", "Performs invisible, background web research using JARVIS's built-in Chrome engine. Use whenever the user asks a question, topic, real-time factual query, news, weather, or live information that you don't know off-hand.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("query", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Search query or topic to look up on the web.")
                                    })
                                })
                                put("required", JSONArray().put("query"))
                            })
                        })

                        // 14. go_to_background
                        put(JSONObject().apply {
                            put("name", "go_to_background")
                            put("description", "Sends JARVIS to the background, minimizes the app to the home screen, and enters standby wake-word listening. Use immediately whenever user says 'go to background', 'go background', 'minimize', 'close', 'background me jao', 'go to home screen', 'go to sleep', or 'enter standby'.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject())
                            })
                        })

                        // 15. set_flashlight
                        put(JSONObject().apply {
                            put("name", "set_flashlight")
                            put("description", "Turns the phone's torch or flashlight on or off. ALWAYS call this tool unconditionally whenever the user commands to turn on, enable, turn off, or disable the torch/flashlight (e.g. \"turn on flash lite\", \"turn on flashlight\", \"turn off flashlight\", \"torch on\", \"torch off\", \"torch chalu karo\", \"torch band karo\"). NEVER claim it is already on or off without calling this tool.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("enabled", JSONObject().apply {
                                        put("type", "BOOLEAN")
                                        put("description", "True to turn on the torch/flashlight, false to turn it off.")
                                    })
                                })
                                put("required", JSONArray().put("enabled"))
                            })
                        })

                        // 16. click_ui_element
                        put(JSONObject().apply {
                            put("name", "click_ui_element")
                            put("description", "Clicks or toggles a specific UI button, switch, link, icon, tab, or element. Prefer a unique current element_id or target_name. When Screen Share is active, normalized coordinates x/y (0-1000) may be used for a clearly visible unlabeled target; the tool checks the hit target and returns whether a screen change was verified. Never treat a dispatched gesture alone as proof of success.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("target_name", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Label, text, icon name, or description of the UI element to click (e.g., 'Generate', 'Arrow', 'Video', 'Search', 'Install').")
                                    })
                                    put("x", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Normalized X coordinate (0-1000) of the visual center of the element on screen.")
                                    })
                                    put("y", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Normalized Y coordinate (0-1000) of the visual center of the element on screen.")
                                    })
                                    put("element_id", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Optional 1-based element ID if known from current screen state summary.")
                                    })
                                    put("is_toggle", JSONObject().apply {
                                        put("type", "BOOLEAN")
                                        put("description", "True if flipping a toggle switch or checkbox.")
                                    })
                                    put("description", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Additional visual context.")
                                    })
                                })
                                put("required", JSONArray().put("target_name"))
                            })
                        })

                        // 17. type_text
                        put(JSONObject().apply {
                            put("name", "type_text")
                            put("description", "Types text into a grounded input field. The result is successful only when the text is read back from the target; a clipboard paste or dispatched gesture alone is not proof. For Google Flow, use the named prompt field or, only with a confirmed live Screen Share frame, current normalized x/y coordinates of the visible prompt box. Never report text entered unless success=true and verified=true. CRITICAL RULE FOR COMMENTS: When commenting on YouTube, Facebook, Instagram, TikTok, etc., 'text' MUST be the genuine comment message (e.g. 'Great video! Awesome content! 👍' or Bengali 'অসাধারণ ভিডিও! অনেক ভালো লাগলো! ❤️'), NEVER an element ID or index number (such as '12', '#12', '1')!")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("text", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The exact text query, prompt, or comment words to type. NEVER pass element IDs or index numbers (like '12', '#12') here!")
                                    })
                                    put("target_input_name", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Optional name or hint of the input field (e.g., 'What do you want to create', 'Search', 'Add a comment').")
                                    })
                                    put("element_id", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Optional 1-based element ID if known from current screen state summary.")
                                    })
                                    put("submit", JSONObject().apply {
                                        put("type", "BOOLEAN")
                                        put("description", "Whether to submit or press enter after typing.")
                                    })
                                    put("x", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Normalized X coordinate (0-1000) of the text box center on screen.")
                                    })
                                    put("y", JSONObject().apply {
                                        put("type", "INTEGER")
                                        put("description", "Normalized Y coordinate (0-1000) of the text box center on screen.")
                                    })
                                })
                                put("required", JSONArray().put("text"))
                            })
                        })

                        // 18. scroll_screen
                        put(JSONObject().apply {
                            put("name", "scroll_screen")
                            put("description", "Scrolls the active screen in a given direction to reveal elements that are offscreen. Supports gentle line-by-line scrolling for inspecting photos and lists.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("direction", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Direction to scroll: 'down', 'up', 'left', or 'right'.")
                                    })
                                    put("distance", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Optional scroll distance: 'small' (gentle line-by-line scroll, moves 1-2 rows at a time with zero fling, mandatory for browsing photos and documents), 'medium' (half screen), or 'large' (full page). Defaults to 'small'.")
                                    })
                                })
                                put("required", JSONArray().put("direction"))
                            })
                        })

                        // 19. press_key
                        put(JSONObject().apply {
                            put("name", "press_key")
                            put("description", "Executes system-level navigation gestures: 'back', 'home', or 'recents'.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("key", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The system action: 'back', 'home', or 'recents'.")
                                    })
                                })
                                put("required", JSONArray().put("key"))
                            })
                        })

                        // 20. task_completed
                        put(JSONObject().apply {
                            put("name", "task_completed")
                            put("description", "Call this tool only after the user's requested task is visibly confirmed complete. Do not call it right after typing into a search bar; when searching for a chat or file, first open the matching result and verify the resulting screen.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("summary", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Brief summary of what was completed (e.g., 'Opened Bharat's chat on Telegram.').")
                                    })
                                })
                                put("required", JSONArray().put("summary"))
                            })
                        })

                        // 21. inspect_screen
                        put(JSONObject().apply {
                            put("name", "inspect_screen")
                            put("description", "Reads the foreground app, screen title, and accessible UI elements (text, buttons, tabs). This tool returns accessibility text, not a visual image. Only claim live visual access when Screen Share is confirmed active and a recent captured frame has been received. Call when you need current accessible labels or element IDs before interacting, or when the user asks about screen content. Do not use for normal conversation.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject())
                            })
                        })

                        // 22. execute_iot_command
                        put(JSONObject().apply {
                            put("name", "execute_iot_command")
                            put("description", "Executes PC or smart home IoT command via Termux (e.g. 'pc on', 'wake on lan', 'লাইট অন', 'লাইট অফ', 'light on', 'light off').")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("command", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "The IoT command string, e.g. 'pc on', 'light on', 'light off'.")
                                    })
                                })
                                put("required", JSONArray().put("command"))
                            })
                        })

                        // 23. read_screen_content
                        put(JSONObject().apply {
                            put("name", "read_screen_content")
                            put("description", "Recursively extracts and reads all visible text from the entire screen accessibility hierarchy.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject())
                            })
                        })

                    })
                }))
            })
        }
        val json = setup.toString()
        Log.d(TAG, "Sending BidiSetup payload to Gemini Live with tools (resumeRequested=${resumeHandle != null}, resumptionEnabled=$resumptionSupported)")
        ws.send(json)
    }

    private fun handleIncomingMessage(jsonText: String) {
        try {
            val json = JSONObject(jsonText)

            // Check if server returned an error payload
            if (json.has("error")) {
                val errObj = json.optJSONObject("error")
                val errMsg = errObj?.optString("message", "") ?: json.optString("error", "Unknown error")
                val errCode = errObj?.optInt("code", 0) ?: 0
                Log.e(TAG, "Server returned error: code=$errCode, message=$errMsg")
                val isApiKey = errMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                               errMsg.contains("API key not valid", ignoreCase = true) ||
                               errCode == 400 || errCode == 403
                val isQuota = errMsg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                              errMsg.contains("quota", ignoreCase = true) ||
                              errCode == 429
                if (isApiKey) {
                    listener.onError("Invalid API Key: $errMsg", isFatal = true, errorCode = "API_KEY_INVALID")
                    listener.onConnectionStateChanged("ERROR • INVALID KEY")
                } else if (isQuota) {
                    listener.onError("API Quota Exceeded: $errMsg", isFatal = true, errorCode = "QUOTA_EXCEEDED")
                    listener.onConnectionStateChanged("ERROR • QUOTA EXCEEDED")
                } else {
                    listener.onError("Gemini Error ($errCode): $errMsg", isFatal = false)
                }
                return
            }

            // Session-management messages (each server message carries exactly one of these).
            LiveProtocol.parseResumptionUpdate(json)?.let { handleResumptionUpdate(it); return }
            LiveProtocol.parseGoAway(json)?.let { handleGoAway(it); return }
            LiveProtocol.parseToolCancellationIds(json)?.let { ids ->
                Log.i(TAG, "Server cancelled ${ids.size} tool call(s)")
                handover.onToolCancelled(ids)
                return
            }

            // 0. Server setupComplete handshake acknowledgment
            if (json.has("setupComplete")) {
                Log.i(TAG, "Server acknowledged setup: setupComplete received. Session is now LIVE!")
                markLive()
                return
            }

            // Ensure session is marked ready if server sends content before explicit setupComplete.
            // Never while a handover is closing this socket: that would report LIVE for a dying session.
            if (!setupCompletedOnConnection.get() && !handoverClosing.get() &&
                (json.has("serverContent") || json.has("toolCall"))) {
                markLive()
            }

            // 1. Top-level toolCall
            val topToolCall = json.optJSONObject("toolCall")
            if (topToolCall != null) {
                dispatchFunctionCalls(topToolCall.optJSONArray("functionCalls"))
                return
            }

            // 2. serverContent
            val serverContent = json.optJSONObject("serverContent")
            if (serverContent != null) {
                val scToolCall = serverContent.optJSONObject("toolCall")
                if (scToolCall != null) {
                    dispatchFunctionCalls(scToolCall.optJSONArray("functionCalls"))
                }

                if (serverContent.has("modelTurn") || serverContent.has("inputTranscription") ||
                    serverContent.has("outputTranscription")) {
                    handover.onTurnActivity()
                }

                val inputTrans = serverContent.optJSONObject("inputTranscription")
                if (inputTrans != null) {
                    var userText = inputTrans.optString("text", "").trim()
                    if (userText.isEmpty()) {
                        val parts = inputTrans.optJSONArray("parts")
                        if (parts != null) {
                            val sb = StringBuilder()
                            for (p in 0 until parts.length()) {
                                val pObj = parts.optJSONObject(p)
                                sb.append(pObj?.optString("text", "") ?: "")
                            }
                            userText = sb.toString().trim()
                        }
                    }
                    if (userText.isNotBlank()) {
                        listener.onUserTextReceived(userText)
                    }
                }

                var hasOutputTranscriptionText = false
                val outputTrans = serverContent.optJSONObject("outputTranscription")
                if (outputTrans != null) {
                    var outText = outputTrans.optString("text", "")
                    if (outText.isEmpty()) {
                        val parts = outputTrans.optJSONArray("parts")
                        if (parts != null) {
                            val sb = StringBuilder()
                            for (p in 0 until parts.length()) {
                                val pObj = parts.optJSONObject(p)
                                sb.append(pObj?.optString("text", "") ?: "")
                            }
                            outText = sb.toString()
                        }
                    }
                    if (outText.isNotEmpty()) {
                        hasOutputTranscriptionText = true
                        listener.onAssistantTextReceived(outText)
                    }
                }

                if (serverContent.optBoolean("interrupted", false)) {
                    Log.d(TAG, "Server signaled turn interrupted")
                    listener.onInterrupted()
                    onTurnEndedForHandover()
                }

                val modelTurn = serverContent.optJSONObject("modelTurn")
                if (modelTurn != null) {
                    val parts = modelTurn.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val part = parts.getJSONObject(i)
                            // Filter out internal thinking/reasoning parts (Gemini 2.5 thinking tokens)
                            val isThought = part.optBoolean("thought", false)
                            if (isThought) {
                                Log.d(TAG, "Suppressed model thought part: ${part.optString("text").take(40)}")
                                continue
                            }
                            val text = part.optString("text", "")
                            val isThinkingLeak = text.startsWith("**") && (
                                    text.contains("thinking", ignoreCase = true) ||
                                    text.contains("crafting", ignoreCase = true) ||
                                    text.contains("formulating", ignoreCase = true) ||
                                    text.contains("acknowledge", ignoreCase = true) ||
                                    text.contains("inquire", ignoreCase = true) ||
                                    text.contains("greeting", ignoreCase = true)
                            )
                            if (text.isNotEmpty() && !isThinkingLeak && !hasOutputTranscriptionText) {
                                listener.onAssistantTextReceived(text)
                            }

                            val inlineData = part.optJSONObject("inlineData")
                            if (inlineData != null) {
                                val base64Data = inlineData.optString("data", "")
                                if (base64Data.length > 8) {
                                    val pcmBytes = Base64.decode(base64Data, Base64.DEFAULT)
                                    if (pcmBytes.size >= 16) {
                                        val validLen = pcmBytes.size and 1.inv()
                                        val aligned = if (validLen == pcmBytes.size) pcmBytes else pcmBytes.copyOf(validLen)
                                        listener.onAudioDataReceived(aligned)
                                    }
                                }
                            }
                        }
                    }
                }

                val isTurnDone = serverContent.optBoolean("turnComplete", false) ||
                                 serverContent.optBoolean("generationComplete", false) ||
                                 serverContent.optBoolean("endOfTurn", false)
                if (isTurnDone) {
                    Log.d(TAG, "Server signaled turnComplete/generationComplete")
                    listener.onTurnCompleted()
                    onTurnEndedForHandover()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing incoming server JSON: ${e.message}", e)
        }
    }

    fun sendToolResponse(callId: String, functionName: String, result: JSONObject) {
        if (!isConnected.get() || handoverClosing.get()) {
            Log.w(TAG, "Dropping tool_response for $functionName (id=$callId): session is not available")
            return
        }
        if (!handover.onToolResponse(callId)) {
            Log.w(TAG, "Dropping tool_response for $functionName (id=$callId): not an outstanding call of this session")
            return
        }
        try {
            val msg = JSONObject().apply {
                put("tool_response", JSONObject().apply {
                    put("function_responses", JSONArray().put(JSONObject().apply {
                        put("id", callId)
                        put("name", functionName)
                        put("response", result)
                    }))
                })
            }
            webSocket?.send(msg.toString())
            Log.d(TAG, "Sent tool_response for $functionName: $result")
        } catch (e: Exception) {
            Log.e(TAG, "sendToolResponse failed: ${e.message}", e)
        }
        // This may have been the last thing a pending handover was waiting for.
        if (handover.isActive()) onHandoverDecision(handover.evaluate())
    }

    fun sendAudioChunk(pcm16k: ByteArray) {
        if (!isConnected.get() || !isSetupComplete.get() || pcm16k.isEmpty()) return

        try {
            val base64Audio = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
            val json = "{\"realtimeInput\":{\"audio\":{\"mimeType\":\"audio/pcm;rate=16000\",\"data\":\"$base64Audio\"}}}"
            webSocket?.send(json)
        } catch (e: Exception) {
            Log.e(TAG, "Error sending audio chunk: ${e.message}")
        }
    }

    private var mediaChunksSent = 0
    private val lastVideoFrameSentAt = AtomicLong(0L)

    /**
     * Streams real-time screen frames to Gemini Live (BidiGenerateContent).
     */
    fun sendMediaChunk(jpegBytes: ByteArray) {
        if (!isConnected.get() || !isSetupComplete.get() || jpegBytes.isEmpty()) return
        if (handover.isActive()) return // session is ending: no new requests
        // Gemini Live accepts video as a continuous realtimeInput stream at up to 1 FPS.
        // Enforce the cap here so periodic and post-action frames share one rate limiter.
        val now = android.os.SystemClock.elapsedRealtime()
        while (true) {
            val previous = lastVideoFrameSentAt.get()
            if (now - previous < 1000L) return
            if (lastVideoFrameSentAt.compareAndSet(previous, now)) break
        }
        try {
            val base64Image = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            val json = "{\"realtimeInput\":{\"video\":{\"mimeType\":\"image/jpeg\",\"data\":\"$base64Image\"}}}"
            val sent = webSocket?.send(json) ?: false
            mediaChunksSent++
            if (mediaChunksSent % 10 == 1) {
                Log.i(TAG, "Sent video frame #$mediaChunksSent to Gemini Live (sent=$sent, size=${jpegBytes.size / 1024} KB)")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error sending media chunk: ${e.message}")
        }
    }

    /**
     * In Gemini Live BidiGenerateContent, streaming audio via realtimeInput handles turn-taking
     * natively via server-side neural VAD. Sending empty client_content cancels active generation.
     */
    fun sendAudioStreamEnd() {
        // No-op: server-side VAD handles turn completion smoothly
    }

    /**
     * Sends a text prompt to Gemini Live using the client_content turn protocol.
     */
    fun sendClientContent(text: String) {
        if (!isConnected.get() || !isSetupComplete.get() || text.isBlank()) return
        if (handover.isActive()) {
            Log.w(TAG, "Not sending client_content: session is ending")
            return
        }
        try {
            val msg = JSONObject().apply {
                put("client_content", JSONObject().apply {
                    put("turns", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().apply {
                            put("text", text)
                        }))
                    }))
                    put("turn_complete", true)
                })
            }
            webSocket?.send(msg.toString())
            Log.d(TAG, "Sent client_content: $text")
        } catch (e: Exception) {
            Log.e(TAG, "sendClientContent failed: ${e.message}", e)
        }
    }

    /**
     * Proactive renewal ahead of the connection lifetime. It goes through the same handover logic as a
     * server goAway so it waits (briefly) for the model and tools to go quiet and reuses the resumption handle.
     */
    private fun startSessionRenewal() {
        val epoch = lifecycleEpoch.get()
        val generation = generations.current()
        synchronized(lock) {
            sessionRenewalJob?.cancel()
            sessionRenewalJob = coroutineScope?.launch(Dispatchers.IO) {
                delay(GeminiConstants.SESSION_RENEWAL_MS)
                if (isActive && !isManuallyStopped.get() && epoch == lifecycleEpoch.get() && generations.isCurrent(generation)) {
                    Log.d(TAG, "Session renewal threshold reached. Renewing session...")
                    onHandoverDecision(handover.requestRenewal())
                }
            }
        }
    }

    /** Schedules at most one reconnect; duplicate requests while one is pending or connecting are ignored. */
    private fun scheduleReconnect(goAwayExpected: Boolean = false) {
        if (isManuallyStopped.get()) return
        if (!reconnectGate.tryAcquire()) {
            Log.d(TAG, "Reconnect already pending or in progress; ignoring duplicate request")
            return
        }
        val attempt = reconnectAttempts.getAndIncrement()
        val wait = ReconnectPolicy.nextDelayMs(attempt, Math.random(), goAwayExpected)
        val epoch = lifecycleEpoch.get()
        Log.d(TAG, "Reconnect scheduled in ${wait}ms (attempt $attempt, goAwayExpected=$goAwayExpected)")
        synchronized(lock) {
            reconnectJob?.cancel()
            val scope = coroutineScope
            if (scope == null) {
                reconnectGate.release()
                return
            }
            reconnectJob = scope.launch(Dispatchers.IO) {
                delay(wait)
                if (!isManuallyStopped.get() && epoch == lifecycleEpoch.get()) {
                    Log.d(TAG, "Attempting auto-reconnect...")
                    initiateConnection()
                } else {
                    reconnectGate.release()
                }
            }
        }
    }

    /** Cancels timers that belong to the session that just ended. Never touches the pending reconnect job. */
    private fun stopTimers() {
        synchronized(lock) {
            sessionRenewalJob?.cancel()
            sessionRenewalJob = null
            handoverJob?.cancel()
            handoverJob = null
        }
    }

    /**
     * Intentional end of the session (user stop, standby, service teardown). Unlike an unexpected failure
     * this cancels every timer, invalidates every socket callback, and discards the resumption handle so the
     * next session starts fresh.
     */
    fun disconnect() {
        isManuallyStopped.set(true)
        lifecycleEpoch.incrementAndGet()
        generations.invalidateAll()
        handoverClosing.set(false)
        val ws: WebSocket? = synchronized(lock) {
            sessionRenewalJob?.cancel(); sessionRenewalJob = null
            reconnectJob?.cancel(); reconnectJob = null
            handoverJob?.cancel(); handoverJob = null
            closeWaitJob?.cancel(); closeWaitJob = null
            val current = webSocket
            webSocket = null
            current
        }
        isConnected.set(false)
        isSetupComplete.set(false)
        setupCompletedOnConnection.set(false)
        handover.endSession()
        reconnectGate.release()
        lifecycleActive.set(false)
        resumptionStore.invalidate()

        try {
            ws?.close(1000, "Client stopped session")
        } catch (e: Exception) {
            Log.e(TAG, "Error closing webSocket: ${e.message}")
        }
        listener.onConnectionStateChanged("OFFLINE")
    }
}
