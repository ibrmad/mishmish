package dev.chat.app

import android.app.PictureInPictureParams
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
import dev.chat.core.design.theme.ChatTheme
import dev.chat.core.rust.model.ThemeMode

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        val app = application as ChatApplication
        val repository = app.repository
        val callManager = app.telecomCallManager

        setContent {
            val themeMode by repository.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            ChatTheme(darkTheme = darkTheme) {
                ChatAppNavigation(
                    repository = repository,
                    callManager = callManager,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as ChatApplication).repository.ensureSyncActive()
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
}
