package local.monitor.hushlink.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import local.monitor.hushlink.model.ActiveAlertBanner
import local.monitor.hushlink.model.AlertSettings
import local.monitor.hushlink.model.DiscoveredBabyUnit
import local.monitor.hushlink.model.ParentConnectionStatus
import local.monitor.hushlink.model.ParentUnitUiState
import local.monitor.hushlink.network.PacketProtocol
import local.monitor.hushlink.ui.components.LiveAudioEqualizer
import local.monitor.hushlink.ui.theme.AlarmRed
import local.monitor.hushlink.ui.theme.CalmTeal
import local.monitor.hushlink.ui.theme.CardBorderSlate
import local.monitor.hushlink.ui.theme.CardSlateNavy
import local.monitor.hushlink.ui.theme.ElevatedSlateNavy
import local.monitor.hushlink.ui.theme.MidnightNavy
import local.monitor.hushlink.ui.theme.MutedCoolSlate
import local.monitor.hushlink.ui.theme.OnWarmAmber
import local.monitor.hushlink.ui.theme.SoftCoral
import local.monitor.hushlink.ui.theme.SoftOffWhite
import local.monitor.hushlink.ui.theme.WarmAmber
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ParentUnitScreen(
    state: ParentUnitUiState,
    alertSettings: AlertSettings,
    discoveredUnits: List<DiscoveredBabyUnit>,
    onBack: () -> Unit,
    onConnect: (host: String, port: Int, pin: String, deviceName: String) -> Unit,
    onDisconnect: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleAutoUnmute: () -> Unit,
    onToggleOutdoorMode: () -> Unit,
    onRefreshScan: () -> Unit,
    onSnooze5Min: () -> Unit,
    onCancelSnooze: () -> Unit,
    onSilenceAlarm: () -> Unit,
    onUpdateAlertSettings: ((AlertSettings) -> AlertSettings) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var showSettingsSheet by remember { mutableStateOf(false) }
    var pendingDeviceForPin by remember { mutableStateOf<DiscoveredBabyUnit?>(null) }

    val isDashboardMode = state.status != ParentConnectionStatus.DISCONNECTED

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MidnightNavy)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            if (!isDashboardMode) {
                ParentDisconnectedContent(
                    state = state,
                    discoveredUnits = discoveredUnits,
                    onBack = onBack,
                    onOpenSettings = { showSettingsSheet = true },
                    onRefreshScan = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRefreshScan()
                    },
                    onSelectDiscovered = { pendingDeviceForPin = it },
                    onManualConnect = { host, port, pin ->
                        onConnect(host, port, pin, host)
                    }
                )
            } else {
                ParentConnectedDashboard(
                    state = state,
                    alertSettings = alertSettings,
                    onBack = onBack,
                    onOpenSettings = { showSettingsSheet = true },
                    onDisconnect = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDisconnect()
                    },
                    onToggleMute = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleMute()
                    },
                    onToggleAutoUnmute = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleAutoUnmute()
                    },
                    onToggleOutdoorMode = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleOutdoorMode()
                    },
                    onSnooze5Min = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSnooze5Min()
                    },
                    onCancelSnooze = onCancelSnooze,
                    onSilenceAlarm = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSilenceAlarm()
                    }
                )
            }
        }
    }

    pendingDeviceForPin?.let { unit ->
        PinEntryDialog(
            unit = unit,
            onDismiss = { pendingDeviceForPin = null },
            onConfirmPin = { pin ->
                pendingDeviceForPin = null
                onConnect(unit.host, unit.port, pin, unit.serviceName)
            }
        )
    }

    if (showSettingsSheet) {
        AlertSettingsSheet(
            settings = alertSettings,
            onUpdateSettings = onUpdateAlertSettings,
            onDismiss = { showSettingsSheet = false }
        )
    }
}

