package com.aivoice.copilot.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.aivoice.copilot.data.prefs.DEFAULT_EOD_SUMMARY_TIME
import com.aivoice.copilot.data.prefs.SettingsRepository
import java.time.LocalTime
import java.time.ZonedDateTime

object EodSummaryScheduler {
    const val ACTION_EOD_SUMMARY = "com.aivoice.copilot.action.EOD_SUMMARY"
    private const val REQUEST_CODE = 20420

    fun schedule(context: Context, time: String = DEFAULT_EOD_SUMMARY_TIME) {
        val appContext = context.applicationContext
        val normalized = SettingsRepository.normalizeTime(time)
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, EodSummaryReceiver::class.java).apply {
            action = ACTION_EOD_SUMMARY
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val now = ZonedDateTime.now()
        val targetTime = LocalTime.parse(normalized)
        var nextRun = ZonedDateTime.of(now.toLocalDate(), targetTime, now.zone)
        if (!nextRun.isAfter(now)) {
            nextRun = nextRun.plusDays(1)
        }
        val triggerAtMillis = nextRun.toInstant().toEpochMilli()
        val canScheduleExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        try {
            if (canScheduleExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, EodSummaryReceiver::class.java).apply {
            action = ACTION_EOD_SUMMARY
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }
}
