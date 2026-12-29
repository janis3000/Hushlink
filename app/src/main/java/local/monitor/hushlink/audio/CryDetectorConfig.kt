package local.monitor.hushlink.audio

import java.util.Locale

object CryDetectorConfig {
    val TARGET_CRY_INDICES: Set<Int> = setOf(19, 20, 21, 22)

    val TARGET_CRY_NAMES: Set<String> = setOf(
        "crying, sobbing",
        "baby cry, infant cry",
        "whimper",
        "wail, moan"
    )

    // Verified directly from app/src/main/assets/yamnet.tflite metadata
    val TARGET_WIND_INDICES: Set<Int> = setOf(277, 278, 279)

    val TARGET_WIND_NAMES: Set<String> = setOf(
        "wind",
        "rustling leaves",
        "wind noise (microphone)"
    )

    const val WIND_SCORE_THRESHOLD = 0.28f

    const val WINDOW_RING_SIZE = 3
    const val REQUIRED_WINDOWS_FOR_CRY = 2
    const val SUSTAINED_NOISE_TRIGGER_MS = 3_000L
    const val SUSTAINED_NOISE_DIP_TOLERANCE_MS = 300L
    const val DEFAULT_SNOOZE_DURATION_MS = 5L * 60L * 1_000L

    fun isCryCategory(index: Int, categoryName: String?, displayName: String?): Boolean {
        if (index in TARGET_CRY_INDICES) return true
        val cat = categoryName?.trim()?.lowercase(Locale.US)
        val disp = displayName?.trim()?.lowercase(Locale.US)
        if (cat != null && cat in TARGET_CRY_NAMES) return true
        if (disp != null && disp in TARGET_CRY_NAMES) return true
        return false
    }

    fun isWindCategory(index: Int, categoryName: String?, displayName: String?): Boolean {
        if (index in TARGET_WIND_INDICES) return true
        val cat = categoryName?.trim()?.lowercase(Locale.US)
        val disp = displayName?.trim()?.lowercase(Locale.US)
        if (cat != null && cat in TARGET_WIND_NAMES) return true
        if (disp != null && disp in TARGET_WIND_NAMES) return true
        return false
    }
}

data class CryDecisionConfig(
    val cryThreshold: Float = 0.40f,
    val noiseGateDbfs: Float = -45f,
    val sustainedNoiseEnabled: Boolean = true,
    val sustainedNoiseThresholdDbfs: Float = -22f,
    val cooldownSeconds: Int = 45,
    val outdoorModeEnabled: Boolean = false
)

sealed class CryAlertTrigger {
    data class BabyCry(val confidence: Float) : CryAlertTrigger()
    data class SustainedNoise(val rmsDbfs: Float) : CryAlertTrigger()
}