@Composable
private fun ParentDisconnectedContent(
    state: ParentUnitUiState,
    discoveredUnits: List<DiscoveredBabyUnit>,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefreshScan: () -> Unit,
    onSelectDiscovered: (DiscoveredBabyUnit) -> Unit,
    onManualConnect: (host: String, port: Int, pin: String) -> Unit
) {
    var manualExpanded by remember { mutableStateOf(false) }
    var ipInput by remember(state.targetHost) { mutableStateOf(state.targetHost) }
    var portInput by remember(state.targetPort) { mutableStateOf(state.targetPort.toString()) }
    var pinInput by remember { mutableStateOf("") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = SoftOffWhite
            )
        }
        Text(
            text = "Parent Unit",
            style = MaterialTheme.typography.titleLarge,
            color = SoftOffWhite
        )
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "Alert Settings",
                tint = SoftOffWhite
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        if (!state.infoMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = CalmTeal.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, CalmTeal.copy(alpha = 0.45f))
            ) {
                Text(
                    text = state.infoMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SoftOffWhite,
                    modifier = Modifier.padding(14.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (!state.errorMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = AlarmRed.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, AlarmRed.copy(alpha = 0.45f))
            ) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SoftOffWhite,
                    modifier = Modifier.padding(14.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        // Nearby Baby Units header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Nearby Baby Units",
                style = MaterialTheme.typography.titleMedium,
                color = SoftOffWhite
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = CalmTeal
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Scanning",
                    style = MaterialTheme.typography.labelMedium,
                    color = CalmTeal
                )
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onRefreshScan,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Rescan",
                        tint = WarmAmber,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (discoveredUnits.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = CardSlateNavy,
                border = BorderStroke(1.dp, CardBorderSlate)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = MutedCoolSlate,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Searching your Wi-Fi network…",
                        style = MaterialTheme.typography.titleMedium,
                        color = SoftOffWhite
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Make sure the Baby Unit is started on the same network, or connect manually below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedCoolSlate,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                discoveredUnits.forEach { unit ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onSelectDiscovered(unit) },
                        shape = RoundedCornerShape(18.dp),
                        color = CardSlateNavy,
                        border = BorderStroke(1.dp, CardBorderSlate)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(WarmAmber.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = null,
                                    tint = WarmAmber
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = unit.serviceName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = SoftOffWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${unit.host} : ${unit.port}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MutedCoolSlate
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = CalmTeal.copy(alpha = 0.14f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = CalmTeal,
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Expandable Connect Manually Card
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = WarmAmber,
            unfocusedBorderColor = CardBorderSlate,
            focusedLabelColor = WarmAmber,
            unfocusedLabelColor = MutedCoolSlate,
            cursorColor = WarmAmber,
            focusedTextColor = SoftOffWhite,
            unfocusedTextColor = SoftOffWhite
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = CardSlateNavy,
            border = BorderStroke(1.dp, CardBorderSlate)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { manualExpanded = !manualExpanded }
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Connect Manually",
                            style = MaterialTheme.typography.titleMedium,
                            color = SoftOffWhite
                        )
                        Text(
                            text = "Use IP address, port & PIN if mDNS is blocked",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedCoolSlate
                        )
                    }
                    Icon(
                        imageVector = if (manualExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MutedCoolSlate
                    )
                }

                AnimatedVisibility(
                    visible = manualExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = ipInput,
                            onValueChange = { ipInput = it.trim() },
                            label = { Text("Baby Unit IP Address") },
                            placeholder = { Text("192.168.1.42") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { portInput = it.filter { c -> c.isDigit() }.take(5) },
                                label = { Text("Port") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )

                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(4) },
                                label = { Text("4-Digit PIN") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        val canSubmit = ipInput.isNotBlank() && pinInput.length == 4
                        Button(
                            onClick = {
                                val parsedPort = portInput.toIntOrNull()?.takeIf { it in 1..65535 }
                                    ?: PacketProtocol.DEFAULT_PORT
                                onManualConnect(ipInput, parsedPort, pinInput)
                            },
                            enabled = canSubmit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = WarmAmber,
                                contentColor = OnWarmAmber,
                                disabledContainerColor = ElevatedSlateNavy,
                                disabledContentColor = MutedCoolSlate
                            )
                        ) {
                            Text(
                                text = "Connect to Baby Unit",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ParentConnectedDashboard(
    state: ParentUnitUiState,
    alertSettings: AlertSettings,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onDisconnect: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleAutoUnmute: () -> Unit,
    onToggleOutdoorMode: () -> Unit,
    onSnooze5Min: () -> Unit,
    onCancelSnooze: () -> Unit,
    onSilenceAlarm: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = SoftOffWhite
                    )
                }
                ParentStatusPill(state = state)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Alert Settings",
                        tint = SoftOffWhite
                    )
                }
                IconButton(onClick = onDisconnect) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = "Turn Off",
                        tint = MutedCoolSlate
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
        Spacer(modifier = Modifier.height(2.dp))

        // Disconnect Alarm Banner
        AnimatedVisibility(
            visible = state.isAlarmRinging || state.status == ParentConnectionStatus.DISCONNECTED_ALARM,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            DisconnectAlarmBanner(
                isAlarmRinging = state.isAlarmRinging,
                onSilenceAlarm = onSilenceAlarm
            )
        }

        // Device label subtitle
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = state.connectedDeviceName.ifBlank { "Baby Unit" },
                style = MaterialTheme.typography.headlineMedium,
                color = SoftOffWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (state.status == ParentConnectionStatus.CONNECTED) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = CalmTeal,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "AES-256-GCM Encrypted",
                        style = MaterialTheme.typography.labelMedium,
                        color = CalmTeal
                    )
                }
            }
        }

        // Live Audio Equalizer Card
        val isAlert = state.activeAlert !is ActiveAlertBanner.None
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = CardSlateNavy,
            border = BorderStroke(
                1.dp,
                if (isAlert) SoftCoral.copy(alpha = 0.7f) else CardBorderSlate
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LiveAudioEqualizer(
                    bars = state.equalizerBars,
                    isAlertActive = isAlert,
                    isMuted = state.isMuted
                )

                Spacer(modifier = Modifier.height(14.dp))

                val (statusText, statusColor) = when (val alert = state.activeAlert) {
                    is ActiveAlertBanner.BabyCry -> {
                        val pct = (alert.confidence * 100f).roundToInt().coerceIn(0, 100)
                        "Cry detected ($pct%)" to SoftCoral
                    }

                    is ActiveAlertBanner.SustainedNoise -> {
                        "Sustained loud noise (${alert.rmsDbfs.roundToInt()} dBFS)" to SoftCoral
                    }

                    is ActiveAlertBanner.None -> when {
                        state.status == ParentConnectionStatus.CONNECTING -> "Connecting to nursery…" to WarmAmber
                        state.status == ParentConnectionStatus.RECONNECTING ->
                            "Reconnecting (${state.reconnectAttempt}/${state.reconnectMaxAttempts})…" to WarmAmber
                        state.status == ParentConnectionStatus.DISCONNECTED_ALARM -> "Connection lost" to AlarmRed
                        alertSettings.outdoorModeEnabled && state.isWindDetected ->
                            "Wind filtered • Listening for cries" to CalmTeal
                        state.rmsDbfs >= -28f -> "Active sound detected" to WarmAmber
                        state.isMuted -> "Quiet Watch • Room is calm" to CalmTeal
                        else -> "Room is quiet" to MutedCoolSlate
                    }
                }

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = statusColor,
                    textAlign = TextAlign.Center
                )

                if (state.isWindDetected && !isAlert) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val windActive = alertSettings.outdoorModeEnabled
                    val pillColor = if (windActive) CalmTeal else WarmAmber
                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .then(
                                if (!windActive) {
                                    Modifier.clickable(onClick = onToggleOutdoorMode)
                                } else {
                                    Modifier
                                }
                            ),
                        shape = CircleShape,
                        color = pillColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, pillColor.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Air,
                                contentDescription = null,
                                tint = pillColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (windActive) {
                                    "Wind detected • Filtered"
                                } else {
                                    "Wind detected — tap for Outdoor Mode"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = pillColor
                            )
                        }
                    }
                }

                if (alertSettings.showLiveYamnetLabel) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val dbg = state.yamnetDebug
                    val topPct = (dbg.topScore * 100f).roundToInt()
                    val cryPct = (dbg.cryScore * 100f).roundToInt()
                    val windPct = (dbg.windScore * 100f).roundToInt()
                    Surface(
                        shape = CircleShape,
                        color = ElevatedSlateNavy,
                        border = BorderStroke(1.dp, CardBorderSlate)
                    ) {
                        val baseText = if (dbg.isBelowNoiseGate) {
                            "YAMNet gated (${dbg.windowRmsDbfs.roundToInt()} dBFS)"
                        } else {
                            "YAMNet: ${dbg.topLabel} ($topPct%) • Cry $cryPct% • Wind $windPct%"
                        }
                        val withMode = if (alertSettings.outdoorModeEnabled) {
                            "$baseText • Filt ${state.rmsDbfs.roundToInt()} / Raw ${state.rawRmsDbfs.roundToInt()} dBFS"
                        } else {
                            baseText
                        }
                        val fullText = if (
                            state.status == ParentConnectionStatus.RECONNECTING &&
                            !state.lastDisconnectReason.isNullOrBlank()
                        ) {
                            "$withMode • ${state.lastDisconnectReason}"
                        } else {
                            withMode
                        }
                        Text(
                            text = fullText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MutedCoolSlate,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Primary Control Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DashboardToggleCard(
                title = "Quiet Watch",
                subtitle = if (state.isMuted) "Speaker muted" else "Audio live",
                icon = if (state.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                isActive = state.isMuted,
                activeColor = CalmTeal,
                onClick = onToggleMute,
                modifier = Modifier.weight(1f)
            )
            DashboardToggleCard(
                title = "Auto-Unmute",
                subtitle = if (alertSettings.autoUnmuteOnAlert) "On alert" else "Manual only",
                icon = Icons.Rounded.NotificationsActive,
                isActive = alertSettings.autoUnmuteOnAlert,
                activeColor = WarmAmber,
                onClick = onToggleAutoUnmute,
                modifier = Modifier.weight(1f)
            )
        }

        // Outdoor Mode Toggle Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClick = onToggleOutdoorMode),
            shape = RoundedCornerShape(20.dp),
            color = if (alertSettings.outdoorModeEnabled) {
                CalmTeal.copy(alpha = 0.16f)
            } else {
                CardSlateNavy
            },
            border = BorderStroke(
                1.dp,
                if (alertSettings.outdoorModeEnabled) CalmTeal.copy(alpha = 0.55f) else CardBorderSlate
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (alertSettings.outdoorModeEnabled) {
                                CalmTeal.copy(alpha = 0.22f)
                            } else {
                                ElevatedSlateNavy
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Air,
                        contentDescription = null,
                        tint = if (alertSettings.outdoorModeEnabled) CalmTeal else MutedCoolSlate,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Outdoor Mode",
                        style = MaterialTheme.typography.titleMedium,
                        color = SoftOffWhite
                    )
                    Text(
                        text = if (alertSettings.outdoorModeEnabled) {
                            "Wind filter active • Cries prioritized"
                        } else {
                            "Indoor monitoring (tap to filter wind)"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (alertSettings.outdoorModeEnabled) CalmTeal else MutedCoolSlate
                    )
                }
            }
        }

        // Active Snooze Pill (animated)
        AnimatedVisibility(
            visible = state.snoozeRemainingMs > 0L,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            val totalSeconds = (state.snoozeRemainingMs / 1_000L).coerceAtLeast(0L)
            val mins = totalSeconds / 60L
            val secs = totalSeconds % 60L
            val formatted = String.format(Locale.US, "%d:%02d", mins, secs)

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = WarmAmber.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsOff,
                            contentDescription = null,
                            tint = WarmAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Alerts snoozed • $formatted",
                            style = MaterialTheme.typography.labelLarge,
                            color = WarmAmber
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onCancelSnooze)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge,
                            color = SoftOffWhite
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel snooze",
                            tint = SoftOffWhite,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Quick Snooze pill when not currently snoozed
        if (state.snoozeRemainingMs <= 0L) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onSnooze5Min),
                    shape = CircleShape,
                    color = ElevatedSlateNavy,
                    border = BorderStroke(1.dp, CardBorderSlate)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsOff,
                            contentDescription = null,
                            tint = MutedCoolSlate,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Snooze Alerts 5 min",
                            style = MaterialTheme.typography.labelLarge,
                            color = SoftOffWhite
                        )
                    }
                }
            }
        }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // Fixed bottom dock with prominent Turn Off button
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onDisconnect,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = CardSlateNavy,
                contentColor = SoftOffWhite
            ),
            border = BorderStroke(1.dp, AlarmRed.copy(alpha = 0.65f))
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = null,
                tint = AlarmRed
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Turn Off Parent Unit",
                style = MaterialTheme.typography.titleMedium
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun ParentStatusPill(state: ParentUnitUiState) {
    val (label, color) = when (state.status) {
        ParentConnectionStatus.CONNECTED -> "Connected • ${state.lastPacketAgeSeconds}s ago" to CalmTeal
        ParentConnectionStatus.CONNECTING -> "Connecting…" to WarmAmber
        ParentConnectionStatus.RECONNECTING -> "Reconnecting…" to WarmAmber
        ParentConnectionStatus.DISCONNECTED_ALARM -> "Disconnected" to AlarmRed
        ParentConnectionStatus.DISCONNECTED -> "Offline" to MutedCoolSlate
    }

    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.38f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = color
            )
        }
    }
}

