package dev.chat.feature.timeline

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.RemoteGifUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.feature.timeline.audio.VoicePlaybackController
import dev.chat.feature.timeline.audio.VoiceRecorderController
import dev.chat.feature.timeline.components.ExpressionPreviewItem
import dev.chat.feature.timeline.components.ExpressionPreviewOverlay
import dev.chat.feature.timeline.components.ExpressionTray
import dev.chat.feature.timeline.components.ForwardTargetBottomSheet
import dev.chat.feature.timeline.components.HeroMediaViewer
import dev.chat.feature.timeline.components.HeroPhotoPayload
import dev.chat.feature.timeline.components.HeroVideoPayload
import dev.chat.feature.timeline.components.HeroVideoPlayer
import dev.chat.feature.timeline.components.MediaSendPreviewSheet
import dev.chat.feature.timeline.components.MessageActionSheet
import dev.chat.feature.timeline.components.MessageComposer
import dev.chat.feature.timeline.components.RoomInfoScreen
import dev.chat.feature.timeline.components.TimelineBubbleRow
import dev.chat.feature.timeline.components.TimelineJumpToLatestPill
import dev.chat.feature.timeline.components.TimelineTopBar
import dev.chat.feature.timeline.components.previewSnippet
import java.io.File
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val TimelineHeaderHeight = 56.dp

