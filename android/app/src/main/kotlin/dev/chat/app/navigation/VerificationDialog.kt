package dev.chat.app.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import kotlinx.collections.immutable.ImmutableList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.fill.Check
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.X
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.ActiveVerificationUi
import dev.chat.core.rust.model.VerificationEmojiUi
import dev.chat.core.rust.model.VerificationStageUi

/**
 * Interactive 7-emoji Matrix verification dialog shown globally for both self-verification
 * (between your own devices) and user-to-user verification.
 */
@Composable
internal fun VerificationDialog(
    state: ActiveVerificationUi,
    onAccept: () -> Unit,
    onConfirmMatch: () -> Unit,
    onMismatch: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val isTerminal = state.stage == VerificationStageUi.Done || state.stage == VerificationStageUi.Cancelled
    val targetTitle = if (state.isSelfVerification) {
        "Verify this phone"
    } else {
        "Verify ${state.otherDisplayName}"
    }

    Dialog(
        onDismissRequest = { if (isTerminal) onDismiss() else onCancel() },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = isTerminal),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = palette.cardSurface,
            border = BorderStroke(1.dp, palette.cardBorder),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val (badgeIcon, badgeTint, badgeBg) = when (state.stage) {
                    VerificationStageUi.Done -> Triple(
                        PhosphorIcons.Fill.Check,
                        palette.onlineGreen,
                        palette.onlineSoft,
                    )
                    VerificationStageUi.Cancelled -> Triple(
                        PhosphorIcons.Fill.X,
                        palette.destructive,
                        palette.destructiveSoft,
                    )
                    else -> Triple(
                        PhosphorIcons.Fill.Lock,
                        palette.accentContent,
                        palette.accentSoft,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = badgeIcon,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = when (state.stage) {
                        VerificationStageUi.Done -> "Verified"
                        VerificationStageUi.Cancelled -> "Verification stopped"
                        else -> targetTitle
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(8.dp))

                when (state.stage) {
                    VerificationStageUi.Requested -> {
                        val prompt = if (state.isSelfVerification) {
                            "Another device signed into your account wants to verify this phone with matching emojis."
                        } else {
                            "${state.otherDisplayName} wants to verify this chat with matching emojis."
                        }
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DialogPillButton(
                                label = "Decline",
                                containerColor = palette.subtleSurface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onCancel,
                                modifier = Modifier.weight(1f),
                            )
                            DialogPillButton(
                                label = "Accept",
                                containerColor = palette.accent,
                                contentColor = Color.White,
                                onClick = onAccept,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    VerificationStageUi.WaitingForOther,
                    VerificationStageUi.Ready,
                    VerificationStageUi.Confirmed,
                    -> {
                        val waitingCopy = when (state.stage) {
                            VerificationStageUi.Confirmed ->
                                "Waiting for ${state.otherDisplayName} to confirm…"
                            VerificationStageUi.Ready ->
                                "Preparing emoji comparison…"
                            else ->
                                "Waiting for ${state.otherDisplayName} to accept…"
                        }
                        Text(
                            text = waitingCopy,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(20.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 3.dp,
                            color = palette.accent,
                        )
                        Spacer(Modifier.height(22.dp))
                        DialogPillButton(
                            label = "Cancel",
                            containerColor = palette.subtleSurface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    VerificationStageUi.ShowingEmojis -> {
                        Text(
                            text = "Confirm that these emojis match on ${state.otherDisplayName}'s screen in the same order.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))

                        if (state.emojis.isNotEmpty()) {
                            EmojiComparisonGrid(emojis = state.emojis)
                        } else if (state.decimals.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = palette.subtleSurface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = state.decimals.joinToString("   "),
                                    style = MaterialTheme.typography.headlineSmall.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 18.dp, horizontal = 12.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DialogPillButton(
                                label = "Don't match",
                                containerColor = palette.destructiveSoft,
                                contentColor = palette.destructive,
                                onClick = onMismatch,
                                modifier = Modifier.weight(1f),
                            )
                            DialogPillButton(
                                label = "They match",
                                containerColor = palette.onlineGreen,
                                contentColor = Color.White,
                                onClick = onConfirmMatch,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    VerificationStageUi.Done -> {
                        val doneCopy = if (state.isSelfVerification) {
                            "This phone is now verified and trusted across your account."
                        } else {
                            "${state.otherDisplayName} is now verified on this phone."
                        }
                        Text(
                            text = doneCopy,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        DialogPillButton(
                            label = "Done",
                            containerColor = palette.onlineGreen,
                            contentColor = Color.White,
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    VerificationStageUi.Cancelled -> {
                        Text(
                            text = state.cancelReason ?: "Verification cancelled",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        DialogPillButton(
                            label = "Close",
                            containerColor = palette.subtleSurface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmojiComparisonGrid(emojis: ImmutableList<VerificationEmojiUi>) {
    val palette = LocalChatPalette.current
    val firstRow = emojis.take(4)
    val secondRow = emojis.drop(4).take(3)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.subtleSurface,
        border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                firstRow.forEach { emoji ->
                    EmojiTile(emoji = emoji, modifier = Modifier.weight(1f))
                }
            }
            if (secondRow.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(0.78f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    secondRow.forEach { emoji ->
                        EmojiTile(emoji = emoji, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmojiTile(
    emoji: VerificationEmojiUi,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = modifier.padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = emoji.symbol,
            fontSize = 30.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = emoji.description,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DialogPillButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .tactileClickable(
                onClick = onClick,
                feedback = TactileFeedback.Confirm,
                pressedScale = 0.95f,
            ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
            )
        }
    }
}
