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
import dev.chat.core.rust.model.IncomingCallSignalUi
import io.livekit.android.AudioOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.e2ee.E2EEOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
data class ActiveCallUiState(
    val callId: String,
    val roomId: String,
    val roomTitle: String,
    val isVideo: Boolean,
    val isDirect: Boolean = true,
    val isOutgoing: Boolean = true,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isOnHold: Boolean = false,
    val e2eeSFrameActive: Boolean = false,
    val remoteParticipantCount: Int = 0,
    val connectedSinceMs: Long? = null,
    val statusLabel: String = "Connecting…",
    val activeAudioRoute: CallAudioRouteOption? = null,
    val availableAudioRoutes: ImmutableList<CallAudioRouteOption> = persistentListOf(),
)

@Immutable
data class IncomingCallUiState(
    val callId: String,
    val roomId: String,
    val roomTitle: String,
    val callerName: String,
    val isVideo: Boolean,
    val sframeKey: String,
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

    private var liveKitRoom: Room? = null
    private var connectJob: Job? = null
    private var eventJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var activeCallControlScope: CallControlScope? = null
    private var telecomDisconnectSignal: CompletableDeferred<TelecomDisconnectRequest>? = null
    private var telecomEndpoints: List<CallEndpointCompat> = emptyList()
    private var activeRingtone: Ringtone? = null
    private var hadRemotePeer: Boolean = false
    private val recentRingsByRoom = java.util.concurrent.ConcurrentHashMap<String, Pair<IncomingCallUiState, Long>>()

    private val _roomState = MutableStateFlow<Room?>(null)
    val roomState: StateFlow<Room?> = _roomState.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallUiState?>(null)
    val activeCall: StateFlow<ActiveCallUiState?> = _activeCall.asStateFlow()

    private val _incomingCall = MutableStateFlow<IncomingCallUiState?>(null)
    val incomingCall: StateFlow<IncomingCallUiState?> = _incomingCall.asStateFlow()

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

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
            if (signal.sframeKey.isBlank()) {
                Log.w(TAG, "Ignoring incoming call ring without SFrame key")
                return
            }
            val state = IncomingCallUiState(
                callId = signal.callId,
                roomId = signal.roomId,
                roomTitle = signal.roomName,
                callerName = signal.callerName,
                isVideo = signal.isVideo,
                sframeKey = signal.sframeKey,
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
                if (_incomingCall.value?.callId == signal.callId) {
                    stopRingtone()
                    _incomingCall.value = null
                }
            }
        } else {
            recentRingsByRoom.remove(signal.roomId)
            // Peer hung up or declined — stop ringing; only auto-end an active call for 1:1 DMs
            if (_incomingCall.value?.callId == signal.callId || _incomingCall.value?.roomId == signal.roomId) {
                ringTimeoutJob?.cancel()
                stopRingtone()
                _incomingCall.value = null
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
     * Returns a recent (< 90s) incoming call ring for [roomId] so tapping Call manually
     * joins the peer's existing call with the exact same `callId` and `sframeKey`.
     */
    fun peekRecentIncomingForRoom(roomId: String): IncomingCallUiState? {
        val (ring, ts) = recentRingsByRoom[roomId] ?: return null
        if (System.currentTimeMillis() - ts > RECENT_RING_TTL_MS) {
            recentRingsByRoom.remove(roomId)
            return null
        }
        return ring
    }

    fun dismissIncomingCall(): IncomingCallUiState? {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        stopRingtone()
        val current = _incomingCall.value
        _incomingCall.value = null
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
    ) {
        stopRingtone()
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        cleanupLiveKit()
        _incomingCall.value = null
        _activeCall.value = ActiveCallUiState(
            callId = callId,
            roomId = roomId,
            roomTitle = roomTitle,
            isVideo = isVideo,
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
                        val current = _activeCall.value
                        if (current != null && current.callId == callId) {
                            cleanupAfterSystemDisconnect(current)
                        }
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

    private fun cleanupAfterSystemDisconnect(ended: ActiveCallUiState) {
        recentRingsByRoom.remove(ended.roomId)
        stopRingtone()
        cleanupLiveKit()
        if (usingFallbackAudio) {
            usingFallbackAudio = false
            applyFallbackSpeakerphone(false)
        }
        _activeCall.value = null
        activeCallControlScope = null
        telecomEndpoints = emptyList()
        onSystemCallEnded?.invoke(ended.roomId, ended.callId)
    }

    fun connectToLiveKit(
        callId: String,
        livekitUrl: String,
        jwtToken: String,
        sframeKey: String? = null,
    ) {
        connectJob?.cancel()
        connectJob = scope.launch {
            var createdRoom: Room? = null
            try {
                if (_activeCall.value?.callId != callId) return@launch
                cleanupLiveKit(cancelConnect = false)
                updateStatus("Connecting…")
                LiveKit.init(appContext)
                // Fail-closed: never silently downgrade an encrypted call to plaintext
                val key = sframeKey?.takeIf { it.isNotBlank() }
                    ?: run {
                        Log.e(TAG, "Missing SFrame E2EE key; aborting call")
                        updateStatus("Couldn't start secure call")
                        endCall(disconnectCauseCode = DisconnectCause.ERROR)
                        return@launch
                    }
                val room = try {
                    val options = RoomOptions(e2eeOptions = E2EEOptions(sharedKey = key))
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
                    Log.e(TAG, "SFrame E2EE initialization failed; refusing unencrypted fallback", t)
                    updateStatus("Couldn't start call")
                    endCall(disconnectCauseCode = DisconnectCause.ERROR)
                    return@launch
                }
                createdRoom = room
                if (_activeCall.value?.callId != callId) {
                    room.release()
                    return@launch
                }
                liveKitRoom = room
                _roomState.value = room
                hadRemotePeer = false
                _activeCall.value = _activeCall.value?.copy(e2eeSFrameActive = true)

                eventJob = launch {
                    room.events.collect { event ->
                        if (_activeCall.value?.callId != callId) return@collect
                        when (event) {
                            is RoomEvent.ParticipantConnected -> {
                                Log.d(TAG, "Peer joined: ${event.participant.identity}")
                                hadRemotePeer = true
                                refreshRemoteState(room)
                            }

                            is RoomEvent.ParticipantDisconnected -> {
                                Log.d(TAG, "Peer left: ${event.participant.identity}")
                                val isDirectCall = _activeCall.value?.isDirect == true
                                if (isDirectCall && hadRemotePeer && room.remoteParticipants.isEmpty()) {
                                    endCall(disconnectCauseCode = DisconnectCause.REMOTE)
                                } else {
                                    refreshRemoteState(room)
                                }
                            }

                            is RoomEvent.TrackSubscribed -> {
                                Log.d(TAG, "Subscribed track: ${event.track.kind} from ${event.participant.identity}")
                                if (event.track is VideoTrack) {
                                    _remoteVideoTrack.value = event.track as VideoTrack
                                }
                                refreshRemoteState(room)
                            }

                            is RoomEvent.TrackUnsubscribed -> {
                                if (event.track is VideoTrack && _remoteVideoTrack.value == event.track) {
                                    _remoteVideoTrack.value = findFirstRemoteVideo(room)
                                }
                                refreshRemoteState(room)
                            }

                            is RoomEvent.TrackPublished -> {
                                Log.d(TAG, "Remote track published: ${event.publication.kind}")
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

                Log.d(TAG, "Connecting LiveKit room=$livekitUrl sframe=true")
                room.connect(livekitUrl, jwtToken)

                // Re-verify call is still active after network connect so a quick hangup never leaves
                // an orphaned room capturing mic/camera in the background.
                val liveState = _activeCall.value
                if (liveState == null || liveState.callId != callId) {
                    cleanupLiveKit(cancelConnect = false)
                    return@launch
                }

                val shouldEnableMic = !liveState.isMuted && !liveState.isOnHold
                room.localParticipant.setMicrophoneEnabled(shouldEnableMic)
                if (liveState.isVideo && hasCameraPermission()) {
                    room.localParticipant.setCameraEnabled(true)
                    _localVideoTrack.value =
                        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                }
                refreshRemoteState(room)
            } catch (e: CancellationException) {
                if (createdRoom != null && liveKitRoom === createdRoom) {
                    cleanupLiveKit(cancelConnect = false)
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

    private fun refreshRemoteState(room: Room) {
        val current = _activeCall.value ?: return
        val count = room.remoteParticipants.size
        if (count > 0) hadRemotePeer = true
        if (_remoteVideoTrack.value == null) {
            _remoteVideoTrack.value = findFirstRemoteVideo(room)
        }
        val connectedAt = current.connectedSinceMs ?: if (count > 0) System.currentTimeMillis() else null
        val status = when {
            current.isOnHold -> "On hold"
            count > 1 -> "Connected · $count in call"
            count == 1 -> "Connected"
            else -> "Ringing…"
        }
        _activeCall.value = current.copy(
            remoteParticipantCount = count,
            connectedSinceMs = connectedAt,
            statusLabel = status,
        )
    }

    private fun findFirstRemoteVideo(room: Room): VideoTrack? {
        for (participant in room.remoteParticipants.values) {
            for ((_, track) in participant.videoTrackPublications) {
                if (track is VideoTrack) return track
            }
        }
        return null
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
            val localTrack = liveKitRoom
                ?.localParticipant
                ?.getTrackPublication(Track.Source.CAMERA)
                ?.track as? LocalVideoTrack
            localTrack?.switchCamera()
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
            if (room != null) {
                try {
                    room.localParticipant.setCameraEnabled(nextVideo)
                    _localVideoTrack.value = if (nextVideo) {
                        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                    } else {
                        null
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "setCameraEnabled($nextVideo) failed: ${e.message}")
                    return@launch
                }
            }
            if (_activeCall.value?.callId != callId) return@launch
            _activeCall.value = _activeCall.value?.copy(isVideo = nextVideo)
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

    fun endCall(disconnectCauseCode: Int = DisconnectCause.LOCAL): ActiveCallUiState? {
        val ended = _activeCall.value
        ended?.roomId?.let { recentRingsByRoom.remove(it) }
        stopRingtone()
        cleanupLiveKit()
        signalTelecomDisconnect(disconnectCauseCode, initiatedBySystem = false)
        if (usingFallbackAudio) {
            usingFallbackAudio = false
            applyFallbackSpeakerphone(false)
        }
        _activeCall.value = null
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

    private fun cleanupLiveKit(cancelConnect: Boolean = true) {
        if (cancelConnect) {
            connectJob?.cancel()
            connectJob = null
        }
        eventJob?.cancel()
        eventJob = null
        hadRemotePeer = false
        _remoteVideoTrack.value = null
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
