package dev.chat.feature.timeline.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.theme.LocalChatPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

internal enum class ComposerCaptureMode {
    Voice,
    VideoNote,
}

internal object ComposerMetrics {
    const val HOLD_TO_RECORD_DELAY_MS = 180L
    const val RESTING_WAVEFORM_LEVEL = 14

    fun toggleCaptureMode(current: ComposerCaptureMode): ComposerCaptureMode = when (current) {
        ComposerCaptureMode.Voice -> ComposerCaptureMode.VideoNote
        ComposerCaptureMode.VideoNote -> ComposerCaptureMode.Voice
    }

    fun capsuleCornerRadiusDp(isExpandedShape: Boolean): Float =
        if (isExpandedShape) 22f else 28f

    /**
     * Left-pads [samples] with quiet resting bars and clamps every value to `10..100`
     * so live waveforms scroll smoothly right-to-left at a constant bar count.
     */
    fun normalizeLiveWaveform(samples: List<Int>, targetBars: Int): List<Int> {
        if (targetBars <= 0) return emptyList()
        if (samples.isEmpty()) return List(targetBars) { RESTING_WAVEFORM_LEVEL }
        val tail = if (samples.size > targetBars) {
            samples.subList(samples.size - targetBars, samples.size)
        } else {
            samples
        }
        val padCount = (targetBars - tail.size).coerceAtLeast(0)
        return buildList(targetBars) {
            repeat(padCount) { add(RESTING_WAVEFORM_LEVEL) }
            for (sample in tail) {
                add(sample.coerceIn(10, 100))
            }
        }
    }
}

/**
 * Frosted warm-glass modifier tailored for the floating chat composer and its companion
 * floating decks. Blurs the sibling timeline [hazeState] cleanly with a warm alabaster/basalt
 * tint, top-lit specular hairline rim, and opaque fallback when [hazeState] is unavailable.
 */
@Composable
internal fun Modifier.composerGlass(
    hazeState: HazeState?,
    shape: Shape,
    focused: Boolean,
    recording: Boolean = false,
    shadow: Boolean = true,
    animateRim: Boolean = true,
): Modifier {
    val palette = LocalChatPalette.current
    val dark = palette.isDark
    val active = focused || recording

    val targetTopRim = when {
        recording -> palette.accent.copy(alpha = if (dark) 0.78f else 0.72f)
        focused -> if (dark) palette.accentContent.copy(alpha = 0.50f) else palette.accent.copy(alpha = 0.48f)
        dark -> Color.White.copy(alpha = 0.14f)
        else -> Color.White.copy(alpha = 0.92f)
    }
    val targetBottomRim = when {
        recording -> palette.accent.copy(alpha = if (dark) 0.45f else 0.42f)
        focused -> if (dark) palette.accentContent.copy(alpha = 0.28f) else palette.accent.copy(alpha = 0.28f)
        dark -> Color.White.copy(alpha = 0.04f)
        else -> palette.cardBorder.copy(alpha = 0.72f)
    }
    val topRim: Color
    val bottomRim: Color
    if (animateRim) {
        topRim = animateColorAsState(
            targetValue = targetTopRim,
            animationSpec = chatMotionSpec(ChatMotion.ease(160)),
            label = "composer_glass_rim_top",
        ).value
        bottomRim = animateColorAsState(
            targetValue = targetBottomRim,
            animationSpec = chatMotionSpec(ChatMotion.ease(160)),
            label = "composer_glass_rim_bottom",
        ).value
    } else {
        topRim = targetTopRim
        bottomRim = targetBottomRim
    }
    val tintAlpha = when {
        dark && active -> 0.93f
        dark -> 0.88f
        active -> 0.93f
        else -> 0.88f
    }
    val baseSurface = if (dark) Color(0xFF221E1A) else palette.cardSurface
    val fallbackSurface = (if (dark) Color(0xFF241F1B) else palette.cardSurface).copy(alpha = 0.96f)
    val rimBrush = remember(topRim, bottomRim) {
        Brush.verticalGradient(listOf(topRim, bottomRim))
    }

    return this
        .then(
            if (shadow) {
                Modifier.dropShadow(
                    shape = shape,
                    shadow = Shadow(
                        radius = if (dark) 18.dp else 20.dp,
                        color = if (dark) {
                            Color.Black.copy(alpha = 0.44f)
                        } else {
                            Color(0xFF241F1C).copy(alpha = 0.11f)
                        },
                        offset = DpOffset(0.dp, 6.dp),
                    ),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .then(
            if (hazeState != null) {
                Modifier.hazeEffect(
                    state = hazeState,
                    style = HazeStyle(
                        backgroundColor = palette.canvasBackground,
                        tint = HazeTint(baseSurface.copy(alpha = tintAlpha)),
                        blurRadius = 22.dp,
                        noiseFactor = 0.025f,
                        fallbackTint = HazeTint(fallbackSurface),
                    ),
                )
            } else {
                Modifier.background(fallbackSurface)
            },
        )
        .border(
            width = if (active) 1.dp else 0.75.dp,
            brush = rimBrush,
            shape = shape,
        )
}

/**
 * Soft non-interactive bottom gradient scrim seated beneath the floating composer so scrolling
 * messages dissolve cleanly while staying subtly visible through the frosted glass.
 */
@Composable
internal fun ComposerBottomScrim(
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to palette.canvasBackground.copy(alpha = 0f),
                        0.55f to palette.canvasBackground.copy(alpha = 0.42f),
                        1.0f to palette.canvasBackground.copy(alpha = 0.84f),
                    ),
                ),
            ),
    )
}
