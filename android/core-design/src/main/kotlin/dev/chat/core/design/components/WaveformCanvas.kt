package dev.chat.core.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList

/**
 * Single-pass Canvas waveform renderer for MSC3245/MSC3246 voice messages.
 * Zero per-bar composables -> zero composition overhead at 120fps.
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
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { tapOffset ->
                    if (size.width > 0) {
                        onSeek((tapOffset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            },
    ) {
        val barCount = samples.size.coerceAtLeast(1)
        val gapPx = 2.dp.toPx()
        val barWidth = ((size.width - gapPx * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val minBarHeight = 3.dp.toPx()

        for (i in 0 until barCount) {
            val normalized = (samples[i].coerceIn(0, 100) / 100f)
            val barHeight = (minBarHeight + normalized * (size.height - minBarHeight))
            val left = i * (barWidth + gapPx)
            val top = (size.height - barHeight) / 2f
            val fraction = (i + 0.5f) / barCount.toFloat()
            val color = if (fraction <= progress) activeColor else inactiveColor

            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = corner,
            )
        }
    }
}
