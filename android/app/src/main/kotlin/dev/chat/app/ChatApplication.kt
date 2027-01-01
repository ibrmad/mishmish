package dev.chat.app

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.request.crossfade
import dev.chat.app.calls.OngoingCallService
import dev.chat.app.navigation.DirectShareManager
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.app.notifications.NotificationChannels
import dev.chat.app.notifications.UnifiedPushController
import dev.chat.core.rust.media.MatrixMediaFetcher
import dev.chat.core.rust.media.MatrixMediaRequestKeyer
import dev.chat.core.rust.media.RemoteGifPreviewFetcher
import dev.chat.core.rust.media.RemoteGifPreviewKeyer
import dev.chat.core.rust.model.CallHistoryDirection
import dev.chat.core.rust.model.PushNotificationKindUi
import dev.chat.core.rust.model.PushNotificationUi
import dev.chat.core.rust.repo.AuthState
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.core.rust.security.SecureSessionStore
import dev.chat.feature.calls.TelecomCallManager
import dev.chat.feature.timeline.components.clearLottieStickerCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

class ChatApplication : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Application-owned IO scope for push decryption and notification actions. */
    val pushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: ChatRepository
        private set

    lateinit var telecomCallManager: TelecomCallManager
        private set

    @Volatile
    private var ongoingCallServiceStarted = false

    private val startedActivities = AtomicInteger(0)

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    @Volatile
    private var appBackgroundedAtElapsedMs: Long = 0L

    val isAppInForeground: Boolean
        get() = startedActivities.get() > 0

    fun unlockApp() {
        appBackgroundedAtElapsedMs = 0L
        _isAppLocked.value = false
    }

    fun recordAppBackgrounded() {
        if (repository.appLockEnabled.value &&
            repository.authState.value !is AuthState.NeedsLogin &&
            telecomCallManager.activeCall.value == null &&
            telecomCallManager.incomingCall.value == null
        ) {
            appBackgroundedAtElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    fun evaluateBackgroundAppLock() {
        val bgAt = appBackgroundedAtElapsedMs
        if (bgAt <= 0L) return
        appBackgroundedAtElapsedMs = 0L
        val awayMs = SystemClock.elapsedRealtime() - bgAt
        if (awayMs >= APP_LOCK_BACKGROUND_GRACE_MS &&
            repository.appLockEnabled.value &&
            repository.authState.value !is AuthState.NeedsLogin &&
            telecomCallManager.activeCall.value == null &&
            telecomCallManager.incomingCall.value == null
        ) {
            _isAppLocked.value = true
        }
    }

    fun ensureOngoingCallServiceIfActive() {
        if (telecomCallManager.activeCall.value != null && !ongoingCallServiceStarted) {
            ongoingCallServiceStarted = OngoingCallService.start(this)
        }
    }

    fun onOngoingCallServiceStopped() {
        ongoingCallServiceStarted = false
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    startedActivities.incrementAndGet()
                }
                override fun onActivityStopped(activity: Activity) {
                    startedActivities.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
                }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
        // Always start locked in a fresh process when App Lock is enabled (even if savedInstanceState != null)
        _isAppLocked.value = SecureSessionStore.isAppLockEnabledFast(this)
        repository = ChatRepository(this)
        telecomCallManager = TelecomCallManager(this).apply {
            onSystemCallEnded = { roomId, callId ->
                repository.sendCallHangup(roomId, callId)
            }
            onCallFinished = { ended ->
                val duration = ended.connectedSinceMs?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) } ?: 0L
                val direction = when {
                    ended.isOutgoing -> CallHistoryDirection.Outgoing
                    ended.connectedSinceMs != null -> CallHistoryDirection.Incoming
                    else -> CallHistoryDirection.Missed
                }
                repository.recordCallHistory(
                    callId = ended.callId,
                    roomId = ended.roomId,
                    roomName = ended.roomTitle,
                    isVideo = ended.isVideo,
                    direction = direction,
                    durationMs = duration,
                )
            }
            onIncomingCallMissed = { missed ->
                MishmishNotificationManager.cancelCallNotification(this@ChatApplication, missed.callId)
                repository.recordCallHistory(
                    callId = missed.callId,
                    roomId = missed.roomId,
                    roomName = missed.roomTitle,
                    isVideo = missed.isVideo,
                    direction = CallHistoryDirection.Missed,
                    durationMs = 0L,
                )
            }
            onDistributeCallKey = { roomId, callId, participantId, keyIndex, keyGeneration, keyBase64, targetParticipantIds ->
                repository.distributeCallKey(
                    roomId = roomId,
                    callId = callId,
                    participantId = participantId,
                    keyIndex = keyIndex,
                    keyGeneration = keyGeneration,
                    keyBase64 = keyBase64,
                    targetParticipantIds = targetParticipantIds,
                )
            }
        }
        // Subscribe to Olm-encrypted per-participant SFrame keys immediately before Telecom IPC
        // so queued cold-start keys from initial sync are never missed.
        appScope.launch {
            repository.callKeys.collect { keyEvent ->
                telecomCallManager.onRemoteCallKey(keyEvent)
            }
        }
        // Defer NotificationChannel & Telecom Binder IPCs off Main thread so cold start stays fast
        pushScope.launch {
            NotificationChannels.ensureCreated(this@ChatApplication)
            try {
                telecomCallManager.registerAppWithTelecom()
            } catch (_: SecurityException) {
                // Telecom registration may require runtime permissions on some OEM builds
            } catch (_: UnsupportedOperationException) {
                // Emulator images without telecom feature
            }
        }
        // Keep OngoingCallService and MatrixRTC (`m.call.member`) room presence synchronized
        // with the active VoIP call lifecycle, refreshing membership every 40 min for long calls.
        appScope.launch {
            var publishedRoomId: String? = null
            var publishedCallId: String? = null
            var publishedVideo: Boolean? = null
            var membershipRefreshJob: Job? = null

            telecomCallManager.activeCall.collect { active ->
                if (active != null && !ongoingCallServiceStarted) {
                    ongoingCallServiceStarted = OngoingCallService.start(this@ChatApplication)
                } else if (active == null && ongoingCallServiceStarted) {
                    ongoingCallServiceStarted = false
                    OngoingCallService.stop(this@ChatApplication)
                }

                if (active != null) {
                    val roomChanged = publishedRoomId != null && publishedRoomId != active.roomId
                    if (roomChanged) {
                        publishedRoomId?.let { repository.leaveCallMembership(it) }
                    }
                    if (active.roomId != publishedRoomId ||
                        active.callId != publishedCallId ||
                        active.isVideo != publishedVideo
                    ) {
                        publishedRoomId = active.roomId
                        publishedCallId = active.callId
                        publishedVideo = active.isVideo
                        repository.joinCallMembership(active.roomId, active.callId, active.isVideo)
                        membershipRefreshJob?.cancel()
                        val targetRoom = active.roomId
                        val targetCall = active.callId
                        membershipRefreshJob = appScope.launch {
                            while (isActive) {
                                delay(40L * 60L * 1000L)
                                val cur = telecomCallManager.activeCall.value
                                if (cur == null || cur.roomId != targetRoom || cur.callId != targetCall) {
                                    break
                                }
                                repository.joinCallMembership(targetRoom, targetCall, cur.isVideo)
                            }
                        }
                    }
                } else if (publishedRoomId != null) {
                    membershipRefreshJob?.cancel()
                    membershipRefreshJob = null
                    val prevRoom = publishedRoomId
                    publishedRoomId = null
                    publishedCallId = null
                    publishedVideo = null
                    if (prevRoom != null) {
                        repository.leaveCallMembership(prevRoom)
                    }
                }
            }
        }
        // Sync UnifiedPush distributor registration when signed in, and clear notifications/push on sign-out
        appScope.launch {
            var wasLive = false
            repository.authState.collect { state ->
                when (state) {
                    is AuthState.Live -> {
                        wasLive = true
                        UnifiedPushController.syncRegistration(this@ChatApplication, repository)
                    }
                    is AuthState.NeedsLogin -> {
                        if (wasLive) {
                            wasLive = false
                            telecomCallManager.dismissIncomingCall(recordAsMissed = false)
                            telecomCallManager.endCall(recordHistory = false)
                            telecomCallManager.clearCallKeyBuffers()
                            clearLottieStickerCache()
                            MishmishNotificationManager.cancelAll(this@ChatApplication)
                            DirectShareManager.clearAllShortcuts(this@ChatApplication)
                            UnifiedPushController.unregisterOnSignOut(this@ChatApplication)
                        }
                    }
                    else -> Unit
                }
            }
        }
        // Clear process-scoped lock state whenever App Lock is disabled or user signs out
        appScope.launch {
            combine(repository.appLockEnabled, repository.authState) { lockEnabled, auth ->
                lockEnabled && auth !is AuthState.NeedsLogin
            }.collect { shouldAllowLock ->
                if (!shouldAllowLock) {
                    appBackgroundedAtElapsedMs = 0L
                    _isAppLocked.value = false
                }
            }
        }
        // Publish top recent joined rooms as Android Direct Share shortcuts off the main thread
        // and clear/reset signature whenever auth leaves Live (covers sign-out, re-login, and restore failure).
        pushScope.launch {
            var lastSignature: String? = null
            combine(repository.authState, repository.rooms) { auth, roomList ->
                auth to roomList
            }.collect { (auth, roomList) ->
                if (auth !is AuthState.Live) {
                    if (auth is AuthState.NeedsLogin) {
                        lastSignature = null
                        DirectShareManager.clearAllShortcuts(this@ChatApplication)
                    }
                    return@collect
                }
                val top = roomList.asSequence().filter { !it.isInvited }.take(6).toList()
                val sig = "${auth.userId}|" + top.joinToString("|") {
                    "${it.roomId}:${it.displayName}:${it.avatarMxc.orEmpty()}"
                }
                if (sig == lastSignature) return@collect
                lastSignature = sig
                DirectShareManager.syncDirectShareShortcuts(
                    context = this@ChatApplication,
                    rooms = top,
                    resolveAvatarFile = { req -> repository.resolveMediaFile(req) },
                )
            }
        }
        // Post native Android MessagingStyle notifications off the main thread so Keystore token
        // sealing never performs binder IPC or synchronous SharedPreferences commits on UI thread.
        pushScope.launch {
            repository.liveNotifications.collect { notif ->
                if (!repository.pushStatus.value.enabled) return@collect
                MishmishNotificationManager.showNotification(
                    this@ChatApplication,
                    notif,
                    accountUserId = repository.currentUserId(),
                )
            }
        }
        // Route real-time Megolm-encrypted incoming Matrix call signals directly to TelecomCallManager
        appScope.launch {
            repository.callSignals.collect { signal ->
                if (!signal.isRing) {
                    MishmishNotificationManager.cancelCallNotification(this@ChatApplication, signal.callId)
                    telecomCallManager.onIncomingCallSignal(signal, playRingtone = false)
                } else if (isAppInForeground) {
                    // Foreground incoming call overlay owns ringing; check dedupe so a delayed
                    // ring after hangup/decline or background push never double-rings.
                    if (MishmishNotificationManager.markCallHandled(signal.callId)) {
                        telecomCallManager.onIncomingCallSignal(signal, playRingtone = true)
                    }
                } else {
                    val canAlertInBackground = repository.pushStatus.value.enabled &&
                        signal.roomId !in repository.mutedRoomIds.value &&
                        telecomCallManager.activeCall.value == null &&
                        telecomCallManager.incomingCall.value == null &&
                        MishmishNotificationManager.hasNotificationPermission(this@ChatApplication)
                    if (canAlertInBackground) {
                        val posted = MishmishNotificationManager.showNotification(
                            this@ChatApplication,
                            PushNotificationUi(
                                roomId = signal.roomId,
                                eventId = "live_call_${signal.callId}",
                                roomName = signal.roomName,
                                senderId = signal.callerId,
                                senderName = signal.callerName,
                                body = if (signal.isVideo) "Incoming video call" else "Incoming voice call",
                                isDirect = signal.isDirect,
                                kind = if (signal.isVideo) PushNotificationKindUi.VideoCall else PushNotificationKindUi.VoiceCall,
                                callId = signal.callId,
                                timestampMs = System.currentTimeMillis(),
                            ),
                            accountUserId = repository.currentUserId(),
                        )
                        if (posted) {
                            // CHANNEL_CALLS notification plays the ringtone; don't double-ring in TelecomCallManager
                            telecomCallManager.onIncomingCallSignal(signal, playRingtone = false)
                        }
                    } else if (telecomCallManager.activeCall.value == null &&
                        telecomCallManager.incomingCall.value == null &&
                        MishmishNotificationManager.markCallHandled(signal.callId)
                    ) {
                        telecomCallManager.onIncomingCallSignal(signal, playRingtone = false)
                    }
                }
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            // Media and GIF fetchers serve local Rust-managed disk files directly; skip redundant Coil DiskCache
            .diskCache(null)
            .crossfade(140)
            .components {
                // Stable Coil 3 memory-cache keyer + authenticated MSC3916/E2EE Rust media cache fetcher
                add(MatrixMediaRequestKeyer())
                add(MatrixMediaFetcher.Factory { req -> repository.resolveMediaFile(req) })
                // Hardened opt-in remote GIF preview fetcher backed by Rust's HTTPS/rustls client
                add(RemoteGifPreviewKeyer())
                add(RemoteGifPreviewFetcher.Factory { url -> repository.resolveRemoteGifPreviewFile(url) })
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                }
            }
            .build()
    }

    private companion object {
        const val APP_LOCK_BACKGROUND_GRACE_MS = 5_000L
    }
}
