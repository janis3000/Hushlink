package local.monitor.hushlink.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

data class WindAnalysisResult(
    val filteredSamples: ShortArray,
    val rawRmsDbfs: Float,
    val filteredRmsDbfs: Float,
    val lowFreqEnergyRatio: Float,
    val isWindDetected: Boolean
)

/**
 * Stateful 2nd-order Butterworth high-pass biquad filter (300 Hz @ 16 kHz)
 * with low-frequency wind rumble detection and gust hold smoothing.
 *
 * Cuts wind buffeting below ~300 Hz while preserving the dominant baby-cry
 * spectrum (~450 Hz - 4,000 Hz) with minimal attenuation.
 */
class WindAudioProcessor(
    cutoffHz: Double = DEFAULT_CUTOFF_HZ,
    sampleRateHz: Double = AudioMath.SAMPLE_RATE_HZ.toDouble(),
    private val holdMs: Long = WIND_HOLD_MS
) {
    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double

    // Direct Form II Transposed filter states (persist across chunks)
    private var z1: Double = 0.0
    private var z2: Double = 0.0

    private var windHoldUntilMs: Long = 0L

    init {
        val w0 = 2.0 * PI * cutoffHz / sampleRateHz
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val q = 0.7071067811865476 // Butterworth Q = 1 / sqrt(2)
        val alpha = sinW0 / (2.0 * q)

        val a0 = 1.0 + alpha
        b0 = ((1.0 + cosW0) / 2.0) / a0
        b1 = -(1.0 + cosW0) / a0
        b2 = ((1.0 + cosW0) / 2.0) / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun processChunk(
        rawSamples: ShortArray,
        nowMs: Long = System.currentTimeMillis()
    ): WindAnalysisResult {
        if (rawSamples.isEmpty()) {
            return WindAnalysisResult(
                filteredSamples = rawSamples,
                rawRmsDbfs = AudioMath.MIN_DBFS,
                filteredRmsDbfs = AudioMath.MIN_DBFS,
                lowFreqEnergyRatio = 0f,
                isWindDetected = nowMs < windHoldUntilMs
            )
        }

        val filtered = ShortArray(rawSamples.size)
        var rawSumSq = 0.0
        var filteredSumSq = 0.0

        for (i in rawSamples.indices) {
            val x = rawSamples[i].toDouble()
            rawSumSq += x * x

            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y

            val clamped = y.coerceIn(Short.MIN_VALUE.toDouble(), Short.MAX_VALUE.toDouble())
            filtered[i] = clamped.toInt().toShort()
            filteredSumSq += clamped * clamped
        }

        val count = rawSamples.size.toDouble()
        val rawMeanSq = rawSumSq / count
        val filteredMeanSq = filteredSumSq / count

        val rawRms = sqrt(rawMeanSq)
        val filteredRms = sqrt(filteredMeanSq)

        val rawDbfs = if (rawRms <= 1e-6) {
            AudioMath.MIN_DBFS
        } else {
            (20.0 * log10(rawRms / 32768.0)).toFloat().coerceIn(AudioMath.MIN_DBFS, AudioMath.MAX_DBFS)
        }
        val filteredDbfs = if (filteredRms <= 1e-6) {
            AudioMath.MIN_DBFS
        } else {
            (20.0 * log10(filteredRms / 32768.0)).toFloat().coerceIn(AudioMath.MIN_DBFS, AudioMath.MAX_DBFS)
        }

        val lowFreqRatio = if (rawMeanSq > 1.0) {
            ((rawMeanSq - filteredMeanSq) / rawMeanSq).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        val attenuationDb = rawDbfs - filteredDbfs
        val instantWind = rawDbfs >= MIN_WIND_RAW_DBFS &&
            lowFreqRatio >= MIN_LOW_FREQ_ENERGY_RATIO &&
            attenuationDb >= MIN_ATTENUATION_DB

        if (instantWind) {
            windHoldUntilMs = nowMs + holdMs
        }

        return WindAnalysisResult(
            filteredSamples = filtered,
            rawRmsDbfs = rawDbfs,
            filteredRmsDbfs = filteredDbfs,
            lowFreqEnergyRatio = lowFreqRatio,
            isWindDetected = instantWind || nowMs < windHoldUntilMs
        )
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
        windHoldUntilMs = 0L
    }

    companion object {
        const val DEFAULT_CUTOFF_HZ = 300.0
        const val WIND_HOLD_MS = 2_500L
        const val MIN_WIND_RAW_DBFS = -38f
        const val MIN_LOW_FREQ_ENERGY_RATIO = 0.70f
        const val MIN_ATTENUATION_DB = 5.0f
    }
}
