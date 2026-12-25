package com.aivoice.copilot.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.aivoice.copilot.CopilotApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class CopilotNotificationListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val repository
        get() = (application as CopilotApplication).container.notificationRepository

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val packageName = sbn.packageName ?: return
        if (packageName == this.packageName) return

        val notification = sbn.notification ?: return
        val flags = notification.flags
        if (flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = notification.extras ?: return
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawText = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
            )?.toString()?.trim().orEmpty()

        val title = rawTitle.ifBlank { rawText.lineSequence().firstOrNull()?.trim().orEmpty() }
        val body = if (rawTitle.isBlank() && rawText.isNotBlank()) {
            rawText.lineSequence().drop(1).joinToString("\n").trim()
        } else {
            rawText
        }
        if (title.isBlank() && body.isBlank()) return

        val appName = resolveAppName(packageName)
        val receivedAt = if (sbn.postTime > 0) sbn.postTime else System.currentTimeMillis()
        val dedupeKey = listOf(
            packageName,
            sbn.key.orEmpty(),
            receivedAt.toString(),
            title.hashCode().toString(),
            body.hashCode().toString()
        ).joinToString("|")

        scope.launch {
            repository.handleIncomingNotification(
                packageName = packageName,
                appName = appName,
                title = title.ifBlank { "(no title)" },
                body = body,
                receivedAt = receivedAt,
                dedupeKey = dedupeKey
            )
        }
    }

    private fun resolveAppName(packageName: String): String {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
