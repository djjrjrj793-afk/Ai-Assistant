package com.jarvis.assistant.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expected values were produced by an independent Python implementation of the same textbook formulas
 * (SMA, SMA-seeded EMA, Wilder RSI) - a cross-implementation check, not published benchmark data.
 */
class IndicatorsTest {
    private val closes = listOf(
        44.34, 44.09, 44.15, 43.61, 44.33, 44.83, 45.10, 45.42, 45.84, 46.08,
        45.89, 46.03, 45.61, 46.28, 46.28, 46.00, 46.03, 46.41, 46.22, 45.64
    )

    @Test fun `sma has nulls before the first full window and exact averages after`() {
        val s = Indicators.sma(closes, 10)
        assertTrue(s.take(9).all { it == null })
        assertEquals(46.039, s.last()!!, 1e-9)
        assertEquals(46.09, Indicators.sma(closes, 3).last()!!, 1e-9)
    }

    @Test fun `ema is seeded with the sma of the first window`() {
        val e = Indicators.ema(closes, 10)
        assertNull(e[8])
        assertEquals(44.779, e[9]!!, 1e-9)
        assertEquals(45.870366, e.last()!!, 1e-6)
    }

    @Test fun `rsi follows Wilder smoothing`() {
        val r = Indicators.rsi(closes, 14)
        assertTrue(r.take(14).all { it == null })
        assertEquals(70.464135, r[14]!!, 1e-6)
        assertEquals(66.249619, r[15]!!, 1e-6)
        assertEquals(57.915021, r.last()!!, 1e-6)
    }

    @Test fun `rsi edge cases are 100 for only gains and 50 for no movement`() {
        assertEquals(100.0, Indicators.rsi((1..15).map { it.toDouble() }, 14).last()!!, 0.0)
        assertEquals(50.0, Indicators.rsi(List(16) { 5.0 }, 14).last()!!, 0.0)
    }

    @Test fun `short histories yield no value instead of a wrong one`() {
        assertNull(Indicators.sma(listOf(1.0, 2.0), 5).last())
        assertNull(Indicators.ema(listOf(1.0, 2.0), 5).last())
        assertNull(Indicators.rsi(List(14) { it.toDouble() }, 14).last())
        assertNotNull(Indicators.rsi(List(15) { it.toDouble() }, 14).last())
    }

    @Test fun `invalid periods are rejected`() {
        for (p in listOf(0, 1, 201)) {
            assertTrue(try { Indicators.sma(closes, p); false } catch (_: IllegalArgumentException) { true })
        }
    }
}
