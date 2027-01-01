package dev.chat.app

import android.app.PictureInPictureParams
import android.content.Intent
import android.graphics.Color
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
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.core.design.theme.ChatTheme
import dev.chat.core.rust.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val pendingOpenRoom = MutableStateFlow<DeepLinkRoomIntent?>(null)
    private val pendingIncomingCall = MutableStateFlow<DeepLinkCallIntent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        handleNotificationIntent(intent)

        val app = application as ChatApplication
        val repository = app.repository
        val callManager = app.telecomCallManager

        setContent {
            val themeMode by repository.themeMode.collectAsStateWithLifecycle()
            val openRoom by pendingOpenRoom.collectAsStateWithLifecycle()
            val deepLinkCall by pendingIncomingCall.collectAsStateWithLifecycle()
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
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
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

    private fun handleNotificationIntent(intent: Intent?) {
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
        }
    }
}
