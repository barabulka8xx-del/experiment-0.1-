package world.empty.app

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

object EmptyWorldPalette {
    val background = Color(0xFF0B0D10)
    val surface = Color(0xFF14181F)
    val elevated = Color(0xFF1A2029)
    val gold = Color(0xFFFFB020)
    val cyan = Color(0xFF00E5FF)
    val neonRed = Color(0xFFFF4D5E)
    val border = Color(0x12FFFFFF)
    val text = Color(0xFFF0F4F8)
    val muted = Color(0xFF8B949E)
    val warning = Color(0xFFFFB020)
    val success = Color(0xFF00E5FF)
    val error = Color(0xFFFF4D5E)
}

@Composable
fun EmptyWorldTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = EmptyWorldPalette.cyan,
        onPrimary = Color(0xFF061316),
        secondary = EmptyWorldPalette.muted,
        onSecondary = EmptyWorldPalette.text,
        background = EmptyWorldPalette.background,
        onBackground = EmptyWorldPalette.text,
        surface = EmptyWorldPalette.surface,
        onSurface = EmptyWorldPalette.text,
        surfaceVariant = EmptyWorldPalette.elevated,
        onSurfaceVariant = EmptyWorldPalette.muted,
        outline = EmptyWorldPalette.border,
        error = EmptyWorldPalette.error
    )
    val typography = Typography(
        headlineLarge = Typography().headlineLarge.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = Typography().headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = Typography().headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = Typography().titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = Typography().titleMedium.copy(fontWeight = FontWeight.Medium),
        labelLarge = Typography().labelLarge.copy(fontWeight = FontWeight.SemiBold)
    )
    MaterialTheme(
        colorScheme = colors,
        typography = typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(26.dp)
        ),
        content = content
    )
}
