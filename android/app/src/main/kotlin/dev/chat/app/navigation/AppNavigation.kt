package dev.chat.app.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.CompositionLocalProvider
import dev.chat.app.BuildConfig
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.app.notifications.UnifiedPushController
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.LocalAnimatedVisibilityScope
import dev.chat.core.design.components.LocalSharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.FloatingDockHeight
import dev.chat.core.design.components.GlassSnackbarHost
import dev.chat.core.design.theme.LocalChatPalette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import dev.chat.feature.calls.CallOverlayScreen
import dev.chat.feature.calls.IncomingCallOverlay
import dev.chat.feature.calls.TelecomCallManager
import dev.chat.feature.roomlist.RoomListScreen
import dev.chat.feature.timeline.TimelineScreen
import kotlinx.coroutines.launch
import java.security.SecureRandom
import java.util.UUID

private data class PendingCallRequest(
    val callId: String,
    val roomId: String,
    val roomTitle: String,
    val isVideo: Boolean,
    val isDirect: Boolean,
    val sframeKey: String,
    val isOutgoing: Boolean,
)

private fun generateSFrameKeyBase64(): String {
    val bytes = ByteArray(32)
    SecureRandom().nextBytes(bytes)
    return Base64.encodeToString(bytes, Base64.NO_WRAP)
}

data class DeepLinkCallIntent(
    val callId: String,
    val roomId: String,
    val roomName: String,
    val callerId: String,
    val callerName: String,
    val isVideo: Boolean,
    val isDirect: Boolean,
    val sframeKey: String,
    val autoAnswer: Boolean,
)

