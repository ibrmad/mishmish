package dev.chat.feature.timeline.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowBendUpLeft
import com.adamglin.phosphoricons.bold.Check
import com.adamglin.phosphoricons.bold.Checks
import com.adamglin.phosphoricons.fill.Pause
import com.adamglin.phosphoricons.fill.Play
import com.adamglin.phosphoricons.regular.Clock
import com.adamglin.phosphoricons.regular.WarningCircle
import dev.chat.core.design.components.SpoilerSpanPill
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.VoiceWaveformCanvas
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.ReactionUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.SendStateUi
import dev.chat.core.rust.model.SpanKindUi
import dev.chat.core.rust.model.StyledSpanUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.feature.timeline.audio.VoicePlaybackState

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickerBubbleContent(
    content: MessageContentUi.Sticker,
    isOwn: Boolean,
    timeLabel: String,
    onDoubleTapReact: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val stickerReq = remember(content.mxcUri, content.encryptedFileJson) {
        if (content.mxcUri.startsWith("mxc://")) {
            MatrixMediaRequest(
                mxcUri = content.mxcUri,
                encryptedFileJson = content.encryptedFileJson,
                isThumbnail = false,
            )
        } else {
            null
        }
    }
    Column(
        horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
        modifier = Modifier
            .combinedClickable(
                onClick = {},
                onDoubleClick = onDoubleTapReact,
                onLongClick = onLongPress,
            )
            .padding(4.dp),
    ) {
        if (stickerReq != null) {
            AsyncImage(
                model = stickerReq,
                contentDescription = content.shortcode,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(148.dp),
            )
        } else {
            Text(text = content.emoji, fontSize = 86.sp)
        }
        Spacer(Modifier.height(4.dp))
        Surface(
            shape = CircleShape,
            color = palette.subtleSurface,
            border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.7f)),
        ) {
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = palette.secondaryText,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoNoteBubbleContent(
    content: MessageContentUi.VideoNote,
    onClick: () -> Unit,
    onDoubleTapReact: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Box(
        modifier = Modifier
            .size(188.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF473E36), Color(0xFF231E1A)),
                ),
            )
            .border(2.dp, palette.cardBorder, CircleShape)
            .combinedClickable(
                onClick = onClick,
                onDoubleClick = onDoubleTapReact,
                onLongClick = onLongPress,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .coralGlow(CircleShape, strength = 0.7f, radius = 14.dp)
                .clip(CircleShape)
                .background(palette.accent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = PhosphorIcons.Fill.Play,
                contentDescription = "Play video note",
                tint = Color.White,
                modifier = Modifier.size(26.dp),
            )
        }
        Text(
            text = content.durationLabel,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall.tabular(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun ReplyQuoteHeader(
    reply: ReplyPreviewUi,
    isOwn: Boolean,
    textColor: Color,
) {
    val palette = LocalChatPalette.current
    val pillBg = if (isOwn) Color.White.copy(alpha = 0.10f) else palette.subtleSurface
    val labelTint = if (isOwn) Color(0xFFF79B7D) else palette.accentContent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(pillBg)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = PhosphorIcons.Bold.ArrowBendUpLeft,
            contentDescription = null,
            tint = labelTint,
            modifier = Modifier.size(14.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = reply.senderName,
                style = MaterialTheme.typography.labelSmall,
                color = labelTint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = reply.snippet,
                style = MaterialTheme.typography.bodySmall,
                color = textColor.copy(alpha = 0.80f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RichTextContent(
    spans: List<StyledSpanUi>,
    textColor: Color,
    isOwn: Boolean,
) {
    val codeBg = if (isOwn) Color.White.copy(alpha = 0.12f) else LocalChatPalette.current.subtleSurface
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        spans.forEach { span ->
            when (span.kind) {
                SpanKindUi.Spoiler -> SpoilerSpanPill(
                    text = span.text,
                    textColor = textColor,
                )

                SpanKindUi.Bold -> Text(
                    text = span.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )

                SpanKindUi.Italic -> Text(
                    text = span.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = FontStyle.Italic,
                )

                SpanKindUi.Strikethrough -> Text(
                    text = span.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = TextDecoration.LineThrough,
                )

                SpanKindUi.InlineCode, SpanKindUi.CodeBlock -> Text(
                    text = span.text,
                    color = textColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(codeBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )

                else -> Text(
                    text = span.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
fun VoiceNoteBubble(
    stableId: String,
    content: MessageContentUi.VoiceNote,
    isOwn: Boolean,
    playbackState: VoicePlaybackState,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val isActive = playbackState.activeId == stableId
    val isPlaying = isActive && playbackState.isPlaying
    val progress = if (isActive) playbackState.progress else 0f
    val inactiveWave = if (isOwn) {
        palette.outgoingSecondaryText.copy(alpha = 0.42f)
    } else {
        palette.secondaryText.copy(alpha = 0.35f)
    }
    val activeWave = if (isOwn) Color(0xFFF2734B) else palette.accent
    val durationTint = if (isOwn) palette.outgoingSecondaryText else palette.secondaryText

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.width(244.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .tactileClickable(onClick = onTogglePlay, pressedScale = 0.90f),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .coralGlow(CircleShape, strength = 0.55f, radius = 10.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) PhosphorIcons.Fill.Pause else PhosphorIcons.Fill.Play,
                    contentDescription = if (isPlaying) "Pause voice note" else "Play voice note",
                    tint = Color.White,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            VoiceWaveformCanvas(
                samples = content.waveform,
                progress = progress,
                activeColor = activeWave,
                inactiveColor = inactiveWave,
                onSeek = onSeek,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = content.durationLabel,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = durationTint,
            )
        }
    }
}

@Composable
internal fun DeliveryStatusRow(
    timeLabel: String,
    isOwn: Boolean,
    sendState: SendStateUi,
    metaColor: Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = metaColor,
        )
        if (isOwn) {
            val (icon, tint) = when (sendState) {
                SendStateUi.Sending -> PhosphorIcons.Regular.Clock to metaColor
                SendStateUi.Sent -> PhosphorIcons.Bold.Check to metaColor
                SendStateUi.Read -> PhosphorIcons.Bold.Checks to Color(0xFFF2734B)
                SendStateUi.Failed -> PhosphorIcons.Regular.WarningCircle to palette.destructive
            }
            Icon(
                imageVector = icon,
                contentDescription = sendState.name,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReactionPillsRow(
    reactions: List<ReactionUi>,
    onReactionClick: (String) -> Unit,
) {
    val palette = LocalChatPalette.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 5.dp),
    ) {
        reactions.forEach { reaction ->
            Surface(
                shape = CircleShape,
                color = if (reaction.includesMe) palette.accentSoft else palette.cardSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (reaction.includesMe) palette.accent else palette.cardBorder,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .tactileClickable(
                            onClick = { onReactionClick(reaction.emoji) },
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.88f,
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(text = reaction.emoji, fontSize = 13.sp)
                    Text(
                        text = reaction.count.toString(),
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = if (reaction.includesMe) {
                            palette.accentContent
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
    }
}

fun TimelineRowUi.previewSnippet(): String = when (val c = content) {
    is MessageContentUi.Text -> c.plainBody
    is MessageContentUi.MediaAlbum -> "Photo album (${c.items.size} items)"
    is MessageContentUi.VoiceNote -> "Voice message (${c.durationLabel})"
    is MessageContentUi.VideoNote -> "Video note (${c.durationLabel})"
    is MessageContentUi.Sticker -> "${c.emoji} Sticker"
}
