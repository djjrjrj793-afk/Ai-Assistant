package com.jarvis.assistant.network

import com.jarvis.assistant.network.SessionHandover.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionHandoverTest {
    private var now = 10_000L
    private val h = SessionHandover { now }

    @Test fun `idle session switches immediately on goAway`() {
        assertEquals(Action.SWITCH_NOW, h.onGoAway(50_000L).action)
    }

    @Test fun `pending tool call delays the switch until it is answered`() {
        h.onToolCall("a")
        val d = h.onGoAway(50_000L)
        assertEquals(Action.WAIT, d.action)
        assertEquals(47_000L, d.waitMs)

        now += 10_000
        assertEquals(37_000L, h.evaluate().waitMs)

        assertTrue(h.onToolResponse("a"))
        h.onTurnEnded()
        assertEquals(Action.SWITCH_NOW, h.evaluate().action)
    }

    @Test fun `switch is forced before the deadline and unanswered calls are reported`() {
        h.onToolCall("a")
        h.onGoAway(50_000L)
        now += 47_000
        assertEquals(Action.SWITCH_NOW, h.evaluate().action)
        val end = h.endSession()
        assertEquals(listOf("a"), end.abandonedCalls)
        assertTrue(end.goAwayReceived)
    }

    @Test fun `deadline inside the safety margin switches immediately even with work pending`() {
        h.onToolCall("a")
        assertEquals(Action.SWITCH_NOW, h.onGoAway(2_000L).action)
        assertEquals(Action.SWITCH_NOW, h.evaluate().action)
    }

    @Test fun `goAway without timeLeft uses the conservative default`() {
        h.onToolCall("a")
        val d = h.onGoAway(null)
        assertEquals(Action.WAIT, d.action)
        assertEquals(ReconnectPolicy.GO_AWAY_DEFAULT_TIME_LEFT_MS - ReconnectPolicy.HANDOVER_SAFETY_MS, d.waitMs)
    }

    @Test fun `a later goAway never extends the deadline but an earlier one tightens it`() {
        h.onToolCall("a")
        assertEquals(7_000L, h.onGoAway(10_000L).waitMs)
        assertEquals(7_000L, h.onGoAway(60_000L).waitMs)
        assertEquals(2_000L, h.onGoAway(5_000L).waitMs)
    }

    @Test fun `active turn delays the switch until turn end`() {
        h.onTurnActivity()
        assertEquals(Action.WAIT, h.onGoAway(50_000L).action)
        assertEquals(Action.SWITCH_NOW, h.onTurnEnded().action)
    }

    @Test fun `a stale turn does not block the switch`() {
        h.onTurnActivity()
        val d = h.onGoAway(50_000L)
        assertEquals(Action.WAIT, d.action)
        assertEquals(ReconnectPolicy.TURN_STALE_MS, d.waitMs)
        now += ReconnectPolicy.TURN_STALE_MS
        assertEquals(Action.SWITCH_NOW, h.evaluate().action)
    }

    @Test fun `tool calls cancelled by the server are no longer waited for`() {
        h.onToolCall("a")
        h.onGoAway(50_000L)
        h.onToolCancelled(listOf("a"))
        assertEquals(0, h.outstandingCount())
        assertEquals(Action.SWITCH_NOW, h.onTurnEnded().action)
        assertTrue(h.endSession().abandonedCalls.isEmpty())
    }

    @Test fun `responses for unknown or already answered calls are rejected`() {
        h.onToolCall("a")
        assertFalse(h.onToolResponse("zzz"))
        assertTrue(h.onToolResponse("a"))
        assertFalse(h.onToolResponse("a"))
    }

    @Test fun `responses for a previous session are rejected after endSession`() {
        h.onToolCall("old")
        h.endSession()
        assertFalse(h.onToolResponse("old"))
    }

    @Test fun `renewal waits at most the grace period and is not a goAway`() {
        h.onToolCall("a")
        val d = h.requestRenewal()
        assertEquals(Action.WAIT, d.action)
        assertEquals(ReconnectPolicy.RENEWAL_GRACE_MS, d.waitMs)
        assertFalse(h.endSession().goAwayReceived)
    }

    @Test fun `nothing happens when no handover was requested`() {
        assertEquals(Action.NONE, h.evaluate().action)
        assertEquals(Action.NONE, h.onToolCall("a").action)
        assertEquals(Action.NONE, h.onTurnEnded().action)
        assertNull(h.remainingMs())
    }

    @Test fun `endSession resets all state`() {
        h.onToolCall("a")
        h.onGoAway(50_000L)
        h.endSession()
        assertFalse(h.isActive())
        assertEquals(Action.NONE, h.evaluate().action)
        assertEquals(0, h.outstandingCount())
    }

    @Test fun `remaining time counts down`() {
        h.onGoAway(50_000L)
        now += 10_000
        assertEquals(40_000L, h.remainingMs())
        now += 100_000
        assertEquals(0L, h.remainingMs())
    }
}
