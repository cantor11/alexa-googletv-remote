package com.panasonictv.remote.mqtt

import kotlin.math.min
import kotlin.random.Random

class ReconnectBackoff(
    private val initialDelayMs: Long = 2_000L,
    private val maxDelayMs: Long = 60_000L,
    private val maxJitterMs: Long = 1_500L,
    private val random: Random = Random.Default
) {
    private var attempt: Int = 0

    fun nextDelayMs(): Long {
        val shift = min(attempt, 10)
        val exponential = initialDelayMs shl shift
        val capped = min(exponential, maxDelayMs)
        val jitter = if (maxJitterMs > 0L) random.nextLong(0L, maxJitterMs + 1L) else 0L
        attempt++
        return capped + jitter
    }

    fun reset() {
        attempt = 0
    }

    fun currentAttempt(): Int = attempt
}
