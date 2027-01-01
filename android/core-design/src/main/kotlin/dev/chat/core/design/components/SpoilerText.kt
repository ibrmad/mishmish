package dev.chat.core.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.chat.core.design.theme.LocalChatPalette
import kotlin.math.sin

/**
 * Telegram-style interactive spoiler pill with shimmering particle overlay.
 * Tap once to reveal. Honors [LocalReducedMotion], stops all animations once revealed,
 * hides unrevealed text from TalkBack, and enforces a 48dp touch target.
 */
@Composable
fun SpoilerSpanPill(
    text: String,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    var revealed by remember(text) { mutableStateOf(false) }
    val reduced = rememberReducedMotion()
    val palette = LocalChatPalette.current

    // Only mount InfiniteTransition while hidden AND motion is enabled (0 Choreographer wakeups otherwise)
    val phaseState: State<Float>? = if (!revealed && !reduced) {
        val transition = rememberInfiniteTransition(label = "spoiler_particles")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 6.283185f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "spoiler_phase",
        )
    } else {
        null
    }

    Box(
        modifier = modifier
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = if (revealed) "Hide spoiler" else "Reveal spoiler",
            ) { revealed = !revealed }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = if (revealed) "Revealed" else "Hidden"
                contentDescription = if (revealed) text else "Hidden spoiler"
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .drawWithContent {
                    if (revealed) {
                        drawContent()
                    } else {
                        drawRect(palette.spoilerParticles.copy(alpha = 0.22f))
                        val phase = phaseState?.value ?: 0f
                        val count = ((size.width / 8.dp.toPx()).toInt()).coerceIn(6, 48)
                        for (i in 0 until count) {
                            val seedX = ((i * 73) % 100) / 100f
                            val seedY = ((i * 41) % 100) / 100f
                            val twinkle = if (phaseState == null) {
                                0.65f
                            } else {
                                (0.35f + 0.65f * ((sin(phase + i * 0.9f) + 1f) * 0.5f))
                            }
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
                modifier = if (revealed) {
                    Modifier
                } else {
                    Modifier
                        .alpha(0f)
                        .clearAndSetSemantics {}
                },
            )
        }
    }
}
