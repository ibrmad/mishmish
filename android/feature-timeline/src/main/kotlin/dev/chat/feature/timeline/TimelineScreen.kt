package dev.chat.feature.timeline

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.feature.timeline.audio.VoicePlaybackController
import dev.chat.feature.timeline.audio.VoiceRecorderController
import dev.chat.feature.timeline.components.HeroMediaViewer
import dev.chat.feature.timeline.components.HeroPhotoPayload
import dev.chat.feature.timeline.components.HeroVideoPayload
import dev.chat.feature.timeline.components.HeroVideoPlayer
import dev.chat.feature.timeline.components.MessageActionSheet
import dev.chat.feature.timeline.components.MessageComposer
import dev.chat.feature.timeline.components.RoomInfoScreen
import dev.chat.feature.timeline.components.TimelineBubbleRow
import dev.chat.feature.timeline.components.TimelineJumpToLatestPill
import dev.chat.feature.timeline.components.TimelineTopBar
import dev.chat.feature.timeline.components.previewSnippet
import kotlinx.coroutines.launch

private val TimelineHeaderHeight = 64.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimelineScreen(
    room: RoomSummaryUi,
    repository: ChatRepository,
    onBack: () -> Unit,
    onStartVoiceCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    showBackButton: Boolean = true,
    initialHighlightEventId: String? = null,
    modifier: Modifier = Modifier,
) {
    val rows by remember(room.roomId) { repository.observeTimeline(room.roomId) }
        .collectAsStateWithLifecycle()
    val stickerPacks by repository.stickerPacks.collectAsStateWithLifecycle()
    val syncStatus by repository.syncStatus.collectAsStateWithLifecycle()
    val typingByRoom by repository.typingByRoom.collectAsStateWithLifecycle()
    val typingNames = typingByRoom[room.roomId].orEmpty()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()

    val recorderController = remember(context, scope) { VoiceRecorderController(context, scope) }
    val playbackController = remember(context, scope) { VoicePlaybackController(context, scope) }
    val isRecording by recorderController.isRecording.collectAsStateWithLifecycle()
    val recordingSeconds by recorderController.recordingSeconds.collectAsStateWithLifecycle()
    val playbackState by playbackController.state.collectAsStateWithLifecycle()

    DisposableEffect(recorderController, playbackController) {
        onDispose {
            recorderController.release()
            playbackController.release()
        }
    }

    LifecycleStartEffect(room.roomId) {
        repository.startObservingRoom(room.roomId)
        onStopOrDispose {
            recorderController.finish(send = false)
            playbackController.stop()
            repository.setTyping(room.roomId, false)
            repository.stopObservingRoom(room.roomId)
        }
    }

    val listState = rememberLazyListState()
    var pendingAutoScroll by remember(room.roomId) { mutableIntStateOf(0) }
    var lastTopStableId by remember(room.roomId) { mutableStateOf<String?>(null) }
    var unseenNewCount by remember(room.roomId) { mutableIntStateOf(0) }
    val seenIds = remember(room.roomId) { mutableSetOf<String>() }
    var initializedSeen by remember(room.roomId) { mutableStateOf(false) }

    val isScrolledUp by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 140
        }
    }

    LaunchedEffect(rows.firstOrNull()?.stableId, rows.size) {
        val newest = rows.firstOrNull() ?: return@LaunchedEffect
        if (!initializedSeen) {
            rows.forEach { seenIds.add(it.stableId) }
            lastTopStableId = newest.stableId
            initializedSeen = true
            return@LaunchedEffect
        }
        val prevTop = lastTopStableId
        if (newest.stableId != prevTop) {
            val newlyAddedCount = rows.takeWhile { it.stableId != prevTop }.size.coerceAtLeast(1)
            lastTopStableId = newest.stableId
            if (newest.isOwn || !isScrolledUp) {
                unseenNewCount = 0
                listState.animateScrollToItem(0)
            } else {
                unseenNewCount += newlyAddedCount
            }
        }
    }

    LaunchedEffect(pendingAutoScroll) {
        if (pendingAutoScroll > 0 && rows.isNotEmpty()) {
            unseenNewCount = 0
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(isScrolledUp) {
        if (!isScrolledUp) unseenNewCount = 0
    }

    // Smooth infinite backward history pagination when scrolling near oldest loaded message
    val nearOldestItem by remember(rows.size) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            rows.size >= 15 && lastVisible >= rows.size - 5
        }
    }
    LaunchedEffect(nearOldestItem, room.roomId) {
        if (nearOldestItem) repository.paginateOlderMessages(room.roomId)
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            repository.sendMediaUri(context, room.roomId, uri)
            pendingAutoScroll++
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) recorderController.start()
    }

    var draft by rememberSaveable(room.roomId) { mutableStateOf("") }
    var replyTarget by remember(room.roomId) { mutableStateOf<ReplyPreviewUi?>(null) }
    var editTarget by remember(room.roomId) { mutableStateOf<Pair<String, String>?>(null) }
    var actionMenuRow by remember(room.roomId) { mutableStateOf<TimelineRowUi?>(null) }
    var activeHeroPhoto by remember(room.roomId) { mutableStateOf<HeroPhotoPayload?>(null) }
    var activeHeroVideo by remember(room.roomId) { mutableStateOf<HeroVideoPayload?>(null) }
    var showRoomInfo by rememberSaveable(room.roomId) { mutableStateOf(false) }
    var stickerDrawerOpen by remember { mutableStateOf(false) }
    var cachedKeyboardHeightDp by remember { mutableStateOf(290.dp) }

    // In-chat search state
    var isSearchOpen by rememberSaveable(room.roomId) { mutableStateOf(false) }
    var inChatQuery by rememberSaveable(room.roomId) { mutableStateOf("") }
    var activeMatchCursor by remember(room.roomId) { mutableIntStateOf(0) }
    var externalHighlightId by remember(room.roomId, initialHighlightEventId) {
        mutableStateOf(initialHighlightEventId)
    }

    BackHandler(enabled = isSearchOpen || stickerDrawerOpen) {
        when {
            isSearchOpen -> {
                isSearchOpen = false
                inChatQuery = ""
                activeMatchCursor = 0
            }
            stickerDrawerOpen -> stickerDrawerOpen = false
        }
    }

    val searchMatchIndices = remember(rows, inChatQuery, isSearchOpen) {
        val q = inChatQuery.trim()
        if (!isSearchOpen || q.isEmpty()) {
            emptyList()
        } else {
            val needle = q.lowercase()
            rows.mapIndexedNotNull { idx, row ->
                val text = (row.content as? MessageContentUi.Text)?.plainBody.orEmpty()
                if (text.lowercase().contains(needle) || row.senderName.lowercase().contains(needle)) {
                    idx
                } else {
                    null
                }
            }
        }
    }

    val activeHighlightKey: String? = remember(
        isSearchOpen,
        searchMatchIndices,
        activeMatchCursor,
        rows,
        externalHighlightId,
    ) {
        if (isSearchOpen && searchMatchIndices.isNotEmpty()) {
            val safeCursor = activeMatchCursor.coerceIn(0, searchMatchIndices.lastIndex)
            val rowIdx = searchMatchIndices[safeCursor]
            rows.getOrNull(rowIdx)?.let { it.eventId ?: it.stableId }
        } else {
            externalHighlightId
        }
    }

    LaunchedEffect(searchMatchIndices, activeMatchCursor, isSearchOpen) {
        if (isSearchOpen && searchMatchIndices.isNotEmpty()) {
            val safeCursor = activeMatchCursor.coerceIn(0, searchMatchIndices.lastIndex)
            listState.animateScrollToItem(searchMatchIndices[safeCursor])
        }
    }

    LaunchedEffect(initialHighlightEventId, rows.size) {
        val target = initialHighlightEventId ?: return@LaunchedEffect
        val idx = rows.indexOfFirst { it.eventId == target || it.stableId == target }
        if (idx >= 0) {
            externalHighlightId = target
            listState.animateScrollToItem(idx)
        }
    }

    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 120) {
            cachedKeyboardHeightDp = with(density) { imeBottomPx.toDp() }
            stickerDrawerOpen = false
        }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val palette = LocalChatPalette.current
    val suggestedStickers = remember(draft) { repository.suggestStickersForInput(draft) }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val headerElevated by remember {
        derivedStateOf { listState.canScrollForward || listState.firstVisibleItemIndex > 0 }
    }
    val headerBg by animateColorAsState(
        targetValue = if (headerElevated) palette.chromeSurface else palette.canvasBackground,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "timeline_header_bg",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = statusBarTop + TimelineHeaderHeight + 12.dp,
                        bottom = 14.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .imeNestedScroll(),
                ) {
                    itemsIndexed(
                        items = rows,
                        key = { _, it -> it.stableId },
                        contentType = { _, it -> it.contentType },
                    ) { index, row ->
                        val isFresh = remember(row.stableId) {
                            initializedSeen && seenIds.add(row.stableId)
                        }
                        val olderRow = rows.getOrNull(index + 1)
                        val newerRow = rows.getOrNull(index - 1)
                        val showDateHeader = row.dateGroupLabel.isNotEmpty() &&
                            (olderRow == null || olderRow.dateGroupLabel != row.dateGroupLabel)
                        val groupedWithPrevious = !showDateHeader &&
                            olderRow != null &&
                            olderRow.isOwn == row.isOwn &&
                            olderRow.senderName == row.senderName
                        val groupedWithNext = newerRow != null &&
                            newerRow.dateGroupLabel == row.dateGroupLabel &&
                            newerRow.isOwn == row.isOwn &&
                            newerRow.senderName == row.senderName

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (groupedWithPrevious) 1.dp else 7.dp),
                        ) {
                            if (showDateHeader) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = palette.subtleSurface,
                                        border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.7f)),
                                    ) {
                                        Text(
                                            text = row.dateGroupLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.secondaryText,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                            TimelineBubbleRow(
                                row = row,
                                isDirectChat = room.isDirect,
                                groupedWithPrevious = groupedWithPrevious,
                                groupedWithNext = groupedWithNext,
                                highlighted = activeHighlightKey != null &&
                                    (row.eventId == activeHighlightKey || row.stableId == activeHighlightKey),
                                playbackState = playbackState,
                                onToggleVoicePlay = { stableId, mxcUri, encryptedFileJson ->
                                    playbackController.togglePlay(
                                        stableId = stableId,
                                        mxcUri = mxcUri,
                                        encryptedFileJson = encryptedFileJson,
                                        resolver = repository::resolveMediaFile,
                                    )
                                },
                                onSeekVoice = playbackController::seekTo,
                                onPhotoClick = { item ->
                                    if (item.mxcUri.startsWith("mxc://")) {
                                        if (item.isVideo) {
                                            activeHeroVideo = HeroVideoPayload(
                                                mxcUri = item.mxcUri,
                                                encryptedFileJson = item.encryptedFileJson,
                                                senderName = row.senderName,
                                                timeLabel = row.timeLabel,
                                            )
                                        } else {
                                            activeHeroPhoto = HeroPhotoPayload(
                                                mxcUri = item.mxcUri,
                                                encryptedFileJson = item.encryptedFileJson,
                                                senderName = row.senderName,
                                                timeLabel = row.timeLabel,
                                            )
                                        }
                                    }
                                },
                                onVideoNoteClick = { mxcUri, encryptedFileJson ->
                                    if (mxcUri.startsWith("mxc://")) {
                                        activeHeroVideo = HeroVideoPayload(
                                            mxcUri = mxcUri,
                                            encryptedFileJson = encryptedFileJson,
                                            senderName = row.senderName,
                                            timeLabel = row.timeLabel,
                                        )
                                    }
                                },
                                resolveVideoThumbnailFile = repository::resolveVideoThumbnailFile,
                                onReply = {
                                    editTarget = null
                                    replyTarget = ReplyPreviewUi(
                                        eventId = row.eventId ?: row.stableId,
                                        senderName = row.senderName,
                                        snippet = row.previewSnippet(),
                                    )
                                },
                                onDoubleTapReact = {
                                    repository.toggleReaction(room.roomId, row.eventId ?: row.stableId, "❤️")
                                },
                                onLongPress = { actionMenuRow = row },
                                onReactionClick = { emoji ->
                                    repository.toggleReaction(room.roomId, row.eventId ?: row.stableId, emoji)
                                },
                                animatePopIn = isFresh,
                                modifier = if (reduced) {
                                    Modifier
                                } else {
                                    Modifier.animateItem(
                                        fadeInSpec = tween(180, easing = ChatMotion.EaseOutQuint),
                                        placementSpec = spring(dampingRatio = 0.88f, stiffness = 540f),
                                        fadeOutSpec = tween(140),
                                    )
                                },
                            )
                        }
                    }
                }

                TimelineJumpToLatestPill(
                    visible = isScrolledUp || unseenNewCount > 0,
                    unseenNewCount = unseenNewCount,
                    onJumpToLatest = {
                        unseenNewCount = 0
                        scope.launch { listState.animateScrollToItem(0) }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 14.dp),
                )

                TimelineTopBar(
                    room = room,
                    headerHeight = TimelineHeaderHeight,
                    headerBg = headerBg,
                    showBackButton = showBackButton,
                    typingNames = typingNames,
                    syncStatus = syncStatus,
                    isSearchOpen = isSearchOpen,
                    inChatQuery = inChatQuery,
                    matchCount = searchMatchIndices.size,
                    activeMatchCursor = activeMatchCursor,
                    onQueryChange = { next ->
                        inChatQuery = next
                        activeMatchCursor = 0
                    },
                    onCloseSearch = {
                        isSearchOpen = false
                        inChatQuery = ""
                        activeMatchCursor = 0
                    },
                    onOpenSearch = {
                        isSearchOpen = true
                        externalHighlightId = null
                    },
                    onOlderMatch = {
                        if (searchMatchIndices.isNotEmpty()) {
                            activeMatchCursor = (activeMatchCursor + 1) % searchMatchIndices.size
                        }
                    },
                    onNewerMatch = {
                        if (searchMatchIndices.isNotEmpty()) {
                            activeMatchCursor =
                                (activeMatchCursor - 1 + searchMatchIndices.size) % searchMatchIndices.size
                        }
                    },
                    onBack = onBack,
                    onOpenRoomInfo = { showRoomInfo = true },
                    onStartVoiceCall = onStartVoiceCall,
                    onStartVideoCall = onStartVideoCall,
                    onRetrySync = repository::ensureSyncActive,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }

            MessageComposer(
                draft = draft,
                onDraftChange = { next ->
                    val wasBlank = draft.isBlank()
                    draft = next
                    if (wasBlank && next.isNotBlank()) {
                        repository.setTyping(room.roomId, true)
                    } else if (!wasBlank && next.isBlank()) {
                        repository.setTyping(room.roomId, false)
                    }
                },
                replyTarget = replyTarget,
                onClearReply = { replyTarget = null },
                editingPreview = editTarget?.second,
                onCancelEdit = {
                    editTarget = null
                    draft = ""
                },
                suggestedStickers = suggestedStickers,
                onSelectSuggestedSticker = { sticker ->
                    repository.sendStickerOptimistic(room.roomId, sticker, "Suggested")
                    draft = ""
                    pendingAutoScroll++
                },
                stickerDrawerOpen = stickerDrawerOpen,
                onToggleStickerDrawer = {
                    if (stickerDrawerOpen) {
                        stickerDrawerOpen = false
                        keyboardController?.show()
                    } else {
                        keyboardController?.hide()
                        stickerDrawerOpen = true
                    }
                },
                isRecording = isRecording,
                recordingSeconds = recordingSeconds,
                onStartRecording = {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        recorderController.start()
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onCancelRecording = { recorderController.finish(send = false) },
                onSendRecording = {
                    recorderController.finish(send = true) { file, elapsedMs, samples ->
                        repository.sendVoiceNote(room.roomId, file, elapsedMs, samples)
                        pendingAutoScroll++
                    }
                },
                onSendText = {
                    val textToSend = draft.trim()
                    val editing = editTarget
                    if (editing != null) {
                        repository.editMessage(room.roomId, editing.first, draft)
                        editTarget = null
                    } else if (textToSend.isNotEmpty()) {
                        repository.sendTextOptimistic(room.roomId, draft, replyTarget)
                        replyTarget = null
                        pendingAutoScroll++
                    }
                    draft = ""
                },
                onPickMedia = {
                    mediaPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                    )
                },
            )

            AnimatedVisibility(
                visible = stickerDrawerOpen,
                enter = if (reduced) {
                    fadeIn(tween(1))
                } else {
                    slideInVertically(
                        animationSpec = tween(220, easing = ChatMotion.EaseOutQuint),
                        initialOffsetY = { it / 2 },
                    ) + fadeIn(tween(180))
                },
                exit = if (reduced) {
                    fadeOut(tween(1))
                } else {
                    slideOutVertically(
                        animationSpec = tween(160, easing = ChatMotion.EaseOutQuint),
                        targetOffsetY = { it / 2 },
                    ) + fadeOut(tween(130))
                },
            ) {
                StickerDrawer(
                    packs = stickerPacks,
                    height = cachedKeyboardHeightDp,
                    onSelectSticker = { sticker, packName ->
                        repository.sendStickerOptimistic(room.roomId, sticker, packName)
                        pendingAutoScroll++
                    },
                    onAddCustomSticker = { packId, packName, emoji, label, uri, shape ->
                        repository.addCustomStickerFromUri(
                            context = context,
                            packId = packId,
                            packName = packName,
                            emoji = emoji,
                            label = label,
                            uri = uri,
                            shape = shape,
                        )
                    },
                    onCreateCustomPack = repository::createCustomStickerPack,
                    onRemoveCustomSticker = repository::removeCustomSticker,
                )
            }
        }

        AnimatedVisibility(
            visible = showRoomInfo,
            enter = if (reduced) {
                fadeIn(tween(1))
            } else {
                slideInHorizontally(
                    animationSpec = tween(240, easing = ChatMotion.EaseOutQuint),
                    initialOffsetX = { it / 5 },
                ) + fadeIn(tween(200))
            },
            exit = if (reduced) {
                fadeOut(tween(1))
            } else {
                slideOutHorizontally(
                    animationSpec = tween(180, easing = ChatMotion.EaseOutQuint),
                    targetOffsetX = { it / 5 },
                ) + fadeOut(tween(150))
            },
        ) {
            RoomInfoScreen(
                room = room,
                timelineRows = rows,
                repository = repository,
                onBack = { showRoomInfo = false },
                onStartVoiceCall = {
                    showRoomInfo = false
                    onStartVoiceCall()
                },
                onStartVideoCall = {
                    showRoomInfo = false
                    onStartVideoCall()
                },
                onOpenPhoto = { activeHeroPhoto = it },
                onOpenVideo = { activeHeroVideo = it },
                onRoomLeft = {
                    showRoomInfo = false
                    onBack()
                },
            )
        }

        activeHeroPhoto?.let { photo ->
            HeroMediaViewer(
                photo = photo,
                onDismiss = { activeHeroPhoto = null },
            )
        }

        activeHeroVideo?.let { video ->
            HeroVideoPlayer(
                video = video,
                resolveMediaFile = repository::resolveMediaFile,
                onDismiss = { activeHeroVideo = null },
            )
        }

        actionMenuRow?.let { selectedRow ->
            MessageActionSheet(
                row = selectedRow,
                onDismiss = { actionMenuRow = null },
                onReact = { emoji ->
                    repository.toggleReaction(
                        room.roomId,
                        selectedRow.eventId ?: selectedRow.stableId,
                        emoji,
                    )
                },
                onReply = {
                    editTarget = null
                    replyTarget = ReplyPreviewUi(
                        eventId = selectedRow.eventId ?: selectedRow.stableId,
                        senderName = selectedRow.senderName,
                        snippet = selectedRow.previewSnippet(),
                    )
                },
                onCopy = { text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Message", text))
                },
                onEdit = { eventId, currentText ->
                    replyTarget = null
                    editTarget = eventId to currentText
                    draft = currentText
                },
                onDelete = { eventId ->
                    repository.deleteMessage(room.roomId, eventId)
                },
            )
        }
    }
}