@Composable
fun ChatAppNavigation(
    repository: ChatRepository,
    callManager: TelecomCallManager,
    modifier: Modifier = Modifier,
    deepLinkRoomId: String? = null,
    onConsumeDeepLinkRoom: () -> Unit = {},
    deepLinkCall: DeepLinkCallIntent? = null,
    onConsumeDeepLinkCall: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val authState by repository.authState.collectAsStateWithLifecycle()
    val authError by repository.authError.collectAsStateWithLifecycle()
    val rooms by repository.rooms.collectAsStateWithLifecycle()
    val activeCall by callManager.activeCall.collectAsStateWithLifecycle()
    val incomingCall by callManager.incomingCall.collectAsStateWithLifecycle()
    val activeVerification by repository.activeVerification.collectAsStateWithLifecycle()

    // Rotation & PiP-safe active room ID persisted via rememberSaveable
    var activeRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    var highlightEventId by rememberSaveable { mutableStateOf<String?>(null) }
    var fallbackActiveRoom by remember { mutableStateOf<RoomSummaryUi?>(null) }
    var pendingCall by remember { mutableStateOf<PendingCallRequest?>(null) }
    var notifPermissionGranted by remember {
        mutableStateOf(MishmishNotificationManager.hasNotificationPermission(context))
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
            MishmishNotificationManager.sendTestNotification(context)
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

    LaunchedEffect(deepLinkRoomId, rooms, authState) {
        val target = deepLinkRoomId ?: return@LaunchedEffect
        if (authState !is AuthState.Live) return@LaunchedEffect
        val matched = rooms.find { it.roomId == target }
        if (matched != null) {
            fallbackActiveRoom = matched
        }
        activeRoomId = target
        highlightEventId = null
        MishmishNotificationManager.cancelRoomNotifications(context, target)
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

    LaunchedEffect(authState) {
        if (authState is AuthState.NeedsLogin) {
            activeRoomId = null
            fallbackActiveRoom = null
        }
    }

    fun startVerifiedLiveKitCall(req: PendingCallRequest) {
        callManager.startLocalCallSession(
            callId = req.callId,
            roomId = req.roomId,
            roomTitle = req.roomTitle,
            isVideo = req.isVideo,
            isDirect = req.isDirect,
            isOutgoing = req.isOutgoing,
            sframeEnabled = req.sframeKey.isNotBlank(),
        )
        if (req.isOutgoing) {
            repository.sendCallRing(req.roomId, req.callId, req.isVideo, req.sframeKey)
        }
        scope.launch {
            val lkInfo = repository.fetchLiveKitJoinInfo(req.roomId)
            // Bail out if the user hung up while fetching SFU credentials
            if (callManager.activeCall.value?.callId != req.callId) return@launch
            if (lkInfo != null) {
                callManager.connectToLiveKit(
                    callId = req.callId,
                    livekitUrl = lkInfo.livekitUrl,
                    jwtToken = lkInfo.jwtToken,
                    sframeKey = req.sframeKey,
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
        if (authState !is AuthState.Live) return@LaunchedEffect
        MishmishNotificationManager.cancelCallNotification(context, incoming.callId)
        if (incoming.autoAnswer && incoming.sframeKey.isNotBlank()) {
            requestPermissionsAndConnect(
                PendingCallRequest(
                    callId = incoming.callId,
                    roomId = incoming.roomId,
                    roomTitle = incoming.roomName,
                    isVideo = incoming.isVideo,
                    isDirect = incoming.isDirect,
                    sframeKey = incoming.sframeKey,
                    isOutgoing = false,
                ),
            )
        } else if (incoming.sframeKey.isNotBlank()) {
            callManager.onIncomingCallSignal(
                dev.chat.core.rust.model.IncomingCallSignalUi(
                    callId = incoming.callId,
                    roomId = incoming.roomId,
                    roomName = incoming.roomName,
                    callerId = incoming.callerId,
                    callerName = incoming.callerName,
                    isVideo = incoming.isVideo,
                    sframeKey = incoming.sframeKey,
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
            // Peer already rang this room — join their exact call & shared SFrame key!
            callManager.dismissIncomingCall()
            PendingCallRequest(
                callId = recentIncoming.callId,
                roomId = room.roomId,
                roomTitle = room.displayName,
                isVideo = isVideo || recentIncoming.isVideo,
                isDirect = room.isDirect,
                sframeKey = recentIncoming.sframeKey,
                isOutgoing = false,
            )
        } else {
            PendingCallRequest(
                callId = UUID.randomUUID().toString(),
                roomId = room.roomId,
                roomTitle = room.displayName,
                isVideo = isVideo,
                isDirect = room.isDirect,
                sframeKey = generateSFrameKeyBase64(),
                isOutgoing = true,
            )
        }
        requestPermissionsAndConnect(req)
    }

    Box(modifier = modifier.fillMaxSize()) {
        val currentCall = activeCall
        val ringingCall = incomingCall
        when {
            currentCall != null -> {
                CallOverlayScreen(
                    callState = currentCall,
                    callManager = callManager,
                    onToggleMute = callManager::toggleMute,
                    onToggleSpeaker = callManager::toggleSpeaker,
                    onSelectAudioRoute = callManager::selectAudioRoute,
                    onToggleVideo = ::toggleVideoWithPermission,
                    onSwitchCamera = callManager::switchCamera,
                    onHangUp = {
                        val ended = callManager.endCall()
                        if (ended != null) {
                            repository.sendCallHangup(ended.roomId, ended.callId)
                        }
                    },
                )
            }

            ringingCall != null -> {
                IncomingCallOverlay(
                    incoming = ringingCall,
                    onAccept = {
                        val accepted = callManager.dismissIncomingCall() ?: return@IncomingCallOverlay
                        MishmishNotificationManager.cancelCallNotification(context, accepted.callId)
                        requestPermissionsAndConnect(
                            PendingCallRequest(
                                callId = accepted.callId,
                                roomId = accepted.roomId,
                                roomTitle = accepted.roomTitle,
                                isVideo = accepted.isVideo,
                                isDirect = accepted.isDirect,
                                sframeKey = accepted.sframeKey,
                                isOutgoing = false,
                            ),
                        )
                    },
                    onDecline = {
                        val declined = callManager.dismissIncomingCall()
                        if (declined != null) {
                            MishmishNotificationManager.cancelCallNotification(context, declined.callId)
                            repository.sendCallHangup(declined.roomId, declined.callId)
                        }
                    },
                )
            }

            authState is AuthState.NeedsLogin || authState is AuthState.Authenticating -> {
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
                    onContinueOfflineDemo = repository::enterOfflineDemo,
                )
            }

            else -> {
                BackHandler(enabled = activeRoomId != null) {
                    activeRoomId = null
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isWide = maxWidth >= 600.dp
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
                                    onRoomClick = { selected ->
                                        fallbackActiveRoom = selected
                                        highlightEventId = null
                                        activeRoomId = selected.roomId
                                    },
                                    onSearchHitClick = { selected, eventId ->
                                        fallbackActiveRoom = selected
                                        highlightEventId = eventId
                                        activeRoomId = selected.roomId
                                    },
                                    onJoinActiveCall = { launchOutgoingCall(it, isVideo = false) },
                                    onStartVideoCall = { launchOutgoingCall(it, isVideo = true) },
                                    hasNotificationPermission = notifPermissionGranted,
                                    onConfigureNotifications = ::requestNotificationPermissionOrSync,
                                    onSendTestNotification = ::sendTestNotificationWithPermission,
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
                                    TimelineScreen(
                                        room = resolvedRoom,
                                        repository = repository,
                                        onBack = {
                                            activeRoomId = null
                                            highlightEventId = null
                                        },
                                        onStartVoiceCall = { launchOutgoingCall(resolvedRoom, isVideo = false) },
                                        onStartVideoCall = { launchOutgoingCall(resolvedRoom, isVideo = true) },
                                        showBackButton = false,
                                        initialHighlightEventId = highlightEventId,
                                    )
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
                        @OptIn(ExperimentalSharedTransitionApi::class)
                        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                                AnimatedContent(
                                    targetState = activeRoomId,
                                    transitionSpec = {
                                        if (targetState != null) {
                                            // Fluid zoom-reveal while avatar + name fly smoothly into the header
                                            (fadeIn(tween(260, easing = ChatMotion.EaseOutQuint)) +
                                                scaleIn(
                                                    initialScale = 0.96f,
                                                    animationSpec = tween(320, easing = ChatMotion.EaseOutQuint),
                                                ))
                                                .togetherWith(
                                                    fadeOut(tween(200)) +
                                                        scaleOut(
                                                            targetScale = 0.95f,
                                                            animationSpec = tween(260, easing = ChatMotion.EaseOutQuint),
                                                        ),
                                                )
                                        } else {
                                            (fadeIn(tween(240, easing = ChatMotion.EaseOutQuint)) +
                                                scaleIn(
                                                    initialScale = 0.96f,
                                                    animationSpec = tween(280, easing = ChatMotion.EaseOutQuint),
                                                ))
                                                .togetherWith(
                                                    fadeOut(tween(180)) +
                                                        scaleOut(
                                                            targetScale = 0.96f,
                                                            animationSpec = tween(240, easing = ChatMotion.EaseOutQuint),
                                                        ),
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
                                                onRoomClick = { selected ->
                                                    fallbackActiveRoom = selected
                                                    highlightEventId = null
                                                    activeRoomId = selected.roomId
                                                },
                                                onSearchHitClick = { selected, eventId ->
                                                    fallbackActiveRoom = selected
                                                    highlightEventId = eventId
                                                    activeRoomId = selected.roomId
                                                },
                                                onJoinActiveCall = { launchOutgoingCall(it, isVideo = false) },
                                                onStartVideoCall = { launchOutgoingCall(it, isVideo = true) },
                                                hasNotificationPermission = notifPermissionGranted,
                                                onConfigureNotifications = ::requestNotificationPermissionOrSync,
                                                onSendTestNotification = ::sendTestNotificationWithPermission,
                                            )
                                        } else {
                                            TimelineScreen(
                                                room = compactRoom,
                                                repository = repository,
                                                onBack = {
                                                    activeRoomId = null
                                                    highlightEventId = null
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

        GlassSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = if (activeRoomId == null) FloatingDockHeight + 18.dp else 8.dp),
        )

        val verification = activeVerification
        if (verification != null && authState is AuthState.Live) {
            VerificationDialog(
                state = verification,
                onAccept = { repository.acceptVerification(verification.flowId) },
                onConfirmMatch = { repository.confirmVerificationEmojis(verification.flowId) },
                onMismatch = { repository.mismatchVerificationEmojis(verification.flowId) },
                onCancel = { repository.cancelVerification(verification.flowId) },
                onDismiss = repository::dismissVerification,
            )
        }
    }
}
