package dev.chat.app.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object NotificationChannels {
    const val CHANNEL_MESSAGES = "mishmish_messages"
    const val CHANNEL_CALLS = "mishmish_calls"
    const val CHANNEL_ONGOING_CALLS = "mishmish_ongoing_calls"

    @Volatile
    private var created = false

    fun ensureCreated(context: Context) {
        if (created) return
        synchronized(this) {
            if (created) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return

            val messagesChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                "Messages",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Incoming chats and direct messages"
                enableVibration(true)
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val ringtoneAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val callsChannel = NotificationChannel(
                CHANNEL_CALLS,
                "Calls",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Incoming voice and video calls"
                setSound(ringtoneUri, ringtoneAttrs)
                enableVibration(true)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            val ongoingCallsChannel = NotificationChannel(
                CHANNEL_ONGOING_CALLS,
                "Active calls",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Ongoing voice and video call controls"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            manager.createNotificationChannel(messagesChannel)
            manager.createNotificationChannel(callsChannel)
            manager.createNotificationChannel(ongoingCallsChannel)
            created = true
        }
    }
}
