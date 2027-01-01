package dev.chat.feature.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.telecom.DisconnectCause
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallsManager
import dev.chat.core.rust.model.IncomingCallKeyUi
import dev.chat.core.rust.model.IncomingCallSignalUi
import io.livekit.android.AudioOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.e2ee.BaseKeyProvider
import io.livekit.android.e2ee.E2EEOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.ConnectionQuality
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
data class ActiveCallUiState(
    val callId: String,
    val roomId: String,
    val roomTitle: String,
    val avatarMxc: String? = null,
    val isVideo: Boolean,
    val hasActiveVideoSurface: Boolean = false,
    val isFrontCamera: Boolean = true,
    val isDirect: Boolean = true,
    val isOutgoing: Boolean = true,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isOnHold: Boolean = false,
    val isReconnecting: Boolean = false,
    val isLocalSpeaking: Boolean = false,
    val isRemoteSpeaking: Boolean = false,
    val activeSpeakerName: String? = null,
    val connectionQuality: CallConnectionQuality = CallConnectionQuality.Unknown,
    val e2eeSFrameActive: Boolean = false,
    val remoteParticipantCount: Int = 0,
    val connectedSinceMs: Long? = null,
    val statusLabel: String = "Connecting…",
    val activeAudioRoute: CallAudioRouteOption? = null,
    val availableAudioRoutes: ImmutableList<CallAudioRouteOption> = persistentListOf(),
    val participants: ImmutableList<CallParticipantUi> = persistentListOf(),
)

@Immutable
data class IncomingCallUiState(
    val callId: String,
    val roomId: String,
    val roomTitle: String,
    val callerName: String,
    val avatarMxc: String? = null,
    val isVideo: Boolean,
    val isDirect: Boolean = true,
)

/**
 * Manages Matrix VoIP calls over `io.livekit:livekit-android` with strict fail-closed SFrame E2EE
 * and Jetpack Core Telecom (`CallsManager.addCall`) integration for OS audio routing (Bluetooth,
 * wired headset, speaker, earpiece), GSM call interruption handling, and Bluetooth/system hangup.
 */
class TelecomCallManager(context: Context) {

    private data class TelecomDisconnectRequest(
        val cause: DisconnectCause,
        val initiatedBySystem: Boolean,
    )

    private val appContext = context.applicationContext
    private val callsManager = CallsManager(appContext)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var telecomRegistered = false

    private var usingFallbackAudio = false

    /**
     * Invoked when the system Telecom framework (Bluetooth button, Android Auto, GSM interruption)
     * disconnects an active call so the app layer can send the Matrix hangup signal to peers.
     */
    var onSystemCallEnded: ((roomId: String, callId: String) -> Unit)? = null

    /** Invoked whenever an active call ends (local, remote, or system) for call history logging. */
    var onCallFinished: ((ActiveCallUiState) -> Unit)? = null

    /** Invoked when a ringing incoming call is missed (timed out or cancelled by caller before answer). */
    var onIncomingCallMissed: ((IncomingCallUiState) -> Unit)? = null

    /**
     * Distributes this participant's ephemeral SFrame media key over Olm-encrypted Matrix to-device
     * events (`sh.mishmi.call.sframe_key`). Never writes keys to room history.
     */
    var onDistributeCallKey: (suspend (
        roomId: String,
        callId: String,
        participantId: String,
        keyIndex: Int,
        keyGeneration: Long,
        keyBase64: String,
        targetParticipantIds: List<String>?,
    ) -> Result<Int>)? = null

    private var liveKitRoom: Room? = null
    private var activeKeyProvider: BaseKeyProvider? = null
    private val keyRingState = CallKeyRingState()
    private val keyRotationLock = Mutex()
    private var connectJob: Job? = null
    private var eventJob: Job? = null
    private var keyRotationJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var activeCallControlScope: CallControlScope? = null
    private var telecomDisconnectSignal: CompletableDeferred<TelecomDisconnectRequest>? = null
    private var telecomEndpoints: List<CallEndpointCompat> = emptyList()
    private var activeRingtone: Ringtone? = null
    private var hadRemotePeer: Boolean = false
    private val recentRingsByRoom = java.util.concurrent.ConcurrentHashMap<String, Pair<IncomingCallUiState, Long>>()
    private val pendingRemoteKeys = java.util.concurrent.ConcurrentHashMap<String, Pair<IncomingCallKeyUi, Long>>()

    private val _roomState = MutableStateFlow<Room?>(null)
    val roomState: StateFlow<Room?> = _roomState.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallUiState?>(null)
    val activeCall: StateFlow<ActiveCallUiState?> = _activeCall.asStateFlow()

    private val _incomingCall = MutableStateFlow<IncomingCallUiState?>(null)
    val incomingCall: StateFlow<IncomingCallUiState?> = _incomingCall.asStateFlow()

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    private val _remoteVideoTracks = MutableStateFlow<Map<String, VideoTrack>>(emptyMap())
    val remoteVideoTracks: StateFlow<Map<String, VideoTrack>> = _remoteVideoTracks.asStateFlow()

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack.asStateFlow()

    fun currentRoom(): Room? = liveKitRoom

    fun registerAppWithTelecom() {
        callsManager.registerAppWithTelecom(
            CallsManager.CAPABILITY_BASELINE or CallsManager.CAPABILITY_SUPPORTS_VIDEO_CALLING,
        )
        telecomRegistered = true
    }

