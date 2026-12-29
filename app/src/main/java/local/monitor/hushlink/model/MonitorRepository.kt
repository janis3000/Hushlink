package local.monitor.hushlink.model

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import local.monitor.hushlink.network.NetworkUtils
import local.monitor.hushlink.network.PacketProtocol

sealed class ServiceCommand {
    data object StopBabyUnit : ServiceCommand()
    data object ToggleMute : ServiceCommand()
    data object Unmute : ServiceCommand()
    data object Snooze5Min : ServiceCommand()
    data object CancelSnooze : ServiceCommand()
    data object SilenceAlarm : ServiceCommand()
    data object DisconnectParent : ServiceCommand()
}

class MonitorRepository private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _alertSettings = MutableStateFlow(loadAlertSettings())
    val alertSettings: StateFlow<AlertSettings> = _alertSettings.asStateFlow()

    private val _babyState = MutableStateFlow(
        BabyUnitUiState(
            pin = loadOrCreatePin(),
            localIp = NetworkUtils.getLocalIpv4Address().orEmpty(),
            port = PacketProtocol.DEFAULT_PORT
        )
    )
    val babyState: StateFlow<BabyUnitUiState> = _babyState.asStateFlow()

    private val _parentState = MutableStateFlow(
        ParentUnitUiState(
            targetHost = prefs.getString(KEY_LAST_HOST, "").orEmpty(),
            targetPort = prefs.getInt(KEY_LAST_PORT, PacketProtocol.DEFAULT_PORT)
        )
    )
    val parentState: StateFlow<ParentUnitUiState> = _parentState.asStateFlow()

    private val _discoveredUnits = MutableStateFlow<List<DiscoveredBabyUnit>>(emptyList())
    val discoveredUnits: StateFlow<List<DiscoveredBabyUnit>> = _discoveredUnits.asStateFlow()

    private val _commands = MutableSharedFlow<ServiceCommand>(extraBufferCapacity = 32)
    val commands: SharedFlow<ServiceCommand> = _commands.asSharedFlow()

    fun sendCommand(command: ServiceCommand) {
        _commands.tryEmit(command)
    }

    fun updateBabyState(transform: (BabyUnitUiState) -> BabyUnitUiState) {
        _babyState.update(transform)
    }

    fun updateParentState(transform: (ParentUnitUiState) -> ParentUnitUiState) {
        _parentState.update(transform)
    }

    fun updateDiscoveredUnits(units: List<DiscoveredBabyUnit>) {
        _discoveredUnits.value = units
    }

    fun regeneratePin(): String {
        val newPin = NetworkUtils.generatePin()
        prefs.edit().putString(KEY_BABY_PIN, newPin).apply()
        _babyState.update { it.copy(pin = newPin) }
        return newPin
    }

    fun refreshLocalIp() {
        val ip = NetworkUtils.getLocalIpv4Address().orEmpty()
        _babyState.update { it.copy(localIp = ip) }
    }

    fun saveLastTarget(host: String, port: Int) {
        prefs.edit()
            .putString(KEY_LAST_HOST, host)
            .putInt(KEY_LAST_PORT, port)
            .apply()
    }

    fun updateAlertSettings(transform: (AlertSettings) -> AlertSettings) {
        var updated = _alertSettings.value
        _alertSettings.update { current ->
            updated = transform(current)
            updated
        }
        persistAlertSettings(updated)
    }

    private fun loadOrCreatePin(): String {
        val existing = prefs.getString(KEY_BABY_PIN, null)
        if (!existing.isNullOrBlank() && existing.length == 4 && existing.all { it.isDigit() }) {
            return existing
        }
        val pin = NetworkUtils.generatePin()
        prefs.edit().putString(KEY_BABY_PIN, pin).apply()
        return pin
    }

    private fun loadAlertSettings(): AlertSettings {
        return AlertSettings(
            cryThreshold = prefs.getFloat(KEY_CRY_THRESHOLD, 0.40f).coerceIn(0.20f, 0.80f),
            noiseGateDbfs = prefs.getFloat(KEY_NOISE_GATE, -45f).coerceIn(-60f, -25f),
            sustainedNoiseEnabled = prefs.getBoolean(KEY_SUSTAINED_ENABLED, true),
            sustainedNoiseThresholdDbfs = prefs.getFloat(KEY_SUSTAINED_THRESHOLD, -22f).coerceIn(-40f, -10f),
            cooldownSeconds = prefs.getInt(KEY_COOLDOWN_SEC, 45).let {
                if (it in ALLOWED_COOLDOWNS) it else 45
            },
            autoUnmuteOnAlert = prefs.getBoolean(KEY_AUTO_UNMUTE, true),
            outdoorModeEnabled = prefs.getBoolean(KEY_OUTDOOR_MODE, false),
            showLiveYamnetLabel = prefs.getBoolean(KEY_SHOW_YAMNET_LABEL, false)
        )
    }

    private fun persistAlertSettings(settings: AlertSettings) {
        prefs.edit()
            .putFloat(KEY_CRY_THRESHOLD, settings.cryThreshold)
            .putFloat(KEY_NOISE_GATE, settings.noiseGateDbfs)
            .putBoolean(KEY_SUSTAINED_ENABLED, settings.sustainedNoiseEnabled)
            .putFloat(KEY_SUSTAINED_THRESHOLD, settings.sustainedNoiseThresholdDbfs)
            .putInt(KEY_COOLDOWN_SEC, settings.cooldownSeconds)
            .putBoolean(KEY_AUTO_UNMUTE, settings.autoUnmuteOnAlert)
            .putBoolean(KEY_OUTDOOR_MODE, settings.outdoorModeEnabled)
            .putBoolean(KEY_SHOW_YAMNET_LABEL, settings.showLiveYamnetLabel)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "hushlink_prefs"
        private const val KEY_BABY_PIN = "baby_pin"
        private const val KEY_LAST_HOST = "last_host"
        private const val KEY_LAST_PORT = "last_port"
        private const val KEY_CRY_THRESHOLD = "cry_threshold"
        private const val KEY_NOISE_GATE = "noise_gate_dbfs"
        private const val KEY_SUSTAINED_ENABLED = "sustained_noise_enabled"
        private const val KEY_SUSTAINED_THRESHOLD = "sustained_noise_threshold_dbfs"
        private const val KEY_COOLDOWN_SEC = "cooldown_seconds"
        private const val KEY_AUTO_UNMUTE = "auto_unmute_on_alert"
        private const val KEY_OUTDOOR_MODE = "outdoor_mode_enabled"
        private const val KEY_SHOW_YAMNET_LABEL = "show_live_yamnet_label"

        val ALLOWED_COOLDOWNS = listOf(30, 45, 60, 120)

        @Volatile
        private var instance: MonitorRepository? = null

        fun getInstance(context: Context): MonitorRepository {
            return instance ?: synchronized(this) {
                instance ?: MonitorRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
