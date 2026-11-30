package com.jarvis.assistant.network

import org.json.JSONObject
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicInteger

/*
 * Pure (no android.* dependencies) building blocks for Gemini Live session management, so they can be
 * unit-tested on the JVM. Wire names follow the Live API session-management documentation:
 *   server -> client : {"goAway": {"timeLeft": "50s"}}
 *   server -> client : {"sessionResumptionUpdate": {"newHandle": "...", "resumable": true}}
 *   server -> client : {"toolCallCancellation": {"ids": ["..."]}}
 *   client -> server : {"setup": {..., "sessionResumption": {"handle": "..."}}}
 */

/** Parsed `goAway` message. [timeLeftMs] is null when the server did not supply a usable `timeLeft`. */
data class GoAwayInfo(val timeLeftMs: Long?)

/** Parsed `sessionResumptionUpdate` message. [newHandle] is null/blank-free; [resumable] is the server's flag. */
data class ResumptionUpdate(val newHandle: String?, val resumable: Boolean)

object LiveProtocol {
    const val KEY_GO_AWAY = "goAway"
    const val KEY_TIME_LEFT = "timeLeft"
    const val KEY_RESUMPTION_UPDATE = "sessionResumptionUpdate"
    const val KEY_NEW_HANDLE = "newHandle"
    const val KEY_RESUMABLE = "resumable"
    const val KEY_TOOL_CANCELLATION = "toolCallCancellation"
    const val KEY_IDS = "ids"
    const val KEY_SETUP_RESUMPTION = "sessionResumption"
    const val KEY_HANDLE = "handle"

    private const val MAX_DURATION_MS = 24L * 60L * 60L * 1000L

    /**
     * Parses a protobuf-JSON Duration string such as "50s" or "3.500s" into milliseconds.
     * Returns null for anything that is not a non-negative decimal number followed by "s".
     */
    fun parseDurationMs(raw: Any?): Long? {
        val text = (raw as? String)?.trim() ?: return null
        if (text.length < 2 || !text.endsWith("s")) return null
        val seconds = text.substring(0, text.length - 1).toBigDecimalOrNull() ?: return null
        if (seconds.signum() < 0) return null
        val millis = seconds.multiply(BigDecimal(1000))
        if (millis > BigDecimal(MAX_DURATION_MS)) return MAX_DURATION_MS
        return millis.toLong()
    }

    /** Returns null when the message is not a goAway. A goAway without a valid timeLeft yields timeLeftMs = null. */
    fun parseGoAway(root: JSONObject): GoAwayInfo? {
        if (!root.has(KEY_GO_AWAY)) return null
        val obj = root.optJSONObject(KEY_GO_AWAY)
        return GoAwayInfo(parseDurationMs(obj?.opt(KEY_TIME_LEFT)))
    }

    /** Returns null when the message is not a sessionResumptionUpdate. */
    fun parseResumptionUpdate(root: JSONObject): ResumptionUpdate? {
        val obj = root.optJSONObject(KEY_RESUMPTION_UPDATE) ?: return null
        val handle = (obj.opt(KEY_NEW_HANDLE) as? String)?.takeIf { it.isNotBlank() }
        return ResumptionUpdate(handle, obj.optBoolean(KEY_RESUMABLE, false))
    }

    /** Returns null when the message is not a toolCallCancellation, otherwise the cancelled call ids. */
    fun parseToolCancellationIds(root: JSONObject): List<String>? {
        val obj = root.optJSONObject(KEY_TOOL_CANCELLATION) ?: return null
        val arr = obj.optJSONArray(KEY_IDS) ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val id = arr.optString(i, "")
            if (id.isNotEmpty()) out.add(id)
        }
        return out
    }

    /** Value for `setup.sessionResumption`: `{}` enables resumption; `{"handle": "..."}` resumes a prior session. */
    fun sessionResumptionConfig(handle: String?): JSONObject =
        JSONObject().apply { if (!handle.isNullOrBlank()) put(KEY_HANDLE, handle) }
}

/** What a close/failure before `setupComplete` implies about session resumption. */
enum class ResumptionFailure {
    /** Not related to resumption; use the normal error handling. */
    UNRELATED,

    /** A stored handle was sent and the setup did not complete: discard it and retry with a fresh session. */
    DROP_HANDLE_RETRY_FRESH,

    /** A fresh setup that mentions session resumption was rejected: stop sending the field and retry. */
    UNSUPPORTED_RETRY_WITHOUT
}

