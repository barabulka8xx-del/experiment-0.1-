package world.empty.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val MatteBase = Color(0xFF0B0B0A)
private val MatteSurface = Color(0xE81A1916)
private val MatteEdge = Color(0x26FFFFFF)
private val MatteGold = Color(0x35C6A45A)

@Composable
fun MatteBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val motion = rememberInfiniteTransition(label = "matte-backdrop")
    val drift = motion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "warm-light-drift"
    ).value
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF10100F), MatteBase, Color(0xFF080807))
                )
            )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0x1CC6A45A), Color(0x09000000), Color.Transparent),
                        center = Offset(260f + drift * 420f, 90f + drift * 120f),
                        radius = 980f
                    )
                )
                .blur(72.dp)
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0x08FFFFFF), Color.Transparent, Color(0x08000000)),
                        start = Offset(0f, 0f),
                        end = Offset(900f, 1500f)
                    )
                )
        )
        content()
    }
}

@Composable
fun MatteCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val edge = if (selected) {
        Brush.linearGradient(listOf(Color(0x88C6A45A), Color(0x22FFFFFF), Color(0x44C6A45A)))
    } else {
        Brush.linearGradient(listOf(Color(0x40FFFFFF), Color(0x12C6A45A), Color(0x18FFFFFF)))
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .shadow(if (selected) 18.dp else 10.dp, shape, clip = false)
            .clip(shape)
            .background(MatteSurface)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0x0DFFFFFF), Color(0x03000000), Color(0x08000000))
                )
            )
            .border(BorderStroke(if (selected) 1.3.dp else 1.dp, edge), shape)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0x0AFFFFFF), Color.Transparent, Color(0x05C6A45A)),
                        start = Offset.Zero,
                        end = Offset(700f, 900f)
                    )
                )
        )
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            content = content
        )
    }
}

@Composable
fun MattePill(
    text: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(if (highlighted) Color(0x282A2113) else Color(0x1CFFFFFF))
            .border(
                1.dp,
                if (highlighted) MatteGold else MatteEdge,
                shape
            )
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        androidx.compose.material3.Text(
            text,
            color = if (highlighted) Color(0xFFE1C27D) else Color(0xFFB8B3A9),
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall
        )
    }
}
