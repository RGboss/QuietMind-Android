package com.aivoice.copilot.calls

import android.content.Intent
import android.telecom.Call
import android.telecom.CallScreeningService
import com.aivoice.copilot.CopilotApplication
import kotlinx.coroutines.runBlocking

class CopilotCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val number = try {
            val handle = callDetails.handle
            if (handle == null) {
                "Unknown"
            } else {
                val raw = handle.schemeSpecificPart ?: handle.toString()
                raw.ifBlank { "Unknown" }
            }
        } catch (_: Exception) {
            "Unknown"
        }
        val name = try {
            callDetails.callerDisplayName?.takeIf { it.isNotBlank() }
                ?: callDetails.contactDisplayName?.takeIf { it.isNotBlank() }
                ?: "Unknown caller"
        } catch (_: Exception) {
            "Unknown caller"
        }

        val outcome = try {
            runBlocking {
                (application as CopilotApplication).container.callScreeningRepository
                    .screenIncomingCall(number, name)
            }
        } catch (_: Exception) {
            CallScreeningOutcome(
                screeningAction = "allow",
                riskLevel = "low",
                suggestedReply = LocalCallScreener.replyFor("allow"),
                logged = false
            )
        }

        val response = when (outcome.screeningAction) {
            "reject" -> CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSilenceCall(false)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build()
            "silence" -> CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .setSilenceCall(true)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build()
            else -> CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .setSilenceCall(false)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build()
        }
        respondToCall(callDetails, response)
    }

    override fun onBind(intent: Intent?) = super.onBind(intent)
}
