package local.monitor.hushlink.model

enum class AppMode {
    HOME,
    BABY_UNIT,
    PARENT_UNIT
}

enum class BabyStatus {
    STOPPED,
    WAITING_FOR_PARENT,
    LISTENING
}

data class BabyUnitUiState(
    val status: BabyStatus = BabyStatus.STOPPED,
    val pin: String = "0000",
    val localIp: String = "",
    val port: Int = 54321,
    val rmsDbfs: Float = -90f,
    val connectedClientIp: String? = null,
    val outdoorFilterEnabled: Boolean = false,
    val isWindDetected: Boolean = false,
    val errorMessage: String? = null
)

enum class ParentConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    DISCONNECTED_ALARM
}

data class DiscoveredBabyUnit(
    val serviceName: String,
    val host: String,
    val port: Int
)

data class YamnetDebugInfo(
    val topLabel: String = "—",
    val topScore: Float = 0f,
    val cryScore: Float = 0f,
    val windScore: Float = 0f,
    val isWindDetected: Boolean = false,
    val windowRmsDbfs: Float = -90f,
    val isBelowNoiseGate: Boolean = true
)

data class AlertSettings(
    val cryThreshold: Float = 0.40f,
    val noiseGateDbfs: Float = -45f,
    val sustainedNoiseEnabled: Boolean = true,
    val sustainedNoiseThresholdDbfs: Float = -22f,
    val cooldownSeconds: Int = 45,
    val autoUnmuteOnAlert: Boolean = true,
    val outdoorModeEnabled: Boolean = false,
    val showLiveYamnetLabel: Boolean = false
)

sealed class ActiveAlertBanner {
    data object None : ActiveAlertBanner()
    data class BabyCry(val confidence: Float) : ActiveAlertBanner()
    data class SustainedNoise(val rmsDbfs: Float) : ActiveAlertBanner()
}

data class ParentUnitUiState(
    val status: ParentConnectionStatus = ParentConnectionStatus.DISCONNECTED,
    val targetHost: String = "",
    val targetPort: Int = 54321,
    val connectedDeviceName: String = "",
    val reconnectAttempt: Int = 0,
    val reconnectMaxAttempts: Int = 3,
    val lastPacketAtMs: Long = 0L,
    val lastPacketAgeSeconds: Long = 0L,
    val isMuted: Boolean = false,
    val rmsDbfs: Float = -90f,
    val rawRmsDbfs: Float = -90f,
    val isWindDetected: Boolean = false,
    val equalizerBars: List<Float> = List(24) { 0.06f },
    val activeAlert: ActiveAlertBanner = ActiveAlertBanner.None,
    val yamnetDebug: YamnetDebugInfo = YamnetDebugInfo(),
    val snoozeRemainingMs: Long = 0L,
    val isAlarmRinging: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val lastDisconnectReason: String? = null
)
