package local.monitor.hushlink.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.monitor.hushlink.model.BabyStatus
import local.monitor.hushlink.model.BabyUnitUiState
import local.monitor.hushlink.ui.components.BreathingSoundRing
import local.monitor.hushlink.ui.theme.AlarmRed
import local.monitor.hushlink.ui.theme.CalmTeal
import local.monitor.hushlink.ui.theme.CardBorderSlate
import local.monitor.hushlink.ui.theme.CardSlateNavy
import local.monitor.hushlink.ui.theme.ElevatedSlateNavy
import local.monitor.hushlink.ui.theme.MidnightNavy
import local.monitor.hushlink.ui.theme.MutedCoolSlate
import local.monitor.hushlink.ui.theme.OnWarmAmber
import local.monitor.hushlink.ui.theme.SoftOffWhite
import local.monitor.hushlink.ui.theme.WarmAmber

@Composable
fun BabyUnitScreen(
    state: BabyUnitUiState,
    onBack: () -> Unit,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onRegeneratePin: () -> Unit,
    onToggleOutdoorFilter: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var isDimmed by remember { mutableStateOf(false) }

    val activity = context as? Activity
    DisposableEffect(isDimmed, activity) {
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = if (isDimmed) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs
        }
        onDispose {
            if (window != null) {
                val attrs = window.attributes
                attrs.screenBrightness = previousBrightness
                window.attributes = attrs
            }
        }
    }

    val isRunning = state.status != BabyStatus.STOPPED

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
            // Top bar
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

                BabyStatusCapsule(status = state.status)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Baby Unit",
                    style = MaterialTheme.typography.headlineMedium,
                    color = SoftOffWhite
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when (state.status) {
                        BabyStatus.LISTENING -> "Streaming to Parent Unit"
                        BabyStatus.WAITING_FOR_PARENT -> "Open Parent Unit and enter this PIN"
                        BabyStatus.STOPPED -> "Tap start to begin local audio monitoring"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedCoolSlate,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                // Hero Audio Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = CardSlateNavy,
                    border = BorderStroke(1.dp, CardBorderSlate)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 22.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        BreathingSoundRing(
                            rmsDbfs = state.rmsDbfs,
                            isActive = isRunning
                        )
                        if (isRunning && state.isWindDetected) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = CircleShape,
                                color = if (state.outdoorFilterEnabled) {
                                    CalmTeal.copy(alpha = 0.16f)
                                } else {
                                    WarmAmber.copy(alpha = 0.16f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (state.outdoorFilterEnabled) {
                                        CalmTeal.copy(alpha = 0.45f)
                                    } else {
                                        WarmAmber.copy(alpha = 0.45f)
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Air,
                                        contentDescription = null,
                                        tint = if (state.outdoorFilterEnabled) CalmTeal else WarmAmber,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (state.outdoorFilterEnabled) "Wind filtered" else "Wind detected",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (state.outdoorFilterEnabled) CalmTeal else WarmAmber
                                    )
                                }
                            }
                        }
                        if (!state.connectedClientIp.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = CalmTeal,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Encrypted • ${state.connectedClientIp}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CalmTeal
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Pairing Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = CardSlateNavy,
                    border = BorderStroke(1.dp, CardBorderSlate)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Pairing PIN",
                                style = MaterialTheme.typography.titleMedium,
                                color = SoftOffWhite
                            )
                            if (!isRunning) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onRegeneratePin()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Regenerate PIN",
                                        tint = WarmAmber
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val digits = state.pin.padEnd(4, '0').take(4)
                            digits.forEach { digit ->
                                Surface(
                                    modifier = Modifier.size(width = 62.dp, height = 68.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = ElevatedSlateNavy,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isRunning) CalmTeal.copy(alpha = 0.45f) else CardBorderSlate
                                    )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = digit.toString(),
                                            fontSize = 28.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = WarmAmber
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Surface(
                            shape = CircleShape,
                            color = ElevatedSlateNavy,
                            border = BorderStroke(1.dp, CardBorderSlate.copy(alpha = 0.7f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = MutedCoolSlate,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                val address = state.localIp.ifBlank { "No Wi-Fi IP" }
                                Text(
                                    text = "$address : ${state.port}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MutedCoolSlate
                                )
                            }
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = AlarmRed.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, AlarmRed.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SoftOffWhite,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
            }

            // Bottom dock
            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (isRunning) onStopMonitoring() else onStartMonitoring()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRunning) CardSlateNavy else WarmAmber,
                    contentColor = if (isRunning) SoftOffWhite else OnWarmAmber
                ),
                border = if (isRunning) BorderStroke(1.dp, AlarmRed.copy(alpha = 0.65f)) else null
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Rounded.PowerSettingsNew else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (isRunning) AlarmRed else OnWarmAmber
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isRunning) "Turn Off Baby Unit" else "Start Monitoring",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleOutdoorFilter()
                        },
                    shape = CircleShape,
                    color = if (state.outdoorFilterEnabled) {
                        CalmTeal.copy(alpha = 0.18f)
                    } else {
                        ElevatedSlateNavy
                    },
                    border = BorderStroke(
                        1.dp,
                        if (state.outdoorFilterEnabled) CalmTeal else CardBorderSlate
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Air,
                            contentDescription = null,
                            tint = if (state.outdoorFilterEnabled) CalmTeal else MutedCoolSlate,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Wind Filter",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (state.outdoorFilterEnabled) CalmTeal else SoftOffWhite
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isDimmed = true
                        },
                    shape = CircleShape,
                    color = ElevatedSlateNavy,
                    border = BorderStroke(1.dp, CardBorderSlate)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DarkMode,
                            contentDescription = null,
                            tint = WarmAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Dim Screen",
                            style = MaterialTheme.typography.labelLarge,
                            color = SoftOffWhite
                        )
                    }
                }
            }
        }

        // Ultra-low-glare dimmed overlay
        AnimatedVisibility(
            visible = isDimmed,
            enter = fadeIn(tween(400)),
            exit = fadeOut(tween(250))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF5040710))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        isDimmed = false
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.DarkMode,
                        contentDescription = null,
                        tint = MutedCoolSlate.copy(alpha = 0.25f),
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (isRunning) "Monitoring quietly" else "Screen dimmed",
                        style = MaterialTheme.typography.titleMedium,
                        color = MutedCoolSlate.copy(alpha = 0.30f)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tap anywhere to brighten",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedCoolSlate.copy(alpha = 0.22f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BabyStatusCapsule(status: BabyStatus) {
    val infinite = rememberInfiniteTransition(label = "baby_pulse")
    val dotAlpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_alpha"
    )

    val (label, color) = when (status) {
        BabyStatus.LISTENING -> "Listening" to CalmTeal
        BabyStatus.WAITING_FOR_PARENT -> "Waiting for Parent" to WarmAmber
        BabyStatus.STOPPED -> "Stopped" to MutedCoolSlate
    }

    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.38f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(if (status == BabyStatus.LISTENING) dotAlpha else 1f)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = color
            )
        }
    }
}
