package dev.chat.app

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.request.crossfade
import dev.chat.core.rust.media.MatrixMediaFetcher
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.feature.calls.TelecomCallManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class ChatApplication : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var repository: ChatRepository
        private set

    lateinit var telecomCallManager: TelecomCallManager
        private set

    override fun onCreate() {
        super.onCreate()
        repository = ChatRepository(this)
        telecomCallManager = TelecomCallManager(this).apply {
            try {
                registerAppWithTelecom()
            } catch (_: SecurityException) {
                // Telecom registration may require runtime permissions on some OEM builds
            } catch (_: UnsupportedOperationException) {
                // Emulator images without telecom feature
            }
        }
        // Route real-time Megolm-encrypted incoming Matrix call signals directly to TelecomCallManager
        appScope.launch {
            repository.callSignals.collect { signal ->
                telecomCallManager.onIncomingCallSignal(signal)
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache"))
                    .maxSizeBytes(150L * 1024 * 1024)
                    .build()
            }
            .crossfade(140)
            .components {
                // Authenticated MSC3916 + E2EE Rust media cache fetcher
                add(MatrixMediaFetcher.Factory { req -> repository.resolveMediaFile(req) })
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                }
            }
            .build()
    }
}
