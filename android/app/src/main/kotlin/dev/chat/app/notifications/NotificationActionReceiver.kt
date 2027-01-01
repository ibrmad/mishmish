package dev.chat.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import dev.chat.app.ChatApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Handles inline quick-reply, mark-as-read, and call-decline actions directly from Android
 * notifications without launching the UI.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? ChatApplication ?: return
        val appContext = app.applicationContext
        val repository = app.repository
        val pending = goAsync()

        app.pushScope.launch {
            try {
                withTimeout(ACTION_TIMEOUT_MS) {
                    val expectedUserId = intent
                        .getStringExtra(MishmishNotificationManager.EXTRA_ACCOUNT_USER_ID)
                        ?.takeIf { it.isNotBlank() }

                    when (intent.action) {
                        MishmishNotificationManager.ACTION_QUICK_REPLY -> {
                            val roomId = intent.getStringExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_ID)
                                ?: return@withTimeout
                            val roomName = intent.getStringExtra(MishmishNotificationManager.EXTRA_ROOM_NAME)
                                .orEmpty()
                            val isDirect = intent.getBooleanExtra(MishmishNotificationManager.EXTRA_IS_DIRECT, true)
                            val replyText = RemoteInput.getResultsFromIntent(intent)
                                ?.getCharSequence(MishmishNotificationManager.KEY_QUICK_REPLY_TEXT)
                                ?.toString()
                                ?.trim()
                                .orEmpty()
                            if (replyText.isEmpty()) {
                                MishmishNotificationManager.repostRoomNotification(
                                    context = appContext,
                                    roomId = roomId,
                                    roomName = roomName,
                                    isDirect = isDirect,
                                    accountUserId = expectedUserId,
                                )
                                return@withTimeout
                            }

                            if (roomId == "mishmish_test_notification") {
                                MishmishNotificationManager.appendLocalReplyToNotification(
                                    context = appContext,
                                    roomId = roomId,
                                    roomName = "Mishmish",
                                    isDirect = true,
                                    replyBody = replyText,
                                )
                                return@withTimeout
                            }

                            val res = repository.sendQuickReply(roomId, replyText, expectedUserId)
                            if (res.isSuccess) {
                                MishmishNotificationManager.appendLocalReplyToNotification(
                                    context = appContext,
                                    roomId = roomId,
                                    roomName = roomName.ifBlank { "Chat" },
                                    isDirect = isDirect,
                                    replyBody = replyText,
                                    accountUserId = expectedUserId,
                                )
                            } else {
                                // Clear Android's inline RemoteInput progress spinner on failure
                                MishmishNotificationManager.repostRoomNotification(
                                    context = appContext,
                                    roomId = roomId,
                                    roomName = roomName,
                                    isDirect = isDirect,
                                    accountUserId = expectedUserId,
                                )
                            }
                        }

                        MishmishNotificationManager.ACTION_MARK_READ -> {
                            val roomId = intent.getStringExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_ID)
                                ?: return@withTimeout
                            if (roomId != "mishmish_test_notification") {
                                repository.markRoomReadFromNotification(roomId, expectedUserId)
                            }
                            MishmishNotificationManager.cancelRoomNotifications(appContext, roomId)
                        }

                        MishmishNotificationManager.ACTION_DECLINE_CALL -> {
                            val callId = intent.getStringExtra(MishmishNotificationManager.EXTRA_CALL_ID)
                                ?: return@withTimeout
                            val roomId = intent.getStringExtra(MishmishNotificationManager.EXTRA_CALL_ROOM_ID)
                            withContext(Dispatchers.Main.immediate) {
                                if (app.telecomCallManager.incomingCall.value?.callId == callId) {
                                    app.telecomCallManager.dismissIncomingCall(recordAsMissed = true)
                                }
                            }
                            MishmishNotificationManager.cancelCallNotification(appContext, callId)
                            if (!roomId.isNullOrBlank()) {
                                repository.sendCallHangupFromNotification(roomId, callId, expectedUserId)
                            }
                        }

                        MishmishNotificationManager.ACTION_END_ACTIVE_CALL -> {
                            val ended = withContext(Dispatchers.Main.immediate) {
                                app.telecomCallManager.endCall()
                            }
                            if (ended != null) {
                                MishmishNotificationManager.cancelCallNotification(appContext, ended.callId)
                                repository.sendCallHangupFromNotification(ended.roomId, ended.callId)
                            }
                        }

                        MishmishNotificationManager.ACTION_TOGGLE_CALL_MUTE -> {
                            withContext(Dispatchers.Main.immediate) {
                                app.telecomCallManager.toggleMute()
                            }
                        }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                Log.w(TAG, "Notification action ${intent.action} timed out after ${ACTION_TIMEOUT_MS}ms")
                if (intent.action == MishmishNotificationManager.ACTION_QUICK_REPLY) {
                    val roomId = intent.getStringExtra(MishmishNotificationManager.EXTRA_OPEN_ROOM_ID)
                    if (!roomId.isNullOrBlank()) {
                        MishmishNotificationManager.repostRoomNotification(
                            context = appContext,
                            roomId = roomId,
                            roomName = intent.getStringExtra(MishmishNotificationManager.EXTRA_ROOM_NAME).orEmpty(),
                            isDirect = intent.getBooleanExtra(MishmishNotificationManager.EXTRA_IS_DIRECT, true),
                            accountUserId = intent
                                .getStringExtra(MishmishNotificationManager.EXTRA_ACCOUNT_USER_ID)
                                ?.takeIf { it.isNotBlank() },
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Notification action ${intent.action} failed: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "MishmishNotifAction"
        const val ACTION_TIMEOUT_MS = 8_500L
    }
}
