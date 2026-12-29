package local.monitor.hushlink.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import local.monitor.hushlink.audio.AudioMath
import local.monitor.hushlink.ui.theme.CalmTeal
import local.monitor.hushlink.ui.theme.MutedCoolSlate
import local.monitor.hushlink.ui.theme.SoftCoral
import local.monitor.hushlink.ui.theme.WarmAmber
import kotlin.math.roundToInt

@Composable
fun BreathingSoundRing(
    rmsDbfs: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val targetLevel = if (isActive) AudioMath.dbfsToNormalized(rmsDbfs, floorDbfs = -62f) else 0f
    val smoothLevel by animateFloatAsState(
        targetValue = targetLevel,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "ring_level"
    )

    val targetColor = when {
        !isActive -> MutedCoolSlate
        rmsDbfs >= -22f -> SoftCoral
        rmsDbfs >= -38f -> WarmAmber
        else -> CalmTeal
    }
    val ringColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 320),
        label = "ring_color"
    )

    val infinite = rememberInfiniteTransition(label = "breath")
    val idleBreath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idle_breath"
    )

    Box(
        modifier = modifier.size(216.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(216.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val breathOffset = if (isActive) idleBreath * 0.045f else 0f

            val outerRadius = maxR * (0.64f + smoothLevel * 0.30f + breathOffset)
            val midRadius = maxR * (0.50f + smoothLevel * 0.22f + breathOffset * 0.6f)
            val coreRadius = maxR * (0.37f + smoothLevel * 0.06f)

            // Soft radial ambient glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = if (isActive) 0.26f + smoothLevel * 0.22f else 0.08f),
                        ringColor.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = outerRadius * 1.15f
                ),
                radius = outerRadius * 1.15f,
                center = center
            )

            // Outer translucent ring
            drawCircle(
                color = ringColor.copy(alpha = if (isActive) 0.26f else 0.14f),
                radius = outerRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // Middle breathing ring
            drawCircle(
                color = ringColor.copy(alpha = if (isActive) 0.45f else 0.22f),
                radius = midRadius,
                center = center,
                style = Stroke(width = 3.dp.toPx())
            )

            // Solid soft center disk
            drawCircle(
                color = ringColor.copy(alpha = if (isActive) 0.18f else 0.10f),
                radius = coreRadius,
                center = center
            )
            drawCircle(
                color = ringColor.copy(alpha = if (isActive) 0.65f else 0.30f),
                radius = coreRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = if (isActive) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                contentDescription = null,
                tint = ringColor,
                modifier = Modifier.size(34.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isActive) "${rmsDbfs.roundToInt()} dBFS" else "Standby",
                style = MaterialTheme.typography.labelLarge,
                color = if (isActive) MaterialTheme.colorScheme.onSurface else MutedCoolSlate
            )
        }
    }
}