object ResumptionFailurePolicy {
    /**
     * Callers must handle API-key and quota errors first; this only decides handle/feature fallbacks.
     * A close after `setupComplete` never counts: the handle was accepted by then.
     */
    fun classify(handleSent: Boolean, setupCompleted: Boolean, closeCode: Int, reason: String): ResumptionFailure {
        if (setupCompleted || closeCode == 1000) return ResumptionFailure.UNRELATED
        if (handleSent) return ResumptionFailure.DROP_HANDLE_RETRY_FRESH
        val rejectedPayload = closeCode == 1007 || closeCode == 1008
        val mentionsResumption = reason.contains("resumption", ignoreCase = true)
        return if (rejectedPayload && mentionsResumption) ResumptionFailure.UNSUPPORTED_RETRY_WITHOUT
        else ResumptionFailure.UNRELATED
    }
}

/** Key/value backing for [SessionResumptionStore]. A null value removes the key. */
interface ResumptionStorage {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

class MemoryResumptionStorage : ResumptionStorage {
    private val map = HashMap<String, String>()
    @Synchronized override fun get(key: String): String? = map[key]
    @Synchronized override fun put(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

/**
 * Holds the latest valid resumption handle. A handle is only returned when it is unexpired (Live API
 * handles are documented as valid for 2 hours; age is measured from when we stored it, which is
 * conservative) and was issued for the same model/voice/system prompt.
 * Having a handle stored does NOT mean the server will accept it; see [ResumptionFailurePolicy].
 */
class SessionResumptionStore(
    private val storage: ResumptionStorage,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val HANDLE_TTL_MS = 2L * 60L * 60L * 1000L
        const val MAX_HANDLE_LENGTH = 4096
        private const val K_HANDLE = "handle"
        private const val K_SAVED_AT = "saved_at_ms"
        private const val K_FINGERPRINT = "fingerprint"

        fun fingerprint(model: String, voice: String, systemPrompt: String): String =
            "$model|$voice|${systemPrompt.hashCode()}"

        /**
         * Fingerprint from stable session-defining settings only (persona, names...). Unlike the prompt text it
         * does not change with the clock or memory contents, so a stored handle survives a service restart.
         */
        fun fingerprintForScope(model: String, voice: String, scope: String): String =
            "$model|$voice|scope:${scope.hashCode()}"
    }

    /** Stores [update] if it carries a usable handle. Non-resumable or empty updates keep the previous handle. */
    @Synchronized
    fun accept(update: ResumptionUpdate, fingerprint: String): Boolean {
        if (!update.resumable) return false
        val handle = update.newHandle ?: return false
        if (handle.length > MAX_HANDLE_LENGTH) return false
        if (handle.any { it.isWhitespace() || it.isISOControl() }) return false
        storage.put(K_HANDLE, handle)
        storage.put(K_SAVED_AT, nowMs().toString())
        storage.put(K_FINGERPRINT, fingerprint)
        return true
    }

    /** The stored handle if still usable for [fingerprint]; otherwise clears it and returns null. */
    @Synchronized
    fun validHandle(fingerprint: String): String? {
        val handle = storage.get(K_HANDLE) ?: return null
        val savedAt = storage.get(K_SAVED_AT)?.toLongOrNull()
        val storedFingerprint = storage.get(K_FINGERPRINT)
        val age = if (savedAt == null) -1L else nowMs() - savedAt
        if (handle.isBlank() || savedAt == null || age < 0 || age > HANDLE_TTL_MS || storedFingerprint != fingerprint) {
            clearLocked()
            return null
        }
        return handle
    }

    @Synchronized fun hasHandle(): Boolean = !storage.get(K_HANDLE).isNullOrBlank()

    @Synchronized fun invalidate() = clearLocked()

    private fun clearLocked() {
        storage.put(K_HANDLE, null)
        storage.put(K_SAVED_AT, null)
        storage.put(K_FINGERPRINT, null)
    }
}

/** At most one reconnect attempt (scheduled, connecting, or handing over) may own the connection at a time. */
class ReconnectGate {
    private var held = false
    @Synchronized fun tryAcquire(): Boolean {
        if (held) return false
        held = true
        return true
    }
    @Synchronized fun release() { held = false }
    @Synchronized fun isHeld(): Boolean = held
}

/** Gives every socket a generation so callbacks from stale sockets can be recognised and ignored. */
class SocketGenerations {
    private val currentGen = AtomicInteger(0)
    private val endedGen = AtomicInteger(0)

    fun next(): Int = currentGen.incrementAndGet()
    fun current(): Int = currentGen.get()
    fun isCurrent(generation: Int): Boolean = generation == currentGen.get()

    /** Invalidates every outstanding socket (used on intentional disconnect). */
    fun invalidateAll() { currentGen.incrementAndGet() }

