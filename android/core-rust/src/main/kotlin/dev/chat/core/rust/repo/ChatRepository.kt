package dev.chat.core.rust.repo

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import dev.chat.core.rust.demo.seedRooms
import dev.chat.core.rust.demo.seedStickerPacks
import dev.chat.core.rust.demo.seedTimeline
import dev.chat.core.rust.mapper.formatTime
import dev.chat.core.rust.mapper.toUi
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.media.MediaTransferManager
import dev.chat.core.rust.media.VideoThumbnailStore
import dev.chat.core.rust.model.ActiveVerificationUi
import dev.chat.core.rust.model.DirectoryUserUi
import dev.chat.core.rust.model.FolderId
import dev.chat.core.rust.model.FolderTabUi
import dev.chat.core.rust.model.HomeserverProbeUi
import dev.chat.core.rust.model.IncomingCallKeyUi
import dev.chat.core.rust.model.IncomingCallSignalUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.MessageSearchHitUi
import dev.chat.core.rust.model.PushNotificationKindUi
import dev.chat.core.rust.model.PushNotificationUi
import dev.chat.core.rust.model.PushStatusUi
import dev.chat.core.rust.model.ReactionUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomDetailsUi
import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SendStateUi
import dev.chat.core.rust.model.SpanKindUi
import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerShape
import dev.chat.core.rust.model.StickerUi
import dev.chat.core.rust.model.StyledSpanUi
import dev.chat.core.rust.model.SyncStatusUi
import dev.chat.core.rust.model.ThemeMode
import dev.chat.core.rust.model.TimelineRowUi
import dev.chat.core.rust.model.VerificationEmojiUi
import dev.chat.core.rust.model.VerificationStageUi
import dev.chat.core.rust.security.SecureSessionStore
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.chat_ffi.FfiCallKeyEvent
import uniffi.chat_ffi.FfiCallKeyListener
import uniffi.chat_ffi.FfiCallSignalEvent
import uniffi.chat_ffi.FfiCallSignalKind
import uniffi.chat_ffi.FfiCallSignalListener
import uniffi.chat_ffi.FfiLiveKitJoinInfo
import uniffi.chat_ffi.FfiMatrixSession
import uniffi.chat_ffi.FfiNotificationListener
import uniffi.chat_ffi.FfiPushNotification
import uniffi.chat_ffi.FfiPushNotificationKind
import uniffi.chat_ffi.FfiRoomListListener
import uniffi.chat_ffi.FfiRoomSummary
import uniffi.chat_ffi.FfiSubscription
import uniffi.chat_ffi.FfiSyncState
import uniffi.chat_ffi.FfiSyncStateListener
import uniffi.chat_ffi.FfiTimelineListener
import uniffi.chat_ffi.FfiTimelineRow
import uniffi.chat_ffi.FfiTypingListener
import uniffi.chat_ffi.FfiVerificationListener
import uniffi.chat_ffi.FfiVerificationStage
import uniffi.chat_ffi.FfiVerificationUpdate
import uniffi.chat_ffi.ffiDiscoverHomeserver
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed interface AuthState {
    data object NeedsLogin : AuthState
    data object Authenticating : AuthState
    data class Live(val userId: String) : AuthState
    data object OfflineDemo : AuthState
}

/**
 * Event-driven reactive repository bridging Jetpack Compose UI and the compiled Rust `chat-ffi`
 * Matrix 2.0 engine (`SyncService` + `RoomListService` + `EncryptionSyncService` + `RoomSendQueue`).
 *
 * Zero polling: both room list and active room timelines are pushed directly from Rust via
 * UniFFI foreign callback listeners (`FfiRoomListListener` / `FfiTimelineListener`).
 */
class ChatRepository(context: Context? = null) {

