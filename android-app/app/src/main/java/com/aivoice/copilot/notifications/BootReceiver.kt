package com.aivoice.copilot.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aivoice.copilot.CopilotApplication
import com.aivoice.copilot.data.prefs.DEFAULT_EOD_SUMMARY_TIME
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? CopilotApplication
                val settings = app?.container?.settingsRepository?.settings?.first()
                EodSummaryScheduler.schedule(
                    context,
                    settings?.eodSummaryTime ?: DEFAULT_EOD_SUMMARY_TIME
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
