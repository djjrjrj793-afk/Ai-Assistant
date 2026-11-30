package com.jarvis.assistant.tools

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ToolRegistryTest {

    private val okHandler: ToolHandler = { args, _ -> JSONObject().put("success", true).put("message", "done").put("echo", args) }

    private fun catalogRegistry(
        confirmer: Confirmer? = null,
        permission: (String) -> Boolean = { true },
        handler: ToolHandler = okHandler,
        events: MutableList<ToolEvent> = mutableListOf()
    ) = ToolRegistry(ToolCatalog.specs, ToolCatalog.specs.associate { it.id to handler }, confirmer, permission, onEvent = { events.add(it) })

    private fun single(
        spec: ToolSpec,
        handler: ToolHandler,
        confirmer: Confirmer? = null,
        permission: (String) -> Boolean = { true },
        clock: () -> Long = System::currentTimeMillis
    ) = ToolRegistry(listOf(spec), mapOf(spec.id to handler), confirmer, permission, clock)

    private fun confirmerReturning(d: ConfirmDecision, counter: AtomicInteger = AtomicInteger()) = object : Confirmer {
        override suspend fun confirm(title: String, details: String): ConfirmDecision { counter.incrementAndGet(); return d }
    }

    private val simpleSpec = ToolSpec("do_thing", "x", listOf(ToolParam("q", ParamType.STRING, "q")), timeoutMs = 1_000L)

    /** Names already handled by JarvisConversationService; registry tools must never shadow them. */
    private val builtIns = setOf(
        "open_app", "open_website", "search_in_chrome", "search_and_play_youtube", "search_youtube",
        "youtube_accessibility_action", "media_playback_control", "send_whatsapp_message", "whatsapp_call",
        "call_contact", "set_volume", "set_brightness", "builtin_chrome_search", "go_to_background",
        "set_flashlight", "click_ui_element", "type_text", "scroll_screen", "press_key", "task_completed",
        "inspect_screen"
    )

    @Test fun `catalog ids are valid, unique and do not collide with built-in tools`() {
        assertTrue(ToolCatalog.specs.all { ToolSpec.NAME_PATTERN.matches(it.id) })
        assertEquals(ToolCatalog.specs.size, ToolCatalog.specs.map { it.id }.toSet().size)
        assertTrue(ToolCatalog.specs.none { it.id in builtIns })
    }

    @Test fun `sensitive tools require confirmation and read-only tools do not`() {
        fun needs(id: String) = ToolCatalog.specs.first { it.id == id }.confirmation is ConfirmationPolicy.Required
        assertTrue(needs(ToolCatalog.COMPOSE_SMS))
        assertTrue(needs(ToolCatalog.PC_OPEN_APP))
        assertFalse(needs(ToolCatalog.WEB_SEARCH))
        assertFalse(needs(ToolCatalog.PC_STATUS))
    }

    @Test fun `unknown tools are rejected and arbitrary code or shell tools do not exist`() {
        val r = catalogRegistry()
        for (name in listOf("run_shell", "exec", "eval", "run_code", "delete_everything")) assertFalse(r.has(name))
        val out = runBlocking { r.execute("run_shell", JSONObject().put("cmd", "rm -rf /")) }
        assertEquals(ToolStatus.INVALID, out.getString("status"))
        assertFalse(out.getBoolean("success"))
    }

    @Test fun `undeclared arguments are dropped and limits enforced`() {
        val r = catalogRegistry()
        val ok = r.validate("web_search", JSONObject().put("query", "weather").put("shell", "rm -rf /")) as ToolValidation.Ok
        assertFalse(ok.args.has("shell"))
        assertTrue(r.validate("web_search", JSONObject()) is ToolValidation.Rejected)
        assertTrue(r.validate("web_search", JSONObject().put("query", 5)) is ToolValidation.Rejected)
        assertTrue(r.validate("web_search", JSONObject().put("query", "x".repeat(301))) is ToolValidation.Rejected)
        assertTrue(r.validate("web_search", JSONObject().put("query", "   ")) is ToolValidation.Rejected)
        assertEquals("hello world", (r.validate("web_search", JSONObject().put("query", "he\u0000llo\u0007 world")) as ToolValidation.Ok).args.getString("query"))
    }

    @Test fun `enum parameters only accept allowed values`() {
        val r = catalogRegistry()
        assertTrue(r.validate("open_system_screen", JSONObject().put("screen", "WiFi")) is ToolValidation.Ok)
        assertTrue(r.validate("open_system_screen", JSONObject().put("screen", "factory_reset")) is ToolValidation.Rejected)
        assertTrue(r.validate("stage_facebook_text", JSONObject().put("kind", "ad").put("text", "t")) is ToolValidation.Rejected)
    }

    @Test fun `deep research needs two to four distinct queries`() {
        val r = catalogRegistry()
        fun v(vararg q: String) = r.validate("deep_research", JSONObject().put("topic", "t").put("queries", JSONArray(q.toList())))
        assertTrue(v("only one") is ToolValidation.Rejected)
        assertTrue(v("same", "same") is ToolValidation.Rejected)
        assertTrue(v("a", "b", "c", "d", "e") is ToolValidation.Rejected)
        assertTrue(v("a", "b") is ToolValidation.Ok)
    }

    @Test fun `prechecks run before the user is asked to confirm`() {
        val asked = AtomicInteger()
        val r = catalogRegistry(confirmerReturning(ConfirmDecision.CONFIRMED, asked))
        val out = runBlocking { r.execute("compose_sms", JSONObject().put("number", "*#06#").put("message", "hi")) }
        assertEquals(ToolStatus.INVALID, out.getString("status"))
        assertEquals(0, asked.get())
    }

    @Test fun `confirmed sensitive action runs and declined or unavailable ones do not`() {
        val ran = AtomicInteger()
        val handler: ToolHandler = { _, _ -> ran.incrementAndGet(); JSONObject().put("success", true).put("message", "ok") }
        val args = JSONObject().put("number", "+15551234567").put("message", "hello")

        val yes = catalogRegistry(confirmerReturning(ConfirmDecision.CONFIRMED), handler = handler)
        assertEquals(ToolStatus.SUCCEEDED, runBlocking { yes.execute("compose_sms", args) }.getString("status"))
        assertEquals(1, ran.get())

        for ((decision, status) in listOf(
            ConfirmDecision.DECLINED to ToolStatus.DECLINED,
            ConfirmDecision.TIMED_OUT to ToolStatus.DECLINED,
            ConfirmDecision.UNAVAILABLE to ToolStatus.UNAVAILABLE
        )) {
            val r = catalogRegistry(confirmerReturning(decision), handler = handler)
            val out = runBlocking { r.execute("compose_sms", JSONObject(args.toString())) }
            assertEquals(status, out.getString("status"))
            assertFalse(out.getBoolean("success"))
        }
        assertEquals("handler must not run without approval", 1, ran.get())
    }

    @Test fun `no confirmer means sensitive tools never run`() {
        val ran = AtomicInteger()
        val r = catalogRegistry(confirmer = null, handler = { _, _ -> ran.incrementAndGet(); JSONObject().put("success", true) })
        val out = runBlocking { r.execute("pc_open_app", JSONObject().put("app_id", "browser")) }
        assertEquals(ToolStatus.UNAVAILABLE, out.getString("status"))
        assertEquals(0, ran.get())
    }

    @Test fun `missing android permission is reported and the handler is not run`() {
        val ran = AtomicInteger()
        val spec = ToolSpec("needs_perm", "x", emptyList(), permissions = listOf("android.permission.CALL_PHONE"))
        val denied = single(spec, { _, _ -> ran.incrementAndGet(); JSONObject().put("success", true) }, permission = { false })
        val out = runBlocking { denied.execute("needs_perm", JSONObject()) }
        assertEquals(ToolStatus.PERMISSION_DENIED, out.getString("status"))
        assertEquals("android.permission.CALL_PHONE", out.getJSONArray("missing_permissions").getString(0))
        assertEquals(0, ran.get())
    }

    @Test fun `identical successful call inside the window is suppressed, failures are retryable`() {
        var now = 1_000L
        val ran = AtomicInteger()
        val r = single(simpleSpec, { _, _ -> ran.incrementAndGet(); JSONObject().put("success", true).put("message", "m") }, clock = { now })
        val args = JSONObject().put("q", "a")
        assertEquals(ToolStatus.SUCCEEDED, runBlocking { r.execute("do_thing", args) }.getString("status"))
        val dup = runBlocking { r.execute("do_thing", JSONObject(args.toString())) }
        assertEquals(ToolStatus.DUPLICATE, dup.getString("status"))
        assertTrue(dup.getBoolean("success"))
        assertEquals(1, ran.get())
        now += 10_000
        runBlocking { r.execute("do_thing", JSONObject(args.toString())) }
        assertEquals(2, ran.get())

        val failing = AtomicInteger()
        val r2 = single(simpleSpec, { _, _ -> failing.incrementAndGet(); JSONObject().put("success", false).put("message", "no") })
        runBlocking { r2.execute("do_thing", args); r2.execute("do_thing", JSONObject(args.toString())) }
        assertEquals(2, failing.get())
    }

    @Test fun `simultaneous identical calls run once`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val ran = AtomicInteger()
        val r = single(simpleSpec, { _, _ -> ran.incrementAndGet(); gate.await(); JSONObject().put("success", true) })
        val first = async { r.execute("do_thing", JSONObject().put("q", "a")) }
        delay(100)
        val second = r.execute("do_thing", JSONObject().put("q", "a"))
        assertEquals(ToolStatus.DUPLICATE, second.getString("status"))
        gate.complete(Unit)
        assertEquals(ToolStatus.SUCCEEDED, first.await().getString("status"))
        assertEquals(1, ran.get())
    }

    @Test fun `slow tools time out with a structured result`() {
        val spec = ToolSpec("slow_tool", "x", emptyList(), timeoutMs = 1_000L)
        val r = single(spec, { _, _ -> delay(10_000); JSONObject().put("success", true) })
        val out = runBlocking { r.execute("slow_tool", JSONObject()) }
        assertEquals(ToolStatus.TIMEOUT, out.getString("status"))
        assertFalse(out.getBoolean("success"))
    }

    @Test fun `cancelAll cancels running tools and reports CANCELLED`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val spec = ToolSpec("long_tool", "x", emptyList(), timeoutMs = 30_000L)
        val r = single(spec, { _, _ -> started.complete(Unit); delay(20_000); JSONObject().put("success", true) })
        val call = async { r.execute("long_tool", JSONObject()) }
        started.await()
        r.cancelAll()
        assertEquals(ToolStatus.CANCELLED, call.await().getString("status"))
    }

    @Test fun `handler exceptions become failures without leaking details`() {
        val r = catalogRegistry(handler = { _, _ -> throw IllegalStateException("secret internal detail") })
        val out = runBlocking { r.execute("web_search", JSONObject().put("query", "x")) }
        assertEquals(ToolStatus.FAILED, out.getString("status"))
        assertFalse(out.getString("message").contains("secret"))
    }

    @Test fun `progress and finish events are emitted`() {
        val events = mutableListOf<ToolEvent>()
        val r = catalogRegistry(events = events, handler = { _, ctx -> ctx.progress("working"); JSONObject().put("success", true).put("message", "fine") })
        runBlocking { r.execute("web_search", JSONObject().put("query", "x")) }
        assertTrue(events.any { it is ToolEvent.Progress && it.message == "working" })
        val finished = events.filterIsInstance<ToolEvent.Finished>().single()
        assertEquals(ToolStatus.SUCCEEDED, finished.status)
        assertEquals("✔ fine", ToolEvents.describe(finished))
        assertEquals(null, ToolEvents.describe(ToolEvent.Started("x")))
    }

    @Test fun `registry refuses handlers or specs that are not allowlisted together`() {
        val extra = ToolCatalog.specs.associate { it.id to okHandler } + ("rogue_tool" to okHandler)
        assertTrue(try { ToolRegistry(ToolCatalog.specs, extra); false } catch (_: IllegalArgumentException) { true })
        assertTrue(try { ToolRegistry(ToolCatalog.specs, emptyMap()); false } catch (_: IllegalArgumentException) { true })
    }

    @Test fun `declarations describe every spec including enums and arrays`() {
        val decls = ToolCatalog.declarations()
        assertEquals(ToolCatalog.specs.map { it.id }, decls.map { it.getString("name") })
        val research = decls.first { it.getString("name") == "deep_research" }
        assertEquals("ARRAY", research.getJSONObject("parameters").getJSONObject("properties").getJSONObject("queries").getString("type"))
        val screen = decls.first { it.getString("name") == "open_system_screen" }
        assertTrue(screen.getJSONObject("parameters").getJSONObject("properties").getJSONObject("screen").getJSONArray("enum").length() > 5)
    }

    @Test fun `stock indicator tool validates symbol indicator and period before running`() {
        val ran = AtomicInteger()
        val r = catalogRegistry(handler = { _, _ -> ran.incrementAndGet(); JSONObject().put("success", true) })
        fun run(vararg kv: Pair<String, String>) = runBlocking { r.execute("stock_indicator", JSONObject().also { j -> kv.forEach { j.put(it.first, it.second) } }) }
        assertEquals(ToolStatus.INVALID, run("symbol" to "AAPL&x=1", "indicator" to "rsi").getString("status"))
        assertEquals(ToolStatus.INVALID, run("symbol" to "AAPL", "indicator" to "macd").getString("status"))
        assertEquals(ToolStatus.INVALID, run("symbol" to "AAPL", "indicator" to "sma", "period" to "1").getString("status"))
        assertEquals(ToolStatus.INVALID, run("symbol" to "AAPL", "indicator" to "sma", "period" to "abc").getString("status"))
        assertEquals(0, ran.get())
        assertEquals(ToolStatus.SUCCEEDED, run("symbol" to "AAPL", "indicator" to "rsi", "period" to "14").getString("status"))
        assertEquals(1, ran.get())
        assertFalse(ToolCatalog.specs.first { it.id == ToolCatalog.STOCK_INDICATOR }.confirmation is ConfirmationPolicy.Required)
    }
}
