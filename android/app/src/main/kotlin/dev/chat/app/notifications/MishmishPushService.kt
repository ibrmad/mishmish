package dev.chat.app.notifications

import android.os.PowerManager
import android.util.Log
import dev.chat.app.ChatApplication
import dev.chat.core.rust.model.IncomingCallSignalUi
import dev.chat.core.rust.model.PushNotificationKindUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Receives UnifiedPush endpoint assignments and encrypted Matrix push wake-ups, then delegates
 * decryption to `chat-core` (`NotificationClient`) before showing native Android notifications.
 *
 * Uses the application-owned `pushScope` + a bounded `PARTIAL_WAKE_LOCK` so push decryption
 * completes reliably even after the UnifiedPush distributor unbinds the `Service`.
 */
class MishmishPushService : PushService() {

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val app = applicationContext as? ChatApplication ?: return
        Log.d(TAG, "UnifiedPush endpoint updated for instance=$instance")
        app.pushScope.launch {
            app.repository.registerUnifiedPushEndpoint(endpoint.url)
        }
    }

    override fun onMessage(message: PushMessage, instance: String) {
        val app = applicationContext as? ChatApplication ?: return
        val appContext = app.applicationContext
        Log.d(TAG, "Push message received (${message.content.size} bytes, decrypted=${message.decrypted})")
        val rawText = runCatching { String(message.content, Charsets.UTF_8) }.getOrNull().orEmpty()
        val parsed = parseMatrixPushPayload(rawText)

        // Acquire the bounded wake lock synchronously before launching onto IO so the CPU cannot
        // suspend between onMessage() returning and coroutine dispatch.
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        val wakeLock = runCatching {
            powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()

        app.pushScope.launch {
            try {
                withTimeout(PUSH_RESOLVE_TIMEOUT_MS) {
                    if (parsed == null) {
                        // Bare WebPush wake-up ping: nudge Sliding Sync so live notification
                        // handlers pick up newly arrived encrypted messages without /v3/sync.
                        app.repository.wakeSyncForBackground()
                        return@withTimeout
                    }
                    val resolvedResult = app.repository.resolvePushNotification(parsed.roomId, parsed.eventId)
                        ?: return@withTimeout
                    val resolved = resolvedResult.payload
                    val accountUserId = resolvedResult.accountUserId
                    when (resolved.kind) {
                        PushNotificationKindUi.CallHangup -> {
                            val callId = resolved.callId?.trim()
                            if (!callId.isNullOrBlank()) {
                                withContext(Dispatchers.Main.immediate) {
                                    MishmishNotificationManager.cancelCallNotification(appContext, callId)
                                    app.telecomCallManager.onIncomingCallSignal(
                                        IncomingCallSignalUi(
                                            callId = callId,
                                            roomId = resolved.roomId,
                                            roomName = resolved.roomName,
                                            callerId = resolved.senderId,
                                            callerName = resolved.senderName,
                                            isVideo = false,
                                            isRing = false,
                                            isDirect = resolved.isDirect,
                                        ),
                                        playRingtone = false,
                                    )
                                }
                            }
                        }
                        PushNotificationKindUi.VoiceCall, PushNotificationKindUi.VideoCall -> {
                            val callId = resolved.callId?.trim()?.takeIf { it.isNotEmpty() } ?: resolved.eventId
                            val incomingSignal = IncomingCallSignalUi(
                                callId = callId,
                                roomId = resolved.roomId,
                                roomName = resolved.roomName,
                                callerId = resolved.senderId,
                                callerName = resolved.senderName,
                                isVideo = resolved.kind == PushNotificationKindUi.VideoCall,
                                isRing = true,
                                isDirect = resolved.isDirect,
                            )
                            // Evaluate foreground/active-call state and ring atomically on Main so
                            // UnifiedPush and Sliding Sync can never double-ring or leak a stuck
                            // FLAG_INSISTENT notification over an active call.
                            withContext(Dispatchers.Main.immediate) {
                                if (app.telecomCallManager.activeCall.value != null ||
                                    app.telecomCallManager.incomingCall.value != null
                                ) {
                                    return@withContext
                                }
                                if (app.isAppInForeground) {
                                    if (MishmishNotificationManager.markCallHandled(callId)) {
                                        app.telecomCallManager.onIncomingCallSignal(
                                            incomingSignal,
                                            playRingtone = true,
                                        )
                                    }
                                } else {
                                    val posted = MishmishNotificationManager.showNotification(
                                        appContext,
                                        resolved,
                                        accountUserId = accountUserId,
                                    )
                                    if (posted) {
                                        app.telecomCallManager.onIncomingCallSignal(
                                            incomingSignal,
                                            playRingtone = false,
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            MishmishNotificationManager.showNotification(
                                appContext,
                                resolved,
                                accountUserId = accountUserId,
                            )
                        }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                Log.w(TAG, "Push handling timed out")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Push handling failed: ${e.message}")
            } finally {
                try {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                } catch (_: Exception) {
                    // Best-effort wake lock release
                }
            }
        }
    }

    override fun onUnregistered(instance: String) {
        val app = applicationContext as? ChatApplication ?: return
        Log.d(TAG, "UnifiedPush unregistered for instance=$instance")
        app.pushScope.launch {
            app.repository.unregisterUnifiedPush()
        }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        val app = applicationContext as? ChatApplication ?: return
        Log.w(TAG, "UnifiedPush registration failed: $reason")
        app.repository.updatePushStatus(
            registered = false,
            statusDetail = "Push registration failed",
        )
    }

    override fun onTempUnavailable(instance: String) {
        val app = applicationContext as? ChatApplication ?: return
        Log.w(TAG, "UnifiedPush distributor temporarily unavailable")
        app.repository.updatePushStatus(
            registered = false,
            statusDetail = "Push service temporarily unavailable",
        )
    }

    internal data class MatrixPushRef(
        val roomId: String,
        val eventId: String,
    )

    companion object {
        private const val TAG = "MishmishPush"
        private const val WAKE_LOCK_TAG = "sh.mishmi.app:PushResolve"
        private const val PUSH_RESOLVE_TIMEOUT_MS = 15_000L
        private const val WAKE_LOCK_TIMEOUT_MS = 16_000L

        /**
         * Parses standard Matrix Push Gateway JSON (`{"notification":{"room_id":...,"event_id":...}}`),
         * including ntfy-wrapped payloads where the Matrix JSON is nested inside `"message"`.
         */
        internal fun parseMatrixPushPayload(raw: String): MatrixPushRef? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null

            extractRef(root)?.let { return it }

            val nestedMessage = root.optString("message", "").trim()
            if (nestedMessage.startsWith("{")) {
                val nested = runCatching { JSONObject(nestedMessage) }.getOrNull()
                if (nested != null) {
                    extractRef(nested)?.let { return it }
                }
            }
            return null
        }

        private fun extractRef(obj: JSONObject): MatrixPushRef? {
            val notif = obj.optJSONObject("notification") ?: obj
            val roomId = notif.optString("room_id", "").trim()
            val eventId = notif.optString("event_id", "").trim()
            return if (roomId.startsWith("!") && eventId.startsWith("$")) {
                MatrixPushRef(roomId = roomId, eventId = eventId)
            } else {
                null
            }
        }
    }
}
