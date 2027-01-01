package dev.chat.app.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import dev.chat.app.ChatApplication
import dev.chat.app.MainActivity
import dev.chat.app.R
import dev.chat.core.rust.model.PushNotificationKindUi
import dev.chat.core.rust.model.PushNotificationUi
import dev.chat.core.rust.security.SecureSessionStore
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Trusted in-process incoming call payload referenced only via a single-use random nonce on
 * notification `PendingIntent`s so sensitive call keys and auto-answer flags are never exposed
 * or forgeable across exported Activity `Intent` boundaries.
 */
data class PendingIncomingCallPayload(
    val callId: String,
    val roomId: String,
    val roomName: String,
    val callerId: String,
    val callerName: String,
    val isVideo: Boolean,
    val isDirect: Boolean,
    val autoAnswer: Boolean,
    val createdAtMs: Long,
    val accountUserId: String? = null,
)

/**
 * Trusted in-process room deep-link payload referenced only via a single-use random nonce on
 * notification `PendingIntent`s so exported `MainActivity` intents cannot force room switches
 * or cancel notifications from third-party apps.
 */
data class PendingRoomOpenPayload(
    val roomId: String,
    val accountUserId: String?,
    val createdAtMs: Long,
)

/**
 * Posts native Android `MessagingStyle` message notifications (with inline quick-reply and
 * mark-as-read actions) and `CallStyle` incoming call notifications.
 */
object MishmishNotificationManager {
    const val EXTRA_OPEN_ROOM_ID = "sh.mishmi.app.EXTRA_OPEN_ROOM_ID"
    const val EXTRA_OPEN_ROOM_NONCE = "sh.mishmi.app.EXTRA_OPEN_ROOM_NONCE"
    const val EXTRA_OPEN_ROOM_TOKEN = "sh.mishmi.app.EXTRA_OPEN_ROOM_TOKEN"
    const val EXTRA_ACCOUNT_USER_ID = "sh.mishmi.app.EXTRA_ACCOUNT_USER_ID"
    const val EXTRA_CALL_NONCE = "sh.mishmi.app.EXTRA_CALL_NONCE"
    const val EXTRA_CALL_ID = "sh.mishmi.app.EXTRA_CALL_ID"
    const val EXTRA_CALL_ROOM_ID = "sh.mishmi.app.EXTRA_CALL_ROOM_ID"
    const val EXTRA_ROOM_NAME = "sh.mishmi.app.EXTRA_ROOM_NAME"
    const val EXTRA_IS_DIRECT = "sh.mishmi.app.EXTRA_IS_DIRECT"

    const val ACTION_OPEN_CALL = "sh.mishmi.app.ACTION_OPEN_CALL"
    const val ACTION_ANSWER_CALL = "sh.mishmi.app.ACTION_ANSWER_CALL"
    const val ACTION_QUICK_REPLY = "sh.mishmi.app.ACTION_QUICK_REPLY"
    const val ACTION_MARK_READ = "sh.mishmi.app.ACTION_MARK_READ"
    const val ACTION_DECLINE_CALL = "sh.mishmi.app.ACTION_DECLINE_CALL"
    const val ACTION_END_ACTIVE_CALL = "sh.mishmi.app.ACTION_END_ACTIVE_CALL"
    const val ACTION_TOGGLE_CALL_MUTE = "sh.mishmi.app.ACTION_TOGGLE_CALL_MUTE"
    const val KEY_QUICK_REPLY_TEXT = "key_quick_reply_text"

    private const val CALL_NOTIFICATION_OFFSET = 100_000
    private const val MAX_MESSAGES_PER_ROOM = 6
    private const val PENDING_CALL_TTL_MS = 60_000L
    private const val PENDING_ROOM_OPEN_TTL_MS = 24L * 60 * 60 * 1000L
    private const val MAX_PENDING_ROOM_OPENS = 64
    private const val EVENT_DEDUPE_TTL_MS = 300_000L
    private const val MAX_DEDUPE_EVENTS = 256

    private data class CachedMessage(
        val senderId: String,
        val senderName: String,
        val body: String,
        val timestampMs: Long,
    )

