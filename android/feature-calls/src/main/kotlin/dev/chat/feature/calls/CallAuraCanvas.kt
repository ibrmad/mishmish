package dev.chat.feature.calls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fluid, zero-allocation GPU canvas aura combining layered organic morphing blobs and
 * modulated acoustic wave contours around the caller's avatar.
 *
 * - Calms down into a gentle breathing silhouette when idle.
 * - Swells organically with higher harmonic motion and radiating wave contours when speaking or ringing.
 * - Renders a clean static organic halo when system reduced motion is enabled.
 */
@Composable
internal fun OrganicVoiceBlobAura(
    seedKey: String,
    activeEnergy: Float,
    isRinging: Boolean = false,
    canvasSize: Dp = 256.dp,
    avatarDiameter: Dp = 126.dp,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val contactTint = rememberCallAmbientTint(seedKey)

    val targetEnergy = when {
        isRinging -> 0.85f
        else -> activeEnergy.coerceIn(0f, 1f)
    }
    val smoothEnergyState = animateFloatAsState(
        targetValue = targetEnergy,
        animationSpec = chatMotionSpec(ChatMotion.ease(320)),
        label = "blob_aura_energy",
    )

    // Single monotonic phase clock in seconds; pauses cleanly under reduced motion.
    val timeSecState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    timeSecState.floatValue += dt
                }
                lastNanos = frameNanos
            }
        }
    }

    // Pre-allocated Path and vertex scratch buffers for zero per-frame GC churn
    val scratch = remember { BlobScratchBuffers(pointCount = 18) }

    Canvas(modifier = modifier.size(canvasSize)) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val avatarRadius = avatarDiameter.toPx() * 0.5f
        val maxRadius = size.minDimension * 0.5f
        val t = if (reduced) 0.8f else timeSecState.floatValue
        val energy = smoothEnergyState.value

        // Blend warm contact swatch toward luminous sage as voice/ring energy rises,
        // while giving radiating waves a distinct luminous ivory-sage rim so they read crisply over the blobs.
        val primaryGlow = lerp(contactTint, CallStageTokens.Sage, 0.38f + 0.44f * energy)
        val secondaryGlow = lerp(contactTint, CallStageTokens.Persimmon, 0.32f * (1f - energy * 0.6f))
        val waveRimColor = lerp(CallStageTokens.WarmIvory, CallStageTokens.Sage, 0.52f)

        // 1. Outermost soft radial atmospheric bloom
        val bloomRadius = (avatarRadius * (1.62f + 0.30f * energy)).coerceAtMost(maxRadius)
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to primaryGlow.copy(alpha = 0.28f + 0.14f * energy),
                    0.55f to primaryGlow.copy(alpha = 0.10f + 0.06f * energy),
                    1.0f to Color.Transparent,
                ),
                center = Offset(cx, cy),
                radius = bloomRadius,
            ),
            center = Offset(cx, cy),
            radius = bloomRadius,
        )

        // 2. Expanding organic acoustic wave contours with luminous rim contrast
        if (!reduced && (energy > 0.08f || isRinging)) {
            val wavePeriod = if (isRinging) 2.25f else 1.85f
            val waveCount = if (isRinging || energy > 0.65f) 3 else 2
            for (waveIdx in 0 until waveCount) {
                val progress = ((t / wavePeriod) + waveIdx.toFloat() / waveCount) % 1f
                // Ease-out expansion curve: 1 - (1 - p)^3
                val eased = 1f - (1f - progress) * (1f - progress) * (1f - progress)
                val waveBaseR = avatarRadius * (1.05f + (0.68f + 0.24f * energy) * eased)
                val waveAmp = avatarRadius * (0.048f + 0.048f * energy) * (1f - eased * 0.30f)
                val waveAlpha = (1f - progress) * (1f - progress) * (0.48f + 0.24f * energy)

                if (waveAlpha > 0.01f) {
                    buildOrganicBlobPath(
                        scratch = scratch,
                        cx = cx,
                        cy = cy,
                        baseRadius = waveBaseR,
                        ampA = waveAmp,
                        freqA = 3f,
                        phaseA = t * 1.4f + waveIdx * 2.1f,
                        ampB = waveAmp * 0.55f,
                        freqB = 5f,
                        phaseB = -t * 1.85f + waveIdx * 1.3f,
                        ampC = waveAmp * 0.35f,
                        freqC = 2f,
                        phaseC = t * 0.9f,
                    )
                    drawPath(
                        path = scratch.path,
                        color = waveRimColor.copy(alpha = waveAlpha),
                        style = Stroke(
                            width = (1.1f + 1.0f * (1f - progress)).dp.toPx(),
                            cap = StrokeCap.Round,
                        ),
                    )
                }
            }
        }

        // 3. Outer slow counter-rotating organic liquid blob
        val outerBlobR = avatarRadius * (1.22f + 0.16f * energy + 0.025f * sin(t * 1.7f))
        val outerAmp = avatarRadius * (0.065f + 0.075f * energy)
        buildOrganicBlobPath(
            scratch = scratch,
            cx = cx,
            cy = cy,
            baseRadius = outerBlobR,
            ampA = outerAmp,
            freqA = 3f,
            phaseA = t * (0.95f + 0.85f * energy),
            ampB = outerAmp * 0.62f,
            freqB = 4f,
            phaseB = -t * (1.25f + 0.75f * energy) + 1.1f,
            ampC = outerAmp * 0.38f,
            freqC = 2f,
            phaseC = t * 0.65f + 2.4f,
        )
        drawBlobFill(
            path = scratch.path,
            cx = cx,
            cy = cy,
            radius = outerBlobR + outerAmp * 1.8f,
            innerColor = secondaryGlow.copy(alpha = 0.24f + 0.14f * energy),
            outerColor = primaryGlow.copy(alpha = 0.06f + 0.08f * energy),
        )

        // 4. Mid energetic liquid blob rotating opposite direction
        val midBlobR = avatarRadius * (1.13f + 0.12f * energy + 0.02f * cos(t * 2.2f))
        val midAmp = avatarRadius * (0.055f + 0.065f * energy)
        buildOrganicBlobPath(
            scratch = scratch,
            cx = cx,
            cy = cy,
            baseRadius = midBlobR,
            ampA = midAmp,
            freqA = 3f,
            phaseA = -t * (1.35f + 1.05f * energy) + 0.7f,
            ampB = midAmp * 0.68f,
            freqB = 5f,
            phaseB = t * (1.65f + 0.9f * energy) + 2.0f,
            ampC = midAmp * 0.35f,
            freqC = 2f,
            phaseC = -t * 0.9f,
        )
        drawBlobFill(
            path = scratch.path,
            cx = cx,
            cy = cy,
            radius = midBlobR + midAmp * 1.6f,
            innerColor = primaryGlow.copy(alpha = 0.34f + 0.18f * energy),
            outerColor = primaryGlow.copy(alpha = 0.10f + 0.10f * energy),
        )

        // 5. Inner luminous contour hugging the avatar smoothly
        val innerBlobR = avatarRadius * (1.06f + 0.06f * energy)
        val innerAmp = avatarRadius * (0.028f + 0.036f * energy)
        buildOrganicBlobPath(
            scratch = scratch,
            cx = cx,
            cy = cy,
            baseRadius = innerBlobR,
            ampA = innerAmp,
            freqA = 4f,
            phaseA = t * (1.8f + 0.9f * energy),
            ampB = innerAmp * 0.5f,
            freqB = 3f,
            phaseB = -t * 1.1f + 1.4f,
            ampC = innerAmp * 0.3f,
            freqC = 2f,
            phaseC = t * 0.8f,
        )
        drawPath(
            path = scratch.path,
            color = primaryGlow.copy(alpha = 0.28f + 0.34f * energy),
            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private class BlobScratchBuffers(val pointCount: Int) {
    val path = Path()
    val xs = FloatArray(pointCount)
    val ys = FloatArray(pointCount)
}

/**
 * Builds a closed C1-continuous organic contour using midpoint quadratic Beziers over
 * harmonic polar coordinates (zero allocations).
 */
private fun buildOrganicBlobPath(
    scratch: BlobScratchBuffers,
    cx: Float,
    cy: Float,
    baseRadius: Float,
    ampA: Float,
    freqA: Float,
    phaseA: Float,
    ampB: Float,
    freqB: Float,
    phaseB: Float,
    ampC: Float,
    freqC: Float,
    phaseC: Float,
) {
    val n = scratch.pointCount
    val step = (2.0 * PI / n).toFloat()
    for (i in 0 until n) {
        val theta = i * step
        val r = baseRadius +
            ampA * sin(freqA * theta + phaseA) +
            ampB * cos(freqB * theta + phaseB) +
            ampC * sin(freqC * theta + phaseC)
        scratch.xs[i] = cx + r * cos(theta)
        scratch.ys[i] = cy + r * sin(theta)
    }

    val path = scratch.path
    path.reset()
    val startMidX = (scratch.xs[n - 1] + scratch.xs[0]) * 0.5f
    val startMidY = (scratch.ys[n - 1] + scratch.ys[0]) * 0.5f
    path.moveTo(startMidX, startMidY)

    for (i in 0 until n) {
        val next = (i + 1) % n
        val midX = (scratch.xs[i] + scratch.xs[next]) * 0.5f
        val midY = (scratch.ys[i] + scratch.ys[next]) * 0.5f
        path.quadraticTo(scratch.xs[i], scratch.ys[i], midX, midY)
    }
    path.close()
}

private fun DrawScope.drawBlobFill(
    path: Path,
    cx: Float,
    cy: Float,
    radius: Float,
    innerColor: Color,
    outerColor: Color,
) {
    drawPath(
        path = path,
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to innerColor,
                0.78f to outerColor,
                1.0f to outerColor.copy(alpha = outerColor.alpha * 0.45f),
            ),
            center = Offset(cx, cy),
            radius = radius.coerceAtLeast(1f),
        ),
    )
}
