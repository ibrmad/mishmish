package dev.chat.core.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.chat.core.design.theme.LocalChatPalette

/**
 * Bespoke 2-path Mishmish sunlit apricot + sage leaf brand emblem matching the adaptive app icon.
 * Automatically shifts its framing tile between warm cream (light) and deep espresso (dark).
 */
@Composable
fun MishmishBrandBadge(
    size: Dp = 56.dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val shape = remember(size) { RoundedCornerShape(size * 0.28f) }
    val tileBrush = remember(palette.isDark) {
        if (palette.isDark) {
            Brush.radialGradient(
                colors = listOf(Color(0xFF332923), Color(0xFF1A1512)),
            )
        } else {
            Brush.linearGradient(
                colors = listOf(Color(0xFFFDFBF7), Color(0xFFF2EAE0)),
            )
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .dropShadow(
                shape,
                Shadow(
                    radius = size * 0.24f,
                    color = if (palette.isDark) {
                        Color.Black.copy(alpha = 0.44f)
                    } else {
                        Color(0xFF7A3214).copy(alpha = 0.16f)
                    },
                    offset = DpOffset(0.dp, size * 0.10f),
                ),
            )
            .clip(shape)
            .background(tileBrush)
            .border(1.dp, palette.cardBorder.copy(alpha = 0.85f), shape),
        contentAlignment = Alignment.Center,
    ) {
        MishmishApricotGlyph(size = size * 0.78f)
    }
}

@Composable
fun MishmishApricotGlyph(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val sx = this.size.width / 512f
                val sy = this.size.height / 512f

                // Pure sunlit apricot silhouette (scaled from master 512x512 SVG)
                val fruit = Path().apply {
                    moveTo(256f * sx, 174f * sy)
                    cubicTo(280f * sx, 154f * sy, 318f * sx, 154f * sy, 348f * sx, 176f * sy)
                    cubicTo(378f * sx, 200f * sy, 392f * sx, 238f * sy, 388f * sx, 282f * sy)
                    cubicTo(382f * sx, 346f * sy, 328f * sx, 398f * sy, 256f * sx, 398f * sy)
                    cubicTo(184f * sx, 398f * sy, 130f * sx, 346f * sy, 124f * sx, 282f * sy)
                    cubicTo(120f * sx, 238f * sy, 134f * sx, 200f * sy, 164f * sx, 176f * sy)
                    cubicTo(194f * sx, 154f * sy, 232f * sx, 154f * sy, 256f * sx, 174f * sy)
                    close()
                }
                val fruitBrush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFFFC46B),
                        0.50f to Color(0xFFEE742A),
                        1.0f to Color(0xFFBA3A15),
                    ),
                    center = Offset(206f * sx, 218f * sy),
                    radius = 205f * sx,
                )

                // Crisp geometric sage leaf
                val leaf = Path().apply {
                    moveTo(262f * sx, 150f * sy)
                    cubicTo(264f * sx, 112f * sy, 298f * sx, 90f * sy, 336f * sx, 92f * sy)
                    cubicTo(334f * sx, 130f * sy, 300f * sx, 152f * sy, 262f * sx, 150f * sy)
                    close()
                }
                val leafBrush = Brush.linearGradient(
                    colors = listOf(Color(0xFF226A46), Color(0xFF4DB27E)),
                    start = Offset(266f * sx, 148f * sy),
                    end = Offset(332f * sx, 94f * sy),
                )

                onDrawBehind {
                    drawPath(path = fruit, brush = fruitBrush)
                    drawPath(path = leaf, brush = leafBrush)
                }
            },
    )
}
