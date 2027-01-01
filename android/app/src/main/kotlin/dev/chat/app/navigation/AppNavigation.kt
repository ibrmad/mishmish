package dev.chat.app.navigation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.CompositionLocalProvider
import dev.chat.app.BuildConfig
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.app.notifications.UnifiedPushController
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.LocalAnimatedVisibilityScope
import dev.chat.core.design.components.LocalSharedTransitionScope
import dev.chat.core.design.components.rememberReducedMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.FloatingDockHeight
import dev.chat.core.design.components.GlassSnackbarHost
import dev.chat.core.design.theme.LocalChatPalette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.repo.AuthState
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.feature.auth.AuthScreen
import dev.chat.feature.calls.ActiveCallUiState
import dev.chat.feature.calls.CallOverlayScreen
import dev.chat.feature.calls.DockedVoiceCallBanner
import dev.chat.feature.calls.IncomingCallOverlay
import dev.chat.feature.calls.IncomingCallUiState
import dev.chat.feature.calls.MinimizedVideoCallPipOverlay
import dev.chat.feature.calls.TelecomCallManager
import dev.chat.feature.roomlist.RoomListScreen
import dev.chat.feature.timeline.TimelineScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

private data class PendingCallRequest(
    val callId: String,
    val roomId: String,
    val roomTitle: String,
    val avatarMxc: String? = null,
    val isVideo: Boolean,
    val isDirect: Boolean,
    val isOutgoing: Boolean,
)

data class DeepLinkRoomIntent(
    val roomId: String,
    val accountUserId: String? = null,
)

data class DeepLinkCallIntent(
    val callId: String,
    val roomId: String,
    val roomName: String,
    val callerId: String,
    val callerName: String,
    val isVideo: Boolean,
    val isDirect: Boolean,
    val autoAnswer: Boolean,
    val accountUserId: String? = null,
)

