package local.monitor.hushlink.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinRateLimiterTest {

    @Test
    fun locksOutAfterFifthFailurePerClientOnly() {
        var now = 0L
        val limiter = PinRateLimiter(maxFailures = 5, lockoutDurationMs = 30_000L) { now }

        repeat(4) {
            assertFalse(limiter.recordFailure("192.168.1.10"))
            assertFalse(limiter.isLockedOut("192.168.1.10"))
        }
        assertTrue(limiter.recordFailure("192.168.1.10"))
        assertTrue(limiter.isLockedOut("192.168.1.10"))
        assertEquals(30L, limiter.remainingLockoutSeconds("192.168.1.10"))

        // Other clients are not affected
        assertFalse(limiter.isLockedOut("192.168.1.11"))
    }

    @Test
    fun lockoutExpiresAutomaticallyAfterDuration() {
        var now = 1_000L
        val limiter = PinRateLimiter(maxFailures = 5, lockoutDurationMs = 30_000L) { now }

        repeat(5) { limiter.recordFailure("192.168.1.10") }
        assertTrue(limiter.isLockedOut("192.168.1.10"))

        now = 30_999L
        assertTrue(limiter.isLockedOut("192.168.1.10"))

        now = 31_000L
        assertFalse(limiter.isLockedOut("192.168.1.10"))
        assertEquals(0L, limiter.remainingLockoutSeconds("192.168.1.10"))
    }

    @Test
    fun successResetsFailureCounter() {
        val limiter = PinRateLimiter(maxFailures = 5, lockoutDurationMs = 30_000L) { 0L }

        repeat(4) { assertFalse(limiter.recordFailure("192.168.1.10")) }
        limiter.recordSuccess("192.168.1.10")

        // Needs 5 fresh failures again after a successful login
        repeat(4) { assertFalse(limiter.recordFailure("192.168.1.10")) }
        assertFalse(limiter.isLockedOut("192.168.1.10"))
    }
}
