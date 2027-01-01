package dev.chat.core.rust.media

import androidx.compose.runtime.Immutable
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.security.MessageDigest

/**
 * Immutable Coil 3 request key representing an authenticated (MSC3916) and optionally
 * E2EE-encrypted Matrix `mxc://` resource.
 */
@Immutable
data class MatrixMediaRequest(
    val mxcUri: String,
    val encryptedFileJson: String? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val isThumbnail: Boolean = true,
)

/**
 * Deterministic Coil 3 memory-cache keyer for [MatrixMediaRequest] so avatars and timeline media
 * hit Coil's RAM cache across recompositions without re-invoking [MatrixMediaFetcher].
 */
class MatrixMediaRequestKeyer : Keyer<MatrixMediaRequest> {
    override fun key(data: MatrixMediaRequest, options: Options): String {
        val encTag = data.encryptedFileJson?.let { sha256ShortHex(it) } ?: "plain"
        return "mxc:${data.mxcUri}|e:$encTag|t:${data.isThumbnail}|${data.widthPx ?: 0}x${data.heightPx ?: 0}"
    }

    private fun sha256ShortHex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(16) {
            for (i in 0 until 8) {
                val b = digest[i].toInt() and 0xFF
                append(HEX_CHARS[b ushr 4])
                append(HEX_CHARS[b and 0x0F])
            }
        }
    }

    private companion object {
        const val HEX_CHARS = "0123456789abcdef"
    }
}

/**
 * Convenience builder for circular Matrix user/room avatar thumbnail requests.
 * Returns `null` when [mxcUri] is absent or not an `mxc://` URI so callers fall back cleanly
 * to the monogram avatar.
 */
fun matrixAvatarRequest(mxcUri: String?, sizePx: Int = 160): MatrixMediaRequest? {
    val clean = mxcUri?.trim() ?: return null
    if (!clean.startsWith("mxc://")) return null
    return MatrixMediaRequest(
        mxcUri = clean,
        encryptedFileJson = null,
        widthPx = sizePx,
        heightPx = sizePx,
        isThumbnail = true,
    )
}

/**
 * Delegates authenticated MSC3916 media downloads & E2EE decryption to the Rust disk cache
 * (`chat-media`), returning a local decrypted file path without exposing access tokens to URLs.
 */
fun interface RustMediaResolver {
    suspend fun resolveToLocalFile(request: MatrixMediaRequest): File?
}

class MatrixMediaFetcher(
    private val data: MatrixMediaRequest,
    private val resolver: RustMediaResolver,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val file = resolver.resolveToLocalFile(data) ?: return null
        if (!file.exists()) return null
        return SourceFetchResult(
            source = ImageSource(
                file = file.toOkioPath(),
                fileSystem = FileSystem.SYSTEM,
            ),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    class Factory(
        private val resolver: RustMediaResolver,
    ) : Fetcher.Factory<MatrixMediaRequest> {
        override fun create(
            data: MatrixMediaRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = MatrixMediaFetcher(data, resolver)
    }
}

/**
 * Immutable Coil 3 request key for an opt-in remote GIF preview thumbnail fetched exclusively
 * through Rust's hardened HTTPS/rustls client (never via raw JVM HTTP, fail-closed when opt-in
 * GIF search is disabled).
 */
@Immutable
data class RemoteGifPreviewRequest(
    val url: String,
)

class RemoteGifPreviewKeyer : Keyer<RemoteGifPreviewRequest> {
    override fun key(data: RemoteGifPreviewRequest, options: Options): String = "remote_gif:${data.url}"
}

fun interface RemoteGifPreviewResolver {
    suspend fun resolveToLocalFile(url: String): File?
}

class RemoteGifPreviewFetcher(
    private val data: RemoteGifPreviewRequest,
    private val resolver: RemoteGifPreviewResolver,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val file = resolver.resolveToLocalFile(data.url) ?: return null
        if (!file.exists()) return null
        return SourceFetchResult(
            source = ImageSource(
                file = file.toOkioPath(),
                fileSystem = FileSystem.SYSTEM,
            ),
            mimeType = "image/gif",
            dataSource = DataSource.DISK,
        )
    }

    class Factory(
        private val resolver: RemoteGifPreviewResolver,
    ) : Fetcher.Factory<RemoteGifPreviewRequest> {
        override fun create(
            data: RemoteGifPreviewRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = RemoteGifPreviewFetcher(data, resolver)
    }
}
