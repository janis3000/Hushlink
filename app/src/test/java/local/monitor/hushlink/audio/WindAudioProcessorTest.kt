package local.monitor.hushlink.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class WindAudioProcessorTest {

    private fun generateSine(freqHz: Double, amplitude: Double, samples: Int): ShortArray {
        val sr = AudioMath.SAMPLE_RATE_HZ.toDouble()
        return ShortArray(samples) { i ->
            (amplitude * sin(2.0 * PI * freqHz * i / sr)).toInt().toShort()
        }
    }

    @Test
    fun attenuatesLowFrequencyWindRumbleAndDetectsWind() {
        val processor = WindAudioProcessor()
        // Warm up filter state on first chunk (60 Hz wind rumble at high amplitude)
        val chunk1 = generateSine(freqHz = 60.0, amplitude = 16_000.0, samples = AudioMath.CHUNK_SAMPLES)
        processor.processChunk(chunk1, nowMs = 0L)

        val result = processor.processChunk(chunk1, nowMs = 100L)
        val attenuationDb = result.rawRmsDbfs - result.filteredRmsDbfs

        assertTrue("Expected >20 dB attenuation at 60 Hz, got $attenuationDb dB", attenuationDb > 20f)
        assertTrue("Expected wind to be detected on 60 Hz rumble", result.isWindDetected)
        assertTrue("Expected high low-frequency energy ratio, got ${result.lowFreqEnergyRatio}", result.lowFreqEnergyRatio > 0.9f)
    }

    @Test
    fun preservesBabyCryBandWithoutTriggeringWind() {
        val processor = WindAudioProcessor()
        // 1,000 Hz tone represents dominant baby cry harmonics
        val cryChunk = generateSine(freqHz = 1_000.0, amplitude = 10_000.0, samples = AudioMath.CHUNK_SAMPLES)
        processor.processChunk(cryChunk, nowMs = 0L)

        val result = processor.processChunk(cryChunk, nowMs = 100L)
        val lossDb = result.rawRmsDbfs - result.filteredRmsDbfs

        assertTrue("Expected <1.5 dB loss at 1,000 Hz, got $lossDb dB", lossDb < 1.5f)
        assertFalse("1,000 Hz tone should not trigger wind detection", result.isWindDetected)
    }

    @Test
    fun mixedWindAndCryRetainsCryEnergy() {
        val processor = WindAudioProcessor()
        val sr = AudioMath.SAMPLE_RATE_HZ.toDouble()
        val mixed = ShortArray(AudioMath.CHUNK_SAMPLES) { i ->
            val wind = 14_000.0 * sin(2.0 * PI * 60.0 * i / sr)
            val cry = 6_000.0 * sin(2.0 * PI * 1_000.0 * i / sr)
            (wind + cry).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        val pureCry = generateSine(freqHz = 1_000.0, amplitude = 6_000.0, samples = AudioMath.CHUNK_SAMPLES)
        val pureCryRms = AudioMath.computeRmsDbfs(pureCry)

        // Settle filter state
        processor.processChunk(mixed, nowMs = 0L)
        val result = processor.processChunk(mixed, nowMs = 100L)

        assertTrue("Mixed wind should still be detected", result.isWindDetected)
        assertEquals(
            "Filtered mixed signal should retain ~1 kHz cry energy",
            pureCryRms,
            result.filteredRmsDbfs,
            1.5f
        )
    }

    @Test
    fun windHoldPersistsBrieflyDuringGusts() {
        val processor = WindAudioProcessor(holdMs = 2_500L)
        val windChunk = generateSine(freqHz = 60.0, amplitude = 16_000.0, samples = AudioMath.CHUNK_SAMPLES)
        val quietChunk = ShortArray(AudioMath.CHUNK_SAMPLES)

        processor.processChunk(windChunk, nowMs = 0L)
        assertTrue(processor.processChunk(windChunk, nowMs = 100L).isWindDetected)
        assertTrue(processor.processChunk(quietChunk, nowMs = 2_000L).isWindDetected)
        assertFalse(processor.processChunk(quietChunk, nowMs = 2_650L).isWindDetected)
    }
}