    private val secureRandom = SecureRandom()
    private val conversationHistory = ConcurrentHashMap<String, MutableList<CachedMessage>>()
    private val pendingCallPayloads = ConcurrentHashMap<String, PendingIncomingCallPayload>()
    private val pendingRoomOpenPayloads = ConcurrentHashMap<String, PendingRoomOpenPayload>()
    private val recentNotifiedEvents = ConcurrentHashMap<String, Long>()

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showNotification(
        context: Context,
        payload: PushNotificationUi,
        accountUserId: String? = null,
    ): Boolean {
        if (payload.kind == PushNotificationKindUi.CallHangup) {
            payload.callId?.takeIf { it.isNotBlank() }?.let { cancelCallNotification(context, it) }
            return false
        }
        if (!hasNotificationPermission(context)) return false
        val dedupeKey = when (payload.kind) {
            PushNotificationKindUi.VoiceCall, PushNotificationKindUi.VideoCall ->
                "call:${payload.callId?.trim()?.takeIf { it.isNotEmpty() } ?: payload.eventId}"
            else -> payload.eventId
        }
        if (!markEventNotifiedIfNew(dedupeKey)) return false
        NotificationChannels.ensureCreated(context)
        when (payload.kind) {
            PushNotificationKindUi.VoiceCall, PushNotificationKindUi.VideoCall ->
                showIncomingCallNotification(context, payload, accountUserId = accountUserId)
            PushNotificationKindUi.Message, PushNotificationKindUi.Invite ->
                showMessageNotification(context, payload, accountUserId = accountUserId)
            PushNotificationKindUi.CallHangup -> Unit
        }
        return true
    }

    fun showMessageNotification(
        context: Context,
        payload: PushNotificationUi,
        silent: Boolean = false,
        accountUserId: String? = null,
    ) {
        if (!hasNotificationPermission(context)) return
        NotificationChannels.ensureCreated(context)

        val safeSenderName = payload.senderName.trim().ifBlank { "Someone" }
        val safeRoomName = payload.roomName.trim().ifBlank { safeSenderName }
        val now = if (payload.timestampMs > 0L) payload.timestampMs else System.currentTimeMillis()
        val history = conversationHistory.getOrPut(payload.roomId) { mutableListOf() }
        val snapshot = synchronized(history) {
            history.add(
                CachedMessage(
                    senderId = payload.senderId,
                    senderName = safeSenderName,
                    body = payload.body,
                    timestampMs = now,
                ),
            )
            while (history.size > MAX_MESSAGES_PER_ROOM) {
                history.removeAt(0)
            }
            history.toList()
        }

        postRoomNotification(
            context = context,
            roomId = payload.roomId,
            roomName = safeRoomName,
            isDirect = payload.isDirect,
            messages = snapshot,
            silent = silent,
            accountUserId = accountUserId,
        )
    }

    /**
     * Re-posts the current cached `MessagingStyle` notification for [roomId] silently (or cancels
     * it if no history exists) so Android clears the inline `RemoteInput` spinner if a quick-reply
     * is blank or fails to send without re-triggering sound or a heads-up alert.
     */
    fun repostRoomNotification(
        context: Context,
        roomId: String,
        roomName: String,
        isDirect: Boolean,
        accountUserId: String? = null,
    ) {
        if (!hasNotificationPermission(context)) return
        val history = conversationHistory[roomId]
        val snapshot = if (history != null) synchronized(history) { history.toList() } else emptyList()
        if (snapshot.isEmpty()) {
            cancelRoomNotifications(context, roomId)
            return
        }
        postRoomNotification(
            context = context,
            roomId = roomId,
            roomName = roomName.trim().ifBlank { "Chat" },
            isDirect = isDirect,
            messages = snapshot,
            silent = true,
            accountUserId = accountUserId,
        )
    }

