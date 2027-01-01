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
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.app.notifications.NotificationChannels
import dev.chat.app.notifications.UnifiedPushController
import dev.chat.core.rust.media.MatrixMediaFetcher
import dev.chat.core.rust.repo.AuthState
import dev.chat.core.rust.repo.ChatRepository
import dev.chat.feature.calls.TelecomCallManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class ChatApplication : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Application-owned IO scope for push decryption and notification actions. */
    val pushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: ChatRepository
        private set

    lateinit var telecomCallManager: TelecomCallManager
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.ensureCreated(this)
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
        // Sync UnifiedPush distributor registration when signed in, and clear notifications/push on sign-out
        appScope.launch {
            var wasLive = false
            repository.authState.collect { state ->
                when (state) {
                    is AuthState.Live -> {
                        wasLive = true
                        UnifiedPushController.syncRegistration(this@ChatApplication, repository)
                    }
                    is AuthState.NeedsLogin -> {
                        if (wasLive) {
                            wasLive = false
                            MishmishNotificationManager.cancelAll(this@ChatApplication)
                            UnifiedPushController.unregisterOnSignOut(this@ChatApplication)
                        }
                    }
                    else -> Unit
                }
            }
        }
        // Route real-time Megolm-encrypted incoming Matrix call signals directly to TelecomCallManager
        appScope.launch {
            repository.callSignals.collect { signal ->
                if (!signal.isRing) {
                    MishmishNotificationManager.cancelCallNotification(this@ChatApplication, signal.callId)
                }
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