    fun onIncomingCallSignal(signal: IncomingCallSignalUi, playRingtone: Boolean = true) {
        val now = System.currentTimeMillis()
        // Prune expired cached rings so recentRingsByRoom stays bounded
        recentRingsByRoom.entries.removeIf { (_, pair) -> now - pair.second > RECENT_RING_TTL_MS }

        if (signal.isRing) {
            val state = IncomingCallUiState(
                callId = signal.callId,
                roomId = signal.roomId,
                roomTitle = signal.roomName,
                callerName = signal.callerName,
                isVideo = signal.isVideo,
                isDirect = signal.isDirect,
            )
            recentRingsByRoom[signal.roomId] = state to now
            // Never interrupt an active call or clobber another currently ringing call
            if (_activeCall.value != null || _incomingCall.value != null) return
            _incomingCall.value = state
            if (playRingtone) {
                startRingtone()
            }
            ringTimeoutJob?.cancel()
            ringTimeoutJob = scope.launch {
                delay(RING_TIMEOUT_MS)
                val timedOut = _incomingCall.value
                if (timedOut != null && timedOut.callId == signal.callId) {
                    stopRingtone()
                    _incomingCall.value = null
                    onIncomingCallMissed?.invoke(timedOut)
                }
            }
        } else {
            recentRingsByRoom.remove(signal.roomId)
            // Peer hung up or declined — stop ringing only for the matching callId;
            // auto-end an active call only for 1:1 DMs
            val currentRinging = _incomingCall.value
            if (currentRinging != null && currentRinging.callId == signal.callId) {
                ringTimeoutJob?.cancel()
                stopRingtone()
                _incomingCall.value = null
                onIncomingCallMissed?.invoke(currentRinging)
            }
            val currentActive = _activeCall.value
            if (currentActive != null &&
                currentActive.isDirect &&
                (currentActive.callId == signal.callId || currentActive.roomId == signal.roomId)
            ) {
                endCall(disconnectCauseCode = DisconnectCause.REMOTE)
            }
        }
    }

    /**
     * Applies or buffers an Olm-verified per-participant SFrame key received over Matrix to-device.
     * Keys are matched to the active call by Matrix `roomId` (matching LiveKit's room scope) so
     * group late-joiners, manual Call taps, and glare still interoperate, while epoch-monotonic
     * `keyGeneration` prevents stale keys from earlier calls from downgrading active media.
     */
    fun onRemoteCallKey(key: IncomingCallKeyUi) {
        val now = System.currentTimeMillis()
        pendingRemoteKeys.entries.removeIf { (_, pair) ->
            now - pair.second > CallKeyRingLogic.REMOTE_KEY_BUFFER_TTL_MS
        }
        val cacheKey = "${key.roomId}|${key.participantId}"
        val existing = pendingRemoteKeys[cacheKey]?.first
        if (existing != null) {
            if (key.keyGeneration < existing.keyGeneration) return
            if (key.keyGeneration == existing.keyGeneration && key.keyBase64 != existing.keyBase64) return
        }
        if (pendingRemoteKeys.size >= CallKeyRingLogic.MAX_BUFFERED_REMOTE_KEYS &&
            !pendingRemoteKeys.containsKey(cacheKey)
        ) {
            val oldest = pendingRemoteKeys.minByOrNull { it.value.second }?.key
            if (oldest != null) pendingRemoteKeys.remove(oldest)
        }
        pendingRemoteKeys[cacheKey] = key to now

        scope.launch {
            val active = _activeCall.value ?: return@launch
            val provider = activeKeyProvider ?: return@launch
            if (active.roomId == key.roomId) {
                applyRemoteKeyIfAccepted(key, provider)
            }
        }
    }

    /** Clears buffered ephemeral SFrame keys (e.g. on sign-out). */
    fun clearCallKeyBuffers() {
        pendingRemoteKeys.clear()
        recentRingsByRoom.clear()
    }

    /**
     * Returns a recent (< 90s) incoming call ring for [roomId] so tapping Call manually
     * joins the peer's existing call with the exact same `callId`.
     */
    fun peekRecentIncomingForRoom(roomId: String): IncomingCallUiState? {
        val (ring, ts) = recentRingsByRoom[roomId] ?: return null
        if (System.currentTimeMillis() - ts > RECENT_RING_TTL_MS) {
            recentRingsByRoom.remove(roomId)
            return null
        }
        return ring
    }

    fun dismissIncomingCall(recordAsMissed: Boolean = false): IncomingCallUiState? {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        stopRingtone()
        val current = _incomingCall.getAndUpdate { null }
        if (recordAsMissed && current != null) {
            onIncomingCallMissed?.invoke(current)
        }
        return current
    }

    fun startLocalCallSession(
        callId: String,
        roomId: String,
        roomTitle: String,
        isVideo: Boolean,
        isDirect: Boolean = true,
        isOutgoing: Boolean = true,
        sframeEnabled: Boolean = false,
        statusLabel: String = "Connecting…",
        avatarMxc: String? = null,
    ) {
        stopRingtone()
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        val previousRoomId = _activeCall.value?.roomId?.takeIf { it != roomId }
        cleanupLiveKit(clearPendingRoomId = previousRoomId)
        _incomingCall.value = null
        _activeCall.value = ActiveCallUiState(
            callId = callId,
            roomId = roomId,
            roomTitle = roomTitle,
            avatarMxc = avatarMxc,
            isVideo = isVideo,
            isFrontCamera = true,
            isDirect = isDirect,
            isOutgoing = isOutgoing,
            isSpeakerOn = isVideo,
            e2eeSFrameActive = sframeEnabled,
            statusLabel = statusLabel,
        )
        startTelecomSession(
            callId = callId,
            roomId = roomId,
            roomTitle = roomTitle,
            isVideo = isVideo,
            isOutgoing = isOutgoing,
        )
        if (!telecomRegistered) {
            usingFallbackAudio = true
            applyFallbackSpeakerphone(isVideo)
        }
    }

