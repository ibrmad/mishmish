package dev.chat.core.rust.repo

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import dev.chat.core.rust.demo.seedRooms
import dev.chat.core.rust.demo.seedStickerPacks
import dev.chat.core.rust.demo.seedTimeline
import dev.chat.core.rust.mapper.formatTime
import dev.chat.core.rust.mapper.toUi
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.media.MediaTransferManager
import dev.chat.core.rust.media.VideoThumbnailStore
import dev.chat.core.rust.model.AccountDeviceUi
import dev.chat.core.rust.model.ActiveVerificationUi
import dev.chat.core.rust.model.CallHistoryDirection
import dev.chat.core.rust.model.CallHistoryEntryUi
import dev.chat.core.rust.model.DeleteDeviceOutcomeUi
import dev.chat.core.rust.model.DirectoryUserUi
import dev.chat.core.rust.model.FolderId
import dev.chat.core.rust.model.FolderTabUi
import dev.chat.core.rust.model.GifSearchConfigUi
import dev.chat.core.rust.model.HomeserverProbeUi
import dev.chat.core.rust.model.IncomingCallKeyUi
import dev.chat.core.rust.model.IncomingCallSignalUi
import dev.chat.core.rust.model.LinkPreviewUi
import dev.chat.core.rust.model.MediaAlbumItemUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.MessageSearchHitUi
import dev.chat.core.rust.model.OwnProfileUi
import dev.chat.core.rust.model.PushNotificationKindUi
import dev.chat.core.rust.model.PushNotificationUi
import dev.chat.core.rust.model.PushStatusUi
import dev.chat.core.rust.model.QrMatrixUi
import dev.chat.core.rust.model.ReactionUi
import dev.chat.core.rust.model.RemoteGifUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomDetailsUi
import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SavedGifUi
import dev.chat.core.rust.model.SendStateUi
import dev.chat.core.rust.model.SpaceSummaryUi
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
import dev.chat.core.rust.security.SealedRoomOpenPayload
import dev.chat.core.rust.security.SecureSessionStore
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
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
import uniffi.chat_ffi.FfiPendingOidcLogin
import uniffi.chat_ffi.FfiPinnedEventsListener
import uniffi.chat_ffi.FfiPushNotification
import uniffi.chat_ffi.FfiPushNotificationKind
import uniffi.chat_ffi.FfiRoomListListener
import uniffi.chat_ffi.FfiRoomSummary
import uniffi.chat_ffi.FfiSessionChangeListener
import uniffi.chat_ffi.FfiSpaceSummary
import uniffi.chat_ffi.FfiSubscription
import uniffi.chat_ffi.FfiSyncState
import uniffi.chat_ffi.FfiSyncStateListener
import uniffi.chat_ffi.FfiTimelineListener
import uniffi.chat_ffi.FfiTimelineRow
import uniffi.chat_ffi.FfiTypingListener
import uniffi.chat_ffi.FfiVerificationListener
import uniffi.chat_ffi.FfiVerificationStage
import uniffi.chat_ffi.FfiVerificationUpdate
import uniffi.chat_ffi.ffiDecodeTgsSticker
import uniffi.chat_ffi.ffiDiscoverHomeserver
import uniffi.chat_ffi.ffiDownloadGifFile
import uniffi.chat_ffi.ffiSearchGifs
import uniffi.chat_ffi.ffiStartOidcLogin
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed interface AuthState {
    data object NeedsLogin : AuthState
    data object Authenticating : AuthState
    data class Live(val userId: String) : AuthState
    data object OfflineDemo : AuthState
}

enum class PaginateResult {
    Paginated,
    ReachedStart,
    Failed,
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

    @Volatile
    private var sessionChangeSubscription: FfiSubscription? = null

    private val pendingOidcLogin = AtomicReference<FfiPendingOidcLogin?>(null)

    private val timelineSubscriptions = ConcurrentHashMap<String, FfiSubscription>()
    private val pinnedSubscriptions = ConcurrentHashMap<String, FfiSubscription>()
    private val roomObserveJobs = ConcurrentHashMap<String, Job>()
    private val paginationLocks = ConcurrentHashMap<String, Mutex>()
    private val reachedStartRooms = ConcurrentHashMap.newKeySet<String>()
    private val threadTimelines = ConcurrentHashMap<String, MutableStateFlow<ImmutableList<TimelineRowUi>>>()
    private val threadSubscriptions = ConcurrentHashMap<String, FfiSubscription>()
    private val threadObserveJobs = ConcurrentHashMap<String, Job>()
    private val threadPaginationLocks = ConcurrentHashMap<String, Mutex>()
    private val reachedStartThreads = ConcurrentHashMap.newKeySet<String>()
    private val dismissedVerificationFlowIds = ConcurrentHashMap.newKeySet<String>()
    private val muteOverrideSeq = AtomicLong(0L)
    private val pendingMuteOverrides = ConcurrentHashMap<String, Pair<Long, Boolean>>()
    private val muteMutexByRoom = ConcurrentHashMap<String, Mutex>()
    private val linkPreviewPrefLock = Mutex()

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

    private val _spaces = MutableStateFlow<ImmutableList<SpaceSummaryUi>>(persistentListOf())
    val spaces: StateFlow<ImmutableList<SpaceSummaryUi>> = _spaces.asStateFlow()

    private val _stickerPacks = MutableStateFlow<ImmutableList<StickerPackUi>>(seedStickerPacks())
    val stickerPacks: StateFlow<ImmutableList<StickerPackUi>> = _stickerPacks.asStateFlow()

    private val _recentStickers = MutableStateFlow<ImmutableList<StickerUi>>(persistentListOf())
    val recentStickers: StateFlow<ImmutableList<StickerUi>> = _recentStickers.asStateFlow()

    private val _favoriteStickers = MutableStateFlow<ImmutableList<StickerUi>>(persistentListOf())
    val favoriteStickers: StateFlow<ImmutableList<StickerUi>> = _favoriteStickers.asStateFlow()

    private val _savedGifs = MutableStateFlow<ImmutableList<SavedGifUi>>(persistentListOf())
    val savedGifs: StateFlow<ImmutableList<SavedGifUi>> = _savedGifs.asStateFlow()

    @Volatile
    private var gifSearchPrefs = GifSearchPrefs()

    private val _gifSearchConfig = MutableStateFlow(GifSearchConfigUi())
    val gifSearchConfig: StateFlow<GifSearchConfigUi> = _gifSearchConfig.asStateFlow()

    private val expressionLibraryLock = Mutex()
    private val lastStickerPackRoomsSignature = AtomicReference<String?>(null)

    private val _typingByRoom = MutableStateFlow<ImmutableMap<String, ImmutableList<String>>>(persistentMapOf())
    val typingByRoom: StateFlow<ImmutableMap<String, ImmutableList<String>>> = _typingByRoom.asStateFlow()

    private val _pinnedEventIdsByRoom = MutableStateFlow<ImmutableMap<String, ImmutableList<String>>>(persistentMapOf())
    val pinnedEventIdsByRoom: StateFlow<ImmutableMap<String, ImmutableList<String>>> = _pinnedEventIdsByRoom.asStateFlow()

    private val _draftsByRoom = MutableStateFlow<ImmutableMap<String, String>>(persistentMapOf())
    val draftsByRoom: StateFlow<ImmutableMap<String, String>> = _draftsByRoom.asStateFlow()

    fun typingForRoom(roomId: String): Flow<ImmutableList<String>> =
        typingByRoom.map { it[roomId] ?: persistentListOf() }.distinctUntilChanged()

    fun pinnedForRoom(roomId: String): Flow<ImmutableList<String>> =
        pinnedEventIdsByRoom.map { it[roomId] ?: persistentListOf() }.distinctUntilChanged()

    fun draftForRoom(roomId: String): Flow<String> =
        draftsByRoom.map { it[roomId].orEmpty() }.distinctUntilChanged()

    private val _linkPreviewsEnabled = MutableStateFlow(false)
    val linkPreviewsEnabled: StateFlow<Boolean> = _linkPreviewsEnabled.asStateFlow()