@Composable
fun ChatAppNavigation(
    repository: ChatRepository,
    callManager: TelecomCallManager,
    modifier: Modifier = Modifier,
    activeRoomId: String? = null,
    onActiveRoomIdChange: (String?) -> Unit = {},
    highlightEventId: String? = null,
    onHighlightEventIdChange: (String?) -> Unit = {},
    isInPictureInPictureMode: Boolean = false,
    expandActiveCallNonce: Int = 0,
    onSystemBarDarkOverrides: (forceDarkStatusBars: Boolean, forceDarkNavigationBars: Boolean) -> Unit = { _, _ -> },
    onCallMinimizedChanged: (Boolean) -> Unit = {},
    onToggleAppLock: (Boolean) -> Unit = {},
    deepLinkRoom: DeepLinkRoomIntent? = null,
    onConsumeDeepLinkRoom: () -> Unit = {},
    deepLinkCall: DeepLinkCallIntent? = null,
    onConsumeDeepLinkCall: () -> Unit = {},
    sharedContent: SharedContentIntent? = null,
    onConsumeSharedContent: () -> Unit = {},
    oidcCallbackUrl: String? = null,
    onConsumeOidcCallback: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val authState by repository.authState.collectAsStateWithLifecycle()
    val authError by repository.authError.collectAsStateWithLifecycle()
    val rooms by repository.rooms.collectAsStateWithLifecycle()
    val activeCall by callManager.activeCall.collectAsStateWithLifecycle()
    val incomingCall by callManager.incomingCall.collectAsStateWithLifecycle()
    val activeVerification by repository.activeVerification.collectAsStateWithLifecycle()

    var fallbackActiveRoom by remember { mutableStateOf<RoomSummaryUi?>(null) }
    var pendingCall by remember { mutableStateOf<PendingCallRequest?>(null) }
    var isCallMinimized by rememberSaveable { mutableStateOf(false) }
    var lastRenderedActiveCall by remember { mutableStateOf<ActiveCallUiState?>(null) }
    var lastRenderedIncomingCall by remember { mutableStateOf<IncomingCallUiState?>(null) }
    var endedBeatState by remember { mutableStateOf<Pair<ActiveCallUiState, String>?>(null) }
    var notifPermissionGranted by remember {
        mutableStateOf(MishmishNotificationManager.hasNotificationPermission(context))
    }

    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(activeCall?.callId) {
        if (activeCall != null) {
            endedBeatState = null
            isCallMinimized = false
        } else {
            val ended = lastRenderedActiveCall
            val connectedSince = ended?.connectedSinceMs
            if (ended != null && connectedSince != null && !isCallMinimized && !reducedMotion && !isInPictureInPictureMode) {
                val elapsed = (System.currentTimeMillis() - connectedSince).coerceAtLeast(0L)
                val sec = elapsed / 1_000L
                val label = if (sec >= 3_600L) {
                    String.format(java.util.Locale.US, "Call ended · %d:%02d:%02d", sec / 3_600L, (sec % 3_600L) / 60L, sec % 60L)
                } else {
                    String.format(java.util.Locale.US, "Call ended · %02d:%02d", (sec % 3_600L) / 60L, sec % 60L)
                }
                endedBeatState = ended to label
                delay(650L)
                endedBeatState = null
            }
            isCallMinimized = false
        }
    }
    LaunchedEffect(expandActiveCallNonce) {
        if (expandActiveCallNonce > 0) {
            isCallMinimized = false
        }
    }
    LaunchedEffect(isInPictureInPictureMode) {
        if (isInPictureInPictureMode) {
            isCallMinimized = false
        }
    }
    SideEffect {
        if (activeCall != null) {
            lastRenderedActiveCall = activeCall
        }
        if (incomingCall != null) {
            lastRenderedIncomingCall = incomingCall
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifPermissionGranted = granted
        if (granted) {
            UnifiedPushController.syncRegistration(context, repository)
            repository.emitNoticeMessage("Notifications enabled")
        } else {
            repository.emitNoticeMessage("Enable notifications in Android Settings")
        }
    }

    fun requestNotificationPermissionOrSync() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            repository.setPushEnabled(true)
            UnifiedPushController.syncRegistration(context, repository)
            repository.emitNoticeMessage("Checked push registration")
        }
    }

    fun sendTestNotificationWithPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            scope.launch(Dispatchers.IO) {
                MishmishNotificationManager.sendTestNotification(context)
            }
            repository.emitNoticeMessage("Test notification sent")
        }
    }

    LifecycleResumeEffect(activeRoomId) {
        notifPermissionGranted = MishmishNotificationManager.hasNotificationPermission(context)
        repository.setVisibleRoomId(activeRoomId)
        val openRoom = activeRoomId
        if (openRoom != null) {
            MishmishNotificationManager.cancelRoomNotifications(context, openRoom)
        }
        onPauseOrDispose {
            repository.setVisibleRoomId(null)
        }
    }

    var pendingInviteRoom by remember { mutableStateOf<RoomSummaryUi?>(null) }

    LaunchedEffect(deepLinkRoom, rooms, authState) {
        val target = deepLinkRoom ?: return@LaunchedEffect
        val liveAuth = authState as? AuthState.Live ?: return@LaunchedEffect
        if (!target.accountUserId.isNullOrBlank() && target.accountUserId != liveAuth.userId) {
            onConsumeDeepLinkRoom()
            return@LaunchedEffect
        }
        val matched = rooms.find { it.roomId == target.roomId } ?: return@LaunchedEffect
        if (matched.isInvited) {
            // Require explicit confirmation before joining an invited room
            pendingInviteRoom = matched
            onConsumeDeepLinkRoom()
            return@LaunchedEffect
        }
        fallbackActiveRoom = matched
        onActiveRoomIdChange(target.roomId)
        onHighlightEventIdChange(null)
        MishmishNotificationManager.cancelRoomNotifications(context, target.roomId)
        onConsumeDeepLinkRoom()
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(repository) {
        repository.notices.collect { notice ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = notice,
                duration = SnackbarDuration.Short,
            )
        }
    }

    fun handleRoomSelection(selected: RoomSummaryUi) {
        if (deepLinkRoom != null) {
            onConsumeDeepLinkRoom()
        }
        if (selected.isInvited) {
            pendingInviteRoom = selected
            return
        }
        fallbackActiveRoom = selected
        onHighlightEventIdChange(null)
        onActiveRoomIdChange(selected.roomId)
    }

    LaunchedEffect(oidcCallbackUrl) {
        val callback = oidcCallbackUrl ?: return@LaunchedEffect
        onConsumeOidcCallback()
        repository.finishOidcLogin(callback)
    }

    var wasLiveSession by remember { mutableStateOf(false) }
    LaunchedEffect(authState) {
        when (authState) {
            is AuthState.Live -> wasLiveSession = true
            is AuthState.NeedsLogin -> {
                onActiveRoomIdChange(null)
                onHighlightEventIdChange(null)
                fallbackActiveRoom = null
                pendingInviteRoom = null
                endedBeatState = null
                lastRenderedActiveCall = null
                lastRenderedIncomingCall = null
                isCallMinimized = false
                if (wasLiveSession) {
                    wasLiveSession = false
                    onConsumeSharedContent()
                }
            }
            else -> Unit
        }
    }

    fun startVerifiedLiveKitCall(req: PendingCallRequest) {
        isCallMinimized = false
        val resolvedAvatar = req.avatarMxc ?: rooms.find { it.roomId == req.roomId }?.avatarMxc
        callManager.startLocalCallSession(
            callId = req.callId,
            roomId = req.roomId,
            roomTitle = req.roomTitle,
            isVideo = req.isVideo,
            isDirect = req.isDirect,
            isOutgoing = req.isOutgoing,
            sframeEnabled = true,
            avatarMxc = resolvedAvatar,
        )
        if (req.isOutgoing) {
            repository.sendCallRing(req.roomId, req.callId, req.isVideo)
        }
        scope.launch {
            val lkInfo = repository.fetchLiveKitJoinInfo(req.roomId)
            // Bail out if the user hung up while fetching SFU credentials
            if (callManager.activeCall.value?.callId != req.callId) return@launch
            if (lkInfo != null) {
                callManager.connectToLiveKit(
                    callId = req.callId,
                    roomId = req.roomId,
                    livekitUrl = lkInfo.livekitUrl,
                    jwtToken = lkInfo.jwtToken,
                    participantId = lkInfo.participantId,
                )
            } else {
                callManager.updateStatus("Couldn't connect to call server")
            }
        }
    }

    val midCallCameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (callManager.activeCall.value?.isVideo == false) {
                callManager.toggleVideo()
            }
        } else {
            repository.emitNoticeMessage("Camera permission is needed for video")
        }
    }

    fun toggleVideoWithPermission() {
        val current = callManager.activeCall.value ?: return
        if (!current.isVideo && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            midCallCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            callManager.toggleVideo()
        }
    }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val target = pendingCall
        pendingCall = null
        val hasAudio = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        if (target != null && hasAudio) {
            val hasCamera = grants[Manifest.permission.CAMERA] == true ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            startVerifiedLiveKitCall(target.copy(isVideo = target.isVideo && hasCamera))
        }
    }

    fun requestPermissionsAndConnect(req: PendingCallRequest) {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (req.isVideo && ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.CAMERA)
            }
            if (Build.VERSION.SDK_INT >= 36 && ContextCompat.checkSelfPermission(
                    context,
                    "android.permission.ACCESS_LOCAL_NETWORK",
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                add("android.permission.ACCESS_LOCAL_NETWORK")
            }
        }
        if (needed.isEmpty()) {
            startVerifiedLiveKitCall(req)
        } else {
            pendingCall = req
            callPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    LaunchedEffect(deepLinkCall, authState) {
        val incoming = deepLinkCall ?: return@LaunchedEffect
        val liveAuth = authState as? AuthState.Live ?: return@LaunchedEffect
        if (!incoming.accountUserId.isNullOrBlank() && incoming.accountUserId != liveAuth.userId) {
            onConsumeDeepLinkCall()
            return@LaunchedEffect
        }
        MishmishNotificationManager.cancelCallNotification(context, incoming.callId)
        if (incoming.autoAnswer) {
            requestPermissionsAndConnect(
                PendingCallRequest(
                    callId = incoming.callId,
                    roomId = incoming.roomId,
                    roomTitle = incoming.roomName,
                    isVideo = incoming.isVideo,
                    isDirect = incoming.isDirect,
                    isOutgoing = false,
                ),
            )
        } else {
            callManager.onIncomingCallSignal(
                dev.chat.core.rust.model.IncomingCallSignalUi(
                    callId = incoming.callId,
                    roomId = incoming.roomId,
                    roomName = incoming.roomName,
                    callerId = incoming.callerId,
                    callerName = incoming.callerName,
                    isVideo = incoming.isVideo,
                    isRing = true,
                    isDirect = incoming.isDirect,
                ),
            )
        }
        onConsumeDeepLinkCall()
    }

    fun launchOutgoingCall(room: RoomSummaryUi, isVideo: Boolean) {
        val recentIncoming = callManager.peekRecentIncomingForRoom(room.roomId)
        val req = if (recentIncoming != null) {
            // Peer already rang this room — join their exact call!
            callManager.dismissIncomingCall()
            PendingCallRequest(
                callId = recentIncoming.callId,
                roomId = room.roomId,
                roomTitle = room.displayName,
                avatarMxc = room.avatarMxc,
                isVideo = isVideo || recentIncoming.isVideo,
                isDirect = room.isDirect,
                isOutgoing = false,
            )
        } else {
            PendingCallRequest(
                callId = UUID.randomUUID().toString(),
                roomId = room.roomId,
                roomTitle = room.displayName,
                avatarMxc = room.avatarMxc,
                isVideo = isVideo,
                isDirect = room.isDirect,
                isOutgoing = true,
            )
        }
        requestPermissionsAndConnect(req)
    }

    val currentCall = activeCall
    val ringingCall = incomingCall
    val hasMinimizedVideo = currentCall?.hasActiveVideoSurface == true
    val showFullScreenCall = (currentCall != null && (!isCallMinimized || isInPictureInPictureMode)) ||
        (currentCall == null && endedBeatState != null && !isInPictureInPictureMode)
    val showMinimizedCall = currentCall != null && isCallMinimized && !isInPictureInPictureMode
    val showDockedVoiceBanner = showMinimizedCall && !hasMinimizedVideo
    val showMinimizedVideoPip = showMinimizedCall && hasMinimizedVideo
    val showIncomingCall = currentCall == null && endedBeatState == null && ringingCall != null

    // Single authoritative source of truth for system bar icon polarity and PiP eligibility across all call states
    val needDarkStatusBars = (showFullScreenCall && !isInPictureInPictureMode) || showIncomingCall || showDockedVoiceBanner
    val needDarkNavBars = (showFullScreenCall && !isInPictureInPictureMode) || showIncomingCall
    LaunchedEffect(needDarkStatusBars, needDarkNavBars) {
        onSystemBarDarkOverrides(needDarkStatusBars, needDarkNavBars)
    }
    LaunchedEffect(isCallMinimized) {
        onCallMinimizedChanged(isCallMinimized)
    }

    val resolvedActiveAvatar = remember(currentCall?.roomId, currentCall?.avatarMxc, lastRenderedActiveCall?.roomId, rooms) {
        val target = currentCall ?: lastRenderedActiveCall
        target?.avatarMxc ?: target?.roomId?.let { id -> rooms.find { it.roomId == id }?.avatarMxc }
    }
    val resolvedIncomingAvatar = remember(ringingCall?.roomId, ringingCall?.avatarMxc, lastRenderedIncomingCall?.roomId, rooms) {
        val target = ringingCall ?: lastRenderedIncomingCall
        target?.avatarMxc ?: target?.roomId?.let { id -> rooms.find { it.roomId == id }?.avatarMxc }
    }

    fun hangUpCurrentCall() {
        val ended = callManager.endCall()
        if (ended != null) {
            repository.sendCallHangup(ended.roomId, ended.callId)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Base app column: docked minimized voice-call strip pushes app headers cleanly down without overlap
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showDockedVoiceBanner,
                enter = if (reducedMotion) fadeIn(tween(1)) else expandVertically(tween(220, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(160)),
                exit = if (reducedMotion) fadeOut(tween(1)) else shrinkVertically(tween(180, easing = ChatMotion.EaseOutQuint)) + fadeOut(tween(140)),
            ) {
                val miniCall = currentCall ?: lastRenderedActiveCall
                if (miniCall != null) {
                    DockedVoiceCallBanner(
                        callState = miniCall,
                        avatarMxc = resolvedActiveAvatar,
                        onExpand = { isCallMinimized = false },
                        onToggleMute = callManager::toggleMute,
                        onHangUp = ::hangUpCurrentCall,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .then(
                        if (showDockedVoiceBanner) {
                            Modifier.consumeWindowInsets(WindowInsets.statusBars)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                // Base app layer stays mounted during calls so minimizing preserves scroll & composer state
                if (authState is AuthState.NeedsLogin || authState is AuthState.Authenticating) {
            AuthScreen(
                isLoading = authState is AuthState.Authenticating,
                errorMessage = authError,
                defaultHomeserver = if (BuildConfig.DEBUG) "http://127.0.0.1:8008" else "https://mishmi.sh",
                onDiscoverServer = repository::discoverHomeserver,
                onLogin = { url, user, pass ->
                    repository.loginWithPassword(url, user, pass)
                },
                onRegister = { url, user, pass, inviteCode ->
                    repository.registerWithToken(url, user, pass, inviteCode)
                },
                onStartOidcLogin = { url ->
                    val res = repository.startOidcLogin(url)
                    res.mapCatching { authUrl ->
                        val parsed = Uri.parse(authUrl)
                        val scheme = parsed.scheme?.lowercase()
                        val isAllowed = scheme == "https" ||
                            (BuildConfig.DEBUG && scheme == "http" && parsed.host in setOf("127.0.0.1", "localhost"))
                        if (!isAllowed || parsed.host.isNullOrBlank()) {
                            repository.cancelPendingOidcLogin()
                            error("Unsupported sign-in address")
                        }
                        val browserIntent = Intent(Intent.ACTION_VIEW, parsed).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                            // Hint Chrome/Firefox/Brave to open as an in-app Custom Tab
                            val customTabsExtras = Bundle().apply {
                                putBinder("android.support.customtabs.extra.SESSION", null as IBinder?)
                            }
                            putExtras(customTabsExtras)
                        }
                        try {
                            context.startActivity(browserIntent)
                        } catch (_: Exception) {
                            repository.cancelPendingOidcLogin()
                            error("No browser app found to complete sign-in")
                        }
                    }
                },
                onContinueOfflineDemo = repository::enterOfflineDemo,
            )
        } else {
            BackHandler(enabled = activeRoomId != null && !showFullScreenCall && !showIncomingCall) {
                onActiveRoomIdChange(null)
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 600.dp
                val showRail = maxWidth >= 840.dp
                val resolvedRoom = remember(activeRoomId, rooms, fallbackActiveRoom) {
                    activeRoomId?.let { id ->
                        rooms.find { it.roomId == id }
                            ?: fallbackActiveRoom?.takeIf { it.roomId == id }
                    }
                }

                if (isWide) {
                    val palette = LocalChatPalette.current
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight(),
                        ) {
                            RoomListScreen(
                                repository = repository,
                                onRoomClick = ::handleRoomSelection,
                                onSearchHitClick = { selected, eventId ->
                                    fallbackActiveRoom = selected
                                    onHighlightEventIdChange(eventId)
                                    onActiveRoomIdChange(selected.roomId)
                                },
                                onJoinActiveCall = { launchOutgoingCall(it, isVideo = false) },
                                onStartVideoCall = { launchOutgoingCall(it, isVideo = true) },
                                hasNotificationPermission = notifPermissionGranted,
                                onConfigureNotifications = ::requestNotificationPermissionOrSync,
                                onSendTestNotification = ::sendTestNotificationWithPermission,
                                onToggleAppLock = onToggleAppLock,
                                useRail = showRail,
                                selectedRoomId = activeRoomId,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(palette.divider),
                        )
                        Box(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                                .background(palette.canvasBackground),
                        ) {
                            if (resolvedRoom != null) {
                                key(resolvedRoom.roomId) {
                                    TimelineScreen(
                                        room = resolvedRoom,
                                        repository = repository,
                                        onBack = {
                                            onActiveRoomIdChange(null)
                                            onHighlightEventIdChange(null)
                                        },
                                        onStartVoiceCall = { launchOutgoingCall(resolvedRoom, isVideo = false) },
                                        onStartVideoCall = { launchOutgoingCall(resolvedRoom, isVideo = true) },
                                        showBackButton = false,
                                        initialHighlightEventId = highlightEventId,
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Select a conversation",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = palette.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val reduced = rememberReducedMotion()
                    val rtlSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
                    @OptIn(ExperimentalSharedTransitionApi::class)
                    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                            AnimatedContent(
                                targetState = activeRoomId,
                                transitionSpec = {
                                    if (reduced) {
                                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                    } else if (targetState != null) {
                                        // Crisp directional push with subtle parallax recoil + hero avatar flight
                                        (slideInHorizontally(
                                            animationSpec = tween(280, easing = ChatMotion.EaseOutQuint),
                                        ) { rtlSign * (it / 4) } + fadeIn(tween(220, easing = ChatMotion.EaseOutQuint)))
                                            .togetherWith(
                                                slideOutHorizontally(
                                                    animationSpec = tween(260, easing = ChatMotion.EaseOutQuint),
                                                ) { -rtlSign * (it / 10) } + fadeOut(tween(180)),
                                            )
                                    } else {
                                        (slideInHorizontally(
                                            animationSpec = tween(260, easing = ChatMotion.EaseOutQuint),
                                        ) { -rtlSign * (it / 10) } + fadeIn(tween(200, easing = ChatMotion.EaseOutQuint)))
                                            .togetherWith(
                                                slideOutHorizontally(
                                                    animationSpec = tween(240, easing = ChatMotion.EaseOutQuint),
                                                ) { rtlSign * (it / 4) } + fadeOut(tween(160)),
                                            )
                                    }
                                },
                                label = "room_timeline_transition",
                            ) { targetRoomId ->
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    val compactRoom = remember(targetRoomId, rooms, fallbackActiveRoom) {
                                        targetRoomId?.let { id ->
                                            rooms.find { it.roomId == id }
                                                ?: fallbackActiveRoom?.takeIf { it.roomId == id }
                                        }
                                    }

                                    if (compactRoom == null) {
                                        RoomListScreen(
                                            repository = repository,
                                            onRoomClick = ::handleRoomSelection,
                                            onSearchHitClick = { selected, eventId ->
                                                fallbackActiveRoom = selected
                                                onHighlightEventIdChange(eventId)
                                                onActiveRoomIdChange(selected.roomId)
                                            },
                                            onJoinActiveCall = { launchOutgoingCall(it, isVideo = false) },
                                            onStartVideoCall = { launchOutgoingCall(it, isVideo = true) },
                                            hasNotificationPermission = notifPermissionGranted,
                                            onConfigureNotifications = ::requestNotificationPermissionOrSync,
                                            onSendTestNotification = ::sendTestNotificationWithPermission,
                                            onToggleAppLock = onToggleAppLock,
                                        )
                                    } else {
                                        TimelineScreen(
                                            room = compactRoom,
                                            repository = repository,
                                            onBack = {
                                                onActiveRoomIdChange(null)
                                                onHighlightEventIdChange(null)
                                            },
                                            onStartVoiceCall = { launchOutgoingCall(compactRoom, isVideo = false) },
                                            onStartVideoCall = { launchOutgoingCall(compactRoom, isVideo = true) },
                                            initialHighlightEventId = highlightEventId,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

            }
        }

        // Minimized in-app video call floating PiP (draggable, corner-snapping)
        AnimatedVisibility(
            visible = showMinimizedVideoPip,
            enter = if (reducedMotion) {
                fadeIn(tween(1))
            } else {
                fadeIn(tween(200, easing = ChatMotion.EaseOutQuint)) +
                    scaleIn(tween(220, easing = ChatMotion.EaseOutQuint), initialScale = 0.88f)
            },
            exit = if (reducedMotion) {
                fadeOut(tween(1))
            } else {
                fadeOut(tween(150)) + scaleOut(tween(160), targetScale = 0.90f)
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            val miniCall = currentCall ?: lastRenderedActiveCall
            if (miniCall != null) {
                MinimizedVideoCallPipOverlay(
                    callState = miniCall,
                    callManager = callManager,
                    onExpand = { isCallMinimized = false },
                )
            }
        }

        // Registered AFTER the base app tree so LIFO OnBackPressedDispatcher gives call overlays priority
        // over underlying Timeline/RoomInfo/MediaViewer BackHandlers.
        BackHandler(enabled = showFullScreenCall && !isInPictureInPictureMode) {
            if (currentCall != null) {
                isCallMinimized = true
            }
        }
        BackHandler(enabled = showIncomingCall) {
            // Keep incoming call focused until the user explicitly accepts or declines
        }

        // Full-screen active call stage (or OS Picture-in-Picture mode, plus brief "Call ended" beat)
        AnimatedVisibility(
            visible = showFullScreenCall,
            enter = if (reducedMotion || isInPictureInPictureMode) {
                fadeIn(tween(1))
            } else {
                fadeIn(tween(220, easing = ChatMotion.EaseOutQuint)) +
                    slideInVertically(tween(280, easing = ChatMotion.EaseOutQuint)) { it / 6 } +
                    scaleIn(tween(280, easing = ChatMotion.EaseOutQuint), initialScale = 0.96f)
            },
            exit = if (reducedMotion || isInPictureInPictureMode) {
                fadeOut(tween(1))
            } else {
                fadeOut(tween(180)) +
                    slideOutVertically(tween(220, easing = ChatMotion.EaseOutQuint)) { it / 6 } +
                    scaleOut(tween(220, easing = ChatMotion.EaseOutQuint), targetScale = 0.95f)
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            val active = currentCall ?: endedBeatState?.first ?: lastRenderedActiveCall
            if (active != null) {
                CallOverlayScreen(
                    callState = active,
                    callManager = callManager,
                    avatarMxc = resolvedActiveAvatar,
                    isInPictureInPictureMode = isInPictureInPictureMode,
                    endedStatusOverride = if (currentCall == null) endedBeatState?.second else null,
                    onMinimize = {
                        if (currentCall != null) isCallMinimized = true
                    },
                    onToggleMute = callManager::toggleMute,
                    onToggleSpeaker = callManager::toggleSpeaker,
                    onSelectAudioRoute = callManager::selectAudioRoute,
                    onToggleVideo = ::toggleVideoWithPermission,
                    onSwitchCamera = callManager::switchCamera,
                    onHangUp = ::hangUpCurrentCall,
                )
            }
        }

        // Full-screen incoming call stage
        AnimatedVisibility(
            visible = showIncomingCall,
            enter = if (reducedMotion) {
                fadeIn(tween(1))
            } else {
                fadeIn(tween(240, easing = ChatMotion.EaseOutQuint)) +
                    scaleIn(tween(260, easing = ChatMotion.EaseOutQuint), initialScale = 0.96f)
            },
            exit = if (reducedMotion) {
                fadeOut(tween(1))
            } else {
                fadeOut(tween(180))
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            val incoming = ringingCall ?: lastRenderedIncomingCall
            if (incoming != null) {
                IncomingCallOverlay(
                    incoming = incoming,
                    avatarMxc = resolvedIncomingAvatar,
                    onAccept = {
                        val accepted = callManager.dismissIncomingCall() ?: return@IncomingCallOverlay
                        MishmishNotificationManager.cancelCallNotification(context, accepted.callId)
                        requestPermissionsAndConnect(
                            PendingCallRequest(
                                callId = accepted.callId,
                                roomId = accepted.roomId,
                                roomTitle = accepted.roomTitle,
                                avatarMxc = resolvedIncomingAvatar,
                                isVideo = accepted.isVideo,
                                isDirect = accepted.isDirect,
                                isOutgoing = false,
                            ),
                        )
                    },
                    onAcceptAudioOnly = {
                        val accepted = callManager.dismissIncomingCall() ?: return@IncomingCallOverlay
                        MishmishNotificationManager.cancelCallNotification(context, accepted.callId)
                        requestPermissionsAndConnect(
                            PendingCallRequest(
                                callId = accepted.callId,
                                roomId = accepted.roomId,
                                roomTitle = accepted.roomTitle,
                                avatarMxc = resolvedIncomingAvatar,
                                isVideo = false,
                                isDirect = accepted.isDirect,
                                isOutgoing = false,
                            ),
                        )
                    },
                    onDecline = {
                        val declined = callManager.dismissIncomingCall(recordAsMissed = true)
                        if (declined != null) {
                            MishmishNotificationManager.cancelCallNotification(context, declined.callId)
                            repository.sendCallHangup(declined.roomId, declined.callId)
                        }
                    },
                )
            }
        }

        GlassSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = if (activeRoomId == null) FloatingDockHeight + 18.dp else 68.dp),
        )

        val inviteToConfirm = pendingInviteRoom
        if (inviteToConfirm != null && authState is AuthState.Live) {
            val dialogPalette = LocalChatPalette.current
            AlertDialog(
                onDismissRequest = { pendingInviteRoom = null },
                containerColor = dialogPalette.cardSurface,
                shape = RoundedCornerShape(26.dp),
                title = {
                    BlurBehindWindow()
                    Text(
                        text = "Join ${inviteToConfirm.displayName}?",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                text = {
                    Text(
                        text = "Accept this invitation to join the chat and start receiving messages.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = dialogPalette.secondaryText,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val target = inviteToConfirm
                            pendingInviteRoom = null
                            repository.acceptRoomInvite(target.roomId) {
                                fallbackActiveRoom = target.copy(isInvited = false, lastMessagePreview = "")
                                onHighlightEventIdChange(null)
                                onActiveRoomIdChange(target.roomId)
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = dialogPalette.accent,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Join", style = MaterialTheme.typography.labelLarge)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingInviteRoom = null },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge,
                            color = dialogPalette.secondaryText,
                        )
                    }
                },
            )
        }

        val verification = activeVerification
        if (verification != null && authState is AuthState.Live) {
            VerificationDialog(
                state = verification,
                onAccept = { repository.acceptVerification(verification.flowId) },
                onStartSas = { repository.startVerificationSas(verification.flowId) },
                onScanQrBytes = { qrBytes -> repository.scanVerificationQr(verification.flowId, qrBytes) },
                onConfirmQr = { repository.confirmQrVerification(verification.flowId) },
                onConfirmMatch = { repository.confirmVerificationEmojis(verification.flowId) },
                onMismatch = { repository.mismatchVerificationEmojis(verification.flowId) },
                onCancel = { repository.cancelVerification(verification.flowId) },
                onDismiss = repository::dismissVerification,
                onNotice = repository::emitNoticeMessage,
            )
        }

        val sharePayload = sharedContent
        if (sharePayload != null && authState is AuthState.Live) {
            ShareTargetBottomSheet(
                payload = sharePayload,
                rooms = rooms,
                onSelectRoom = { targetRoom ->
                    if (sharePayload.uris.isNotEmpty()) {
                        repository.sendMediaUris(
                            context = context,
                            roomId = targetRoom.roomId,
                            uris = sharePayload.uris,
                            caption = sharePayload.text,
                        )
                    } else if (!sharePayload.text.isNullOrBlank()) {
                        repository.sendTextOptimistic(targetRoom.roomId, sharePayload.text, null)
                    }
                    fallbackActiveRoom = targetRoom
                    onHighlightEventIdChange(null)
                    onActiveRoomIdChange(targetRoom.roomId)
                    onConsumeSharedContent()
                },
                onDismiss = onConsumeSharedContent,
            )
        }
    }
}
