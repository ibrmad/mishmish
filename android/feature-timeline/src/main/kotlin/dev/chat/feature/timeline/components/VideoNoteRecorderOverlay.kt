package dev.chat.feature.timeline.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.PaperPlaneTilt
import com.adamglin.phosphoricons.regular.ArrowsClockwise
import com.adamglin.phosphoricons.regular.Trash
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

private const val VIDEO_NOTE_MAX_MS = 60_000L
private const val VIDEO_NOTE_MIN_MS = 500L
private const val VIDEO_NOTE_TAG = "VideoNoteRecorder"

/**
 * Circular Camera2 + MediaRecorder overlay for recording up to 60-second square MP4 video notes.
 * All camera and MediaRecorder operations are serialized on a dedicated background HandlerThread
 * with explicit Surface cleanup and Activity lifecycle pause/stop teardown.
 */
@Composable
fun VideoNoteRecorderOverlay(
    onRecorded: (file: File, durationMs: Long, sizePx: Int) -> Unit,
    onTooShort: () -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()

    val latestOnRecorded by rememberUpdatedState(onRecorded)
    val latestOnTooShort by rememberUpdatedState(onTooShort)
    val latestOnError by rememberUpdatedState(onError)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    var useFrontCamera by remember { mutableStateOf(true) }
    var isStarting by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var isStopping by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var recordStartMs by remember { mutableLongStateOf(0L) }

    val controller = remember(context) {
        Camera2VideoNoteController(
            context = context,
            onRecordingStarted = { startedAtMs ->
                isStarting = false
                recordStartMs = startedAtMs
                isRecording = true
                ChatHaptics.confirm(view)
            },
            onRecordingAborted = { errorMsg ->
                isStarting = false
                isRecording = false
                isStopping = false
                if (errorMsg != null) latestOnError(errorMsg)
            },
            onError = { msg ->
                isStarting = false
                isRecording = false
                isStopping = false
                latestOnError(msg)
            },
        )
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    if (isRecording || isStarting) {
                        isStarting = false
                        isRecording = false
                        isStopping = true
                        controller.stopRecording(keepFile = false) { _, _, _ ->
                            isStopping = false
                            latestOnDismiss()
                        }
                    } else if (!isStopping) {
                        controller.pauseCamera()
                    }
                }

                Lifecycle.Event.ON_RESUME -> {
                    if (!isRecording && !isStarting && !isStopping) {
                        controller.resumeCameraIfNeeded(useFrontCamera)
                    }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.releaseAll()
        }
    }

    fun finishRecording(send: Boolean) {
        if (isStopping) return
        if (!isRecording && !isStarting) {
            if (!send) latestOnDismiss()
            return
        }
        val wasActuallyRecording = isRecording
        val recordedMs = if (wasActuallyRecording) {
            (System.currentTimeMillis() - recordStartMs).coerceAtLeast(0L)
        } else {
            0L
        }
        isStarting = false
        isRecording = false
        isStopping = true

        val shouldKeep = send && wasActuallyRecording && recordedMs >= VIDEO_NOTE_MIN_MS
        controller.stopRecording(keepFile = shouldKeep) { file, sidePx, durationMs ->
            isStopping = false
            if (!send) {
                latestOnDismiss()
                return@stopRecording
            }
            val finalDuration = maxOf(recordedMs, durationMs)
            if (!wasActuallyRecording || finalDuration < VIDEO_NOTE_MIN_MS) {
                file?.delete()
                latestOnTooShort()
                latestOnDismiss()
                return@stopRecording
            }
            if (file != null && file.exists() && file.length() > 0L) {
                ChatHaptics.confirm(view)
                latestOnRecorded(file, finalDuration, sidePx)
            } else {
                file?.delete()
                latestOnError("Couldn't save video note")
                latestOnDismiss()
            }
        }
    }

    LaunchedEffect(isRecording) {
        if (!isRecording) {
            elapsedMs = 0L
            return@LaunchedEffect
        }
        while (isRecording) {
            val current = (System.currentTimeMillis() - recordStartMs).coerceAtLeast(0L)
            elapsedMs = current
            if (current >= VIDEO_NOTE_MAX_MS) {
                finishRecording(send = true)
                break
            }
            delay(50L)
        }
    }

    BackHandler {
        finishRecording(send = false)
    }

    val progressFraction by animateFloatAsState(
        targetValue = (elapsedMs.toFloat() / VIDEO_NOTE_MAX_MS.toFloat()).coerceIn(0f, 1f),
        animationSpec = tween(if (reduced) 1 else 60),
        label = "video_note_progress",
    )
    val elapsedSec = ((elapsedMs + 500L) / 1000L).toInt().coerceAtMost(60)
    val timerLabel = "%d:%02d / 1:00".format(elapsedSec / 60, elapsedSec % 60)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xF0120F0D))
            // Consume backdrop touches so taps never pass through to TimelineScreen beneath
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        // Top header bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Video note",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFFAF7F2),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = timerLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = if (isRecording) Color(0xFFF79B7D) else Color(0xFFC8BFB6),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!isRecording && !isStarting && !isStopping) {
                    ViewerHeaderActionButton(
                        icon = PhosphorIcons.Regular.ArrowsClockwise,
                        contentDescription = "Flip camera",
                        onClick = { useFrontCamera = !useFrontCamera },
                    )
                }
                ViewerHeaderActionButton(
                    icon = PhosphorIcons.Bold.X,
                    contentDescription = "Close video note recorder",
                    onClick = { finishRecording(send = false) },
                )
            }
        }

        // Centered circular camera viewfinder with coral recording ring
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(284.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 4.dp.toPx()
                drawArc(
                    color = Color.White.copy(alpha = 0.16f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = strokePx),
                )
                if (progressFraction > 0f) {
                    drawArc(
                        color = palette.accent,
                        startAngle = -90f,
                        sweepAngle = 360f * progressFraction,
                        useCenter = false,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(268.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1F1A17))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    surface: SurfaceTexture,
                                    width: Int,
                                    height: Int,
                                ) {
                                    controller.attachTexture(this@apply, width, height, useFrontCamera)
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    surface: SurfaceTexture,
                                    width: Int,
                                    height: Int,
                                ) {
                                    controller.updateTransformForSize(this@apply, width, height)
                                }

                                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                    controller.onTextureDestroyed()
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                            }
                        }
                    },
                    update = { textureView ->
                        if (textureView.isAvailable && !isRecording && !isStarting && !isStopping) {
                            controller.switchLensIfNeeded(textureView, useFrontCamera)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Bottom controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = when {
                    isStopping -> "Saving video note…"
                    isRecording -> "Recording · Tap send when finished"
                    isStarting -> "Starting camera…"
                    else -> "Tap the button to record a circular video note"
                },
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFC8BFB6),
            )
            Spacer(Modifier.height(18.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                if (isRecording || isStarting) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .tactileClickable(
                                onClick = { finishRecording(send = false) },
                                feedback = TactileFeedback.Tap,
                                pressedScale = 0.90f,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Regular.Trash,
                            contentDescription = "Cancel video note",
                            tint = Color(0xFFFAF7F2),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                // Primary Record / Stop-and-Send button
                val shutterLabel = if (isRecording) "Send video note" else "Start recording video note"
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(3.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                        .tactileClickable(
                            onClick = {
                                if (isStopping) return@tactileClickable
                                if (!isRecording && !isStarting) {
                                    isStarting = true
                                    controller.startRecording()
                                } else {
                                    finishRecording(send = true)
                                }
                            },
                            onClickLabel = shutterLabel,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.90f,
                        )
                        .semantics { contentDescription = shutterLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isRecording) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = palette.accent,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = PhosphorIcons.Fill.PaperPlaneTilt,
                                    contentDescription = "Send video note",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                        )
                    }
                }
            }
        }
    }
}