@Composable
private fun DashboardToggleCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = if (isActive) activeColor.copy(alpha = 0.16f) else CardSlateNavy,
        border = BorderStroke(
            1.dp,
            if (isActive) activeColor.copy(alpha = 0.55f) else CardBorderSlate
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (isActive) activeColor.copy(alpha = 0.22f) else ElevatedSlateNavy
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isActive) activeColor else MutedCoolSlate,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = SoftOffWhite
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isActive) activeColor else MutedCoolSlate
            )
        }
    }
}

@Composable
private fun DisconnectAlarmBanner(
    isAlarmRinging: Boolean,
    onSilenceAlarm: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "alarm_pulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = AlarmRed.copy(alpha = if (isAlarmRinging) 0.20f else 0.12f),
        border = BorderStroke(
            width = if (isAlarmRinging) 1.5.dp else 1.dp,
            color = if (isAlarmRinging) AlarmRed else AlarmRed.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = if (isAlarmRinging) AlarmRed else AlarmRed.copy(alpha = 0.8f),
                modifier = Modifier
                    .size(34.dp)
                    .alpha(if (isAlarmRinging) pulseAlpha else 1f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Connection Lost",
                style = MaterialTheme.typography.titleLarge,
                color = SoftOffWhite
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (isAlarmRinging) {
                    "Unable to reach the Baby Unit. Still retrying in background."
                } else {
                    "Alarm silenced — retrying connection in background. Tap Turn Off below to stop."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = SoftOffWhite.copy(alpha = 0.85f),
                textAlign = TextAlign.Center
            )
            if (isAlarmRinging) {
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onSilenceAlarm,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AlarmRed,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = "SILENCE ALARM",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun PinEntryDialog(
    unit: DiscoveredBabyUnit,
    onDismiss: () -> Unit,
    onConfirmPin: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ElevatedSlateNavy,
        title = {
            Text(
                text = unit.serviceName,
                color = SoftOffWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column {
                Text(
                    text = "Enter the 4-digit PIN displayed on the Baby Unit.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedCoolSlate
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("4-Digit PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = WarmAmber,
                        unfocusedBorderColor = CardBorderSlate,
                        focusedLabelColor = WarmAmber,
                        unfocusedLabelColor = MutedCoolSlate,
                        focusedTextColor = SoftOffWhite,
                        unfocusedTextColor = SoftOffWhite,
                        cursorColor = WarmAmber
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmPin(pin) },
                enabled = pin.length == 4,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = WarmAmber,
                    contentColor = OnWarmAmber
                )
            ) {
                Text("Connect")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MutedCoolSlate)
            }
        }
    )
}
