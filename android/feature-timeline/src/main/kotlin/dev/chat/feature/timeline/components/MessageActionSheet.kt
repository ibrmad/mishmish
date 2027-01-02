package dev.chat.feature.timeline.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowBendUpLeft
import com.adamglin.phosphoricons.bold.ArrowBendUpRight
import com.adamglin.phosphoricons.bold.Checks
import com.adamglin.phosphoricons.regular.ChatCircleText
import com.adamglin.phosphoricons.regular.Copy
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.PushPin
import com.adamglin.phosphoricons.regular.PushPinSlash
import com.adamglin.phosphoricons.regular.Star
import com.adamglin.phosphoricons.regular.Trash
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.MediaAlbumItemUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.ReadReceiptUserUi
import dev.chat.core.rust.model.TimelineRowUi
import kotlinx.collections.immutable.ImmutableList
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val QuickReactionEmojis = listOf("❤️", "👍", "😂", "😮", "😢", "🔥")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageActionSheet(
    row: TimelineRowUi,
    isPinned: Boolean = false,
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onReplyInThread: (() -> Unit)? = null,
    onForward: () -> Unit = {},
    onSelect: (() -> Unit)? = null,
    onTogglePin: ((eventId: String, currentlyPinned: Boolean) -> Unit)? = null,
    onSaveSticker: ((MessageContentUi.Sticker) -> Unit)? = null,
    onSaveGif: ((MediaAlbumItemUi) -> Unit)? = null,
    onCopy: (String) -> Unit,
    onEdit: (eventId: String, currentText: String) -> Unit,
    onDelete: (eventId: String) -> Unit,
) {
    val palette = LocalChatPalette.current
    val textContent = row.content as? MessageContentUi.Text
    val stickerContent = row.content as? MessageContentUi.Sticker
    val singleGifItem = (row.content as? MessageContentUi.MediaAlbum)
        ?.items
        ?.singleOrNull()
        ?.takeIf { it.isGif && it.mxcUri.startsWith("mxc://") }
    val serverEventId = row.eventId?.takeIf { it.startsWith("$") }
    val canForward = textContent == null ||
        (textContent.plainBody.isNotBlank() &&
            textContent.plainBody != "Message deleted" &&
            !textContent.plainBody.startsWith("Unable to decrypt") &&
            textContent.plainBody != "Unencrypted media blocked in this private chat")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.canvasBackground,
        shape = MishmishSheetShape,
        dragHandle = { MishmishSheetDragHandle() },
        scrimColor = Color.Black.copy(alpha = 0.08f),
    ) {
        BlurBehindWindow()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Quick Emoji Reaction Pill Bar with crisp staggered GPU reveal & active reaction highlight
            val reduced = rememberReducedMotion()
            val cardBorder = BorderStroke(
                width = 0.5.dp,
                color = palette.cardBorder.copy(alpha = if (palette.isDark) 0.72f else 0.55f),
            )
            val myReactions = remember(row.reactions) {
                row.reactions.filter { it.includesMe }.map { it.emoji }.toSet()
            }
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.cardSurface,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    QuickReactionEmojis.forEachIndexed { idx, emoji ->
                        val isReacted = emoji in myReactions
                        val reveal = remember(emoji) { Animatable(if (reduced) 1f else 0f) }
                        LaunchedEffect(emoji, reduced) {
                            if (!reduced) {
                                reveal.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(
                                        durationMillis = 200,
                                        delayMillis = idx * 24,
                                        easing = ChatMotion.EaseOutQuint,
                                    ),
                                )
                            } else {
                                reveal.snapTo(1f)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .graphicsLayer {
                                    val p = reveal.value
                                    val s = 0.72f + 0.28f * p
                                    scaleX = s
                                    scaleY = s
                                    translationY = (1f - p) * 10.dp.toPx()
                                    alpha = p.coerceIn(0f, 1f)
                                }
                                .clip(CircleShape)
                                .background(if (isReacted) palette.accentSoft else palette.subtleSurface)
                                .tactileClickable(
                                    onClick = {
                                        onReact(emoji)
                                        onDismiss()
                                    },
                                    role = Role.Button,
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.88f,
                                )
                                .semantics {
                                    selected = isReacted
                                    contentDescription = if (isReacted) {
                                        "Remove $emoji reaction"
                                    } else {
                                        "React with $emoji"
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                border = if (isReacted) {
                                    BorderStroke(1.dp, palette.accent.copy(alpha = 0.58f))
                                } else {
                                    null
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = emoji,
                                        fontSize = 22.sp,
                                        modifier = Modifier.clearAndSetSemantics {},
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (row.readBy.isNotEmpty()) {
                SeenByReadersCard(readers = row.readBy)
            }

            // Grouped Actions Card with calm warm-sand medallions (coral/red reserved for destructive)
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.cardSurface,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ActionSheetRow(
                        icon = PhosphorIcons.Bold.ArrowBendUpLeft,
                        label = "Reply",
                        mirrorIconInRtl = true,
                        onClick = {
                            onReply()
                            onDismiss()
                        },
                    )

                    if (onReplyInThread != null && serverEventId != null && canForward) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Regular.ChatCircleText,
                            label = "Reply in thread",
                            onClick = {
                                onReplyInThread()
                                onDismiss()
                            },
                        )
                    }

                    if (canForward) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Bold.ArrowBendUpRight,
                            label = "Forward",
                            mirrorIconInRtl = true,
                            onClick = {
                                onForward()
                                onDismiss()
                            },
                        )
                    }

                    if (onSelect != null) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Bold.Checks,
                            label = "Select",
                            onClick = {
                                onSelect()
                                onDismiss()
                            },
                        )
                    }

                    if (canForward && serverEventId != null && onTogglePin != null) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = if (isPinned) {
                                PhosphorIcons.Regular.PushPinSlash
                            } else {
                                PhosphorIcons.Regular.PushPin
                            },
                            label = if (isPinned) "Unpin message" else "Pin message",
                            onClick = {
                                onTogglePin(serverEventId, isPinned)
                                onDismiss()
                            },
                        )
                    }

                    if (stickerContent != null && onSaveSticker != null) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Regular.Star,
                            label = "Save sticker",
                            onClick = {
                                onSaveSticker(stickerContent)
                                onDismiss()
                            },
                        )
                    }

                    if (singleGifItem != null && onSaveGif != null) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Regular.Star,
                            label = "Save GIF",
                            onClick = {
                                onSaveGif(singleGifItem)
                                onDismiss()
                            },
                        )
                    }

                    if (textContent != null && textContent.plainBody.isNotBlank()) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Regular.Copy,
                            label = "Copy text",
                            onClick = {
                                onCopy(textContent.plainBody)
                                onDismiss()
                            },
                        )
                    }

                    if (row.isOwn && serverEventId != null && textContent != null) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Regular.PencilSimple,
                            label = "Edit message",
                            onClick = {
                                onEdit(serverEventId, textContent.plainBody)
                                onDismiss()
                            },
                        )
                    }

                    if (row.isOwn && serverEventId != null) {
                        ActionSheetDivider()
                        ActionSheetRow(
                            icon = PhosphorIcons.Regular.Trash,
                            label = "Delete message",
                            tint = palette.destructive,
                            medallionBg = palette.destructiveSoft,
                            onClick = {
                                onDelete(serverEventId)
                                onDismiss()
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ActionSheetDivider() {
    val palette = LocalChatPalette.current
    HorizontalDivider(
        color = palette.divider.copy(alpha = 0.72f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(start = 66.dp, end = 16.dp),
    )
}

@Composable
private fun ActionSheetRow(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    medallionBg: Color = LocalChatPalette.current.subtleSurface,
    mirrorIconInRtl: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .tactileClickable(onClick = onClick, pressedScale = 0.985f)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconMedallion(
            icon = icon,
            contentDescription = null,
            tint = tint,
            containerColor = medallionBg,
            visualSize = 38.dp,
            iconSize = 19.dp,
            iconModifier = if (mirrorIconInRtl) Modifier.mirrorInRtl() else Modifier,
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}

@Composable
private fun SeenByReadersCard(readers: ImmutableList<ReadReceiptUserUi>) {
    val palette = LocalChatPalette.current
    val maxVisible = 6
    val visibleReaders = remember(readers) { readers.take(maxVisible) }
    val remainingCount = (readers.size - visibleReaders.size).coerceAtLeast(0)
    val headerLabel = if (readers.size == 1) "Seen by" else "Seen by ${readers.size}"

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = palette.cardSurface,
        border = BorderStroke(
            width = 0.5.dp,
            color = palette.cardBorder.copy(alpha = if (palette.isDark) 0.72f else 0.55f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = PhosphorIcons.Bold.Checks,
                    contentDescription = null,
                    tint = palette.accentContent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accentContent,
                )
            }
            visibleReaders.forEach { reader ->
                val timeText = remember(reader.timestampMs) {
                    if (reader.timestampMs > 0L) {
                        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(reader.timestampMs))
                    } else {
                        null
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TactileAvatar(
                        seedKey = reader.userId,
                        displayName = reader.displayName,
                        avatarModel = matrixAvatarRequest(reader.avatarMxc, sizePx = 96),
                        size = 30.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = reader.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (timeText != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
            if (remainingCount > 0) {
                Text(
                    text = "+$remainingCount more",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(start = 40.dp),
                )
            }
        }
    }
}
