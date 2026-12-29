package local.monitor.hushlink.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryDecisionEngineTest {

    private val defaultConfig = CryDecisionConfig(
        cryThreshold = 0.40f,
        cooldownSeconds = 45
    )

    @Test
    fun singleWindowAboveThresholdDoesNotTrigger() {
        val now = 1_000L
        val engine = CryDecisionEngine { now }

        assertNull(engine.recordCryWindow(0.75f, defaultConfig))
        assertNull(engine.recordCryWindow(0.10f, defaultConfig))
        assertNull(engine.recordCryWindow(0.10f, defaultConfig))
    }

    @Test
    fun twoConsecutiveWindowsTriggerCryAlert() {
        val now = 1_000L
        val engine = CryDecisionEngine { now }

        assertNull(engine.recordCryWindow(0.55f, defaultConfig))
        val trigger = engine.recordCryWindow(0.62f, defaultConfig)
        assertNotNull(trigger)
        assertEquals(0.62f, trigger!!.confidence, 0.001f)
    }

    @Test
    fun twoOfThreeWindowsWithGapTriggerCryAlert() {
        val now = 1_000L
        val engine = CryDecisionEngine { now }

        assertNull(engine.recordCryWindow(0.45f, defaultConfig)) // hit
        assertNull(engine.recordCryWindow(0.15f, defaultConfig)) // miss
        val trigger = engine.recordCryWindow(0.80f, defaultConfig) // hit (2 of last 3)
        assertNotNull(trigger)
        assertEquals(0.80f, trigger!!.confidence, 0.001f)
    }

    @Test
    fun hitPushedOutOfThreeWindowBufferDoesNotTrigger() {
        val now = 1_000L
        val engine = CryDecisionEngine { now }

        assertNull(engine.recordCryWindow(0.50f, defaultConfig)) // [T]
        assertNull(engine.recordCryWindow(0.10f, defaultConfig)) // [T, F]
        assertNull(engine.recordCryWindow(0.10f, defaultConfig)) // [T, F, F]
        assertNull(engine.recordCryWindow(0.65f, defaultConfig)) // [F, F, T] -> only 1 hit
    }

    @Test
    fun cooldownSuppressesAlertsUntilExpired() {
        var now = 10_000L
        val engine = CryDecisionEngine { now }

        assertNull(engine.recordCryWindow(0.60f, defaultConfig))
        assertNotNull(engine.recordCryWindow(0.70f, defaultConfig))

        // 20 seconds later: still inside 45s cooldown
        now += 20_000L
        assertNull(engine.recordCryWindow(0.80f, defaultConfig))
        assertNull(engine.recordCryWindow(0.85f, defaultConfig))

        // 45 seconds after first alert: cooldown expired
        now = 55_000L
        assertNotNull(engine.recordCryWindow(0.72f, defaultConfig))
    }

    @Test
    fun snoozeSuppressesAlertsUntilExpiredOrCancelled() {
        var now = 0L
        val engine = CryDecisionEngine { now }

        engine.snooze(CryDetectorConfig.DEFAULT_SNOOZE_DURATION_MS)
        assertTrue(engine.isSnoozed())
        assertEquals(300_000L, engine.remainingSnoozeMs())

        assertNull(engine.recordCryWindow(0.90f, defaultConfig))
        assertNull(engine.recordCryWindow(0.95f, defaultConfig))

        // 4m59s later: still snoozed
        now = 299_000L
        assertTrue(engine.isSnoozed())
        assertNull(engine.recordCryWindow(0.95f, defaultConfig))

        // After 5 minutes: snooze auto-expires
        now = 300_000L
        assertFalse(engine.isSnoozed())
        assertNotNull(engine.recordCryWindow(0.77f, defaultConfig))

        // Cancel snooze explicitly
        now = 400_000L
        engine.snooze()
        assertTrue(engine.isSnoozed())
        engine.cancelSnooze()
        assertFalse(engine.isSnoozed())
        assertNull(engine.recordCryWindow(0.60f, defaultConfig))
        assertNotNull(engine.recordCryWindow(0.66f, defaultConfig))
    }
}
