package local.monitor.hushlink.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import local.monitor.hushlink.ui.components.HushlinkEmblem
import local.monitor.hushlink.ui.theme.CalmTeal
import local.monitor.hushlink.ui.theme.CardBorderSlate
import local.monitor.hushlink.ui.theme.CardSlateNavy
import local.monitor.hushlink.ui.theme.MidnightNavy
import local.monitor.hushlink.ui.theme.MutedCoolSlate
import local.monitor.hushlink.ui.theme.SoftOffWhite
import local.monitor.hushlink.ui.theme.WarmAmber

@Composable
fun HomeScreen(
    missingPermissions: Boolean,
    needsBatteryExemption: Boolean,
    needsLiveUpdatesPermission: Boolean,
    onSelectBabyUnit: () -> Unit,
    onSelectParentUnit: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onRequestLiveUpdates: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF101B36),
                        MidnightNavy,
                        MidnightNavy
                    )
                )
            )
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(28.dp))

            HushlinkEmblem(size = 112.dp)

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Hushlink",
                style = MaterialTheme.typography.displaySmall,
                color = SoftOffWhite
            )

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                shape = CircleShape,
                color = CalmTeal.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, CalmTeal.copy(alpha = 0.36f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = CalmTeal,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "100% Local • E2E Encrypted",
                        style = MaterialTheme.typography.labelMedium,
                        color = CalmTeal
                    )
                }
            }

            Spacer(modifier = Modifier.height(36.dp))

            ModeSelectionCard(
                title = "Baby Unit",
                description = "Place near the crib to stream room audio securely over Wi-Fi.",
                icon = Icons.Rounded.Bedtime,
                accentColor = WarmAmber,
                onClick = onSelectBabyUnit
            )

            Spacer(modifier = Modifier.height(16.dp))

            ModeSelectionCard(
                title = "Parent Unit",
                description = "Listen live, watch quietly, and detect cries on-device.",
                icon = Icons.Rounded.Hearing,
                accentColor = CalmTeal,
                onClick = onSelectParentUnit
            )

            Spacer(modifier = Modifier.weight(1f, fill = true))
            Spacer(modifier = Modifier.height(24.dp))

            if (missingPermissions) {
                AmberNoticeBanner(
                    icon = Icons.Rounded.Security,
                    title = "Microphone & notifications needed",
                    subtitle = "Grant access so monitoring and cry alerts work reliably.",
                    actionLabel = "Grant",
                    onAction = onRequestPermissions
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (needsLiveUpdatesPermission) {
                AmberNoticeBanner(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Enable Live Updates",
                    subtitle = "Show live monitoring status in the status bar & lock screen.",
                    actionLabel = "Enable",
                    onAction = onRequestLiveUpdates
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (needsBatteryExemption) {
                AmberNoticeBanner(
                    icon = Icons.Rounded.BatterySaver,
                    title = "Keep running overnight",
                    subtitle = "Disable battery optimization to avoid interrupted monitoring.",
                    actionLabel = "Allow",
                    onAction = onRequestBatteryExemption
                )
            }
        }
    }
}

@Composable
private fun ModeSelectionCard(
    title: String,
    description: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = CardSlateNavy,
        border = BorderStroke(1.dp, CardBorderSlate)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = SoftOffWhite
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedCoolSlate
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MutedCoolSlate,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun AmberNoticeBanner(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = WarmAmber.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.34f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    style = MaterialTheme.typography.labelLarge,
                    color = SoftOffWhite
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedCoolSlate
                )
            }
            TextButton(onClick = onAction) {
                Text(
                    text = actionLabel,
                    fontWeight = FontWeight.SemiBold,
                    color = WarmAmber
                )
            }
        }
    }
}
