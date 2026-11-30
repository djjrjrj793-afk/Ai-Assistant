package com.jarvis.assistant.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

enum class ParamType { STRING, STRING_ARRAY }

data class ToolParam(
    val name: String,
    val type: ParamType,
    val description: String,
    val required: Boolean = true,
    /** Max characters per string (or per array element). */
    val maxLength: Int = 500,
    val minItems: Int = 0,
    val maxItems: Int = 0,
    /** When non-empty, the (lower-cased) value must be one of these. */
    val allowedValues: List<String> = emptyList()
)

/** Whether a tool needs an explicit, user-visible approval before it runs. */
sealed class ConfirmationPolicy {
    object None : ConfirmationPolicy()
    class Required(val title: String, val describe: (JSONObject) -> String) : ConfirmationPolicy()
}

/**
 * Static, reviewable description of one allowlisted tool: its ID, input schema, the Android runtime
 * permissions it needs, whether it needs confirmation, and its time limit. No code runs from this alone.
 */
class ToolSpec(
    val id: String,
    val description: String,
    val params: List<ToolParam>,
    val permissions: List<String> = emptyList(),
    val confirmation: ConfirmationPolicy = ConfirmationPolicy.None,
    val timeoutMs: Long = 20_000L,
    /** An identical successful call inside this window is suppressed instead of run twice. */
    val dedupeWindowMs: Long = 3_000L,
    /** Extra argument checks that must pass BEFORE the user is asked to confirm. Returns an error or null. */
    val precheck: (JSONObject) -> String? = { null }
) {
    /** Gemini function name. */
    val name: String get() = id

    init {
        require(NAME_PATTERN.matches(id)) { "Invalid tool id: $id" }
        require(params.map { it.name }.toSet().size == params.size) { "Duplicate parameter in $id" }
        require(timeoutMs in 1_000L..120_000L) { "Unreasonable timeout for $id" }
    }

    companion object {
        val NAME_PATTERN = Regex("^[a-z][a-z0-9_]{2,40}$")
    }
}

sealed class ToolValidation {
    data class Ok(val args: JSONObject) : ToolValidation()
    data class Rejected(val reason: String) : ToolValidation()
}

enum class ConfirmDecision { CONFIRMED, DECLINED, UNAVAILABLE, TIMED_OUT }

/** Asks the real user (not the model) to approve a sensitive action. */
interface Confirmer {
    suspend fun confirm(title: String, details: String): ConfirmDecision
}

/** Passed to handlers so they can report progress. */
class ToolContext(val progress: (String) -> Unit)

sealed class ToolEvent {
    data class Started(val toolId: String) : ToolEvent()
    data class Progress(val toolId: String, val message: String) : ToolEvent()
    data class Finished(val toolId: String, val status: String, val message: String) : ToolEvent()
}

/** Short, user-visible progress/result lines for the existing JARVIS event stream. */
object ToolEvents {
    fun describe(event: ToolEvent): String? = when (event) {
        is ToolEvent.Started -> null
        is ToolEvent.Progress -> event.message
        is ToolEvent.Finished -> {
            val ok = event.status == ToolStatus.SUCCEEDED
            val text = event.message.replace('\n', ' ').take(140)
            if (ok) "✔ $text" else "✘ ${event.status.lowercase().replace('_', ' ')}: $text"
        }
    }
}

object ToolStatus {
    const val SUCCEEDED = "SUCCEEDED"
    const val FAILED = "FAILED"
    const val INVALID = "INVALID_ARGUMENTS"
    const val PERMISSION_DENIED = "PERMISSION_DENIED"
    const val DECLINED = "DECLINED_BY_USER"
    const val UNAVAILABLE = "CONFIRMATION_UNAVAILABLE"
    const val TIMEOUT = "TIMED_OUT"
    const val CANCELLED = "CANCELLED"
    const val DUPLICATE = "DUPLICATE_SUPPRESSED"
}

typealias ToolHandler = suspend (JSONObject, ToolContext) -> JSONObject

