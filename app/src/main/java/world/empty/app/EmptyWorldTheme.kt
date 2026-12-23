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
    val background = Color(0xFF050505)
    val surface = Color(0xFF121212)
    val elevated = Color(0xFF1A1A1A)
    val gold = Color(0xFFC6A45A)
    val border = Color(0xFF292929)
    val text = Color(0xFFF4F1EA)
    val muted = Color(0xFF96928A)
    val warning = Color(0xFFD1A85B)
    val success = Color(0xFF7EAA87)
    val error = Color(0xFFD47770)
}

@Composable
fun EmptyWorldTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = EmptyWorldPalette.gold,
        onPrimary = Color(0xFF100D07),
        secondary = Color(0xFFB9B2A5),
        onSecondary = Color(0xFF15130F),
        background = EmptyWorldPalette.background,
        onBackground = EmptyWorldPalette.text,
        surface = EmptyWorldPalette.surface,
        onSurface = EmptyWorldPalette.text,
        surfaceVariant = EmptyWorldPalette.elevated,
        surfaceTint = EmptyWorldPalette.gold,
        primaryContainer = Color(0xFF302719),
        onPrimaryContainer = EmptyWorldPalette.text,
        secondaryContainer = Color(0xFF24221D),
        onSecondaryContainer = EmptyWorldPalette.text,
        onSurfaceVariant = EmptyWorldPalette.muted,
        outline = EmptyWorldPalette.border,
        error = EmptyWorldPalette.error
    )
    val base = Typography()
    val typography = Typography(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Medium),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    )
    MaterialTheme(
        colorScheme = colors,
        typography = typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(9.dp),
            small = RoundedCornerShape(13.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(22.dp),
            extraLarge = RoundedCornerShape(28.dp)
        ),
        content = content
    )
}