    private fun postRoomNotification(
        context: Context,
        roomId: String,
        roomName: String,
        isDirect: Boolean,
        messages: List<CachedMessage>,
        silent: Boolean = false,
        accountUserId: String? = null,
    ) {
        val selfPerson = Person.Builder().setName("You").setKey("self").build()
        val style = NotificationCompat.MessagingStyle(selfPerson)
            .setGroupConversation(!isDirect)
            .setConversationTitle(if (isDirect) null else roomName.ifBlank { "Chat" })

        messages.forEach { msg ->
            val person = if (msg.senderId == "self") {
                selfPerson
            } else {
                Person.Builder()
                    .setKey(msg.senderId.ifBlank { "sender" })
                    .setName(msg.senderName.trim().ifBlank { "Someone" })
                    .build()
            }
            style.addMessage(msg.body, msg.timestampMs, person)
        }

        val notifId = roomNotificationId(roomId)
        val roomUri = Uri.parse("mishmish://room/${Uri.encode(roomId)}")
        val cleanAccountId = accountUserId?.takeIf { it.isNotBlank() }
        val sealedToken = (context.applicationContext as? ChatApplication)
            ?.repository
            ?.sealNotificationRoomToken(roomId, cleanAccountId)
            ?: SecureSessionStore(context.applicationContext).sealNotificationRoomToken(roomId, cleanAccountId)
        val openNonce = registerPendingRoomOpenPayload(
            PendingRoomOpenPayload(
                roomId = roomId,
                accountUserId = cleanAccountId,
                createdAtMs = System.currentTimeMillis(),
            ),
        )

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = roomUri
            putExtra(EXTRA_OPEN_ROOM_NONCE, openNonce)
            if (!sealedToken.isNullOrBlank()) {
                putExtra(EXTRA_OPEN_ROOM_TOKEN, sealedToken)
            }
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            notifId * 4,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val remoteInput = RemoteInput.Builder(KEY_QUICK_REPLY_TEXT)
            .setLabel("Reply")
            .build()
        val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_QUICK_REPLY
            data = roomUri
            putExtra(EXTRA_OPEN_ROOM_ID, roomId)
            putExtra(EXTRA_ROOM_NAME, roomName)
            putExtra(EXTRA_IS_DIRECT, isDirect)
            if (!accountUserId.isNullOrBlank()) {
                putExtra(EXTRA_ACCOUNT_USER_ID, accountUserId)
            }
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId * 4 + 1,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val replyAction = NotificationCompat.Action.Builder(
            0,
            "Reply",
            replyPendingIntent,
        )
            .addRemoteInput(remoteInput)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()

        val markReadIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_MARK_READ
            data = roomUri
            putExtra(EXTRA_OPEN_ROOM_ID, roomId)
            if (!accountUserId.isNullOrBlank()) {
                putExtra(EXTRA_ACCOUNT_USER_ID, accountUserId)
            }
        }
        val markReadPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId * 4 + 2,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val markReadAction = NotificationCompat.Action.Builder(
            0,
            "Mark read",
            markReadPendingIntent,
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

        val notification = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setColor(0xFFC4411B.toInt())
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(replyAction)
            .addAction(markReadAction)
            .build()

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.notify(notifId, notification)
    }

    fun appendLocalReplyToNotification(
        context: Context,
        roomId: String,
        roomName: String,
        isDirect: Boolean,
        replyBody: String,
        accountUserId: String? = null,
    ) {
        showMessageNotification(
            context = context,
            payload = PushNotificationUi(
                roomId = roomId,
                eventId = "local_reply_${System.currentTimeMillis()}",
                roomName = roomName,
                senderId = "self",
                senderName = "You",
                body = replyBody,
                isDirect = isDirect,
                kind = PushNotificationKindUi.Message,
                timestampMs = System.currentTimeMillis(),
            ),
            silent = true,
            accountUserId = accountUserId,
        )
    }

