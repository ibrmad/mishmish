package dev.chat.core.rust.media

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * Immutable Coil 3 request key representing an authenticated (MSC3916) and optionally
 * E2EE-encrypted Matrix `mxc://` resource.
 */
data class MatrixMediaRequest(
    val mxcUri: String,
    val encryptedFileJson: String? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val isThumbnail: Boolean = true,
)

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
