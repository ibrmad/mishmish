package dev.chat.feature.calls

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import kotlin.math.PI
import kotlin.math.sin

internal object CallStageTokens {
    val StageDeep = Color(0xFF120F0D)
    val StageMid = Color(0xFF1B1613)
    val SurfaceChrome = Color(0xFF241F1B)
    val SurfaceSheet = Color(0xFF201B18)
    val SurfaceElevated = Color(0xFF2C2621)
    val ChromeBorder = Color(0xFF3E352F)
    val WarmIvory = Color(0xFFFAF6F0)
    val WarmSand = Color(0xFFC2B8AE)
    val WarmDim = Color(0xFF8C8177)
    val Sage = Color(0xFF52B788)
    val SageDeep = Color(0xFF2B7A57)
    val SageSoft = Color(0xFF1C352A)
    val Persimmon = Color(0xFFF2734B)
    val Crimson = Color(0xFFC83A2B)
    val Amber = Color(0xFFE59D3E)
    val DarkInk = Color(0xFF1A1512)
}

/**
 * Resolves the deterministic warm Mishmish contact swatch for subtle ambient stage tinting.
 */
@Composable
internal fun rememberCallAmbientTint(seedKey: String): Color {
    val swatches = LocalChatPalette.current.avatarSwatches
    return remember(seedKey, swatches) {
        val index = (seedKey.hashCode() and 0x7FFFFFFF) % swatches.size
        swatches[index]
    }
}

/**
 * Warm dark espresso cinema stage with a soft, contact-tinted radial bloom at the upper hearth,
 * optionally enriched by a blurred ambient portrait wash when the contact has an avatar photo.
 * In [editorialPosterMode] (used on incoming calls), the portrait washes more richly across the
 * upper canvas with a deeper bottom vignette for strong foreground contrast.
 */
@Composable
internal fun CallAmbientBackdrop(
    seedKey: String,
    speakingBoost: Float = 0f,
    avatarMxc: String? = null,
    editorialPosterMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val tint = rememberCallAmbientTint(seedKey)
    val clampedBoost = speakingBoost.coerceIn(0f, 1f)
    val avatarModel = remember(avatarMxc) { matrixAvatarRequest(avatarMxc) }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to CallStageTokens.StageMid,
                        0.55f to CallStageTokens.StageDeep,
                        1.0f to Color(0xFF0E0C0A),
                    ),
                ),
            )
            // Upper contact-swatch atmospheric wash
            val center = Offset(size.width * 0.5f, size.height * 0.34f)
            val radius = size.maxDimension * (0.58f + 0.06f * clampedBoost)
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to tint.copy(alpha = 0.26f + 0.10f * clampedBoost),
                        0.52f to tint.copy(alpha = 0.09f + 0.04f * clampedBoost),
                        1.0f to Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ),
                center = center,
                radius = radius,
            )
        }

        // Blurred ambient portrait wash on Android 12+ so the dark stage reflects the caller's warmth
        if (avatarModel != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AsyncImage(
                model = avatarModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (editorialPosterMode) {
                            0.38f + 0.06f * clampedBoost
                        } else {
                            0.20f + 0.06f * clampedBoost
                        }
                        scaleX = if (editorialPosterMode) 1.12f else 1.18f
                        scaleY = if (editorialPosterMode) 1.12f else 1.18f
                    }
                    .blur(if (editorialPosterMode) 32.dp else 58.dp),
            )
            // Warm espresso vignette preserving crisp ivory legibility everywhere
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = if (editorialPosterMode) {
                                arrayOf(
                                    0.0f to CallStageTokens.StageDeep.copy(alpha = 0.52f),
                                    0.38f to CallStageTokens.StageDeep.copy(alpha = 0.34f),
                                    0.72f to CallStageTokens.StageDeep.copy(alpha = 0.78f),
                                    1.0f to Color(0xFF0C0A08).copy(alpha = 0.95f),
                                )
                            } else {
                                arrayOf(
                                    0.0f to CallStageTokens.StageDeep.copy(alpha = 0.62f),
                                    0.42f to CallStageTokens.StageDeep.copy(alpha = 0.46f),
                                    0.78f to CallStageTokens.StageDeep.copy(alpha = 0.76f),
                                    1.0f to Color(0xFF0D0B09).copy(alpha = 0.92f),
                                )
                            },
                        ),
                    ),
            )
        }
    }
}

/**
 * Compact 3-bar acoustic activity equalizer that animates cleanly on the GPU when someone is speaking.
 */
@Composable
internal fun VoiceActivityBars(
    active: Boolean,
    tint: Color = CallStageTokens.Sage,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val phaseState = if (active && !reduced) {
        val transition = rememberInfiniteTransition(label = "voice_bars")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 760, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "voice_bars_phase",
        )
    } else {
        null
    }

    Row(
        modifier = modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val offsets = floatArrayOf(0f, 1.3f, 2.5f)
        for (offset in offsets) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(12.dp)
                    .graphicsLayer {
                        val phase = phaseState?.value
                        scaleY = when {
                            !active -> 0.28f
                            phase == null -> 0.72f
                            else -> 0.32f + 0.68f * ((sin(phase + offset) + 1f) * 0.5f)
                        }
                    }
                    .clip(CircleShape)
                    .background(tint),
            )
        }
    }
}
