package local.monitor.hushlink.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import local.monitor.hushlink.ui.theme.CalmTeal
import local.monitor.hushlink.ui.theme.SoftCoral
import local.monitor.hushlink.ui.theme.WarmAmber

@Composable
fun LiveAudioEqualizer(
    bars: List<Float>,
    isAlertActive: Boolean,
    isMuted: Boolean,
    modifier: Modifier = Modifier
) {
    val barCount = 24
    val normalizedBars = if (bars.size == barCount) bars else List(barCount) { idx ->
        bars.getOrNull(idx) ?: 0.06f
    }

    val animatedValues = normalizedBars.mapIndexed { index, target ->
        val animated by animateFloatAsState(
            targetValue = target.coerceIn(0.06f, 1f),
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "eq_bar_$index"
        )
        animated
    }

    val accentColor by animateColorAsState(
        targetValue = when {
            isAlertActive -> SoftCoral
            isMuted -> WarmAmber.copy(alpha = 0.72f)
            else -> CalmTeal
        },
        animationSpec = tween(durationMillis = 300),
        label = "eq_color"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
    ) {
        val gap = 5.dp.toPx()
        val totalGap = gap * (barCount - 1)
        val barWidth = ((size.width - totalGap) / barCount).coerceAtLeast(2.dp.toPx())
        val centerY = size.height / 2f
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)

        animatedValues.forEachIndexed { idx, level ->
            val barHeight = (level * size.height * 0.92f).coerceAtLeast(6.dp.toPx())
            val x = idx * (barWidth + gap)
            val y = centerY - barHeight / 2f
            val alpha = (0.35f + level * 0.65f).coerceIn(0.35f, 1f)

            drawRoundRect(
                color = accentColor.copy(alpha = alpha),
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = radius
            )
        }
    }
}
