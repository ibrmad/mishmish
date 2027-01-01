package dev.chat.feature.timeline.audio

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.chat.core.rust.media.MatrixMediaRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

@Immutable
data class VoicePlaybackState(
    val activeId: String? = null,
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val speed: Float = 1.0f,
)

/**
 * Single shared Media3 [ExoPlayer] controller for a timeline screen.
 * Guarantees at most one voice note plays at a time and cleanly releases the player on dispose.
 */
class VoicePlaybackController(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext

    private val _state = MutableStateFlow(VoicePlaybackState())
    val state: StateFlow<VoicePlaybackState> = _state.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var released = false

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                stopProgressPolling()
                _state.value = _state.value.copy(
                    isPlaying = false,
                    progress = 0f,
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopProgressPolling()
            _state.value = VoicePlaybackState(speed = _state.value.speed)
        }
    }

    fun togglePlay(
        stableId: String,
        mxcUri: String,
        encryptedFileJson: String?,
        resolver: suspend (MatrixMediaRequest) -> File?,
    ) {
        if (released) return

        val current = _state.value
        if (current.activeId == stableId) {
            if (!mxcUri.startsWith("mxc://")) {
                _state.value = current.copy(isPlaying = !current.isPlaying)
                return
            }

            if (loadJob?.isActive == true) {
                loadJob?.cancel()
                loadJob = null
                _state.value = VoicePlaybackState(speed = current.speed)
                return
            }

            val player = exoPlayer
            if (player != null) {
                if (player.isPlaying) {
                    player.pause()
                    stopProgressPolling()
                    _state.value = current.copy(isPlaying = false)
                } else {
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.seekTo(0L)
                        _state.value = current.copy(progress = 0f)
                    }
                    player.play()
                    _state.value = _state.value.copy(isPlaying = true)
                    startProgressPolling()
                }
                return
            }
        }

        // Switching to a new voice note: stop any prior load or playback first.
        loadJob?.cancel()
        loadJob = null
        stopProgressPolling()
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()

        if (!mxcUri.startsWith("mxc://")) {
            _state.value = VoicePlaybackState(
                activeId = stableId,
                isPlaying = true,
                progress = 0f,
                speed = current.speed,
            )
            return
        }

        _state.value = VoicePlaybackState(
            activeId = stableId,
            isPlaying = false,
            progress = 0f,
            speed = current.speed,
        )

        loadJob = scope.launch {
            val file = try {
                resolver(
                    MatrixMediaRequest(
                        mxcUri = mxcUri,
                        encryptedFileJson = encryptedFileJson,
                        isThumbnail = false,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            if (released || _state.value.activeId != stableId) return@launch
            if (file == null || !file.exists()) {
                _state.value = VoicePlaybackState(speed = _state.value.speed)
                return@launch
            }

            val player = getOrCreatePlayer()
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.setPlaybackSpeed(_state.value.speed)
            player.prepare()
            player.play()
            _state.value = VoicePlaybackState(
                activeId = stableId,
                isPlaying = true,
                progress = 0f,
                speed = _state.value.speed,
            )
            startProgressPolling()
        }
    }

    fun cycleSpeed() {
        if (released) return
        val nextSpeed = when {
            _state.value.speed < 1.25f -> 1.5f
            _state.value.speed < 1.75f -> 2.0f
            else -> 1.0f
        }
        _state.value = _state.value.copy(speed = nextSpeed)
        exoPlayer?.setPlaybackSpeed(nextSpeed)
    }

    fun seekTo(stableId: String, fraction: Float) {
        if (released || _state.value.activeId != stableId) return
        val clamped = fraction.coerceIn(0f, 1f)
        _state.value = _state.value.copy(progress = clamped)
        exoPlayer?.let { player ->
            if (player.duration > 0L) {
                player.seekTo((player.duration * clamped).toLong())
            }
        }
    }

    fun stop() {
        loadJob?.cancel()
        loadJob = null
        stopProgressPolling()
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _state.value = VoicePlaybackState(speed = _state.value.speed)
    }

    fun release() {
        released = true
        loadJob?.cancel()
        loadJob = null
        stopProgressPolling()
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.release()
        exoPlayer = null
        _state.value = VoicePlaybackState()
    }

    private fun getOrCreatePlayer(): ExoPlayer {
        return exoPlayer ?: ExoPlayer.Builder(appContext).build().apply {
            addListener(playerListener)
            exoPlayer = this
        }
    }

    private fun startProgressPolling() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive && _state.value.isPlaying) {
                val player = exoPlayer
                if (player != null && player.duration > 0L) {
                    val fraction = (player.currentPosition.toFloat() / player.duration.toFloat())
                        .coerceIn(0f, 1f)
                    _state.value = _state.value.copy(progress = fraction)
                }
                delay(80L)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }
}
