package com.jarvis.assistant.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionResumptionStoreTest {
    private var now = 1_000_000L
    private val storage = MemoryResumptionStorage()
    private val store = SessionResumptionStore(storage) { now }
    private val fp = SessionResumptionStore.fingerprint("models/m", "Puck", "prompt")

    @Test fun `valid resumable update is stored and returned`() {
        assertTrue(store.accept(ResumptionUpdate("h1", true), fp))
        assertEquals("h1", store.validHandle(fp))
    }

    @Test fun `latest handle replaces the previous one`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        store.accept(ResumptionUpdate("h2", true), fp)
        assertEquals("h2", store.validHandle(fp))
    }

    @Test fun `non resumable or empty updates keep the previous handle`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        assertFalse(store.accept(ResumptionUpdate(null, false), fp))
        assertFalse(store.accept(ResumptionUpdate("h2", false), fp))
        assertFalse(store.accept(ResumptionUpdate(null, true), fp))
        assertEquals("h1", store.validHandle(fp))
    }

    @Test fun `malformed handles are rejected`() {
        assertFalse(store.accept(ResumptionUpdate("   ", true), fp))
        assertFalse(store.accept(ResumptionUpdate("has space", true), fp))
        assertFalse(store.accept(ResumptionUpdate("line\nbreak", true), fp))
        assertFalse(store.accept(ResumptionUpdate("x".repeat(SessionResumptionStore.MAX_HANDLE_LENGTH + 1), true), fp))
        assertFalse(store.hasHandle())
    }

    @Test fun `handle expires after the ttl and is cleared`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        now += SessionResumptionStore.HANDLE_TTL_MS
        assertEquals("h1", store.validHandle(fp)) // exactly at the limit is still usable
        now += 1
        assertNull(store.validHandle(fp))
        assertFalse(store.hasHandle())
    }

    @Test fun `handle for a different model voice or prompt is not reused`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        val other = SessionResumptionStore.fingerprint("models/other", "Puck", "prompt")
        assertNull(store.validHandle(other))
        assertFalse(store.hasHandle())
        assertNull(store.validHandle(fp))
    }

    @Test fun `clock moving backwards invalidates the handle`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        now -= 10
        assertNull(store.validHandle(fp))
    }

    @Test fun `invalidate removes the handle`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        store.invalidate()
        assertNull(store.validHandle(fp))
    }

    @Test fun `handle survives a new store instance over the same storage`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        val reopened = SessionResumptionStore(storage) { now + 1_000 }
        assertEquals("h1", reopened.validHandle(fp))
    }

    @Test fun `corrupt stored timestamp is treated as invalid`() {
        store.accept(ResumptionUpdate("h1", true), fp)
        storage.put("saved_at_ms", "not-a-number")
        assertNull(store.validHandle(fp))
    }

    @Test fun `scope fingerprint ignores prompt text but changes with the scope`() {
        val a = SessionResumptionStore.fingerprintForScope("models/m", "Puck", "pari|Jarvis|Sam|auto")
        assertEquals(a, SessionResumptionStore.fingerprintForScope("models/m", "Puck", "pari|Jarvis|Sam|auto"))
        assertTrue(a != SessionResumptionStore.fingerprintForScope("models/m", "Puck", "assistant|Jarvis|Sam|auto"))
        assertTrue(a != SessionResumptionStore.fingerprintForScope("models/m", "Kore", "pari|Jarvis|Sam|auto"))
        // The prompt-hash fingerprint DOES change when the prompt's embedded clock changes - the reason for scopes.
        assertTrue(
            SessionResumptionStore.fingerprint("models/m", "Puck", "Current Date and Time: 10:00:00") !=
                SessionResumptionStore.fingerprint("models/m", "Puck", "Current Date and Time: 10:00:01")
        )
    }
}
