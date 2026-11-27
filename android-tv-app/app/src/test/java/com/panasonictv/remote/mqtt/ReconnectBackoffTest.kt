package com.panasonictv.remote.mqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReconnectBackoffTest {

    @Test
    fun growsExponentiallyUpToMaxCap() {
        val backoff = ReconnectBackoff(
            initialDelayMs = 2_000L,
            maxDelayMs = 60_000L,
            maxJitterMs = 0L,
            random = Random(0)
        )
        assertEquals(2_000L, backoff.nextDelayMs())
        assertEquals(4_000L, backoff.nextDelayMs())
        assertEquals(8_000L, backoff.nextDelayMs())
        assertEquals(16_000L, backoff.nextDelayMs())
        assertEquals(32_000L, backoff.nextDelayMs())
        assertEquals(60_000L, backoff.nextDelayMs())
        assertEquals(60_000L, backoff.nextDelayMs())

        backoff.reset()
        assertEquals(0, backoff.currentAttempt())
        assertEquals(2_000L, backoff.nextDelayMs())
    }

    @Test
    fun addsBoundedJitter() {
        val backoff = ReconnectBackoff(
            initialDelayMs = 2_000L,
            maxDelayMs = 60_000L,
            maxJitterMs = 1_500L,
            random = Random(42)
        )
        val delay = backoff.nextDelayMs()
        assertTrue(delay in 2_000L..3_500L)
    }
}