    /** True exactly once per current generation: the first close/failure event wins, stale or duplicate ones lose. */
    fun claimEnd(generation: Int): Boolean {
        if (generation != currentGen.get()) return false
        while (true) {
            val seen = endedGen.get()
            if (seen >= generation) return false
            if (endedGen.compareAndSet(seen, generation)) return true
        }
    }
}

/**
 * Decides when to leave a session that the server (goAway) or the client (periodic renewal) is ending.
 * It tracks tool calls still awaiting a response and whether a turn is in progress, so the switch happens
 * as soon as nothing is in flight, but never later than (deadline - safety margin).
 */
class SessionHandover(private val nowMs: () -> Long) {
    enum class Action { NONE, WAIT, SWITCH_NOW }
    data class Decision(val action: Action, val waitMs: Long = 0L)
    data class SessionEnd(val abandonedCalls: List<String>, val goAwayReceived: Boolean)

    private var active = false
    private var goAwayReceived = false
    private var switchByMs = 0L
    private var deadlineAtMs = 0L
    private var turnActive = false
    private var lastActivityMs = 0L
    private val outstanding = ArrayList<String>()

    @Synchronized fun onGoAway(timeLeftMs: Long?): Decision = begin(timeLeftMs, fromGoAway = true)

    /** Client-initiated renewal: wait up to [ReconnectPolicy.RENEWAL_GRACE_MS] for a quiet moment. */
    @Synchronized fun requestRenewal(): Decision =
        begin(ReconnectPolicy.RENEWAL_GRACE_MS + ReconnectPolicy.HANDOVER_SAFETY_MS, fromGoAway = false)

    private fun begin(timeLeftMs: Long?, fromGoAway: Boolean): Decision {
        val now = nowMs()
        val left = (timeLeftMs ?: ReconnectPolicy.GO_AWAY_DEFAULT_TIME_LEFT_MS).coerceAtLeast(0L)
        val newDeadline = now + left
        // A later or duplicate notice never extends an earlier deadline.
        if (!active || newDeadline < deadlineAtMs) {
            deadlineAtMs = newDeadline
            switchByMs = now + ReconnectPolicy.goAwaySwitchDelayMs(left)
        }
        active = true
        if (fromGoAway) goAwayReceived = true
        return evaluateLocked(now)
    }

    @Synchronized fun onToolCall(id: String): Decision {
        outstanding.add(id)
        turnActive = true
        lastActivityMs = nowMs()
        return evaluateLocked(lastActivityMs)
    }

    /** True if [id] was awaiting a response in this session (and is now considered answered). */
    @Synchronized fun onToolResponse(id: String): Boolean = outstanding.remove(id)

    @Synchronized fun onToolCancelled(ids: List<String>) { ids.forEach { outstanding.remove(it) } }

    @Synchronized fun onTurnActivity() {
        turnActive = true
        lastActivityMs = nowMs()
    }

    @Synchronized fun onTurnEnded(): Decision {
        turnActive = false
        return evaluateLocked(nowMs())
    }

    @Synchronized fun evaluate(): Decision = evaluateLocked(nowMs())

    private fun evaluateLocked(now: Long): Decision {
        if (!active) return Decision(Action.NONE)
        if (now >= switchByMs) return Decision(Action.SWITCH_NOW)
        // A turn that has shown no activity for TURN_STALE_MS (e.g. its turnComplete never arrived) is not "busy".
        val turnBusy = turnActive && (now - lastActivityMs) < ReconnectPolicy.TURN_STALE_MS
        if (outstanding.isEmpty() && !turnBusy) return Decision(Action.SWITCH_NOW)
        var wait = switchByMs - now
        if (outstanding.isEmpty() && turnActive) {
            wait = minOf(wait, ReconnectPolicy.TURN_STALE_MS - (now - lastActivityMs))
        }
        return Decision(Action.WAIT, maxOf(1L, wait))
    }

    @Synchronized fun isActive(): Boolean = active
    @Synchronized fun outstandingCount(): Int = outstanding.size
    @Synchronized fun remainingMs(): Long? = if (active) (deadlineAtMs - nowMs()).coerceAtLeast(0L) else null

    /** Ends the session's bookkeeping: returns the calls that never got a response and resets all state. */
    @Synchronized fun endSession(): SessionEnd {
        val end = SessionEnd(outstanding.toList(), goAwayReceived)
        active = false
        goAwayReceived = false
        turnActive = false
        lastActivityMs = 0L
        switchByMs = 0L
        deadlineAtMs = 0L
        outstanding.clear()
        return end
    }
}