    fun showIncomingCallNotification(
        context: Context,
        payload: PushNotificationUi,
        accountUserId: String? = null,
    ) {
        if (!hasNotificationPermission(context)) return
        NotificationChannels.ensureCreated(context)

        val callId = payload.callId?.trim()?.takeIf { it.isNotEmpty() } ?: payload.eventId
        val isVideo = payload.kind == PushNotificationKindUi.VideoCall
        val notifId = callNotificationId(callId)
        val safeCallerName = payload.senderName.trim().ifBlank { "Someone" }
        val safeRoomName = payload.roomName.trim().ifBlank { safeCallerName }

        val caller = Person.Builder()
            .setKey(payload.senderId.ifBlank { callId })
            .setName(safeCallerName)
            .setImportant(true)
            .build()

        val openNonce = registerPendingCallPayload(
            PendingIncomingCallPayload(
                callId = callId,
                roomId = payload.roomId,
                roomName = safeRoomName,
                callerId = payload.senderId.ifBlank { payload.roomId },
                callerName = safeCallerName,
                isVideo = isVideo,
                isDirect = payload.isDirect,
                autoAnswer = false,
                createdAtMs = System.currentTimeMillis(),
                accountUserId = accountUserId?.takeIf { it.isNotBlank() },
            ),
        )
        val answerNonce = registerPendingCallPayload(
            PendingIncomingCallPayload(
                callId = callId,
                roomId = payload.roomId,
                roomName = safeRoomName,
                callerId = payload.senderId.ifBlank { payload.roomId },
                callerName = safeCallerName,
                isVideo = isVideo,
                isDirect = payload.isDirect,
                autoAnswer = true,
                createdAtMs = System.currentTimeMillis(),
                accountUserId = accountUserId?.takeIf { it.isNotBlank() },
            ),
        )

        val encodedCallId = Uri.encode(callId)
        val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_CALL
            data = Uri.parse("mishmish://call/$encodedCallId/open")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_CALL_NONCE, openNonce)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            notifId * 4,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val answerIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_ANSWER_CALL
            data = Uri.parse("mishmish://call/$encodedCallId/answer")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_CALL_NONCE, answerNonce)
        }
        val answerPendingIntent = PendingIntent.getActivity(
            context,
            notifId * 4 + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_DECLINE_CALL
            data = Uri.parse("mishmish://call/$encodedCallId/decline")
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_CALL_ROOM_ID, payload.roomId)
            if (!accountUserId.isNullOrBlank()) {
                putExtra(EXTRA_ACCOUNT_USER_ID, accountUserId)
            }
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            context,
            notifId * 4 + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val callStyle = NotificationCompat.CallStyle.forIncomingCall(
            caller,
            declinePendingIntent,
            answerPendingIntent,
        ).setIsVideo(isVideo)

        val notification = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setColor(0xFF27724E.toInt())
            .setContentTitle(safeCallerName)
            .setContentText(if (isVideo) "Incoming video call" else "Incoming voice call")
            .setStyle(callStyle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setTimeoutAfter(45_000L)
            .build()
            .apply {
                flags = flags or Notification.FLAG_INSISTENT
            }

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.notify(notifId, notification)
    }

    internal fun registerPendingCallPayload(
        payload: PendingIncomingCallPayload,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        pruneExpiredPendingCalls(nowMs)
        val nonce = generateCallNonce()
        pendingCallPayloads[nonce] = payload
        return nonce
    }

    fun consumePendingCallNonce(
        nonce: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): PendingIncomingCallPayload? {
        pruneExpiredPendingCalls(nowMs)
        if (nonce.isNullOrBlank()) return null
        val payload = pendingCallPayloads.remove(nonce) ?: return null
        // Consume sibling nonce (open vs answer) for the same callId as well
        pendingCallPayloads.entries.removeIf { it.value.callId == payload.callId }
        if (nowMs - payload.createdAtMs > PENDING_CALL_TTL_MS) return null
        return payload
    }

    internal fun registerPendingRoomOpenPayload(
        payload: PendingRoomOpenPayload,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        pruneExpiredPendingRoomOpens(nowMs)
        // Keep only the latest nonce per room so reposts don't bloat the map
        pendingRoomOpenPayloads.entries.removeIf { it.value.roomId == payload.roomId }
        if (pendingRoomOpenPayloads.size >= MAX_PENDING_ROOM_OPENS) {
            val oldestKey = pendingRoomOpenPayloads.minByOrNull { it.value.createdAtMs }?.key
            if (oldestKey != null) pendingRoomOpenPayloads.remove(oldestKey)
        }
        val nonce = generateCallNonce()
        pendingRoomOpenPayloads[nonce] = payload
        return nonce
    }

    fun consumePendingRoomOpenNonce(
        nonce: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): PendingRoomOpenPayload? {
        pruneExpiredPendingRoomOpens(nowMs)
        if (nonce.isNullOrBlank()) return null
        val payload = pendingRoomOpenPayloads.remove(nonce) ?: return null
        if (nowMs - payload.createdAtMs > PENDING_ROOM_OPEN_TTL_MS) return null
        return payload
    }

    fun cancelRoomNotifications(context: Context, roomId: String) {
        conversationHistory.remove(roomId)
        pendingRoomOpenPayloads.entries.removeIf { it.value.roomId == roomId }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(roomNotificationId(roomId))
    }

    fun cancelCallNotification(context: Context, callId: String) {
        val clean = callId.trim().takeIf { it.isNotEmpty() } ?: return
        markCallHandled(clean)
        pendingCallPayloads.entries.removeIf { it.value.callId == clean }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(callNotificationId(clean))
    }

    /**
     * Marks a callId as already handled (foreground ring or hangup) so a delayed push won't
     * re-ring. Returns `true` if this callId had not been handled yet, or `false` if duplicate
     * or already cancelled.
     */
    fun markCallHandled(callId: String): Boolean {
        val clean = callId.trim()
        return if (clean.isNotEmpty()) {
            markEventNotifiedIfNew("call:$clean")
        } else {
            false
        }
    }

    /**
     * Clears all posted Android notifications, cached message history, and pending call nonces
     * (used on sign-out so no account data remains in memory or the notification shade).
     */
    fun cancelAll(context: Context) {
        conversationHistory.clear()
        pendingCallPayloads.clear()
        pendingRoomOpenPayloads.clear()
        recentNotifiedEvents.clear()
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancelAll()
    }

    internal fun markEventNotifiedIfNew(
        eventId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val clean = eventId.trim()
        if (clean.isEmpty()) return true
        recentNotifiedEvents.entries.removeIf { nowMs - it.value > EVENT_DEDUPE_TTL_MS }
        if (recentNotifiedEvents.size >= MAX_DEDUPE_EVENTS) {
            val oldestKey = recentNotifiedEvents.minByOrNull { it.value }?.key
            if (oldestKey != null) recentNotifiedEvents.remove(oldestKey)
        }
        return recentNotifiedEvents.putIfAbsent(clean, nowMs) == null
    }

    fun sendTestNotification(context: Context) {
        showMessageNotification(
            context = context,
            payload = PushNotificationUi(
                roomId = "mishmish_test_notification",
                eventId = "test_${System.currentTimeMillis()}",
                roomName = "Mishmish",
                senderId = "@mishmish:mishmi.sh",
                senderName = "Mishmish",
                body = "Notifications are working. Try replying right from here.",
                isDirect = true,
                kind = PushNotificationKindUi.Message,
                timestampMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun pruneExpiredPendingCalls(nowMs: Long) {
        pendingCallPayloads.entries.removeIf { nowMs - it.value.createdAtMs > PENDING_CALL_TTL_MS }
    }

    private fun pruneExpiredPendingRoomOpens(nowMs: Long) {
        pendingRoomOpenPayloads.entries.removeIf {
            nowMs - it.value.createdAtMs > PENDING_ROOM_OPEN_TTL_MS
        }
    }

    private fun generateCallNonce(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        val sb = StringBuilder(64)
        for (b in bytes) {
            sb.append(HEX_CHARS[(b.toInt() shr 4) and 0x0F])
            sb.append(HEX_CHARS[b.toInt() and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX_CHARS = "0123456789abcdef"

    private fun roomNotificationId(roomId: String): Int = (roomId.hashCode() and 0x7FFF) + 100

    private fun callNotificationId(callId: String): Int =
        CALL_NOTIFICATION_OFFSET + (callId.hashCode() and 0x7FFF)
}
