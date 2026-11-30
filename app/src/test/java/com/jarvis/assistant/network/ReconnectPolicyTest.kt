package com.jarvis.assistant.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {
    @Test fun `delay grows exponentially and is capped`() {
        assertEquals(500L, ReconnectPolicy.delayMs(0))
        assertEquals(1_000L, ReconnectPolicy.delayMs(1))
        assertEquals(2_000L, ReconnectPolicy.delayMs(2))
        assertEquals(ReconnectPolicy.MAX_DELAY_MS, ReconnectPolicy.delayMs(50))
        assertEquals(ReconnectPolicy.MAX_DELAY_MS, ReconnectPolicy.delayMs(Int.MAX_VALUE))
    }

    @Test fun `jitter only adds bounded delay and never exceeds the cap`() {
        for (a in 0..12) {
            val base = ReconnectPolicy.delayMs(a, 0.0)
            val jittered = ReconnectPolicy.delayMs(a, 1.0)
            assertTrue(jittered >= base)
            assertTrue(jittered <= ReconnectPolicy.MAX_DELAY_MS)
        }
    }

    @Test fun `negative attempts and out-of-range jitter are safe`() {
        assertEquals(500L, ReconnectPolicy.delayMs(-3, -1.0))
        assertTrue(ReconnectPolicy.delayMs(0, 99.0) <= 625L)
    }

    @Test fun `goAway switch delay leaves the safety margin before the deadline`() {
        assertEquals(47_000L, ReconnectPolicy.goAwaySwitchDelayMs(50_000L))
        assertEquals(0L, ReconnectPolicy.goAwaySwitchDelayMs(ReconnectPolicy.HANDOVER_SAFETY_MS))
        assertEquals(0L, ReconnectPolicy.goAwaySwitchDelayMs(1_000L))
        assertEquals(0L, ReconnectPolicy.goAwaySwitchDelayMs(-5L))
        assertEquals(
            ReconnectPolicy.GO_AWAY_DEFAULT_TIME_LEFT_MS - ReconnectPolicy.HANDOVER_SAFETY_MS,
            ReconnectPolicy.goAwaySwitchDelayMs(null)
        )
    }

    @Test fun `first retry after an announced goAway is immediate then backs off normally`() {
        assertEquals(0L, ReconnectPolicy.nextDelayMs(0, 0.0, goAwayExpected = true))
        assertEquals(0L, ReconnectPolicy.nextDelayMs(-1, 0.0, goAwayExpected = true))
        assertEquals(1_000L, ReconnectPolicy.nextDelayMs(1, 0.0, goAwayExpected = true))
        assertEquals(500L, ReconnectPolicy.nextDelayMs(0, 0.0, goAwayExpected = false))
    }
}