    private val appContext = context?.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Lazy so Android Keystore + EncryptedSharedPreferences never block cold-start Main thread
    private val secureStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext?.let { SecureSessionStore(it) }
    }
    private val mediaTransferManager = MediaTransferManager()
    private val videoThumbnailStore = VideoThumbnailStore(cacheRootProvider = { appContext?.cacheDir })

    @Volatile
    private var liveSession: FfiMatrixSession? = null

    @Volatile
    private var roomListSubscription: FfiSubscription? = null

    @Volatile
    private var syncStateSubscription: FfiSubscription? = null

    @Volatile
    private var callSignalSubscription: FfiSubscription? = null

    @Volatile
    private var callKeySubscription: FfiSubscription? = null

    @Volatile
    private var typingSubscription: FfiSubscription? = null

    @Volatile
    private var notificationSubscription: FfiSubscription? = null

    @Volatile
    private var verificationSubscription: FfiSubscription? = null

    private val timelineSubscriptions = ConcurrentHashMap<String, FfiSubscription>()
    private val roomObserveJobs = ConcurrentHashMap<String, Job>()
    private val paginatingRooms = ConcurrentHashMap.newKeySet<String>()
    private val reachedStartRooms = ConcurrentHashMap.newKeySet<String>()
    private val dismissedVerificationFlowIds = ConcurrentHashMap.newKeySet<String>()

    private val _authState = MutableStateFlow<AuthState>(AuthState.NeedsLogin)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _syncStatus = MutableStateFlow<SyncStatusUi>(SyncStatusUi.Idle)
    val syncStatus: StateFlow<SyncStatusUi> = _syncStatus.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private val _callSignals = MutableSharedFlow<IncomingCallSignalUi>(extraBufferCapacity = 16)
    val callSignals: SharedFlow<IncomingCallSignalUi> = _callSignals.asSharedFlow()

    private val _callKeys = MutableSharedFlow<IncomingCallKeyUi>(extraBufferCapacity = 64)
    val callKeys: SharedFlow<IncomingCallKeyUi> = _callKeys.asSharedFlow()

    private val _liveNotifications = MutableSharedFlow<PushNotificationUi>(extraBufferCapacity = 32)
    val liveNotifications: SharedFlow<PushNotificationUi> = _liveNotifications.asSharedFlow()

    private val _folders = MutableStateFlow<ImmutableList<FolderTabUi>>(
        persistentListOf(
            FolderTabUi(FolderId.All, "All", unreadCount = 0),
            FolderTabUi(FolderId.Direct, "Direct", unreadCount = 0),
            FolderTabUi(FolderId.Groups, "Groups", unreadCount = 0),
            FolderTabUi(FolderId.Unread, "Unread", unreadCount = 0),
        ),
    )
    val folders: StateFlow<ImmutableList<FolderTabUi>> = _folders.asStateFlow()

    private val _rooms = MutableStateFlow<ImmutableList<RoomSummaryUi>>(persistentListOf())
    val rooms: StateFlow<ImmutableList<RoomSummaryUi>> = _rooms.asStateFlow()

    private val _stickerPacks = MutableStateFlow<ImmutableList<StickerPackUi>>(seedStickerPacks())
    val stickerPacks: StateFlow<ImmutableList<StickerPackUi>> = _stickerPacks.asStateFlow()

    private val _typingByRoom = MutableStateFlow<Map<String, ImmutableList<String>>>(emptyMap())
    val typingByRoom: StateFlow<Map<String, ImmutableList<String>>> = _typingByRoom.asStateFlow()

    private val _mutedRoomIds = MutableStateFlow<Set<String>>(emptySet())
    val mutedRoomIds: StateFlow<Set<String>> = _mutedRoomIds.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.System)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _pushStatus = MutableStateFlow(PushStatusUi())
    val pushStatus: StateFlow<PushStatusUi> = _pushStatus.asStateFlow()

    private val _deviceVerificationState = MutableStateFlow("Unknown")
    val deviceVerificationState: StateFlow<String> = _deviceVerificationState.asStateFlow()

    private val _activeVerification = MutableStateFlow<ActiveVerificationUi?>(null)
    val activeVerification: StateFlow<ActiveVerificationUi?> = _activeVerification.asStateFlow()

    @Volatile
    private var activeVisibleRoomId: String? = null

    @Volatile
    private var pendingPushEndpoint: String? = null

    @Volatile
    private var pendingSignOutJob: Job? = null

    private val signOutGeneration = AtomicLong(0L)

    private val sessionRestoreLock = kotlinx.coroutines.sync.Mutex()
    private val pushRegistrationLock = kotlinx.coroutines.sync.Mutex()

    private val timelines = ConcurrentHashMap<String, MutableStateFlow<ImmutableList<TimelineRowUi>>>()

    init {
        tryRestoreSavedSession()
    }

    private fun tryRestoreSavedSession() {
        if (appContext == null) return
        scope.launch {
            restoreSavedSessionLocked(clearOnUnrecoverableError = true)
        }
    }

    private fun isUnrecoverableSessionError(error: Throwable): Boolean {
        val msg = error.message.orEmpty().lowercase(Locale.US)
        return msg.contains("invalid saved session") ||
            msg.contains("m_unknown_token") ||
            msg.contains("unknown access token") ||
            msg.contains("authentication failed")
    }

    private suspend fun restoreSavedSessionLocked(clearOnUnrecoverableError: Boolean): Boolean {
        val startGen = signOutGeneration.get()
        pendingSignOutJob?.join()
        if (signOutGeneration.get() != startGen) return false
        return sessionRestoreLock.withLock {
            if (signOutGeneration.get() != startGen) return@withLock false
            val store = secureStore ?: return@withLock false
            store.loadThemeMode()?.let { saved ->
                ThemeMode.entries.find { it.name == saved }?.let { _themeMode.value = it }
            }
            _mutedRoomIds.value = store.loadMutedRoomIds()
            val pushEnabled = store.loadPushEnabled()
            _pushStatus.update { it.copy(enabled = pushEnabled) }
            if (liveSession != null) return@withLock true
            val savedJson = store.loadSessionJson() ?: return@withLock false
            if (_authState.value is AuthState.NeedsLogin) {
                _authState.value = AuthState.Authenticating
            }
            return@withLock try {
                val session = withContext(Dispatchers.IO) {
                    FfiMatrixSession.restoreSession(
                        persistedJson = savedJson,
                        dataDir = store.dataDir.absolutePath,
                        passphrase = store.getOrCreateDbPassphrase(),
                    )
                }
                if (signOutGeneration.get() != startGen) {
                    ignoreNonCancellation { session.stopBackgroundSync() }
                    try {
                        session.close()
                    } catch (_: Exception) {
                        // Best-effort FFI resource release
                    }
                    return@withLock false
                }
                activateLiveSession(session)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Session restore failed: ${e.message}")
                if (clearOnUnrecoverableError &&
                    signOutGeneration.get() == startGen &&
                    isUnrecoverableSessionError(e)
                ) {
                    // Wipe invalid/revoked session + local store so a different login cannot inherit old state
                    store.clearAllData()
                    _mutedRoomIds.value = emptySet()
                }
                if (_authState.value is AuthState.Authenticating) {
                    _authState.value = AuthState.NeedsLogin
                }
                false
            }
        }
    }

    fun loginWithPassword(homeserverUrl: String, username: String, password: String) {
        if (appContext == null) {
            enterOfflineDemo()
            return
        }
        _authError.value = null
        _authState.value = AuthState.Authenticating
        scope.launch {
            pendingSignOutJob?.join()
            sessionRestoreLock.withLock {
                val store = secureStore ?: run {
                    enterOfflineDemo()
                    return@withLock
                }
                try {
                    val session = FfiMatrixSession.loginPassword(
                        homeserverUrl = homeserverUrl,
                        username = username,
                        password = password,
                        dataDir = store.dataDir.absolutePath,
                        passphrase = store.getOrCreateDbPassphrase(),
                    )
                    store.saveSessionJson(session.exportSessionJson())
                    activateLiveSession(session)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _authError.value = e.message ?: "Login failed"
                    _authState.value = AuthState.NeedsLogin
                }
            }
        }
    }

    fun registerWithToken(
        homeserverUrl: String,
        username: String,
        password: String,
        inviteCode: String,
    ) {
        if (appContext == null) {
            enterOfflineDemo()
            return
        }
        _authError.value = null
        _authState.value = AuthState.Authenticating
        scope.launch {
            pendingSignOutJob?.join()
            sessionRestoreLock.withLock {
                val store = secureStore ?: run {
                    enterOfflineDemo()
                    return@withLock
                }
                try {
                    val session = FfiMatrixSession.registerWithToken(
                        homeserverUrl = homeserverUrl,
                        username = username,
                        password = password,
                        inviteToken = inviteCode,
                        dataDir = store.dataDir.absolutePath,
                        passphrase = store.getOrCreateDbPassphrase(),
                    )
                    store.saveSessionJson(session.exportSessionJson())
                    activateLiveSession(session)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val clean = e.message.orEmpty()
                        .removePrefix("reason=")
                        .removePrefix("authentication failed: ")
                        .trim()
                    _authError.value = clean.ifBlank { "Account creation failed" }
                    _authState.value = AuthState.NeedsLogin
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        scope.launch { secureStore?.saveThemeMode(mode.name) }
    }

    fun setVisibleRoomId(roomId: String?) {
        activeVisibleRoomId = roomId
    }

    fun isPushEnabled(): Boolean = secureStore?.loadPushEnabled() ?: true

    fun setPushEnabled(enabled: Boolean) {
        _pushStatus.update { it.copy(enabled = enabled) }
        scope.launch { secureStore?.savePushEnabled(enabled) }
    }

    fun updatePushStatus(
        enabled: Boolean = _pushStatus.value.enabled,
        registered: Boolean = _pushStatus.value.registered,
        distributorName: String? = _pushStatus.value.distributorName,
        statusDetail: String = _pushStatus.value.statusDetail,
    ) {
        _pushStatus.value = PushStatusUi(
            enabled = enabled,
            registered = registered,
            distributorName = distributorName,
            statusDetail = statusDetail,
        )
    }

    /**
     * Ensures the saved encrypted Matrix session and muted-room list are restored in memory
     * before a background UnifiedPush wake-up or notification quick-reply executes.
     */
    suspend fun ensureSessionRestoredForBackground(): Boolean =
        restoreSavedSessionLocked(clearOnUnrecoverableError = false)

    suspend fun registerUnifiedPushEndpoint(endpointUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanEndpoint = endpointUrl.trim()
        if (cleanEndpoint.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty push endpoint"))
        }
        pendingPushEndpoint = cleanEndpoint
        pushRegistrationLock.withLock {
            if (!isPushEnabled()) {
                return@withLock Result.failure(IllegalStateException("Push disabled"))
            }
            val session = liveSession ?: run {
                if (!ensureSessionRestoredForBackground()) {
                    return@withLock Result.failure(IllegalStateException("Not signed in"))
                }
                liveSession ?: return@withLock Result.failure(IllegalStateException("Not signed in"))
            }
            // Skip stale callback if a newer endpoint already arrived while awaiting the lock
            if (pendingPushEndpoint != cleanEndpoint) {
                return@withLock Result.failure(IllegalStateException("Superseded push endpoint"))
            }
            val previousEndpoint = secureStore?.loadPushEndpoint()
            try {
                val deviceLabel = Build.MODEL?.takeIf { it.isNotBlank() }?.let { "Mishmish ($it)" }
                    ?: "Mishmish Android"
                val gatewayUrl = session.registerHttpPusher(
                    pushKey = cleanEndpoint,
                    appId = PUSH_APP_ID,
                    endpointUrl = cleanEndpoint,
                    deviceDisplayName = deviceLabel,
                )
                // Guard against sign-out or endpoint rotation completing while network call was in flight
                if (liveSession !== session || pendingPushEndpoint != cleanEndpoint || !isPushEnabled()) {
                    return@withLock Result.failure(IllegalStateException("Session or push state changed"))
                }
                Log.d(TAG, "Registered HTTP pusher via gateway=${Uri.parse(gatewayUrl).host}")
                secureStore?.savePushEndpoint(cleanEndpoint, gatewayUrl)
                if (!previousEndpoint.isNullOrBlank() && previousEndpoint != cleanEndpoint) {
                    try {
                        withTimeoutOrNull(3_000L) {
                            session.unregisterHttpPusher(previousEndpoint, PUSH_APP_ID)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to remove previous pusher on endpoint rotation: ${e.message}")
                    }
                }
                _pushStatus.update {
                    it.copy(
                        enabled = true,
                        registered = true,
                        statusDetail = it.distributorName?.let { name -> "Active via $name" } ?: "Active",
                    )
                }
                Result.success(gatewayUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "registerHttpPusher failed: ${e.message}")
                if (liveSession === session) {
                    _pushStatus.update {
                        it.copy(registered = false, statusDetail = "Couldn't register push")
                    }
                }
                Result.failure(e)
            }
        }
    }

    suspend fun unregisterUnifiedPush() = withContext(Dispatchers.IO) {
        pushRegistrationLock.withLock {
            val endpoint = secureStore?.loadPushEndpoint() ?: pendingPushEndpoint
            pendingPushEndpoint = null
            val session = liveSession
            if (!endpoint.isNullOrBlank() && session != null) {
                try {
                    withTimeoutOrNull(3_000L) {
                        session.unregisterHttpPusher(endpoint, PUSH_APP_ID)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "unregisterHttpPusher failed: ${e.message}")
                }
            }
            secureStore?.clearPushEndpoint()
            _pushStatus.update {
                it.copy(registered = false, statusDetail = if (it.enabled) "Not registered" else "Off")
            }
        }
    }

    suspend fun resolvePushNotification(roomId: String, eventId: String): PushNotificationUi? =
        withContext(Dispatchers.IO) {
            if (activeVisibleRoomId == roomId) return@withContext null
            if (!ensureSessionRestoredForBackground()) return@withContext null
            if (!isPushEnabled()) return@withContext null
            // Check muted rooms after session restore so cold wake-ups have loaded _mutedRoomIds
            if (roomId in _mutedRoomIds.value) return@withContext null
            val session = liveSession ?: return@withContext null
            try {
                val resolved = session.resolvePushNotification(roomId, eventId) ?: return@withContext null
                resolved.toUi()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "resolvePushNotification failed: ${e.message}")
                null
            }
        }

    /**
     * Nudges the MSC4186 Sliding Sync service on a bare WebPush wake-up ping without invoking
     * legacy `/v3/sync` (which would contend with `EncryptionSyncService` to-device delivery).
     */
    suspend fun wakeSyncForBackground() = withContext(Dispatchers.IO) {
        if (!ensureSessionRestoredForBackground()) return@withContext
        if (!isPushEnabled()) return@withContext
        val session = liveSession ?: return@withContext
        try {
            session.startBackgroundSync()
            kotlinx.coroutines.delay(2_500L)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "wakeSyncForBackground failed: ${e.message}")
        }
    }

    private fun FfiVerificationUpdate.toUi(): ActiveVerificationUi = ActiveVerificationUi(
        flowId = flowId,
        otherUserId = otherUserId,
        otherDisplayName = otherDisplayName,
        isSelfVerification = isSelfVerification,
        isIncoming = isIncoming,
        stage = when (stage) {
            FfiVerificationStage.REQUESTED -> VerificationStageUi.Requested
            FfiVerificationStage.WAITING_FOR_OTHER -> VerificationStageUi.WaitingForOther
            FfiVerificationStage.READY -> VerificationStageUi.Ready
            FfiVerificationStage.SHOWING_EMOJIS -> VerificationStageUi.ShowingEmojis
            FfiVerificationStage.CONFIRMED -> VerificationStageUi.Confirmed
            FfiVerificationStage.DONE -> VerificationStageUi.Done
            FfiVerificationStage.CANCELLED -> VerificationStageUi.Cancelled
        },
        emojis = emojis.map { VerificationEmojiUi(it.symbol, it.description) }.toImmutableList(),
        decimals = decimals.map { it.toInt() }.toImmutableList(),
        cancelReason = cancelReason,
    )

    private fun FfiPushNotification.toUi(): PushNotificationUi = PushNotificationUi(
        roomId = roomId,
        eventId = eventId,
        roomName = roomName,
        senderId = senderId,
        senderName = senderName,
        body = body,
        isDirect = isDirect,
        kind = when (kind) {
            FfiPushNotificationKind.MESSAGE -> PushNotificationKindUi.Message
            FfiPushNotificationKind.INVITE -> PushNotificationKindUi.Invite
            FfiPushNotificationKind.VOICE_CALL -> PushNotificationKindUi.VoiceCall
            FfiPushNotificationKind.VIDEO_CALL -> PushNotificationKindUi.VideoCall
            FfiPushNotificationKind.CALL_HANGUP -> PushNotificationKindUi.CallHangup
        },
        callId = callId,
        timestampMs = timestampMs,
    )

    fun currentUserId(): String? =
        (_authState.value as? AuthState.Live)?.userId ?: liveSession?.userId()

    suspend fun sendCallHangupFromNotification(
        roomId: String,
        callId: String,
        expectedUserId: String? = null,
    ) =
        withContext(Dispatchers.IO) {
            if (!ensureSessionRestoredForBackground()) return@withContext
            val session = liveSession ?: return@withContext
            if (!expectedUserId.isNullOrBlank() && session.userId() != expectedUserId) {
                Log.w(TAG, "Ignoring notification hangup for non-active account")
                return@withContext
            }
            try {
                session.sendCallHangup(roomId, callId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "sendCallHangupFromNotification failed: ${e.message}")
            }
        }

    suspend fun sendQuickReply(
        roomId: String,
        body: String,
        expectedUserId: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Empty reply"))
        if (!ensureSessionRestoredForBackground()) {
            return@withContext Result.failure(IllegalStateException("Not signed in"))
        }
        val session = liveSession ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        if (!expectedUserId.isNullOrBlank() && session.userId() != expectedUserId) {
            return@withContext Result.failure(IllegalStateException("Notification belongs to a different account"))
        }
        try {
            session.sendText(roomId, trimmed, null)
            session.markRoomRead(roomId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun markRoomReadFromNotification(
        roomId: String,
        expectedUserId: String? = null,
    ) = withContext(Dispatchers.IO) {
        if (!ensureSessionRestoredForBackground()) return@withContext
        val session = liveSession ?: return@withContext
        if (!expectedUserId.isNullOrBlank() && session.userId() != expectedUserId) {
            Log.w(TAG, "Ignoring mark-read action for non-active account")
            return@withContext
        }
        try {
            session.markRoomRead(roomId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "markRoomReadFromNotification failed: ${e.message}")
        }
    }

    suspend fun discoverHomeserver(rawServer: String): Result<HomeserverProbeUi> =
        withContext(Dispatchers.IO) {
            try {
                val info = ffiDiscoverHomeserver(rawServer.trim())
                Result.success(
                    HomeserverProbeUi(
                        normalizedUrl = info.homeserverUrl,
                        supportsSlidingSync = info.supportsSlidingSync,
                        hasRtcSupport = !info.rtcLivekitServiceUrl.isNullOrBlank(),
                        oidcIssuer = info.oidcIssuer,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun getE2eeRecoveryState(): String =
        liveSession?.e2eeRecoveryState() ?: "Unavailable"

    fun refreshDeviceVerificationState() {
        _deviceVerificationState.value = liveSession?.deviceVerificationState() ?: "Unknown"
    }

    fun startSelfVerification() {
        val current = _activeVerification.value
        if (current != null &&
            current.stage != VerificationStageUi.Done &&
            current.stage != VerificationStageUi.Cancelled
        ) {
            return
        }
        launchWithSession(noticeOnError = "Couldn't start device verification", logOp = "startSelfVerification") { session ->
            session.requestSelfVerification()
        }
    }

    fun startUserVerification(userId: String) {
        val clean = userId.trim()
        if (!clean.startsWith("@") || !clean.contains(":")) return
        val current = _activeVerification.value
        if (current != null &&
            current.stage != VerificationStageUi.Done &&
            current.stage != VerificationStageUi.Cancelled
        ) {
            return
        }
        launchWithSession(noticeOnError = "Couldn't start verification", logOp = "startUserVerification") { session ->
            session.requestUserVerification(clean)
        }
    }

    fun acceptVerification(flowId: String) {
        launchWithSession(noticeOnError = "Couldn't accept verification", logOp = "acceptVerification") { session ->
            session.acceptVerification(flowId)
        }
    }

    fun confirmVerificationEmojis(flowId: String) {
        launchWithSession(noticeOnError = "Couldn't confirm verification", logOp = "confirmVerificationEmojis") { session ->
            session.confirmVerificationEmojis(flowId)
        }
    }

    fun mismatchVerificationEmojis(flowId: String) {
        launchWithSession(logOp = "mismatchVerificationEmojis") { session ->
            session.mismatchVerificationEmojis(flowId)
        }
    }

    fun cancelVerification(flowId: String) {
        dismissedVerificationFlowIds.add(flowId)
        if (_activeVerification.value?.flowId == flowId) {
            _activeVerification.value = null
        }
        launchWithSession(logOp = "cancelVerification") { session ->
            session.cancelVerification(flowId)
        }
    }

    fun dismissVerification() {
        _activeVerification.value?.flowId?.let { dismissedVerificationFlowIds.add(it) }
        _activeVerification.value = null
    }

    suspend fun loadSavedRecoveryKey(): String? = withContext(Dispatchers.IO) {
        secureStore?.loadRecoveryKey()
    }

    suspend fun enableE2eeRecovery(): Result<String> = withContext(Dispatchers.IO) {
        val session = liveSession ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        try {
            val key = session.enableE2eeRecovery()
            secureStore?.saveRecoveryKey(key)
            _deviceVerificationState.value = session.deviceVerificationState()
            Result.success(key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun recoverE2ee(recoveryKey: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = liveSession ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val cleanKey = recoveryKey.trim()
        if (cleanKey.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Enter a recovery key"))
        try {
            session.recoverE2ee(cleanKey)
            secureStore?.saveRecoveryKey(cleanKey)
            _deviceVerificationState.value = session.deviceVerificationState()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun computeMediaCacheBytes(): Long = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext 0L
        val dirs = listOf(
            File(ctx.filesDir, "matrix_core/media_cache"),
            File(ctx.cacheDir, "video_thumbs"),
            File(ctx.cacheDir, "coil_image_cache"),
            File(ctx.cacheDir, "rendered_stickers"),
            File(ctx.cacheDir, "outgoing_media"),
            File(ctx.cacheDir, "custom_stickers"),
            File(ctx.cacheDir, "voice_notes"),
            File(ctx.cacheDir, "voice_recordings"),
        )
        dirs.sumOf { dir ->
            if (!dir.exists()) 0L
            else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }

    suspend fun clearMediaCache(): Long = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext 0L
        val dirs = listOf(
            File(ctx.filesDir, "matrix_core/media_cache"),
            File(ctx.cacheDir, "video_thumbs"),
            File(ctx.cacheDir, "coil_image_cache"),
            File(ctx.cacheDir, "rendered_stickers"),
            File(ctx.cacheDir, "outgoing_media"),
            File(ctx.cacheDir, "custom_stickers"),
            File(ctx.cacheDir, "voice_notes"),
            File(ctx.cacheDir, "voice_recordings"),
        )
        dirs.forEach { dir ->
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.deleteRecursively() }
            }
        }
        _notices.tryEmit("Media cache cleared")
        computeMediaCacheBytes()
    }

    fun emitNoticeMessage(message: String) {
        _notices.tryEmit(message)
    }

    fun enterOfflineDemo() {
        _authError.value = null
        _rooms.value = seedRooms()
        recomputeFolders(_rooms.value)
        _authState.value = AuthState.OfflineDemo
    }

    fun signOut() {
        // Advance generation and publish pendingSignOutJob BEFORE mutating liveSession/_authState
        // so concurrent background restores cannot race between state reset and teardown lock.
        signOutGeneration.incrementAndGet()
        roomListSubscription?.cancel()
        roomListSubscription = null
        syncStateSubscription?.cancel()
        syncStateSubscription = null
        callSignalSubscription?.cancel()
        callSignalSubscription = null
        callKeySubscription?.cancel()
        callKeySubscription = null
        typingSubscription?.cancel()
        typingSubscription = null
        notificationSubscription?.cancel()
        notificationSubscription = null
        verificationSubscription?.cancel()
        verificationSubscription = null
        dismissedVerificationFlowIds.clear()
        _activeVerification.value = null
        _deviceVerificationState.value = "Unknown"
        roomObserveJobs.values.forEach { it.cancel() }
        roomObserveJobs.clear()
        timelineSubscriptions.values.forEach { it.cancel() }
        timelineSubscriptions.clear()
        paginatingRooms.clear()
        reachedStartRooms.clear()

        val sessionToStop = liveSession
        val inMemoryPushEndpoint = pendingPushEndpoint
        val signOutJob = scope.launch(start = CoroutineStart.LAZY) {
            sessionRestoreLock.withLock {
                val store = secureStore
                val pushEndpointToRemove = store?.loadPushEndpoint() ?: inMemoryPushEndpoint
                // Wipe stored session immediately on IO before network teardown
                store?.clearSession()
                try {
                    if (!pushEndpointToRemove.isNullOrBlank()) {
                        withTimeoutOrNull(3_000L) {
                            sessionToStop?.unregisterHttpPusher(pushEndpointToRemove, PUSH_APP_ID)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "unregisterHttpPusher during signOut failed: ${e.message}")
                }
                try {
                    withTimeoutOrNull(3_000L) {
                        sessionToStop?.stopBackgroundSync()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "stopBackgroundSync during signOut failed: ${e.message}")
                } finally {
                    try {
                        sessionToStop?.close()
                    } catch (_: Exception) {
                        // Best-effort FFI resource release
                    }
                    // Always wipe all persisted account data before any subsequent login/register can run
                    // (loginWithPassword/registerWithToken/restore join pendingSignOutJob first).
                    store?.clearAllData()
                }
            }
        }
        pendingSignOutJob = signOutJob

        pendingPushEndpoint = null
        liveSession = null
        _rooms.value = persistentListOf()
        _typingByRoom.value = emptyMap()
        _mutedRoomIds.value = emptySet()
        _stickerPacks.value = seedStickerPacks()
        _pushStatus.update { it.copy(registered = false, statusDetail = "Signed out") }
        recomputeFolders(emptyList())
        timelines.clear()
        _syncStatus.value = SyncStatusUi.Idle
        _authError.value = null
        _authState.value = AuthState.NeedsLogin
        signOutJob.start()
    }

    private fun activateLiveSession(session: FfiMatrixSession) {
        liveSession = session
        dismissedVerificationFlowIds.clear()
        _activeVerification.value = null
        _deviceVerificationState.value = session.deviceVerificationState()

        // Subscribe verification and to-device SFrame call key handlers BEFORE starting background
        // sync so queued Olm to-device events from the first sync are never missed.
        callKeySubscription?.cancel()
        callKeySubscription = session.subscribeCallKeys(
            object : FfiCallKeyListener {
                override fun onCallKey(event: FfiCallKeyEvent) {
                    if (liveSession !== session) return
                    _callKeys.tryEmit(
                        IncomingCallKeyUi(
                            roomId = event.roomId,
                            callId = event.callId,
                            senderId = event.senderId,
                            participantId = event.participantId,
                            keyIndex = event.keyIndex.toInt(),
                            keyGeneration = event.keyGeneration.toLong(),
                            keyBase64 = event.keyBase64,
                        ),
                    )
                }
            },
        )

        verificationSubscription?.cancel()
        verificationSubscription = session.subscribeVerificationUpdates(
            object : FfiVerificationListener {
                override fun onVerificationUpdate(update: FfiVerificationUpdate) {
                    if (liveSession !== session) return
                    if (update.flowId in dismissedVerificationFlowIds) return
                    val mapped = update.toUi()
                    val current = _activeVerification.value
                    val isCurrentActive = current != null &&
                        current.stage != VerificationStageUi.Done &&
                        current.stage != VerificationStageUi.Cancelled
                    // Never let an unrelated/stale flow clobber an active emoji check
                    if (isCurrentActive && current.flowId != mapped.flowId) return
                    // Never pop up a dead terminal dialog if no dialog was open for this flow
                    if (current == null &&
                        (mapped.stage == VerificationStageUi.Done || mapped.stage == VerificationStageUi.Cancelled)
                    ) {
                        return
                    }
                    _activeVerification.value = mapped
                    if (mapped.stage == VerificationStageUi.Done) {
                        _deviceVerificationState.value = session.deviceVerificationState()
                    }
                }

                override fun onDeviceVerificationStateChanged(state: String) {
                    if (liveSession !== session) return
                    _deviceVerificationState.value = state
                }
            },
        )

        session.startBackgroundSync()
        val pendingEndpoint = pendingPushEndpoint
        if (!pendingEndpoint.isNullOrBlank()) {
            scope.launch { registerUnifiedPushEndpoint(pendingEndpoint) }
        }

        syncStateSubscription?.cancel()
        syncStateSubscription = session.subscribeSyncState(
            object : FfiSyncStateListener {
                override fun onSyncStateChanged(state: FfiSyncState) {
                    Log.d(TAG, "SyncService state -> $state")
                    _syncStatus.value = when (state) {
                        FfiSyncState.Idle -> SyncStatusUi.Idle
                        FfiSyncState.Running -> SyncStatusUi.Connected
                        FfiSyncState.Offline, FfiSyncState.Terminated -> SyncStatusUi.Offline
                        is FfiSyncState.Error -> SyncStatusUi.Error(state.reason)
                    }
                }
            },
        )

        roomListSubscription?.cancel()
        roomListSubscription = session.subscribeRoomList(
            object : FfiRoomListListener {
                override fun onRoomsUpdated(rooms: List<FfiRoomSummary>) {
                    val muted = _mutedRoomIds.value
                    val mapped = rooms.map {
                        val ui = it.toUi()
                        if (ui.roomId in muted) ui.copy(isMuted = true) else ui
                    }.toImmutableList()
                    _rooms.value = mapped
                    recomputeFolders(mapped)
                }
            },
        )

        typingSubscription?.cancel()
        typingSubscription = session.subscribeTyping(
            object : FfiTypingListener {
                override fun onTypingChanged(roomId: String, typingNames: List<String>) {
                    _typingByRoom.update { current ->
                        if (typingNames.isEmpty()) {
                            current - roomId
                        } else {
                            current + (roomId to typingNames.toImmutableList())
                        }
                    }
                }
            },
        )

        callSignalSubscription?.cancel()
        callSignalSubscription = session.subscribeCallSignals(
            object : FfiCallSignalListener {
                override fun onCallSignal(event: FfiCallSignalEvent) {
                    Log.d("ChatCall", "Incoming Matrix call signal: ${event.kind} from ${event.callerName} in ${event.roomName}")
                    _callSignals.tryEmit(
                        IncomingCallSignalUi(
                            callId = event.callId,
                            roomId = event.roomId,
                            roomName = event.roomName,
                            callerId = event.callerId,
                            callerName = event.callerName,
                            isVideo = event.isVideo,
                            isRing = event.kind == FfiCallSignalKind.RING,
                            isDirect = event.isDirect,
                        ),
                    )
                }
            },
        )

        notificationSubscription?.cancel()
        notificationSubscription = session.subscribeNotifications(
            object : FfiNotificationListener {
                override fun onNotification(notification: FfiPushNotification) {
                    if (liveSession !== session) return
                    if (activeVisibleRoomId == notification.roomId) return
                    if (notification.roomId in _mutedRoomIds.value) return
                    _liveNotifications.tryEmit(notification.toUi())
                }
            },
        )

        scope.launch { loadCustomStickerPacks(session) }
        _authState.value = AuthState.Live(session.userId() ?: "@user")
    }

    private fun recomputeFolders(rooms: List<RoomSummaryUi>) {
        fun countUnread(predicate: (RoomSummaryUi) -> Boolean): Int =
            rooms.count { !it.isMuted && (it.unreadCount > 0 || it.highlightCount > 0) && predicate(it) }

        _folders.value = persistentListOf(
            FolderTabUi(FolderId.All, "All", countUnread { true }),
            FolderTabUi(FolderId.Direct, "Direct", countUnread { it.isDirect }),
            FolderTabUi(FolderId.Groups, "Groups", countUnread { !it.isDirect }),
            FolderTabUi(FolderId.Unread, "Unread", countUnread { true }),
        )
    }

    fun roomsForFolder(folder: FolderId, query: String): ImmutableList<RoomSummaryUi> {
        val q = query.trim().lowercase()
        return _rooms.value
            .asSequence()
            .filter { room ->
                when (folder) {
                    FolderId.All -> true
                    FolderId.Direct -> room.isDirect
                    FolderId.Groups -> !room.isDirect
                    FolderId.Unread -> room.unreadCount > 0 || room.highlightCount > 0
                    is FolderId.Space, is FolderId.Custom -> true
                }
            }
            .filter { room ->
                q.isEmpty() || room.displayName.lowercase().contains(q) ||
                    room.lastMessagePreview.lowercase().contains(q)
            }
            .toImmutableList()
    }

    fun observeTimeline(roomId: String): StateFlow<ImmutableList<TimelineRowUi>> =
        timelines.getOrPut(roomId) {
            MutableStateFlow(if (liveSession != null) persistentListOf() else seedTimeline(roomId))
        }.asStateFlow()

    fun startObservingRoom(roomId: String) {
        // Optimistically clear unread badge immediately (0ms perceived latency)
        _rooms.update { list ->
            val target = list.find { it.roomId == roomId }
            if (target != null && (target.unreadCount > 0 || target.highlightCount > 0)) {
                val updated = list.map {
                    if (it.roomId == roomId) it.copy(unreadCount = 0, highlightCount = 0) else it
                }.toImmutableList()
                recomputeFolders(updated)
                updated
            } else {
                list
            }
        }
        val flow = timelines.getOrPut(roomId) { MutableStateFlow(persistentListOf()) }
        val session = liveSession ?: return
        // Cancel any previous in-flight open for this room to eliminate open/close races
        roomObserveJobs.remove(roomId)?.cancel()
        val job = scope.launch {
            try {
                // Fail closed: never auto-join invited rooms when simply observing a timeline
                val sub = session.subscribeTimeline(
                    roomId = roomId,
                    listener = object : FfiTimelineListener {
                        override fun onTimelineUpdated(rows: List<FfiTimelineRow>) {
                            flow.value = rows.map { it.toUi() }.toImmutableList()
                        }
                    },
                )
                if (!isActive) {
                    sub.cancel()
                    return@launch
                }
                timelineSubscriptions.put(roomId, sub)?.cancel()
                ignoreNonCancellation { session.markRoomRead(roomId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "startObservingRoom($roomId) failed: ${e.message}")
            }
        }
        roomObserveJobs[roomId] = job
    }

    /**
     * Explicitly accepts a pending room invitation after user confirmation.
     */
    fun acceptRoomInvite(roomId: String, onJoined: () -> Unit = {}) {
        launchWithSession(noticeOnError = "Couldn't join chat", logOp = "acceptRoomInvite") { session ->
            session.joinRoom(roomId)
            refreshRoomsSnapshot(session)
            withContext(Dispatchers.Main) { onJoined() }
        }
    }

    fun stopObservingRoom(roomId: String) {
        roomObserveJobs.remove(roomId)?.cancel()
        timelineSubscriptions.remove(roomId)?.cancel()
    }

    /**
     * Loads older message history when the user scrolls near the top of a chat.
     * Debounced per-room via [paginatingRooms] and stops once [reachedStartRooms] is hit.
     */
    fun paginateOlderMessages(roomId: String, pageSize: Int = 40) {
        if (roomId in reachedStartRooms || !paginatingRooms.add(roomId)) return
        launchWithSession { session ->
            try {
                val hitStart = session.paginateBackwards(roomId, pageSize.toUShort())
                if (hitStart) reachedStartRooms.add(roomId)
            } finally {
                paginatingRooms.remove(roomId)
            }
        }
    }

    fun sendTextOptimistic(roomId: String, text: String, replyTo: ReplyPreviewUi?) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (liveSession != null) {
            launchWithSession(noticeOnError = "Couldn't send message") { session ->
                val replyEventId = replyTo?.eventId?.takeIf { it.startsWith("$") }
                session.sendText(roomId, trimmed, replyEventId)
            }
            return
        }
        val flow = timelines.getOrPut(roomId) { MutableStateFlow(seedTimeline(roomId)) }
        val row = TimelineRowUi(
            stableId = "local:${UUID.randomUUID()}",
            senderName = "You",
            isOwn = true,
            timeLabel = "now",
            sendState = SendStateUi.Sent,
            showSenderHeader = false,
            replyTo = replyTo,
            content = MessageContentUi.Text(
                plainBody = trimmed,
                spans = persistentListOf(StyledSpanUi(trimmed, SpanKindUi.Plain)),
            ),
        )
        flow.update { list -> (listOf(row) + list).toImmutableList() }
    }

    fun setTyping(roomId: String, typing: Boolean) {
        launchWithSession { it.setTyping(roomId, typing) }
    }

    fun ensureSyncActive() {
        launchWithSession { session ->
            session.startBackgroundSync()
            refreshRoomsSnapshot(session)
        }
    }

    fun createEncryptedRoom(name: String, onCreated: (RoomSummaryUi) -> Unit = {}) {
        createGroupChat(
            name = name,
            topic = null,
            inviteUserIds = emptyList(),
            encrypted = true,
            onCreated = onCreated,
        )
    }

    fun createGroupChat(
        name: String,
        topic: String?,
        inviteUserIds: List<String>,
        encrypted: Boolean = true,
        onCreated: (RoomSummaryUi) -> Unit = {},
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val cleanTopic = topic?.trim()?.takeIf { it.isNotEmpty() }
        val cleanInvites = inviteUserIds.map { it.trim() }.filter { it.startsWith("@") && it.contains(":") }.distinct()
        if (liveSession == null) {
            val demoRoom = RoomSummaryUi(
                roomId = "!local_${UUID.randomUUID().toString().take(8)}:demo",
                displayName = trimmed,
                avatarMxc = null,
                isDirect = false,
                isEncrypted = encrypted,
                isPinned = false,
                isMuted = false,
                unreadCount = 0,
                highlightCount = 0,
                lastMessagePreview = cleanTopic ?: "Group created",
                lastMessageTimeLabel = "now",
            )
            _rooms.update { (listOf(demoRoom) + it).toImmutableList() }
            recomputeFolders(_rooms.value)
            onCreated(demoRoom)
            return
        }
        createRoomAndNotify(
            displayName = trimmed,
            isDirect = false,
            preview = cleanTopic ?: "Group created",
            noticeOnError = "Couldn't create group",
            createCall = { it.createGroupRoom(trimmed, cleanTopic, cleanInvites, encrypted) },
            onCreated = onCreated,
        )
    }

    suspend fun searchUserDirectory(query: String): List<DirectoryUserUi> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val session = liveSession ?: return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                session.searchUserDirectory(trimmed, 12u).map { u ->
                    DirectoryUserUi(
                        userId = u.userId,
                        displayName = u.displayName?.takeIf { it.isNotBlank() }
                            ?: u.userId.removePrefix("@").substringBefore(":"),
                        avatarMxc = u.avatarMxc,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    suspend fun searchMessages(
        query: String,
        roomId: String? = null,
        limit: Int = 40,
    ): List<MessageSearchHitUi> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val roomNames = _rooms.value.associate { it.roomId to it.displayName }

        return withContext(Dispatchers.IO) {
            val hits = mutableListOf<MessageSearchHitUi>()
            val seenEventIds = hashSetOf<String>()

            val session = liveSession
            if (session != null) {
                try {
                    val ftsHits = session.searchMessages(trimmed, roomId, limit.toUInt())
                    for (h in ftsHits) {
                        if (seenEventIds.add(h.eventId)) {
                            hits += MessageSearchHitUi(
                                roomId = h.roomId,
                                roomName = roomNames[h.roomId] ?: "Chat",
                                eventId = h.eventId,
                                senderName = h.senderName,
                                timeLabel = formatTime(h.timestampMs),
                                snippet = h.snippet.replace("[", "").replace("]", ""),
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Fall through to in-memory timeline scan
                }
            }

            // Supplement with currently loaded in-memory timelines for instant substring matching
            val needle = trimmed.lowercase(Locale.getDefault())
            val candidateRoomIds = if (roomId != null) listOf(roomId) else timelines.keys.toList()
            for (rid in candidateRoomIds) {
                val rows = timelines[rid]?.value.orEmpty()
                for (row in rows) {
                    val text = (row.content as? MessageContentUi.Text)?.plainBody ?: continue
                    val id = row.eventId ?: row.stableId
                    if (text.lowercase(Locale.getDefault()).contains(needle) && seenEventIds.add(id)) {
                        hits += MessageSearchHitUi(
                            roomId = rid,
                            roomName = roomNames[rid] ?: "Chat",
                            eventId = id,
                            senderName = row.senderName,
                            timeLabel = row.timeLabel,
                            snippet = text.take(120),
                        )
                    }
                }
            }
            hits.take(limit)
        }
    }

    fun createDirectMessage(userId: String, onCreated: (RoomSummaryUi) -> Unit = {}) {
        val trimmed = userId.trim()
        if (!trimmed.startsWith("@") || !trimmed.contains(":")) return
        createRoomAndNotify(
            displayName = trimmed,
            isDirect = true,
            preview = "Encrypted direct chat",
            noticeOnError = "Couldn't start direct chat",
            createCall = { it.createDm(trimmed) },
            onCreated = onCreated,
        )
    }

    suspend fun fetchLiveKitJoinInfo(roomId: String): FfiLiveKitJoinInfo? {
        val session = liveSession ?: return null
        return withContext(Dispatchers.IO) {
            try {
                session.fetchLivekitJoinInfo(roomId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun resolveMediaFile(request: MatrixMediaRequest): File? {
        val session = liveSession ?: return null
        return withContext(Dispatchers.IO) {
            try {
                val path = session.fetchMediaFile(
                    mxcUri = request.mxcUri,
                    encryptedFileJson = request.encryptedFileJson,
                    thumbnailWidth = if (request.isThumbnail) request.widthPx?.toUInt() else null,
                    thumbnailHeight = if (request.isThumbnail) request.heightPx?.toUInt() else null,
                )
                File(path)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Resolves a disk-cached JPEG first-frame thumbnail for a Matrix video so scrolling
     * timelines & shared media grids load thumbnails at 120fps through Coil 3's memory cache
     * without re-invoking MediaMetadataRetriever on every recomposition.
     */
    suspend fun resolveVideoThumbnailFile(request: MatrixMediaRequest): File? =
        videoThumbnailStore.resolveOrExtract(request, ::resolveMediaFile)

    fun sendStickerOptimistic(roomId: String, sticker: StickerUi, packName: String) {
        if (liveSession != null) {
            val isCustomPack = _stickerPacks.value.any { it.isCustom && it.stickers.any { s -> s.shortcode == sticker.shortcode } }
            launchWithSession(noticeOnError = "Couldn't send sticker", logOp = "sendSticker") { session ->
                if (isCustomPack && sticker.mxcUri.startsWith("mxc://")) {
                    session.sendStickerMxc(
                        roomId = roomId,
                        body = sticker.label.ifBlank { sticker.emoji },
                        mxcUri = sticker.mxcUri,
                        mimeType = sticker.mimeType,
                        width = 512u,
                        height = 512u,
                    )
                } else {
                    val pngFile = appContext?.let {
                        mediaTransferManager.renderEmojiStickerPng(it, sticker.shortcode, sticker.emoji)
                    }
                    if (pngFile != null) {
                        session.sendStickerFile(roomId, sticker.emoji, pngFile.absolutePath, "image/png", 256u, 256u)
                    } else {
                        session.sendText(roomId, sticker.emoji, null)
                    }
                }
            }
            return
        }
        val flow = timelines.getOrPut(roomId) { MutableStateFlow(persistentListOf()) }
        val row = TimelineRowUi(
            stableId = "local:${UUID.randomUUID()}",
            senderName = "You",
            isOwn = true,
            timeLabel = "now",
            sendState = SendStateUi.Sent,
            showSenderHeader = false,
            content = MessageContentUi.Sticker(
                shortcode = sticker.shortcode,
                emoji = sticker.emoji,
                mxcUri = sticker.mxcUri,
                isAnimated = sticker.isAnimated,
                packName = packName,
            ),
        )
        flow.update { list -> (listOf(row) + list).toImmutableList() }
    }

    suspend fun loadRoomDetails(roomId: String): RoomDetailsUi? {
        val session = liveSession
        if (session == null) {
            val room = _rooms.value.find { it.roomId == roomId } ?: return null
            return RoomDetailsUi(
                roomId = room.roomId,
                displayName = room.displayName,
                topic = if (room.isDirect) null else "Offline demo conversation",
                isDirect = room.isDirect,
                isEncrypted = room.isEncrypted,
                isPinned = room.isPinned,
                members = persistentListOf(
                    RoomMemberUi("@you:demo", "You", powerLevel = 100, isSelf = true),
                    RoomMemberUi("@peer:demo", room.displayName, powerLevel = 0, isSelf = false),
                ),
            )
        }
        return withContext(Dispatchers.IO) {
            try {
                val details = session.getRoomDetails(roomId)
                RoomDetailsUi(
                    roomId = details.roomId,
                    displayName = details.displayName,
                    topic = details.topic,
                    isDirect = details.isDirect,
                    isEncrypted = details.isEncrypted,
                    isPinned = details.isPinned,
                    members = details.members.map { m ->
                        RoomMemberUi(
                            userId = m.userId,
                            displayName = m.displayName,
                            avatarMxc = m.avatarMxc,
                            isInvited = m.isInvited,
                            powerLevel = m.powerLevel,
                            isSelf = m.isSelf,
                            isVerified = m.isVerified,
                        )
                    }.toImmutableList(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    fun renameRoom(roomId: String, newName: String, onDone: () -> Unit = {}) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        launchWithSession(noticeOnError = "Couldn't rename conversation") { session ->
            session.renameRoom(roomId, trimmed)
            refreshRoomsSnapshot(session)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun setRoomTopic(roomId: String, newTopic: String, onDone: () -> Unit = {}) {
        launchWithSession(noticeOnError = "Couldn't update topic") { session ->
            session.setRoomTopic(roomId, newTopic.trim())
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun toggleRoomPinned(roomId: String, pinned: Boolean, onDone: () -> Unit = {}) {
        _rooms.update { list ->
            list.map { if (it.roomId == roomId) it.copy(isPinned = pinned) else it }.toImmutableList()
        }
        launchWithSession(noticeOnError = "Couldn't update pin state") { session ->
            session.setRoomPinned(roomId, pinned)
            refreshRoomsSnapshot(session)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun toggleRoomMuted(roomId: String) {
        _mutedRoomIds.update { set ->
            if (roomId in set) set - roomId else set + roomId
        }
        val muted = _mutedRoomIds.value
        scope.launch { secureStore?.saveMutedRoomIds(muted) }
        _rooms.update { list ->
            list.map { it.copy(isMuted = it.roomId in muted) }.toImmutableList()
        }
        recomputeFolders(_rooms.value)
    }

    fun inviteUserToRoom(roomId: String, userId: String, onDone: () -> Unit = {}) {
        val trimmed = userId.trim()
        if (!trimmed.startsWith("@") || !trimmed.contains(":")) return
        launchWithSession(noticeOnError = "Couldn't invite $trimmed") { session ->
            session.inviteUser(roomId, trimmed)
            _notices.tryEmit("Invited $trimmed")
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun kickMemberFromRoom(roomId: String, userId: String, onDone: () -> Unit = {}) {
        launchWithSession(noticeOnError = "Couldn't remove member") { session ->
            session.kickMember(roomId, userId, null)
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun leaveRoom(roomId: String, onLeft: () -> Unit = {}) {
        stopObservingRoom(roomId)
        timelines.remove(roomId)
        paginatingRooms.remove(roomId)
        reachedStartRooms.remove(roomId)
        if (liveSession == null) {
            _rooms.update { list -> list.filterNot { it.roomId == roomId }.toImmutableList() }
            recomputeFolders(_rooms.value)
            onLeft()
            return
        }
        launchWithSession(noticeOnError = "Couldn't leave chat") { session ->
            session.leaveRoom(roomId)
            refreshRoomsSnapshot(session)
            withContext(Dispatchers.Main) { onLeft() }
        }
    }

    fun addCustomStickerFromUri(
        context: Context,
        packId: String,
        packName: String,
        emoji: String,
        label: String,
        uri: Uri,
        shape: StickerShape = StickerShape.RoundedDieCut,
    ) {
        scope.launch {
            try {
                val prepared = mediaTransferManager.prepareCustomStickerPng(context, uri, shape)
                if (prepared == null) {
                    _notices.tryEmit("Couldn't read image for sticker")
                    return@launch
                }
                val (pngFile, _, _) = prepared
                val mxcUri = try {
                    val session = liveSession
                    if (session != null) {
                        session.uploadMediaFile(pngFile.absolutePath, "image/png")
                    } else {
                        pngFile.toURI().toString()
                    }
                } finally {
                    if (liveSession != null) pngFile.delete()
                }
                val cleanEmoji = emoji.trim().ifEmpty { "⭐" }
                val cleanLabel = label.trim().ifEmpty { "Sticker" }
                val shortcode = "custom_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}"
                val newSticker = StickerUi(
                    shortcode = shortcode,
                    emoji = cleanEmoji,
                    label = cleanLabel,
                    mxcUri = mxcUri,
                    isAnimated = false,
                    mimeType = "image/png",
                )
                var updatedCustomPacks: List<StickerPackUi> = emptyList()
                _stickerPacks.update { current ->
                    val nextList = StickerPackStore.addSticker(current, packId, packName, newSticker)
                    updatedCustomPacks = nextList.filter { it.isCustom }
                    nextList
                }
                persistCustomStickerPacks(updatedCustomPacks)
                _notices.tryEmit("Added \"$cleanLabel\" to $packName")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitNotice("Couldn't save custom sticker", e)
            }
        }
    }

    fun createCustomStickerPack(displayName: String, iconEmoji: String) {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) return
        val packId = "custom_pack_${System.currentTimeMillis()}"
        var updatedCustomPacks: List<StickerPackUi> = emptyList()
        _stickerPacks.update { current ->
            val next = StickerPackStore.createPack(current, packId, cleanName, iconEmoji)
            updatedCustomPacks = next.filter { it.isCustom }
            next
        }
        scope.launch { persistCustomStickerPacks(updatedCustomPacks) }
    }

    fun removeCustomSticker(packId: String, shortcode: String) {
        var updatedCustomPacks: List<StickerPackUi> = emptyList()
        _stickerPacks.update { current ->
            val next = StickerPackStore.removeSticker(current, packId, shortcode)
            updatedCustomPacks = next.filter { it.isCustom }
            next
        }
        scope.launch { persistCustomStickerPacks(updatedCustomPacks) }
    }

    private suspend fun loadCustomStickerPacks(session: FfiMatrixSession) {
        try {
            val rawJson = session.loadCustomStickersJson() ?: return
            val parsed = StickerPackStore.parseCustomPacksJson(rawJson)
            if (parsed.isNotEmpty()) {
                _stickerPacks.update { current ->
                    val builtins = current.filterNot { it.isCustom }
                    (parsed + builtins).toImmutableList()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "loadCustomStickerPacks failed: ${e.message}")
        }
    }

    private suspend fun persistCustomStickerPacks(packs: List<StickerPackUi>) {
        val session = liveSession ?: return
        try {
            val json = StickerPackStore.encodeCustomPacksJson(packs)
            session.saveCustomStickersJson(json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "persistCustomStickerPacks failed: ${e.message}")
        }
    }

    fun sendMediaUri(context: Context, roomId: String, uri: Uri) {
        launchWithSession(noticeOnError = "Couldn't send attachment", logOp = "sendMediaUri") { session ->
            val staged = mediaTransferManager.copyUriToTempFile(context, uri)
            if (staged == null) {
                _notices.tryEmit("Couldn't read selected media")
                return@launchWithSession
            }
            val (file, mimeType) = staged
            try {
                session.sendAttachmentFile(roomId, file.absolutePath, mimeType)
            } finally {
                file.delete()
            }
        }
    }

    fun sendVoiceNote(roomId: String, audioFile: File, durationMs: Long, waveform: List<Int>) {
        launchWithSession(noticeOnError = "Couldn't send voice note", logOp = "sendVoiceNote") { session ->
            try {
                val bytes = ByteArray(waveform.size) { i -> waveform[i].coerceIn(5, 100).toByte() }
                session.sendVoiceNoteFile(
                    roomId = roomId,
                    filePath = audioFile.absolutePath,
                    mimeType = "audio/mp4",
                    durationMs = durationMs.coerceAtLeast(300L).toULong(),
                    waveform = bytes,
                )
            } finally {
                audioFile.delete()
            }
        }
    }

    fun announceCallStarted(roomId: String, isVideo: Boolean) {
        launchWithSession { session ->
            val label = if (isVideo) {
                "Started a video call. Tap the video button above to join."
            } else {
                "Started a voice call. Tap the call button above to join."
            }
            session.sendText(roomId, label, null)
        }
    }

    fun toggleReaction(roomId: String, eventOrStableId: String, emoji: String) {
        if (liveSession != null && eventOrStableId.startsWith("$")) {
            launchWithSession(noticeOnError = "Couldn't update reaction") { session ->
                session.toggleReaction(roomId, eventOrStableId, emoji)
            }
            return
        }
        val flow = timelines[roomId] ?: return
        flow.update { rows ->
            rows.map { row ->
                if (row.stableId != eventOrStableId && row.eventId != eventOrStableId) return@map row
                val existing = row.reactions.find { it.emoji == emoji }
                val updated = when {
                    existing == null -> row.reactions + ReactionUi(emoji, 1, includesMe = true)
                    existing.includesMe && existing.count <= 1 -> row.reactions.filterNot { it.emoji == emoji }
                    existing.includesMe -> row.reactions.map {
                        if (it.emoji == emoji) it.copy(count = it.count - 1, includesMe = false) else it
                    }
                    else -> row.reactions.map {
                        if (it.emoji == emoji) it.copy(count = it.count + 1, includesMe = true) else it
                    }
                }
                row.copy(reactions = updated.toImmutableList())
            }.toImmutableList()
        }
    }

    fun suggestStickersForInput(input: String): ImmutableList<StickerUi> {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.length > 4) return persistentListOf()
        return _stickerPacks.value
            .flatMap { it.stickers }
            .filter { it.emoji == trimmed }
            .toImmutableList()
    }

    fun sendCallRing(roomId: String, callId: String, isVideo: Boolean) {
        launchWithSession(logOp = "sendCallRing") { session ->
            session.sendCallRing(roomId, callId, isVideo)
        }
    }

    suspend fun distributeCallKey(
        roomId: String,
        callId: String,
        participantId: String,
        keyIndex: Int,
        keyGeneration: Long,
        keyBase64: String,
        targetParticipantIds: List<String>? = null,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val session = liveSession ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        try {
            val delivered = session.distributeCallKey(
                roomId = roomId,
                callId = callId,
                participantId = participantId,
                keyIndex = keyIndex.toUInt(),
                keyGeneration = keyGeneration.toULong(),
                keyBase64 = keyBase64,
                targetParticipantIds = targetParticipantIds,
            )
            Result.success(delivered.toInt())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "distributeCallKey failed: ${e.message}")
            Result.failure(e)
        }
    }

    fun sendCallHangup(roomId: String, callId: String) {
        launchWithSession(logOp = "sendCallHangup") { session ->
            session.sendCallHangup(roomId, callId)
        }
    }

    fun editMessage(roomId: String, eventId: String, newBody: String) {
        val trimmed = newBody.trim()
        if (trimmed.isEmpty() || !eventId.startsWith("$")) return
        launchWithSession(noticeOnError = "Couldn't edit message", logOp = "editMessage") { session ->
            session.editText(roomId, eventId, trimmed)
        }
    }

    fun deleteMessage(roomId: String, eventId: String) {
        if (!eventId.startsWith("$")) return
        launchWithSession(noticeOnError = "Couldn't delete message", logOp = "deleteMessage") { session ->
            session.redactMessage(roomId, eventId, null)
        }
    }

    private fun createRoomAndNotify(
        displayName: String,
        isDirect: Boolean,
        preview: String,
        noticeOnError: String,
        createCall: suspend (FfiMatrixSession) -> String,
        onCreated: (RoomSummaryUi) -> Unit,
    ) {
        launchWithSession(noticeOnError = noticeOnError) { session ->
            val roomId = createCall(session)
            val latest = refreshRoomsSnapshot(session)
            val created = latest.find { it.roomId == roomId }
                ?: RoomSummaryUi(
                    roomId = roomId,
                    displayName = displayName,
                    avatarMxc = null,
                    isDirect = isDirect,
                    isEncrypted = true,
                    isPinned = false,
                    isMuted = false,
                    unreadCount = 0,
                    highlightCount = 0,
                    lastMessagePreview = preview,
                    lastMessageTimeLabel = "now",
                )
            withContext(Dispatchers.Main) { onCreated(created) }
        }
    }

    private suspend fun refreshRoomsSnapshot(session: FfiMatrixSession): ImmutableList<RoomSummaryUi> {
        val muted = _mutedRoomIds.value
        val latest = session.snapshotRooms().map {
            val ui = it.toUi()
            if (ui.roomId in muted) ui.copy(isMuted = true) else ui
        }.toImmutableList()
        _rooms.value = latest
        recomputeFolders(latest)
        return latest
    }

    private inline fun launchWithSession(
        noticeOnError: String? = null,
        logOp: String? = null,
        crossinline block: suspend (FfiMatrixSession) -> Unit,
    ) {
        val session = liveSession ?: return
        scope.launch {
            try {
                block(session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (logOp != null) Log.w(TAG, "$logOp failed: ${e.message}")
                if (noticeOnError != null) emitNotice(noticeOnError, e)
            }
        }
    }

    private suspend inline fun ignoreNonCancellation(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Non-fatal
        }
    }

    private fun emitNotice(prefix: String, error: Throwable) {
        val detail = error.message?.takeIf { it.isNotBlank() }
        _notices.tryEmit(if (detail != null) "$prefix: $detail" else prefix)
    }

    private companion object {
        const val TAG = "ChatSync"
        const val PUSH_APP_ID = "sh.mishmi.app"
    }
}