    private fun startTelecomSession(
        callId: String,
        roomId: String,
        roomTitle: String,
        isVideo: Boolean,
        isOutgoing: Boolean,
    ) {
        // Gracefully signal any previous Telecom session to disconnect without cancelling its IPC
        signalTelecomDisconnect(DisconnectCause.LOCAL, initiatedBySystem = false)
        activeCallControlScope = null
        telecomEndpoints = emptyList()
        usingFallbackAudio = false

        if (!telecomRegistered) {
            try {
                registerAppWithTelecom()
            } catch (_: SecurityException) {
                return
            } catch (_: UnsupportedOperationException) {
                return
            } catch (e: Exception) {
                Log.w(TAG, "Telecom registration unavailable: ${e.message}")
                return
            }
        }

        val disconnectSignal = CompletableDeferred<TelecomDisconnectRequest>()
        telecomDisconnectSignal = disconnectSignal

        val attributes = CallAttributesCompat(
            displayName = roomTitle.trim().ifBlank { "Mishmish Call" },
            address = Uri.parse("sip:${Uri.encode(roomId)}@mishmi.sh"),
            direction = if (isOutgoing) {
                CallAttributesCompat.DIRECTION_OUTGOING
            } else {
                CallAttributesCompat.DIRECTION_INCOMING
            },
            callType = if (isVideo) {
                CallAttributesCompat.CALL_TYPE_VIDEO_CALL
            } else {
                CallAttributesCompat.CALL_TYPE_AUDIO_CALL
            },
            callCapabilities = CallAttributesCompat.SUPPORTS_SET_INACTIVE,
        )

        scope.launch {
            try {
                callsManager.addCall(
                    callAttributes = attributes,
                    onAnswer = { _ ->
                        // Already joining LiveKit room once accepted
                    },
                    onDisconnect = { cause ->
                        cleanupAfterSystemDisconnect(callId)
                        disconnectSignal.complete(
                            TelecomDisconnectRequest(cause = cause, initiatedBySystem = true),
                        )
                    },
                    onSetActive = {
                        val current = _activeCall.value
                        if (current != null && current.callId == callId) {
                            _activeCall.value = current.copy(
                                isOnHold = false,
                                statusLabel = if (liveKitRoom == null) "Connecting…" else current.statusLabel,
                            )
                            val userMuted = _activeCall.value?.isMuted == true
                            try {
                                liveKitRoom?.localParticipant?.setMicrophoneEnabled(!userMuted)
                            } catch (e: Exception) {
                                Log.w(TAG, "Unable to restore mic after hold: ${e.message}")
                            }
                            liveKitRoom?.let { refreshRemoteState(it) }
                        }
                    },
                    onSetInactive = {
                        val current = _activeCall.value
                        if (current != null && current.callId == callId) {
                            _activeCall.value = current.copy(
                                isOnHold = true,
                                statusLabel = "On hold",
                            )
                            try {
                                liveKitRoom?.localParticipant?.setMicrophoneEnabled(false)
                            } catch (e: Exception) {
                                Log.w(TAG, "Unable to mute mic for hold: ${e.message}")
                            }
                        }
                    },
                ) {
                    launch {
                        // If the user already hung up before Telecom finished addCall, disconnect immediately
                        if (disconnectSignal.isCompleted || _activeCall.value?.callId != callId) {
                            val req = if (disconnectSignal.isCompleted) {
                                disconnectSignal.await()
                            } else {
                                TelecomDisconnectRequest(DisconnectCause(DisconnectCause.LOCAL), initiatedBySystem = false)
                            }
                            if (!req.initiatedBySystem) {
                                withContext(NonCancellable) {
                                    withTimeoutOrNull(2_000L) {
                                        disconnect(req.cause)
                                    }
                                }
                            }
                            return@launch
                        }

                        activeCallControlScope = this@addCall
                        usingFallbackAudio = false
                        if (!isOutgoing) {
                            answer(
                                if (isVideo) {
                                    CallAttributesCompat.CALL_TYPE_VIDEO_CALL
                                } else {
                                    CallAttributesCompat.CALL_TYPE_AUDIO_CALL
                                },
                            )
                        }
                        setActive()

                        var appliedInitialRoute = false
                        val endpointsJob = launch {
                            availableEndpoints.collect { endpoints ->
                                val current = _activeCall.value ?: return@collect
                                if (current.callId != callId) return@collect
                                telecomEndpoints = endpoints
                                val options = endpoints.map { it.toAudioRouteOption() }.toImmutableList()
                                _activeCall.value = current.copy(
                                    availableAudioRoutes = options,
                                )
                                if (!appliedInitialRoute && options.isNotEmpty()) {
                                    appliedInitialRoute = true
                                    val preferred = CallAudioRoutingLogic.preferredDefaultRoute(options, current.isVideo)
                                    val target = endpoints.firstOrNull {
                                        it.identifier.toString() == preferred?.id
                                    }
                                    if (target != null) {
                                        try {
                                            requestEndpointChange(target)
                                        } catch (e: Exception) {
                                            Log.w(TAG, "Initial requestEndpointChange failed: ${e.message}")
                                        }
                                    }
                                }
                            }
                        }

                        val currentEndpointJob = launch {
                            currentCallEndpoint.collect { endpoint ->
                                val current = _activeCall.value ?: return@collect
                                if (current.callId != callId) return@collect
                                val mapped = endpoint.toAudioRouteOption()
                                _activeCall.value = current.copy(
                                    activeAudioRoute = mapped,
                                    isSpeakerOn = mapped.type == CallAudioRouteType.Speaker,
                                )
                            }
                        }

                        val muteJob = launch {
                            // Drop initial Telecom default (false) so pre-connect user mute is preserved
                            isMuted.drop(1).collect { systemMuted ->
                                val current = _activeCall.value ?: return@collect
                                if (current.callId == callId && current.isMuted != systemMuted && !current.isOnHold) {
                                    _activeCall.value = current.copy(isMuted = systemMuted)
                                    try {
                                        liveKitRoom?.localParticipant?.setMicrophoneEnabled(!systemMuted)
                                    } catch (e: Exception) {
                                        Log.w(TAG, "System mute sync failed: ${e.message}")
                                    }
                                }
                            }
                        }

                        try {
                            val req = disconnectSignal.await()
                            if (!req.initiatedBySystem) {
                                withContext(NonCancellable) {
                                    withTimeoutOrNull(2_000L) {
                                        disconnect(req.cause)
                                    }
                                }
                            }
                        } finally {
                            endpointsJob.cancel()
                            currentEndpointJob.cancel()
                            muteJob.cancel()
                            if (activeCallControlScope === this@addCall) {
                                activeCallControlScope = null
                                telecomEndpoints = emptyList()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Core Telecom addCall unavailable, falling back to AudioManager: ${e.message}")
                if (_activeCall.value?.callId == callId) {
                    usingFallbackAudio = true
                    applyFallbackSpeakerphone(_activeCall.value?.isSpeakerOn ?: isVideo)
                }
            }
        }
    }

    private fun cleanupAfterSystemDisconnect(callId: String) {
        val claimed = _activeCall.getAndUpdate { current ->
            if (current?.callId == callId) null else current
        }
        if (claimed == null || claimed.callId != callId) return
        recentRingsByRoom.remove(claimed.roomId)
        stopRingtone()
        cleanupLiveKit(clearPendingRoomId = claimed.roomId)
        if (usingFallbackAudio) {
            usingFallbackAudio = false
            applyFallbackSpeakerphone(false)
        }
        activeCallControlScope = null
        telecomEndpoints = emptyList()
        onCallFinished?.invoke(claimed)
        onSystemCallEnded?.invoke(claimed.roomId, claimed.callId)
    }

    fun connectToLiveKit(
        callId: String,
        roomId: String,
        livekitUrl: String,
        jwtToken: String,
        participantId: String,
    ) {
        connectJob?.cancel()
        connectJob = scope.launch {
            var createdRoom: Room? = null
            try {
                if (_activeCall.value?.callId != callId) return@launch
                // Preserve buffered remote keys for this room so keys that arrived while ringing
                // are applied immediately once BaseKeyProvider is initialized below.
                cleanupLiveKit(cancelConnect = false, clearPendingRoomId = null)
                updateStatus("Connecting…")
                LiveKit.init(appContext)
                // Fail-closed: never silently downgrade an encrypted call to plaintext
                val cleanParticipantId = participantId.trim()
                if (cleanParticipantId.isEmpty()) {
                    Log.e(TAG, "Missing LiveKit participant identity; aborting call")
                    updateStatus("Couldn't start secure call")
                    endCall(disconnectCauseCode = DisconnectCause.ERROR)
                    return@launch
                }
                val keyProvider: BaseKeyProvider
                val initialLocalKey: LocalSFrameKey
                val room = try {
                    keyProvider = BaseKeyProvider(
                        enableSharedKey = false,
                        ratchetWindowSize = 0,
                        discardFrameWhenCryptorNotReady = true,
                    )
                    initialLocalKey = keyRingState.initializeLocal(cleanParticipantId)
                    keyProvider.setKey(
                        key = initialLocalKey.keyBase64,
                        participantId = initialLocalKey.participantId,
                        keyIndex = initialLocalKey.keyIndex,
                    )
                    applyBufferedRemoteKeys(roomId, keyProvider)

                    val options = RoomOptions(e2eeOptions = E2EEOptions(keyProvider = keyProvider))
                    if (telecomRegistered && !usingFallbackAudio) {
                        // Let Android Core Telecom own OS audio focus & Bluetooth/speaker routing
                        val overrides = LiveKitOverrides(
                            audioOptions = AudioOptions(audioHandler = NoAudioHandler()),
                        )
                        LiveKit.create(appContext = appContext, options = options, overrides = overrides)
                    } else {
                        LiveKit.create(appContext = appContext, options = options)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Per-participant SFrame E2EE initialization failed; refusing unencrypted fallback", t)
                    keyRingState.clear()
                    updateStatus("Couldn't start call")
                    endCall(disconnectCauseCode = DisconnectCause.ERROR)
                    return@launch
                }
                createdRoom = room
                if (_activeCall.value?.callId != callId) {
                    room.release()
                    keyRingState.clear()
                    return@launch
                }
                liveKitRoom = room
                activeKeyProvider = keyProvider
                _roomState.value = room
                hadRemotePeer = false
                _activeCall.value = _activeCall.value?.copy(e2eeSFrameActive = true)

                // Distribute our ephemeral SFrame key immediately via Olm to-device (never room history)
                launch {
                    shareCurrentKeyWithRetry(
                        callId = callId,
                        roomId = roomId,
                        targetParticipantIds = null,
                        expectedBroadcastGeneration = initialLocalKey.keyGeneration,
                    )
                }

                eventJob = launch {
                    room.events.collect { event ->
                        if (_activeCall.value?.callId != callId) return@collect
                        when (event) {
                            is RoomEvent.ParticipantConnected -> {
                                val peerIdentity = event.participant.identity?.value
                                Log.d(TAG, "Peer joined: $peerIdentity")
                                hadRemotePeer = true
                                refreshRemoteState(room)
                                // Share our active key with the newly connected peer (serialized with rotation)
                                val targets = peerIdentity?.takeIf { it.isNotBlank() }?.let { listOf(it) }
                                if (targets != null) {
                                    launch {
                                        shareCurrentKeyWithRetry(
                                            callId = callId,
                                            roomId = roomId,
                                            targetParticipantIds = targets,
                                        )
                                    }
                                }
                            }

                            is RoomEvent.ParticipantDisconnected -> {
                                val peerIdentity = event.participant.identity?.value
                                Log.d(TAG, "Peer left: $peerIdentity")
                                if (!peerIdentity.isNullOrBlank()) {
                                    keyRingState.removeRemoteParticipant(peerIdentity)
                                    pendingRemoteKeys.remove("$roomId|$peerIdentity")
                                }
                                val isDirectCall = _activeCall.value?.isDirect == true
                                if (isDirectCall && hadRemotePeer && room.remoteParticipants.isEmpty()) {
                                    endCall(disconnectCauseCode = DisconnectCause.REMOTE)
                                } else {
                                    refreshRemoteState(room)
                                    // Leave forward secrecy: always rotate key in group calls even if
                                    // the last remote peer just left, so future joiners get a fresh key.
                                    launch {
                                        rotateLocalKey(callId, roomId, room, reason = "peer_left")
                                    }
                                }
                            }

                            is RoomEvent.TrackE2EEStateEvent -> {
                                Log.d(
                                    TAG,
                                    "Track E2EE state=${event.state} participant=${event.participant.identity?.value}",
                                )
                            }

                            is RoomEvent.TrackSubscribed -> {
                                Log.d(TAG, "Subscribed track: ${event.track.kind} from ${event.participant.identity}")
                                refreshRemoteState(room)
                            }

                            is RoomEvent.TrackUnsubscribed -> {
                                refreshRemoteState(room)
                            }

                            is RoomEvent.TrackPublished,
                            is RoomEvent.TrackUnpublished,
                            is RoomEvent.TrackMuted,
                            is RoomEvent.TrackUnmuted,
                            is RoomEvent.ParticipantNameChanged,
                            -> {
                                refreshRemoteState(room)
                            }

                            is RoomEvent.ActiveSpeakersChanged -> {
                                refreshRemoteState(room, activeSpeakers = event.speakers)
                            }

                            is RoomEvent.ConnectionQualityChanged -> {
                                refreshRemoteState(room)
                            }

                            is RoomEvent.Reconnecting -> {
                                val current = _activeCall.value
                                if (current != null && current.callId == callId) {
                                    _activeCall.value = current.copy(
                                        isReconnecting = true,
                                        statusLabel = "Reconnecting…",
                                    )
                                }
                            }

                            is RoomEvent.Reconnected -> {
                                val current = _activeCall.value
                                if (current != null && current.callId == callId) {
                                    _activeCall.value = current.copy(isReconnecting = false)
                                }
                                refreshRemoteState(room)
                            }

                            is RoomEvent.FailedToConnect -> {
                                Log.e(TAG, "LiveKit FailedToConnect: ${event.error.message}")
                                updateStatus("Connection failed: ${event.error.message}")
                            }

                            is RoomEvent.Disconnected -> {
                                Log.d(TAG, "LiveKit Disconnected: ${event.reason}")
                                endCall(disconnectCauseCode = DisconnectCause.REMOTE)
                            }

                            else -> Unit
                        }
                    }
                }

                Log.d(TAG, "Connecting LiveKit room=$livekitUrl sframe=per-participant")
                room.connect(livekitUrl, jwtToken)

                // Re-verify call is still active after network connect so a quick hangup never leaves
                // an orphaned room capturing mic/camera in the background.
                val liveState = _activeCall.value
                if (liveState == null || liveState.callId != callId) {
                    cleanupLiveKit(cancelConnect = false, clearPendingRoomId = roomId)
                    return@launch
                }

                // Reconcile participant identity if LiveKit server normalized it differently from JWT sub
                val connectedIdentity = room.localParticipant.identity?.value?.takeIf { it.isNotBlank() }
                if (connectedIdentity != null) {
                    val rebound = keyRotationLock.withLock {
                        val current = keyRingState.currentLocalKey()
                        if (current != null && connectedIdentity != current.participantId) {
                            keyRingState.rebindLocalParticipant(connectedIdentity)?.also { updated ->
                                keyProvider.setKey(updated.keyBase64, updated.participantId, updated.keyIndex)
                            }
                        } else {
                            null
                        }
                    }
                    if (rebound != null) {
                        val reboundTargets = activeRemoteParticipantIds(room)
                        launch {
                            shareCurrentKeyWithRetry(
                                callId = callId,
                                roomId = roomId,
                                targetParticipantIds = reboundTargets,
                                expectedBroadcastGeneration = if (reboundTargets == null) rebound.keyGeneration else null,
                            )
                        }
                    }
                }

                // Ensure any peers already inside the SFU room receive our active SFrame key
                val existingTargets = activeRemoteParticipantIds(room)
                if (existingTargets != null) {
                    launch {
                        shareCurrentKeyWithRetry(callId, roomId, targetParticipantIds = existingTargets)
                    }
                }

                val shouldEnableMic = !liveState.isMuted && !liveState.isOnHold
                room.localParticipant.setMicrophoneEnabled(shouldEnableMic)
                if (liveState.isVideo && hasCameraPermission()) {
                    room.localParticipant.setCameraEnabled(true)
                    _localVideoTrack.value =
                        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                }
                refreshRemoteState(room)

                // Periodic SFrame key rotation for forward secrecy during long calls
                keyRotationJob?.cancel()
                keyRotationJob = launch {
                    while (_activeCall.value?.callId == callId) {
                        delay(CallKeyRingLogic.PERIODIC_ROTATION_INTERVAL_MS)
                        if (_activeCall.value?.callId != callId) break
                        if (room.remoteParticipants.isNotEmpty()) {
                            rotateLocalKey(callId, roomId, room, reason = "periodic")
                        }
                    }
                }
            } catch (e: CancellationException) {
                if (createdRoom != null && liveKitRoom === createdRoom) {
                    cleanupLiveKit(cancelConnect = false, clearPendingRoomId = null)
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "LiveKit connect failed", e)
                if (_activeCall.value?.callId == callId) {
                    updateStatus("Call failed: ${e.message ?: "connection error"}")
                }
            }
        }
    }

    private fun applyBufferedRemoteKeys(
        roomId: String,
        provider: BaseKeyProvider,
    ) {
        val now = System.currentTimeMillis()
        for ((_, pair) in pendingRemoteKeys) {
            val (key, ts) = pair
            if (now - ts <= CallKeyRingLogic.REMOTE_KEY_BUFFER_TTL_MS &&
                key.roomId == roomId
            ) {
                applyRemoteKeyIfAccepted(key, provider)
            }
        }
    }

    private fun applyRemoteKeyIfAccepted(
        key: IncomingCallKeyUi,
        provider: BaseKeyProvider,
    ) {
        when (
            keyRingState.evaluateRemoteKey(
                participantId = key.participantId,
                keyIndex = key.keyIndex,
                keyGeneration = key.keyGeneration,
                keyBase64 = key.keyBase64,
            )
        ) {
            RemoteKeyDecision.Apply -> {
                try {
                    provider.setKey(
                        key = key.keyBase64,
                        participantId = key.participantId,
                        keyIndex = key.keyIndex,
                    )
                    keyRingState.recordRemoteKeyApplied(
                        participantId = key.participantId,
                        keyGeneration = key.keyGeneration,
                        keyBase64 = key.keyBase64,
                    )
                    Log.d(
                        TAG,
                        "Installed remote SFrame key for ${key.participantId} gen=${key.keyGeneration} idx=${key.keyIndex}",
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to install remote SFrame key for ${key.participantId}: ${e.message}")
                }
            }
            RemoteKeyDecision.Duplicate, RemoteKeyDecision.RejectStaleOrSelf -> Unit
        }
    }

    private suspend fun distributeKeyOnce(
        callId: String,
        roomId: String,
        key: LocalSFrameKey,
        targetParticipantIds: List<String>?,
    ): Boolean {
        val distributor = onDistributeCallKey ?: return false
        if (_activeCall.value?.callId != callId) return false
        val result = distributor(
            roomId,
            callId,
            key.participantId,
            key.keyIndex,
            key.keyGeneration,
            key.keyBase64,
            targetParticipantIds,
        )
        return result.getOrDefault(0) > 0
    }

    /**
     * Shares the current local SFrame key under [keyRotationLock] with bounded backoff retry so
     * transient network or OTK-claim hiccups do not leave a newly joined peer unable to decrypt,
     * while strictly preserving leave forward secrecy:
     * - Broadcast shares (`targetParticipantIds == null`) abort if the local key generation has
     *   already rotated past [expectedBroadcastGeneration] so a post-departure key is never
     *   broadcast to a departed peer.
     * - Targeted shares re-filter [targetParticipantIds] against live `room.remoteParticipants`
     *   inside [keyRotationLock] so departed peers never receive a newly rotated key.
     */
    private suspend fun shareCurrentKeyWithRetry(
        callId: String,
        roomId: String,
        targetParticipantIds: List<String>?,
        expectedBroadcastGeneration: Long? = null,
    ) {
        val retryDelaysMs = longArrayOf(0L, 400L, 1_200L)
        for (attemptDelay in retryDelaysMs) {
            if (attemptDelay > 0L) delay(attemptDelay)
            if (_activeCall.value?.callId != callId) return
            val delivered = keyRotationLock.withLock {
                if (_activeCall.value?.callId != callId) return@withLock true
                val current = keyRingState.currentLocalKey() ?: return@withLock true
                val resolvedTargets = if (targetParticipantIds != null) {
                    val livePeers = liveKitRoom?.remoteParticipants?.values
                        ?.mapNotNull { it.identity?.value?.takeIf { id -> id.isNotBlank() } }
                        ?.toSet()
                        ?: emptySet()
                    val activeTargets = targetParticipantIds.filter { it in livePeers }
                    if (activeTargets.isEmpty()) return@withLock true
                    activeTargets
                } else {
                    if (expectedBroadcastGeneration != null &&
                        current.keyGeneration != expectedBroadcastGeneration
                    ) {
                        return@withLock true
                    }
                    null
                }
                distributeKeyOnce(
                    callId = callId,
                    roomId = roomId,
                    key = current,
                    targetParticipantIds = resolvedTargets,
                )
            }
            if (delivered) return
        }
        Log.w(TAG, "Exhausted retries sharing SFrame key for room=$roomId")
    }

    private suspend fun rotateLocalKey(
        callId: String,
        roomId: String,
        room: Room,
        reason: String,
    ) {
        keyRotationLock.withLock {
            if (_activeCall.value?.callId != callId) return
            val provider = activeKeyProvider ?: return
            val candidate = keyRingState.prepareRotation() ?: return
            val targets = activeRemoteParticipantIds(room)
            if (targets != null) {
                val distributed = distributeKeyOnce(
                    callId = callId,
                    roomId = roomId,
                    key = candidate,
                    targetParticipantIds = targets,
                )
                if (!distributed) {
                    Log.w(TAG, "Skipped SFrame key rotation ($reason): to-device delivery failed")
                    return
                }
            }
            if (_activeCall.value?.callId != callId || activeKeyProvider !== provider) return
            try {
                provider.setKey(
                    key = candidate.keyBase64,
                    participantId = candidate.participantId,
                    keyIndex = candidate.keyIndex,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed applying rotated SFrame key: ${e.message}")
                return
            }
            if (!keyRingState.commitRotation(candidate)) return
            Log.d(
                TAG,
                "Rotated local SFrame key ($reason) gen=${candidate.keyGeneration} idx=${candidate.keyIndex}",
            )
            // Catch any peer that connected while the rotation /sendToDevice was in flight
            val targetSet = targets?.toSet().orEmpty()
            val joinedDuringRotation = activeRemoteParticipantIds(room)
                ?.filter { it !in targetSet }
                .orEmpty()
            if (joinedDuringRotation.isNotEmpty()) {
                distributeKeyOnce(
                    callId = callId,
                    roomId = roomId,
                    key = candidate,
                    targetParticipantIds = joinedDuringRotation,
                )
            }
        }
    }

    private fun activeRemoteParticipantIds(room: Room): List<String>? {
        val ids = room.remoteParticipants.values
            .mapNotNull { it.identity?.value?.takeIf { id -> id.isNotBlank() } }
            .distinct()
        return ids.takeIf { it.isNotEmpty() }
    }

    private fun refreshRemoteState(
        room: Room,
        activeSpeakers: List<Participant>? = null,
    ) {
        val current = _activeCall.value ?: return
        val remoteMap = room.remoteParticipants
        val count = remoteMap.size
        if (count > 0) hadRemotePeer = true

        val videoByIdentity = LinkedHashMap<String, VideoTrack>()
        for (participant in remoteMap.values) {
            val id = participant.identity?.value ?: participant.sid.value
            val videoTrack = participant.videoTrackPublications
                .firstOrNull { (pub, track) -> track is VideoTrack && !pub.muted }
                ?.second as? VideoTrack
            if (videoTrack != null) {
                videoByIdentity[id] = videoTrack
            }
        }
        _remoteVideoTracks.value = videoByIdentity

        val speakerIds: Set<String> = if (activeSpeakers != null) {
            activeSpeakers.mapTo(HashSet()) { it.identity?.value ?: it.sid.value }
        } else {
            buildSet {
                if (room.localParticipant.isSpeaking) {
                    add(room.localParticipant.identity?.value ?: room.localParticipant.sid.value)
                }
                for (p in remoteMap.values) {
                    if (p.isSpeaking) add(p.identity?.value ?: p.sid.value)
                }
            }
        }

        val localId = room.localParticipant.identity?.value ?: room.localParticipant.sid.value
        val localSpeaking = localId in speakerIds && !current.isMuted && !current.isOnHold

        val remoteParticipantsUi = remoteMap.values.map { participant ->
            val id = participant.identity?.value ?: participant.sid.value
            val hasVideo = id in videoByIdentity
            CallParticipantUi(
                identity = id,
                displayName = CallLayoutLogic.resolveParticipantDisplayName(
                    identity = participant.identity?.value,
                    liveKitName = participant.name,
                    isDirect = current.isDirect,
                    roomTitle = current.roomTitle,
                ),
                isLocal = false,
                isSpeaking = id in speakerIds,
                isMuted = !participant.isMicrophoneEnabled,
                isVideoEnabled = hasVideo,
                connectionQuality = participant.connectionQuality.toUiQuality(),
            )
        }

        val primaryRemote = CallLayoutLogic.selectPrimaryRemoteParticipant(
            remoteParticipants = remoteParticipantsUi,
            remoteVideoIds = videoByIdentity.keys,
        )
        _remoteVideoTrack.value = primaryRemote?.identity?.let { videoByIdentity[it] }
            ?: videoByIdentity.values.firstOrNull()
        val hasVideoSurface = _remoteVideoTrack.value != null || _localVideoTrack.value != null

        val activeRemoteSpeaker = remoteParticipantsUi.firstOrNull { it.isSpeaking }
        val connectedAt = current.connectedSinceMs ?: if (count > 0) System.currentTimeMillis() else null
        val status = when {
            current.isReconnecting -> "Reconnecting…"
            current.isOnHold -> "On hold"
            count > 1 -> "${count + 1} in call"
            count == 1 -> "Connected"
            else -> "Ringing…"
        }

        _activeCall.value = current.copy(
            hasActiveVideoSurface = hasVideoSurface,
            remoteParticipantCount = count,
            connectedSinceMs = connectedAt,
            statusLabel = status,
            isLocalSpeaking = localSpeaking,
            isRemoteSpeaking = activeRemoteSpeaker != null,
            activeSpeakerName = activeRemoteSpeaker?.displayName,
            connectionQuality = room.localParticipant.connectionQuality.toUiQuality(),
            participants = remoteParticipantsUi.toImmutableList(),
        )
    }

    private fun ConnectionQuality.toUiQuality(): CallConnectionQuality = when (this) {
        ConnectionQuality.EXCELLENT -> CallConnectionQuality.Excellent
        ConnectionQuality.GOOD -> CallConnectionQuality.Good
        ConnectionQuality.POOR -> CallConnectionQuality.Poor
        ConnectionQuality.LOST -> CallConnectionQuality.Lost
        ConnectionQuality.UNKNOWN -> CallConnectionQuality.Unknown
    }

    fun updateStatus(statusLabel: String) {
        _activeCall.value = _activeCall.value?.copy(statusLabel = statusLabel)
    }

    fun toggleMute() {
        val current = _activeCall.value ?: return
        val nextMuted = !current.isMuted
        _activeCall.value = current.copy(isMuted = nextMuted)
        scope.launch {
            try {
                if (!current.isOnHold) {
                    liveKitRoom?.localParticipant?.setMicrophoneEnabled(!nextMuted)
                }
            } catch (e: Exception) {
                Log.w(TAG, "toggleMute failed: ${e.message}")
            }
        }
    }

    fun selectAudioRoute(routeId: String) {
        val controlScope = activeCallControlScope
        val target = telecomEndpoints.firstOrNull { it.identifier.toString() == routeId }
        if (controlScope != null && target != null) {
            scope.launch {
                try {
                    controlScope.requestEndpointChange(target)
                } catch (e: Exception) {
                    Log.w(TAG, "requestEndpointChange failed: ${e.message}")
                }
            }
            return
        }
        val fallbackOption = _activeCall.value?.availableAudioRoutes?.firstOrNull { it.id == routeId }
        if (fallbackOption != null) {
            val isSpeaker = fallbackOption.type == CallAudioRouteType.Speaker
            _activeCall.value = _activeCall.value?.copy(
                isSpeakerOn = isSpeaker,
                activeAudioRoute = fallbackOption,
            )
            usingFallbackAudio = true
            applyFallbackSpeakerphone(isSpeaker)
        }
    }

    fun toggleSpeaker() {
        val current = _activeCall.value ?: return
        val controlScope = activeCallControlScope
        if (controlScope != null && telecomEndpoints.isNotEmpty()) {
            val options = telecomEndpoints.map { it.toAudioRouteOption() }
            val nextOption = CallAudioRoutingLogic.nextSpeakerToggleTarget(
                current = current.activeAudioRoute,
                available = options,
            )
            val target = telecomEndpoints.firstOrNull { it.identifier.toString() == nextOption?.id }
            if (target != null) {
                scope.launch {
                    try {
                        controlScope.requestEndpointChange(target)
                    } catch (e: Exception) {
                        Log.w(TAG, "requestEndpointChange failed: ${e.message}")
                    }
                }
                return
            }
        }

        val nextSpeaker = !current.isSpeakerOn
        _activeCall.value = current.copy(isSpeakerOn = nextSpeaker)
        usingFallbackAudio = true
        applyFallbackSpeakerphone(nextSpeaker)
    }

    fun switchCamera() {
        try {
            val current = _activeCall.value ?: return
            val localTrack = liveKitRoom
                ?.localParticipant
                ?.getTrackPublication(Track.Source.CAMERA)
                ?.track as? LocalVideoTrack
            if (localTrack != null) {
                val targetPosition = if (current.isFrontCamera) {
                    CameraPosition.BACK
                } else {
                    CameraPosition.FRONT
                }
                localTrack.switchCamera(position = targetPosition)
                val actualFront = localTrack.options.position != CameraPosition.BACK
                _activeCall.value = current.copy(isFrontCamera = actualFront)
            }
        } catch (e: Exception) {
            Log.w(TAG, "switchCamera failed: ${e.message}")
        }
    }

    private fun applyFallbackSpeakerphone(enable: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enable) {
                    val speaker = audioManager.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) audioManager.setCommunicationDevice(speaker)
                } else {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = enable
            }
        } catch (e: Exception) {
            Log.w(TAG, "Fallback audio routing failed: ${e.message}")
        }
    }

    fun toggleVideo() {
        val current = _activeCall.value ?: return
        val nextVideo = !current.isVideo
        if (nextVideo && !hasCameraPermission()) {
            Log.w(TAG, "Refusing to enable video without CAMERA permission")
            return
        }
        val callId = current.callId
        scope.launch {
            val room = liveKitRoom
            var updatedFrontCamera: Boolean? = null
            if (room != null) {
                try {
                    room.localParticipant.setCameraEnabled(nextVideo)
                    val track = if (nextVideo) {
                        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                    } else {
                        null
                    }
                    _localVideoTrack.value = track
                    if (nextVideo) {
                        updatedFrontCamera = (track as? LocalVideoTrack)?.options?.position != CameraPosition.BACK
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "setCameraEnabled($nextVideo) failed: ${e.message}")
                    return@launch
                }
            }
            if (_activeCall.value?.callId != callId) return@launch
            val hasSurface = _remoteVideoTrack.value != null || _localVideoTrack.value != null
            _activeCall.value = _activeCall.value?.copy(
                isVideo = nextVideo,
                hasActiveVideoSurface = hasSurface,
                isFrontCamera = updatedFrontCamera ?: (_activeCall.value?.isFrontCamera ?: true),
            )
            try {
                activeCallControlScope?.requestCallType(
                    if (nextVideo) {
                        CallAttributesCompat.CALL_TYPE_VIDEO_CALL
                    } else {
                        CallAttributesCompat.CALL_TYPE_AUDIO_CALL
                    },
                )
            } catch (e: Exception) {
                Log.w(TAG, "requestCallType failed: ${e.message}")
            }
        }
    }

    fun endCall(
        disconnectCauseCode: Int = DisconnectCause.LOCAL,
        recordHistory: Boolean = true,
    ): ActiveCallUiState? {
        val ended = _activeCall.getAndUpdate { null }
        ended?.roomId?.let { recentRingsByRoom.remove(it) }
        stopRingtone()
        cleanupLiveKit(clearPendingRoomId = ended?.roomId)
        signalTelecomDisconnect(disconnectCauseCode, initiatedBySystem = false)
        if (usingFallbackAudio) {
            usingFallbackAudio = false
            applyFallbackSpeakerphone(false)
        }
        if (ended != null && recordHistory) {
            onCallFinished?.invoke(ended)
        }
        return ended
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun signalTelecomDisconnect(causeCode: Int, initiatedBySystem: Boolean) {
        val signal = telecomDisconnectSignal
        telecomDisconnectSignal = null
        signal?.complete(
            TelecomDisconnectRequest(
                cause = DisconnectCause(causeCode),
                initiatedBySystem = initiatedBySystem,
            ),
        )
    }

    private fun startRingtone() {
        try {
            stopRingtone()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            activeRingtone = RingtoneManager.getRingtone(appContext, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                play()
            }
        } catch (_: Exception) {
            // Emulator or DND mode without ringtone audio
        }
    }

    private fun stopRingtone() {
        try {
            activeRingtone?.stop()
        } catch (_: Exception) {
        }
        activeRingtone = null
    }

    private fun cleanupLiveKit(
        cancelConnect: Boolean = true,
        clearPendingRoomId: String? = null,
    ) {
        if (cancelConnect) {
            connectJob?.cancel()
            connectJob = null
        }
        keyRotationJob?.cancel()
        keyRotationJob = null
        eventJob?.cancel()
        eventJob = null
        hadRemotePeer = false
        if (!clearPendingRoomId.isNullOrBlank()) {
            pendingRemoteKeys.entries.removeIf { (_, pair) -> pair.first.roomId == clearPendingRoomId }
        }
        activeKeyProvider = null
        keyRingState.clear()
        _remoteVideoTrack.value = null
        _remoteVideoTracks.value = emptyMap()
        _localVideoTrack.value = null
        _roomState.value = null
        try {
            liveKitRoom?.disconnect()
            liveKitRoom?.release()
        } catch (_: Exception) {
        }
        liveKitRoom = null
    }

    private fun CallEndpointCompat.toAudioRouteOption(): CallAudioRouteOption {
        val routeType = when (type) {
            CallEndpointCompat.TYPE_EARPIECE -> CallAudioRouteType.Earpiece
            CallEndpointCompat.TYPE_SPEAKER -> CallAudioRouteType.Speaker
            CallEndpointCompat.TYPE_BLUETOOTH -> CallAudioRouteType.Bluetooth
            CallEndpointCompat.TYPE_WIRED_HEADSET -> CallAudioRouteType.WiredHeadset
            else -> CallAudioRouteType.Other
        }
        val fallbackLabel = when (routeType) {
            CallAudioRouteType.Earpiece -> "Phone"
            CallAudioRouteType.Speaker -> "Speaker"
            CallAudioRouteType.Bluetooth -> "Bluetooth"
            CallAudioRouteType.WiredHeadset -> "Headset"
            CallAudioRouteType.Other -> "Audio"
        }
        val rawName = name.toString().trim()
        val label = if (routeType == CallAudioRouteType.Bluetooth && rawName.isNotEmpty()) {
            rawName
        } else {
            fallbackLabel
        }
        return CallAudioRouteOption(
            id = identifier.toString(),
            label = label,
            type = routeType,
        )
    }

    private companion object {
        const val TAG = "ChatCall"
        const val RECENT_RING_TTL_MS = 90_000L
        const val RING_TIMEOUT_MS = 45_000L
    }
}
