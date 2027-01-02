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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.RemoteGifUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.core.rust.repo.PaginateResult
import dev.chat.feature.timeline.audio.VoicePlaybackController
import dev.chat.feature.timeline.audio.VoiceRecorderController
import dev.chat.feature.timeline.components.ComposerBottomScrim
import dev.chat.feature.timeline.components.CreatePollSheet
import dev.chat.feature.timeline.components.ExpressionPreviewItem
import dev.chat.feature.timeline.components.ExpressionPreviewOverlay
import dev.chat.feature.timeline.components.ExpressionTray
import dev.chat.feature.timeline.components.ForwardTargetBottomSheet
import dev.chat.feature.timeline.components.HeroMediaViewer
import dev.chat.feature.timeline.components.HeroPhotoPayload
import dev.chat.feature.timeline.components.HeroVideoPayload
import dev.chat.feature.timeline.components.HeroVideoPlayer
import dev.chat.feature.timeline.components.MediaSendPreviewSheet
import dev.chat.feature.timeline.components.MentionAutocompleteLogic
import dev.chat.feature.timeline.components.MessageActionSheet
import dev.chat.feature.timeline.components.MessageComposer
import dev.chat.feature.timeline.components.RoomInfoScreen
import dev.chat.feature.timeline.components.ThreadScreen
import dev.chat.feature.timeline.components.TimelineBubbleRow
import dev.chat.feature.timeline.components.TimelineJumpToLatestPill
import dev.chat.feature.timeline.components.TimelinePinnedBannerHeight
import dev.chat.feature.timeline.components.TimelineTopBar
import dev.chat.feature.timeline.components.VideoNoteRecorderOverlay
import dev.chat.feature.timeline.components.previewSnippet
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.Job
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
    val syncStatus by repository.syncStatus.collectAsStateWithLifecycle()
    val (typingNames, pinnedEventIds, storedRoomDraft) = key(room.roomId) {
        val typing by remember(room.roomId) { repository.typingForRoom(room.roomId) }
            .collectAsStateWithLifecycle(initialValue = kotlinx.collections.immutable.persistentListOf())
        val pinned by remember(room.roomId) { repository.pinnedForRoom(room.roomId) }
            .collectAsStateWithLifecycle(initialValue = kotlinx.collections.immutable.persistentListOf())
        val roomDraft by remember(room.roomId) { repository.draftForRoom(room.roomId) }
            .collectAsStateWithLifecycle(initialValue = repository.draftsByRoom.value[room.roomId].orEmpty())
        Triple(typing, pinned, roomDraft)
    }
    val linkPreviewsEnabled by repository.linkPreviewsEnabled.collectAsStateWithLifecycle()
    val linkPreviewsByUrl by repository.linkPreviewsByUrl.collectAsStateWithLifecycle()
    val orderedPinnedIds = remember(pinnedEventIds) { pinnedEventIds.asReversed() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    val rtlSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val latestRows by rememberUpdatedState(rows)
    var searchingForEventId by remember(room.roomId) { mutableStateOf<String?>(null) }
    var jumpSearchNonce by remember(room.roomId) { mutableIntStateOf(0) }
    var jumpSearchJob by remember(room.roomId) { mutableStateOf<Job?>(null) }

    val recorderController = remember(context, scope) { VoiceRecorderController(context, scope) }
    val playbackController = remember(context, scope) { VoicePlaybackController(context, scope) }
    val isRecording by recorderController.isRecording.collectAsStateWithLifecycle()
    val isRecordingLocked by recorderController.isLocked.collectAsStateWithLifecycle()
    val recordingSeconds by recorderController.recordingSeconds.collectAsStateWithLifecycle()

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    DisposableEffect(recorderController, playbackController) {
        onDispose {
            recorderController.release()
            playbackController.release()
        }
    }

    LifecycleStartEffect(room.roomId) {
        hasAudioPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        repository.startObservingRoom(room.roomId)
        onStopOrDispose {
            jumpSearchJob?.cancel()
            jumpSearchJob = null
            searchingForEventId = null
            recorderController.finish(send = false)
            playbackController.stop()
            repository.setTyping(room.roomId, false)
            repository.stopObservingRoom(room.roomId)
        }
    }

    // Snapshot unread count & cached top row on room entry before startObservingRoom clears unread
    val initialUnreadCount = remember(room.roomId) { room.unreadCount }
    val cachedTopIdOnEntry = remember(room.roomId) { rows.firstOrNull()?.stableId }
    var unreadDividerTargetId by remember(room.roomId) { mutableStateOf<String?>(null) }
    var unreadDividerCount by remember(room.roomId) { mutableIntStateOf(0) }
    var unreadAnchorResolved by remember(room.roomId) { mutableStateOf(initialUnreadCount <= 0) }
    var unreadAnchorTimedOut by remember(room.roomId) { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val density = LocalDensity.current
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

    LaunchedEffect(room.roomId, initialUnreadCount) {
        if (initialUnreadCount > 0 && cachedTopIdOnEntry != null) {
            delay(1_200L)
            unreadAnchorTimedOut = true
        }
    }

    // Coordinated unread-anchor resolution + live new-message auto-scroll so fresh unread
    // timelines anchor cleanly near the top of the viewport without fighting index-0 auto-scroll.
    LaunchedEffect(room.roomId, rows.firstOrNull()?.stableId, rows.size, unreadAnchorTimedOut) {
        val newest = rows.firstOrNull() ?: return@LaunchedEffect

        if (!unreadAnchorResolved && initialUnreadCount > 0) {
            val freshRowsArrived = cachedTopIdOnEntry == null || newest.stableId != cachedTopIdOnEntry
            if (!freshRowsArrived && !unreadAnchorTimedOut) {
                rows.forEach { seenIds.add(it.stableId) }
                lastTopStableId = newest.stableId
                initializedSeen = true
                return@LaunchedEffect
            }
            unreadAnchorResolved = true
            rows.forEach { seenIds.add(it.stableId) }
            lastTopStableId = newest.stableId
            initializedSeen = true

            if (freshRowsArrived) {
                val leadingIncoming = rows.takeWhile { !it.isOwn }
                val count = minOf(initialUnreadCount, leadingIncoming.size)
                if (count > 0) {
                    val anchorIdx = count - 1
                    unreadDividerTargetId = leadingIncoming[anchorIdx].stableId
                    unreadDividerCount = count
                    if (initialHighlightEventId == null && anchorIdx > 0) {
                        listState.scrollToItem(anchorIdx)
                        val info = listState.layoutInfo
                        val usableViewport =
                            (info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding)
                                .coerceAtLeast(0)
                        val anchorSize =
                            info.visibleItemsInfo.firstOrNull { it.index == anchorIdx }?.size ?: 0
                        val topMarginPx = with(density) { 24.dp.toPx() }
                        val risePx = (usableViewport - anchorSize - topMarginPx).coerceAtLeast(0f)
                        if (risePx > 0f) {
                            listState.scrollBy(-risePx)
                        }
                    }
                }
            }
            return@LaunchedEffect
        }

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
                if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
            } else {
                unseenNewCount += newlyAddedCount
            }
        }
    }

    LaunchedEffect(pendingAutoScroll) {
        if (pendingAutoScroll > 0 && rows.isNotEmpty()) {
            unseenNewCount = 0
            if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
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
        scope.launch {
            val target = repository.createCameraCaptureTarget(context, isVideo)
            if (target == null) {
                repository.emitNoticeMessage("Couldn't open camera")
                return@launch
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
            unreadDividerTargetId = null
            repository.sendMediaUri(context, room.roomId, uri)
            pendingAutoScroll++
        }
    }

    var showVideoNoteRecorder by remember(room.roomId) { mutableStateOf(false) }

    val videoNotePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val camGranted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        hasAudioPermission = micGranted
        if (camGranted && micGranted) {
            showVideoNoteRecorder = true
        } else {
            repository.emitNoticeMessage("Camera and microphone permissions are needed for video notes")
        }
    }

    fun requestVideoNoteRecorder() {
        val camGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (camGranted && micGranted) {
            showVideoNoteRecorder = true
        } else {
            videoNotePermissionsLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
            )
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            repository.emitNoticeMessage("Microphone ready. Hold the mic button to record.")
        } else {
            repository.emitNoticeMessage("Microphone permission is needed for voice notes")
        }
    }

    var draft by remember(room.roomId) {
        mutableStateOf(repository.draftsByRoom.value[room.roomId].orEmpty())
    }
    var stashedUnsentDraft by remember(room.roomId) { mutableStateOf<String?>(null) }
    var hasEditedDraftInRoom by remember(room.roomId) { mutableStateOf(draft.isNotEmpty()) }
    var replyTarget by remember(room.roomId) { mutableStateOf<ReplyPreviewUi?>(null) }
    var editTarget by remember(room.roomId) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(room.roomId, storedRoomDraft) {
        if (!hasEditedDraftInRoom && editTarget == null && draft.isEmpty() && storedRoomDraft.isNotEmpty()) {
            draft = storedRoomDraft
        }
    }
    var actionMenuRow by remember(room.roomId) { mutableStateOf<TimelineRowUi?>(null) }
    var forwardTargetRows by remember(room.roomId) { mutableStateOf<ImmutableList<TimelineRowUi>?>(null) }
    var activeThreadRootId by rememberSaveable(room.roomId) { mutableStateOf<String?>(null) }
    var showCreatePoll by remember(room.roomId) { mutableStateOf(false) }
    var selectedStableIds by remember(room.roomId) { mutableStateOf<ImmutableSet<String>>(persistentSetOf()) }
    var showDeleteSelectedDialog by remember(room.roomId) { mutableStateOf(false) }
    val isSelectionMode = selectedStableIds.isNotEmpty()
    LaunchedEffect(rows) {
        if (selectedStableIds.isNotEmpty()) {
            val presentIds = rows.map { it.stableId }.toSet()
            val pruned = selectedStableIds.filter { it in presentIds }.toImmutableSet()
            if (pruned.size != selectedStableIds.size) {
                selectedStableIds = pruned
            }
        }
    }
    val selectedRowsChronological = remember(rows, selectedStableIds) {
        if (selectedStableIds.isEmpty()) emptyList()
        else rows.filter { it.stableId in selectedStableIds }.asReversed()
    }
    val copyableSelectedRows = remember(selectedRowsChronological) {
        selectedRowsChronological.filter { row ->
            when (val c = row.content) {
                is MessageContentUi.Text -> c.plainBody.isNotBlank() &&
                    c.plainBody != "Message deleted" &&
                    !c.plainBody.startsWith("Unable to decrypt") &&
                    c.plainBody != "Unencrypted media blocked in this private chat"
                is MessageContentUi.Poll -> c.question.isNotBlank()
                else -> false
            }
        }
    }
    val forwardableSelectedRows = remember(selectedRowsChronological) {
        selectedRowsChronological.filter { row ->
            val t = row.content as? MessageContentUi.Text
            t == null || (t.plainBody.isNotBlank() &&
                t.plainBody != "Message deleted" &&
                !t.plainBody.startsWith("Unable to decrypt") &&
                t.plainBody != "Unencrypted media blocked in this private chat")
        }
    }
    val deletableSelectedEventIds = remember(selectedRowsChronological) {
        selectedRowsChronological
            .filter { row ->
                row.isOwn && (row.content as? MessageContentUi.Text)?.plainBody != "Message deleted"
            }
            .mapNotNull { it.eventId?.takeIf { id -> id.startsWith("$") || id.startsWith("local") } }
    }
    var activeHeroGallery by remember(room.roomId) {
        mutableStateOf<Pair<List<HeroPhotoPayload>, Int>?>(null)
    }
    var activeHeroVideo by remember(room.roomId) { mutableStateOf<HeroVideoPayload?>(null) }
    var showRoomInfo by rememberSaveable(room.roomId) { mutableStateOf(false) }
    var stickerDrawerOpen by remember { mutableStateOf(false) }
    var expressionTrayExpanded by remember { mutableStateOf(false) }
    var expressionTrayOpenNonce by remember(room.roomId) { mutableIntStateOf(0) }
    var activeExpressionPreview by remember(room.roomId) { mutableStateOf<ExpressionPreviewItem?>(null) }
    var sendingRemoteGifId by remember(room.roomId) { mutableStateOf<String?>(null) }
    var cachedKeyboardHeightDp by remember { mutableStateOf(296.dp) }

    // Group @mention autocomplete (lazily fetches room members on first '@')
    var mentionableMembers by remember(room.roomId) { mutableStateOf<List<RoomMemberUi>>(emptyList()) }
    var membersLoaded by remember(room.roomId) { mutableStateOf(false) }
    var requestMembersLoad by remember(room.roomId) { mutableStateOf(false) }
    val activeMentionMatch = remember(draft, room.isDirect) {
        if (room.isDirect) null else MentionAutocompleteLogic.extractActiveMentionQuery(draft)
    }
    LaunchedEffect(room.roomId, activeMentionMatch != null, membersLoaded) {
        if (!room.isDirect && activeMentionMatch != null && !membersLoaded) {
            requestMembersLoad = true
        }
    }
    LaunchedEffect(room.roomId, requestMembersLoad) {
        if (!room.isDirect && requestMembersLoad && !membersLoaded) {
            val details = repository.loadRoomDetails(room.roomId)
            if (details != null) {
                mentionableMembers = details.members
                membersLoaded = true
            } else {
                requestMembersLoad = false
            }
        }
    }
    val ownUserId = remember(room.roomId) { repository.currentUserId() }
    val mentionSuggestions = remember(activeMentionMatch, mentionableMembers, ownUserId) {
        val match = activeMentionMatch ?: return@remember emptyList<RoomMemberUi>().toImmutableList()
        MentionAutocompleteLogic.filterCandidates(
            members = mentionableMembers,
            query = match.query,
            ownUserId = ownUserId,
        ).toImmutableList()
    }

    // Chronological photo gallery built from loaded timeline rows
    val galleryPhotos = remember(rows) {
        buildList {
            for (row in rows.asReversed()) {
                val album = row.content as? MessageContentUi.MediaAlbum ?: continue
                for (item in album.items) {
                    if (!item.isVideo && item.mxcUri.startsWith("mxc://")) {
                        add(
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
            }
        }
    }

    fun openPhotoInGallery(payload: HeroPhotoPayload) {
        val eventMatchIdx = if (!payload.eventId.isNullOrEmpty()) {
            galleryPhotos.indexOfFirst { it.eventId == payload.eventId && it.mxcUri == payload.mxcUri }
        } else {
            -1
        }
        val exactIdx = if (eventMatchIdx >= 0) {
            eventMatchIdx
        } else {
            galleryPhotos.indexOfFirst {
                it.mxcUri == payload.mxcUri &&
                    it.senderName == payload.senderName &&
                    it.timeLabel == payload.timeLabel
            }
        }
        val matchIdx = if (exactIdx >= 0) {
            exactIdx
        } else {
            galleryPhotos.indexOfFirst { it.mxcUri == payload.mxcUri }
        }
        activeHeroGallery = if (matchIdx >= 0) {
            galleryPhotos to matchIdx
        } else {
            listOf(payload) to 0
        }
    }

    fun sendRemoteGifGuarded(gif: RemoteGifUi) {
        if (sendingRemoteGifId != null) return
        sendingRemoteGifId = gif.id
        scope.launch {
            try {
                val res = repository.sendRemoteGif(room.roomId, gif)
                if (res.isSuccess) {
                    unreadDividerTargetId = null
                    pendingAutoScroll++
                }
            } finally {
                if (sendingRemoteGifId == gif.id) {
                    sendingRemoteGifId = null
                }
            }
        }
    }

    // Pinned message cursor (0 = most recently pinned)
    var pinnedCursorOffset by remember(room.roomId) { mutableIntStateOf(0) }
    var hasJumpedToCurrentPin by remember(room.roomId) { mutableStateOf(false) }
    var pendingUnpinEventId by remember(room.roomId) { mutableStateOf<String?>(null) }
    LaunchedEffect(orderedPinnedIds) {
        if (orderedPinnedIds.isEmpty() || pinnedCursorOffset > orderedPinnedIds.lastIndex) {
            pinnedCursorOffset = 0
        }
        hasJumpedToCurrentPin = false
    }
    val safePinnedIdx = if (orderedPinnedIds.isEmpty()) 0 else pinnedCursorOffset.coerceIn(0, orderedPinnedIds.lastIndex)
    val activePinnedEventId = orderedPinnedIds.getOrNull(safePinnedIdx)
    val activePinnedRow = remember(activePinnedEventId, rows) {
        activePinnedEventId?.let { target -> rows.firstOrNull { it.matchesTargetEventId(target) } }
    }
    val activePinnedSnippet = remember(activePinnedRow) {
        activePinnedRow?.let { "${it.senderName}: ${it.previewSnippet()}" } ?: "Tap to view pinned message"
    }

    // In-chat search state
    var isSearchOpen by rememberSaveable(room.roomId) { mutableStateOf(false) }
    var inChatQuery by rememberSaveable(room.roomId) { mutableStateOf("") }
    var activeMatchCursor by remember(room.roomId) { mutableIntStateOf(0) }
    var externalHighlightId by remember(room.roomId, initialHighlightEventId) {
        mutableStateOf<String?>(null)
    }
    var externalHighlightNonce by remember(room.roomId) { mutableIntStateOf(0) }
    var consumedInitialHighlight by remember(room.roomId, initialHighlightEventId) {
        mutableStateOf(false)
    }

    LaunchedEffect(externalHighlightId, externalHighlightNonce) {
        val current = externalHighlightId ?: return@LaunchedEffect
        val nonce = externalHighlightNonce
        delay(1_800L)
        if (externalHighlightId == current && externalHighlightNonce == nonce) {
            externalHighlightId = null
        }
    }

    BackHandler(enabled = isRecording || isSelectionMode || isSearchOpen || expressionTrayExpanded || stickerDrawerOpen) {
        when {
            isRecording -> recorderController.finish(send = false)
            isSelectionMode -> selectedStableIds = persistentSetOf()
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
                val text = when (val c = row.content) {
                    is MessageContentUi.Text -> c.plainBody
                    is MessageContentUi.Poll -> "${c.question} ${c.options.joinToString(" ") { it.text }}"
                    else -> ""
                }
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
            val idx = searchMatchIndices[safeCursor]
            if (reduced) listState.scrollToItem(idx) else listState.animateScrollToItem(idx)
        }
    }

    fun jumpOrPaginateToEvent(targetEventId: String, notFoundMessage: String) {
        jumpSearchJob?.cancel()
        val searchId = ++jumpSearchNonce
        val immediateIdx = latestRows.indexOfFirst { it.matchesTargetEventId(targetEventId) }
        if (immediateIdx >= 0) {
            searchingForEventId = null
            externalHighlightId = targetEventId
            externalHighlightNonce++
            scope.launch {
                if (reduced) listState.scrollToItem(immediateIdx)
                else listState.animateScrollToItem(immediateIdx)
            }
            return
        }
        jumpSearchJob = scope.launch {
            searchingForEventId = targetEventId
            try {
                for (attempt in 0 until 5) {
                    val prevSize = latestRows.size
                    val result = repository.paginateOlderMessagesAndAwait(room.roomId, pageSize = 50)
                    var foundIdx = -1
                    var waitedMs = 0L
                    while (waitedMs <= 450L) {
                        foundIdx = latestRows.indexOfFirst { it.matchesTargetEventId(targetEventId) }
                        if (foundIdx >= 0) break
                        if (result != PaginateResult.Paginated && latestRows.size == prevSize && waitedMs >= 150L) {
                            break
                        }
                        delay(50L)
                        waitedMs += 50L
                    }
                    if (foundIdx >= 0) {
                        externalHighlightId = targetEventId
                        externalHighlightNonce++
                        if (reduced) listState.scrollToItem(foundIdx)
                        else listState.animateScrollToItem(foundIdx)
                        return@launch
                    }
                    if (result != PaginateResult.Paginated) break
                }
                repository.emitNoticeMessage(notFoundMessage)
            } finally {
                if (jumpSearchNonce == searchId) {
                    searchingForEventId = null
                }
            }
        }
    }

    LaunchedEffect(room.roomId, initialHighlightEventId, rows.isNotEmpty()) {
        val target = initialHighlightEventId ?: return@LaunchedEffect
        if (consumedInitialHighlight || rows.isEmpty()) return@LaunchedEffect
        consumedInitialHighlight = true
        jumpOrPaginateToEvent(target, "Message is earlier in history")
    }

    val imeBottomPx = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 120 && !stickerDrawerOpen) {
            cachedKeyboardHeightDp = with(density) { imeBottomPx.toDp() }
        }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val composerFocusRequester = remember(room.roomId) { FocusRequester() }
    val palette = LocalChatPalette.current
    val suggestedStickers = remember(draft) { repository.suggestStickersForInput(draft) }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val timelineHazeState = remember { HazeState() }
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var composerHeightPx by remember(room.roomId) { mutableIntStateOf(0) }
    var composerOverlayActive by remember(room.roomId) { mutableStateOf(false) }
    val fallbackComposerBottom = when {
        isSelectionMode -> 16.dp
        stickerDrawerOpen -> 72.dp
        else -> 76.dp + navBarBottom
    }
    val dynamicComposerBottom = when {
        isSelectionMode -> 16.dp
        composerHeightPx > 0 -> with(density) { composerHeightPx.toDp() } + 6.dp
        else -> fallbackComposerBottom
    }
    val fallbackTopPadding = statusBarTop + TimelineHeaderHeight +
        if (orderedPinnedIds.isNotEmpty() && !isSearchOpen) TimelinePinnedBannerHeight else 0.dp
    val dynamicTopPadding = if (topBarHeightPx > 0) {
        with(density) { topBarHeightPx.toDp() }
    } else {
        fallbackTopPadding
    }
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
                    .fillMaxWidth()
                    .then(if (!stickerDrawerOpen) Modifier.imePadding() else Modifier)
                    .then(if (isSelectionMode) Modifier.navigationBarsPadding() else Modifier),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(timelineHazeState),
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
                                        bottom = dynamicComposerBottom + 12.dp,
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
                                top = dynamicTopPadding + 12.dp,
                                bottom = dynamicComposerBottom,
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
                            val showUnreadDivider = unreadDividerTargetId != null &&
                                row.stableId == unreadDividerTargetId
                            val groupedWithPrevious = !showDateHeader &&
                                !showUnreadDivider &&
                                olderRow != null &&
                                olderRow.isOwn == row.isOwn &&
                                olderRow.senderName == row.senderName
                            val groupedWithNext = newerRow != null &&
                                newerRow.stableId != unreadDividerTargetId &&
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
                            if (showUnreadDivider && unreadDividerCount > 0) {
                                UnreadMessagesDivider(count = unreadDividerCount)
                            }
                            TimelineBubbleRow(
                                row = row,
                                isDirectChat = room.isDirect,
                                groupedWithPrevious = groupedWithPrevious,
                                groupedWithNext = groupedWithNext,
                                highlighted = activeHighlightKey != null &&
                                    row.matchesTargetEventId(activeHighlightKey),
                                selectionMode = isSelectionMode,
                                isSelected = row.stableId in selectedStableIds,
                                onToggleSelect = {
                                    selectedStableIds = if (row.stableId in selectedStableIds) {
                                        (selectedStableIds - row.stableId).toImmutableSet()
                                    } else {
                                        (selectedStableIds + row.stableId).toImmutableSet()
                                    }
                                },
                                playbackStateFlow = playbackController.state,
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
                                            openPhotoInGallery(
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
                                linkPreviewsEnabled = linkPreviewsEnabled,
                                linkPreviewsByUrl = linkPreviewsByUrl,
                                onRequestLinkPreview = repository::requestLinkPreview,
                                onOpenThread = { rootId ->
                                    stickerDrawerOpen = false
                                    expressionTrayExpanded = false
                                    activeThreadRootId = rootId
                                },
                                onVotePoll = { optionIds ->
                                    repository.votePoll(
                                        roomId = room.roomId,
                                        pollEventId = row.eventId ?: row.stableId,
                                        selectedOptionIds = optionIds,
                                    )
                                },
                                onEndPoll = {
                                    repository.endPoll(
                                        roomId = room.roomId,
                                        pollEventId = row.eventId ?: row.stableId,
                                    )
                                },
                                onReply = {
                                    if (editTarget != null) {
                                        editTarget = null
                                        draft = stashedUnsentDraft.orEmpty()
                                        stashedUnsentDraft = null
                                    }
                                    replyTarget = ReplyPreviewUi(
                                        eventId = row.eventId ?: row.stableId,
                                        senderName = row.senderName,
                                        snippet = row.previewSnippet(),
                                    )
                                },
                                onReplyQuoteClick = { targetEventId ->
                                    jumpOrPaginateToEvent(
                                        targetEventId = targetEventId,
                                        notFoundMessage = "Original message is earlier in history",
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
                            )
                        }
                    }
                }
                }
                }

                if (!isSelectionMode && !stickerDrawerOpen) {
                    ComposerBottomScrim(
                        height = dynamicComposerBottom + 18.dp,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }

                TimelineJumpToLatestPill(
                    visible = !isRecording && !composerOverlayActive && (isScrolledUp || unseenNewCount > 0),
                    unseenNewCount = unseenNewCount,
                    onJumpToLatest = {
                        unseenNewCount = 0
                        scope.launch {
                            if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = dynamicComposerBottom + 8.dp),
                )

                TimelineTopBar(
                    room = room,
                    headerHeight = TimelineHeaderHeight,
                    headerBg = headerBg,
                    headerElevated = headerElevated,
                    showBackButton = showBackButton,
                    typingNames = typingNames,
                    syncStatus = syncStatus,
                    selectedCount = selectedStableIds.size,
                    canCopySelected = copyableSelectedRows.isNotEmpty(),
                    canForwardSelected = forwardableSelectedRows.isNotEmpty(),
                    canDeleteSelected = deletableSelectedEventIds.isNotEmpty(),
                    onClearSelection = { selectedStableIds = persistentSetOf() },
                    onCopySelected = {
                        val combined = if (copyableSelectedRows.size == 1) {
                            when (val c = copyableSelectedRows.first().content) {
                                is MessageContentUi.Text -> c.plainBody
                                is MessageContentUi.Poll -> c.question
                                else -> ""
                            }
                        } else {
                            copyableSelectedRows.joinToString("\n") { sel ->
                                val body = when (val c = sel.content) {
                                    is MessageContentUi.Text -> c.plainBody
                                    is MessageContentUi.Poll -> "Poll: ${c.question}"
                                    else -> ""
                                }
                                "${sel.senderName}: $body"
                            }
                        }
                        if (combined.isNotEmpty()) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Messages", combined))
                            repository.emitNoticeMessage(
                                if (copyableSelectedRows.size == 1) "Copied"
                                else "Copied ${copyableSelectedRows.size} messages",
                            )
                        }
                        selectedStableIds = persistentSetOf()
                    },
                    onForwardSelected = {
                        if (forwardableSelectedRows.isNotEmpty()) {
                            forwardTargetRows = forwardableSelectedRows.toImmutableList()
                        }
                    },
                    onDeleteSelected = {
                        if (deletableSelectedEventIds.isNotEmpty()) {
                            showDeleteSelectedDialog = true
                        }
                    },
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
                    pinnedCount = orderedPinnedIds.size,
                    activePinnedPosition = safePinnedIdx + 1,
                    pinnedSnippet = activePinnedSnippet,
                    onTapPinnedBanner = {
                        if (orderedPinnedIds.isNotEmpty()) {
                            val targetIdxInPins = if (hasJumpedToCurrentPin && orderedPinnedIds.size > 1) {
                                (safePinnedIdx + 1) % orderedPinnedIds.size
                            } else {
                                safePinnedIdx
                            }
                            pinnedCursorOffset = targetIdxInPins
                            hasJumpedToCurrentPin = true
                            val targetId = orderedPinnedIds[targetIdxInPins]
                            jumpOrPaginateToEvent(
                                targetEventId = targetId,
                                notFoundMessage = "Pinned message is earlier in history",
                            )
                        }
                    },
                    onUnpinActiveBanner = {
                        pendingUnpinEventId = activePinnedEventId
                    },
                    onBack = onBack,
                    onOpenRoomInfo = { showRoomInfo = true },
                    onStartVoiceCall = onStartVoiceCall,
                    onStartVideoCall = onStartVideoCall,
                    onRetrySync = repository::ensureSyncActive,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .onSizeChanged { topBarHeightPx = it.height },
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = searchingForEventId != null,
                    enter = if (reduced) fadeIn(tween(1)) else fadeIn(tween(150)),
                    exit = if (reduced) fadeOut(tween(1)) else fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = dynamicTopPadding + 8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.cardSurface,
                        border = BorderStroke(1.dp, palette.cardBorder),
                        shadowElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.8.dp,
                                color = palette.accent,
                            )
                            Text(
                                text = "Finding message…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                if (!isSelectionMode) {
                    key(room.roomId) {
                        MessageComposer(
                            draft = draft,
                            onDraftChange = { next ->
                                val wasBlank = draft.isBlank()
                                draft = next
                                hasEditedDraftInRoom = true
                                if (editTarget == null) {
                                    repository.updateRoomDraft(room.roomId, next)
                                }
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
                                draft = stashedUnsentDraft.orEmpty()
                                stashedUnsentDraft = null
                            },
                            mentionSuggestions = mentionSuggestions,
                            onSelectMention = { member ->
                                val match = activeMentionMatch
                                if (match != null) {
                                    val updated = MentionAutocompleteLogic.applyReplacement(draft, match, member)
                                    draft = updated
                                    hasEditedDraftInRoom = true
                                    if (editTarget == null) {
                                        repository.updateRoomDraft(room.roomId, updated)
                                    }
                                }
                            },
                            suggestedStickers = suggestedStickers,
                            onSelectSuggestedSticker = { sticker ->
                                unreadDividerTargetId = null
                                repository.sendStickerOptimistic(room.roomId, sticker, "Suggested")
                                draft = ""
                                if (editTarget == null) {
                                    repository.clearRoomDraft(room.roomId)
                                }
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
                            hasAudioPermission = hasAudioPermission,
                            isRecording = isRecording,
                            isRecordingLocked = isRecordingLocked,
                            recordingSeconds = recordingSeconds,
                            recordingAmplitudeFlow = recorderController.currentAmplitude,
                            recordingWaveformFlow = recorderController.liveWaveform,
                            hazeState = timelineHazeState,
                            showVideoNoteQuickToggle = true,
                            onRequestAudioPermission = {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onStartRecording = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                hasAudioPermission = granted
                                if (granted) {
                                    recorderController.start()
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    false
                                }
                            },
                            onLockRecording = recorderController::lock,
                            onCancelRecording = { recorderController.finish(send = false) },
                            onSendHoldRecording = {
                                recorderController.finish(
                                    send = true,
                                    minDurationMs = 450L,
                                    onTooShort = {
                                        repository.emitNoticeMessage("Hold to record a voice note")
                                    },
                                ) { file, elapsedMs, samples ->
                                    unreadDividerTargetId = null
                                    repository.sendVoiceNote(room.roomId, file, elapsedMs, samples)
                                    pendingAutoScroll++
                                }
                            },
                            onSendRecording = {
                                recorderController.finish(send = true) { file, elapsedMs, samples ->
                                    unreadDividerTargetId = null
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
                                    draft = stashedUnsentDraft.orEmpty()
                                    stashedUnsentDraft = null
                                } else if (textToSend.isNotEmpty()) {
                                    unreadDividerTargetId = null
                                    repository.sendTextOptimistic(room.roomId, draft, replyTarget)
                                    replyTarget = null
                                    pendingAutoScroll++
                                    draft = ""
                                    repository.clearRoomDraft(room.roomId)
                                } else {
                                    draft = ""
                                    repository.clearRoomDraft(room.roomId)
                                }
                            },
                            onPickMedia = {
                                mediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                                )
                            },
                            onTakePhoto = { requestCameraAndCapture(isVideo = false) },
                            onRecordVideo = { requestCameraAndCapture(isVideo = true) },
                            onRecordVideoNote = { requestVideoNoteRecorder() },
                            onPickFile = {
                                filePickerLauncher.launch(arrayOf("*/*"))
                            },
                            onCreatePoll = {
                                stickerDrawerOpen = false
                                expressionTrayExpanded = false
                                showCreatePoll = true
                            },
                            onCapsuleHeightChanged = { composerHeightPx = it },
                            onFloatingOverlayActiveChanged = { composerOverlayActive = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = stickerDrawerOpen && !isSelectionMode,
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
                    val stickerPacks by repository.stickerPacks.collectAsStateWithLifecycle()
                    val recentStickers by repository.recentStickers.collectAsStateWithLifecycle()
                    val favoriteStickers by repository.favoriteStickers.collectAsStateWithLifecycle()
                    val savedGifs by repository.savedGifs.collectAsStateWithLifecycle()
                    val gifSearchConfig by repository.gifSearchConfig.collectAsStateWithLifecycle()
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
                            unreadDividerTargetId = null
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
                            unreadDividerTargetId = null
                            repository.sendSavedGif(room.roomId, gif)
                            pendingAutoScroll++
                        },
                        onSendDeviceGifUri = { uri ->
                            unreadDividerTargetId = null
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
                    initialOffsetX = { rtlSign * (it / 5) },
                ) + fadeIn(tween(200))
            },
            exit = if (reduced) {
                fadeOut(tween(1))
            } else {
                slideOutHorizontally(
                    animationSpec = tween(180, easing = ChatMotion.EaseOutQuint),
                    targetOffsetX = { rtlSign * (it / 5) },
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
                onOpenPhoto = ::openPhotoInGallery,
                onOpenVideo = { activeHeroVideo = it },
                onRoomLeft = {
                    showRoomInfo = false
                    onBack()
                },
            )
        }

        AnimatedVisibility(
            visible = activeThreadRootId != null,
            enter = if (reduced) {
                fadeIn(tween(1))
            } else {
                slideInHorizontally(
                    animationSpec = tween(240, easing = ChatMotion.EaseOutQuint),
                    initialOffsetX = { rtlSign * (it / 5) },
                ) + fadeIn(tween(200))
            },
            exit = if (reduced) {
                fadeOut(tween(1))
            } else {
                slideOutHorizontally(
                    animationSpec = tween(180, easing = ChatMotion.EaseOutQuint),
                    targetOffsetX = { rtlSign * (it / 5) },
                ) + fadeOut(tween(150))
            },
        ) {
            activeThreadRootId?.let { rootId ->
                ThreadScreen(
                    room = room,
                    threadRootEventId = rootId,
                    repository = repository,
                    playbackStateFlow = playbackController.state,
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
                    onOpenPhoto = ::openPhotoInGallery,
                    onOpenVideo = { activeHeroVideo = it },
                    linkPreviewsEnabled = linkPreviewsEnabled,
                    linkPreviewsByUrl = linkPreviewsByUrl,
                    onBack = { activeThreadRootId = null },
                )
            }
        }

        activeHeroGallery?.let { (photos, initialIdx) ->
            HeroMediaViewer(
                photos = photos,
                initialIndex = initialIdx,
                onSave = { photo ->
                    repository.saveMediaToGallery(
                        context = context,
                        mxcUri = photo.mxcUri,
                        encryptedFileJson = photo.encryptedFileJson,
                        isVideo = false,
                    )
                },
                onShare = { photo ->
                    repository.shareMediaFile(
                        context = context,
                        mxcUri = photo.mxcUri,
                        encryptedFileJson = photo.encryptedFileJson,
                        isVideo = false,
                    )
                },
                onDismiss = { activeHeroGallery = null },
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

        if (showVideoNoteRecorder) {
            VideoNoteRecorderOverlay(
                onRecorded = { file, durationMs, sizePx ->
                    showVideoNoteRecorder = false
                    unreadDividerTargetId = null
                    repository.sendVideoNote(room.roomId, file, durationMs, sizePx)
                    pendingAutoScroll++
                },
                onTooShort = {
                    repository.emitNoticeMessage("Record a little longer for a video note")
                },
                onError = { msg ->
                    repository.emitNoticeMessage(msg)
                },
                onDismiss = { showVideoNoteRecorder = false },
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
                    unreadDividerTargetId = null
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
            val selectedEventId = selectedRow.eventId
            val isRowPinned = selectedEventId != null && selectedEventId in pinnedEventIds
            MessageActionSheet(
                row = selectedRow,
                isPinned = isRowPinned,
                onDismiss = { actionMenuRow = null },
                onReact = { emoji ->
                    repository.toggleReaction(
                        room.roomId,
                        selectedRow.eventId ?: selectedRow.stableId,
                        emoji,
                    )
                },
                onReply = {
                    if (editTarget != null) {
                        editTarget = null
                        draft = stashedUnsentDraft.orEmpty()
                        stashedUnsentDraft = null
                    }
                    replyTarget = ReplyPreviewUi(
                        eventId = selectedRow.eventId ?: selectedRow.stableId,
                        senderName = selectedRow.senderName,
                        snippet = selectedRow.previewSnippet(),
                    )
                },
                onReplyInThread = {
                    stickerDrawerOpen = false
                    expressionTrayExpanded = false
                    activeThreadRootId = selectedRow.eventId ?: selectedRow.stableId
                },
                onForward = {
                    forwardTargetRows = persistentListOf(selectedRow)
                },
                onSelect = {
                    if (isRecording) {
                        recorderController.finish(send = false)
                    }
                    if (editTarget != null) {
                        editTarget = null
                        draft = stashedUnsentDraft.orEmpty()
                        stashedUnsentDraft = null
                    }
                    replyTarget = null
                    stickerDrawerOpen = false
                    expressionTrayExpanded = false
                    isSearchOpen = false
                    inChatQuery = ""
                    activeMatchCursor = 0
                    selectedStableIds = persistentSetOf(selectedRow.stableId)
                },
                onTogglePin = { eventId, currentlyPinned ->
                    if (currentlyPinned) {
                        repository.unpinMessage(room.roomId, eventId)
                    } else {
                        repository.pinMessage(room.roomId, eventId)
                    }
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
                    if (editTarget == null) {
                        stashedUnsentDraft = draft
                    }
                    editTarget = eventId to currentText
                    draft = currentText
                },
                onDelete = { eventId ->
                    repository.deleteMessage(room.roomId, eventId)
                },
            )
        }

        forwardTargetRows?.let { rowsToForward ->
            val allRooms by repository.rooms.collectAsStateWithLifecycle()
            ForwardTargetBottomSheet(
                rows = rowsToForward,
                currentRoomId = room.roomId,
                rooms = allRooms,
                onSelectRoom = { targetRoom ->
                    forwardTargetRows = null
                    selectedStableIds = persistentSetOf()
                    repository.forwardMessages(targetRoom.roomId, rowsToForward)
                },
                onDismiss = { forwardTargetRows = null },
            )
        }

        if (showCreatePoll) {
            CreatePollSheet(
                onCreatePoll = { question, options, maxSelections, isDisclosed ->
                    unreadDividerTargetId = null
                    repository.createPoll(
                        roomId = room.roomId,
                        question = question,
                        options = options,
                        maxSelections = maxSelections,
                        isDisclosed = isDisclosed,
                    )
                    pendingAutoScroll++
                },
                onDismiss = { showCreatePoll = false },
            )
        }

        if (showDeleteSelectedDialog) {
            val count = deletableSelectedEventIds.size
            val hasOthersSelected = count < selectedStableIds.size
            AlertDialog(
                onDismissRequest = { showDeleteSelectedDialog = false },
                containerColor = palette.cardSurface,
                shape = RoundedCornerShape(26.dp),
                title = {
                    BlurBehindWindow()
                    Text(
                        text = if (count == 1) "Delete message?" else "Delete $count messages?",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                text = {
                    Text(
                        text = when {
                            hasOthersSelected && count == 1 ->
                                "Only your 1 selected message will be deleted for everyone in this chat."
                            hasOthersSelected ->
                                "Only your $count selected messages will be deleted for everyone in this chat."
                            count == 1 ->
                                "This message will be removed for everyone in this chat."
                            else ->
                                "Your $count selected messages will be removed for everyone in this chat."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryText,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val ids = deletableSelectedEventIds.toList()
                            showDeleteSelectedDialog = false
                            selectedStableIds = persistentSetOf()
                            repository.deleteMessages(room.roomId, ids)
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.destructiveFill,
                            contentColor = androidx.compose.ui.graphics.Color.White,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Delete", style = MaterialTheme.typography.labelLarge)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showDeleteSelectedDialog = false },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.secondaryText,
                        )
                    }
                },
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
                            unreadDividerTargetId = null
                            repository.sendStickerOptimistic(
                                room.roomId,
                                previewItem.sticker,
                                previewItem.packName,
                            )
                            pendingAutoScroll++
                        }

                        is ExpressionPreviewItem.SavedGif -> {
                            unreadDividerTargetId = null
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

        pendingUnpinEventId?.let { eventIdToUnpin ->
            AlertDialog(
                onDismissRequest = { pendingUnpinEventId = null },
                containerColor = palette.cardSurface,
                shape = RoundedCornerShape(26.dp),
                title = {
                    BlurBehindWindow()
                    Text(
                        text = "Unpin message?",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                text = {
                    Text(
                        text = "This removes the pinned message for everyone in this chat.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryText,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            pendingUnpinEventId = null
                            repository.unpinMessage(room.roomId, eventIdToUnpin)
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.destructiveFill,
                            contentColor = androidx.compose.ui.graphics.Color.White,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Unpin",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingUnpinEventId = null },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.secondaryText,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun UnreadMessagesDivider(count: Int) {
    val palette = LocalChatPalette.current
    val label = if (count == 1) "1 unread message" else "$count unread messages"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 0.5.dp,
            color = palette.accent.copy(alpha = 0.3f),
        )
        Surface(
            shape = CircleShape,
            color = palette.accentSoft,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = palette.accentContent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 0.5.dp,
            color = palette.accent.copy(alpha = 0.3f),
        )
    }
}
