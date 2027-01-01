package dev.chat.feature.timeline.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette

enum class MarkdownFormatStyle(
    val label: String,
    val delimiter: String,
) {
    Bold("Bold", "**"),
    Italic("Italic", "*"),
    Strikethrough("Strike", "~~"),
    Code("Code", "`"),
    Spoiler("Spoiler", "||"),
}

data class FormattedSelectionResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
)

object MarkdownFormatter {
    /**
     * Wraps the selected range `[rawStart, rawEnd)` in [delimiter], or unwraps it when the same
     * delimiter already surrounds the selection. Handles single `*` (italic) cleanly alongside
     * `**` (bold) so combining Bold + Italic produces `***text***`.
     */
    fun toggleWrap(
        text: String,
        rawStart: Int,
        rawEnd: Int,
        delimiter: String,
    ): FormattedSelectionResult {
        if (delimiter.isEmpty() || text.isEmpty()) {
            return FormattedSelectionResult(
                text,
                rawStart.coerceIn(0, text.length),
                rawEnd.coerceIn(0, text.length),
            )
        }
        val start = minOf(rawStart, rawEnd).coerceIn(0, text.length)
        val end = maxOf(rawStart, rawEnd).coerceIn(0, text.length)
        if (start == end) {
            return FormattedSelectionResult(text, start, end)
        }

        val dLen = delimiter.length
        val outerMatches = if (delimiter == "*") {
            val leftStars = countStarsBefore(text, start)
            val rightStars = countStarsAfter(text, end)
            minOf(leftStars, rightStars) % 2 == 1
        } else {
            start >= dLen &&
                end + dLen <= text.length &&
                text.substring(start - dLen, start) == delimiter &&
                text.substring(end, end + dLen) == delimiter
        }

        if (outerMatches) {
            val unwrapped = buildString(text.length - dLen * 2) {
                append(text, 0, start - dLen)
                append(text, start, end)
                append(text, end + dLen, text.length)
            }
            return FormattedSelectionResult(
                text = unwrapped,
                selectionStart = start - dLen,
                selectionEnd = end - dLen,
            )
        }

        val selected = text.substring(start, end)
        val innerMatches = if (delimiter == "*") {
            val leadStars = selected.takeWhile { it == '*' }.length
            val trailStars = selected.takeLastWhile { it == '*' }.length
            selected.length > leadStars + trailStars && minOf(leadStars, trailStars) % 2 == 1
        } else {
            selected.length > dLen * 2 &&
                selected.startsWith(delimiter) &&
                selected.endsWith(delimiter)
        }

        if (innerMatches) {
            val inner = selected.substring(dLen, selected.length - dLen)
            val unwrapped = buildString(text.length - dLen * 2) {
                append(text, 0, start)
                append(inner)
                append(text, end, text.length)
            }
            return FormattedSelectionResult(
                text = unwrapped,
                selectionStart = start,
                selectionEnd = start + inner.length,
            )
        }

        val wrapped = buildString(text.length + dLen * 2) {
            append(text, 0, start)
            append(delimiter)
            append(selected)
            append(delimiter)
            append(text, end, text.length)
        }
        return FormattedSelectionResult(
            text = wrapped,
            selectionStart = start + dLen,
            selectionEnd = end + dLen,
        )
    }

    private fun countStarsBefore(text: String, index: Int): Int {
        var count = 0
        var i = index - 1
        while (i >= 0 && text[i] == '*') {
            count++
            i--
        }
        return count
    }

    private fun countStarsAfter(text: String, index: Int): Int {
        var count = 0
        var i = index
        while (i < text.length && text[i] == '*') {
            count++
            i++
        }
        return count
    }
}

@Composable
internal fun MarkdownFormatBar(
    onFormat: (MarkdownFormatStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.chromeSurface),
    ) {
        HorizontalDivider(
            color = palette.divider.copy(alpha = 0.72f),
            thickness = 0.5.dp,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarkdownFormatStyle.entries.forEach { style ->
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .tactileClickable(
                            onClick = { onFormat(style) },
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.94f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.subtleSurface,
                    ) {
                        Text(
                            text = style.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (style == MarkdownFormatStyle.Bold) FontWeight.Bold else FontWeight.Medium,
                            fontStyle = if (style == MarkdownFormatStyle.Italic) FontStyle.Italic else FontStyle.Normal,
                            textDecoration = if (style == MarkdownFormatStyle.Strikethrough) {
                                TextDecoration.LineThrough
                            } else {
                                TextDecoration.None
                            },
                            fontFamily = if (style == MarkdownFormatStyle.Code) {
                                FontFamily.Monospace
                            } else {
                                MaterialTheme.typography.labelMedium.fontFamily
                            },
                            color = if (style == MarkdownFormatStyle.Spoiler) {
                                palette.accentContent
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
    }
}
