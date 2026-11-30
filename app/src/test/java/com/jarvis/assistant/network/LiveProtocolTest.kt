package com.jarvis.assistant.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Fixtures mirror the wire shapes in the Gemini Live API session-management documentation
 * (goAway.timeLeft is a protobuf Duration string; sessionResumptionUpdate carries newHandle + resumable;
 * setup.sessionResumption carries an optional handle).
 */
class LiveProtocolTest {
    private fun json(s: String) = JSONObject(s)

    // ---- goAway -------------------------------------------------------------

    @Test fun `goAway with timeLeft is parsed to milliseconds`() {
        val info = LiveProtocol.parseGoAway(json("""{"goAway":{"timeLeft":"50s"}}"""))
        assertEquals(GoAwayInfo(50_000L), info)
    }

    @Test fun `goAway timeLeft supports fractional seconds`() {
        assertEquals(3_500L, LiveProtocol.parseGoAway(json("""{"goAway":{"timeLeft":"3.500s"}}"""))?.timeLeftMs)
        assertEquals(500L, LiveProtocol.parseGoAway(json("""{"goAway":{"timeLeft":"0.5s"}}"""))?.timeLeftMs)
    }

    @Test fun `goAway without a usable timeLeft still parses with unknown deadline`() {
        assertEquals(GoAwayInfo(null), LiveProtocol.parseGoAway(json("""{"goAway":{}}""")))
        assertEquals(GoAwayInfo(null), LiveProtocol.parseGoAway(json("""{"goAway":{"timeLeft":"soon"}}""")))
        assertEquals(GoAwayInfo(null), LiveProtocol.parseGoAway(json("""{"goAway":null}""")))
    }

    @Test fun `non goAway messages are not parsed as goAway`() {
        assertNull(LiveProtocol.parseGoAway(json("""{"setupComplete":{}}""")))
        assertNull(LiveProtocol.parseGoAway(json("""{"serverContent":{"turnComplete":true}}""")))
    }

    @Test fun `duration parser accepts only non-negative seconds strings`() {
        assertEquals(0L, LiveProtocol.parseDurationMs("0s"))
        assertEquals(7_000L, LiveProtocol.parseDurationMs(" 7s "))
        assertEquals(0L, LiveProtocol.parseDurationMs("0.0009s"))
        assertNull(LiveProtocol.parseDurationMs("-1s"))
        assertNull(LiveProtocol.parseDurationMs("50"))
        assertNull(LiveProtocol.parseDurationMs("s"))
        assertNull(LiveProtocol.parseDurationMs("abcs"))
        assertNull(LiveProtocol.parseDurationMs(50))
        assertNull(LiveProtocol.parseDurationMs(null))
    }

    @Test fun `absurdly large durations are capped`() {
        assertEquals(24L * 60 * 60 * 1000, LiveProtocol.parseDurationMs("999999999s"))
    }

    // ---- session resumption update -----------------------------------------

    @Test fun `resumption update with handle`() {
        val u = LiveProtocol.parseResumptionUpdate(
            json("""{"sessionResumptionUpdate":{"newHandle":"CiRhYmMxMjM","resumable":true}}""")
        )
        assertEquals(ResumptionUpdate("CiRhYmMxMjM", true), u)
    }

    @Test fun `non resumable update carries no handle`() {
        val u = LiveProtocol.parseResumptionUpdate(json("""{"sessionResumptionUpdate":{"resumable":false}}"""))
        assertEquals(ResumptionUpdate(null, false), u)
    }

    @Test fun `empty handle is treated as missing`() {
        val u = LiveProtocol.parseResumptionUpdate(
            json("""{"sessionResumptionUpdate":{"newHandle":"","resumable":true}}""")
        )
        assertEquals(ResumptionUpdate(null, true), u)
    }

    @Test fun `other messages are not resumption updates`() {
        assertNull(LiveProtocol.parseResumptionUpdate(json("""{"goAway":{"timeLeft":"5s"}}""")))
    }

    // ---- tool call cancellation --------------------------------------------

    @Test fun `tool call cancellation ids`() {
        assertEquals(
            listOf("call-1", "call-2"),
            LiveProtocol.parseToolCancellationIds(json("""{"toolCallCancellation":{"ids":["call-1","call-2"]}}"""))
        )
        assertEquals(emptyList<String>(), LiveProtocol.parseToolCancellationIds(json("""{"toolCallCancellation":{}}""")))
        assertNull(LiveProtocol.parseToolCancellationIds(json("""{"setupComplete":{}}""")))
    }

    // ---- setup message ------------------------------------------------------

    @Test fun `fresh setup enables resumption with an empty config`() {
        val setup = JSONObject().put(
            "setup",
            JSONObject().put("model", "models/test").put(LiveProtocol.KEY_SETUP_RESUMPTION, LiveProtocol.sessionResumptionConfig(null))
        )
        val cfg = setup.getJSONObject("setup").getJSONObject("sessionResumption")
        assertEquals(0, cfg.length())
    }

    @Test fun `reconnect setup carries the stored handle`() {
        val setup = JSONObject().put(
            "setup",
            JSONObject().put("model", "models/test").put(LiveProtocol.KEY_SETUP_RESUMPTION, LiveProtocol.sessionResumptionConfig("handle-abc"))
        )
        assertEquals("handle-abc", setup.getJSONObject("setup").getJSONObject("sessionResumption").getString("handle"))
    }

    @Test fun `blank handle is never sent`() {
        assertFalse(LiveProtocol.sessionResumptionConfig("  ").has("handle"))
        assertFalse(LiveProtocol.sessionResumptionConfig("").has("handle"))
    }

    // ---- invalid handle / unsupported feature fallback ---------------------

    @Test fun `close before setup with a handle drops the handle`() {
        assertEquals(
            ResumptionFailure.DROP_HANDLE_RETRY_FRESH,
            ResumptionFailurePolicy.classify(handleSent = true, setupCompleted = false, closeCode = 1007, reason = "Invalid session handle")
        )
        assertEquals(
            ResumptionFailure.DROP_HANDLE_RETRY_FRESH,
            ResumptionFailurePolicy.classify(handleSent = true, setupCompleted = false, closeCode = 1011, reason = "")
        )
    }

    @Test fun `close after setupComplete never blames the handle`() {
        assertEquals(
            ResumptionFailure.UNRELATED,
            ResumptionFailurePolicy.classify(handleSent = true, setupCompleted = true, closeCode = 1011, reason = "internal")
        )
    }

    @Test fun `normal close is unrelated`() {
        assertEquals(
            ResumptionFailure.UNRELATED,
            ResumptionFailurePolicy.classify(handleSent = true, setupCompleted = false, closeCode = 1000, reason = "")
        )
    }

    @Test fun `fresh setup rejected for the resumption field disables resumption`() {
        assertEquals(
            ResumptionFailure.UNSUPPORTED_RETRY_WITHOUT,
            ResumptionFailurePolicy.classify(
                handleSent = false, setupCompleted = false, closeCode = 1007,
                reason = "Unknown name \"sessionResumption\" at 'setup'"
            )
        )
    }

    @Test fun `unrelated rejection of a fresh setup is left to normal handling`() {
        assertEquals(
            ResumptionFailure.UNRELATED,
            ResumptionFailurePolicy.classify(handleSent = false, setupCompleted = false, closeCode = 1008, reason = "model not found")
        )
    }
}
