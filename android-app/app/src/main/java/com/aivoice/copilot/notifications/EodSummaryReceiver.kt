package com.aivoice.copilot.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aivoice.copilot.CopilotApplication
import com.aivoice.copilot.data.calllog.CallLogReader
import com.aivoice.copilot.data.prefs.DEFAULT_EOD_SUMMARY_TIME
import com.aivoice.copilot.data.repository.EodSummaryUiModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class EodSummaryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? CopilotApplication
                val container = app?.container
                val settings = container?.settingsRepository?.settings?.first()
                EodSummaryScheduler.schedule(
                    context,
                    settings?.eodSummaryTime ?: DEFAULT_EOD_SUMMARY_TIME
                )
                val callLogs = if (CallLogReader.hasPermission(context)) {
                    CallLogReader.readRecentCalls(context)
                } else {
                    emptyList()
                }
                val summary = container?.notificationRepository?.getEodSummary(
                    callLogs = callLogs,
                    remoteRefresh = settings?.localOnly != true
                ) ?: EodSummaryUiModel(
                    summary = "Your end-of-day summary is ready. Open QuietMind to review today's notifications and next steps."
                )
                EodSummaryNotifier.show(context, summary)
            } catch (_: Exception) {
                EodSummaryNotifier.show(
                    context,
                    EodSummaryUiModel(
                        summary = "Your end-of-day summary is ready. Open QuietMind to review today's notifications and next steps."
                    )
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
