package dev.chat.core.rust.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Disk-cached JPEG first-frame thumbnail store for Matrix videos with collision-resistant
 * SHA-256 filenames and automatic 50 MB LRU eviction.
 */
class VideoThumbnailStore(
    private val cacheRootProvider: () -> File?,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
) {

    suspend fun resolveOrExtract(
        request: MatrixMediaRequest,
        resolveVideoFile: suspend (MatrixMediaRequest) -> File?,
    ): File? {
        val cacheRoot = cacheRootProvider() ?: return null
        val thumbDir = File(cacheRoot, THUMB_DIR_NAME).apply { mkdirs() }
        val key = sha256Hex("${request.mxcUri}|${request.encryptedFileJson.orEmpty()}").take(32)
        val cached = File(thumbDir, "vthumb_$key.jpg")
        if (cached.exists() && cached.length() > 0L) {
            cached.setLastModified(System.currentTimeMillis())
            return cached
        }

        val videoFile = resolveVideoFile(request.copy(isThumbnail = false)) ?: return null
        return withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoFile.absolutePath)
                val frame = retriever.getFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: return@withContext null
                try {
                    val seq = TMP_FILE_COUNTER.incrementAndGet()
                    val tmp = File(thumbDir, "vthumb_${key}_$seq.tmp")
                    try {
                        val ok = FileOutputStream(tmp).use { out ->
                            frame.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                        }
                        if (!ok || tmp.length() == 0L) {
                            tmp.delete()
                            return@withContext null
                        }
                        if (!tmp.renameTo(cached)) {
                            tmp.delete()
                            // If a concurrent extractor already finished writing `cached`, reuse it
                            if (cached.exists() && cached.length() > 0L) {
                                return@withContext cached
                            }
                            return@withContext null
                        }
                    } catch (e: Throwable) {
                        tmp.delete()
                        throw e
                    }
                    pruneLru(thumbDir)
                    cached
                } finally {
                    frame.recycle()
                }
            } catch (_: Throwable) {
                null
            } finally {
                try {
                    retriever.release()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun pruneLru(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".jpg") } ?: return
        var totalBytes = files.sumOf { it.length() }
        if (totalBytes <= maxCacheBytes) return
        val targetBytes = (maxCacheBytes * 8) / 10
        val oldestFirst = files.sortedBy { it.lastModified() }
        for (file in oldestFirst) {
            if (totalBytes <= targetBytes) break
            val size = file.length()
            if (file.delete()) {
                totalBytes -= size
            }
        }
    }

    private companion object {
        const val THUMB_DIR_NAME = "video_thumbs"
        const val JPEG_QUALITY = 82
        const val DEFAULT_MAX_CACHE_BYTES = 50L * 1024L * 1024L
        val TMP_FILE_COUNTER = AtomicLong(0L)

        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
            return buildString(digest.size * 2) {
                for (b in digest) {
                    append("%02x".format(b))
                }
            }
        }
    }
}
