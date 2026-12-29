package local.monitor.hushlink.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import local.monitor.hushlink.model.AlertSettings
import local.monitor.hushlink.model.MonitorRepository
import local.monitor.hushlink.notification.NotificationChannels
import local.monitor.hushlink.ui.theme.CalmTeal
import local.monitor.hushlink.ui.theme.CardBorderSlate
import local.monitor.hushlink.ui.theme.CardSlateNavy
import local.monitor.hushlink.ui.theme.ElevatedSlateNavy
import local.monitor.hushlink.ui.theme.MutedCoolSlate
import local.monitor.hushlink.ui.theme.OnWarmAmber
import local.monitor.hushlink.ui.theme.SoftCoral
import local.monitor.hushlink.ui.theme.SoftOffWhite
import local.monitor.hushlink.ui.theme.WarmAmber
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertSettingsSheet(
    settings: AlertSettings,
    onUpdateSettings: ((AlertSettings) -> AlertSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun openChannelSettings(channelId: String) {
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ElevatedSlateNavy,
        contentColor = SoftOffWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Alert Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = SoftOffWhite
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tune on-device cry detection and quiet-night alerts",
                style = MaterialTheme.typography.bodyMedium,
                color = MutedCoolSlate
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Cry Sensitivity & Noise Gate Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = CardSlateNavy,
                border = BorderStroke(1.dp, CardBorderSlate)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SliderSettingRow(
                        title = "Cry Detection Sensitivity",
                        subtitle = "Higher threshold reduces false alarms (2 of 3 windows)",
                        badgeText = String.format(Locale.US, "%.2f", settings.cryThreshold),
                        badgeColor = SoftCoral,
                        value = settings.cryThreshold,
                        valueRange = 0.20f..0.80f,
                        onValueChange = { v ->
                            val snapped = (v * 20f).roundToInt() / 20f
                            onUpdateSettings { it.copy(cryThreshold = snapped.coerceIn(0.20f, 0.80f)) }
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = CardBorderSlate.copy(alpha = 0.7f)
                    )

                    SliderSettingRow(
                        title = "Silence Noise Gate",
                        subtitle = "Skip AI analysis when room is quieter than this level",
                        badgeText = "${settings.noiseGateDbfs.roundToInt()} dBFS",
                        badgeColor = CalmTeal,
                        value = settings.noiseGateDbfs,
                        valueRange = -60f..-25f,
                        onValueChange = { v ->
                            onUpdateSettings { it.copy(noiseGateDbfs = v.roundToInt().toFloat()) }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Outdoor Mode (Wind Filter) Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = CardSlateNavy,
                border = BorderStroke(
                    1.dp,
                    if (settings.outdoorModeEnabled) CalmTeal.copy(alpha = 0.6f) else CardBorderSlate
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Outdoor Mode (Wind Filter)",
                            style = MaterialTheme.typography.titleMedium,
                            color = SoftOffWhite
                        )
                        Text(
                            text = "Cuts wind rumble below 300 Hz, detects wind with AI, and suppresses wind noise alerts while keeping cry detection active.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedCoolSlate
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = settings.outdoorModeEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(outdoorModeEnabled = enabled) }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = local.monitor.hushlink.ui.theme.OnCalmTeal,
                            checkedTrackColor = CalmTeal
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Sustained-Noise Fallback Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = CardSlateNavy,
                border = BorderStroke(1.dp, CardBorderSlate)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sustained-Noise Fallback",
                                style = MaterialTheme.typography.titleMedium,
                                color = SoftOffWhite
                            )
                            Text(
                                text = "Alert if loud noise lasts 3+ seconds continuously",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedCoolSlate
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = settings.sustainedNoiseEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(sustainedNoiseEnabled = enabled) }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OnWarmAmber,
                                checkedTrackColor = WarmAmber
                            )
                        )
                    }

                    if (settings.sustainedNoiseEnabled) {
                        Spacer(modifier = Modifier.height(12.dp))
                        SliderSettingRow(
                            title = "Loudness Threshold",
                            subtitle = "Trigger fallback alert above this level",
                            badgeText = "${settings.sustainedNoiseThresholdDbfs.roundToInt()} dBFS",
                            badgeColor = WarmAmber,
                            value = settings.sustainedNoiseThresholdDbfs,
                            valueRange = -40f..-10f,
                            onValueChange = { v ->
                                onUpdateSettings {
                                    it.copy(sustainedNoiseThresholdDbfs = v.roundToInt().toFloat())
                                }
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Alert Cooldown Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = CardSlateNavy,
                border = BorderStroke(1.dp, CardBorderSlate)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Alert Cooldown",
                        style = MaterialTheme.typography.titleMedium,
                        color = SoftOffWhite
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Minimum time between repeated alert notifications",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedCoolSlate
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MonitorRepository.ALLOWED_COOLDOWNS.forEach { seconds ->
                            val selected = settings.cooldownSeconds == seconds
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable {
                                        onUpdateSettings { it.copy(cooldownSeconds = seconds) }
                                    },
                                shape = CircleShape,
                                color = if (selected) WarmAmber else ElevatedSlateNavy,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) WarmAmber else CardBorderSlate
                                )
                            ) {
                                Text(
                                    text = "${seconds}s",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) OnWarmAmber else MutedCoolSlate,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = CardBorderSlate.copy(alpha = 0.7f)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Show Live YAMNet Label",
                                style = MaterialTheme.typography.titleMedium,
                                color = SoftOffWhite
                            )
                            Text(
                                text = "Display raw on-device audio label for calibration",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedCoolSlate
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = settings.showLiveYamnetLabel,
                            onCheckedChange = { show ->
                                onUpdateSettings { it.copy(showLiveYamnetLabel = show) }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OnWarmAmber,
                                checkedTrackColor = WarmAmber
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Notification Channels Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = CardSlateNavy,
                border = BorderStroke(1.dp, CardBorderSlate)
            ) {
                Column {
                    ChannelRow(
                        icon = Icons.Rounded.Notifications,
                        title = "Cry & Noise Alert Sound",
                        subtitle = "Customize tone & Do Not Disturb override",
                        onClick = { openChannelSettings(NotificationChannels.CHANNEL_CRY_ALERTS) }
                    )
                    HorizontalDivider(color = CardBorderSlate.copy(alpha = 0.7f))
                    ChannelRow(
                        icon = Icons.Rounded.WarningAmber,
                        title = "Connection Lost Alarm",
                        subtitle = "Customize disconnect tone & vibration",
                        onClick = { openChannelSettings(NotificationChannels.CHANNEL_CONNECTION_LOST) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderSettingRow(
    title: String,
    subtitle: String,
    badgeText: String,
    badgeColor: androidx.compose.ui.graphics.Color,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = SoftOffWhite
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedCoolSlate
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = CircleShape,
                color = badgeColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f))
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelLarge,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = WarmAmber,
                activeTrackColor = badgeColor,
                inactiveTrackColor = CardBorderSlate
            )
        )
    }
}

@Composable
private fun ChannelRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = WarmAmber,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = SoftOffWhite
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MutedCoolSlate
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MutedCoolSlate
        )
    }
}
