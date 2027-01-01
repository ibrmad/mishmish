package dev.chat.core.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chat.core.design.theme.LocalChatPalette
import kotlin.math.sin

/**
 * Telegram-style interactive spoiler pill with shimmering particle overlay.
 * Tap once to reveal.
 */
@Composable
fun SpoilerSpanPill(
    text: String,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    var revealed by remember(text) { mutableStateOf(false) }
    val palette = LocalChatPalette.current

    val transition = rememberInfiniteTransition(label = "spoiler_particles")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283185f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spoiler_phase",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { revealed = !revealed }
            .drawWithContent {
                if (revealed) {
                    drawContent()
                } else {
                    drawRect(palette.spoilerParticles.copy(alpha = 0.22f))
                    val count = ((size.width / 8.dp.toPx()).toInt()).coerceIn(6, 48)
                    for (i in 0 until count) {
                        val seedX = ((i * 73) % 100) / 100f
                        val seedY = ((i * 41) % 100) / 100f
                        val twinkle = (0.35f + 0.65f * ((sin(phase + i * 0.9f) + 1f) * 0.5f))
                        drawCircle(
                            color = palette.spoilerParticles.copy(alpha = twinkle),
                            radius = 1.4.dp.toPx(),
                            center = Offset(size.width * seedX, size.height * seedY),
                        )
                    }
                }
            }
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            color = textColor,
            modifier = Modifier.alpha(if (revealed) 1f else 0f),
        )
    }
}
