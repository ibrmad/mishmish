package dev.chat.app

import android.app.PictureInPictureParams
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chat.app.navigation.ChatAppNavigation
import dev.chat.app.navigation.DeepLinkCallIntent
import dev.chat.app.navigation.DeepLinkRoomIntent
import dev.chat.app.navigation.SharedContentIntent
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.core.design.theme.ChatTheme
import dev.chat.core.rust.model.ThemeMode
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val pendingOpenRoom = MutableStateFlow<DeepLinkRoomIntent?>(null)
    private val pendingIncomingCall = MutableStateFlow<DeepLinkCallIntent?>(null)
    private val pendingSharedContent = MutableStateFlow<SharedContentIntent?>(null)
    private val pendingOidcCallback = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        handleNotificationIntent(intent, allowShare = savedInstanceState == null)

        val app = application as ChatApplication
        val repository = app.repository
        val callManager = app.telecomCallManager

        setContent {
            val themeMode by repository.themeMode.collectAsStateWithLifecycle()
            val openRoom by pendingOpenRoom.collectAsStateWithLifecycle()
            val deepLinkCall by pendingIncomingCall.collectAsStateWithLifecycle()
            val sharedContent by pendingSharedContent.collectAsStateWithLifecycle()
            val oidcCallback by pendingOidcCallback.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            ChatTheme(darkTheme = darkTheme) {
                ChatAppNavigation(
                    repository = repository,
                    callManager = callManager,
                    deepLinkRoom = openRoom,
                    onConsumeDeepLinkRoom = { pendingOpenRoom.value = null },
                    deepLinkCall = deepLinkCall,
                    onConsumeDeepLinkCall = { pendingIncomingCall.value = null },
                    sharedContent = sharedContent,
                    onConsumeSharedContent = { pendingSharedContent.value = null },
                    oidcCallbackUrl = oidcCallback,
                    onConsumeOidcCallback = { pendingOidcCallback.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent, allowShare = true)
    }

    override fun onResume() {
        super.onResume()
        val app = application as ChatApplication
        app.repository.ensureSyncActive()
        app.ensureOngoingCallServiceIfActive()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val call = (application as ChatApplication).telecomCallManager.activeCall.value
        if (call?.isVideo == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(9, 16))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    private fun handleNotificationIntent(intent: Intent?, allowShare: Boolean) {
        intent ?: return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return

        val activeUserId = (application as? ChatApplication)?.repository?.currentUserId()

        // Call deep links are verified exclusively via single-use in-process random nonces
        // so exported MainActivity intents cannot forge call answers or inject SFrame keys.
        val callNonce = intent.getStringExtra(MishmishNotificationManager.EXTRA_CALL_NONCE)
        if (!callNonce.isNullOrBlank()) {
            intent.removeExtra(MishmishNotificationManager.EXTRA_CALL_NONCE)
            val payload = MishmishNotificationManager.consumePendingCallNonce(callNonce) ?: return
            if (!payload.accountUserId.isNullOrBlank() &&
                !activeUserId.isNullOrBlank() &&
                payload.accountUserId != activeUserId
            ) {
                return
            }
            pendingIncomingCall.value = DeepLinkCallIntent(
                callId = payload.callId,
                roomId = payload.roomId,
                roomName = payload.roomName,
                callerId = payload.callerId,
                callerName = payload.callerName,
                isVideo = payload.isVideo,
                isDirect = payload.isDirect,
                autoAnswer = payload.autoAnswer,
                accountUserId = payload.accountUserId,
            )
            return
        }

        // Room deep links also require a trusted in-process nonce so third-party apps cannot
        // force room navigation, dismiss notifications, or trigger room opens on exported MainActivity.
        val roomNonce = intent.getStringExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_NONCE)
        if (!roomNonce.isNullOrBlank()) {
            intent.removeExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_NONCE)
            val payload = MishmishNotificationManager.consumePendingRoomOpenNonce(roomNonce) ?: return
            if (!payload.accountUserId.isNullOrBlank() &&
                !activeUserId.isNullOrBlank() &&
                payload.accountUserId != activeUserId
            ) {
                return
            }
            val roomId = payload.roomId
            if (roomId.isNotBlank() && roomId != "mishmish_test_notification") {
                pendingOpenRoom.value = DeepLinkRoomIntent(
                    roomId = roomId,
                    accountUserId = payload.accountUserId,
                )
            }
            return
        }

        // OAuth 2.0 / OIDC browser callback (`sh.mishmi.app://auth/callback?code=...&state=...`)
        if (intent.action == Intent.ACTION_VIEW) {
            val data = intent.data
            if (data != null &&
                data.scheme.equals("sh.mishmi.app", ignoreCase = true) &&
                data.host.equals("auth", ignoreCase = true) &&
                data.path == "/callback" &&
                data.userInfo == null &&
                data.port == -1 &&
                !data.getQueryParameter("state").isNullOrBlank() &&
                (!data.getQueryParameter("code").isNullOrBlank() ||
                    !data.getQueryParameter("error").isNullOrBlank())
            ) {
                intent.data = null
                intent.action = Intent.ACTION_MAIN
                pendingOidcCallback.value = data.toString()
                return
            }
        }

        // External Android Share Sheet (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)
        if (allowShare) {
            handleShareIntent(intent)
        }
    }

    private fun handleShareIntent(intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(8_000)

        val ownAuthority = "$packageName.fileprovider"
        fun isAllowedExternalUri(uri: Uri): Boolean {
            if (!uri.scheme.equals("content", ignoreCase = true)) return false
            if (uri.userInfo != null) return false
            val hostAuth = uri.authority
                ?.substringAfterLast('@')
                ?.takeIf { it.isNotBlank() }
                ?: return false
            if (hostAuth.equals(ownAuthority, ignoreCase = true)) return false
            if (hostAuth.startsWith("$packageName.", ignoreCase = true)) return false
            val providerInfo = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.resolveContentProvider(
                        hostAuth,
                        android.content.pm.PackageManager.ComponentInfoFlags.of(0L),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.resolveContentProvider(hostAuth, 0)
                }
            } catch (_: Exception) {
                null
            }
            if (providerInfo?.packageName == packageName) return false
            return true
        }

        val uris = buildList {
            if (action == Intent.ACTION_SEND) {
                val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (stream != null && isAllowedExternalUri(stream)) {
                    add(stream)
                }
            } else {
                val streams = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                streams?.asSequence()
                    ?.filter(::isAllowedExternalUri)
                    ?.distinct()
                    ?.take(10)
                    ?.forEach(::add)
            }
            // Fallback to ClipData when callers attach shared content via clipData instead of EXTRA_STREAM
            if (isEmpty()) {
                val clip = intent.clipData
                if (clip != null) {
                    for (i in 0 until clip.itemCount) {
                        if (size >= 10) break
                        val uri = clip.getItemAt(i)?.uri ?: continue
                        if (isAllowedExternalUri(uri) && uri !in this) {
                            add(uri)
                        }
                    }
                }
            }
        }

        // Consume immediately so activity recreation or re-delivery never replays the share sheet
        intent.action = Intent.ACTION_MAIN
        intent.removeExtra(Intent.EXTRA_TEXT)
        intent.removeExtra(Intent.EXTRA_STREAM)
        intent.clipData = null

        if (sharedText != null || uris.isNotEmpty()) {
            pendingSharedContent.value = SharedContentIntent(
                text = sharedText,
                uris = uris.toImmutableList(),
            )
        }
    }
}
