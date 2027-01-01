package dev.chat.core.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chat.core.design.theme.LocalChatPalette
import kotlin.math.PI
import kotlin.math.sin

/**
 * Animated 3-dot wave typing indicator + label honoring [LocalReducedMotion].
 * Defers animated phase reads into `graphicsLayer` so animation runs with 0 recompositions/frame.
 */
@Composable
fun TypingIndicatorLabel(
    typingNames: List<String>,
    isDirect: Boolean,
    color: Color = LocalChatPalette.current.accentContent,
    modifier: Modifier = Modifier,
) {
    if (typingNames.isEmpty()) return
    val reduced = rememberReducedMotion()
    val label = when {
        isDirect -> "typing"
        typingNames.size == 1 -> "${typingNames.first()} is typing"
        typingNames.size == 2 -> "${typingNames[0]} and ${typingNames[1]} are typing"
        else -> "${typingNames.size} people are typing"
    }

    val phaseState: State<Float>? = if (reduced) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "typing_wave")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "typing_phase",
        )
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(3) { idx ->
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .graphicsLayer {
                            val phase = phaseState?.value
                            val wave = if (phase == null) 0.5f else ((sin(phase - idx * 0.9f) + 1f) * 0.5f)
                            translationY = -2.2.dp.toPx() * wave
                            alpha = 0.45f + 0.55f * wave
                        }
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
