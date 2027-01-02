package dev.chat.feature.timeline.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.CaretLeft
import com.adamglin.phosphoricons.bold.CaretRight
import com.adamglin.phosphoricons.bold.CaretUp
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.regular.LockSimpleOpen
import com.adamglin.phosphoricons.regular.Trash
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chrisbanes.haze.HazeState
import kotlinx.collections.immutable.ImmutableList

/**
 * Single-pass scrolling amplitude waveform drawn in the Canvas draw phase (zero per-bar
 * composables) for active and locked voice recordings inside the floating composer.
 */
@Composable
internal fun LiveRecordingWaveformCanvas(
    samples: ImmutableList<Int>,
    activeColor: Color,
    mutedColor: Color,
    barCount: Int,
    modifier: Modifier = Modifier,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val count = barCount.coerceAtLeast(1)
    val normalized = remember(samples, count) {
        ComposerMetrics.normalizeLiveWaveform(samples, count)
    }
    Canvas(
        modifier = modifier
            .height(24.dp)
            .semantics { contentDescription = "Live recording audio level" },
    ) {
        val gapPx = 2.5.dp.toPx()
        val barWidth = ((size.width - gapPx * (count - 1)) / count)
            .coerceIn(1.75.dp.toPx(), 3.25.dp.toPx())
        val totalUsedWidth = count * barWidth + (count - 1) * gapPx
        val startOffsetX = ((size.width - totalUsedWidth) * 0.5f).coerceAtLeast(0f)
        val minBarHeight = 3.dp.toPx()
        val corner = CornerRadius(barWidth * 0.5f, barWidth * 0.5f)
        val restingLevel = ComposerMetrics.RESTING_WAVEFORM_LEVEL

        for (i in 0 until count) {
            val sampleIdx = if (isRtl) count - 1 - i else i
            val level = normalized[sampleIdx]
            val fraction = level / 100f
            val barHeight = minBarHeight + fraction * (size.height - minBarHeight)
            val left = startOffsetX + i * (barWidth + gapPx)
            val top = (size.height - barHeight) * 0.5f
            val isLiveSample = level > restingLevel
            drawRoundRect(
                color = if (isLiveSample) activeColor else mutedColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = corner,
            )
        }
    }
}

/**
 * Replaces the text input row content inside the floating capsule during active voice capture.
 * Shows live pulsing indicator, tabular timer, live amplitude waveform, and either an RTL-aware
 * slide-to-cancel hint rail (hold mode) or a trash cancel button (locked mode).
 */
@Composable
internal fun ComposerRecordingBar(
    isLocked: Boolean,
    recordingSeconds: Int,
    recordingAmplitude: Float,
    recordingWaveform: ImmutableList<Int>,
    cancelArmed: Boolean,
    holdCancelDragPx: () -> Float,
    cancelThresholdPx: Float,
    reducedMotion: Boolean,
    onCancelRecording: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val minutes = recordingSeconds / 60
    val seconds = (recordingSeconds % 60).toString().padStart(2, '0')
    val mutedBar = palette.secondaryText.copy(alpha = 0.30f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isLocked) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .tactileClickable(
                        onClick = onCancelRecording,
                        feedback = TactileFeedback.Tap,
                        pressedScale = 0.88f,
                    )
                    .semantics { contentDescription = "Cancel recording" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Regular.Trash,
                    contentDescription = null,
                    tint = palette.destructive,
                    modifier = Modifier.size(21.dp),
                )
            }
        } else {
            Spacer(Modifier.width(14.dp))
        }

        RecordingPulseDot(
            color = palette.accent,
            amplitude = recordingAmplitude,
            reducedMotion = reducedMotion,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "$minutes:$seconds",
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(Modifier.width(10.dp))

        if (isLocked) {
            LiveRecordingWaveformCanvas(
                samples = recordingWaveform,
                activeColor = palette.accent,
                mutedColor = mutedBar,
                barCount = 28,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
        } else {
            LiveRecordingWaveformCanvas(
                samples = recordingWaveform,
                activeColor = palette.accentContent,
                mutedColor = mutedBar,
                barCount = 12,
                modifier = Modifier.width(56.dp),
            )
            Spacer(Modifier.width(8.dp))
            val hintColor = if (cancelArmed) palette.destructive else palette.secondaryText
            Row(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        val dragX = holdCancelDragPx()
                        val p = (dragX / cancelThresholdPx).coerceIn(0f, 1f)
                        val shift = if (reducedMotion) 0f else dragX * 0.48f
                        translationX = if (isRtl) shift else -shift
                        alpha = (1f - p * 0.35f).coerceIn(0.45f, 1f)
                    },
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isRtl) {
                        PhosphorIcons.Bold.CaretRight
                    } else {
                        PhosphorIcons.Bold.CaretLeft
                    },
                    contentDescription = null,
                    tint = hintColor,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (cancelArmed) "Release" else "Slide to cancel",
                    style = MaterialTheme.typography.bodySmall,
                    color = hintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

/**
 * Floating frosted-glass slide-up-to-lock pill hovering above the right capture orb
 * while the user holds to record a voice note.
 */
@Composable
internal fun RecordingLockTrackPill(
    hazeState: HazeState?,
    lockArmed: Boolean,
    holdLockDragPx: () -> Float,
    lockThresholdPx: Float,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val pillShape = RoundedCornerShape(22.dp)
    val baseModifier = modifier
        .graphicsLayer {
            val dragY = holdLockDragPx()
            val p = (dragY / lockThresholdPx).coerceIn(0f, 1f)
            translationY = if (reducedMotion) 0f else -dragY * 0.42f
            val s = if (reducedMotion) 1f else 1f + 0.1f * p
            scaleX = s
            scaleY = s
        }
        .width(42.dp)

    val surfaceModifier = if (lockArmed) {
        baseModifier
            .coralGlow(pillShape, strength = 0.72f, radius = 12.dp)
            .clip(pillShape)
            .background(palette.accent)
    } else {
        baseModifier.composerGlass(
            hazeState = hazeState,
            shape = pillShape,
            focused = false,
            recording = true,
        )
    }

    Column(
        modifier = surfaceModifier.padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = if (lockArmed) {
                PhosphorIcons.Fill.Lock
            } else {
                PhosphorIcons.Regular.LockSimpleOpen
            },
            contentDescription = "Slide up to lock recording",
            tint = if (lockArmed) Color.White else palette.accentContent,
            modifier = Modifier.size(18.dp),
        )
        Icon(
            imageVector = PhosphorIcons.Bold.CaretUp,
            contentDescription = null,
            tint = if (lockArmed) {
                Color.White.copy(alpha = 0.88f)
            } else {
                palette.secondaryText.copy(alpha = 0.75f)
            },
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
internal fun RecordingPulseDot(
    color: Color,
    amplitude: Float,
    reducedMotion: Boolean,
) {
    val progressState = if (reducedMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "recording_pulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1050, easing = ChatMotion.EaseOutQuint),
                repeatMode = RepeatMode.Restart,
            ),
            label = "recording_pulse_progress",
        )
    }
    Box(
        modifier = Modifier.size(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (progressState != null) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        val progress = progressState.value
                        val haloScale = 1f + (0.85f + amplitude * 0.65f) * progress
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = ((1f - progress) * (0.36f + amplitude * 0.24f)).coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
    }
}
