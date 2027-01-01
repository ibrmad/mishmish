package dev.chat.core.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList

/**
 * Single-pass Canvas waveform renderer for MSC3245/MSC3246 voice messages.
 * Zero per-bar composables -> zero composition overhead at 120fps, 48dp touch target,
 * RTL-mirrored scrubbing, and TalkBack seek semantics.
 */
@Composable
fun VoiceWaveformCanvas(
    samples: ImmutableList<Int>,
    progress: Float,
    activeColor: Color,
    inactiveColor: Color,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val latestOnSeek by rememberUpdatedState(onSeek)
    val clampedProgress = progress.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = "Voice message progress"
                progressBarRangeInfo = ProgressBarRangeInfo(clampedProgress, 0f..1f)
                setProgress { target ->
                    latestOnSeek(target.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(isRtl) {
                detectTapGestures { tapOffset ->
                    if (size.width > 0) {
                        val raw = (tapOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestOnSeek(if (isRtl) 1f - raw else raw)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
        ) {
            val barCount = samples.size.coerceAtLeast(1)
            val gapPx = 2.dp.toPx()
            val barWidth = ((size.width - gapPx * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
            val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
            val minBarHeight = 3.dp.toPx()

            for (i in 0 until barCount) {
                val sampleIdx = if (isRtl) (barCount - 1 - i) else i
                val normalized = (samples[sampleIdx].coerceIn(0, 100) / 100f)
                val barHeight = (minBarHeight + normalized * (size.height - minBarHeight))
                val left = i * (barWidth + gapPx)
                val top = (size.height - barHeight) / 2f
                val fraction = (sampleIdx + 0.5f) / barCount.toFloat()
                val color = if (fraction <= clampedProgress) activeColor else inactiveColor

                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
            }
        }
    }
}
