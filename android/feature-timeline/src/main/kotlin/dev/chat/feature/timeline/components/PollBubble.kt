package dev.chat.feature.timeline.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.Check
import com.adamglin.phosphoricons.regular.ChartBar
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.PollOptionUi
import kotlin.math.roundToInt

/**
 * Interactive Matrix poll bubble with animated draw-phase vote bars, single/multi-select
 * toggling, undisclosed-poll privacy handling, and optional poll closing for the creator.
 */
@Composable
internal fun PollBubbleContent(
    content: MessageContentUi.Poll,
    isOwn: Boolean,
    canEndPoll: Boolean,
    selectionMode: Boolean,
    textColor: Color,
    metaColor: Color,
    onVote: (List<String>) -> Unit,
    onEndPoll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val showCounts = content.isDisclosed || content.isEnded
    var showConfirmEnd by remember { mutableStateOf(false) }

    val selectedIds = remember(content.options) {
        content.options.filter { it.selectedByMe }.map { it.id }
    }
    // Optimistic local selection keeps rapid multi-select taps in sync before server echo lands
    var optimisticSelectedIds by remember(content.options) { mutableStateOf(selectedIds) }

    val subtitle = when {
        content.isEnded -> "Poll closed"
        !content.isDisclosed && content.maxSelections > 1 ->
            "Select up to ${content.maxSelections} · Votes hidden until closed"
        !content.isDisclosed -> "Votes hidden until closed"
        content.maxSelections > 1 -> "Select up to ${content.maxSelections}"
        content.totalVotes == 0 -> "Tap an option to vote"
        else -> null
    }

    Column(
        modifier = modifier
            .widthIn(min = 236.dp, max = 284.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = PhosphorIcons.Regular.ChartBar,
                contentDescription = null,
                tint = if (isOwn) palette.outgoingSecondaryText else palette.accentContent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = if (content.isEnded) "Closed poll" else "Poll",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isOwn) palette.outgoingSecondaryText else palette.accentContent,
            )
        }

        Text(
            text = content.question,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
        )

        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = metaColor,
            )
        }

        Spacer(Modifier.height(2.dp))

        val optionTrackColor = if (isOwn) {
            textColor.copy(alpha = 0.08f)
        } else {
            palette.subtleSurface
        }
        val optionFillColor = if (isOwn) {
            palette.accent.copy(alpha = 0.24f)
        } else {
            palette.accentSoft
        }
        val optionBorderColor = if (isOwn) {
            textColor.copy(alpha = 0.14f)
        } else {
            palette.cardBorder
        }
        val maxOptionCount = remember(content.options) {
            content.options.maxOfOrNull { it.voteCount } ?: 0
        }

        content.options.forEach { option ->
            val isChecked = option.id in optimisticSelectedIds
            val fraction = if (showCounts && content.totalVotes > 0) {
                (option.voteCount.toFloat() / content.totalVotes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val pctLabel = if (showCounts && content.totalVotes > 0) {
                "${(fraction * 100f).roundToInt()}%"
            } else {
                null
            }
            val isWinner = content.isEnded && showCounts && maxOptionCount > 0 && option.voteCount == maxOptionCount
            PollOptionRow(
                option = option,
                isChecked = isChecked,
                fraction = fraction,
                pctLabel = pctLabel,
                showCounts = showCounts,
                isWinner = isWinner,
                isMultiSelect = content.maxSelections > 1,
                interactive = !content.isEnded && !selectionMode,
                isRtl = isRtl,
                textColor = textColor,
                metaColor = metaColor,
                trackColor = optionTrackColor,
                fillColor = optionFillColor,
                borderColor = optionBorderColor,
                accentColor = palette.accent,
                accentContentColor = if (isOwn) textColor else palette.accentContent,
                onClick = {
                    val next = computeNextPollSelection(
                        currentSelected = optimisticSelectedIds,
                        tappedId = option.id,
                        maxSelections = content.maxSelections,
                    )
                    optimisticSelectedIds = next
                    onVote(next)
                },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val footerText = when {
                !showCounts -> if (optimisticSelectedIds.isNotEmpty()) "Vote recorded" else "Votes hidden"
                content.totalVotes == 0 -> "No votes yet"
                content.totalVotes == 1 -> "1 vote"
                else -> "${content.totalVotes} votes"
            }
            Text(
                text = footerText,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = metaColor,
            )

            if (canEndPoll && !content.isEnded && !selectionMode) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = { showConfirmEnd = true },
                            role = Role.Button,
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.94f,
                        )
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "End poll",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isOwn) textColor else palette.accentContent,
                    )
                }
            }
        }
    }

    if (showConfirmEnd) {
        AlertDialog(
            onDismissRequest = { showConfirmEnd = false },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "End this poll?",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Text(
                    text = "No new votes will be accepted, and final results will be shown to everyone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmEnd = false
                        onEndPoll()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("End poll", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmEnd = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }
}

@Composable
private fun PollOptionRow(
    option: PollOptionUi,
    isChecked: Boolean,
    fraction: Float,
    pctLabel: String?,
    showCounts: Boolean,
    isWinner: Boolean,
    isMultiSelect: Boolean,
    interactive: Boolean,
    isRtl: Boolean,
    textColor: Color,
    metaColor: Color,
    trackColor: Color,
    fillColor: Color,
    borderColor: Color,
    accentColor: Color,
    accentContentColor: Color,
    onClick: () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val animatedFraction = animateFloatAsState(
        targetValue = fraction,
        animationSpec = chatMotionSpec(ChatMotion.ease(260)),
        label = "poll_option_bar",
    )
    val shape = RoundedCornerShape(12.dp)
    val activeBorder by animateColorAsState(
        targetValue = if (isChecked || isWinner) {
            accentColor.copy(alpha = 0.65f)
        } else {
            borderColor
        },
        animationSpec = chatMotionSpec(ChatMotion.ease(160)),
        label = "poll_option_border",
    )
    val indicatorFill by animateColorAsState(
        targetValue = if (isChecked) accentColor else Color.Transparent,
        animationSpec = chatMotionSpec(ChatMotion.ease(160)),
        label = "poll_indicator_fill",
    )
    val indicatorBorder by animateColorAsState(
        targetValue = if (isChecked) accentColor else metaColor.copy(alpha = 0.65f),
        animationSpec = chatMotionSpec(ChatMotion.ease(160)),
        label = "poll_indicator_border",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(trackColor)
            .drawBehind {
                val f = animatedFraction.value.coerceIn(0f, 1f)
                if (f > 0.005f) {
                    val barW = size.width * f
                    val left = if (isRtl) size.width - barW else 0f
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(left, 0f),
                        size = Size(barW, size.height),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    )
                }
            }
            .border(
                width = if (isChecked || isWinner) 1.25.dp else 0.75.dp,
                color = activeBorder,
                shape = shape,
            )
            .then(
                if (interactive) {
                    Modifier
                        .tactileClickable(
                            onClick = onClick,
                            role = if (isMultiSelect) Role.Checkbox else Role.RadioButton,
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.98f,
                        )
                        .semantics {
                            if (isMultiSelect) {
                                toggleableState = ToggleableState(isChecked)
                            } else {
                                selected = isChecked
                            }
                        }
                } else {
                    Modifier.semantics {
                        if (isMultiSelect) {
                            toggleableState = ToggleableState(isChecked)
                        } else {
                            selected = isChecked
                        }
                    }
                },
            )
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val indicatorShape = if (isMultiSelect) RoundedCornerShape(5.dp) else CircleShape
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(indicatorShape)
                .background(indicatorFill)
                .border(
                    width = 1.5.dp,
                    color = indicatorBorder,
                    shape = indicatorShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = isChecked,
                enter = if (reduced) {
                    fadeIn(tween(1))
                } else {
                    scaleIn(initialScale = 0.65f, animationSpec = tween(150, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(130))
                },
                exit = if (reduced) {
                    fadeOut(tween(1))
                } else {
                    scaleOut(targetScale = 0.65f, animationSpec = tween(110)) + fadeOut(tween(100))
                },
            ) {
                Icon(
                    imageVector = PhosphorIcons.Bold.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = option.text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isChecked || isWinner) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showCounts && pctLabel != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = pctLabel,
                style = MaterialTheme.typography.labelSmall.tabular(),
                fontWeight = if (isWinner || isChecked) FontWeight.Bold else FontWeight.Medium,
                color = if (isWinner || isChecked) accentContentColor else metaColor,
            )
        }
    }
}

internal fun computeNextPollSelection(
    currentSelected: List<String>,
    tappedId: String,
    maxSelections: Int,
): List<String> {
    val limit = maxSelections.coerceAtLeast(1)
    if (limit == 1) {
        return if (currentSelected.contains(tappedId)) emptyList() else listOf(tappedId)
    }
    return if (currentSelected.contains(tappedId)) {
        currentSelected.filterNot { it == tappedId }
    } else if (currentSelected.size < limit) {
        currentSelected + tappedId
    } else {
        // Replace oldest selection when at multi-select cap
        currentSelected.drop(1) + tappedId
    }
}
