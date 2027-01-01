package dev.chat.app

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.chat.app.navigation.ChatAppNavigation
import dev.chat.app.navigation.DeepLinkCallIntent
import dev.chat.app.navigation.DeepLinkRoomIntent
import dev.chat.app.navigation.DirectShareManager
import dev.chat.app.navigation.SharedContentIntent
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.app.notifications.NotificationActionReceiver
import dev.chat.app.security.AppLockController
import dev.chat.app.security.AppLockOverlay
import dev.chat.core.design.theme.ChatTheme
import dev.chat.core.rust.model.ThemeMode
import dev.chat.core.rust.repo.AuthState
import dev.chat.core.rust.security.SecureSessionStore
import dev.chat.feature.calls.ActiveCallUiState
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val pendingOpenRoom = MutableStateFlow<DeepLinkRoomIntent?>(null)
    private val pendingIncomingCall = MutableStateFlow<DeepLinkCallIntent?>(null)
    private val pendingSharedContent = MutableStateFlow<SharedContentIntent?>(null)
    private val pendingOidcCallback = MutableStateFlow<String?>(null)
    private val inPictureInPicture = MutableStateFlow(false)
    private val expandActiveCallNonce = MutableStateFlow(0)
    private val isCallMinimizedInUi = MutableStateFlow(false)

    private var biometricPromptInFlight: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Apply screenshot protection before the very first frame renders
        if (SecureSessionStore.isScreenSecurityEnabledFast(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        handleNotificationIntent(intent, allowShare = savedInstanceState == null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            inPictureInPicture.value = isInPictureInPictureMode
        }

        val app = application as ChatApplication
        val repository = app.repository
        val callManager = app.telecomCallManager

        // Sync FLAG_SECURE dynamically whenever the user toggles screenshot protection in Settings
        lifecycleScope.launch {
            repository.screenSecurityEnabled.collect { enabled ->
                if (enabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }

        // Keep Android 12+ auto-PiP and native Mute / End Call RemoteActions synced with active call,
        // and dismiss OS PiP cleanly if the call ends while in PiP so chats are never exposed.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            lifecycleScope.launch {
                combine(callManager.activeCall, isCallMinimizedInUi) { call, minimized ->
                    call to minimized
                }
                    .distinctUntilChanged { old, new ->
                        val oc = old.first
                        val nc = new.first
                        old.second == new.second &&
                            oc?.callId == nc?.callId &&
                            (oc?.isVideo == true || oc?.hasActiveVideoSurface == true) ==
                            (nc?.isVideo == true || nc?.hasActiveVideoSurface == true) &&
                            oc?.isMuted == nc?.isMuted
                    }
                    .collect { (call, minimized) ->
                        if (isFinishing || isDestroyed) return@collect
                        if (call == null && isInPictureInPictureMode) {
                            // Dismiss OS PiP immediately when the call ends so underlying chats are not exposed
                            moveTaskToBack(false)
                        }
                        try {
                            setPictureInPictureParams(buildPipParams(call, isCallMinimized = minimized))
                        } catch (e: Exception) {
                            Log.w(TAG, "Unable to update Picture-in-Picture params: ${e.message}")
                        }
                    }
            }
        }

        setContent {
            val themeMode by repository.themeMode.collectAsStateWithLifecycle()
            val authState by repository.authState.collectAsStateWithLifecycle()
            val activeCall by callManager.activeCall.collectAsStateWithLifecycle()
            val incomingCall by callManager.incomingCall.collectAsStateWithLifecycle()
            val isCallMinimized by isCallMinimizedInUi.collectAsStateWithLifecycle()
            val locked by app.isAppLocked.collectAsStateWithLifecycle()
            val openRoom by pendingOpenRoom.collectAsStateWithLifecycle()
            val deepLinkCall by pendingIncomingCall.collectAsStateWithLifecycle()
            val sharedContent by pendingSharedContent.collectAsStateWithLifecycle()
            val oidcCallback by pendingOidcCallback.collectAsStateWithLifecycle()
            val isInPip by inPictureInPicture.collectAsStateWithLifecycle()
            val expandCallNonce by expandActiveCallNonce.collectAsStateWithLifecycle()
            var activeRoomId by rememberSaveable { mutableStateOf<String?>(null) }
            var highlightEventId by rememberSaveable { mutableStateOf<String?>(null) }
            var forceDarkStatusBars by remember { mutableStateOf(false) }
            var forceDarkNavigationBars by remember { mutableStateOf(false) }
            val darkTheme = when (themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            // Only suppress lock shield for a full-screen incoming/active call or OS PiP;
            // minimizing a call while locked immediately shows the lock screen instead of chats.
            val hasFullScreenCall = incomingCall != null || (activeCall != null && !isCallMinimized)
            val showLockShield = locked &&
                authState !is AuthState.NeedsLogin &&
                !hasFullScreenCall &&
                !isInPip

            LaunchedEffect(showLockShield) {
                if (showLockShield) {
                    forceDarkStatusBars = false
                    forceDarkNavigationBars = false
                    if (!biometricPromptInFlight) {
                        promptUnlockApp()
                    }
                }
            }

            ChatTheme(
                darkTheme = darkTheme,
                forceDarkStatusBars = forceDarkStatusBars,
                forceDarkNavigationBars = forceDarkNavigationBars,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Never compose ChatAppNavigation (or its ModalBottomSheet/Dialog windows and
                    // side effects) while the App Lock shield is active.
                    if (showLockShield) {
                        AppLockOverlay(onUnlockClick = ::promptUnlockApp)
                    } else {
                        ChatAppNavigation(
                            repository = repository,
                            callManager = callManager,
                            activeRoomId = activeRoomId,
                            onActiveRoomIdChange = { activeRoomId = it },
                            highlightEventId = highlightEventId,
                            onHighlightEventIdChange = { highlightEventId = it },
                            isInPictureInPictureMode = isInPip,
                            expandActiveCallNonce = expandCallNonce,
                            onSystemBarDarkOverrides = { darkStatus, darkNav ->
                                forceDarkStatusBars = darkStatus
                                forceDarkNavigationBars = darkNav
                            },
                            onCallMinimizedChanged = { minimized ->
                                isCallMinimizedInUi.value = minimized
                            },
                            onToggleAppLock = ::handleToggleAppLock,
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
        }
    }

    private fun promptUnlockApp() {
        if (biometricPromptInFlight || isFinishing || isDestroyed) return
        val app = application as? ChatApplication ?: return
        biometricPromptInFlight = true
        AppLockController.authenticate(
            activity = this,
            title = "Unlock Mishmish",
            subtitle = "Verify your identity to view your chats",
            onSuccess = {
                biometricPromptInFlight = false
                app.unlockApp()
            },
            onFailure = { message ->
                biometricPromptInFlight = false
                if (!message.isNullOrBlank()) {
                    app.repository.emitNoticeMessage(message)
                }
            },
        )
    }

    private fun handleToggleAppLock(targetEnabled: Boolean) {
        val app = application as? ChatApplication ?: return
        val repo = app.repository
        if (biometricPromptInFlight) return
        if (!AppLockController.canAuthenticate(this)) {
            repo.emitNoticeMessage("Set up a screen lock in Android Settings first")
            return
        }
        biometricPromptInFlight = true
        AppLockController.authenticate(
            activity = this,
            title = if (targetEnabled) "Enable app lock" else "Turn off app lock",
            subtitle = if (targetEnabled) {
                "Confirm your biometrics or PIN to lock Mishmish"
            } else {
                "Confirm your biometrics or PIN to unlock without prompting"
            },
            onSuccess = {
                biometricPromptInFlight = false
                repo.setAppLockEnabled(targetEnabled)
                if (!targetEnabled) {
                    app.unlockApp()
                }
                repo.emitNoticeMessage(if (targetEnabled) "App lock enabled" else "App lock turned off")
            },
            onFailure = { message ->
                biometricPromptInFlight = false
                if (!message.isNullOrBlank()) {
                    repo.emitNoticeMessage(message)
                }
            },
        )
    }

    override fun onStart() {
        super.onStart()
        (application as ChatApplication).evaluateBackgroundAppLock()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isInPictureInPictureMode) {
            (application as ChatApplication).recordAppBackgrounded()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent, allowShare = true)
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            inPictureInPicture.value = isInPictureInPictureMode
        }
        val app = application as ChatApplication
        app.repository.ensureSyncActive()
        app.ensureOngoingCallServiceIfActive()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture.value = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val call = (application as ChatApplication).telecomCallManager.activeCall.value
        val hasVideo = call != null && (call.isVideo || call.hasActiveVideoSurface)
        if (hasVideo &&
            !isCallMinimizedInUi.value &&
            !isFinishing &&
            !isDestroyed &&
            Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            !isInPictureInPictureMode &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            try {
                enterPictureInPictureMode(buildPipParams(call, isCallMinimized = false))
            } catch (e: Exception) {
                Log.w(TAG, "Unable to enter Picture-in-Picture mode: ${e.message}")
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(
        call: ActiveCallUiState?,
        isCallMinimized: Boolean,
    ): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(9, 16))

        if (call != null) {
            val isMuted = call.isMuted
            val muteIntent = Intent(this, NotificationActionReceiver::class.java).apply {
                action = MishmishNotificationManager.ACTION_TOGGLE_CALL_MUTE
            }
            val mutePendingIntent = PendingIntent.getBroadcast(
                this,
                REQ_PIP_MUTE,
                muteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val muteAction = RemoteAction(
                Icon.createWithResource(
                    this,
                    if (isMuted) R.drawable.ic_pip_mic_off else R.drawable.ic_pip_mic,
                ),
                if (isMuted) "Unmute" else "Mute",
                if (isMuted) "Unmute microphone" else "Mute microphone",
                mutePendingIntent,
            )

            val endIntent = Intent(this, NotificationActionReceiver::class.java).apply {
                action = MishmishNotificationManager.ACTION_END_ACTIVE_CALL
            }
            val endPendingIntent = PendingIntent.getBroadcast(
                this,
                REQ_PIP_END,
                endIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val endAction = RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_hangup),
                "End call",
                "End active call",
                endPendingIntent,
            )
            builder.setActions(listOf(muteAction, endAction))
        } else {
            builder.setActions(emptyList())
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val canAutoEnter = call != null &&
                !isCallMinimized &&
                (call.isVideo || call.hasActiveVideoSurface)
            builder
                .setAutoEnterEnabled(canAutoEnter)
                .setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private companion object {
        const val TAG = "MainActivity"
        const val REQ_PIP_MUTE = 9101
        const val REQ_PIP_END = 9102
    }

    private fun handleNotificationIntent(intent: Intent?, allowShare: Boolean) {
        intent ?: return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return

        val app = application as? ChatApplication
        val activeUserId = app?.repository?.currentUserId()

        // Tapping the ongoing-call notification expands any minimized active call back to full screen
        val intentData = intent.data
        if (intentData != null &&
            intentData.scheme.equals("mishmish", ignoreCase = true) &&
            intentData.host.equals("active-call", ignoreCase = true)
        ) {
            intent.data = null
            if (app?.telecomCallManager?.activeCall?.value != null) {
                expandActiveCallNonce.value += 1
            }
            return
        }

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

        // Room deep links support both fast in-process nonces and Keystore-authenticated cold-start
        // tokens so tapping a push notification after process death still lands directly inside the chat.
        val roomNonce = intent.getStringExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_NONCE)
        val roomToken = intent.getStringExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_TOKEN)
        if (!roomNonce.isNullOrBlank() || !roomToken.isNullOrBlank()) {
            intent.removeExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_NONCE)
            intent.removeExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_TOKEN)
            val warmPayload = MishmishNotificationManager.consumePendingRoomOpenNonce(roomNonce)
            if (warmPayload != null) {
                if (!warmPayload.accountUserId.isNullOrBlank() &&
                    !activeUserId.isNullOrBlank() &&
                    warmPayload.accountUserId != activeUserId
                ) {
                    return
                }
                val roomId = warmPayload.roomId
                if (roomId.isNotBlank() && roomId != "mishmish_test_notification") {
                    pendingOpenRoom.value = DeepLinkRoomIntent(
                        roomId = roomId,
                        accountUserId = warmPayload.accountUserId,
                    )
                }
                return
            }
            if (!roomToken.isNullOrBlank() && app != null) {
                lifecycleScope.launch(Dispatchers.IO) {
                    val coldPayload = app.repository.openNotificationRoomToken(roomToken) ?: return@launch
                    val liveUser = app.repository.currentUserId()
                    if (!coldPayload.accountUserId.isNullOrBlank() &&
                        !liveUser.isNullOrBlank() &&
                        coldPayload.accountUserId != liveUser
                    ) {
                        return@launch
                    }
                    val roomId = coldPayload.roomId
                    if (roomId.isNotBlank() && roomId != "mishmish_test_notification") {
                        pendingOpenRoom.value = DeepLinkRoomIntent(
                            roomId = roomId,
                            accountUserId = coldPayload.accountUserId,
                        )
                    }
                }
                return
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

        val shortcutId = intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)
            } else {
                null
            }
        val preselectedRoomId = DirectShareManager.roomIdFromShortcutId(shortcutId)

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
                        PackageManager.ComponentInfoFlags.of(0L),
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
        intent.removeExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            intent.removeExtra(Intent.EXTRA_SHORTCUT_ID)
        }
        intent.clipData = null

        if (sharedText != null || uris.isNotEmpty()) {
            pendingSharedContent.value = SharedContentIntent(
                text = sharedText,
                uris = uris.toImmutableList(),
                preselectedRoomId = preselectedRoomId,
            )
        }
    }
}
