package dev.chat.app.navigation

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.X
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.Result as ZxingResult
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.EnumMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-screen open-source CameraX + ZXing QR code scanner for Matrix verification.
 * Extracts raw binary `BYTE_SEGMENTS` so Matrix QR verification payloads (which contain
 * raw Ed25519 keys and secrets, not UTF-8 strings) are never corrupted.
 */
@Composable
internal fun QrScannerOverlay(
    onScanBytes: suspend (ByteArray) -> Result<Unit>,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LocalChatPalette.current
    val scope = rememberCoroutineScope()

    var scanError by remember { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val handlingScan = remember { AtomicBoolean(false) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var disposed = false
        var boundProvider: ProcessCameraProvider? = null
        var boundImageAnalysis: ImageAnalysis? = null

        val listener = Runnable {
            if (disposed) return@Runnable
            try {
                val provider = providerFuture.get()
                if (disposed) return@Runnable
                boundProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analyzer = MatrixQrImageAnalyzer { rawBytes ->
                    if (disposed || !handlingScan.compareAndSet(false, true)) return@MatrixQrImageAnalyzer
                    scope.launch {
                        val res = onScanBytes(rawBytes)
                        if (res.isSuccess) {
                            onClose()
                        } else {
                            scanError = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                                ?: "That code doesn't match this verification. Try again."
                            // Allow scanning again after a brief pause
                            kotlinx.coroutines.delay(1_200L)
                            handlingScan.set(false)
                        }
                    }
                }
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(analysisExecutor, analyzer) }
                boundImageAnalysis = imageAnalysis

                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis,
                )
            } catch (e: Exception) {
                if (!disposed) {
                    Log.w("QrScannerOverlay", "Camera bind failed: ${e.message}")
                    cameraError = "Couldn't open the camera"
                }
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            try {
                boundImageAnalysis?.clearAnalyzer()
                boundProvider?.unbindAll()
            } catch (_: Exception) {
            }
            analysisExecutor.shutdown()
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E0C0A)),
        ) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )

            // Dimmed scrim with transparent rounded square cutout & warm coral corner brackets
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
            ) {
                val frameSide = (size.minDimension * 0.68f).coerceAtMost(300.dp.toPx())
                val left = (size.width - frameSide) / 2f
                val top = (size.height - frameSide) / 2f - 24.dp.toPx()
                val corner = 26.dp.toPx()

                drawRect(color = Color.Black.copy(alpha = 0.56f))
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = Size(frameSide, frameSide),
                    cornerRadius = CornerRadius(corner, corner),
                    blendMode = BlendMode.Clear,
                )
                drawRoundRect(
                    color = palette.accent,
                    topLeft = Offset(left, top),
                    size = Size(frameSide, frameSide),
                    cornerRadius = CornerRadius(corner, corner),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // Close button (48dp touch target)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .tactileClickable(
                        onClick = onClose,
                        feedback = TactileFeedback.Tap,
                        pressedScale = 0.90f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Bold.X,
                    contentDescription = "Close scanner",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }

            // Instruction & feedback footer
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (cameraError != null || scanError != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.destructive.copy(alpha = 0.92f),
                    ) {
                        Text(
                            text = cameraError ?: scanError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }

                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                ) {
                    Text(
                        text = "Point your camera at the QR code",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

private class MatrixQrImageAnalyzer(
    private val onQrBytes: (ByteArray) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = QRCodeReader()
    private val hints: Map<DecodeHintType, Any> = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
        put(DecodeHintType.CHARACTER_SET, "ISO-8859-1")
        put(DecodeHintType.TRY_HARDER, true)
    }

    override fun analyze(image: ImageProxy) {
        try {
            val yPlane = image.planes.firstOrNull() ?: return
            val width = image.width
            val height = image.height
            val rowStride = yPlane.rowStride
            val buffer = yPlane.buffer
            val yBytes = ByteArray(buffer.remaining())
            buffer.get(yBytes)

            val tightY = if (rowStride == width) {
                yBytes
            } else {
                ByteArray(width * height).also { out ->
                    for (row in 0 until height) {
                        val srcOffset = row * rowStride
                        if (srcOffset + width <= yBytes.size) {
                            System.arraycopy(yBytes, srcOffset, out, row * width, width)
                        }
                    }
                }
            }

            val source = PlanarYUVLuminanceSource(
                tightY,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )

            val result = decodeOrNull(BinaryBitmap(HybridBinarizer(source)))
                ?: decodeOrNull(BinaryBitmap(HybridBinarizer(source.invert())))

            if (result != null) {
                val rawBytes = extractRawQrBytes(result)
                if (rawBytes.isNotEmpty()) {
                    onQrBytes(rawBytes)
                }
            }
        } catch (_: Exception) {
            // Ignore malformed camera frames
        } finally {
            image.close()
        }
    }

    private fun decodeOrNull(bitmap: BinaryBitmap): ZxingResult? = try {
        reader.decode(bitmap, hints)
    } catch (_: NotFoundException) {
        null
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}

internal fun extractRawQrBytes(result: ZxingResult): ByteArray {
    val segments = result.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<*>
    if (!segments.isNullOrEmpty()) {
        val out = ByteArrayOutputStream()
        for (segment in segments) {
            if (segment is ByteArray) {
                out.write(segment)
            }
        }
        val bytes = out.toByteArray()
        if (bytes.isNotEmpty()) return bytes
    }
    return result.text?.toByteArray(Charsets.ISO_8859_1) ?: ByteArray(0)
}
