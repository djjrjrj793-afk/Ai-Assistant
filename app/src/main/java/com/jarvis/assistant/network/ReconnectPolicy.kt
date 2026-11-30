package com.jarvis.assistant.network

/**
 * Exponential backoff for reconnecting the live voice session. Prevents a tight retry loop (battery,
 * quota, log spam) while the network is down, but still reconnects quickly after a brief blip.
 * Also holds the timing constants shared with the server `goAway` handover logic.
 */
object ReconnectPolicy {
    const val BASE_DELAY_MS = 500L
    const val MAX_DELAY_MS = 30_000L

    /** Time reserved before a goAway deadline for closing the old socket, connecting and sending setup. */
    const val HANDOVER_SAFETY_MS = 3_000L

    /** Used when a goAway carries no parseable `timeLeft`: assume the connection is about to end. */
    const val GO_AWAY_DEFAULT_TIME_LEFT_MS = 5_000L

    /** How long a client-initiated renewal may wait for the model/tools to go quiet. */
    const val RENEWAL_GRACE_MS = 10_000L

    /** A turn with no server activity for this long no longer delays a handover. */
    const val TURN_STALE_MS = 8_000L

    /** How long to wait for the old socket's close handshake before cancelling it and moving on. */
    const val CLOSE_WAIT_MS = 1_500L

    /** [attempt] is 0 for the first retry after a successful session. [jitter] is in 0.0..1.0. */
    fun delayMs(attempt: Int, jitter: Double = 0.0): Long {
        val shift = attempt.coerceIn(0, 10)
        val exp = (BASE_DELAY_MS shl shift).coerceAtMost(MAX_DELAY_MS)
        val spread = (exp * 0.25 * jitter.coerceIn(0.0, 1.0)).toLong()
        return (exp + spread).coerceAtMost(MAX_DELAY_MS)
    }

    /**
     * How long to keep using the current session after a goAway before switching: the advertised time
     * left minus [HANDOVER_SAFETY_MS], never negative. 0 means switch immediately.
     */
    fun goAwaySwitchDelayMs(timeLeftMs: Long?): Long =
        ((timeLeftMs ?: GO_AWAY_DEFAULT_TIME_LEFT_MS).coerceAtLeast(0L) - HANDOVER_SAFETY_MS).coerceAtLeast(0L)

    /**
     * Backoff for the next reconnect. When the session ended after the server announced it (goAway), the
     * first retry is immediate because the end was expected, not a failure; later retries back off normally.
     */
    fun nextDelayMs(attempt: Int, jitter: Double, goAwayExpected: Boolean): Long =
        if (goAwayExpected && attempt <= 0) 0L else delayMs(attempt, jitter)
}