private enum class VideoNoteCameraState {
    IDLE,
    OPENING,
    PREVIEWING,
    PREPARING_RECORDING,
    RECORDING,
    STOPPING,
    RELEASED,
}

/**
 * Single-threaded Camera2 + MediaRecorder state machine serialized on [cameraThread] so all
 * hardware handles, `Surface` instances, and blocking `MediaRecorder.prepare/stop` calls stay off
 * the Main thread and never race across callbacks.
 */
private class Camera2VideoNoteController(
    private val context: Context,
    private val onRecordingStarted: (startTimestampMs: Long) -> Unit,
    private val onRecordingAborted: (errorMessage: String?) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraThread = HandlerThread("VideoNoteCamera").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)

    // Owned exclusively by cameraThread
    private var state = VideoNoteCameraState.IDLE
    private var openGeneration = 0
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var recorderSurface: Surface? = null
    private var mediaRecorder: MediaRecorder? = null
    private var currentOutputFile: File? = null
    private var recordingStartedAtMs: Long = 0L
    private var previewTextureView: TextureView? = null
    private var activeLensFront: Boolean? = null
    private var videoSize: Size = Size(480, 480)
    private var sensorOrientation: Int = 90
    private var pendingStopCallback: ((File?, Int, Long) -> Unit)? = null

    private fun postToCamera(block: () -> Unit) {
        if (!cameraThread.isAlive) return
        cameraHandler.post(block)
    }

    private fun postToMain(block: () -> Unit) {
        mainHandler.post(block)
    }

    fun attachTexture(textureView: TextureView, width: Int, height: Int, front: Boolean) {
        postToCamera {
            if (state == VideoNoteCameraState.RELEASED) return@postToCamera
            previewTextureView = textureView
            activeLensFront = front
            openCameraOnThread(textureView, width, height, front)
        }
    }

    fun switchLensIfNeeded(textureView: TextureView, front: Boolean) {
        postToCamera {
            if (state == VideoNoteCameraState.RELEASED) return@postToCamera
            if (state == VideoNoteCameraState.PREPARING_RECORDING ||
                state == VideoNoteCameraState.RECORDING ||
                state == VideoNoteCameraState.STOPPING
            ) {
                return@postToCamera
            }
            if (activeLensFront == front && (cameraDevice != null || state == VideoNoteCameraState.OPENING)) {
                return@postToCamera
            }
            activeLensFront = front
            previewTextureView = textureView
            closeCameraOnThread()
            openCameraOnThread(textureView, textureView.width, textureView.height, front)
        }
    }

    fun updateTransformForSize(textureView: TextureView, width: Int, height: Int) {
        postToCamera {
            if (state == VideoNoteCameraState.RELEASED) return@postToCamera
            applyPreviewTransform(textureView, width, height)
        }
    }

    fun pauseCamera() {
        postToCamera {
            if (state == VideoNoteCameraState.RELEASED ||
                state == VideoNoteCameraState.IDLE ||
                state == VideoNoteCameraState.STOPPING
            ) {
                return@postToCamera
            }
            closeCameraOnThread()
            state = VideoNoteCameraState.IDLE
        }
    }

    fun resumeCameraIfNeeded(front: Boolean) {
        postToCamera {
            if (state != VideoNoteCameraState.IDLE) return@postToCamera
            val textureView = previewTextureView ?: return@postToCamera
            if (!textureView.isAvailable) return@postToCamera
            activeLensFront = front
            openCameraOnThread(textureView, textureView.width, textureView.height, front)
        }
    }

    fun onTextureDestroyed() {
        postToCamera {
            if (state == VideoNoteCameraState.RELEASED) return@postToCamera
            previewTextureView = null
            if (state == VideoNoteCameraState.RECORDING || state == VideoNoteCameraState.PREPARING_RECORDING) {
                stopRecordingOnThread(keepFile = false, callback = null)
                postToMain { onRecordingAborted(null) }
            } else {
                closeCameraOnThread()
                state = VideoNoteCameraState.IDLE
            }
        }
    }

    fun startRecording() {
        postToCamera {
            if (state != VideoNoteCameraState.PREVIEWING) {
                postToMain { onRecordingAborted(null) }
                return@postToCamera
            }
            val camera = cameraDevice
            val textureView = previewTextureView
            val surfaceTexture = textureView?.surfaceTexture
            if (camera == null || surfaceTexture == null) {
                postToMain { onRecordingAborted("Camera isn't ready yet") }
                return@postToCamera
            }

            state = VideoNoteCameraState.PREPARING_RECORDING
            val gen = openGeneration
            val dir = File(appContext.cacheDir, "video_notes").apply { mkdirs() }
            val outputFile = File(dir, "vn_${System.currentTimeMillis()}.mp4")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            try {
                closeSessionAndSurfacesOnThread()

                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setOutputFile(outputFile.absolutePath)
                recorder.setVideoEncodingBitRate(1_200_000)
                recorder.setVideoFrameRate(30)
                recorder.setVideoSize(videoSize.width, videoSize.height)
                recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(64_000)
                recorder.setAudioSamplingRate(44_100)
                recorder.setOrientationHint(computeOrientationHint())
                recorder.prepare()

                surfaceTexture.setDefaultBufferSize(videoSize.width, videoSize.height)
                val pSurface = Surface(surfaceTexture)
                val rSurface = recorder.surface
                previewSurface = pSurface
                recorderSurface = rSurface
                mediaRecorder = recorder
                currentOutputFile = outputFile

                val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                    addTarget(pSurface)
                    addTarget(rSurface)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                }

                @Suppress("DEPRECATION")
                camera.createCaptureSession(
                    listOf(pSurface, rSurface),
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            if (state != VideoNoteCameraState.PREPARING_RECORDING ||
                                cameraDevice !== camera ||
                                gen != openGeneration
                            ) {
                                try {
                                    session.close()
                                } catch (e: Exception) {
                                    Log.d(VIDEO_NOTE_TAG, "discard stale record session: ${e.message}")
                                }
                                releaseRecorderOnThread(wasStarted = false, keepFile = false)
                                val pendingCb = pendingStopCallback
                                pendingStopCallback = null
                                if (pendingCb != null) {
                                    postToMain { pendingCb(null, 480, 0L) }
                                }
                                return
                            }
                            captureSession = session
                            try {
                                session.setRepeatingRequest(builder.build(), null, cameraHandler)
                                recorder.start()
                                recordingStartedAtMs = System.currentTimeMillis()
                                state = VideoNoteCameraState.RECORDING
                                val startedAt = recordingStartedAtMs
                                postToMain { onRecordingStarted(startedAt) }
                            } catch (e: Exception) {
                                Log.w(VIDEO_NOTE_TAG, "recorder.start failed: ${e.message}")
                                closeSessionAndSurfacesOnThread()
                                releaseRecorderOnThread(wasStarted = false, keepFile = false)
                                restartPreviewOrIdleOnThread()
                                postToMain { onRecordingAborted("Couldn't start recording") }
                            }
                        }

                        override fun onConfigureFailed(session: CameraCaptureSession) {
                            if (state == VideoNoteCameraState.RELEASED ||
                                gen != openGeneration ||
                                cameraDevice !== camera
                            ) {
                                return
                            }
                            closeSessionAndSurfacesOnThread()
                            releaseRecorderOnThread(wasStarted = false, keepFile = false)
                            restartPreviewOrIdleOnThread()
                            val pendingCb = pendingStopCallback
                            pendingStopCallback = null
                            if (pendingCb != null) {
                                postToMain { pendingCb(null, 480, 0L) }
                            } else {
                                postToMain { onRecordingAborted("Couldn't configure video recording") }
                            }
                        }
                    },
                    cameraHandler,
                )
            } catch (e: Exception) {
                Log.w(VIDEO_NOTE_TAG, "startRecording setup failed: ${e.message}")
                try {
                    recorder.release()
                } catch (re: Exception) {
                    Log.d(VIDEO_NOTE_TAG, "recorder.release failed: ${re.message}")
                }
                outputFile.delete()
                mediaRecorder = null
                currentOutputFile = null
                closeSessionAndSurfacesOnThread()
                restartPreviewOrIdleOnThread()
                postToMain { onRecordingAborted("Couldn't start camera recording") }
            }
        }
    }

    fun stopRecording(
        keepFile: Boolean,
        onFinished: (file: File?, sizePx: Int, durationMs: Long) -> Unit,
    ) {
        postToCamera {
            stopRecordingOnThread(keepFile = keepFile, callback = onFinished)
        }
    }

    private fun stopRecordingOnThread(
        keepFile: Boolean,
        callback: ((File?, Int, Long) -> Unit)?,
    ) {
        when (state) {
            VideoNoteCameraState.PREPARING_RECORDING -> {
                // Cancel before recorder.start() ever runs; onConfigured will see STOPPING and discard cleanly
                state = VideoNoteCameraState.STOPPING
                openGeneration++
                pendingStopCallback = callback
                closeCameraOnThread()
                releaseRecorderOnThread(wasStarted = false, keepFile = false)
                val cb = pendingStopCallback
                pendingStopCallback = null
                if (state != VideoNoteCameraState.RELEASED) {
                    state = VideoNoteCameraState.IDLE
                }
                if (cb != null) {
                    postToMain { cb(null, 480, 0L) }
                }
            }

            VideoNoteCameraState.RECORDING -> {
                state = VideoNoteCameraState.STOPPING
                val durationMs = (System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(0L)
                closeSessionAndSurfacesOnThread()
                val file = releaseRecorderOnThread(wasStarted = true, keepFile = keepFile)
                closeCameraOnThread()
                if (state != VideoNoteCameraState.RELEASED) {
                    state = VideoNoteCameraState.IDLE
                }
                val side = minOf(videoSize.width, videoSize.height).coerceIn(240, 720)
                if (callback != null) {
                    postToMain { callback(file, side, durationMs) }
                }
            }

            else -> {
                if (callback != null) {
                    postToMain { callback(null, 480, 0L) }
                }
            }
        }
    }

    fun releaseAll() {
        postToCamera {
            val wasStarted = state == VideoNoteCameraState.RECORDING
            state = VideoNoteCameraState.RELEASED
            openGeneration++
            pendingStopCallback = null
            closeSessionAndSurfacesOnThread()
            releaseRecorderOnThread(wasStarted = wasStarted, keepFile = false)
            closeCameraOnThread()
            previewTextureView = null
        }
        cameraThread.quitSafely()
    }

    @SuppressLint("MissingPermission")
    private fun openCameraOnThread(
        textureView: TextureView,
        viewWidth: Int,
        viewHeight: Int,
        front: Boolean,
    ) {
        val cameraId = selectCameraId(front) ?: run {
            postToMain { onError("No camera available") }
            return
        }
        val gen = ++openGeneration
        state = VideoNoteCameraState.OPENING
        try {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val choices = map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
            videoSize = chooseBestVideoNoteSize(choices)
            applyPreviewTransform(textureView, viewWidth, viewHeight)

            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (state == VideoNoteCameraState.RELEASED || gen != openGeneration) {
                            try {
                                camera.close()
                            } catch (e: Exception) {
                                Log.d(VIDEO_NOTE_TAG, "close stale camera: ${e.message}")
                            }
                            return
                        }
                        cameraDevice = camera
                        startPreviewSessionOnThread(camera, textureView, gen)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        try {
                            camera.close()
                        } catch (e: Exception) {
                            Log.d(VIDEO_NOTE_TAG, "close disconnected camera: ${e.message}")
                        }
                        if (cameraDevice === camera) {
                            val wasRecording = state == VideoNoteCameraState.RECORDING ||
                                state == VideoNoteCameraState.PREPARING_RECORDING
                            val wasStarted = state == VideoNoteCameraState.RECORDING
                            cameraDevice = null
                            closeSessionAndSurfacesOnThread()
                            releaseRecorderOnThread(wasStarted = wasStarted, keepFile = false)
                            if (state != VideoNoteCameraState.RELEASED) {
                                state = VideoNoteCameraState.IDLE
                            }
                            if (wasRecording) {
                                postToMain { onRecordingAborted("Camera was disconnected") }
                            }
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        try {
                            camera.close()
                        } catch (e: Exception) {
                            Log.d(VIDEO_NOTE_TAG, "close errored camera: ${e.message}")
                        }
                        val isCurrentOpen = cameraDevice === camera || (cameraDevice == null && gen == openGeneration)
                        if (isCurrentOpen) {
                            val wasStarted = state == VideoNoteCameraState.RECORDING
                            cameraDevice = null
                            closeSessionAndSurfacesOnThread()
                            releaseRecorderOnThread(wasStarted = wasStarted, keepFile = false)
                            if (state != VideoNoteCameraState.RELEASED) {
                                state = VideoNoteCameraState.IDLE
                            }
                        }
                        if (state != VideoNoteCameraState.RELEASED && gen == openGeneration) {
                            postToMain { onError("Camera error ($error)") }
                        }
                    }
                },
                cameraHandler,
            )
        } catch (e: Exception) {
            Log.w(VIDEO_NOTE_TAG, "openCamera failed: ${e.message}")
            state = VideoNoteCameraState.IDLE
            postToMain { onError("Couldn't open camera") }
        }
    }

    private fun restartPreviewOrIdleOnThread() {
        val camera = cameraDevice
        val textureView = previewTextureView
        if (state != VideoNoteCameraState.RELEASED &&
            camera != null &&
            textureView != null &&
            textureView.isAvailable
        ) {
            state = VideoNoteCameraState.OPENING
            startPreviewSessionOnThread(camera, textureView, openGeneration)
        } else if (state != VideoNoteCameraState.RELEASED) {
            state = VideoNoteCameraState.IDLE
        }
    }

    private fun startPreviewSessionOnThread(
        camera: CameraDevice,
        textureView: TextureView,
        gen: Int,
    ) {
        val surfaceTexture = textureView.surfaceTexture
        if (surfaceTexture == null) {
            closeCameraOnThread()
            if (state != VideoNoteCameraState.RELEASED) {
                state = VideoNoteCameraState.IDLE
            }
            return
        }
        closeSessionAndSurfacesOnThread()
        surfaceTexture.setDefaultBufferSize(videoSize.width, videoSize.height)
        val pSurface = Surface(surfaceTexture)
        previewSurface = pSurface
        try {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(pSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            }
            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(pSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (state == VideoNoteCameraState.RELEASED ||
                            cameraDevice !== camera ||
                            gen != openGeneration
                        ) {
                            try {
                                session.close()
                            } catch (e: Exception) {
                                Log.d(VIDEO_NOTE_TAG, "discard stale preview session: ${e.message}")
                            }
                            return
                        }
                        captureSession = session
                        state = VideoNoteCameraState.PREVIEWING
                        try {
                            session.setRepeatingRequest(builder.build(), null, cameraHandler)
                        } catch (e: Exception) {
                            Log.w(VIDEO_NOTE_TAG, "preview setRepeatingRequest failed: ${e.message}")
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        if (state == VideoNoteCameraState.RELEASED ||
                            cameraDevice !== camera ||
                            gen != openGeneration
                        ) {
                            return
                        }
                        closeSessionAndSurfacesOnThread()
                        state = VideoNoteCameraState.IDLE
                        postToMain { onError("Couldn't start camera preview") }
                    }
                },
                cameraHandler,
            )
        } catch (e: Exception) {
            Log.w(VIDEO_NOTE_TAG, "startPreviewSession failed: ${e.message}")
            closeCameraOnThread()
            if (state != VideoNoteCameraState.RELEASED) {
                state = VideoNoteCameraState.IDLE
            }
            postToMain { onError("Couldn't start camera preview") }
        }
    }

    private fun releaseRecorderOnThread(wasStarted: Boolean, keepFile: Boolean): File? {
        val file = currentOutputFile
        currentOutputFile = null
        val recorder = mediaRecorder
        mediaRecorder = null

        var stopSucceeded = false
        if (wasStarted && recorder != null) {
            try {
                recorder.stop()
                stopSucceeded = true
            } catch (e: RuntimeException) {
                Log.d(VIDEO_NOTE_TAG, "MediaRecorder.stop failed: ${e.message}")
            } finally {
                try {
                    recorder.reset()
                } catch (e: Exception) {
                    Log.d(VIDEO_NOTE_TAG, "MediaRecorder.reset failed: ${e.message}")
                }
                try {
                    recorder.release()
                } catch (e: Exception) {
                    Log.d(VIDEO_NOTE_TAG, "MediaRecorder.release failed: ${e.message}")
                }
            }
        } else if (recorder != null) {
            try {
                recorder.release()
            } catch (e: Exception) {
                Log.d(VIDEO_NOTE_TAG, "MediaRecorder.release failed: ${e.message}")
            }
        }

        if (!keepFile || !stopSucceeded || file == null || !file.exists() || file.length() <= 0L) {
            file?.delete()
            return null
        }
        return file
    }

    private fun closeSessionAndSurfacesOnThread() {
        try {
            captureSession?.close()
        } catch (e: Exception) {
            Log.d(VIDEO_NOTE_TAG, "captureSession.close failed: ${e.message}")
        }
        captureSession = null
        try {
            previewSurface?.release()
        } catch (e: Exception) {
            Log.d(VIDEO_NOTE_TAG, "previewSurface.release failed: ${e.message}")
        }
        previewSurface = null
        try {
            recorderSurface?.release()
        } catch (e: Exception) {
            Log.d(VIDEO_NOTE_TAG, "recorderSurface.release failed: ${e.message}")
        }
        recorderSurface = null
    }

    private fun closeCameraOnThread() {
        openGeneration++
        closeSessionAndSurfacesOnThread()
        try {
            cameraDevice?.close()
        } catch (e: Exception) {
            Log.d(VIDEO_NOTE_TAG, "cameraDevice.close failed: ${e.message}")
        }
        cameraDevice = null
    }

    private fun displayRotationDegrees(): Int {
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.display.rotation
            } catch (_: UnsupportedOperationException) {
                Surface.ROTATION_0
            }
        } else {
            @Suppress("DEPRECATION")
            (appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                ?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
        return when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    private fun computeOrientationHint(): Int {
        val displayDeg = displayRotationDegrees()
        return if (activeLensFront == true) {
            (sensorOrientation + displayDeg) % 360
        } else {
            (sensorOrientation - displayDeg + 360) % 360
        }
    }

    private fun applyPreviewTransform(textureView: TextureView, viewWidth: Int, viewHeight: Int) {
        if (viewWidth <= 0 || viewHeight <= 0) return
        val displayDeg = displayRotationDegrees()
        val swapped = ((sensorOrientation - displayDeg + 360) % 180) == 90
        val bufferW = if (swapped) videoSize.height.toFloat() else videoSize.width.toFloat()
        val bufferH = if (swapped) videoSize.width.toFloat() else videoSize.height.toFloat()
        val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
        val bufferRatio = bufferW / bufferH
        val scaleX = if (bufferRatio > viewRatio) bufferRatio / viewRatio else 1f
        val scaleY = if (bufferRatio < viewRatio) viewRatio / bufferRatio else 1f
        val matrix = Matrix()
        val cx = viewWidth / 2f
        val cy = viewHeight / 2f
        if (displayDeg != 0) {
            matrix.setRotate(-displayDeg.toFloat(), cx, cy)
        }
        matrix.postScale(scaleX, scaleY, cx, cy)
        textureView.post { textureView.setTransform(matrix) }
    }

    private fun selectCameraId(front: Boolean): String? {
        val targetFacing = if (front) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        val ids = cameraManager.cameraIdList
        return ids.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == targetFacing
        } ?: ids.firstOrNull()
    }

    private fun chooseBestVideoNoteSize(choices: List<Size>): Size {
        if (choices.isEmpty()) return Size(480, 480)
        val bounded = choices.filter { it.width in 320..720 && it.height in 320..720 }
        val pool = bounded.ifEmpty { choices }
        // Prefer closest to 1:1 square around 480px so circular crop has minimal waste
        return pool.minByOrNull { sz ->
            val aspectPenalty = abs(sz.width.toFloat() / sz.height.toFloat() - 1f) * 1000f
            val sizePenalty = abs(minOf(sz.width, sz.height) - 480)
            aspectPenalty + sizePenalty
        } ?: choices.minBy { it.width * it.height }
    }
}
