package dev.chat.core.rust.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import dev.chat.core.rust.model.StickerShape
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class StagedAttachment(
    val file: File,
    val mimeType: String,
    val displayName: String?,
)

/**
 * Handles local media staging (copying Android content URIs into temp files for upload),
 * avatar JPEG scaling, and rasterizing emoji/custom stickers into cached PNG assets.
 */
class MediaTransferManager {

    /**
     * Copies a content [uri] into a temporary file inside the app cache directory,
     * rejecting payloads larger than [MAX_UPLOAD_BYTES] to avoid OOM/disk exhaustion.
     * Preserves the document's display name when available via [OpenableColumns.DISPLAY_NAME].
     */
    fun copyUriToTempFile(context: Context, uri: Uri): StagedAttachment? {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(context, uri)
        val rawMime = resolver.getType(uri)?.trim()?.takeIf { it.isNotEmpty() }
        val mimeType = rawMime ?: inferMimeFromFilename(displayName) ?: "application/octet-stream"
        val ext = inferExtension(mimeType, displayName)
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
        return StagedAttachment(file = dest, mimeType = mimeType, displayName = displayName)
    }

    /**
     * Creates a scoped `FileProvider` target file inside `cacheDir/camera_captures/` for
     * `ActivityResultContracts.TakePicture` or `ActivityResultContracts.CaptureVideo`.
     */
    fun createCameraCaptureTarget(context: Context, isVideo: Boolean): Pair<File, Uri>? {
        return try {
            val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            // Keep camera_captures bounded in case a prior capture crashed before cleanup
            dir.listFiles()
                ?.sortedBy { it.lastModified() }
                ?.dropLast(6)
                ?.forEach { it.delete() }
            val ext = if (isVideo) "mp4" else "jpg"
            val suffix = UUID.randomUUID().toString().take(8)
            val file = File(dir, "capture_${System.currentTimeMillis()}_$suffix.$ext")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            file to uri
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Saves a decrypted media file to the user's shared Android gallery (`Pictures/Mishmish` or
     * `Movies/Mishmish`) using scoped `MediaStore` `IS_PENDING` insertion (no storage permission needed).
     */
    fun saveFileToGallery(context: Context, source: File, isVideo: Boolean): Boolean {
        if (!source.exists() || source.length() <= 0L) return false
        val (mime, ext) = sniffMediaMimeAndExt(source, isVideo)
        val actualIsVideo = mime.startsWith("video/")
        val displayName = "mishmish_${System.currentTimeMillis()}.$ext"
        val collection = if (actualIsVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativePath = if (actualIsVideo) {
            "${Environment.DIRECTORY_MOVIES}/Mishmish"
        } else {
            "${Environment.DIRECTORY_PICTURES}/Mishmish"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        var insertedUri: Uri? = null
        return try {
            insertedUri = resolver.insert(collection, values) ?: return false
            val stream = resolver.openOutputStream(insertedUri)
                ?: throw IllegalStateException("Unable to open MediaStore output stream")
            stream.use { out ->
                FileInputStream(source).use { input ->
                    input.copyTo(out, bufferSize = 16 * 1024)
                }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(insertedUri, done, null, null)
            true
        } catch (_: Exception) {
            insertedUri?.let { uri -> runCatching { resolver.delete(uri, null, null) } }
            false
        }
    }

    /**
     * Sniffs magic bytes of a decrypted cache file to determine an accurate safe MIME type and
     * file extension for gallery exports, sharing, and forwarding.
     */
    fun sniffMediaMimeAndExt(file: File, isVideoHint: Boolean): Pair<String, String> {
        val header = ByteArray(16)
        val read = try {
            FileInputStream(file).use { it.read(header) }
        } catch (_: Exception) {
            0
        }
        if (read >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return "image/jpeg" to "jpg"
        }
        if (read >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte()
        ) {
            return "image/png" to "png"
        }
        if (read >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return "image/webp" to "webp"
        }
        if (read >= 4 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte()
        ) {
            return "image/gif" to "gif"
        }
        if (read >= 8 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            return if (isVideoHint) "video/mp4" to "mp4" else "image/heic" to "heic"
        }
        if (read >= 4 &&
            header[0] == 0x1A.toByte() &&
            header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() &&
            header[3] == 0xA3.toByte()
        ) {
            return "video/webm" to "webm"
        }
        return if (isVideoHint) "video/mp4" to "mp4" else "image/jpeg" to "jpg"
    }

    /**
     * Sniffs audio container magic bytes so forwarded voice notes preserve their actual codec MIME
     * type (e.g. `audio/ogg` Opus vs `audio/mp4` AAC) instead of hardcoding `audio/mp4`.
     */
    fun sniffAudioMimeAndExt(file: File): Pair<String, String> {
        val header = ByteArray(16)
        val read = try {
            FileInputStream(file).use { it.read(header) }
        } catch (_: Exception) {
            0
        }
        if (read >= 4 &&
            header[0] == 'O'.code.toByte() &&
            header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() &&
            header[3] == 'S'.code.toByte()
        ) {
            return "audio/ogg" to "ogg"
        }
        if (read >= 8 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            return "audio/mp4" to "m4a"
        }
        if (read >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'A'.code.toByte() &&
            header[10] == 'V'.code.toByte() &&
            header[11] == 'E'.code.toByte()
        ) {
            return "audio/wav" to "wav"
        }
        if (read >= 3 &&
            header[0] == 'I'.code.toByte() &&
            header[1] == 'D'.code.toByte() &&
            header[2] == '3'.code.toByte()
        ) {
            return "audio/mpeg" to "mp3"
        }
        if (read >= 4 &&
            header[0] == 0x1A.toByte() &&
            header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() &&
            header[3] == 0xA3.toByte()
        ) {
            return "audio/webm" to "webm"
        }
        return "audio/mp4" to "m4a"
    }

    /**
     * Decodes a user-selected image [uri] via [ImageDecoder] (honoring EXIF rotation and scaling
     * safely before allocation), center-crops to a square up to 512x512 on an opaque white canvas,
     * and writes a compact JPEG file for profile/room avatar uploads.
     */
    fun prepareAvatarJpeg(context: Context, uri: Uri): File? {
        return try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val rawBitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val minDim = min(w, h)
                if (minDim > 512 && w > 0 && h > 0) {
                    val scale = 512f / minDim.toFloat()
                    val targetW = (w * scale).roundToInt().coerceAtLeast(64)
                    val targetH = (h * scale).roundToInt().coerceAtLeast(64)
                    decoder.setTargetSize(targetW, targetH)
                }
            }
            if (rawBitmap.width <= 0 || rawBitmap.height <= 0) {
                rawBitmap.recycle()
                return null
            }

            val cropDim = min(rawBitmap.width, rawBitmap.height)
            val outDim = cropDim.coerceIn(64, 512)
            val outBitmap = Bitmap.createBitmap(outDim, outDim, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(outBitmap)
                // Fill opaque white so transparent PNG/WebP avatars don't turn black in JPEG
                canvas.drawColor(Color.WHITE)
                val srcLeft = (rawBitmap.width - cropDim) / 2
                val srcTop = (rawBitmap.height - cropDim) / 2
                val srcRect = Rect(srcLeft, srcTop, srcLeft + cropDim, srcTop + cropDim)
                val dstRect = Rect(0, 0, outDim, outDim)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(rawBitmap, srcRect, dstRect, paint)
            } finally {
                rawBitmap.recycle()
            }

            val dir = File(context.cacheDir, "outgoing_media").apply { mkdirs() }
            val file = File(dir, "avatar_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
            try {
                val ok = FileOutputStream(file).use { out ->
                    outBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
                if (!ok) {
                    file.delete()
                    return null
                }
            } catch (t: Throwable) {
                file.delete()
                throw t
            } finally {
                outBitmap.recycle()
            }
            file
        } catch (_: Exception) {
            null
        }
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
     * Decodes a user-selected image [uri] via [ImageDecoder] (supporting JPEG, PNG, WebP, GIF,
     * HEIC/HEIF, AVIF, and automatic EXIF rotation while downscaling before allocation),
     * optionally applies a die-cut border ([StickerShape.Circle] or [StickerShape.RoundedDieCut])
     * with transparent corners, and writes a crisp PNG file (<= 512px) ready to upload as a
     * Matrix sticker. Falls back to [BitmapFactory] if [ImageDecoder] cannot read the stream.
     */
    fun prepareCustomStickerPng(
        context: Context,
        uri: Uri,
        shape: StickerShape = StickerShape.RoundedDieCut,
    ): Triple<File, Int, Int>? {
        val rawBitmap = decodeStickerSourceBitmap(context, uri) ?: return null
        if (rawBitmap.width <= 0 || rawBitmap.height <= 0) {
            rawBitmap.recycle()
            return null
        }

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

                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                }
                if (shape == StickerShape.Circle) {
                    canvas.drawOval(outerRect, borderPaint)
                } else {
                    canvas.drawRoundRect(outerRect, cornerRadius, cornerRadius, borderPaint)
                }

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
            val ok = FileOutputStream(file).use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            if (!ok) {
                file.delete()
                return null
            }
        } catch (t: Throwable) {
            file.delete()
            throw t
        } finally {
            finalBitmap.recycle()
        }
        return Triple(file, outW, outH)
    }

    private fun decodeStickerSourceBitmap(context: Context, uri: Uri): Bitmap? {
        // Primary path: ImageDecoder supports HEIC/HEIF/AVIF/WebP/PNG/JPEG/GIF + EXIF rotation safely
        val decodedViaImageDecoder = try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val maxDim = max(w, h)
                if (maxDim > 1024 && w > 0 && h > 0) {
                    val scale = 1024f / maxDim.toFloat()
                    val targetW = (w * scale).roundToInt().coerceAtLeast(64)
                    val targetH = (h * scale).roundToInt().coerceAtLeast(64)
                    decoder.setTargetSize(targetW, targetH)
                }
            }
        } catch (_: Exception) {
            null
        }
        if (decodedViaImageDecoder != null) return decodedViaImageDecoder

        // Fallback path: stage to a local temp file (handles non-seekable streams) and decode
        val staged = try {
            copyUriToTempFile(context, uri)
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            try {
                val fileSource = ImageDecoder.createSource(staged.file)
                ImageDecoder.decodeBitmap(fileSource) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val maxDim = max(w, h)
                    if (maxDim > 1024 && w > 0 && h > 0) {
                        val scale = 1024f / maxDim.toFloat()
                        decoder.setTargetSize(
                            (w * scale).roundToInt().coerceAtLeast(64),
                            (h * scale).roundToInt().coerceAtLeast(64),
                        )
                    }
                }
            } catch (_: Exception) {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(staged.file.absolutePath, boundsOpts)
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
                BitmapFactory.decodeFile(staged.file.absolutePath, decodeOpts)
            }
        } finally {
            staged.file.delete()
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        sanitizeDisplayName(cursor.getString(idx))
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sanitizeDisplayName(raw: String?): String? {
        val base = raw
            ?.trim()
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "." && it != ".." }
            ?: return null
        return base.take(180)
    }

    private fun inferMimeFromFilename(filename: String?): String? {
        val ext = filename?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private fun inferExtension(mimeType: String, filename: String?): String {
        val fromName = filename?.substringAfterLast('.', "")?.lowercase()
            ?.filter { it.isLetterOrDigit() }
            ?.takeIf { it.length in 1..10 }
        if (fromName != null) return fromName
        MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)?.let { ext ->
            if (ext.isNotBlank()) return ext
        }
        return when {
            mimeType.contains("png") -> "png"
            mimeType.contains("webp") -> "webp"
            mimeType.contains("gif") -> "gif"
            mimeType.contains("jpeg") || mimeType.contains("jpg") -> "jpg"
            mimeType.contains("mp4") -> "mp4"
            mimeType.contains("pdf") -> "pdf"
            mimeType.contains("zip") -> "zip"
            mimeType.contains("text/plain") -> "txt"
            else -> "bin"
        }
    }

    private companion object {
        const val MAX_UPLOAD_BYTES = 50L * 1024L * 1024L // 50 MiB safety cap
    }
}
