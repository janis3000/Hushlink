package local.monitor.hushlink.audio

/**
 * Pure JVM decision engine encapsulating:
 * - 2-of-3 consecutive-window cry confirmation ring buffer
 * - Sustained-noise continuous duration tracker (3.0s trigger, <300ms dip tolerance)
 * - Alert cooldown suppression
 * - 5-minute snooze management
 */
class CryDecisionEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()

    // Rolling ring buffer of last 3 classification windows
    private val windowHits = BooleanArray(CryDetectorConfig.WINDOW_RING_SIZE)
    private var windowWriteIndex = 0
    private var windowCount = 0

    // Sustained-noise fallback state
    private var loudAccumulatedMs = 0L
    private var briefDipMs = 0L

    // Cooldown & Snooze state
    private var lastAlertAtMs: Long? = null
    private var snoozedUntilMs: Long = 0L

    fun recordCryWindow(cryScore: Float, config: CryDecisionConfig): CryAlertTrigger.BabyCry? {
        synchronized(lock) {
            val isHit = cryScore >= config.cryThreshold
            windowHits[windowWriteIndex] = isHit
            windowWriteIndex = (windowWriteIndex + 1) % windowHits.size
            if (windowCount < windowHits.size) {
                windowCount++
            }

            var hits = 0
            for (i in 0 until windowCount) {
                if (windowHits[i]) hits++
            }

            if (hits >= CryDetectorConfig.REQUIRED_WINDOWS_FOR_CRY) {
                val now = clockMs()
                if (canFireAlert(now, config.cooldownSeconds)) {
                    clearWindowBuffer()
                    lastAlertAtMs = now
                    return CryAlertTrigger.BabyCry(confidence = cryScore)
                }
            }
            return null
        }
    }

    fun recordNoiseChunk(
        rmsDbfs: Float,
        chunkDurationMs: Long,
        config: CryDecisionConfig,
        isWindSuppressed: Boolean = false
    ): CryAlertTrigger.SustainedNoise? {
        synchronized(lock) {
            if (!config.sustainedNoiseEnabled || chunkDurationMs <= 0L) {
                loudAccumulatedMs = 0L
                briefDipMs = 0L
                return null
            }

            if (config.outdoorModeEnabled && isWindSuppressed) {
                loudAccumulatedMs = 0L
                briefDipMs = 0L
                return null
            }

            if (rmsDbfs >= config.sustainedNoiseThresholdDbfs) {
                briefDipMs = 0L
                loudAccumulatedMs += chunkDurationMs
                if (loudAccumulatedMs >= CryDetectorConfig.SUSTAINED_NOISE_TRIGGER_MS) {
                    val now = clockMs()
                    loudAccumulatedMs = 0L
                    briefDipMs = 0L
                    if (canFireAlert(now, config.cooldownSeconds)) {
                        lastAlertAtMs = now
                        return CryAlertTrigger.SustainedNoise(rmsDbfs = rmsDbfs)
                    }
                }
            } else if (loudAccumulatedMs > 0L) {
                briefDipMs += chunkDurationMs
                if (briefDipMs >= CryDetectorConfig.SUSTAINED_NOISE_DIP_TOLERANCE_MS) {
                    loudAccumulatedMs = 0L
                    briefDipMs = 0L
                }
            }
            return null
        }
    }

    fun snooze(durationMs: Long = CryDetectorConfig.DEFAULT_SNOOZE_DURATION_MS) {
        synchronized(lock) {
            snoozedUntilMs = clockMs() + durationMs.coerceAtLeast(0L)
        }
    }

    fun cancelSnooze() {
        synchronized(lock) {
            snoozedUntilMs = 0L
        }
    }

    fun remainingSnoozeMs(): Long {
        synchronized(lock) {
            val remaining = snoozedUntilMs - clockMs()
            return if (remaining > 0L) remaining else 0L
        }
    }

    fun isSnoozed(): Boolean = remainingSnoozeMs() > 0L

    fun reset() {
        synchronized(lock) {
            clearWindowBuffer()
            loudAccumulatedMs = 0L
            briefDipMs = 0L
            lastAlertAtMs = null
            snoozedUntilMs = 0L
        }
    }

    private fun canFireAlert(nowMs: Long, cooldownSeconds: Int): Boolean {
        if (nowMs < snoozedUntilMs) return false
        val last = lastAlertAtMs ?: return true
        val cooldownMs = cooldownSeconds.coerceAtLeast(0) * 1_000L
        return (nowMs - last) >= cooldownMs
    }

    private fun clearWindowBuffer() {
        windowHits.fill(false)
        windowWriteIndex = 0
        windowCount = 0
    }
}
