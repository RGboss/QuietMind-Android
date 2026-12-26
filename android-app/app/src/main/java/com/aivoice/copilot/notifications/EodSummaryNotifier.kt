package com.aivoice.copilot.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aivoice.copilot.MainActivity
import com.aivoice.copilot.R
import com.aivoice.copilot.data.repository.EodSummaryUiModel

object EodSummaryNotifier {
    const val CHANNEL_ID = "eod_summary"
    const val NOTIFICATION_ID = 4200

    @SuppressLint("MissingPermission")
    fun show(context: Context, summary: EodSummaryUiModel) {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = NotificationManagerCompat.from(appContext)
        if (!manager.areNotificationsEnabled()) return
        ensureChannel(appContext)

        val summaryText = summary.summary.ifBlank {
            "Your end-of-day summary is ready. Open QuietMind to review your day."
        }
        val nextStep = summary.nextSteps.firstOrNull()?.action
        val bigText = buildString {
            append(summaryText)
            if (!nextStep.isNullOrBlank()) {
                append("\nNext step: ")
                append(nextStep)
            }
        }
        val contentIntent = PendingIntent.getActivity(
            appContext,
            0,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_eod)
            .setContentTitle("End-of-day summary")
            .setContentText(summaryText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission can be revoked between check and notify.
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "End-of-day summary",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Daily summary of notifications, calls, and next steps"
        }
        manager.createNotificationChannel(channel)
    }
}
