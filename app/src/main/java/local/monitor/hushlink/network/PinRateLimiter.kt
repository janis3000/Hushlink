package local.monitor.hushlink.network

/**
 * Per-client failed PIN attempt rate limiter to defend against online PIN guessing.
 */
class PinRateLimiter(
    private val maxFailures: Int = DEFAULT_MAX_FAILURES,
    private val lockoutDurationMs: Long = DEFAULT_LOCKOUT_DURATION_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry(
        var failureCount: Int = 0,
        var lockedUntilMs: Long = 0L
    )

    private val entries = HashMap<String, Entry>()

    @Synchronized
    fun isLockedOut(clientId: String): Boolean {
        val entry = entries[clientId] ?: return false
        if (entry.lockedUntilMs <= 0L) return false
        val now = clockMs()
        if (now >= entry.lockedUntilMs) {
            entries.remove(clientId)
            return false
        }
        return true
    }

    @Synchronized
    fun remainingLockoutSeconds(clientId: String): Long {
        val entry = entries[clientId] ?: return 0L
        val remainingMs = entry.lockedUntilMs - clockMs()
        if (remainingMs <= 0L) {
            entries.remove(clientId)
            return 0L
        }
        return (remainingMs + 999L) / 1_000L
    }

    @Synchronized
    fun recordFailure(clientId: String): Boolean {
        val now = clockMs()
        val entry = entries.getOrPut(clientId) { Entry() }
        if (entry.lockedUntilMs > 0L && now >= entry.lockedUntilMs) {
            entry.failureCount = 0
            entry.lockedUntilMs = 0L
        }
        entry.failureCount++
        if (entry.failureCount >= maxFailures) {
            entry.lockedUntilMs = now + lockoutDurationMs
            return true
        }
        return false
    }

    @Synchronized
    fun recordSuccess(clientId: String) {
        entries.remove(clientId)
    }

    companion object {
        const val DEFAULT_MAX_FAILURES = 5
        const val DEFAULT_LOCKOUT_DURATION_MS = 30_000L
    }
}
