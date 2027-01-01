# ------------------------------------------------------------------------------
# JNA (used by UniFFI Kotlin bindings to invoke Rust FFI symbols)
# ------------------------------------------------------------------------------
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.*
-dontwarn com.sun.jna.**

# ------------------------------------------------------------------------------
# UniFFI generated Rust FFI bindings
# ------------------------------------------------------------------------------
-keep class uniffi.chat_ffi.** { *; }
-keep class uniffi.** { *; }

# ------------------------------------------------------------------------------
# UnifiedPush Android Connector
# ------------------------------------------------------------------------------
-keep class org.unifiedpush.android.** { *; }
-keep class dev.chat.app.notifications.MishmishPushService { *; }
-keep class dev.chat.app.notifications.NotificationActionReceiver { *; }
-keep class dev.chat.app.calls.OngoingCallService { *; }

# ------------------------------------------------------------------------------
# LiveKit & WebRTC
# ------------------------------------------------------------------------------
-keep class io.livekit.android.** { *; }
-keep class livekit.org.webrtc.** { *; }
-dontwarn io.livekit.android.**
-dontwarn livekit.org.webrtc.**

# ------------------------------------------------------------------------------
# Media3 ExoPlayer
# ------------------------------------------------------------------------------
-keep class androidx.media3.exoplayer.** { *; }
-keep class androidx.media3.datasource.** { *; }
-keep class androidx.media3.extractor.** { *; }
-keep class androidx.media3.ui.** { *; }
-dontwarn androidx.media3.**

# ------------------------------------------------------------------------------
# Kotlin Coroutines
# ------------------------------------------------------------------------------
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-assumenosideeffects class kotlinx.coroutines.DebugKt {
    boolean getASSERTIONS_ENABLED() return false;
    boolean getDEBUG() return false;
    boolean getRECOVER_STACK_TRACES() return false;
}
-dontwarn kotlinx.coroutines.**

# ------------------------------------------------------------------------------
# CameraX & ZXing (open-source QR verification scanner)
# ------------------------------------------------------------------------------
-keep class androidx.camera.** { *; }
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# ------------------------------------------------------------------------------
# AndroidX BiometricPrompt (App Lock)
# ------------------------------------------------------------------------------
-keep class androidx.biometric.** { *; }
