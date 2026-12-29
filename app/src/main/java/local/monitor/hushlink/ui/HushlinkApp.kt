package local.monitor.hushlink.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import local.monitor.hushlink.model.AppMode
import local.monitor.hushlink.model.BabyStatus
import local.monitor.hushlink.model.MonitorRepository
import local.monitor.hushlink.model.ParentConnectionStatus
import local.monitor.hushlink.model.ServiceCommand
import local.monitor.hushlink.network.NsdDiscoveryManager
import local.monitor.hushlink.service.BabyUnitService
import local.monitor.hushlink.service.ParentUnitService
import local.monitor.hushlink.ui.screens.BabyUnitScreen
import local.monitor.hushlink.ui.screens.HomeScreen
import local.monitor.hushlink.ui.screens.ParentUnitScreen

@Composable
fun HushlinkApp(
    repository: MonitorRepository,
    navigationRequest: Pair<AppMode, Int>? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val babyState by repository.babyState.collectAsStateWithLifecycle()
    val parentState by repository.parentState.collectAsStateWithLifecycle()
    val alertSettings by repository.alertSettings.collectAsStateWithLifecycle()
    val discoveredUnits by repository.discoveredUnits.collectAsStateWithLifecycle()

    var currentMode by rememberSaveable {
        mutableStateOf(
            when {
                navigationRequest != null -> navigationRequest.first
                babyState.status != BabyStatus.STOPPED -> AppMode.BABY_UNIT
                parentState.status != ParentConnectionStatus.DISCONNECTED -> AppMode.PARENT_UNIT
                else -> AppMode.HOME
            }
        )
    }

    LaunchedEffect(navigationRequest?.second) {
        if (navigationRequest != null) {
            currentMode = navigationRequest.first
        }
    }

    var hasAudioPermission by remember { mutableStateOf(hasRecordAudioPermission(context)) }
    var hasNotificationPermission by remember { mutableStateOf(hasPostNotificationsPermission(context)) }
    var isIgnoringBatteryOpt by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
    var canPostLiveUpdates by remember { mutableStateOf(canPostPromotedNotifications(context)) }

    var pendingParentConnect by remember {
        mutableStateOf<PendingParentConnect?>(null)
    }

    fun refreshSystemStatus() {
        hasAudioPermission = hasRecordAudioPermission(context)
        hasNotificationPermission = hasPostNotificationsPermission(context)
        isIgnoringBatteryOpt = isBatteryOptimizationIgnored(context)
        canPostLiveUpdates = canPostPromotedNotifications(context)
        repository.refreshLocalIp()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshSystemStatus()
    }

    val startBabyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        refreshSystemStatus()
        if (result[Manifest.permission.RECORD_AUDIO] == true || hasRecordAudioPermission(context)) {
            ContextCompat.startForegroundService(context, Intent(context, BabyUnitService::class.java))
        }
    }

    val startParentNotificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        refreshSystemStatus()
        pendingParentConnect?.let { pending ->
            pendingParentConnect = null
            val intent = ParentUnitService.createStartIntent(
                context = context,
                host = pending.host,
                port = pending.port,
                pin = pending.pin,
                deviceName = pending.deviceName
            )
            ContextCompat.startForegroundService(context, intent)
        }
    }

    fun requiredPermissions(): Array<String> {
        val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list.toTypedArray()
    }

    @SuppressLint("BatteryLife")
    fun requestBatteryExemption() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    fun requestLiveUpdatesSettings() {
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                }
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    // Manage mDNS + LAN UDP discovery only while Parent Unit is open & disconnected
    val nsdManager = remember(context) { NsdDiscoveryManager(context) }
    var scanRefreshTrigger by remember { mutableStateOf(0) }
    val shouldDiscover = currentMode == AppMode.PARENT_UNIT &&
        parentState.status == ParentConnectionStatus.DISCONNECTED

    DisposableEffect(shouldDiscover, scanRefreshTrigger) {
        if (shouldDiscover) {
            nsdManager.startParentDiscovery(lastKnownHost = parentState.targetHost) { units ->
                repository.updateDiscoveredUnits(units)
            }
        } else {
            nsdManager.stopParentDiscovery()
        }
        onDispose {
            nsdManager.stopParentDiscovery()
        }
    }

    Crossfade(targetState = currentMode, label = "screen_transition") { mode ->
        when (mode) {
            AppMode.HOME -> {
                HomeScreen(
                    missingPermissions = !hasAudioPermission || !hasNotificationPermission,
                    needsBatteryExemption = !isIgnoringBatteryOpt,
                    needsLiveUpdatesPermission = !canPostLiveUpdates,
                    onSelectBabyUnit = {
                        repository.refreshLocalIp()
                        currentMode = AppMode.BABY_UNIT
                    },
                    onSelectParentUnit = {
                        currentMode = AppMode.PARENT_UNIT
                    },
                    onRequestPermissions = {
                        permissionsLauncher.launch(requiredPermissions())
                    },
                    onRequestBatteryExemption = {
                        requestBatteryExemption()
                    },
                    onRequestLiveUpdates = {
                        requestLiveUpdatesSettings()
                    }
                )
            }

            AppMode.BABY_UNIT -> {
                BabyUnitScreen(
                    state = babyState,
                    onBack = { currentMode = AppMode.HOME },
                    onStartMonitoring = {
                        if (hasRecordAudioPermission(context) && hasPostNotificationsPermission(context)) {
                            ContextCompat.startForegroundService(
                                context,
                                Intent(context, BabyUnitService::class.java)
                            )
                        } else {
                            startBabyPermissionLauncher.launch(requiredPermissions())
                        }
                    },
                    onStopMonitoring = {
                        repository.sendCommand(ServiceCommand.StopBabyUnit)
                        if (!BabyUnitService.isRunning) {
                            context.stopService(Intent(context, BabyUnitService::class.java))
                        }
                    },
                    onRegeneratePin = {
                        repository.regeneratePin()
                    },
                    onToggleOutdoorFilter = {
                        repository.updateBabyState {
                            it.copy(outdoorFilterEnabled = !it.outdoorFilterEnabled)
                        }
                    }
                )
            }

            AppMode.PARENT_UNIT -> {
                ParentUnitScreen(
                    state = parentState,
                    alertSettings = alertSettings,
                    discoveredUnits = discoveredUnits,
                    onBack = { currentMode = AppMode.HOME },
                    onConnect = { host, port, pin, deviceName ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasPostNotificationsPermission(context)
                        ) {
                            pendingParentConnect = PendingParentConnect(host, port, pin, deviceName)
                            startParentNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            val intent = ParentUnitService.createStartIntent(
                                context = context,
                                host = host,
                                port = port,
                                pin = pin,
                                deviceName = deviceName
                            )
                            ContextCompat.startForegroundService(context, intent)
                        }
                    },
                    onDisconnect = {
                        repository.sendCommand(ServiceCommand.DisconnectParent)
                        if (!ParentUnitService.isRunning) {
                            context.stopService(Intent(context, ParentUnitService::class.java))
                        }
                    },
                    onToggleMute = {
                        repository.sendCommand(ServiceCommand.ToggleMute)
                    },
                    onToggleAutoUnmute = {
                        repository.updateAlertSettings {
                            it.copy(autoUnmuteOnAlert = !it.autoUnmuteOnAlert)
                        }
                    },
                    onToggleOutdoorMode = {
                        repository.updateAlertSettings {
                            it.copy(outdoorModeEnabled = !it.outdoorModeEnabled)
                        }
                    },
                    onRefreshScan = {
                        scanRefreshTrigger++
                    },
                    onSnooze5Min = {
                        repository.sendCommand(ServiceCommand.Snooze5Min)
                    },
                    onCancelSnooze = {
                        repository.sendCommand(ServiceCommand.CancelSnooze)
                    },
                    onSilenceAlarm = {
                        repository.sendCommand(ServiceCommand.SilenceAlarm)
                    },
                    onUpdateAlertSettings = { transform ->
                        repository.updateAlertSettings(transform)
                    }
                )
            }
        }
    }
}

private fun hasRecordAudioPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED
}

private fun hasPostNotificationsPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private data class PendingParentConnect(
    val host: String,
    val port: Int,
    val pin: String,
    val deviceName: String
)

private fun canPostPromotedNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 36) return true
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        ?: return true
    return try {
        manager.canPostPromotedNotifications()
    } catch (_: Exception) {
        true
    }
}

private fun isBatteryOptimizationIgnored(context: Context): Boolean {
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}
