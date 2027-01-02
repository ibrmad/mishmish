package dev.chat.feature.timeline.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowLeft
import com.adamglin.phosphoricons.regular.ChartBar
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.LinkPreviewUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.feature.timeline.audio.VoicePlaybackState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Dedicated Matrix Thread view (`m.thread`): displays the thread root message and all threaded
 * replies with native pagination, reactions, polls, and swipe-to-reply.
 */
@Composable
internal fun ThreadScreen(
    room: RoomSummaryUi,
    threadRootEventId: String,
    repository: ChatRepository,
    playbackStateFlow: StateFlow<VoicePlaybackState>,
    onToggleVoicePlay: (stableId: String, mxcUri: String, encryptedFileJson: String?) -> Unit,
    onSeekVoice: (stableId: String, fraction: Float) -> Unit,
    onCycleVoiceSpeed: () -> Unit,
    onOpenPhoto: (HeroPhotoPayload) -> Unit,
    onOpenVideo: (HeroVideoPayload) -> Unit,
    linkPreviewsEnabled: Boolean,
    linkPreviewsByUrl: ImmutableMap<String, LinkPreviewUi>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    val rows by key(room.roomId, threadRootEventId) {
        remember(room.roomId, threadRootEventId) {
            repository.observeThreadTimeline(room.roomId, threadRootEventId)
        }.collectAsStateWithLifecycle()
    }

    LifecycleStartEffect(room.roomId, threadRootEventId) {
        repository.startObservingThread(room.roomId, threadRootEventId)
        onStopOrDispose {
            repository.stopObservingThread(room.roomId, threadRootEventId)
        }
    }

    var draft by remember(threadRootEventId) { mutableStateOf("") }
    var replyTarget by remember(threadRootEventId) { mutableStateOf<ReplyPreviewUi?>(null) }
    var editTarget by remember(threadRootEventId) { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var stashedDraft by remember(threadRootEventId) { mutableStateOf<String?>(null) }
    var actionMenuRow by remember(threadRootEventId) { mutableStateOf<TimelineRowUi?>(null) }
    var forwardTargetRow by remember(threadRootEventId) { mutableStateOf<TimelineRowUi?>(null) }
    var showCreatePoll by remember(threadRootEventId) { mutableStateOf(false) }
    var pendingAutoScroll by remember(threadRootEventId) { mutableIntStateOf(0) }
    var composerHeightPx by remember(threadRootEventId) { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dynamicComposerBottom = if (composerHeightPx > 0) {
        with(density) { composerHeightPx.toDp() } + 6.dp
    } else {
        76.dp + navBarBottom
    }
    val threadHazeState = remember { HazeState() }
    val listState = rememberLazyListState()

    LaunchedEffect(pendingAutoScroll) {
        if (pendingAutoScroll > 0) {
            if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(listState, room.roomId, threadRootEventId) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && lastVisible >= layout.totalItemsCount - 4
        }.distinctUntilChanged().collect { nearTop ->
            if (nearTop) {
                repository.paginateOlderThreadMessages(room.roomId, threadRootEventId, limit = 30)
            }
        }
    }

    val replyCount = (rows.size - 1).coerceAtLeast(0)
    val threadScrolled by remember {
        derivedStateOf { listState.canScrollForward || listState.firstVisibleItemIndex > 0 }
    }
    val headerDividerAlpha = animateFloatAsState(
        targetValue = if (threadScrolled) 0.72f else 0f,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "thread_header_divider_alpha",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Thread top header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.canvasBackground)
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .tactileClickable(onClick = onBack, pressedScale = 0.88f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Bold.ArrowLeft,
                            contentDescription = "Back to chat",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .mirrorInRtl()
                                .size(21.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Thread",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when (replyCount) {
                                0 -> room.displayName
                                1 -> "${room.displayName} · 1 reply"
                                else -> "${room.displayName} · $replyCount replies"
                            },
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = { showCreatePoll = true },
                                pressedScale = 0.88f,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Regular.ChartBar,
                            contentDescription = "Create poll in thread",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                HorizontalDivider(
                    color = palette.divider,
                    thickness = 0.5.dp,
                    modifier = Modifier.graphicsLayer { alpha = headerDividerAlpha.value },
                )
            }

            // Thread messages list + floating frosted-glass reply composer
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(threadHazeState),
                ) {
                    if (rows.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = dynamicComposerBottom),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Loading thread…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.secondaryText,
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            reverseLayout = true,
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 14.dp,
                                bottom = dynamicComposerBottom,
                            ),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                        itemsIndexed(
                            items = rows,
                            key = { _, r -> r.stableId },
                            contentType = { _, r -> r.contentType },
                        ) { index, row ->
                            val newerRow = rows.getOrNull(index - 1)
                            val olderRow = rows.getOrNull(index + 1)
                            val groupedWithPrevious = olderRow != null &&
                                olderRow.senderName == row.senderName &&
                                olderRow.isOwn == row.isOwn &&
                                olderRow.dateGroupLabel == row.dateGroupLabel
                            val groupedWithNext = newerRow != null &&
                                newerRow.senderName == row.senderName &&
                                newerRow.isOwn == row.isOwn &&
                                newerRow.dateGroupLabel == row.dateGroupLabel
                            val isRootRow = row.eventId == threadRootEventId || row.stableId == threadRootEventId
                            val topSpacing = if (groupedWithPrevious) 2.dp else 9.dp

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (reduced) {
                                            Modifier
                                        } else {
                                            Modifier.animateItem(
                                                fadeInSpec = tween(180, easing = ChatMotion.EaseOutQuint),
                                                placementSpec = spring(dampingRatio = 0.88f, stiffness = 540f),
                                                fadeOutSpec = tween(140),
                                            )
                                        },
                                    )
                                    .padding(top = topSpacing),
                            ) {
                                TimelineBubbleRow(
                                    row = row,
                                    isDirectChat = room.isDirect,
                                    groupedWithPrevious = groupedWithPrevious,
                                    groupedWithNext = groupedWithNext,
                                    inThreadView = true,
                                    playbackStateFlow = playbackStateFlow,
                                    onToggleVoicePlay = onToggleVoicePlay,
                                    onSeekVoice = onSeekVoice,
                                    onCycleVoiceSpeed = onCycleVoiceSpeed,
                                    onPhotoClick = { item ->
                                        if (item.mxcUri.startsWith("mxc://")) {
                                            if (item.isVideo) {
                                                onOpenVideo(
                                                    HeroVideoPayload(
                                                        mxcUri = item.mxcUri,
                                                        encryptedFileJson = item.encryptedFileJson,
                                                        senderName = row.senderName,
                                                        timeLabel = row.timeLabel,
                                                    ),
                                                )
                                            } else {
                                                onOpenPhoto(
                                                    HeroPhotoPayload(
                                                        mxcUri = item.mxcUri,
                                                        encryptedFileJson = item.encryptedFileJson,
                                                        senderName = row.senderName,
                                                        timeLabel = row.timeLabel,
                                                        caption = item.caption,
                                                        eventId = item.eventId,
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                    onFileClick = { attachment ->
                                        repository.openFileAttachment(context, attachment)
                                    },
                                    onVideoNoteClick = { mxcUri, encryptedFileJson ->
                                        if (mxcUri.startsWith("mxc://")) {
                                            onOpenVideo(
                                                HeroVideoPayload(
                                                    mxcUri = mxcUri,
                                                    encryptedFileJson = encryptedFileJson,
                                                    senderName = row.senderName,
                                                    timeLabel = row.timeLabel,
                                                ),
                                            )
                                        }
                                    },
                                    resolveVideoThumbnailFile = repository::resolveVideoThumbnailFile,
                                    resolveLottieStickerJson = repository::resolveLottieStickerJson,
                                    linkPreviewsEnabled = linkPreviewsEnabled,
                                    linkPreviewsByUrl = linkPreviewsByUrl,
                                    onRequestLinkPreview = repository::requestLinkPreview,
                                    onVotePoll = { optionIds ->
                                        repository.votePoll(
                                            roomId = room.roomId,
                                            pollEventId = row.eventId ?: row.stableId,
                                            selectedOptionIds = optionIds,
                                            threadRootId = if (isRootRow) null else threadRootEventId,
                                        )
                                    },
                                    onEndPoll = {
                                        repository.endPoll(
                                            roomId = room.roomId,
                                            pollEventId = row.eventId ?: row.stableId,
                                            threadRootId = if (isRootRow) null else threadRootEventId,
                                        )
                                    },
                                    onReply = {
                                        replyTarget = ReplyPreviewUi(
                                            eventId = row.eventId ?: row.stableId,
                                            senderName = row.senderName,
                                            snippet = row.previewSnippet(),
                                        )
                                    },
                                    onDoubleTapReact = {
                                        val targetId = row.eventId ?: row.stableId
                                        if (isRootRow) {
                                            repository.toggleReaction(room.roomId, targetId, "❤️")
                                        } else {
                                            repository.toggleThreadReaction(room.roomId, threadRootEventId, targetId, "❤️")
                                        }
                                    },
                                    onLongPress = { actionMenuRow = row },
                                    onReactionClick = { emoji ->
                                        val targetId = row.eventId ?: row.stableId
                                        if (isRootRow) {
                                            repository.toggleReaction(room.roomId, targetId, emoji)
                                        } else {
                                            repository.toggleThreadReaction(room.roomId, threadRootEventId, targetId, emoji)
                                        }
                                    },
                                )

                                if (isRootRow && replyCount > 0) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 12.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        HorizontalDivider(
                                            color = palette.divider,
                                            thickness = 0.5.dp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = if (replyCount == 1) "1 reply" else "$replyCount replies",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = palette.secondaryText,
                                        )
                                        HorizontalDivider(
                                            color = palette.divider,
                                            thickness = 0.5.dp,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                }

                ComposerBottomScrim(
                    height = dynamicComposerBottom + 18.dp,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )

                // Thread reply composer (floating frosted-glass text/reply/poll capsule)
                MessageComposer(
                    draft = draft,
                    onDraftChange = { draft = it },
                    replyTarget = replyTarget,
                    onClearReply = { replyTarget = null },
                    editingPreview = editTarget?.second,
                    onCancelEdit = {
                        editTarget = null
                        draft = stashedDraft.orEmpty()
                        stashedDraft = null
                    },
                    suggestedStickers = emptyList(),
                    onSelectSuggestedSticker = {},
                    stickerDrawerOpen = false,
                    onToggleStickerDrawer = { showCreatePoll = true },
                    hazeState = threadHazeState,
                    showStickerToggle = false,
                    showVoiceAction = false,
                    showVideoNoteQuickToggle = false,
                    placeholderText = "Reply in thread",
                    isRecording = false,
                    recordingSeconds = 0,
                    onStartRecording = { false },
                    onCancelRecording = {},
                    onSendRecording = {},
                    onSendText = {
                        val text = draft.trim()
                        val editing = editTarget
                        if (editing != null) {
                            if (text.isNotEmpty()) {
                                if (editing.third) {
                                    repository.editMessage(room.roomId, editing.first, text)
                                } else {
                                    repository.editThreadMessage(room.roomId, threadRootEventId, editing.first, text)
                                }
                            }
                            editTarget = null
                            draft = stashedDraft.orEmpty()
                            stashedDraft = null
                        } else if (text.isNotEmpty()) {
                            repository.sendThreadTextOptimistic(
                                roomId = room.roomId,
                                threadRootId = threadRootEventId,
                                body = text,
                                replyTo = replyTarget,
                            )
                            draft = ""
                            replyTarget = null
                            pendingAutoScroll++
                        }
                    },
                    onPickMedia = {},
                    onCreatePoll = { showCreatePoll = true },
                    pollOnlyAttach = true,
                    onCapsuleHeightChanged = { composerHeightPx = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        actionMenuRow?.let { selectedRow ->
            val isRootRow = selectedRow.eventId == threadRootEventId || selectedRow.stableId == threadRootEventId
            MessageActionSheet(
                row = selectedRow,
                onDismiss = { actionMenuRow = null },
                onReact = { emoji ->
                    val targetId = selectedRow.eventId ?: selectedRow.stableId
                    if (isRootRow) {
                        repository.toggleReaction(room.roomId, targetId, emoji)
                    } else {
                        repository.toggleThreadReaction(room.roomId, threadRootEventId, targetId, emoji)
                    }
                },
                onReply = {
                    replyTarget = ReplyPreviewUi(
                        eventId = selectedRow.eventId ?: selectedRow.stableId,
                        senderName = selectedRow.senderName,
                        snippet = selectedRow.previewSnippet(),
                    )
                },
                onForward = { forwardTargetRow = selectedRow },
                onCopy = { text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Message", text))
                    repository.emitNoticeMessage("Copied")
                },
                onEdit = { eventId, currentText ->
                    replyTarget = null
                    if (editTarget == null) {
                        stashedDraft = draft
                    }
                    editTarget = Triple(eventId, currentText, isRootRow)
                    draft = currentText
                },
                onDelete = { eventId ->
                    if (isRootRow) {
                        repository.deleteMessage(room.roomId, eventId)
                    } else {
                        repository.deleteThreadMessage(room.roomId, threadRootEventId, eventId)
                    }
                },
            )
        }

        forwardTargetRow?.let { rowToForward ->
            val allRooms by repository.rooms.collectAsStateWithLifecycle()
            ForwardTargetBottomSheet(
                rows = persistentListOf(rowToForward),
                currentRoomId = room.roomId,
                rooms = allRooms,
                onSelectRoom = { targetRoom ->
                    forwardTargetRow = null
                    repository.forwardMessage(targetRoom.roomId, rowToForward)
                },
                onDismiss = { forwardTargetRow = null },
            )
        }

        if (showCreatePoll) {
            CreatePollSheet(
                onCreatePoll = { question, options, maxSelections, isDisclosed ->
                    repository.createPoll(
                        roomId = room.roomId,
                        question = question,
                        options = options,
                        maxSelections = maxSelections,
                        isDisclosed = isDisclosed,
                        threadRootId = threadRootEventId,
                    )
                    pendingAutoScroll++
                },
                onDismiss = { showCreatePoll = false },
            )
        }
    }
}
