package local.monitor.hushlink.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SustainedNoiseTrackerTest {

    private val config = CryDecisionConfig(
        sustainedNoiseEnabled = true,
        sustainedNoiseThresholdDbfs = -22f,
        cooldownSeconds = 45
    )

    @Test
    fun triggersAfterThreeSecondsOfContinuousLoudNoise() {
        var now = 0L
        val engine = CryDecisionEngine { now }

        repeat(29) {
            now += 100L
            assertNull(engine.recordNoiseChunk(rmsDbfs = -18f, chunkDurationMs = 100L, config = config))
        }
        now += 100L
        val trigger = engine.recordNoiseChunk(rmsDbfs = -16f, chunkDurationMs = 100L, config = config)
        assertNotNull(trigger)
        assertEquals(-16f, trigger!!.rmsDbfs, 0.001f)
    }

    @Test
    fun toleratesBriefDipUnder300Ms() {
        var now = 0L
        val engine = CryDecisionEngine { now }

        // 2.0s loud
        repeat(20) {
            now += 100L
            assertNull(engine.recordNoiseChunk(-15f, 100L, config))
        }
        // 200ms brief dip (< 300ms tolerance)
        repeat(2) {
            now += 100L
            assertNull(engine.recordNoiseChunk(-35f, 100L, config))
        }
        // 1.0s more loud -> reaches 3.0s accumulated loud duration and fires
        repeat(9) {
            now += 100L
            assertNull(engine.recordNoiseChunk(-15f, 100L, config))
        }
        now += 100L
        assertNotNull(engine.recordNoiseChunk(-15f, 100L, config))
    }

    @Test
    fun resetsAfterSilenceOf300MsOrMore() {
        var now = 0L
        val engine = CryDecisionEngine { now }

        // 2.5s loud
        repeat(25) {
            now += 100L
            assertNull(engine.recordNoiseChunk(-18f, 100L, config))
        }
        // 300ms silence -> resets tracker
        repeat(3) {
            now += 100L
            assertNull(engine.recordNoiseChunk(-40f, 100L, config))
        }
        // Another 2.9s loud should NOT trigger yet
        repeat(29) {
            now += 100L
            assertNull(engine.recordNoiseChunk(-18f, 100L, config))
        }
        // 30th loud chunk hits 3.0s fresh and triggers
        now += 100L
        assertNotNull(engine.recordNoiseChunk(-18f, 100L, config))
    }

    @Test
    fun disabledFallbackNeverTriggers() {
        var now = 0L
        val engine = CryDecisionEngine { now }
        val disabled = config.copy(sustainedNoiseEnabled = false)

        repeat(60) {
            now += 100L
            assertNull(engine.recordNoiseChunk(-5f, 100L, disabled))
        }
    }

    @Test
    fun outdoorModeSuppressesWindNoiseWhileKeepingCryDetectionActive() {
        var now = 0L
        val engine = CryDecisionEngine { now }
        val outdoorConfig = config.copy(outdoorModeEnabled = true)

        // 5 seconds of loud wind should NOT trigger Sustained Loud Noise
        repeat(50) {
            now += 100L
            assertNull(
                engine.recordNoiseChunk(
                    rmsDbfs = -14f,
                    chunkDurationMs = 100L,
                    config = outdoorConfig,
                    isWindSuppressed = true
                )
            )
        }

        // Cry detection must STILL trigger normally in Outdoor Mode during wind
        assertNull(engine.recordCryWindow(0.60f, outdoorConfig))
        val cryTrigger = engine.recordCryWindow(0.75f, outdoorConfig)
        assertNotNull(cryTrigger)
        assertEquals(0.75f, cryTrigger!!.confidence, 0.001f)
    }
}