class ToolRegistry(
    private val specs: List<ToolSpec>,
    private val handlers: Map<String, ToolHandler>,
    private val confirmer: Confirmer? = null,
    private val hasPermission: (String) -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
    private val onEvent: (ToolEvent) -> Unit = {}
) {
    private val byId = specs.associateBy { it.id }
    private val inFlight = ConcurrentHashMap<String, Boolean>()
    private val recentSuccess = ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private val running = ConcurrentHashMap.newKeySet<Deferred<JSONObject>>()

    init {
        require(byId.size == specs.size) { "Duplicate tool ids" }
        val missing = byId.keys - handlers.keys
        require(missing.isEmpty()) { "Tools without a handler: $missing" }
        val extra = handlers.keys - byId.keys
        require(extra.isEmpty()) { "Handlers for unlisted tools: $extra" }
    }

    fun has(id: String): Boolean = byId.containsKey(id)

    fun spec(id: String): ToolSpec? = byId[id]

    /** Cancels every tool currently running. Callers receive status CANCELLED. */
    fun cancelAll() {
        running.toList().forEach { it.cancel() }
    }

    /** Keeps only declared parameters, enforces required/type/length/enum limits, strips control characters. */
    fun validate(id: String, args: JSONObject): ToolValidation {
        val spec = byId[id] ?: return ToolValidation.Rejected("Unknown tool: $id")
        val clean = JSONObject()
        for (p in spec.params) {
            if (!args.has(p.name) || args.isNull(p.name)) {
                if (p.required) return ToolValidation.Rejected("Missing required parameter '${p.name}'.")
                continue
            }
            when (p.type) {
                ParamType.STRING -> {
                    val raw = args.opt(p.name) as? String
                        ?: return ToolValidation.Rejected("Parameter '${p.name}' must be a string.")
                    var v = cleanText(raw, keepNewlines = p.maxLength > 300)
                    if (v.isEmpty()) {
                        if (p.required) return ToolValidation.Rejected("Parameter '${p.name}' is empty.")
                        continue
                    }
                    if (v.length > p.maxLength) return ToolValidation.Rejected("Parameter '${p.name}' is too long (max ${p.maxLength}).")
                    if (p.allowedValues.isNotEmpty()) {
                        v = v.lowercase()
                        if (v !in p.allowedValues) return ToolValidation.Rejected("Parameter '${p.name}' must be one of ${p.allowedValues}.")
                    }
                    clean.put(p.name, v)
                }
                ParamType.STRING_ARRAY -> {
                    val arr = args.optJSONArray(p.name)
                        ?: return ToolValidation.Rejected("Parameter '${p.name}' must be an array of strings.")
                    val items = ArrayList<String>()
                    for (i in 0 until arr.length()) {
                        val s = arr.opt(i) as? String
                            ?: return ToolValidation.Rejected("Parameter '${p.name}' must contain only strings.")
                        val v = cleanText(s, keepNewlines = false)
                        if (v.isEmpty()) continue
                        if (v.length > p.maxLength) return ToolValidation.Rejected("An item in '${p.name}' is too long (max ${p.maxLength}).")
                        items.add(v)
                    }
                    val distinct = items.distinct()
                    if (distinct.size < p.minItems) return ToolValidation.Rejected("Parameter '${p.name}' needs at least ${p.minItems} items.")
                    if (p.maxItems > 0 && distinct.size > p.maxItems) return ToolValidation.Rejected("Parameter '${p.name}' allows at most ${p.maxItems} items.")
                    clean.put(p.name, JSONArray(distinct))
                }
            }
        }
        return ToolValidation.Ok(clean)
    }

    /**
     * Validate -> permissions -> de-duplicate -> user confirmation -> run with timeout.
     * Never throws (except coroutine cancellation of the caller); always returns a structured result
     * carrying `status`, `success` and a human-readable `message`.
     */
    suspend fun execute(id: String, args: JSONObject): JSONObject {
        val spec = byId[id] ?: return result(id, ToolStatus.INVALID, false, "Unknown tool: $id")
        val validated = validate(id, args)
        if (validated is ToolValidation.Rejected) return result(id, ToolStatus.INVALID, false, validated.reason)
        val clean = (validated as ToolValidation.Ok).args
        spec.precheck(clean)?.let { return result(id, ToolStatus.INVALID, false, it) }

        val missing = spec.permissions.filterNot(hasPermission)
        if (missing.isNotEmpty()) {
            return result(id, ToolStatus.PERMISSION_DENIED, false,
                "Permission not granted: ${missing.joinToString { it.substringAfterLast('.') }}. Ask the user to allow it in Android settings.")
                .put("missing_permissions", JSONArray(missing))
        }

        val key = id + "|" + spec.params.joinToString("|") { "${it.name}=${clean.opt(it.name)}" }
        val now = clock()
        recentSuccess[key]?.let { (at, previous) ->
            if (now - at < spec.dedupeWindowMs) {
                return JSONObject(previous.toString()).put("status", ToolStatus.DUPLICATE).put("duplicate_suppressed", true)
                    .put("message", "Identical request was just completed; not repeated. " + previous.optString("message"))
            }
        }
        if (inFlight.putIfAbsent(key, true) != null) {
            return result(id, ToolStatus.DUPLICATE, false, "The same request is already running; not started twice.")
                .put("duplicate_suppressed", true)
        }

        try {
            onEvent(ToolEvent.Started(id))

            val policy = spec.confirmation
            if (policy is ConfirmationPolicy.Required) {
                val decision = confirmer?.confirm(policy.title, policy.describe(clean)) ?: ConfirmDecision.UNAVAILABLE
                when (decision) {
                    ConfirmDecision.CONFIRMED -> Unit
                    ConfirmDecision.DECLINED -> return finish(id, ToolStatus.DECLINED, false, "The user declined. Nothing was done.")
                    ConfirmDecision.TIMED_OUT -> return finish(id, ToolStatus.DECLINED, false, "The user did not confirm in time. Nothing was done.")
                    ConfirmDecision.UNAVAILABLE -> return finish(id, ToolStatus.UNAVAILABLE, false,
                        "Could not show the confirmation prompt, so nothing was done. Ask the user to open JARVIS and try again.")
                }
            }

            val ctx = ToolContext { msg -> onEvent(ToolEvent.Progress(id, msg)) }
            val handler = handlers.getValue(id)
            val out: JSONObject = try {
                withTimeout(spec.timeoutMs) {
                    coroutineScope {
                        val job = async { handler(clean, ctx) }
                        running.add(job)
                        try {
                            job.await()
                        } catch (e: CancellationException) {
                            if (currentCoroutineContext().isActive) {
                                return@coroutineScope result(id, ToolStatus.CANCELLED, false, "The action was cancelled.")
                            }
                            throw e
                        } finally {
                            running.remove(job)
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                result(id, ToolStatus.TIMEOUT, false, "The action timed out after ${spec.timeoutMs / 1000}s and may not have completed.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                result(id, ToolStatus.FAILED, false, "Tool '$id' failed: ${e.javaClass.simpleName}")
            }

            val ok = out.optBoolean("success", false)
            if (!out.has("tool")) out.put("tool", id)
            if (!out.has("status")) out.put("status", if (ok) ToolStatus.SUCCEEDED else ToolStatus.FAILED)
            if (ok) recentSuccess[key] = clock() to out
            onEvent(ToolEvent.Finished(id, out.optString("status"), out.optString("message")))
            return out
        } finally {
            inFlight.remove(key)
        }
    }

    private fun finish(id: String, status: String, success: Boolean, message: String): JSONObject {
        onEvent(ToolEvent.Finished(id, status, message))
        return result(id, status, success, message)
    }

    private fun result(id: String, status: String, success: Boolean, message: String): JSONObject =
        JSONObject().put("tool", id).put("status", status).put("success", success).put("message", message)

    private fun cleanText(s: String, keepNewlines: Boolean): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            if (ch == '\n' || ch == '\r' || ch == '\t') { if (keepNewlines) sb.append(ch) else sb.append(' ') }
            else if (ch.code < 0x20 || ch.code == 0x7f) continue
            else sb.append(ch)
        }
        return sb.toString().trim()
    }
}
