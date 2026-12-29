package local.monitor.hushlink.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sqrt

object AudioMath {
    const val SAMPLE_RATE_HZ = 16_000
    const val CHUNK_SAMPLES = 1_600 // 100 ms at 16 kHz
    const val CHUNK_BYTES = CHUNK_SAMPLES * 2
    const val YAMNET_WINDOW_SAMPLES = 15_600 // 975 ms at 16 kHz
    const val MIN_DBFS = -90f
    const val MAX_DBFS = 0f

    fun pcm16LeToShorts(bytes: ByteArray, length: Int = bytes.size): ShortArray {
        val sampleCount = length / 2
        val shorts = ShortArray(sampleCount)
        var byteIndex = 0
        for (i in 0 until sampleCount) {
            val lo = bytes[byteIndex].toInt() and 0xFF
            val hi = bytes[byteIndex + 1].toInt()
            shorts[i] = ((hi shl 8) or lo).toShort()
            byteIndex += 2
        }
        return shorts
    }

    fun shortsToPcm16Le(shorts: ShortArray, count: Int = shorts.size): ByteArray {
        val safeCount = min(count, shorts.size)
        val out = ByteArray(safeCount * 2)
        var byteIndex = 0
        for (i in 0 until safeCount) {
            val sample = shorts[i].toInt()
            out[byteIndex] = (sample and 0xFF).toByte()
            out[byteIndex + 1] = ((sample ushr 8) and 0xFF).toByte()
            byteIndex += 2
        }
        return out
    }

    /**
     * Computes RMS level in dBFS: 20 * log10(rms / 32768.0), clamped to [-90, 0].
     */
    fun computeRmsDbfs(samples: ShortArray, count: Int = samples.size): Float {
        val safeCount = min(count, samples.size)
        if (safeCount <= 0) return MIN_DBFS
        var sumSquares = 0.0
        for (i in 0 until safeCount) {
            val v = samples[i].toDouble()
            sumSquares += v * v
        }
        val rms = sqrt(sumSquares / safeCount)
        if (rms <= 1e-6) return MIN_DBFS
        val dbfs = (20.0 * log10(rms / 32768.0)).toFloat()
        return dbfs.coerceIn(MIN_DBFS, MAX_DBFS)
    }

    /**
     * Converts dBFS (usually -65..0) into a normalized 0..1 visual intensity level.
     */
    fun dbfsToNormalized(dbfs: Float, floorDbfs: Float = -65f): Float {
        if (dbfs <= floorDbfs) return 0f
        if (dbfs >= 0f) return 1f
        return ((dbfs - floorDbfs) / (0f - floorDbfs)).coerceIn(0f, 1f)
    }

    /**
     * Computes smooth equalizer bar heights (0..1) from an incoming PCM frame.
     */
    fun computeEqualizerBars(samples: ShortArray, barCount: Int = 24): List<Float> {
        if (barCount <= 0) return emptyList()
        if (samples.isEmpty()) return List(barCount) { 0.06f }

        val bars = ArrayList<Float>(barCount)
        val sliceSize = (samples.size / barCount).coerceAtLeast(1)
        val center = (barCount - 1) / 2f

        for (bar in 0 until barCount) {
            val start = (bar * samples.size) / barCount
            val end = ((bar + 1) * samples.size / barCount).coerceAtMost(samples.size)
                .coerceAtLeast(start + 1)
                .coerceAtMost(samples.size)
            var sumSq = 0.0
            var peak = 0
            val actualCount = (end - start).coerceAtLeast(1)
            for (i in start until end) {
                val s = samples[i].toInt()
                sumSq += s.toDouble() * s.toDouble()
                val a = abs(s)
                if (a > peak) peak = a
            }
            val rms = sqrt(sumSq / actualCount)
            val dbfs = if (rms <= 1e-6) MIN_DBFS else (20.0 * log10(rms / 32768.0)).toFloat()
            val normRms = dbfsToNormalized(dbfs, floorDbfs = -62f)
            val normPeak = (peak / 32768f).coerceIn(0f, 1f)
            val blended = (normRms * 0.72f + normPeak * 0.28f)
            // Gentle bell shaping so the visualizer feels organic and balanced
            val distFromCenter = abs(bar - center) / center.coerceAtLeast(1f)
            val shape = 1f - 0.30f * (distFromCenter * distFromCenter)
            val height = (0.06f + blended * 0.94f * shape).coerceIn(0.06f, 1f)
            bars.add(height)
        }
        return bars
    }
}
