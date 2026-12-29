package local.monitor.hushlink.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import local.monitor.hushlink.ui.theme.CalmTeal
import local.monitor.hushlink.ui.theme.CardBorderSlate
import local.monitor.hushlink.ui.theme.ElevatedSlateNavy
import local.monitor.hushlink.ui.theme.SoftCoral
import local.monitor.hushlink.ui.theme.WarmAmber

@Composable
fun HushlinkEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 104.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val radius = w * 0.48f

        // Soft glowing midnight aura
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    WarmAmber.copy(alpha = 0.16f),
                    CalmTeal.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = radius * 1.15f
            ),
            radius = radius * 1.15f,
            center = Offset(cx, cy)
        )

        drawCircle(
            color = ElevatedSlateNavy,
            radius = radius * 0.86f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = CardBorderSlate.copy(alpha = 0.8f),
            radius = radius * 0.86f,
            center = Offset(cx, cy),
            style = Stroke(width = w * 0.016f)
        )

        // Crescent moon (normalized to 108x108 coordinates)
        val scale = w / 108f
        val moonPath = Path().apply {
            moveTo(52.0f * scale, 30.0f * scale)
            cubicTo(38.8f * scale, 30.0f * scale, 28.0f * scale, 40.7f * scale, 28.0f * scale, 54.0f * scale)
            cubicTo(28.0f * scale, 67.3f * scale, 38.8f * scale, 78.0f * scale, 52.0f * scale, 78.0f * scale)
            cubicTo(56.2f * scale, 78.0f * scale, 60.2f * scale, 76.9f * scale, 63.6f * scale, 75.0f * scale)
            cubicTo(54.0f * scale, 74.2f * scale, 46.2f * scale, 65.5f * scale, 46.2f * scale, 54.5f * scale)
            cubicTo(46.2f * scale, 43.5f * scale, 54.0f * scale, 34.8f * scale, 63.6f * scale, 34.0f * scale)
            cubicTo(60.2f * scale, 31.5f * scale, 56.2f * scale, 30.0f * scale, 52.0f * scale, 30.0f * scale)
            close()
        }
        drawPath(moonPath, color = WarmAmber)

        // Three rounded concentric soundwave arcs
        val strokeW = 3.5f * scale
        val arcCenter = Offset(50f * scale, 54f * scale)

        val r1 = 10.5f * scale
        drawArc(
            color = CalmTeal,
            startAngle = -44f,
            sweepAngle = 88f,
            useCenter = false,
            topLeft = Offset(arcCenter.x - r1, arcCenter.y - r1),
            size = Size(r1 * 2, r1 * 2),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )

        val r2 = 19.0f * scale
        drawArc(
            color = SoftCoral,
            startAngle = -44f,
            sweepAngle = 88f,
            useCenter = false,
            topLeft = Offset(arcCenter.x - r2, arcCenter.y - r2),
            size = Size(r2 * 2, r2 * 2),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )

        val r3 = 27.5f * scale
        drawArc(
            color = CalmTeal,
            startAngle = -44f,
            sweepAngle = 88f,
            useCenter = false,
            topLeft = Offset(arcCenter.x - r3, arcCenter.y - r3),
            size = Size(r3 * 2, r3 * 2),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }
}