    private val linkPreviewCacheLock = Any()
    private val linkPreviewCache = object : LinkedHashMap<String, LinkPreviewUi?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LinkPreviewUi?>): Boolean =
            size > 64
    }
    private val inFlightLinkPreviews = ConcurrentHashMap.newKeySet<String>()
    private val _linkPreviewsByUrl = MutableStateFlow<ImmutableMap<String, LinkPreviewUi>>(persistentMapOf())
    val linkPreviewsByUrl: StateFlow<ImmutableMap<String, LinkPreviewUi>> = _linkPreviewsByUrl.asStateFlow()

    private val _mutedRoomIds = MutableStateFlow<Set<String>>(emptySet())
    val mutedRoomIds: StateFlow<Set<String>> = _mutedRoomIds.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.System)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _appLockEnabled = MutableStateFlow(
        appContext?.let { SecureSessionStore.isAppLockEnabledFast(it) } ?: false,
    )
    val appLockEnabled: StateFlow<Boolean> = _appLockEnabled.asStateFlow()

    private val _screenSecurityEnabled = MutableStateFlow(
        appContext?.let { SecureSessionStore.isScreenSecurityEnabledFast(it) } ?: false,
    )
    val screenSecurityEnabled: StateFlow<Boolean> = _screenSecurityEnabled.asStateFlow()

    private val _pushStatus = MutableStateFlow(PushStatusUi())
    val pushStatus: StateFlow<PushStatusUi> = _pushStatus.asStateFlow()

    private val _deviceVerificationState = MutableStateFlow("Unknown")
    val deviceVerificationState: StateFlow<String> = _deviceVerificationState.asStateFlow()

    private val _activeVerification = MutableStateFlow<ActiveVerificationUi?>(null)
    val activeVerification: StateFlow<ActiveVerificationUi?> = _activeVerification.asStateFlow()

    private val _ownProfile = MutableStateFlow<OwnProfileUi?>(null)
    val ownProfile: StateFlow<OwnProfileUi?> = _ownProfile.asStateFlow()

    private val _callHistory = MutableStateFlow<ImmutableList<CallHistoryEntryUi>>(persistentListOf())
    val callHistory: StateFlow<ImmutableList<CallHistoryEntryUi>> = _callHistory.asStateFlow()

    @Volatile
    private var activeVisibleRoomId: String? = null

    @Volatile
    private var activeCallMembershipRoomId: String? = null

    @Volatile
    private var activeCallJoinJob: Job? = null

    // Tracks rooms with published/pending m.call.member state until leave completes so signOut never leaks them
    private val pendingCallMembershipRooms = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // Single-concurrency FIFO dispatcher guaranteeing strict ordering of leave/join state writes
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val callMembershipDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val callMembershipLock = kotlinx.coroutines.sync.Mutex()

    @Volatile
    private var pendingPushEndpoint: String? = null

    @Volatile
    private var pendingSignOutJob: Job? = null

    private val signOutGeneration = AtomicLong(0L)

    private val sessionRestoreLock = kotlinx.coroutines.sync.Mutex()
    private val pushRegistrationLock = kotlinx.coroutines.sync.Mutex()
    private val callHistoryLock = kotlinx.coroutines.sync.Mutex()
    private val draftsLock = kotlinx.coroutines.sync.Mutex()

    @Volatile
    private var draftsPersistJob: Job? = null

    private val timelines = ConcurrentHashMap<String, MutableStateFlow<ImmutableList<TimelineRowUi>>>()
    private val lottieStickerCache = LinkedHashMap<String, String>(32, 0.75f, true)
    private var lottieStickerCacheChars = 0L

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
            _appLockEnabled.value = store.loadAppLockEnabled()
            _screenSecurityEnabled.value = store.loadScreenSecurityEnabled()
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
                abortPendingOidcLoginLocked()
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
                    _draftsByRoom.value = persistentMapOf()
                    _linkPreviewsEnabled.value = false
                    clearLinkPreviewCache()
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
                abortPendingOidcLoginLocked()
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
                    _draftsByRoom.value = persistentMapOf()
                    activateLiveSession(session)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "loginWithPassword failed: ${e.message}")
                    _authError.value = sanitizeAuthError(
                        e,
                        fallback = "Couldn't sign in. Check your username and password.",
                    )
                    _authState.value = AuthState.NeedsLogin
                }
            }
        }
    }

    fun clearAuthError() {
        _authError.value = null
    }

    /**
     * Initiates a Matrix 2.0 OAuth 2.0 / OIDC (`MSC3861`) Authorization Code + PKCE browser login
     * and returns the authorization URL to open in a browser Custom Tab.
     */
    suspend fun startOidcLogin(homeserverUrl: String): Result<String> = withContext(Dispatchers.IO) {
        if (appContext == null) {
            return@withContext Result.failure(IllegalStateException("Unavailable offline"))
        }
        _authError.value = null
        pendingSignOutJob?.join()
        sessionRestoreLock.withLock {
            if (liveSession != null) {
                return@withLock Result.failure(IllegalStateException("Already signed in"))
            }
            val store = secureStore
                ?: return@withLock Result.failure(IllegalStateException("Storage unavailable"))
            abortPendingOidcLoginLocked()
            try {
                val pending = ffiStartOidcLogin(
                    homeserverUrl = homeserverUrl.trim(),
                    redirectUri = OIDC_REDIRECT_URI,
                    dataDir = store.dataDir.absolutePath,
                    passphrase = store.getOrCreateDbPassphrase(),
                )
                pendingOidcLogin.set(pending)
                Result.success(pending.authUrl())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "startOidcLogin failed: ${e.message}")
                Result.failure(
                    IllegalStateException(
                        sanitizeAuthError(
                            e,
                            fallback = "Browser sign-in isn't supported on this server.",
                            allowOidcUnsupported = true,
                        ),
                    ),
                )
            }
        }
    }

    /**
     * Completes an active OIDC login after the browser redirects back to `sh.mishmi.app://auth/callback`.
     * Verifies CSRF `state` match before consuming the active flow so spoofed local deep links
     * cannot DoS an in-progress browser sign-in.
     */
    fun finishOidcLogin(callbackUrl: String) {
        if (pendingOidcLogin.get() == null) return
        scope.launch {
            pendingSignOutJob?.join()
            sessionRestoreLock.withLock {
                if (liveSession != null) return@withLock
                val pending = pendingOidcLogin.get() ?: return@withLock
                // Validate callback state BEFORE claiming/consuming so bogus intents never abort login
                val matches = try {
                    pending.matchesCallback(callbackUrl)
                } catch (_: Exception) {
                    false
                }
                if (!matches) return@withLock
                if (!pendingOidcLogin.compareAndSet(pending, null)) return@withLock

                val startGen = signOutGeneration.get()
                _authError.value = null
                _authState.value = AuthState.Authenticating
                val store = secureStore ?: run {
                    try {
                        pending.close()
                    } catch (_: Exception) {
                    }
                    _authState.value = AuthState.NeedsLogin
                    return@withLock
                }
                try {
                    val session = pending.finish(callbackUrl)
                    if (signOutGeneration.get() != startGen) {
                        ignoreNonCancellation { session.stopBackgroundSync() }
                        try {
                            session.close()
                        } catch (_: Exception) {
                        }
                        return@withLock
                    }
                    store.saveSessionJson(session.exportSessionJson())
                    _draftsByRoom.value = persistentMapOf()
                    activateLiveSession(session)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "finishOidcLogin failed: ${e.message}")
                    _authError.value = sanitizeAuthError(
                        e,
                        fallback = "Browser sign-in didn't finish. Try again.",
                    )
                    _authState.value = AuthState.NeedsLogin
                } finally {
                    try {
                        pending.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun cancelPendingOidcLogin() {
        scope.launch {
            sessionRestoreLock.withLock {
                abortPendingOidcLoginLocked()
            }
        }
    }

    private suspend fun abortPendingOidcLoginLocked() {
        val pending = pendingOidcLogin.getAndSet(null) ?: return
        try {
            ignoreNonCancellation { pending.abort() }
        } finally {
            try {
                pending.close()
            } catch (_: Exception) {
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
                abortPendingOidcLoginLocked()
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
                    _draftsByRoom.value = persistentMapOf()
                    activateLiveSession(session)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "registerWithToken failed: ${e.message}")
                    _authError.value = sanitizeAuthError(
                        e,
                        fallback = "Couldn't create account. Check your details and try again.",
                    )
                    _authState.value = AuthState.NeedsLogin
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        scope.launch { secureStore?.saveThemeMode(mode.name) }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        _appLockEnabled.value = enabled
        scope.launch { secureStore?.saveAppLockEnabled(enabled) }
    }

    fun setScreenSecurityEnabled(enabled: Boolean) {
        _screenSecurityEnabled.value = enabled
        scope.launch { secureStore?.saveScreenSecurityEnabled(enabled) }
    }

    fun sealNotificationRoomToken(roomId: String, accountUserId: String?): String? =
        secureStore?.sealNotificationRoomToken(roomId, accountUserId)

    suspend fun openNotificationRoomToken(token: String): SealedRoomOpenPayload? =
        withContext(Dispatchers.IO) {
            secureStore?.openNotificationRoomToken(token)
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

    data class ResolvedPushNotification(
        val payload: PushNotificationUi,
        val accountUserId: String?,
    )

    suspend fun resolvePushNotification(roomId: String, eventId: String): ResolvedPushNotification? =
        withContext(Dispatchers.IO) {
            if (!ensureSessionRestoredForBackground()) return@withContext null
            if (!isPushEnabled()) return@withContext null
            val startGen = signOutGeneration.get()
            val session = liveSession ?: return@withContext null
            try {
                val resolved = session.resolvePushNotification(roomId, eventId)?.toUi()
                    ?: return@withContext null
                // Re-verify session ownership after network I/O so sign-out or account switch
                // never leaks notifications or tags them with another account's userId.
                if (liveSession !== session || signOutGeneration.get() != startGen || !isPushEnabled()) {
                    return@withContext null
                }
                val isCallEvent = resolved.kind == PushNotificationKindUi.VoiceCall ||
                    resolved.kind == PushNotificationKindUi.VideoCall ||
                    resolved.kind == PushNotificationKindUi.CallHangup
                // Suppress regular message banners while already viewing that room, but never
                // drop incoming call rings or hangups so calls ring immediately even if sync lags.
                if (!isCallEvent && activeVisibleRoomId == roomId) return@withContext null
                // Check muted rooms after session restore (allow CallHangup to cancel any ring)
                if (resolved.kind != PushNotificationKindUi.CallHangup && roomId in _mutedRoomIds.value) {
                    return@withContext null
                }
                ResolvedPushNotification(
                    payload = resolved,
                    accountUserId = session.userId(),
                )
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

    private fun FfiVerificationUpdate.toUi(): ActiveVerificationUi {
        val width = qrMatrixWidth.toInt()
        val qrMatrix = if (width > 0 && qrMatrixModules.size == width * width) {
            QrMatrixUi(
                width = width,
                darkModules = qrMatrixModules.map { it != 0.toByte() }.toImmutableList(),
            )
        } else {
            null
        }
        return ActiveVerificationUi(
            flowId = flowId,
            otherUserId = otherUserId,
            otherDisplayName = otherDisplayName,
            isSelfVerification = isSelfVerification,
            isIncoming = isIncoming,
            stage = when (stage) {
                FfiVerificationStage.REQUESTED -> VerificationStageUi.Requested
                FfiVerificationStage.WAITING_FOR_OTHER -> VerificationStageUi.WaitingForOther
                FfiVerificationStage.READY -> VerificationStageUi.Ready
                FfiVerificationStage.QR_SCANNED_CONFIRM -> VerificationStageUi.QrScannedConfirm
                FfiVerificationStage.SHOWING_EMOJIS -> VerificationStageUi.ShowingEmojis
                FfiVerificationStage.CONFIRMED -> VerificationStageUi.Confirmed
                FfiVerificationStage.DONE -> VerificationStageUi.Done
                FfiVerificationStage.CANCELLED -> VerificationStageUi.Cancelled
            },
            emojis = emojis.map { VerificationEmojiUi(it.symbol, it.description) }.toImmutableList(),
            decimals = decimals.map { it.toInt() }.toImmutableList(),
            qrMatrix = qrMatrix,
            canScanQr = canScanQr,
            cancelReason = cancelReason,
        )
    }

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
                val target = rawServer.trim()
                Log.w(TAG, "discoverHomeserver failed: ${e.message}")
                Result.failure(
                    IllegalStateException(
                        sanitizeAuthError(
                            e,
                            fallback = "Can't reach ${target.ifBlank { "that server" }} right now. Check the address and try again.",
                            serverLabel = target,
                        ),
                    ),
                )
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

    fun startVerificationSas(flowId: String) {
        launchWithSession(noticeOnError = "Couldn't start emoji comparison", logOp = "startVerificationSas") { session ->
            session.startVerificationSas(flowId)
        }
    }

    suspend fun scanVerificationQr(flowId: String, qrBytes: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            val session = liveSession
                ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
            try {
                session.scanVerificationQr(flowId, qrBytes)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "scanVerificationQr failed: ${e.message}")
                Result.failure(IllegalStateException(sanitizeFfiErrorMessage(e, "That code doesn't match this verification")))
            }
        }

    fun confirmQrVerification(flowId: String) {
        launchWithSession(noticeOnError = "Couldn't confirm verification", logOp = "confirmQrVerification") { session ->
            session.confirmQrVerification(flowId)
        }
    }

    suspend fun listAccountDevices(): Result<ImmutableList<AccountDeviceUi>> =
        withContext(Dispatchers.IO) {
            val session = liveSession
                ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
            try {
                val devices = session.listDevices().map { it.toUi() }.toImmutableList()
                Result.success(devices)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "listAccountDevices failed: ${e.message}")
                Result.failure(IllegalStateException(sanitizeFfiErrorMessage(e, "Couldn't load devices")))
            }
        }

    suspend fun renameAccountDevice(deviceId: String, displayName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val session = liveSession
                ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
            val clean = displayName.trim()
            if (clean.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Enter a device name"))
            }
            try {
                session.renameDevice(deviceId, clean)
                _notices.tryEmit("Device renamed")
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "renameAccountDevice failed: ${e.message}")
                Result.failure(IllegalStateException(sanitizeFfiErrorMessage(e, "Couldn't rename device")))
            }
        }

    suspend fun deleteAccountDevice(
        deviceId: String,
        password: String? = null,
    ): Result<DeleteDeviceOutcomeUi> = withContext(Dispatchers.IO) {
        val session = liveSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        try {
            val outcome = session.deleteDevice(deviceId, password).toUi()
            if (outcome == DeleteDeviceOutcomeUi.Deleted) {
                _notices.tryEmit("Device signed out")
            }
            Result.success(outcome)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "deleteAccountDevice failed: ${e.message}")
            Result.failure(IllegalStateException(sanitizeFfiErrorMessage(e, "Couldn't sign out device")))
        }
    }

    private fun sanitizeAuthError(
        error: Throwable,
        fallback: String,
        serverLabel: String? = null,
        allowOidcUnsupported: Boolean = false,
    ): String {
        val raw = error.message
            .orEmpty()
            .removePrefix("reason=")
            .removePrefix("authentication failed: ")
            .removePrefix("matrix protocol error: ")
            .removePrefix("protocol error: ")
            .removePrefix("network error: ")
            .removePrefix("invalid URL or server address: ")
            .trim()
        val target = serverLabel?.takeIf { it.isNotBlank() } ?: "that server"
        return when {
            raw.isEmpty() -> fallback
            raw.contains("M_USER_IN_USE", ignoreCase = true) ||
                raw.contains("already taken", ignoreCase = true) ||
                raw.contains("user id already", ignoreCase = true) ->
                "That username is already taken."
            raw.contains("M_INVALID_USERNAME", ignoreCase = true) ||
                raw.contains("invalid or reserved characters", ignoreCase = true) ->
                "Use letters, numbers, dots, hyphens, or underscores for your username."
            raw.contains("M_WEAK_PASSWORD", ignoreCase = true) ||
                raw.contains("stronger password", ignoreCase = true) ->
                "Please choose a stronger password."
            raw.contains("extra signup step", ignoreCase = true) ->
                "This server requires an extra signup step not supported in the app."
            raw.contains("invite code", ignoreCase = true) ||
                raw.contains("registration token", ignoreCase = true) ||
                raw.contains("invite token", ignoreCase = true) ||
                (raw.contains("M_UNAUTHORIZED", ignoreCase = true) && raw.contains("token", ignoreCase = true)) ->
                "That invite code isn't valid or has expired."
            raw.contains("signups are disabled", ignoreCase = true) ||
                (
                    raw.contains("registration", ignoreCase = true) &&
                        (raw.contains("disabled", ignoreCase = true) || raw.contains("closed", ignoreCase = true) || raw.contains("not allowed", ignoreCase = true))
                    ) ->
                "This server isn't accepting new accounts."
            raw.contains("M_LIMIT_EXCEEDED", ignoreCase = true) ||
                raw.contains("too many requests", ignoreCase = true) ||
                raw.contains("429") ->
                "Too many attempts. Wait a moment and try again."
            raw.contains("M_FORBIDDEN", ignoreCase = true) ||
                raw.contains("invalid username", ignoreCase = true) ||
                raw.contains("invalid password", ignoreCase = true) ||
                raw.contains("incorrect password", ignoreCase = true) ||
                raw.contains("wrong password", ignoreCase = true) ||
                raw.contains("user deactivated", ignoreCase = true) ->
                "Incorrect username or password."
            allowOidcUnsupported && (
                raw.contains("oidc", ignoreCase = true) ||
                    raw.contains("oauth", ignoreCase = true) ||
                    raw.contains("msc2965", ignoreCase = true) ||
                    raw.contains("clientregistration", ignoreCase = true) ||
                    raw.contains("browser sign-in unavailable", ignoreCase = true)
                ) ->
                "Browser sign-in isn't supported on this server."
            raw.contains("invalid url", ignoreCase = true) ||
                raw.contains("invalid server", ignoreCase = true) ||
                raw.contains("invalid homeserver", ignoreCase = true) ||
                raw.contains("relative url", ignoreCase = true) ||
                raw.contains("missing host", ignoreCase = true) ->
                "Enter a valid server address."
            raw.contains("dns", ignoreCase = true) ||
                raw.contains("failed to lookup", ignoreCase = true) ||
                raw.contains("no address associated", ignoreCase = true) ->
                "Can't find $target. Check the address and try again."
            raw.contains("connection refused", ignoreCase = true) ->
                "Server refused the connection."
            raw.contains("timed out", ignoreCase = true) ->
                "Timed out reaching $target. Try again."
            raw.contains("http", ignoreCase = true) ||
                raw.contains("error sending request", ignoreCase = true) ||
                raw.contains("certificate", ignoreCase = true) ||
                raw.contains("tls", ignoreCase = true) ||
                raw.contains("ssl", ignoreCase = true) ||
                raw.contains("connection", ignoreCase = true) ->
                "Can't reach $target right now. Check the address and try again."
            else -> fallback
        }
    }

    private fun sanitizeFfiErrorMessage(error: Throwable, fallback: String): String {
        val raw = error.message
            .orEmpty()
            .removePrefix("reason=")
            .removePrefix("authentication failed: ")
            .removePrefix("matrix protocol error: ")
            .removePrefix("protocol error: ")
            .removePrefix("network error: ")
            .trim()
        return when {
            raw.isEmpty() -> fallback
            raw.contains("Incorrect password", ignoreCase = true) -> "Incorrect password"
            raw.contains("browser re-authentication", ignoreCase = true) ->
                "Your server requires signing in through your browser to remove this device"
            raw.contains("extra sign-in step", ignoreCase = true) ->
                "Your server requires an extra sign-in step to remove this device"
            raw.contains("Use Sign out in Settings", ignoreCase = true) ->
                "Use Sign out in Settings to sign out this phone"
            raw.contains("Device name cannot be empty", ignoreCase = true) ->
                "Enter a device name"
            raw.contains("your device is not verified", ignoreCase = true) ->
                "Verify this device in Settings first"
            raw.contains("already in the room", ignoreCase = true) ||
                raw.contains("already invited", ignoreCase = true) ->
                "Already in this chat"
            raw.contains("M_FORBIDDEN", ignoreCase = true) ||
                raw.contains("not allowed", ignoreCase = true) ||
                raw.contains("permission", ignoreCase = true) ->
                "You don't have permission to do that"
            raw.contains("user not found", ignoreCase = true) ||
                raw.contains("no such user", ignoreCase = true) ||
                raw.contains("unknown user", ignoreCase = true) ||
                (raw.contains("M_NOT_FOUND", ignoreCase = true) && raw.contains("user", ignoreCase = true)) ->
                "User not found"
            raw.contains("http", ignoreCase = true) ||
                raw.contains("dns", ignoreCase = true) ||
                raw.contains("timed out", ignoreCase = true) ||
                raw.contains("connection", ignoreCase = true) ->
                "Couldn't reach your server. Check your connection and try again."
            else -> fallback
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
            File(ctx.cacheDir, "opened_files"),
            File(ctx.cacheDir, "camera_captures"),
            File(ctx.cacheDir, "custom_stickers"),
            File(ctx.cacheDir, "downloaded_gifs"),
            File(ctx.cacheDir, "voice_notes"),
            File(ctx.cacheDir, "voice_recordings"),
            File(ctx.cacheDir, "video_notes"),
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
            File(ctx.cacheDir, "opened_files"),
            File(ctx.cacheDir, "camera_captures"),
            File(ctx.cacheDir, "custom_stickers"),
            File(ctx.cacheDir, "downloaded_gifs"),
            File(ctx.cacheDir, "voice_notes"),
            File(ctx.cacheDir, "voice_recordings"),
            File(ctx.cacheDir, "video_notes"),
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
        cancelPendingOidcLogin()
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
        sessionChangeSubscription?.cancel()
        sessionChangeSubscription = null
        dismissedVerificationFlowIds.clear()
        pendingMuteOverrides.clear()
        muteMutexByRoom.clear()
        _activeVerification.value = null
        _deviceVerificationState.value = "Unknown"
        _ownProfile.value = null
        _callHistory.value = persistentListOf()
        _spaces.value = persistentListOf()
        roomObserveJobs.values.forEach { it.cancel() }
        roomObserveJobs.clear()
        timelineSubscriptions.values.forEach { it.cancel() }
        timelineSubscriptions.clear()
        pinnedSubscriptions.values.forEach { it.cancel() }
        pinnedSubscriptions.clear()
        paginationLocks.clear()
        reachedStartRooms.clear()
        threadObserveJobs.values.forEach { it.cancel() }
        threadObserveJobs.clear()
        threadSubscriptions.values.forEach { it.cancel() }
        threadSubscriptions.clear()
        threadPaginationLocks.clear()
        reachedStartThreads.clear()

        val sessionToStop = liveSession
        val inMemoryPushEndpoint = pendingPushEndpoint
        val callRoomsToLeave = buildSet {
            activeCallMembershipRoomId?.takeIf { it.isNotBlank() }?.let(::add)
            addAll(pendingCallMembershipRooms)
        }
        activeCallMembershipRoomId = null
        pendingCallMembershipRooms.clear()
        activeCallJoinJob?.cancel()
        activeCallJoinJob = null
        val signOutJob = scope.launch(start = CoroutineStart.LAZY) {
            sessionRestoreLock.withLock {
                abortPendingOidcLoginLocked()
                val store = secureStore
                val pushEndpointToRemove = store?.loadPushEndpoint() ?: inMemoryPushEndpoint
                // Wipe stored session immediately on IO before network teardown
                store?.clearSession()
                try {
                    withTimeoutOrNull(2_000L) {
                        callMembershipLock.withLock {
                            for (roomId in callRoomsToLeave) {
                                sessionToStop?.leaveCallMembership(roomId)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "leaveCallMembership during signOut failed: ${e.message}")
                }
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
                    // Wait for any in-flight call history / expression library / draft / pref writes before wiping storage
                    callHistoryLock.withLock { }
                    expressionLibraryLock.withLock { }
                    draftsLock.withLock { }
                    linkPreviewPrefLock.withLock { }
                    // Always wipe all persisted account data before any subsequent login/register can run
                    // (loginWithPassword/registerWithToken/restore join pendingSignOutJob first).
                    store?.clearAllData()
                }
            }
        }
        pendingSignOutJob = signOutJob

        draftsPersistJob?.cancel()
        draftsPersistJob = null
        pendingPushEndpoint = null
        liveSession = null
        _rooms.value = persistentListOf()
        _typingByRoom.value = persistentMapOf()
        _pinnedEventIdsByRoom.value = persistentMapOf()
        _draftsByRoom.value = persistentMapOf()
        _linkPreviewsEnabled.value = false
        clearLinkPreviewCache()
        _mutedRoomIds.value = emptySet()
        _appLockEnabled.value = false
        _stickerPacks.value = seedStickerPacks()
        _recentStickers.value = persistentListOf()
        _favoriteStickers.value = persistentListOf()
        _savedGifs.value = persistentListOf()
        gifSearchPrefs = GifSearchPrefs()
        _gifSearchConfig.value = GifSearchConfigUi()
        lastStickerPackRoomsSignature.set(null)
        _pushStatus.update { it.copy(registered = false, statusDetail = "Signed out") }
        recomputeFolders(emptyList())
        timelines.clear()
        threadTimelines.clear()
        synchronized(lottieStickerCache) {
            lottieStickerCache.clear()
            lottieStickerCacheChars = 0L
        }
        _syncStatus.value = SyncStatusUi.Idle
        _authError.value = null
        _authState.value = AuthState.NeedsLogin
        signOutJob.start()
    }

    private fun activateLiveSession(session: FfiMatrixSession) {
        liveSession = session
        paginationLocks.clear()
        reachedStartRooms.clear()
        threadPaginationLocks.clear()
        reachedStartThreads.clear()
        clearLinkPreviewCache()
        _linkPreviewsEnabled.value = secureStore?.loadLinkPreviewsEnabled() ?: false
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

        // Persist automatically rotated OAuth 2.0 / refreshable tokens immediately into Keystore.
        // Subscribe BEFORE starting background sync so an immediate refresh/UnknownToken on the
        // first sync is never missed, and dispatch invalidation off the Rust Tokio worker thread.
        val sessionGen = signOutGeneration.get()
        val invalidatedOnce = AtomicBoolean(false)
        sessionChangeSubscription?.cancel()
        sessionChangeSubscription = session.subscribeSessionChanges(
            object : FfiSessionChangeListener {
                override fun onTokensRefreshed(sessionJson: String) {
                    if (liveSession !== session) return
                    scope.launch {
                        sessionRestoreLock.withLock {
                            if (liveSession === session && signOutGeneration.get() == sessionGen) {
                                // Re-export under lock so out-of-order refresh callbacks never overwrite newer tokens
                                val latestJson = runCatching { session.exportSessionJson() }.getOrNull() ?: sessionJson
                                secureStore?.saveSessionJson(latestJson)
                            }
                        }
                    }
                }

                override fun onSessionInvalidated() {
                    if (liveSession !== session) return
                    if (!invalidatedOnce.compareAndSet(false, true)) return
                    scope.launch {
                        if (liveSession === session && signOutGeneration.get() == sessionGen) {
                            _notices.tryEmit("Session expired. Please sign in again.")
                            signOut()
                        }
                    }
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
                override fun onRoomsUpdated(rooms: List<FfiRoomSummary>, spaces: List<FfiSpaceSummary>) {
                    if (liveSession !== session) return
                    val mappedSpaces = spaces.map { it.toUi() }.toImmutableList()
                    val serverMuted = HashSet<String>()
                    val mapped = rooms.map { summary ->
                        val ui = summary.toUi()
                        val effectiveMuted = pendingMuteOverrides[ui.roomId]?.second ?: ui.isMuted
                        if (effectiveMuted) serverMuted.add(ui.roomId)
                        if (effectiveMuted != ui.isMuted) ui.copy(isMuted = effectiveMuted) else ui
                    }.toImmutableList()
                    _spaces.value = mappedSpaces
                    _rooms.value = mapped
                    val joinedIdsSig = mapped.asSequence()
                        .filterNot { it.isInvited }
                        .map { it.roomId }
                        .sorted()
                        .joinToString(",")
                    if (lastStickerPackRoomsSignature.getAndSet(joinedIdsSig) != joinedIdsSig) {
                        scope.launch { loadMatrixRoomStickerPacks(session, sessionGen) }
                    }
                    if (_mutedRoomIds.value != serverMuted) {
                        _mutedRoomIds.value = serverMuted
                        val mutedCopy = serverMuted.toSet()
                        scope.launch {
                            sessionRestoreLock.withLock {
                                if (liveSession === session && signOutGeneration.get() == sessionGen) {
                                    secureStore?.saveMutedRoomIds(mutedCopy)
                                }
                            }
                        }
                    }
                    recomputeFolders(mapped, mappedSpaces)
                }
            },
        )

        typingSubscription?.cancel()
        typingSubscription = session.subscribeTyping(
            object : FfiTypingListener {
                override fun onTypingChanged(roomId: String, typingNames: List<String>) {
                    _typingByRoom.update { current ->
                        if (typingNames.isEmpty()) {
                            (current - roomId).toImmutableMap()
                        } else {
                            (current + (roomId to typingNames.toImmutableList())).toImmutableMap()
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

        val initGen = signOutGeneration.get()
        scope.launch {
            loadCustomStickerPacks(session, initGen)
            loadMatrixRoomStickerPacks(session, initGen)
            loadExpressionLibrary(session, initGen)
            loadOwnProfileInternal(session)
            val savedCalls = secureStore?.loadCallHistoryJson()
            val savedDrafts = secureStore?.loadDraftsJson()
            if (liveSession === session && signOutGeneration.get() == initGen) {
                _callHistory.value = CallHistoryCodec.decode(savedCalls).toImmutableList()
                val decodedDrafts = DraftCodec.decode(savedDrafts)
                if (decodedDrafts.isNotEmpty()) {
                    _draftsByRoom.update { current ->
                        // Preserve any drafts typed during initial restore while merging persisted ones
                        DraftCodec.normalize(decodedDrafts + current).toImmutableMap()
                    }
                }
            }
        }
        _authState.value = AuthState.Live(session.userId() ?: "@user")
    }

    private suspend fun loadOwnProfileInternal(session: FfiMatrixSession) {
        try {
            val profile = session.getOwnProfile()
            if (liveSession === session) {
                _ownProfile.value = OwnProfileUi(
                    userId = profile.userId,
                    displayName = profile.displayName,
                    avatarMxc = profile.avatarMxc,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "getOwnProfile failed: ${e.message}")
        }
    }

    fun refreshOwnProfile() {
        launchWithSession(logOp = "refreshOwnProfile") { session ->
            loadOwnProfileInternal(session)
        }
    }

    suspend fun updateOwnDisplayName(displayName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = liveSession ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        try {
            val clean = displayName.trim()
            session.setOwnDisplayName(clean)
            if (liveSession === session) {
                _ownProfile.update { current ->
                    OwnProfileUi(
                        userId = current?.userId ?: session.userId().orEmpty(),
                        displayName = clean.ifEmpty { null },
                        avatarMxc = current?.avatarMxc,
                    )
                }
                _notices.tryEmit("Display name updated")
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "setOwnDisplayName failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun uploadOwnAvatar(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        val session = liveSession ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val jpeg = mediaTransferManager.prepareAvatarJpeg(context, uri)
            ?: return@withContext Result.failure(IllegalArgumentException("Couldn't read selected photo"))
        try {
            val mxc = session.uploadOwnAvatar(jpeg.absolutePath, "image/jpeg")
            if (liveSession === session) {
                _ownProfile.update { current ->
                    OwnProfileUi(
                        userId = current?.userId ?: session.userId().orEmpty(),
                        displayName = current?.displayName,
                        avatarMxc = mxc,
                    )
                }
                _notices.tryEmit("Profile photo updated")
            }
            Result.success(mxc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "uploadOwnAvatar failed: ${e.message}")
            Result.failure(e)
        } finally {
            jpeg.delete()
        }
    }

    suspend fun removeOwnAvatar(): Result<Unit> = withContext(Dispatchers.IO) {
        val session = liveSession ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        try {
            session.removeOwnAvatar()
            if (liveSession === session) {
                _ownProfile.update { current -> current?.copy(avatarMxc = null) }
                _notices.tryEmit("Profile photo removed")
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "removeOwnAvatar failed: ${e.message}")
            Result.failure(e)
        }
    }

    fun uploadRoomAvatar(context: Context, roomId: String, uri: Uri, onDone: () -> Unit = {}) {
        launchWithSession(noticeOnError = "Couldn't update group photo", logOp = "uploadRoomAvatar") { session ->
            val jpeg = mediaTransferManager.prepareAvatarJpeg(context, uri)
            if (jpeg == null) {
                _notices.tryEmit("Couldn't read selected photo")
                return@launchWithSession
            }
            try {
                session.uploadRoomAvatar(roomId, jpeg.absolutePath, "image/jpeg")
                refreshRoomsSnapshot(session)
                _notices.tryEmit("Group photo updated")
                withContext(Dispatchers.Main) { onDone() }
            } finally {
                jpeg.delete()
            }
        }
    }

    fun recordCallHistory(
        callId: String,
        roomId: String,
        roomName: String,
        isVideo: Boolean,
        direction: CallHistoryDirection,
        durationMs: Long = 0L,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val session = liveSession ?: return
        if (_authState.value !is AuthState.Live) return
        val avatar = _rooms.value.find { it.roomId == roomId }?.avatarMxc
        val entry = CallHistoryEntryUi(
            id = callId.ifBlank { UUID.randomUUID().toString() },
            roomId = roomId,
            roomName = roomName.trim().ifBlank { "Chat" },
            avatarMxc = avatar,
            isVideo = isVideo,
            direction = direction,
            timestampMs = timestampMs,
            durationMs = durationMs.coerceAtLeast(0L),
        )
        _callHistory.update { current ->
            CallHistoryCodec.append(current, entry).toImmutableList()
        }
        scope.launch {
            callHistoryLock.withLock {
                if (liveSession !== session) return@withLock
                val latest = _callHistory.value
                secureStore?.saveCallHistoryJson(CallHistoryCodec.encode(latest))
            }
        }
    }

    fun clearCallHistory() {
        val session = liveSession
        _callHistory.value = persistentListOf()
        scope.launch {
            callHistoryLock.withLock {
                if (liveSession === session) {
                    secureStore?.saveCallHistoryJson("")
                }
            }
        }
        _notices.tryEmit("Call history cleared")
    }

    fun markRoomAsReadNow(roomId: String) {
        _rooms.update { list ->
            val updated = list.map {
                if (it.roomId == roomId) it.copy(unreadCount = 0, highlightCount = 0) else it
            }.toImmutableList()
            recomputeFolders(updated)
            updated
        }
        launchWithSession(logOp = "markRoomAsReadNow") { session ->
            session.markRoomRead(roomId)
        }
    }

    private fun recomputeFolders(
        rooms: List<RoomSummaryUi>,
        spaces: List<SpaceSummaryUi> = _spaces.value,
    ) {
        fun countUnread(predicate: (RoomSummaryUi) -> Boolean): Int =
            rooms.count { !it.isMuted && (it.unreadCount > 0 || it.highlightCount > 0) && predicate(it) }

        val tabs = buildList {
            add(FolderTabUi(FolderId.All, "All", countUnread { true }))
            add(FolderTabUi(FolderId.Direct, "Direct", countUnread { it.isDirect }))
            add(FolderTabUi(FolderId.Groups, "Groups", countUnread { !it.isDirect }))
            add(FolderTabUi(FolderId.Unread, "Unread", countUnread { true }))
            spaces.take(MAX_SPACE_TABS).forEach { space ->
                add(
                    FolderTabUi(
                        id = FolderId.Space(space.spaceId),
                        title = space.displayName,
                        unreadCount = countUnread { space.spaceId in it.parentSpaceIds },
                    ),
                )
            }
        }
        _folders.value = tabs.toImmutableList()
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
                    is FolderId.Space -> folder.spaceId in room.parentSpaceIds
                    is FolderId.Custom -> true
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
        val startGen = signOutGeneration.get()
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

                // Subscribe to live Matrix `m.room.pinned_events` stream (hydrates from server if uncached)
                val pinnedSub = runCatching {
                    session.subscribePinnedEvents(
                        roomId = roomId,
                        listener = object : FfiPinnedEventsListener {
                            override fun onPinnedEventsChanged(roomId: String, eventIds: List<String>) {
                                if (liveSession !== session || signOutGeneration.get() != startGen) return
                                val mapped = eventIds.toImmutableList()
                                _pinnedEventIdsByRoom.update { current ->
                                    if (current[roomId] == mapped) current
                                    else if (mapped.isEmpty()) (current - roomId).toImmutableMap()
                                    else (current + (roomId to mapped)).toImmutableMap()
                                }
                            }
                        },
                    )
                }.getOrNull()
                if (pinnedSub != null) {
                    if (!isActive) {
                        pinnedSub.cancel()
                        return@launch
                    }
                    pinnedSubscriptions.put(roomId, pinnedSub)?.cancel()
                }

                ignoreNonCancellation { session.markRoomRead(roomId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "startObservingRoom($roomId) failed: ${e.message}")
            }
        }
        roomObserveJobs[roomId] = job
    }

    fun pinMessage(roomId: String, eventId: String) {
        val cleanId = eventId.trim()
        if (cleanId.isEmpty()) return
        val session = liveSession
        if (session == null) {
            _pinnedEventIdsByRoom.update { current ->
                val list = current[roomId].orEmpty()
                val next = (list.filterNot { it == cleanId } + cleanId).takeLast(50).toImmutableList()
                (current + (roomId to next)).toImmutableMap()
            }
            _notices.tryEmit("Message pinned")
            return
        }
        if (!cleanId.startsWith("$")) return
        val startGen = signOutGeneration.get()
        scope.launch {
            try {
                val updated = session.pinMessage(roomId, cleanId).toImmutableList()
                if (liveSession === session && signOutGeneration.get() == startGen) {
                    _pinnedEventIdsByRoom.update { current ->
                        if (updated.isEmpty()) (current - roomId).toImmutableMap()
                        else (current + (roomId to updated)).toImmutableMap()
                    }
                    _notices.tryEmit("Message pinned")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "pinMessage($roomId) failed: ${e.message}")
                if (liveSession === session && signOutGeneration.get() == startGen) {
                    val msg = e.message.orEmpty()
                    val forbidden = msg.contains("M_FORBIDDEN", ignoreCase = true) ||
                        msg.contains("403") ||
                        msg.contains("power level", ignoreCase = true) ||
                        msg.contains("permission", ignoreCase = true)
                    _notices.tryEmit(
                        if (forbidden) "You don't have permission to pin messages"
                        else "Couldn't pin message",
                    )
                }
            }
        }
    }

    fun unpinMessage(roomId: String, eventId: String) {
        val cleanId = eventId.trim()
        if (cleanId.isEmpty()) return
        val session = liveSession
        if (session == null) {
            _pinnedEventIdsByRoom.update { current ->
                val next = current[roomId].orEmpty().filterNot { it == cleanId }.toImmutableList()
                if (next.isEmpty()) (current - roomId).toImmutableMap()
                else (current + (roomId to next)).toImmutableMap()
            }
            _notices.tryEmit("Message unpinned")
            return
        }
        if (!cleanId.startsWith("$")) return
        val startGen = signOutGeneration.get()
        scope.launch {
            try {
                val updated = session.unpinMessage(roomId, cleanId).toImmutableList()
                if (liveSession === session && signOutGeneration.get() == startGen) {
                    _pinnedEventIdsByRoom.update { current ->
                        if (updated.isEmpty()) (current - roomId).toImmutableMap()
                        else (current + (roomId to updated)).toImmutableMap()
                    }
                    _notices.tryEmit("Message unpinned")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "unpinMessage($roomId) failed: ${e.message}")
                if (liveSession === session && signOutGeneration.get() == startGen) {
                    val msg = e.message.orEmpty()
                    val forbidden = msg.contains("M_FORBIDDEN", ignoreCase = true) ||
                        msg.contains("403") ||
                        msg.contains("power level", ignoreCase = true) ||
                        msg.contains("permission", ignoreCase = true)
                    _notices.tryEmit(
                        if (forbidden) "You don't have permission to unpin messages"
                        else "Couldn't unpin message",
                    )
                }
            }
        }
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
        pinnedSubscriptions.remove(roomId)?.cancel()
        flushPendingDrafts()
    }

    private fun threadKey(roomId: String, threadRootId: String): String = "$roomId|$threadRootId"

    fun observeThreadTimeline(roomId: String, threadRootId: String): StateFlow<ImmutableList<TimelineRowUi>> {
        val key = threadKey(roomId, threadRootId)
        return threadTimelines.getOrPut(key) {
            val rootRow = timelines[roomId]?.value?.find {
                it.eventId == threadRootId || it.stableId == threadRootId
            }
            MutableStateFlow(
                if (rootRow != null) persistentListOf(rootRow) else persistentListOf(),
            )
        }.asStateFlow()
    }

    fun startObservingThread(roomId: String, threadRootId: String) {
        val key = threadKey(roomId, threadRootId)
        val flow = threadTimelines.getOrPut(key) {
            val rootRow = timelines[roomId]?.value?.find {
                it.eventId == threadRootId || it.stableId == threadRootId
            }
            MutableStateFlow(if (rootRow != null) persistentListOf(rootRow) else persistentListOf())
        }
        val session = liveSession ?: return
        if (!threadRootId.startsWith("$")) return
        val startGen = signOutGeneration.get()
        threadObserveJobs.remove(key)?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val sub = session.subscribeThreadTimeline(
                    roomId = roomId,
                    threadRootId = threadRootId,
                    listener = object : FfiTimelineListener {
                        override fun onTimelineUpdated(rows: List<FfiTimelineRow>) {
                            if (liveSession !== session || signOutGeneration.get() != startGen) return
                            flow.value = rows.map { it.toUi() }.toImmutableList()
                        }
                    },
                )
                if (!isActive || liveSession !== session || signOutGeneration.get() != startGen) {
                    sub.cancel()
                    return@launch
                }
                threadSubscriptions.put(key, sub)?.cancel()
                // Re-check after insert in case signOut/stopObservingThread raced right after put
                if (!isActive || liveSession !== session || signOutGeneration.get() != startGen) {
                    threadSubscriptions.remove(key, sub)
                    sub.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "startObservingThread($roomId, $threadRootId) failed: ${e.message}")
            }
        }
        threadObserveJobs[key] = job
        job.start()
    }

    fun stopObservingThread(roomId: String, threadRootId: String) {
        val key = threadKey(roomId, threadRootId)
        threadObserveJobs.remove(key)?.cancel()
        threadSubscriptions.remove(key)?.cancel()
    }

    fun paginateOlderThreadMessages(roomId: String, threadRootId: String, limit: Int = 30) {
        val session = liveSession ?: return
        if (!threadRootId.startsWith("$")) return
        val key = threadKey(roomId, threadRootId)
        if (reachedStartThreads.contains(key)) return
        val lock = threadPaginationLocks.getOrPut(key) { Mutex() }
        val startGen = signOutGeneration.get()
        scope.launch {
            if (!lock.tryLock()) return@launch
            try {
                val reachedStart = session.paginateThreadBackwards(
                    roomId = roomId,
                    threadRootId = threadRootId,
                    limit = limit.coerceIn(1, 200).toUShort(),
                )
                if (reachedStart && liveSession === session && signOutGeneration.get() == startGen) {
                    reachedStartThreads.add(key)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "paginateOlderThreadMessages($roomId, $threadRootId) failed: ${e.message}")
            } finally {
                lock.unlock()
            }
        }
    }

    fun sendThreadTextOptimistic(
        roomId: String,
        threadRootId: String,
        body: String,
        replyTo: ReplyPreviewUi? = null,
    ) {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        val session = liveSession
        if (session == null) {
            val key = threadKey(roomId, threadRootId)
            val newRow = TimelineRowUi(
                stableId = "local:${UUID.randomUUID()}",
                eventId = "local:${UUID.randomUUID()}",
                senderName = "You",
                isOwn = true,
                timeLabel = "now",
                dateGroupLabel = "Today",
                sendState = SendStateUi.Sent,
                showSenderHeader = false,
                replyTo = replyTo,
                threadRootId = threadRootId,
                content = MessageContentUi.Text(
                    plainBody = trimmed,
                    spans = persistentListOf(StyledSpanUi(trimmed, SpanKindUi.Plain)),
                ),
            )
            threadTimelines.getOrPut(key) { MutableStateFlow(persistentListOf()) }.update { cur ->
                (listOf(newRow) + cur).toImmutableList()
            }
            timelines[roomId]?.update { rows ->
                rows.map { row ->
                    if (row.eventId == threadRootId || row.stableId == threadRootId) {
                        val nextCount = (row.threadSummary?.replyCount ?: 0) + 1
                        row.copy(
                            threadSummary = dev.chat.core.rust.model.ThreadSummaryUi(
                                replyCount = nextCount,
                                latestSenderName = "You",
                                latestSnippet = trimmed,
                            ),
                        )
                    } else {
                        row
                    }
                }.toImmutableList()
            }
            return
        }
        if (!threadRootId.startsWith("$")) return
        val replyId = replyTo?.eventId?.takeIf { it.startsWith("$") }
        launchWithSession(noticeOnError = "Couldn't send thread reply", logOp = "sendThreadText") { live ->
            live.sendThreadText(roomId, threadRootId, trimmed, replyId)
        }
    }

    fun toggleThreadReaction(roomId: String, threadRootId: String, eventId: String, emoji: String) {
        if (!eventId.startsWith("$") || !threadRootId.startsWith("$")) return
        launchWithSession(noticeOnError = "Couldn't update reaction", logOp = "toggleThreadReaction") { session ->
            session.toggleThreadReaction(roomId, threadRootId, eventId, emoji)
        }
    }

    fun editThreadMessage(roomId: String, threadRootId: String, eventId: String, newBody: String) {
        val trimmed = newBody.trim()
        if (trimmed.isEmpty()) return
        val session = liveSession
        if (session == null) {
            threadTimelines[threadKey(roomId, threadRootId)]?.update { rows ->
                rows.map { row ->
                    if (row.eventId == eventId || row.stableId == eventId) {
                        row.copy(
                            content = MessageContentUi.Text(
                                plainBody = trimmed,
                                spans = persistentListOf(StyledSpanUi(trimmed, SpanKindUi.Plain)),
                                isEdited = true,
                            ),
                        )
                    } else {
                        row
                    }
                }.toImmutableList()
            }
            return
        }
        if (!eventId.startsWith("$") || !threadRootId.startsWith("$")) return
        launchWithSession(noticeOnError = "Couldn't edit message", logOp = "editThreadMessage") { live ->
            live.editThreadText(roomId, threadRootId, eventId, trimmed)
        }
    }

    fun deleteThreadMessage(roomId: String, threadRootId: String, eventId: String) {
        if (!eventId.startsWith("$") || !threadRootId.startsWith("$")) return
        launchWithSession(noticeOnError = "Couldn't delete message", logOp = "deleteThreadMessage") { session ->
            session.redactThreadMessage(roomId, threadRootId, eventId, null)
        }
    }

    fun createPoll(
        roomId: String,
        question: String,
        options: List<String>,
        maxSelections: Int = 1,
        isDisclosed: Boolean = true,
        threadRootId: String? = null,
    ) {
        val cleanQuestion = question.trim().take(300)
        val cleanOptions = options.map { it.trim().take(200) }.filter { it.isNotEmpty() }.take(20)
        if (cleanQuestion.isEmpty() || cleanOptions.size < 2) {
            _notices.tryEmit("Add a question and at least two options")
            return
        }
        val clampedMax = maxSelections.coerceIn(1, cleanOptions.size)
        val session = liveSession
        if (session == null) {
            val pollId = "local_poll:${UUID.randomUUID()}"
            val pollRow = TimelineRowUi(
                stableId = pollId,
                eventId = pollId,
                senderName = "You",
                isOwn = true,
                timeLabel = "now",
                dateGroupLabel = "Today",
                sendState = SendStateUi.Sent,
                showSenderHeader = false,
                threadRootId = threadRootId,
                content = MessageContentUi.Poll(
                    question = cleanQuestion,
                    isDisclosed = isDisclosed,
                    maxSelections = clampedMax,
                    options = cleanOptions.mapIndexed { idx, text ->
                        dev.chat.core.rust.model.PollOptionUi(
                            id = "opt_${idx + 1}",
                            text = text,
                            voteCount = 0,
                            selectedByMe = false,
                        )
                    }.toImmutableList(),
                    totalVotes = 0,
                    isEnded = false,
                    isEdited = false,
                ),
            )
            if (threadRootId != null) {
                threadTimelines.getOrPut(threadKey(roomId, threadRootId)) { MutableStateFlow(persistentListOf()) }
                    .update { (listOf(pollRow) + it).toImmutableList() }
            } else {
                timelines.getOrPut(roomId) { MutableStateFlow(seedTimeline(roomId)) }
                    .update { (listOf(pollRow) + it).toImmutableList() }
            }
            return
        }
        launchWithSession(noticeOnError = "Couldn't create poll", logOp = "createPoll") { live ->
            live.sendPoll(
                roomId = roomId,
                question = cleanQuestion,
                options = cleanOptions,
                maxSelections = clampedMax.toUInt(),
                isDisclosed = isDisclosed,
                threadRootId = threadRootId?.takeIf { it.startsWith("$") },
            )
        }
    }

    fun votePoll(
        roomId: String,
        pollEventId: String,
        selectedOptionIds: List<String>,
        threadRootId: String? = null,
    ) {
        val session = liveSession
        if (session == null) {
            val selectedSet = selectedOptionIds.toSet()
            val updateRows: (ImmutableList<TimelineRowUi>) -> ImmutableList<TimelineRowUi> = { rows ->
                rows.map { row ->
                    val content = row.content
                    if ((row.eventId == pollEventId || row.stableId == pollEventId) &&
                        content is MessageContentUi.Poll && !content.isEnded
                    ) {
                        val updatedOpts = content.options.map { opt ->
                            val wasSelected = opt.selectedByMe
                            val nowSelected = opt.id in selectedSet
                            val nextCount = when {
                                !content.isDisclosed -> 0
                                wasSelected == nowSelected -> opt.voteCount
                                nowSelected -> opt.voteCount + 1
                                else -> (opt.voteCount - 1).coerceAtLeast(0)
                            }
                            opt.copy(voteCount = nextCount, selectedByMe = nowSelected)
                        }.toImmutableList()
                        val anyMine = updatedOpts.any { it.selectedByMe }
                        val hadMine = content.options.any { it.selectedByMe }
                        val nextTotal = when {
                            !content.isDisclosed -> 0
                            anyMine == hadMine -> content.totalVotes
                            anyMine -> content.totalVotes + 1
                            else -> (content.totalVotes - 1).coerceAtLeast(0)
                        }
                        row.copy(content = content.copy(options = updatedOpts, totalVotes = nextTotal))
                    } else {
                        row
                    }
                }.toImmutableList()
            }
            if (threadRootId != null) {
                threadTimelines[threadKey(roomId, threadRootId)]?.update(updateRows)
            } else {
                timelines[roomId]?.update(updateRows)
            }
            return
        }
        if (!pollEventId.startsWith("$")) return
        launchWithSession(noticeOnError = "Couldn't submit vote", logOp = "votePoll") { live ->
            live.votePoll(
                roomId = roomId,
                pollStartEventId = pollEventId,
                selectedOptionIds = selectedOptionIds,
                threadRootId = threadRootId?.takeIf { it.startsWith("$") },
            )
        }
    }

    fun endPoll(
        roomId: String,
        pollEventId: String,
        summaryText: String = "",
        threadRootId: String? = null,
    ) {
        val session = liveSession
        if (session == null) {
            val updateRows: (ImmutableList<TimelineRowUi>) -> ImmutableList<TimelineRowUi> = { rows ->
                rows.map { row ->
                    val content = row.content
                    if ((row.eventId == pollEventId || row.stableId == pollEventId) &&
                        content is MessageContentUi.Poll
                    ) {
                        row.copy(content = content.copy(isEnded = true))
                    } else {
                        row
                    }
                }.toImmutableList()
            }
            if (threadRootId != null) {
                threadTimelines[threadKey(roomId, threadRootId)]?.update(updateRows)
            } else {
                timelines[roomId]?.update(updateRows)
            }
            _notices.tryEmit("Poll closed")
            return
        }
        if (!pollEventId.startsWith("$")) return
        launchWithSession(noticeOnError = "Couldn't end poll", logOp = "endPoll") { live ->
            live.endPoll(
                roomId = roomId,
                pollStartEventId = pollEventId,
                summaryText = summaryText,
                threadRootId = threadRootId?.takeIf { it.startsWith("$") },
            )
            if (liveSession === live) _notices.tryEmit("Poll closed")
        }
    }

    fun updateRoomDraft(roomId: String, text: String) {
        val state = _authState.value
        if (state !is AuthState.Live && state !is AuthState.OfflineDemo) return
        val cleanRoom = roomId.trim()
        if (cleanRoom.isEmpty()) return
        val normalized = if (text.isBlank()) null else text.take(4_000)
        var changed = false
        _draftsByRoom.update { current ->
            val existing = current[cleanRoom]
            if (existing == normalized) {
                current
            } else {
                changed = true
                if (normalized == null) {
                    (current - cleanRoom).toImmutableMap()
                } else {
                    DraftCodec.normalize((current - cleanRoom) + (cleanRoom to normalized)).toImmutableMap()
                }
            }
        }
        if (!changed) return
        persistDraftsDebounced()
    }

    fun clearRoomDraft(roomId: String) {
        updateRoomDraft(roomId, "")
    }

    fun flushPendingDrafts() {
        val session = liveSession ?: return
        val pending = draftsPersistJob ?: return
        if (!pending.isActive) return
        val startGen = signOutGeneration.get()
        pending.cancel()
        draftsPersistJob = scope.launch {
            draftsLock.withLock {
                if (liveSession !== session || signOutGeneration.get() != startGen) return@withLock
                val snapshot = _draftsByRoom.value
                secureStore?.saveDraftsJson(DraftCodec.encode(snapshot))
            }
        }
    }

    private fun persistDraftsDebounced() {
        val session = liveSession ?: return
        val startGen = signOutGeneration.get()
        draftsPersistJob?.cancel()
        draftsPersistJob = scope.launch {
            kotlinx.coroutines.delay(350L)
            draftsLock.withLock {
                if (liveSession !== session || signOutGeneration.get() != startGen) return@withLock
                val snapshot = _draftsByRoom.value
                secureStore?.saveDraftsJson(DraftCodec.encode(snapshot))
            }
        }
    }

    /**
     * Loads older message history when the user scrolls near the top of a chat.
     * Debounced per-room via [paginationLocks] and stops once [reachedStartRooms] is hit.
     */
    fun paginateOlderMessages(roomId: String, pageSize: Int = 40) {
        if (roomId in reachedStartRooms) return
        val startGen = signOutGeneration.get()
        val session = liveSession ?: return
        val lock = paginationLocks.computeIfAbsent(roomId) { Mutex() }
        if (!lock.tryLock()) return
        try {
            scope.launch {
                try {
                    if (liveSession === session && signOutGeneration.get() == startGen && roomId !in reachedStartRooms) {
                        val hitStart = session.paginateBackwards(roomId, pageSize.toUShort())
                        if (liveSession === session && signOutGeneration.get() == startGen && hitStart) {
                            reachedStartRooms.add(roomId)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "paginateOlderMessages($roomId) failed: ${e.message}")
                } finally {
                    lock.unlock()
                }
            }
        } catch (t: Throwable) {
            lock.unlock()
            throw t
        }
    }

    /**
     * Paginates one page backward and awaits completion, serializing with any in-flight scroll
     * pagination for [roomId] so callers never miss an already-running page load.
     */
    suspend fun paginateOlderMessagesAndAwait(
        roomId: String,
        pageSize: Int = 50,
    ): PaginateResult {
        if (roomId in reachedStartRooms) return PaginateResult.ReachedStart
        val startGen = signOutGeneration.get()
        val session = liveSession ?: return PaginateResult.Failed
        val lock = paginationLocks.computeIfAbsent(roomId) { Mutex() }
        return lock.withLock {
            if (liveSession !== session || signOutGeneration.get() != startGen) {
                return@withLock PaginateResult.Failed
            }
            if (roomId in reachedStartRooms) return@withLock PaginateResult.ReachedStart
            withContext(Dispatchers.IO) {
                try {
                    val hitStart = session.paginateBackwards(roomId, pageSize.toUShort())
                    if (liveSession === session && signOutGeneration.get() == startGen && hitStart) {
                        reachedStartRooms.add(roomId)
                    }
                    if (hitStart) PaginateResult.ReachedStart else PaginateResult.Paginated
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "paginateOlderMessagesAndAwait($roomId) failed: ${e.message}")
                    PaginateResult.Failed
                }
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

    /**
     * Resolves and safely decompresses a Telegram `.tgs` (gzipped Lottie JSON) or raw Lottie JSON
     * Matrix sticker through Rust's gzip-bomb-protected `ffiDecodeTgsSticker`, caching decoded JSON
     * strings in a bounded RAM LRU (max 32 items / 3M chars) cleared on sign-out.
     */
    suspend fun resolveLottieStickerJson(request: MatrixMediaRequest): String? {
        val encTag = request.encryptedFileJson?.let { sha256ShortHex(it) } ?: "plain"
        val cacheKey = "${request.mxcUri}|$encTag"
        synchronized(lottieStickerCache) {
            lottieStickerCache[cacheKey]?.let { return it }
        }
        val session = liveSession ?: return null
        val file = resolveMediaFile(request) ?: return null
        if (liveSession !== session) return null
        return withContext(Dispatchers.IO) {
            try {
                if (!file.exists() || file.length() <= 0L || file.length() > MAX_LOTTIE_STICKER_BYTES) {
                    return@withContext null
                }
                val bytes = file.readBytes()
                val json = ffiDecodeTgsSticker(bytes)
                if (json.length <= MAX_LOTTIE_CACHE_CHARS) {
                    synchronized(lottieStickerCache) {
                        if (liveSession !== session) return@synchronized
                        lottieStickerCache.remove(cacheKey)?.let { prev ->
                            lottieStickerCacheChars -= prev.length
                        }
                        val iter = lottieStickerCache.entries.iterator()
                        while (iter.hasNext() &&
                            (lottieStickerCache.size >= MAX_LOTTIE_CACHE_ENTRIES ||
                                lottieStickerCacheChars + json.length > MAX_LOTTIE_CACHE_CHARS)
                        ) {
                            val oldest = iter.next()
                            lottieStickerCacheChars -= oldest.value.length
                            iter.remove()
                        }
                        lottieStickerCache[cacheKey] = json
                        lottieStickerCacheChars += json.length
                    }
                }
                json
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun sha256ShortHex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(16) {
            for (i in 0 until 8) {
                val b = digest[i].toInt() and 0xFF
                append(HEX_CHARS[b ushr 4])
                append(HEX_CHARS[b and 0x0F])
            }
        }
    }

    fun sendStickerOptimistic(roomId: String, sticker: StickerUi, packName: String) {
        recordRecentStickerInternal(sticker)
        if (liveSession != null) {
            val isRemoteMxc = sticker.mxcUri.startsWith("mxc://") &&
                !sticker.mxcUri.startsWith("mxc://local/")
            launchWithSession(noticeOnError = "Couldn't send sticker", logOp = "sendSticker") { session ->
                if (isRemoteMxc && !sticker.encryptedFileJson.isNullOrBlank()) {
                    // Decrypt saved E2EE sticker locally and re-encrypt fresh for the target room
                    val localFile = resolveMediaFile(
                        MatrixMediaRequest(
                            mxcUri = sticker.mxcUri,
                            encryptedFileJson = sticker.encryptedFileJson,
                            isThumbnail = false,
                        ),
                    )
                    if (localFile != null) {
                        session.sendStickerFile(
                            roomId = roomId,
                            body = sticker.label.ifBlank { sticker.emoji },
                            filePath = localFile.absolutePath,
                            mimeType = sticker.mimeType.ifBlank { "image/png" },
                            width = 512u,
                            height = 512u,
                        )
                    } else {
                        _notices.tryEmit("Couldn't load saved sticker")
                    }
                } else if (isRemoteMxc) {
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
                encryptedFileJson = sticker.encryptedFileJson,
                isAnimated = sticker.isAnimated,
                isLottieTgs = sticker.isLottieTgs,
                mimeType = sticker.mimeType,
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
                    avatarMxc = details.avatarMxc,
                    topic = details.topic,
                    inviteLink = details.inviteLink,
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
        val nextMuted = roomId !in _mutedRoomIds.value
        val session = liveSession
        val startGen = signOutGeneration.get()
        val token = muteOverrideSeq.incrementAndGet()
        if (session != null) {
            pendingMuteOverrides[roomId] = token to nextMuted
        }
        _mutedRoomIds.update { set -> if (nextMuted) set + roomId else set - roomId }
        val mutedSnapshot = _mutedRoomIds.value
        _rooms.update { list ->
            list.map { if (it.roomId == roomId) it.copy(isMuted = nextMuted) else it }.toImmutableList()
        }
        recomputeFolders(_rooms.value)

        if (session == null) {
            scope.launch { secureStore?.saveMutedRoomIds(mutedSnapshot) }
            return
        }
        scope.launch {
            val roomMutex = muteMutexByRoom.computeIfAbsent(roomId) { Mutex() }
            roomMutex.withLock {
                // Skip superseded intermediate taps; only apply the user's latest desired state
                if (liveSession !== session ||
                    signOutGeneration.get() != startGen ||
                    pendingMuteOverrides[roomId]?.first != token
                ) {
                    return@withLock
                }
                sessionRestoreLock.withLock {
                    if (liveSession === session && signOutGeneration.get() == startGen) {
                        secureStore?.saveMutedRoomIds(_mutedRoomIds.value)
                    }
                }
                try {
                    session.setRoomMuted(roomId, nextMuted)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "setRoomMuted($roomId, $nextMuted) failed: ${e.message}")
                    if (liveSession === session &&
                        signOutGeneration.get() == startGen &&
                        pendingMuteOverrides[roomId]?.first == token
                    ) {
                        val reverted = !nextMuted
                        _mutedRoomIds.update { set -> if (reverted) set + roomId else set - roomId }
                        val revertedSnapshot = _mutedRoomIds.value
                        _rooms.update { list ->
                            list.map { if (it.roomId == roomId) it.copy(isMuted = reverted) else it }.toImmutableList()
                        }
                        recomputeFolders(_rooms.value)
                        sessionRestoreLock.withLock {
                            if (liveSession === session && signOutGeneration.get() == startGen) {
                                secureStore?.saveMutedRoomIds(revertedSnapshot)
                            }
                        }
                        _notices.tryEmit("Couldn't update mute setting")
                    }
                } finally {
                    pendingMuteOverrides.remove(roomId, token to nextMuted)
                }
            }
        }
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
            if (liveSession === session) {
                _notices.tryEmit("Member removed")
                withContext(Dispatchers.Main) { onDone() }
            }
        }
    }

    fun banMemberFromRoom(roomId: String, userId: String, onDone: () -> Unit = {}) {
        launchWithSession(noticeOnError = "Couldn't ban member", logOp = "banMember") { session ->
            session.banMember(roomId, userId, null)
            if (liveSession === session) {
                _notices.tryEmit("Member banned")
                withContext(Dispatchers.Main) { onDone() }
            }
        }
    }

    fun setMemberPowerLevel(
        roomId: String,
        userId: String,
        powerLevel: Long,
        onDone: () -> Unit = {},
    ) {
        launchWithSession(noticeOnError = "Couldn't update role", logOp = "setMemberPowerLevel") { session ->
            session.setMemberPowerLevel(roomId, userId, powerLevel)
            if (liveSession === session) {
                _notices.tryEmit(if (powerLevel >= 50L) "Updated role to moderator" else "Updated role to member")
                withContext(Dispatchers.Main) { onDone() }
            }
        }
    }

    fun leaveRoom(roomId: String, onLeft: () -> Unit = {}) {
        clearRoomDraft(roomId)
        stopObservingRoom(roomId)
        val threadPrefix = "$roomId|"
        threadObserveJobs.keys.filter { it.startsWith(threadPrefix) }.forEach { key ->
            threadObserveJobs.remove(key)?.cancel()
        }
        threadSubscriptions.keys.filter { it.startsWith(threadPrefix) }.forEach { key ->
            threadSubscriptions.remove(key)?.cancel()
        }
        threadTimelines.keys.filter { it.startsWith(threadPrefix) }.forEach { key ->
            threadTimelines.remove(key)
        }
        threadPaginationLocks.keys.filter { it.startsWith(threadPrefix) }.forEach { key ->
            threadPaginationLocks.remove(key)
        }
        reachedStartThreads.removeIf { it.startsWith(threadPrefix) }
        timelines.remove(roomId)
        paginationLocks.remove(roomId)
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
        val session = liveSession
        val startGen = signOutGeneration.get()
        scope.launch {
            try {
                val prepared = mediaTransferManager.prepareCustomStickerPng(context, uri, shape)
                if (prepared == null) {
                    _notices.tryEmit("Couldn't read image for sticker")
                    return@launch
                }
                val (pngFile, _, _) = prepared
                val mxcUri = try {
                    if (session != null) {
                        if (liveSession !== session || signOutGeneration.get() != startGen) return@launch
                        session.uploadMediaFile(pngFile.absolutePath, "image/png")
                    } else {
                        pngFile.toURI().toString()
                    }
                } finally {
                    if (session != null) pngFile.delete()
                }
                if (session != null && (liveSession !== session || signOutGeneration.get() != startGen)) {
                    return@launch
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
                if (session != null && liveSession === session && signOutGeneration.get() == startGen) {
                    persistCustomStickerPacks(updatedCustomPacks)
                }
                _notices.tryEmit("Added \"$cleanLabel\" to $packName")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emitNotice("Couldn't save custom sticker", e)
            }
        }
    }

    fun createCustomStickerPack(displayName: String, iconEmoji: String): String {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) return "my_stickers"
        val packId = "custom_pack_${System.currentTimeMillis()}"
        var updatedCustomPacks: List<StickerPackUi> = emptyList()
        _stickerPacks.update { current ->
            val next = StickerPackStore.createPack(current, packId, cleanName, iconEmoji)
            updatedCustomPacks = next.filter { it.isCustom }
            next
        }
        scope.launch { persistCustomStickerPacks(updatedCustomPacks) }
        return packId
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

    fun deleteCustomStickerPack(packId: String) {
        var updatedCustomPacks: List<StickerPackUi> = emptyList()
        _stickerPacks.update { current ->
            val next = StickerPackStore.deletePack(current, packId)
            updatedCustomPacks = next.filter { it.isCustom }
            next
        }
        scope.launch { persistCustomStickerPacks(updatedCustomPacks) }
    }

    fun toggleFavoriteSticker(sticker: StickerUi) {
        val gen = signOutGeneration.get()
        val (nextFavs, added) = ExpressionLibraryStore.toggleFavoriteSticker(_favoriteStickers.value, sticker)
        _favoriteStickers.value = nextFavs
        persistExpressionLibraryAsync(gen)
        _notices.tryEmit(if (added) "Saved to favorite stickers" else "Removed from favorites")
    }

    fun saveReceivedStickerToFavorites(sticker: MessageContentUi.Sticker) {
        val gen = signOutGeneration.get()
        // Never re-upload encrypted E2EE stickers in plaintext; preserve original mxcUri + encryptedFileJson.
        val ui = StickerUi(
            shortcode = sticker.shortcode.ifBlank { "saved_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}" },
            emoji = sticker.emoji.ifBlank { "✨" },
            label = sticker.shortcode.ifBlank { "Saved sticker" },
            mxcUri = sticker.mxcUri,
            isAnimated = sticker.isAnimated,
            mimeType = sticker.mimeType.ifBlank { "image/png" },
            encryptedFileJson = sticker.encryptedFileJson,
        )
        val existing = _favoriteStickers.value.any { it.stableKey == ui.stableKey }
        if (!existing) {
            val (next, _) = ExpressionLibraryStore.toggleFavoriteSticker(_favoriteStickers.value, ui)
            _favoriteStickers.value = next
            persistExpressionLibraryAsync(gen)
        }
        _notices.tryEmit("Saved to favorite stickers")
    }

    fun saveReceivedGifToLibrary(item: MediaAlbumItemUi) {
        val session = liveSession
        val startGen = signOutGeneration.get()
        if (session == null) {
            val saved = SavedGifUi(
                id = "gif_${System.currentTimeMillis()}",
                mxcUri = item.mxcUri,
                title = item.caption?.take(48).orEmpty().ifBlank { "Saved GIF" },
                aspectRatio = 1.33f,
                isFavorite = true,
                encryptedFileJson = item.encryptedFileJson,
            )
            _savedGifs.update { ExpressionLibraryStore.upsertSavedGif(it, saved) }
            persistExpressionLibraryAsync(startGen)
            _notices.tryEmit("Saved to GIFs")
            return
        }
        launchWithSession(noticeOnError = "Couldn't save GIF", logOp = "saveReceivedGif") { activeSession ->
            val file = resolveMediaFile(
                MatrixMediaRequest(
                    mxcUri = item.mxcUri,
                    encryptedFileJson = item.encryptedFileJson,
                    isThumbnail = false,
                ),
            ) ?: run {
                _notices.tryEmit("Couldn't download GIF to save")
                return@launchWithSession
            }
            if (liveSession !== activeSession || signOutGeneration.get() != startGen) return@launchWithSession
            val (mime, _) = mediaTransferManager.sniffMediaMimeAndExt(file, isVideoHint = false)
            if (mime != "image/gif") {
                _notices.tryEmit("This item isn't an animated GIF")
                return@launchWithSession
            }
            val aspect = readImageAspectRatio(file, fallback = 1.33f)
            // Keep encrypted descriptor intact — never re-upload decrypted E2EE media in plaintext
            val saved = SavedGifUi(
                id = "gif_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
                mxcUri = item.mxcUri,
                title = item.caption?.take(48).orEmpty().ifBlank { "Saved GIF" },
                aspectRatio = aspect,
                isFavorite = true,
                encryptedFileJson = item.encryptedFileJson,
            )
            var persisted = false
            expressionLibraryLock.withLock {
                if (liveSession === session && signOutGeneration.get() == startGen) {
                    _savedGifs.update { ExpressionLibraryStore.upsertSavedGif(it, saved) }
                    writeExpressionLibraryLocked()
                    persisted = true
                }
            }
            if (persisted) {
                _notices.tryEmit("Saved to GIFs")
            }
        }
    }

    fun sendSavedGif(roomId: String, gif: SavedGifUi) {
        val startGen = signOutGeneration.get()
        _savedGifs.update { ExpressionLibraryStore.upsertSavedGif(it, gif) }
        persistExpressionLibraryAsync(startGen)
        launchWithSession(noticeOnError = "Couldn't send GIF", logOp = "sendSavedGif") { session ->
            val file = if (gif.mxcUri.startsWith("file://")) {
                runCatching { File(java.net.URI(gif.mxcUri)) }.getOrNull()?.takeIf { it.exists() && it.length() > 0L }
            } else {
                resolveMediaFile(
                    MatrixMediaRequest(
                        mxcUri = gif.mxcUri,
                        encryptedFileJson = gif.encryptedFileJson,
                        isThumbnail = false,
                    ),
                )
            } ?: run {
                _notices.tryEmit("Couldn't load saved GIF")
                return@launchWithSession
            }
            if (liveSession !== session || signOutGeneration.get() != startGen) return@launchWithSession
            session.sendAttachmentFile(
                roomId = roomId,
                filePath = file.absolutePath,
                mimeType = "image/gif",
                caption = null,
                displayFilename = "${gif.title.ifBlank { "animation" }.take(40)}.gif",
            )
        }
    }

    fun sendDeviceGifUri(context: Context, roomId: String, uri: Uri) {
        val startGen = signOutGeneration.get()
        launchWithSession(noticeOnError = "Couldn't send GIF", logOp = "sendDeviceGif") { session ->
            val staged = mediaTransferManager.copyUriToTempFile(context, uri)
            if (staged == null) {
                _notices.tryEmit("Couldn't read selected GIF (50 MB max)")
                return@launchWithSession
            }
            try {
                val (sniffedMime, _) = mediaTransferManager.sniffMediaMimeAndExt(staged.file, isVideoHint = false)
                if (sniffedMime != "image/gif") {
                    _notices.tryEmit("Please select a GIF file")
                    return@launchWithSession
                }
                val aspect = readImageAspectRatio(staged.file, fallback = 1.33f)
                if (liveSession !== session || signOutGeneration.get() != startGen) return@launchWithSession
                session.sendAttachmentFile(
                    roomId = roomId,
                    filePath = staged.file.absolutePath,
                    mimeType = "image/gif",
                    caption = null,
                    displayFilename = staged.displayName ?: "animation.gif",
                )
                // Save copy only to app-private local storage (wiped on sign-out) — never upload plaintext to server
                expressionLibraryLock.withLock {
                    if (liveSession === session && signOutGeneration.get() == startGen) {
                        val localCopyUri = copyGifToPrivateLibrary(staged.file)
                        if (localCopyUri != null &&
                            liveSession === session &&
                            signOutGeneration.get() == startGen
                        ) {
                            val saved = SavedGifUi(
                                id = "gif_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
                                mxcUri = localCopyUri,
                                title = staged.displayName?.substringBeforeLast('.')?.take(48).orEmpty().ifBlank { "GIF" },
                                aspectRatio = aspect,
                                isFavorite = false,
                            )
                            _savedGifs.update { ExpressionLibraryStore.upsertSavedGif(it, saved) }
                            writeExpressionLibraryLocked()
                        }
                    }
                }
            } finally {
                staged.file.delete()
            }
        }
    }

    fun toggleFavoriteGif(gifId: String) {
        val gen = signOutGeneration.get()
        val (next, added) = ExpressionLibraryStore.toggleFavoriteGif(_savedGifs.value, gifId)
        _savedGifs.value = next
        persistExpressionLibraryAsync(gen)
        _notices.tryEmit(if (added) "Saved to favorite GIFs" else "Removed from favorites")
    }

    fun removeSavedGif(gifId: String) {
        val gen = signOutGeneration.get()
        val removed = _savedGifs.value.find { it.id == gifId }
        _savedGifs.update { ExpressionLibraryStore.removeSavedGif(it, gifId) }
        scope.launch {
            expressionLibraryLock.withLock {
                if (signOutGeneration.get() == gen) {
                    writeExpressionLibraryLocked()
                    if (removed != null && removed.mxcUri.startsWith("file://")) {
                        runCatching { File(java.net.URI(removed.mxcUri)).delete() }
                    }
                }
            }
        }
        _notices.tryEmit("Removed GIF from library")
    }

    fun configureGifSearch(
        enabled: Boolean,
        endpointUrl: String,
        apiKey: String,
        clearApiKey: Boolean = false,
    ) {
        val cleanEndpoint = endpointUrl.trim().ifEmpty { GifSearchConfigUi.DEFAULT_GIF_SEARCH_ENDPOINT }
        val sameEndpoint = cleanEndpoint.equals(gifSearchPrefs.endpointUrl, ignoreCase = true)
        val nextKey = when {
            apiKey.isNotBlank() -> apiKey.trim()
            clearApiKey -> ""
            sameEndpoint -> gifSearchPrefs.apiKey
            else -> ""
        }
        val nextPrefs = GifSearchPrefs(
            enabled = enabled,
            endpointUrl = cleanEndpoint,
            apiKey = nextKey,
        )
        gifSearchPrefs = nextPrefs
        _gifSearchConfig.value = nextPrefs.toUi()
        val gen = signOutGeneration.get()
        scope.launch {
            expressionLibraryLock.withLock {
                if (signOutGeneration.get() == gen) {
                    secureStore?.saveGifSearchPrefsJson(
                        ExpressionLibraryStore.encodeGifSearchPrefs(gifSearchPrefs),
                    )
                }
            }
        }
    }

    private fun sha256Hex(input: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    suspend fun resolveRemoteGifPreviewFile(url: String): File? {
        if (!gifSearchPrefs.enabled) return null
        val ctx = appContext ?: return null
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) return null
        val gen = signOutGeneration.get()
        return withContext(Dispatchers.IO) {
            try {
                val previewDir = File(ctx.cacheDir, "downloaded_gifs/previews").apply { mkdirs() }
                val keyHash = sha256Hex(cleanUrl).take(24)
                val cached = File(previewDir, "prev_$keyHash.gif")
                if (cached.exists() && cached.length() > 0L) {
                    cached.setLastModified(System.currentTimeMillis())
                    return@withContext cached
                }

                val downloadedPath = ffiDownloadGifFile(cleanUrl, previewDir.absolutePath)
                val downloaded = File(downloadedPath)
                if (signOutGeneration.get() != gen || !gifSearchPrefs.enabled) {
                    downloaded.delete()
                    return@withContext null
                }
                if (!downloaded.renameTo(cached)) {
                    downloaded.copyTo(cached, overwrite = true)
                    downloaded.delete()
                }
                // Keep preview cache bounded to 40 most recent thumbnails
                previewDir.listFiles()
                    ?.filter { it.isFile }
                    ?.sortedBy { it.lastModified() }
                    ?.dropLast(40)
                    ?.forEach { it.delete() }
                cached
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun searchRemoteGifs(query: String): Result<List<RemoteGifUi>> {
        val prefs = gifSearchPrefs
        if (!prefs.enabled) {
            return Result.failure(IllegalStateException("GIF search is off"))
        }
        return withContext(Dispatchers.IO) {
            try {
                val items = ffiSearchGifs(
                    endpointUrl = prefs.endpointUrl,
                    apiKey = prefs.apiKey,
                    query = query.trim(),
                    limit = 28u,
                )
                Result.success(items.map { it.toUi() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val clean = e.message.orEmpty()
                    .removePrefix("reason=")
                    .removePrefix("network error: ")
                    .removePrefix("invalid input: ")
                    .trim()
                Result.failure(IllegalStateException(clean.ifBlank { "Can't reach GIF search right now" }))
            }
        }
    }

    suspend fun sendRemoteGif(roomId: String, gif: RemoteGifUi): Result<Unit> {
        if (!gifSearchPrefs.enabled) {
            return Result.failure(IllegalStateException("GIF search is off"))
        }
        val session = liveSession ?: return Result.failure(IllegalStateException("Not connected"))
        val startGen = signOutGeneration.get()
        val ctx = appContext ?: return Result.failure(IllegalStateException("Storage unavailable"))
        return withContext(Dispatchers.IO) {
            val destDir = File(ctx.cacheDir, "downloaded_gifs").apply { mkdirs() }
            var downloadedFile: File? = null
            try {
                val path = ffiDownloadGifFile(gif.fullUrl, destDir.absolutePath)
                val file = File(path)
                downloadedFile = file
                if (liveSession !== session || signOutGeneration.get() != startGen) {
                    return@withContext Result.failure(IllegalStateException("Session changed"))
                }
                session.sendAttachmentFile(
                    roomId = roomId,
                    filePath = file.absolutePath,
                    mimeType = "image/gif",
                    caption = null,
                    displayFilename = "${gif.title.ifBlank { "animation" }.take(40)}.gif",
                )
                // Store copy locally in app-private storage (wiped on sign-out) — never upload plaintext to server
                expressionLibraryLock.withLock {
                    if (liveSession === session && signOutGeneration.get() == startGen) {
                        val localCopyUri = copyGifToPrivateLibrary(file)
                        if (localCopyUri != null &&
                            liveSession === session &&
                            signOutGeneration.get() == startGen
                        ) {
                            val saved = SavedGifUi(
                                id = "gif_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
                                mxcUri = localCopyUri,
                                title = gif.title.ifBlank { "GIF" },
                                aspectRatio = gif.aspectRatio,
                                isFavorite = false,
                            )
                            _savedGifs.update { ExpressionLibraryStore.upsertSavedGif(it, saved) }
                            writeExpressionLibraryLocked()
                        }
                    }
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notices.tryEmit("Couldn't send GIF")
                Result.failure(e)
            } finally {
                downloadedFile?.delete()
            }
        }
    }

    private fun copyGifToPrivateLibrary(source: File): String? {
        val storeDir = secureStore?.dataDir ?: return null
        return try {
            val dir = File(storeDir, "saved_gifs").apply { mkdirs() }
            val digest = MessageDigest.getInstance("SHA-256")
            source.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            val hex = digest.digest().take(12).joinToString("") { "%02x".format(it) }
            val dest = File(dir, "gif_$hex.gif")
            if (!dest.exists()) {
                source.copyTo(dest, overwrite = true)
            }
            // Keep app-private saved GIF storage bounded to 40 files
            dir.listFiles()
                ?.filter { it.isFile }
                ?.sortedBy { it.lastModified() }
                ?.dropLast(40)
                ?.forEach { it.delete() }
            dest.toURI().toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun recordRecentStickerInternal(sticker: StickerUi) {
        val gen = signOutGeneration.get()
        _recentStickers.update { ExpressionLibraryStore.recordRecentSticker(it, sticker) }
        persistExpressionLibraryAsync(gen)
    }

    private fun writeExpressionLibraryLocked() {
        val snapshot = ExpressionLibraryState(
            recentStickers = _recentStickers.value,
            favoriteStickers = _favoriteStickers.value,
            savedGifs = _savedGifs.value,
        )
        secureStore?.saveExpressionLibraryJson(ExpressionLibraryStore.encodeLibrary(snapshot))
    }

    private fun persistExpressionLibraryAsync(expectedGen: Long) {
        scope.launch {
            expressionLibraryLock.withLock {
                if (signOutGeneration.get() == expectedGen) {
                    writeExpressionLibraryLocked()
                }
            }
        }
    }

    private suspend fun loadExpressionLibrary(session: FfiMatrixSession, expectedGen: Long) {
        try {
            val rawLib = secureStore?.loadExpressionLibraryJson()
            val rawGifPrefs = secureStore?.loadGifSearchPrefsJson()
            if (liveSession !== session || signOutGeneration.get() != expectedGen) return
            val decoded = ExpressionLibraryStore.decodeLibrary(rawLib)
            _recentStickers.value = decoded.recentStickers
            _favoriteStickers.value = decoded.favoriteStickers
            _savedGifs.value = decoded.savedGifs
            val prefs = ExpressionLibraryStore.decodeGifSearchPrefs(rawGifPrefs)
            gifSearchPrefs = prefs
            _gifSearchConfig.value = prefs.toUi()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "loadExpressionLibrary failed: ${e.message}")
        }
    }

    private suspend fun loadMatrixRoomStickerPacks(session: FfiMatrixSession, expectedGen: Long) {
        try {
            val roomPacks = session.listMatrixStickerPacks().map { it.toUi() }
            if (liveSession !== session || signOutGeneration.get() != expectedGen) return
            _stickerPacks.update { current ->
                val custom = current.filter { it.isCustom }
                val builtins = current.filterNot { it.isCustom || it.isMatrixRoomPack }
                (custom + roomPacks + builtins).toImmutableList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "loadMatrixRoomStickerPacks failed: ${e.message}")
        }
    }

    private fun readImageAspectRatio(file: File, fallback: Float): Float {
        return try {
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                (opts.outWidth.toFloat() / opts.outHeight.toFloat()).coerceIn(0.65f, 1.85f)
            } else {
                fallback
            }
        } catch (_: Exception) {
            fallback
        }
    }

    private suspend fun loadCustomStickerPacks(session: FfiMatrixSession, expectedGen: Long) {
        try {
            val rawJson = session.loadCustomStickersJson() ?: return
            if (liveSession !== session || signOutGeneration.get() != expectedGen) return
            val parsed = StickerPackStore.parseCustomPacksJson(rawJson)
            if (parsed.isNotEmpty()) {
                _stickerPacks.update { current ->
                    val nonCustom = current.filterNot { it.isCustom }
                    (parsed + nonCustom).toImmutableList()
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

    fun sendMediaUri(
        context: Context,
        roomId: String,
        uri: Uri,
        caption: String? = null,
    ) {
        launchWithSession(noticeOnError = "Couldn't send attachment", logOp = "sendMediaUri") { session ->
            val staged = mediaTransferManager.copyUriToTempFile(context, uri)
            if (staged == null) {
                _notices.tryEmit("Couldn't read selected file (50 MB max)")
                return@launchWithSession
            }
            try {
                session.sendAttachmentFile(
                    roomId = roomId,
                    filePath = staged.file.absolutePath,
                    mimeType = staged.mimeType,
                    caption = caption?.trim()?.takeIf { it.isNotEmpty() },
                    displayFilename = staged.displayName,
                )
            } finally {
                staged.file.delete()
            }
        }
    }

    fun sendMediaUris(
        context: Context,
        roomId: String,
        uris: List<Uri>,
        caption: String? = null,
        cleanupFiles: List<File> = emptyList(),
    ) {
        if (uris.isEmpty() || liveSession == null) {
            cleanupFiles.forEach { it.delete() }
            return
        }
        launchWithSession(noticeOnError = "Couldn't send attachments", logOp = "sendMediaUris") { session ->
            try {
                uris.forEachIndexed { idx, uri ->
                    val staged = mediaTransferManager.copyUriToTempFile(context, uri)
                    if (staged == null) {
                        _notices.tryEmit("Skipped unreadable or oversized file")
                        return@forEachIndexed
                    }
                    try {
                        session.sendAttachmentFile(
                            roomId = roomId,
                            filePath = staged.file.absolutePath,
                            mimeType = staged.mimeType,
                            caption = if (idx == 0) caption?.trim()?.takeIf { it.isNotEmpty() } else null,
                            displayFilename = staged.displayName,
                        )
                    } finally {
                        staged.file.delete()
                    }
                }
            } finally {
                cleanupFiles.forEach { it.delete() }
            }
        }
    }

    suspend fun createCameraCaptureTarget(context: Context, isVideo: Boolean): Pair<File, Uri>? =
        withContext(Dispatchers.IO) {
            mediaTransferManager.createCameraCaptureTarget(context, isVideo)
        }

    /**
     * Resolves and decrypts a Matrix photo or video and saves it to the device gallery
     * (`Pictures/Mishmish` or `Movies/Mishmish`) via scoped `MediaStore` APIs.
     */
    fun saveMediaToGallery(
        context: Context,
        mxcUri: String,
        encryptedFileJson: String?,
        isVideo: Boolean,
    ) {
        val session = liveSession ?: return
        scope.launch {
            val resolved = resolveMediaFile(
                MatrixMediaRequest(
                    mxcUri = mxcUri,
                    encryptedFileJson = encryptedFileJson,
                    isThumbnail = false,
                ),
            )
            if (liveSession !== session) return@launch
            if (resolved == null || !resolved.exists()) {
                _notices.tryEmit("Couldn't download media")
                return@launch
            }
            val saved = try {
                mediaTransferManager.saveFileToGallery(context, resolved, isVideo)
            } catch (_: Exception) {
                false
            }
            if (liveSession === session) {
                _notices.tryEmit(if (saved) "Saved to gallery" else "Couldn't save to gallery")
            }
        }
    }

    /**
     * Resolves and decrypts a Matrix photo or video into a bounded `opened_files/` cache copy
     * and opens the Android share chooser with scoped read-only `FileProvider` permission.
     */
    fun shareMediaFile(
        context: Context,
        mxcUri: String,
        encryptedFileJson: String?,
        isVideo: Boolean,
    ) {
        val session = liveSession ?: return
        scope.launch {
            val resolved = resolveMediaFile(
                MatrixMediaRequest(
                    mxcUri = mxcUri,
                    encryptedFileJson = encryptedFileJson,
                    isThumbnail = false,
                ),
            )
            if (liveSession !== session) return@launch
            if (resolved == null || !resolved.exists()) {
                _notices.tryEmit("Couldn't download media")
                return@launch
            }
            val (mime, ext) = mediaTransferManager.sniffMediaMimeAndExt(resolved, isVideo)
            val openDir = File(context.cacheDir, "opened_files").apply { mkdirs() }
            openDir.listFiles()
                ?.sortedBy { it.lastModified() }
                ?.dropLast(12)
                ?.forEach { it.delete() }
            val filename = "mishmish_${System.currentTimeMillis()}.$ext"
            val dest = File(openDir, filename)
            if (!dest.canonicalPath.startsWith(openDir.canonicalPath + File.separator)) {
                _notices.tryEmit("Couldn't share media")
                return@launch
            }
            try {
                resolved.copyTo(dest, overwrite = true)
            } catch (_: Exception) {
                _notices.tryEmit("Couldn't share media")
                return@launch
            }
            if (liveSession !== session) {
                dest.delete()
                return@launch
            }
            val uri = try {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            } catch (e: Exception) {
                Log.w(TAG, "FileProvider URI failed for share: ${e.message}")
                dest.delete()
                _notices.tryEmit("Couldn't share media")
                return@launch
            }
            withContext(Dispatchers.Main) {
                if (liveSession !== session) return@withContext
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(shareIntent, "Share media").apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(chooser)
                } catch (_: Exception) {
                    _notices.tryEmit("No app found to share this media")
                }
            }
        }
    }

    /**
     * Forwards a message into [targetRoomId]. Encrypted media is decrypted and re-uploaded fresh
     * to the target room so per-file encryption keys are never reused across rooms.
     */
    fun forwardMessage(targetRoomId: String, row: TimelineRowUi) {
        forwardMessages(targetRoomId, listOf(row))
    }

    /**
     * Forwards one or more messages in chronological order into [targetRoomId].
     */
    fun forwardMessages(targetRoomId: String, rows: List<TimelineRowUi>) {
        if (rows.isEmpty()) return
        val targetName = _rooms.value.find { it.roomId == targetRoomId }?.displayName ?: "chat"
        if (liveSession == null) {
            val flow = timelines.getOrPut(targetRoomId) { MutableStateFlow(seedTimeline(targetRoomId)) }
            val copies = rows.map { row ->
                row.copy(
                    stableId = "local:${UUID.randomUUID()}",
                    eventId = null,
                    senderName = "You",
                    isOwn = true,
                    timeLabel = "now",
                    sendState = SendStateUi.Sent,
                    showSenderHeader = false,
                    replyTo = null,
                    threadRootId = null,
                    threadSummary = null,
                    reactions = persistentListOf(),
                )
            }
            flow.update { list -> (copies.reversed() + list).toImmutableList() }
            _notices.tryEmit(
                if (copies.size == 1) "Forwarded to $targetName"
                else "Forwarded ${copies.size} messages to $targetName",
            )
            return
        }

        launchWithSession(noticeOnError = "Couldn't forward messages", logOp = "forwardMessages") { session ->
            var forwardedCount = 0
            for (row in rows) {
                if (liveSession !== session) return@launchWithSession
                if (forwardSingleRow(session, targetRoomId, row)) {
                    forwardedCount++
                }
            }
            if (liveSession === session && forwardedCount > 0) {
                _notices.tryEmit(
                    if (forwardedCount == 1) "Forwarded to $targetName"
                    else "Forwarded $forwardedCount messages to $targetName",
                )
            }
        }
    }

    private suspend fun forwardSingleRow(
        session: FfiMatrixSession,
        targetRoomId: String,
        row: TimelineRowUi,
    ): Boolean {
        when (val c = row.content) {
            is MessageContentUi.Text -> {
                val body = c.plainBody.trim()
                if (body.isEmpty() ||
                    body == "Message deleted" ||
                    body.startsWith("Unable to decrypt") ||
                    body == "Unencrypted media blocked in this private chat"
                ) {
                    return false
                }
                session.sendText(targetRoomId, body, null)
                return true
            }

            is MessageContentUi.Poll -> {
                val summary = buildString {
                    append(c.question)
                    c.options.forEachIndexed { idx, opt ->
                        append('\n')
                        append("${idx + 1}. ${opt.text}")
                    }
                }
                session.sendText(targetRoomId, summary, null)
                return true
            }

            is MessageContentUi.MediaAlbum -> {
                if (c.items.isEmpty()) return false
                var sentAny = false
                for (item in c.items) {
                    if (!item.mxcUri.startsWith("mxc://")) continue
                    val resolved = resolveMediaFile(
                        MatrixMediaRequest(
                            mxcUri = item.mxcUri,
                            encryptedFileJson = item.encryptedFileJson,
                            isThumbnail = false,
                        ),
                    ) ?: continue
                    if (liveSession !== session) return sentAny
                    val (mime, ext) = mediaTransferManager.sniffMediaMimeAndExt(resolved, item.isVideo)
                    session.sendAttachmentFile(
                        roomId = targetRoomId,
                        filePath = resolved.absolutePath,
                        mimeType = mime,
                        caption = item.caption,
                        displayFilename = "media_${System.currentTimeMillis()}_fwd.$ext",
                    )
                    sentAny = true
                }
                if (!sentAny && liveSession === session) {
                    _notices.tryEmit("Couldn't download media to forward")
                }
                return sentAny
            }

            is MessageContentUi.FileAttachment -> {
                val resolved = resolveMediaFile(
                    MatrixMediaRequest(
                        mxcUri = c.mxcUri,
                        encryptedFileJson = c.encryptedFileJson,
                        isThumbnail = false,
                    ),
                )
                if (liveSession !== session) return false
                if (resolved == null || !resolved.exists()) {
                    _notices.tryEmit("Couldn't download file to forward")
                    return false
                }
                session.sendAttachmentFile(
                    roomId = targetRoomId,
                    filePath = resolved.absolutePath,
                    mimeType = c.mimeType.ifBlank { "application/octet-stream" },
                    caption = null,
                    displayFilename = c.filename,
                )
                return true
            }

            is MessageContentUi.VoiceNote -> {
                val resolved = resolveMediaFile(
                    MatrixMediaRequest(
                        mxcUri = c.mxcUri,
                        encryptedFileJson = c.encryptedFileJson,
                        isThumbnail = false,
                    ),
                )
                if (liveSession !== session) return false
                if (resolved == null || !resolved.exists()) {
                    _notices.tryEmit("Couldn't download voice note to forward")
                    return false
                }
                val (audioMime, audioExt) = mediaTransferManager.sniffAudioMimeAndExt(resolved)
                val ctx = appContext ?: return false
                val tempDir = File(ctx.cacheDir, "outgoing_media").apply { mkdirs() }
                val stagedVoice = File(
                    tempDir,
                    "voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$audioExt",
                )
                try {
                    resolved.copyTo(stagedVoice, overwrite = true)
                    val durationMs = parseDurationLabelMs(c.durationLabel)
                    val waveBytes = ByteArray(c.waveform.size) { i -> c.waveform[i].coerceIn(5, 100).toByte() }
                    session.sendVoiceNoteFile(
                        roomId = targetRoomId,
                        filePath = stagedVoice.absolutePath,
                        mimeType = audioMime,
                        durationMs = durationMs.toULong(),
                        waveform = waveBytes,
                    )
                } finally {
                    stagedVoice.delete()
                }
                return true
            }

            is MessageContentUi.VideoNote -> {
                val resolved = resolveMediaFile(
                    MatrixMediaRequest(
                        mxcUri = c.mxcUri,
                        encryptedFileJson = c.encryptedFileJson,
                        isThumbnail = false,
                    ),
                )
                if (liveSession !== session) return false
                if (resolved == null || !resolved.exists()) {
                    _notices.tryEmit("Couldn't download video to forward")
                    return false
                }
                val (mime, ext) = mediaTransferManager.sniffMediaMimeAndExt(resolved, isVideoHint = true)
                session.sendAttachmentFile(
                    roomId = targetRoomId,
                    filePath = resolved.absolutePath,
                    mimeType = mime,
                    caption = null,
                    displayFilename = "media_${System.currentTimeMillis()}_fwd.$ext",
                )
                return true
            }

            is MessageContentUi.Sticker -> {
                if (c.mxcUri.startsWith("mxc://")) {
                    val resolved = resolveMediaFile(
                        MatrixMediaRequest(
                            mxcUri = c.mxcUri,
                            encryptedFileJson = c.encryptedFileJson,
                            isThumbnail = false,
                        ),
                    )
                    if (liveSession !== session) return false
                    if (resolved == null || !resolved.exists()) {
                        _notices.tryEmit("Couldn't download sticker to forward")
                        return false
                    }
                    session.sendStickerFile(
                        roomId = targetRoomId,
                        body = c.shortcode.ifBlank { c.emoji },
                        filePath = resolved.absolutePath,
                        mimeType = c.mimeType.ifBlank { "image/png" },
                        width = 512u,
                        height = 512u,
                    )
                } else {
                    session.sendText(targetRoomId, c.emoji, null)
                }
                return true
            }
        }
    }

    private fun parseDurationLabelMs(label: String): Long {
        val parts = label.trim().split(":")
        val secs = if (parts.size == 2) {
            (parts[0].toLongOrNull() ?: 0L) * 60L + (parts[1].toLongOrNull() ?: 0L)
        } else {
            1L
        }
        return (secs * 1_000L).coerceAtLeast(1_000L)
    }

    /**
     * Resolves and decrypts an encrypted Matrix file attachment into an app-private cache copy,
     * then opens it via `FileProvider` with read-only URI permission.
     */
    fun openFileAttachment(context: Context, attachment: MessageContentUi.FileAttachment) {
        val session = liveSession ?: return
        val safeName = attachment.filename
            .trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            .trim()
            .takeIf { it.isNotEmpty() && it != "." && it != ".." }
            ?.take(120)
            ?: "attachment"
        val ext = safeName.substringAfterLast('.', "")
            .takeIf { safeName.contains('.') }
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        val declaredMime = attachment.mimeType.trim().lowercase(Locale.ROOT).substringBefore(';').trim()
        val derivedMime = if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.lowercase(Locale.ROOT)
        } else {
            null
        }
        if (ext in BLOCKED_OPEN_EXTENSIONS ||
            declaredMime in BLOCKED_OPEN_MIME_TYPES ||
            (derivedMime != null && derivedMime in BLOCKED_OPEN_MIME_TYPES)
        ) {
            _notices.tryEmit("This file type can't be opened directly")
            return
        }
        val safeMime = when {
            !derivedMime.isNullOrBlank() -> derivedMime
            declaredMime.isNotBlank() && declaredMime != "*/*" && !declaredMime.endsWith("/*") -> declaredMime
            else -> "application/octet-stream"
        }

        scope.launch {
            val resolved = resolveMediaFile(
                MatrixMediaRequest(
                    mxcUri = attachment.mxcUri,
                    encryptedFileJson = attachment.encryptedFileJson,
                    isThumbnail = false,
                ),
            )
            if (liveSession !== session) return@launch
            if (resolved == null || !resolved.exists()) {
                _notices.tryEmit("Couldn't download file")
                return@launch
            }
            val openDir = File(context.cacheDir, "opened_files").apply { mkdirs() }
            // Keep opened_files bounded so viewing many files never balloons cache
            openDir.listFiles()
                ?.sortedBy { it.lastModified() }
                ?.dropLast(12)
                ?.forEach { it.delete() }
            val dest = File(openDir, "${System.currentTimeMillis()}_$safeName")
            val canonicalDir = openDir.canonicalPath
            if (!dest.canonicalPath.startsWith(canonicalDir + File.separator)) {
                _notices.tryEmit("Couldn't open file")
                return@launch
            }
            try {
                resolved.copyTo(dest, overwrite = true)
            } catch (_: Exception) {
                _notices.tryEmit("Couldn't open file")
                return@launch
            }
            if (liveSession !== session) {
                dest.delete()
                return@launch
            }
            val uri = try {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            } catch (e: Exception) {
                Log.w(TAG, "FileProvider URI failed: ${e.message}")
                dest.delete()
                _notices.tryEmit("Couldn't open file")
                return@launch
            }
            withContext(Dispatchers.Main) {
                if (liveSession !== session) return@withContext
                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, safeMime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(viewIntent, safeName).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(chooser)
                } catch (_: Exception) {
                    _notices.tryEmit("No app found to open $safeName")
                }
            }
        }
    }

    fun setLinkPreviewsEnabled(enabled: Boolean) {
        val gen = signOutGeneration.get()
        _linkPreviewsEnabled.value = enabled
        scope.launch {
            linkPreviewPrefLock.withLock {
                if (signOutGeneration.get() == gen) {
                    secureStore?.saveLinkPreviewsEnabled(_linkPreviewsEnabled.value)
                }
            }
        }
        if (!enabled) {
            clearLinkPreviewCache()
        }
    }

    private fun clearLinkPreviewCache() {
        synchronized(linkPreviewCacheLock) {
            linkPreviewCache.clear()
        }
        inFlightLinkPreviews.clear()
        _linkPreviewsByUrl.value = persistentMapOf()
    }

    fun requestLinkPreview(url: String) {
        if (!_linkPreviewsEnabled.value) return
        val canonicalUrl = LinkPreviewUrl.canonicalize(url) ?: return
        val cached = synchronized(linkPreviewCacheLock) {
            linkPreviewCache.containsKey(canonicalUrl)
        }
        if (cached) return
        val session = liveSession ?: return
        val startGen = signOutGeneration.get()
        if (!inFlightLinkPreviews.add(canonicalUrl)) return

        scope.launch {
            try {
                val fetched = session.fetchLinkPreview(canonicalUrl)
                if (liveSession !== session ||
                    signOutGeneration.get() != startGen ||
                    !_linkPreviewsEnabled.value
                ) {
                    return@launch
                }
                val ui = fetched?.let {
                    LinkPreviewUi(
                        url = it.url,
                        title = it.title,
                        description = it.description,
                        siteName = it.siteName,
                        imageMxc = it.imageMxc,
                    )
                }
                val snapshot = synchronized(linkPreviewCacheLock) {
                    linkPreviewCache[canonicalUrl] = ui
                    linkPreviewCache.entries
                        .mapNotNull { (k, v) -> v?.let { k to it } }
                        .toMap()
                        .toImmutableMap()
                }
                _linkPreviewsByUrl.value = snapshot
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "requestLinkPreview failed: ${e.message}")
                if (liveSession === session &&
                    signOutGeneration.get() == startGen &&
                    _linkPreviewsEnabled.value
                ) {
                    synchronized(linkPreviewCacheLock) {
                        linkPreviewCache[canonicalUrl] = null
                    }
                }
            } finally {
                inFlightLinkPreviews.remove(canonicalUrl)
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

    fun sendVideoNote(roomId: String, videoFile: File, durationMs: Long, sizePx: Int = 480) {
        if (!videoFile.exists() || videoFile.length() <= 0L) {
            videoFile.delete()
            return
        }
        val session = liveSession
        if (session == null) {
            videoFile.delete()
            val flow = timelines.getOrPut(roomId) { MutableStateFlow(seedTimeline(roomId)) }
            val seconds = ((durationMs.coerceAtLeast(1_000L)) / 1_000L).toInt()
            val label = "%d:%02d".format(seconds / 60, seconds % 60)
            val row = TimelineRowUi(
                stableId = "local:${UUID.randomUUID()}",
                senderName = "You",
                isOwn = true,
                showSenderHeader = false,
                timeLabel = "Now",
                dateGroupLabel = "Today",
                sendState = SendStateUi.Sent,
                content = MessageContentUi.VideoNote(
                    durationLabel = label,
                    mxcUri = "",
                    encryptedFileJson = null,
                    blurHash = null,
                ),
            )
            flow.update { current -> (listOf(row) + current).toImmutableList() }
            return
        }
        val startGen = signOutGeneration.get()
        scope.launch {
            try {
                if (liveSession !== session || signOutGeneration.get() != startGen) return@launch
                session.sendVideoNoteFile(
                    roomId = roomId,
                    filePath = videoFile.absolutePath,
                    mimeType = "video/mp4",
                    durationMs = durationMs.coerceAtLeast(400L).toULong(),
                    sizePx = sizePx.coerceIn(120, 1080).toUInt(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "sendVideoNote failed: ${e.message}")
                if (liveSession === session && signOutGeneration.get() == startGen) {
                    _notices.tryEmit("Couldn't send video note")
                }
            } finally {
                videoFile.delete()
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
        val seenKeys = HashSet<String>()
        return _stickerPacks.value
            .asSequence()
            .flatMap { it.stickers.asSequence() }
            .filter { it.emoji == trimmed && seenKeys.add(it.stableKey) }
            .take(12)
            .toList()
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

    fun joinCallMembership(roomId: String, callId: String, isVideo: Boolean) {
        val startGen = signOutGeneration.get()
        val session = liveSession ?: return
        activeCallMembershipRoomId = roomId
        pendingCallMembershipRooms.add(roomId)
        // Cancel only any earlier pending join; never cancel an in-flight leave for another room.
        // callMembershipDispatcher (FIFO) + callMembershipLock serialize leave(old) ahead of join(new).
        activeCallJoinJob?.cancel()
        activeCallJoinJob = scope.launch(callMembershipDispatcher) {
            callMembershipLock.withLock {
                if (liveSession !== session ||
                    signOutGeneration.get() != startGen ||
                    activeCallMembershipRoomId != roomId
                ) {
                    return@withLock
                }
                try {
                    withTimeoutOrNull(10_000L) {
                        session.joinCallMembership(roomId, callId, isVideo)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "joinCallMembership failed: ${e.message}")
                }
            }
        }
    }

    fun leaveCallMembership(roomId: String) {
        val startGen = signOutGeneration.get()
        val session = liveSession ?: return
        if (activeCallMembershipRoomId == roomId) {
            activeCallMembershipRoomId = null
            activeCallJoinJob?.cancel()
            activeCallJoinJob = null
        }
        scope.launch(callMembershipDispatcher) {
            callMembershipLock.withLock {
                if (liveSession !== session || signOutGeneration.get() != startGen) {
                    return@withLock
                }
                try {
                    withTimeoutOrNull(10_000L) {
                        session.leaveCallMembership(roomId)
                    }
                    pendingCallMembershipRooms.remove(roomId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "leaveCallMembership failed: ${e.message}")
                }
            }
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

    fun deleteMessages(roomId: String, eventIds: List<String>, threadRootId: String? = null) {
        val cleanIds = eventIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanIds.isEmpty()) return
        val session = liveSession
        if (session == null) {
            val idSet = cleanIds.toSet()
            val redactRows: (ImmutableList<TimelineRowUi>) -> ImmutableList<TimelineRowUi> = { rows ->
                rows.map { row ->
                    if (row.eventId in idSet || row.stableId in idSet) {
                        row.copy(
                            content = MessageContentUi.Text(
                                plainBody = "Message deleted",
                                spans = persistentListOf(StyledSpanUi("Message deleted", SpanKindUi.Italic)),
                            ),
                        )
                    } else {
                        row
                    }
                }.toImmutableList()
            }
            if (threadRootId != null) {
                threadTimelines[threadKey(roomId, threadRootId)]?.update(redactRows)
            } else {
                timelines[roomId]?.update(redactRows)
            }
            if (cleanIds.size > 1) _notices.tryEmit("Deleted ${cleanIds.size} messages")
            return
        }
        val validIds = cleanIds.filter { it.startsWith("$") }
        if (validIds.isEmpty()) return
        launchWithSession(noticeOnError = "Couldn't delete messages", logOp = "deleteMessages") { live ->
            var deleted = 0
            for (eid in validIds) {
                if (liveSession !== live) return@launchWithSession
                try {
                    if (threadRootId != null && threadRootId.startsWith("$")) {
                        live.redactThreadMessage(roomId, threadRootId, eid, null)
                    } else {
                        live.redactMessage(roomId, eid, null)
                    }
                    deleted++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "deleteMessages($roomId, $eid) failed: ${e.message}")
                }
            }
            if (liveSession === live) {
                when {
                    deleted == 0 -> _notices.tryEmit("Couldn't delete messages")
                    deleted < validIds.size -> _notices.tryEmit("Deleted $deleted of ${validIds.size} messages")
                    deleted > 1 -> _notices.tryEmit("Deleted $deleted messages")
                }
            }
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
        val gen = signOutGeneration.get()
        val spaces = ignoreNonCancellationReturning { session.snapshotSpaces().map { it.toUi() }.toImmutableList() }
            ?: _spaces.value
        val serverMuted = HashSet<String>()
        val latest = session.snapshotRooms().map {
            val ui = it.toUi()
            val effectiveMuted = pendingMuteOverrides[ui.roomId]?.second ?: ui.isMuted
            if (effectiveMuted) serverMuted.add(ui.roomId)
            if (effectiveMuted != ui.isMuted) ui.copy(isMuted = effectiveMuted) else ui
        }.toImmutableList()
        if (liveSession !== session) return latest
        _spaces.value = spaces
        _rooms.value = latest
        if (_mutedRoomIds.value != serverMuted) {
            _mutedRoomIds.value = serverMuted
            val mutedCopy = serverMuted.toSet()
            sessionRestoreLock.withLock {
                if (liveSession === session && signOutGeneration.get() == gen) {
                    secureStore?.saveMutedRoomIds(mutedCopy)
                }
            }
        }
        recomputeFolders(latest, spaces)
        return latest
    }

    private suspend inline fun <T> ignoreNonCancellationReturning(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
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
                if (noticeOnError != null) emitNotice(noticeOnError, e, logError = logOp == null)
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

    private fun emitNotice(prefix: String, error: Throwable, logError: Boolean = true) {
        if (logError) Log.w(TAG, "$prefix: ${error.message}")
        val friendly = sanitizeFfiErrorMessage(error, fallback = "")
        _notices.tryEmit(
            when {
                friendly.isEmpty() -> prefix
                friendly.equals(prefix, ignoreCase = true) -> prefix
                else -> "$prefix. $friendly"
            },
        )
    }

    companion object {
        const val OIDC_REDIRECT_URI = "sh.mishmi.app://auth/callback"
        private const val TAG = "ChatSync"
        private const val PUSH_APP_ID = "sh.mishmi.app"
        private const val MAX_SPACE_TABS = 12
        private const val MAX_LOTTIE_STICKER_BYTES = 512L * 1024L
        private const val MAX_LOTTIE_CACHE_ENTRIES = 32
        private const val MAX_LOTTIE_CACHE_CHARS = 3_000_000L // ~6 MiB UTF-16 RAM cap
        private const val HEX_CHARS = "0123456789abcdef"
        val BLOCKED_OPEN_EXTENSIONS = setOf(
            "apk", "apks", "xapk", "aab", "dex", "jar", "html", "htm", "xhtml", "svg",
        )
        val BLOCKED_OPEN_MIME_TYPES = setOf(
            "application/vnd.android.package-archive",
            "application/vnd.android.dex",
            "application/java-archive",
            "text/html",
            "application/xhtml+xml",
            "image/svg+xml",
        )
    }
}
