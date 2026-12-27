package com.aivoice.copilot.data.repository

import com.aivoice.copilot.data.local.NotificationEntity

data class DigestFilters(
    val category: String? = null,
    val priority: String? = null,
    val appName: String? = null,
    val unreadOnly: Boolean = false
)

data class DigestUiModel(
    val items: List<NotificationEntity> = emptyList(),
    val total: Int = 0,
    val unread: Int = 0,
    val countsByCategory: Map<String, Int> = emptyMap(),
    val countsByPriority: Map<String, Int> = emptyMap(),
    val summary: String = "",
    val summarySource: String = "local_computed",
    val fromRemote: Boolean = false,
    val message: String? = null
)

data class VoiceOutcome(
    val intent: String,
    val spokenResponse: String,
    val notifications: List<NotificationEntity> = emptyList(),
    val muted: Boolean = false,
    val error: String? = null
)

data class DraftOutcome(
    val draft: String,
    val source: String,
    val tone: String,
    val usedAi: Boolean,
    val message: String? = null
)

data class SyncResult(
    val attempted: Int,
    val synced: Int,
    val failed: Int,
    val skippedLocalOnly: Boolean = false
) {
    fun describe(): String {
        if (skippedLocalOnly) return "Local-only mode is on; nothing was uploaded."
        if (attempted == 0) return "Everything is already synced."
        return "Synced $synced of $attempted (${failed} failed)."
    }
}


data class NextStepUiModel(
    val priority: String = "medium",
    val title: String = "",
    val action: String = "",
    val reason: String = ""
)

data class EodSummaryUiModel(
    val summary: String = "",
    val source: String = "local_computed",
    val usedAi: Boolean = false,
    val date: String = "",
    val totalNotifications: Int = 0,
    val unread: Int = 0,
    val highPriority: Int = 0,
    val callLogsCount: Int = 0,
    val nextSteps: List<NextStepUiModel> = emptyList(),
    val fromRemote: Boolean = false,
    val message: String? = null
)
