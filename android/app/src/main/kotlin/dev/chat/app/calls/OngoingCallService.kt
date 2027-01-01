package dev.chat.app.calls

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.chat.app.ChatApplication
import dev.chat.app.MainActivity
import dev.chat.app.R
import dev.chat.app.notifications.MishmishNotificationManager
import dev.chat.app.notifications.NotificationActionReceiver
import dev.chat.app.notifications.NotificationChannels
import dev.chat.feature.calls.ActiveCallUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Android 14+ foreground service (`phoneCall|microphone|camera`) keeping voice and video calls
 * alive when the user switches apps or locks the screen, paired with a persistent `CallStyle`
 * ongoing notification.
 */
class OngoingCallService : Service() {

    private data class NotificationSnapshot(
        val callId: String,
        val roomId: String,
        val roomTitle: String,
        val isVideo: Boolean,
        val statusLabel: String,
        val connectedSinceMs: Long?,
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var isForeground = false
    private var activeServiceTypes = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationChannels.ensureCreated(this)
        val app = applicationContext as? ChatApplication
        val currentCall = app?.telecomCallManager?.activeCall?.value

        if (currentCall == null) {
            // Satisfy Android's startForegroundService contract without requesting mic/camera,
            // then stop only this startId so any newly queued start intent isn't aborted.
            if (!isForeground) {
                promoteForegroundInitial(
                    notification = buildFallbackNotification(),
                    serviceTypes = phoneCallOnlyServiceType(),
                )
            }
            stopSelfCleanly(startId)
            return START_NOT_STICKY
        }

        val initialSnapshot = currentCall.toSnapshot()
        updateOrPromoteNotification(initialSnapshot)

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                app.telecomCallManager.activeCall
                    .map { it?.toSnapshot() }
                    .distinctUntilChanged()
                    .collect { snapshot ->
                        if (snapshot == null) {
                            stopSelfCleanly(null)
                        } else {
                            updateOrPromoteNotification(snapshot)
                        }
                    }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        observerJob = null
        isForeground = false
        activeServiceTypes = -1
        (applicationContext as? ChatApplication)?.onOngoingCallServiceStopped()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopSelfCleanly(startId: Int?) {
        try {
            if (isForeground) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                isForeground = false
                activeServiceTypes = -1
            }
        } catch (_: Exception) {
        }
        if (startId != null) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    private fun updateOrPromoteNotification(snapshot: NotificationSnapshot) {
        val notification = buildOngoingCallNotification(snapshot)
        val desiredTypes = computeForegroundServiceTypes(this, snapshot.isVideo)

        if (!isForeground) {
            promoteForegroundInitial(notification, desiredTypes)
            return
        }

        if (desiredTypes != activeServiceTypes) {
            try {
                ServiceCompat.startForeground(
                    this,
                    ONGOING_CALL_NOTIFICATION_ID,
                    notification,
                    desiredTypes,
                )
                activeServiceTypes = desiredTypes
                return
            } catch (e: Exception) {
                // On Android 14+, upgrading FGS type (e.g. adding camera) from background can fail.
                // Keep the existing foreground type mask (preserving microphone) and update notification.
                Log.w(TAG, "Unable to update FGS type mask=$desiredTypes while active: ${e.message}")
            }
        }

        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(ONGOING_CALL_NOTIFICATION_ID, notification)
    }

    private fun promoteForegroundInitial(notification: Notification, serviceTypes: Int) {
        try {
            ServiceCompat.startForeground(
                this,
                ONGOING_CALL_NOTIFICATION_ID,
                notification,
                serviceTypes,
            )
            isForeground = true
            activeServiceTypes = serviceTypes
        } catch (e: SecurityException) {
            Log.w(TAG, "Initial startForeground failed with mask=$serviceTypes, retrying phoneCall-only: ${e.message}")
            val fallbackType = phoneCallOnlyServiceType()
            try {
                ServiceCompat.startForeground(
                    this,
                    ONGOING_CALL_NOTIFICATION_ID,
                    notification,
                    fallbackType,
                )
                isForeground = true
                activeServiceTypes = fallbackType
            } catch (fallbackErr: Exception) {
                Log.e(TAG, "Fallback startForeground failed: ${fallbackErr.message}")
                stopSelf()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Initial startForeground failed: ${e.message}")
            stopSelf()
        }
    }

    private fun buildOngoingCallNotification(state: NotificationSnapshot): Notification {
        val displayTitle = state.roomTitle.trim().ifBlank { "Mishmish" }
        val peerPerson = Person.Builder()
            .setKey(state.roomId.ifBlank { state.callId })
            .setName(displayTitle)
            .setImportant(true)
            .build()

        val openCallIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("mishmish://active-call/${Uri.encode(state.callId)}")
        }
        val openCallPendingIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_ACTIVE_CALL,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val hangUpIntent = Intent(this, NotificationActionReceiver::class.java).apply {
            action = MishmishNotificationManager.ACTION_END_ACTIVE_CALL
            data = Uri.parse("mishmish://active-call/${Uri.encode(state.callId)}/end")
        }
        val hangUpPendingIntent = PendingIntent.getBroadcast(
            this,
            REQ_END_ACTIVE_CALL,
            hangUpIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val callStyle = NotificationCompat.CallStyle.forOngoingCall(
            peerPerson,
            hangUpPendingIntent,
        ).setIsVideo(state.isVideo)

        val builder = NotificationCompat.Builder(this, NotificationChannels.CHANNEL_ONGOING_CALLS)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setColor(0xFF27724E.toInt())
            .setStyle(callStyle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openCallPendingIntent)
            .setContentText(state.statusLabel)

        val connectedAt = state.connectedSinceMs
        if (connectedAt != null) {
            builder.setUsesChronometer(true).setWhen(connectedAt)
        }

        return builder.build()
    }

    private fun buildFallbackNotification(): Notification {
        return NotificationCompat.Builder(this, NotificationChannels.CHANNEL_ONGOING_CALLS)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Mishmish call")
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .build()
    }

    private fun ActiveCallUiState.toSnapshot(): NotificationSnapshot = NotificationSnapshot(
        callId = callId,
        roomId = roomId,
        roomTitle = roomTitle,
        isVideo = isVideo,
        statusLabel = statusLabel,
        connectedSinceMs = connectedSinceMs,
    )

    companion object {
        private const val TAG = "OngoingCallService"
        private const val ONGOING_CALL_NOTIFICATION_ID = 90_001
        private const val REQ_OPEN_ACTIVE_CALL = 90_010
        private const val REQ_END_ACTIVE_CALL = 90_011

        fun start(context: Context): Boolean {
            val appContext = context.applicationContext
            val intent = Intent(appContext, OngoingCallService::class.java)
            return try {
                ContextCompat.startForegroundService(appContext, intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start OngoingCallService: ${e.message}")
                false
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            try {
                appContext.stopService(Intent(appContext, OngoingCallService::class.java))
            } catch (_: Exception) {
            }
        }

        private fun phoneCallOnlyServiceType(): Int =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            } else {
                0
            }

        internal fun computeForegroundServiceTypes(context: Context, hasVideo: Boolean): Int {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val hasMic = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                val hasCam = hasVideo && ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasCam) {
                    types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                }
            }
            return types
        }
    }
}
