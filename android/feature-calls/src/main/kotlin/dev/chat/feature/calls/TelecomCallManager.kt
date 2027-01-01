package dev.chat.feature.calls

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.telecom.CallsManager
import dev.chat.core.rust.model.IncomingCallSignalUi
import io.livekit.android.LiveKit
import io.livekit.android.RoomOptions
import io.livekit.android.e2ee.E2EEOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ActiveCallUiState(
    val callId: String,
    val roomId: String,
    val roomTitle: String,
    val isVideo: Boolean,
    val isDirect: Boolean = true,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val e2eeSFrameActive: Boolean = false,
    val remoteParticipantCount: Int = 0,
    val statusLabel: String = "Connecting…",
)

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
 * Manages active foreground MatrixRTC VoIP calls over `io.livekit:livekit-android` with strict
 * fail-closed SFrame E2EE and in-app incoming call ringing.
 */
class TelecomCallManager(context: Context) {

    private val appContext = context.applicationContext
    private val callsManager = CallsManager(appContext)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var liveKitRoom: Room? = null
    private var eventJob: Job? = null
    private var ringTimeoutJob: Job? = null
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
    }

    fun onIncomingCallSignal(signal: IncomingCallSignalUi) {
        val now = System.currentTimeMillis()
        // Prune expired cached rings so recentRingsByRoom stays bounded
        recentRingsByRoom.entries.removeIf { (_, pair) -> now - pair.second > RECENT_RING_TTL_MS }

        if (signal.isRing) {
            if (signal.sframeKey.isBlank()) {
                Log.w("ChatCall", "Ignoring incoming call ring without SFrame key")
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
            startRingtone()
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
                endCall()
            }
        }
    }

    /**
     * Returns a recent (< 90s) incoming call ring for [roomId] so tapping Call manually
     * joins the peer's existing call with the exact same `callId` and `sframeKey`.
     */
    fun peekRecentIncomingForRoom(roomId: String): IncomingCallUiState? {
        val (ring, ts) = recentRingsByRoom[roomId] ?: return null
        if (System.currentTimeMillis() - ts > 90_000L) {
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
        sframeEnabled: Boolean = false,
        statusLabel: String = "Connecting…",
    ) {
        stopRingtone()
        _incomingCall.value = null
        _activeCall.value = ActiveCallUiState(
            callId = callId,
            roomId = roomId,
            roomTitle = roomTitle,
            isVideo = isVideo,
            isDirect = isDirect,
            isSpeakerOn = isVideo,
            e2eeSFrameActive = sframeEnabled,
            statusLabel = statusLabel,
        )
        applySpeakerphone(isVideo)
    }

    fun connectToLiveKit(
        livekitUrl: String,
        jwtToken: String,
        enableVideo: Boolean,
        sframeKey: String? = null,
    ) {
        scope.launch {
            try {
                cleanupLiveKit()
                updateStatus("Connecting…")
                LiveKit.init(appContext)
                // Fail-closed: never silently downgrade an encrypted call to plaintext
                val key = sframeKey?.takeIf { it.isNotBlank() }
                    ?: run {
                        Log.e("ChatCall", "Missing SFrame E2EE key; aborting call")
                        updateStatus("Couldn't start secure call")
                        endCall()
                        return@launch
                    }
                val room = try {
                    val options = RoomOptions(e2eeOptions = E2EEOptions(sharedKey = key))
                    LiveKit.create(appContext = appContext, options = options)
                } catch (t: Throwable) {
                    Log.e("ChatCall", "SFrame E2EE initialization failed; refusing unencrypted fallback", t)
                    updateStatus("Couldn't start call")
                    endCall()
                    return@launch
                }
                liveKitRoom = room
                _roomState.value = room
                hadRemotePeer = false
                _activeCall.value = _activeCall.value?.copy(e2eeSFrameActive = true)

                eventJob = launch {
                    room.events.collect { event ->
                        when (event) {
                            is RoomEvent.ParticipantConnected -> {
                                Log.d("ChatCall", "Peer joined: ${event.participant.identity}")
                                hadRemotePeer = true
                                refreshRemoteState(room)
                            }

                            is RoomEvent.ParticipantDisconnected -> {
                                Log.d("ChatCall", "Peer left: ${event.participant.identity}")
                                val isDirectCall = _activeCall.value?.isDirect == true
                                if (isDirectCall && hadRemotePeer && room.remoteParticipants.isEmpty()) {
                                    endCall()
                                } else {
                                    refreshRemoteState(room)
                                }
                            }

                            is RoomEvent.TrackSubscribed -> {
                                Log.d("ChatCall", "Subscribed track: ${event.track.kind} from ${event.participant.identity}")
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
                                Log.d("ChatCall", "Remote track published: ${event.publication.kind}")
                                refreshRemoteState(room)
                            }

                            is RoomEvent.FailedToConnect -> {
                                Log.e("ChatCall", "LiveKit FailedToConnect: ${event.error.message}")
                                updateStatus("Connection failed: ${event.error.message}")
                            }

                            is RoomEvent.Disconnected -> {
                                Log.d("ChatCall", "LiveKit Disconnected: ${event.reason}")
                                endCall()
                            }

                            else -> Unit
                        }
                    }
                }

                Log.d("ChatCall", "Connecting LiveKit room=$livekitUrl sframe=${key != null}")
                room.connect(livekitUrl, jwtToken)
                room.localParticipant.setMicrophoneEnabled(true)
                if (enableVideo) {
                    room.localParticipant.setCameraEnabled(true)
                    _localVideoTrack.value =
                        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                }
                refreshRemoteState(room)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ChatCall", "LiveKit connect failed", e)
                updateStatus("Call failed: ${e.message ?: "connection error"}")
            }
        }
    }

    private fun refreshRemoteState(room: Room) {
        val count = room.remoteParticipants.size
        if (count > 0) hadRemotePeer = true
        if (_remoteVideoTrack.value == null) {
            _remoteVideoTrack.value = findFirstRemoteVideo(room)
        }
        val status = when {
            count > 1 -> "Connected · $count in call"
            count == 1 -> "Connected"
            else -> "Ringing…"
        }
        _activeCall.value = _activeCall.value?.copy(
            remoteParticipantCount = count,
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
        val nextMuted = !(_activeCall.value?.isMuted ?: false)
        _activeCall.value = _activeCall.value?.copy(isMuted = nextMuted)
        scope.launch {
            try {
                liveKitRoom?.localParticipant?.setMicrophoneEnabled(!nextMuted)
            } catch (_: Exception) {
            }
        }
    }

    fun toggleSpeaker() {
        val nextSpeaker = !(_activeCall.value?.isSpeakerOn ?: false)
        _activeCall.value = _activeCall.value?.copy(isSpeakerOn = nextSpeaker)
        applySpeakerphone(nextSpeaker)
    }

    fun switchCamera() {
        try {
            val localTrack = liveKitRoom
                ?.localParticipant
                ?.getTrackPublication(Track.Source.CAMERA)
                ?.track as? LocalVideoTrack
            localTrack?.switchCamera()
        } catch (e: Exception) {
            Log.w("ChatCall", "switchCamera failed: ${e.message}")
        }
    }

    private fun applySpeakerphone(enable: Boolean) {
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
        } catch (_: Exception) {
        }
    }

    fun toggleVideo() {
        val nextVideo = !(_activeCall.value?.isVideo ?: false)
        _activeCall.value = _activeCall.value?.copy(isVideo = nextVideo)
        scope.launch {
            try {
                val room = liveKitRoom ?: return@launch
                room.localParticipant.setCameraEnabled(nextVideo)
                _localVideoTrack.value = if (nextVideo) {
                    room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                } else {
                    null
                }
            } catch (_: Exception) {
            }
        }
    }

    fun endCall(): ActiveCallUiState? {
        val ended = _activeCall.value
        ended?.roomId?.let { recentRingsByRoom.remove(it) }
        stopRingtone()
        cleanupLiveKit()
        applySpeakerphone(false)
        _activeCall.value = null
        return ended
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

    private fun cleanupLiveKit() {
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

    private companion object {
        const val RECENT_RING_TTL_MS = 90_000L
        const val RING_TIMEOUT_MS = 45_000L
    }
}
