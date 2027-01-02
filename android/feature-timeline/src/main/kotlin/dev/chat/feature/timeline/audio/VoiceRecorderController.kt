package dev.chat.feature.timeline.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Owns Android [MediaRecorder] lifecycle and amplitude sampling outside Compose recomposition.
 * Always call [release] when the hosting timeline screen leaves composition.
 */
class VoiceRecorderController(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _recordingSeconds = MutableStateFlow(0)
    val recordingSeconds: StateFlow<Int> = _recordingSeconds.asStateFlow()

    private val _currentAmplitude = MutableStateFlow(0f)
    val currentAmplitude: StateFlow<Float> = _currentAmplitude.asStateFlow()

    private val _liveWaveform = MutableStateFlow<ImmutableList<Int>>(persistentListOf())
    val liveWaveform: StateFlow<ImmutableList<Int>> = _liveWaveform.asStateFlow()

    private var activeRecorder: MediaRecorder? = null
    private var activeAudioFile: File? = null
    private var recordingStartMs: Long = 0L
    private val recordedSamples = mutableListOf<Int>()
    private var samplingJob: Job? = null

    fun start(): Boolean {
        if (_isRecording.value) return true

        var recorder: MediaRecorder? = null
        var outFile: File? = null
        return try {
            val outDir = File(appContext.cacheDir, "voice_notes").apply { mkdirs() }
            outFile = File(outDir, "voice_${System.currentTimeMillis()}.m4a")
            recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44100)
            recorder.setAudioEncodingBitRate(64000)
            recorder.setOutputFile(outFile.absolutePath)
            recorder.prepare()
            recorder.start()

            recordedSamples.clear()
            activeRecorder = recorder
            activeAudioFile = outFile
            recordingStartMs = SystemClock.elapsedRealtime()
            _recordingSeconds.value = 0
            _currentAmplitude.value = 0f
            _liveWaveform.value = persistentListOf()
            _isLocked.value = false
            _isRecording.value = true

            samplingJob?.cancel()
            samplingJob = scope.launch {
                var smoothed = 0f
                while (isActive && _isRecording.value) {
                    delay(80L)
                    _recordingSeconds.value =
                        ((SystemClock.elapsedRealtime() - recordingStartMs) / 1000L).toInt()
                    val amp = try {
                        activeRecorder?.maxAmplitude ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    val normalized = (amp / 22000f).coerceIn(0f, 1f)
                    smoothed = (smoothed * 0.45f + normalized * 0.55f).coerceIn(0f, 1f)
                    _currentAmplitude.value = smoothed
                    val pct = (normalized * 88f + 12f).toInt().coerceIn(12, 100)
                    recordedSamples.add(pct)
                    _liveWaveform.value = recordedSamples.takeLast(LIVE_WAVEFORM_WINDOW).toImmutableList()
                }
            }
            true
        } catch (_: Exception) {
            try {
                recorder?.release()
            } catch (_: Exception) {
            }
            outFile?.delete()
            activeRecorder = null
            activeAudioFile = null
            _recordingSeconds.value = 0
            _currentAmplitude.value = 0f
            _liveWaveform.value = persistentListOf()
            _isLocked.value = false
            _isRecording.value = false
            false
        }
    }

    fun lock() {
        if (_isRecording.value) {
            _isLocked.value = true
        }
    }

    fun finish(
        send: Boolean,
        minDurationMs: Long = 0L,
        onTooShort: () -> Unit = {},
        onCompleted: (File, Long, List<Int>) -> Unit = { _, _, _ -> },
    ) {
        samplingJob?.cancel()
        samplingJob = null

        val recorder = activeRecorder
        val file = activeAudioFile
        if (recorder == null && file == null) {
            recordingStartMs = 0L
            recordedSamples.clear()
            _isRecording.value = false
            _isLocked.value = false
            _recordingSeconds.value = 0
            _currentAmplitude.value = 0f
            _liveWaveform.value = persistentListOf()
            return
        }

        val rawElapsedMs = if (recordingStartMs > 0L) {
            (SystemClock.elapsedRealtime() - recordingStartMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val elapsedMs = rawElapsedMs.coerceAtLeast(300L)
        val samplesSnapshot = recordedSamples.toList()

        activeRecorder = null
        activeAudioFile = null
        recordingStartMs = 0L
        recordedSamples.clear()
        _isRecording.value = false
        _isLocked.value = false
        _recordingSeconds.value = 0
        _currentAmplitude.value = 0f
        _liveWaveform.value = persistentListOf()

        var stopSucceeded = false
        try {
            if (recorder != null) {
                recorder.stop()
                stopSucceeded = true
            }
        } catch (_: Exception) {
            // Short or interrupted recording failed to finalize MP4 container
        }
        try {
            recorder?.release()
        } catch (_: Exception) {
        }

        if (send && minDurationMs > 0L && rawElapsedMs < minDurationMs) {
            file?.delete()
            onTooShort()
            return
        }

        if (send && stopSucceeded && file != null && file.exists() && file.length() > 0L) {
            val samples = if (samplesSnapshot.isEmpty()) {
                DEFAULT_WAVEFORM
            } else {
                samplesSnapshot.takeLast(48)
            }
            onCompleted(file, elapsedMs, samples)
        } else {
            file?.delete()
        }
    }

    fun release() {
        finish(send = false)
    }

    private companion object {
        const val LIVE_WAVEFORM_WINDOW = 32
        val DEFAULT_WAVEFORM = listOf(25, 45, 70, 55, 80, 60, 40, 65, 50, 35)
    }
}
