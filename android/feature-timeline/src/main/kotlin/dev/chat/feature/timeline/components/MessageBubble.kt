package dev.chat.feature.timeline.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.bold.Check
import com.adamglin.phosphoricons.fill.Heart
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.SwipeToReplyBox
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.LinkPreviewUi
import dev.chat.core.rust.model.MediaAlbumItemUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.SpanKindUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.feature.timeline.MediaAlbumMosaic
import dev.chat.feature.timeline.audio.VoicePlaybackState
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimelineBubbleRow(
    row: TimelineRowUi,
    isDirectChat: Boolean = false,
    groupedWithPrevious: Boolean = false,
    groupedWithNext: Boolean = false,
    highlighted: Boolean = false,
    inThreadView: Boolean = false,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    playbackStateFlow: StateFlow<VoicePlaybackState>,
    onToggleVoicePlay: (stableId: String, mxcUri: String, encryptedFileJson: String?) -> Unit,
    onSeekVoice: (stableId: String, fraction: Float) -> Unit,
    onCycleVoiceSpeed: () -> Unit = {},
    onPhotoClick: (MediaAlbumItemUi) -> Unit,
    onFileClick: (MessageContentUi.FileAttachment) -> Unit = {},
    onVideoNoteClick: (mxcUri: String, encryptedFileJson: String?) -> Unit = { _, _ -> },
    resolveVideoThumbnailFile: (suspend (MatrixMediaRequest) -> java.io.File?)? = null,
    resolveLottieStickerJson: (suspend (MatrixMediaRequest) -> String?)? = null,
    linkPreviewsEnabled: Boolean = false,
    linkPreviewsByUrl: ImmutableMap<String, LinkPreviewUi> = persistentMapOf(),
    onRequestLinkPreview: (String) -> Unit = {},
    onOpenThread: (threadRootEventId: String) -> Unit = {},
    onVotePoll: (List<String>) -> Unit = {},
    onEndPoll: () -> Unit = {},
    onReply: () -> Unit,
    onReplyQuoteClick: (eventId: String) -> Unit = {},
    onDoubleTapReact: () -> Unit,
    onLongPress: () -> Unit,
    onReactionClick: (String) -> Unit,
    animatePopIn: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val view = LocalView.current
    val uriHandler = LocalUriHandler.current
    val reduced = rememberReducedMotion()
    val alignment = if (row.isOwn) Alignment.CenterEnd else Alignment.CenterStart
    val bubbleColor = if (row.isOwn) palette.outgoingBubble else palette.incomingBubble
    val bubbleBorder: BorderStroke? = when {
        highlighted -> BorderStroke(2.dp, palette.accent)
        !row.isOwn && !palette.isDark -> BorderStroke(0.5.dp, palette.incomingBubbleBorder)
        else -> null
    }
    val textColor = if (row.isOwn) palette.outgoingText else palette.incomingText
    val metaColor = if (row.isOwn) palette.outgoingSecondaryText else palette.secondaryText
    val bubbleShape = if (row.isOwn) {
        RoundedCornerShape(
            topStart = 20.dp,
            topEnd = if (groupedWithPrevious) 6.dp else 20.dp,
            bottomStart = 20.dp,
            bottomEnd = if (groupedWithNext) 6.dp else 5.dp,
        )
    } else {
        RoundedCornerShape(
            topStart = if (groupedWithPrevious) 6.dp else 20.dp,
            topEnd = 20.dp,
            bottomStart = if (groupedWithNext) 6.dp else 5.dp,
            bottomEnd = 20.dp,
        )
    }

    // Only allocate pop-in Animatable for genuinely newly arriving messages
    val popProgress = if (animatePopIn && !reduced) {
        remember(row.stableId) { Animatable(0f) }.also { anim ->
            LaunchedEffect(row.stableId) {
                if (anim.value < 1f) {
                    anim.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = 560f,
                        ),
                    )
                }
            }
        }
    } else {
        null
    }

    // Playful double-tap heart burst (overlay & Animatables mounted ONLY when triggered)
    var heartBurstSeq by remember { mutableIntStateOf(0) }

    val triggerDoubleTap = {
        if (selectionMode) {
            ChatHaptics.tap(view)
            onToggleSelect()
        } else {
            ChatHaptics.confirm(view)
            if (!reduced) heartBurstSeq++
            onDoubleTapReact()
        }
    }

    val triggerLongPress = {
        if (selectionMode) {
            ChatHaptics.tap(view)
            onToggleSelect()
        } else {
            ChatHaptics.grip(view)
            onLongPress()
        }
    }

    val bubbleBody: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = if (row.isOwn) Alignment.End else Alignment.Start,
                modifier = Modifier.widthIn(max = if (selectionMode) 280.dp else 312.dp),
            ) {
                when (val content = row.content) {
                    is MessageContentUi.Sticker -> {
                        StickerBubbleContent(
                            content = content,
                            isOwn = row.isOwn,
                            timeLabel = row.timeLabel,
                            sendState = row.sendState,
                            groupReadCount = if (!isDirectChat) row.readBy.size else 0,
                            resolveLottieStickerJson = resolveLottieStickerJson,
                            onDoubleTapReact = triggerDoubleTap,
                            onLongPress = triggerLongPress,
                        )
                    }

                    is MessageContentUi.VideoNote -> {
                        VideoNoteBubbleContent(
                            content = content,
                            isOwn = row.isOwn,
                            timeLabel = row.timeLabel,
                            sendState = row.sendState,
                            groupReadCount = if (!isDirectChat) row.readBy.size else 0,
                            resolveVideoThumbnailFile = resolveVideoThumbnailFile,
                            onClick = {
                                if (selectionMode) {
                                    ChatHaptics.tap(view)
                                    onToggleSelect()
                                } else {
                                    onVideoNoteClick(content.mxcUri, content.encryptedFileJson)
                                }
                            },
                            onDoubleTapReact = triggerDoubleTap,
                            onLongPress = triggerLongPress,
                        )
                    }

                    is MessageContentUi.MediaAlbum -> {
                        val singleCaption = content.items.singleOrNull()?.caption
                        Surface(
                            shape = bubbleShape,
                            color = bubbleColor,
                            border = bubbleBorder,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier.combinedClickable(
                                    onClick = {
                                        if (selectionMode) {
                                            ChatHaptics.tap(view)
                                            onToggleSelect()
                                        } else {
                                            content.items.firstOrNull()?.let(onPhotoClick)
                                        }
                                    },
                                    onDoubleClick = triggerDoubleTap,
                                    onLongClick = triggerLongPress,
                                ),
                            ) {
                                Box {
                                    MediaAlbumMosaic(
                                        items = content.items,
                                        aspectRatio = content.aspectRatio,
                                        onItemClick = { item ->
                                            if (selectionMode) {
                                                ChatHaptics.tap(view)
                                                onToggleSelect()
                                            } else {
                                                onPhotoClick(item)
                                            }
                                        },
                                        resolveVideoThumbnailFile = resolveVideoThumbnailFile,
                                    )
                                    if (singleCaption == null) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color(0xFF1A1613).copy(alpha = 0.84f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(8.dp),
                                        ) {
                                            DeliveryStatusRow(
                                                timeLabel = row.timeLabel,
                                                isOwn = row.isOwn,
                                                sendState = row.sendState,
                                                metaColor = Color(0xFFFAF7F2),
                                                groupReadCount = if (!isDirectChat) row.readBy.size else 0,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }
                                if (singleCaption != null) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = singleCaption,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = textColor,
                                        )
                                        DeliveryStatusRow(
                                            timeLabel = row.timeLabel,
                                            isOwn = row.isOwn,
                                            sendState = row.sendState,
                                            metaColor = metaColor,
                                            groupReadCount = if (!isDirectChat) row.readBy.size else 0,
                                            modifier = Modifier
                                                .align(Alignment.End)
                                                .padding(top = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        val showSenderName = !isDirectChat && row.showSenderHeader && !row.isOwn
                        val textContent = content as? MessageContentUi.Text
                        val shortInlineText = textContent?.takeIf {
                            !showSenderName &&
                                row.replyTo == null &&
                                !it.isEdited &&
                                it.spans.size == 1 &&
                                it.spans.first().kind == SpanKindUi.Plain &&
                                !it.spans.first().text.contains('\n') &&
                                !it.spans.first().text.contains('@') &&
                                !it.spans.first().text.contains("http://", ignoreCase = true) &&
                                !it.spans.first().text.contains("https://", ignoreCase = true) &&
                                it.spans.first().text.length <= 22
                        }

                        Surface(
                            shape = bubbleShape,
                            color = bubbleColor,
                            border = bubbleBorder,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                        ) {
                            if (shortInlineText != null) {
                                Row(
                                    modifier = Modifier
                                        .combinedClickable(
                                            onClick = {
                                                if (selectionMode) {
                                                    ChatHaptics.tap(view)
                                                    onToggleSelect()
                                                }
                                            },
                                            onDoubleClick = triggerDoubleTap,
                                            onLongClick = triggerLongPress,
                                        )
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = shortInlineText.spans.first().text,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = textColor,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    DeliveryStatusRow(
                                        timeLabel = row.timeLabel,
                                        isOwn = row.isOwn,
                                        sendState = row.sendState,
                                        metaColor = metaColor,
                                        groupReadCount = if (!isDirectChat) row.readBy.size else 0,
                                        modifier = Modifier.padding(bottom = 1.dp),
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .combinedClickable(
                                            onClick = {
                                                if (selectionMode) {
                                                    ChatHaptics.tap(view)
                                                    onToggleSelect()
                                                }
                                            },
                                            onDoubleClick = triggerDoubleTap,
                                            onLongClick = triggerLongPress,
                                        )
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                ) {
                                    if (showSenderName) {
                                        Text(
                                            text = row.senderName,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = palette.accentContent,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                    }

                                    row.replyTo?.let { reply ->
                                        ReplyQuoteHeader(
                                            reply = reply,
                                            isOwn = row.isOwn,
                                            textColor = textColor,
                                            onClick = {
                                                if (selectionMode) {
                                                    ChatHaptics.tap(view)
                                                    onToggleSelect()
                                                } else {
                                                    onReplyQuoteClick(reply.eventId)
                                                }
                                            },
                                        )
                                        Spacer(Modifier.height(6.dp))
                                    }

                                    when (content) {
                                        is MessageContentUi.Text -> {
                                            RichTextContent(
                                                spans = content.spans,
                                                textColor = textColor,
                                                isOwn = row.isOwn,
                                            )
                                            if (linkPreviewsEnabled) {
                                                val previewTarget = remember(content.spans) {
                                                    extractFirstPreviewableHttpsUrl(content.spans)
                                                }
                                                val canonicalKey = previewTarget?.first
                                                val openUrl = previewTarget?.second
                                                LaunchedEffect(canonicalKey, linkPreviewsEnabled) {
                                                    if (linkPreviewsEnabled && canonicalKey != null) {
                                                        onRequestLinkPreview(canonicalKey)
                                                    }
                                                }
                                                val preview = canonicalKey?.let { linkPreviewsByUrl[it] }
                                                if (preview != null && openUrl != null) {
                                                    Spacer(Modifier.height(6.dp))
                                                    LinkPreviewCard(
                                                        preview = preview,
                                                        isOwn = row.isOwn,
                                                        textColor = textColor,
                                                        metaColor = metaColor,
                                                        onClick = {
                                                            if (selectionMode) {
                                                                ChatHaptics.tap(view)
                                                                onToggleSelect()
                                                            } else {
                                                                try {
                                                                    uriHandler.openUri(openUrl)
                                                                } catch (_: Exception) {
                                                                    // Ignore devices with no browser handler
                                                                }
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }

                                        is MessageContentUi.FileAttachment -> {
                                            FileAttachmentBubble(
                                                content = content,
                                                isOwn = row.isOwn,
                                                textColor = textColor,
                                                metaColor = metaColor,
                                                onClick = {
                                                    if (selectionMode) {
                                                        ChatHaptics.tap(view)
                                                        onToggleSelect()
                                                    } else {
                                                        onFileClick(content)
                                                    }
                                                },
                                            )
                                        }

                                        is MessageContentUi.VoiceNote -> {
                                            VoiceNoteBubble(
                                                stableId = row.stableId,
                                                content = content,
                                                isOwn = row.isOwn,
                                                playbackStateFlow = playbackStateFlow,
                                                onTogglePlay = {
                                                    if (selectionMode) {
                                                        ChatHaptics.tap(view)
                                                        onToggleSelect()
                                                    } else {
                                                        onToggleVoicePlay(
                                                            row.stableId,
                                                            content.mxcUri,
                                                            content.encryptedFileJson,
                                                        )
                                                    }
                                                },
                                                onSeek = { pct -> onSeekVoice(row.stableId, pct) },
                                                onCycleSpeed = onCycleVoiceSpeed,
                                            )
                                        }

                                        is MessageContentUi.Poll -> {
                                            PollBubbleContent(
                                                content = content,
                                                isOwn = row.isOwn,
                                                canEndPoll = row.isOwn && (row.eventId?.startsWith("$") == true || row.stableId.startsWith("local_poll:")),
                                                selectionMode = selectionMode,
                                                textColor = textColor,
                                                metaColor = metaColor,
                                                onVote = onVotePoll,
                                                onEndPoll = onEndPoll,
                                            )
                                        }

                                        is MessageContentUi.MediaAlbum,
                                        is MessageContentUi.Sticker,
                                        is MessageContentUi.VideoNote,
                                        -> Unit
                                    }

                                    val editedPrefix = if (textContent?.isEdited == true ||
                                        (content as? MessageContentUi.Poll)?.isEdited == true
                                    ) {
                                        "edited · "
                                    } else {
                                        ""
                                    }
                                    DeliveryStatusRow(
                                        timeLabel = "$editedPrefix${row.timeLabel}",
                                        isOwn = row.isOwn,
                                        sendState = row.sendState,
                                        metaColor = metaColor,
                                        groupReadCount = if (!isDirectChat) row.readBy.size else 0,
                                        modifier = Modifier
                                            .align(Alignment.End)
                                            .padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                val threadSummary = row.threadSummary
                val threadEventId = row.eventId ?: row.stableId
                if (!inThreadView && !selectionMode && threadSummary != null && threadSummary.replyCount > 0) {
                    ThreadSummaryPill(
                        summary = threadSummary,
                        isOwn = row.isOwn,
                        onClick = { onOpenThread(threadEventId) },
                    )
                }

                if (row.reactions.isNotEmpty() && !selectionMode) {
                    ReactionPillsRow(
                        reactions = row.reactions,
                        onReactionClick = onReactionClick,
                    )
                }
            }

            if (heartBurstSeq > 0) {
                HeartBurstOverlay(
                    seq = heartBurstSeq,
                    tint = palette.accent,
                    onFinished = { heartBurstSeq = 0 },
                )
            }
        }
    }

    if (selectionMode) {
        val rowA11yLabel = remember(row.senderName, row.content) {
            "${row.senderName}: ${row.previewSnippet()}"
        }
        val overlayInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (isSelected) palette.accentSoft.copy(alpha = 0.55f) else Color.Transparent)
                .toggleable(
                    value = isSelected,
                    role = Role.Checkbox,
                    onValueChange = {
                        ChatHaptics.tap(view)
                        onToggleSelect()
                    },
                )
                .semantics { contentDescription = rowA11yLabel }
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) palette.accent else Color.Transparent)
                    .border(
                        width = 1.75.dp,
                        color = if (isSelected) palette.accent else palette.secondaryText.copy(alpha = 0.65f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = PhosphorIcons.Bold.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clearAndSetSemantics {},
                contentAlignment = alignment,
            ) {
                bubbleBody()
                // Intercept all bubble child taps (stickers, voice waveform, links, spoilers) cleanly
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable(
                            interactionSource = overlayInteraction,
                            indication = null,
                            onClick = {
                                ChatHaptics.tap(view)
                                onToggleSelect()
                            },
                        ),
                )
            }
        }
    } else {
        SwipeToReplyBox(
            onTriggerReply = onReply,
            contentAlignment = alignment,
            modifier = modifier
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Reply") {
                            onReply()
                            true
                        },
                        CustomAccessibilityAction("Message actions") {
                            onLongPress()
                            true
                        },
                    )
                }
                .then(
                    if (popProgress != null) {
                        Modifier.graphicsLayer {
                            val p = popProgress.value
                            val s = 0.95f + 0.05f * p
                            scaleX = s
                            scaleY = s
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p) * 16.dp.toPx()
                            transformOrigin = if (row.isOwn) {
                                TransformOrigin(0.95f, 0.92f)
                            } else {
                                TransformOrigin(0.05f, 0.92f)
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            bubbleBody()
        }
    }
}

@Composable
private fun HeartBurstOverlay(
    seq: Int,
    tint: Color,
    onFinished: () -> Unit,
) {
    val heartScale = remember { Animatable(0.2f) }
    val heartAlpha = remember { Animatable(1f) }
    val heartRise = remember { Animatable(0f) }

    LaunchedEffect(seq) {
        heartScale.snapTo(0.2f)
        heartAlpha.snapTo(1f)
        heartRise.snapTo(0f)
        val sJob = launch {
            heartScale.animateTo(
                targetValue = 1.12f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
            )
        }
        val rJob = launch {
            heartRise.animateTo(-34f, tween(520, easing = ChatMotion.EaseOutQuint))
        }
        val aJob = launch {
            heartAlpha.animateTo(0f, tween(460, delayMillis = 160))
        }
        sJob.join()
        rJob.join()
        aJob.join()
        onFinished()
    }

    Icon(
        imageVector = PhosphorIcons.Fill.Heart,
        contentDescription = null,
        tint = tint,
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = heartScale.value
                scaleY = heartScale.value
                translationY = heartRise.value.dp.toPx()
                alpha = heartAlpha.value
            },
    )
}
