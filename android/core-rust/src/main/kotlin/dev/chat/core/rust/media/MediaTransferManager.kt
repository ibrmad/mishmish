package dev.chat.core.rust.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import dev.chat.core.rust.model.StickerShape
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Handles local media staging (copying Android content URIs into temp files for upload)
 * and rasterizing emoji stickers into cached PNG assets.
 */
class MediaTransferManager {

    /**
     * Copies a content [uri] into a temporary file inside the app cache directory,
     * rejecting payloads larger than [MAX_UPLOAD_BYTES] to avoid OOM/disk exhaustion.
     * Returns a pair of `(tempFile, mimeType)`, or `null` if the URI cannot be opened or exceeds limit.
     */
    fun copyUriToTempFile(context: Context, uri: Uri): Pair<File, String>? {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri) ?: "image/jpeg"
        val ext = when {
            mimeType.contains("png") -> "png"
            mimeType.contains("webp") -> "webp"
            mimeType.contains("gif") -> "gif"
            mimeType.contains("mp4") -> "mp4"
            else -> "jpg"
        }
        val cacheDir = File(context.cacheDir, "outgoing_media").apply { mkdirs() }
        val uniqueSuffix = UUID.randomUUID().toString().take(8)
        val dest = File(cacheDir, "media_${System.currentTimeMillis()}_$uniqueSuffix.$ext")
        val inputStream = resolver.openInputStream(uri) ?: return null
        try {
            inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_UPLOAD_BYTES) {
                            dest.delete()
                            return null
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }
        return dest to mimeType
    }

    /**
     * Renders an [emoji] to a cached 256x256 PNG sticker file keyed by [shortcode].
     */
    fun renderEmojiStickerPng(context: Context, shortcode: String, emoji: String): File? {
        val dir = File(context.cacheDir, "rendered_stickers").apply { mkdirs() }
        val safeName = shortcode.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(dir, "$safeName.png")
        if (file.exists() && file.length() > 0L) return file

        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 196f
                textAlign = Paint.Align.CENTER
            }
            val fm = paint.fontMetrics
            val baseline = size / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(emoji, size / 2f, baseline, paint)
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bmp.recycle()
        }
        return file
    }

    /**
     * Decodes a user-selected image [uri], optionally applies a die-cut Telegram-style border
     * ([StickerShape.Circle] or [StickerShape.RoundedDieCut]) with transparent corners, and writes
     * a crisp PNG file (<= 512px) ready to upload as a Matrix sticker.
     */
    fun prepareCustomStickerPng(
        context: Context,
        uri: Uri,
        shape: StickerShape = StickerShape.RoundedDieCut,
    ): Triple<File, Int, Int>? {
        val resolver = context.contentResolver
        // First pass: decode bounds only so 50 MP photos never OOM mid-RAM devices
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, boundsOpts)
        } ?: return null
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        val maxBound = max(boundsOpts.outWidth, boundsOpts.outHeight)
        while (maxBound / (sampleSize * 2) >= 1024) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        } ?: return null

        val finalBitmap: Bitmap = when (shape) {
            StickerShape.Original -> {
                val maxDim = 512f
                val scale = (maxDim / max(rawBitmap.width, rawBitmap.height).toFloat()).coerceAtMost(1f)
                val outW = (rawBitmap.width * scale).roundToInt().coerceAtLeast(64)
                val outH = (rawBitmap.height * scale).roundToInt().coerceAtLeast(64)
                if (scale < 1f) {
                    Bitmap.createScaledBitmap(rawBitmap, outW, outH, true).also { rawBitmap.recycle() }
                } else {
                    rawBitmap
                }
            }

            StickerShape.Circle, StickerShape.RoundedDieCut -> {
                val size = 512
                val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val borderPx = 14f
                val outerRect = RectF(0f, 0f, size.toFloat(), size.toFloat())
                val innerRect = RectF(borderPx, borderPx, size - borderPx, size - borderPx)
                val cornerRadius = if (shape == StickerShape.Circle) size / 2f else 112f

                // White Telegram-style die-cut sticker outline
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                }
                if (shape == StickerShape.Circle) {
                    canvas.drawOval(outerRect, borderPaint)
                } else {
                    canvas.drawRoundRect(outerRect, cornerRadius, cornerRadius, borderPaint)
                }

                // Center-crop source bitmap inside the clipped inner path
                val clipPath = Path().apply {
                    if (shape == StickerShape.Circle) {
                        addOval(innerRect, Path.Direction.CW)
                    } else {
                        val innerCorner = (cornerRadius - borderPx).coerceAtLeast(24f)
                        addRoundRect(innerRect, innerCorner, innerCorner, Path.Direction.CW)
                    }
                }
                canvas.save()
                canvas.clipPath(clipPath)
                val cropDim = min(rawBitmap.width, rawBitmap.height)
                val srcLeft = (rawBitmap.width - cropDim) / 2
                val srcTop = (rawBitmap.height - cropDim) / 2
                val srcRect = Rect(srcLeft, srcTop, srcLeft + cropDim, srcTop + cropDim)
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(rawBitmap, srcRect, innerRect, imgPaint)
                canvas.restore()
                rawBitmap.recycle()
                out
            }
        }

        val outW = finalBitmap.width
        val outH = finalBitmap.height
        val dir = File(context.cacheDir, "custom_stickers").apply { mkdirs() }
        val file = File(dir, "sticker_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.png")
        try {
            FileOutputStream(file).use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
        } finally {
            finalBitmap.recycle()
        }
        return Triple(file, outW, outH)
    }

    private companion object {
        const val MAX_UPLOAD_BYTES = 50L * 1024L * 1024L // 50 MiB safety cap
    }
}
