package dev.chat.app.notifications

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dev.chat.core.rust.repo.ChatRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.UnifiedPush

/**
 * Coordinates UnifiedPush distributor discovery and Matrix pusher registration cleanly without
 * forcing Google Play Services.
 */
object UnifiedPushController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun syncRegistration(context: Context, repository: ChatRepository) {
        val appContext = context.applicationContext
        scope.launch {
            val enabled = repository.isPushEnabled()
            val distributors = runCatching { UnifiedPush.getDistributors(appContext) }.getOrDefault(emptyList())
            if (!enabled) {
                try {
                    UnifiedPush.unregister(appContext)
                } catch (e: Exception) {
                    Log.w(TAG, "UnifiedPush unregister failed: ${e.message}")
                }
                repository.unregisterUnifiedPush()
                repository.updatePushStatus(
                    enabled = false,
                    registered = false,
                    distributorName = null,
                    statusDetail = "Off",
                )
                return@launch
            }

            if (distributors.isEmpty()) {
                repository.updatePushStatus(
                    enabled = true,
                    registered = false,
                    distributorName = null,
                    statusDetail = "Install a UnifiedPush app like ntfy or Sunup",
                )
                return@launch
            }

            val current = UnifiedPush.getSavedDistributor(appContext)
                ?.takeIf { it in distributors }
                ?: distributors.first()

            val label = resolveAppLabel(appContext, current)
            UnifiedPush.saveDistributor(appContext, current)
            repository.updatePushStatus(
                enabled = true,
                registered = repository.pushStatus.value.registered,
                distributorName = label,
                statusDetail = "Connecting via $label",
            )
            try {
                UnifiedPush.register(
                    context = appContext,
                    messageForDistributor = "Mishmish notifications",
                )
            } catch (e: Exception) {
                Log.w(TAG, "UnifiedPush register failed: ${e.message}")
            }
        }
    }

    fun disablePush(context: Context, repository: ChatRepository) {
        val appContext = context.applicationContext
        scope.launch {
            repository.setPushEnabled(false)
            try {
                UnifiedPush.unregister(appContext)
            } catch (e: Exception) {
                Log.w(TAG, "UnifiedPush unregister failed: ${e.message}")
            }
            repository.unregisterUnifiedPush()
            repository.updatePushStatus(
                enabled = false,
                registered = false,
                distributorName = null,
                statusDetail = "Off",
            )
        }
    }

    fun unregisterOnSignOut(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                UnifiedPush.unregister(appContext)
            } catch (e: Exception) {
                Log.w(TAG, "UnifiedPush unregister on sign-out failed: ${e.message}")
            }
        }
    }

    private const val TAG = "UnifiedPushCtrl"

    @Suppress("DEPRECATION")
    private fun resolveAppLabel(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}