private fun TimelineRowUi.matchesTargetEventId(targetId: String): Boolean {
    if (eventId == targetId || stableId == targetId) return true
    val album = content as? MessageContentUi.MediaAlbum ?: return false
    return album.items.any { it.eventId == targetId }
}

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
    val allRooms by repository.rooms.collectAsStateWithLifecycle()
    val stickerPacks by repository.stickerPacks.collectAsStateWithLifecycle()
    val recentStickers by repository.recentStickers.collectAsStateWithLifecycle()
    val favoriteStickers by repository.favoriteStickers.collectAsStateWithLifecycle()
    val savedGifs by repository.savedGifs.collectAsStateWithLifecycle()
    val gifSearchConfig by repository.gifSearchConfig.collectAsStateWithLifecycle()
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

    var pendingMediaPreviewUris by remember(room.roomId) { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingCameraPath by rememberSaveable(room.roomId) { mutableStateOf<String?>(null) }
    var previewCameraPath by rememberSaveable(room.roomId) { mutableStateOf<String?>(null) }
    var pendingCameraVideoRequest by rememberSaveable(room.roomId) { mutableStateOf<Boolean?>(null) }

    DisposableEffect(room.roomId) {
        onDispose {
            val isConfigChange = (context as? android.app.Activity)?.isChangingConfigurations == true
            if (!isConfigChange) {
                // Delete unsent camera capture preview file when leaving this chat
                previewCameraPath?.let { path -> File(path).delete() }
            }
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8),
    ) { uris ->
        if (uris.isNotEmpty()) {
            previewCameraPath?.let { File(it).delete() }
            previewCameraPath = null
            pendingMediaPreviewUris = uris
        }
    }

    fun handleCameraCaptureResult(success: Boolean) {
        val path = pendingCameraPath
        pendingCameraPath = null
        val file = path?.let(::File)
        if (success && file != null && file.exists() && file.length() > 0L) {
            val uri = try {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            } catch (_: Exception) {
                file.delete()
                null
            }
            if (uri != null) {
                previewCameraPath?.let { File(it).delete() }
                previewCameraPath = file.absolutePath
                pendingMediaPreviewUris = listOf(uri)
            }
        } else {
            file?.delete()
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success -> handleCameraCaptureResult(success) }

    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo(),
    ) { success -> handleCameraCaptureResult(success) }

    fun launchCameraCapture(isVideo: Boolean) {
        val target = repository.createCameraCaptureTarget(context, isVideo)
        if (target == null) {
            repository.emitNoticeMessage("Couldn't open camera")
            return
        }
        pendingCameraPath?.let { File(it).delete() }
        pendingCameraPath = target.first.absolutePath
        try {
            if (isVideo) {
                captureVideoLauncher.launch(target.second)
            } else {
                takePictureLauncher.launch(target.second)
            }
        } catch (_: Exception) {
            target.first.delete()
            pendingCameraPath = null
            repository.emitNoticeMessage("No camera app available")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val isVideo = pendingCameraVideoRequest
        pendingCameraVideoRequest = null
        if (granted && isVideo != null) {
            launchCameraCapture(isVideo)
        } else if (!granted) {
            repository.emitNoticeMessage("Camera permission is needed to capture media")
        }
    }

    fun requestCameraAndCapture(isVideo: Boolean) {
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            launchCameraCapture(isVideo)
        } else {
            pendingCameraVideoRequest = isVideo
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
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
    var forwardTargetRow by remember(room.roomId) { mutableStateOf<TimelineRowUi?>(null) }
    var activeHeroPhoto by remember(room.roomId) { mutableStateOf<HeroPhotoPayload?>(null) }
    var activeHeroVideo by remember(room.roomId) { mutableStateOf<HeroVideoPayload?>(null) }
    var showRoomInfo by rememberSaveable(room.roomId) { mutableStateOf(false) }
    var stickerDrawerOpen by remember { mutableStateOf(false) }
    var expressionTrayExpanded by remember { mutableStateOf(false) }
    var expressionTrayOpenNonce by remember(room.roomId) { mutableIntStateOf(0) }
    var activeExpressionPreview by remember(room.roomId) { mutableStateOf<ExpressionPreviewItem?>(null) }
    var sendingRemoteGifId by remember(room.roomId) { mutableStateOf<String?>(null) }
    var cachedKeyboardHeightDp by remember { mutableStateOf(296.dp) }

    fun sendRemoteGifGuarded(gif: RemoteGifUi) {
        if (sendingRemoteGifId != null) return
        sendingRemoteGifId = gif.id
        scope.launch {
            try {
                val res = repository.sendRemoteGif(room.roomId, gif)
                if (res.isSuccess) pendingAutoScroll++
            } finally {
                if (sendingRemoteGifId == gif.id) {
                    sendingRemoteGifId = null
                }
            }
        }
    }

    // In-chat search state
    var isSearchOpen by rememberSaveable(room.roomId) { mutableStateOf(false) }
    var inChatQuery by rememberSaveable(room.roomId) { mutableStateOf("") }
    var activeMatchCursor by remember(room.roomId) { mutableIntStateOf(0) }
    var externalHighlightId by remember(room.roomId, initialHighlightEventId) {
        mutableStateOf(initialHighlightEventId)
    }
    var consumedInitialHighlight by remember(room.roomId, initialHighlightEventId) {
        mutableStateOf(false)
    }

    LaunchedEffect(externalHighlightId) {
        val current = externalHighlightId ?: return@LaunchedEffect
        delay(1_800L)
        if (externalHighlightId == current) {
            externalHighlightId = null
        }
    }

    BackHandler(enabled = isSearchOpen || expressionTrayExpanded || stickerDrawerOpen) {
        when {
            isSearchOpen -> {
                isSearchOpen = false
                inChatQuery = ""
                activeMatchCursor = 0
            }
            expressionTrayExpanded -> expressionTrayExpanded = false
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
        if (consumedInitialHighlight) return@LaunchedEffect
        val idx = rows.indexOfFirst { it.matchesTargetEventId(target) }
        if (idx >= 0) {
            consumedInitialHighlight = true
            externalHighlightId = target
            listState.animateScrollToItem(idx)
        }
    }

    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 120 && !stickerDrawerOpen) {
            cachedKeyboardHeightDp = with(density) { imeBottomPx.toDp() }
        }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val composerFocusRequester = remember { FocusRequester() }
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

    var showEmptyTimeline by remember(room.roomId) { mutableStateOf(false) }
    LaunchedEffect(room.roomId, rows.isEmpty()) {
        if (rows.isEmpty()) {
            delay(280L)
            showEmptyTimeline = true
        } else {
            showEmptyTimeline = false
        }
    }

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
                if (rows.isEmpty()) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showEmptyTimeline,
                        enter = if (reduced) fadeIn(tween(1)) else fadeIn(tween(200, easing = ChatMotion.EaseOutQuint)),
                        exit = if (reduced) fadeOut(tween(1)) else fadeOut(tween(120)),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = 32.dp,
                                    end = 32.dp,
                                    top = statusBarTop + TimelineHeaderHeight + 16.dp,
                                    bottom = 24.dp,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                TactileAvatar(
                                    seedKey = room.roomId,
                                    displayName = room.displayName,
                                    avatarModel = matrixAvatarRequest(room.avatarMxc, sizePx = 220),
                                    size = 68.dp,
                                )
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    text = room.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (room.isDirect) {
                                        "Say hello to start your conversation."
                                    } else {
                                        "No messages here yet. Start the conversation below."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.secondaryText,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = statusBarTop + TimelineHeaderHeight + 12.dp,
                            bottom = 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxSize(),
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
                                    .padding(top = if (groupedWithPrevious) 2.dp else 8.dp),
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
                                        color = palette.subtleSurface.copy(alpha = 0.78f),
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
                                    row.matchesTargetEventId(activeHighlightKey),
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
                                onCycleVoiceSpeed = playbackController::cycleSpeed,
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
                                onFileClick = { attachment ->
                                    repository.openFileAttachment(context, attachment)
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
                                resolveLottieStickerJson = repository::resolveLottieStickerJson,
                                onReply = {
                                    editTarget = null
                                    replyTarget = ReplyPreviewUi(
                                        eventId = row.eventId ?: row.stableId,
                                        senderName = row.senderName,
                                        snippet = row.previewSnippet(),
                                    )
                                },
                                onReplyQuoteClick = { targetEventId ->
                                    val targetIdx = rows.indexOfFirst { it.matchesTargetEventId(targetEventId) }
                                    if (targetIdx >= 0) {
                                        externalHighlightId = targetEventId
                                        scope.launch {
                                            listState.animateScrollToItem(targetIdx)
                                        }
                                    } else {
                                        repository.emitNoticeMessage("Original message is earlier in history")
                                    }
                                },
                                onDoubleTapReact = {
                                    repository.toggleReaction(room.roomId, row.eventId ?: row.stableId, "❤️")
                                },
                                onLongPress = { actionMenuRow = row },
                                onReactionClick = { emoji ->
                                    repository.toggleReaction(room.roomId, row.eventId ?: row.stableId, emoji)
                                },
                                animatePopIn = isFresh,
                            )
                        }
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
                    headerElevated = headerElevated,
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
                        expressionTrayExpanded = false
                        stickerDrawerOpen = false
                        composerFocusRequester.requestFocus()
                        keyboardController?.show()
                    } else {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        expressionTrayOpenNonce++
                        stickerDrawerOpen = true
                    }
                },
                onComposerFocused = {
                    if (stickerDrawerOpen) {
                        expressionTrayExpanded = false
                        stickerDrawerOpen = false
                    }
                },
                focusRequester = composerFocusRequester,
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
                onTakePhoto = { requestCameraAndCapture(isVideo = false) },
                onRecordVideo = { requestCameraAndCapture(isVideo = true) },
                onPickFile = {
                    filePickerLauncher.launch(arrayOf("*/*"))
                },
            )

            AnimatedVisibility(
                visible = stickerDrawerOpen,
                enter = if (reduced) {
                    fadeIn(tween(1))
                } else {
                    expandVertically(
                        animationSpec = tween(220, easing = ChatMotion.EaseOutQuint),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(150))
                },
                exit = if (reduced) {
                    fadeOut(tween(1))
                } else {
                    shrinkVertically(
                        animationSpec = tween(170, easing = ChatMotion.EaseOutQuint),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(tween(110))
                },
            ) {
                key(expressionTrayOpenNonce) {
                    ExpressionTray(
                        packs = stickerPacks,
                        recentStickers = recentStickers,
                        favoriteStickers = favoriteStickers,
                        savedGifs = savedGifs,
                        gifSearchConfig = gifSearchConfig,
                        collapsedHeight = cachedKeyboardHeightDp,
                        expanded = expressionTrayExpanded,
                        onExpandedChange = { expressionTrayExpanded = it },
                        onClose = {
                            expressionTrayExpanded = false
                            stickerDrawerOpen = false
                        },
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
                        onSendSavedGif = { gif ->
                            repository.sendSavedGif(room.roomId, gif)
                            pendingAutoScroll++
                        },
                        onSendDeviceGifUri = { uri ->
                            repository.sendDeviceGifUri(context, room.roomId, uri)
                            pendingAutoScroll++
                        },
                        onSearchRemoteGifs = repository::searchRemoteGifs,
                        sendingRemoteGifId = sendingRemoteGifId,
                        onSendRemoteGif = ::sendRemoteGifGuarded,
                        onConfigureGifSearch = repository::configureGifSearch,
                        onRequestPreview = { previewItem -> activeExpressionPreview = previewItem },
                        resolveLottieStickerJson = repository::resolveLottieStickerJson,
                    )
                }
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
                onSave = {
                    repository.saveMediaToGallery(
                        context = context,
                        mxcUri = photo.mxcUri,
                        encryptedFileJson = photo.encryptedFileJson,
                        isVideo = false,
                    )
                },
                onShare = {
                    repository.shareMediaFile(
                        context = context,
                        mxcUri = photo.mxcUri,
                        encryptedFileJson = photo.encryptedFileJson,
                        isVideo = false,
                    )
                },
                onDismiss = { activeHeroPhoto = null },
            )
        }

        activeHeroVideo?.let { video ->
            HeroVideoPlayer(
                video = video,
                resolveMediaFile = repository::resolveMediaFile,
                onSave = {
                    repository.saveMediaToGallery(
                        context = context,
                        mxcUri = video.mxcUri,
                        encryptedFileJson = video.encryptedFileJson,
                        isVideo = true,
                    )
                },
                onShare = {
                    repository.shareMediaFile(
                        context = context,
                        mxcUri = video.mxcUri,
                        encryptedFileJson = video.encryptedFileJson,
                        isVideo = true,
                    )
                },
                onDismiss = { activeHeroVideo = null },
            )
        }

        if (pendingMediaPreviewUris.isNotEmpty()) {
            MediaSendPreviewSheet(
                uris = pendingMediaPreviewUris.toImmutableList(),
                onRemoveAt = { idx ->
                    val next = pendingMediaPreviewUris.filterIndexed { i, _ -> i != idx }
                    pendingMediaPreviewUris = next
                    if (next.isEmpty()) {
                        previewCameraPath?.let { File(it).delete() }
                        previewCameraPath = null
                    }
                },
                onSend = { urisToSend, caption ->
                    val cleanup = previewCameraPath?.let { listOf(File(it)) }.orEmpty()
                    pendingMediaPreviewUris = emptyList()
                    previewCameraPath = null
                    repository.sendMediaUris(
                        context = context,
                        roomId = room.roomId,
                        uris = urisToSend,
                        caption = caption,
                        cleanupFiles = cleanup,
                    )
                    pendingAutoScroll++
                },
                onDismiss = {
                    pendingMediaPreviewUris = emptyList()
                    previewCameraPath?.let { File(it).delete() }
                    previewCameraPath = null
                },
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
                onForward = {
                    forwardTargetRow = selectedRow
                },
                onSaveSticker = { sticker ->
                    repository.saveReceivedStickerToFavorites(sticker)
                },
                onSaveGif = { gifItem ->
                    repository.saveReceivedGifToLibrary(gifItem)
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

        forwardTargetRow?.let { rowToForward ->
            ForwardTargetBottomSheet(
                row = rowToForward,
                currentRoomId = room.roomId,
                rooms = allRooms,
                onSelectRoom = { targetRoom ->
                    forwardTargetRow = null
                    repository.forwardMessage(targetRoom.roomId, rowToForward)
                },
                onDismiss = { forwardTargetRow = null },
            )
        }

        activeExpressionPreview?.let { previewItem ->
            val previewSending = (previewItem as? ExpressionPreviewItem.RemoteGif)?.gif?.id == sendingRemoteGifId
            ExpressionPreviewOverlay(
                item = previewItem,
                isSending = previewSending,
                resolveLottieStickerJson = repository::resolveLottieStickerJson,
                onSend = {
                    when (previewItem) {
                        is ExpressionPreviewItem.Sticker -> {
                            repository.sendStickerOptimistic(
                                room.roomId,
                                previewItem.sticker,
                                previewItem.packName,
                            )
                            pendingAutoScroll++
                        }

                        is ExpressionPreviewItem.SavedGif -> {
                            repository.sendSavedGif(room.roomId, previewItem.gif)
                            pendingAutoScroll++
                        }

                        is ExpressionPreviewItem.RemoteGif -> {
                            sendRemoteGifGuarded(previewItem.gif)
                        }
                    }
                },
                onToggleFavorite = when (previewItem) {
                    is ExpressionPreviewItem.Sticker -> {
                        { repository.toggleFavoriteSticker(previewItem.sticker) }
                    }

                    is ExpressionPreviewItem.SavedGif -> {
                        { repository.toggleFavoriteGif(previewItem.gif.id) }
                    }

                    is ExpressionPreviewItem.RemoteGif -> null
                },
                onRemove = when (previewItem) {
                    is ExpressionPreviewItem.Sticker -> {
                        val packId = previewItem.packId
                        if (previewItem.isCustomPack && packId != null) {
                            { repository.removeCustomSticker(packId, previewItem.sticker.shortcode) }
                        } else {
                            null
                        }
                    }

                    is ExpressionPreviewItem.SavedGif -> {
                        { repository.removeSavedGif(previewItem.gif.id) }
                    }

                    is ExpressionPreviewItem.RemoteGif -> null
                },
                onDismiss = { activeExpressionPreview = null },
            )
        }
    }
}
