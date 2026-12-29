package local.monitor.hushlink.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NurseryNightColorScheme = darkColorScheme(
    primary = WarmAmber,
    onPrimary = OnWarmAmber,
    secondary = CalmTeal,
    onSecondary = OnCalmTeal,
    tertiary = SoftCoral,
    onTertiary = OnSoftCoral,
    background = MidnightNavy,
    onBackground = SoftOffWhite,
    surface = ElevatedSlateNavy,
    onSurface = SoftOffWhite,
    surfaceVariant = CardSlateNavy,
    onSurfaceVariant = MutedCoolSlate,
    outline = CardBorderSlate,
    outlineVariant = CardBorderSlate.copy(alpha = 0.6f),
    error = AlarmRed,
    onError = OnAlarmRed
)

private val HushlinkShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun HushlinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NurseryNightColorScheme,
        typography = HushlinkTypography,
        shapes = HushlinkShapes,
        content = content
    )
}
