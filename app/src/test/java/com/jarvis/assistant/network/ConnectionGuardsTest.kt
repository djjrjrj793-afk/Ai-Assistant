package com.jarvis.assistant.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ConnectionGuardsTest {
    @Test fun `gate allows one owner at a time`() {
        val gate = ReconnectGate()
        assertTrue(gate.tryAcquire())
        assertFalse(gate.tryAcquire())
        assertTrue(gate.isHeld())
        gate.release()
        assertTrue(gate.tryAcquire())
    }

    @Test fun `concurrent reconnect requests produce exactly one winner`() {
        val gate = ReconnectGate()
        val winners = AtomicInteger(0)
        val start = CountDownLatch(1)
        val done = CountDownLatch(32)
        repeat(32) {
            Thread {
                start.await()
                if (gate.tryAcquire()) winners.incrementAndGet()
                done.countDown()
            }.start()
        }
        start.countDown()
        done.await()
        assertEquals(1, winners.get())
    }

    @Test fun `only the first end event of the current socket is processed`() {
        val g = SocketGenerations()
        val first = g.next()
        assertTrue(g.claimEnd(first))
        assertFalse(g.claimEnd(first)) // duplicate onClosed/onFailure for the same socket
    }

    @Test fun `callbacks of a replaced socket are stale`() {
        val g = SocketGenerations()
        val old = g.next()
        val replacement = g.next()
        assertFalse(g.isCurrent(old))
        assertFalse(g.claimEnd(old))
        assertTrue(g.isCurrent(replacement))
        assertTrue(g.claimEnd(replacement))
    }

    @Test fun `intentional disconnect invalidates every socket`() {
        val g = SocketGenerations()
        val s = g.next()
        g.invalidateAll()
        assertFalse(g.isCurrent(s))
        assertFalse(g.claimEnd(s))
    }

    @Test fun `duplicate end events for one socket schedule exactly one reconnect`() {
        val g = SocketGenerations()
        val gate = ReconnectGate()
        var reconnects = 0
        val socket = g.next()

        fun onEnded() {
            if (!g.claimEnd(socket)) return
            gate.release() // this attempt is over
            if (gate.tryAcquire()) reconnects++
        }
        onEnded()
        onEnded() // e.g. onFailure followed by onClosed
        assertEquals(1, reconnects)
    }

    @Test fun `unexpected close racing a handover does not start a second connection`() {
        val gate = ReconnectGate()
        var connections = 0
        // handover owns the connection
        assertTrue(gate.tryAcquire())
        // an unexpected-close reconnect request arrives meanwhile
        if (gate.tryAcquire()) connections++
        assertEquals(0, connections)
        // handover finishes (LIVE) and releases
        gate.release()
        assertTrue(gate.tryAcquire())
    }
}
