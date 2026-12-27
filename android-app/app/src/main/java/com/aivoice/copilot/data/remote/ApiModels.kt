package com.aivoice.copilot.data.remote

data class HealthDto(
    val status: String = "",
    val service: String = "",
    val version: String = "",
    val database: String = "",
    val timestamp: String = ""
)

data class NotificationCreateRequest(
    val app_name: String,
    val title: String,
    val body: String,
    val received_at: String? = null
)

data class NotificationDto(
    val id: Long = 0,
    val app_name: String = "",
    val title: String = "",
    val body: String = "",
    val category: String = "other",
    val priority: String = "low",
    val classification_source: String = "keyword_fallback",
    val matched_keywords: List<String>? = null,
    val received_at: String = "",
    val created_at: String? = null,
    val is_read: Boolean = false
)

data class DigestDto(
    val generated_at: String? = null,
    val total: Int = 0,
    val unread: Int = 0,
    val counts_by_category: Map<String, Int>? = null,
    val counts_by_priority: Map<String, Int>? = null,
    val items: List<NotificationDto>? = null,
    val summary: String? = null,
    val summary_source: String? = null,
    val summary_used_ai: Boolean = false
)

data class ReplyDraftRequest(
    val tone: String = "professional",
    val context: String = "",
    val instructions: String = ""
)

data class ReplyDraftResponse(
    val notification_id: Long = 0,
    val draft: String = "",
    val source: String = "template_fallback",
    val tone: String = "professional",
    val used_ai: Boolean = false
)

data class VoiceCommandRequest(
    val text: String,
    val app_name: String? = null
)

data class VoiceFilterDto(
    val category: String? = null,
    val priority: String? = null,
    val app_name: String? = null
)

data class VoiceCommandResponse(
    val intent: String = "unknown",
    val spoken_response: String = "",
    val filters: VoiceFilterDto? = null,
    val notifications: List<NotificationDto>? = null,
    val digest: DigestDto? = null,
    val muted: Boolean = false,
    val matched_keywords: List<String>? = null
)


data class CallLogRequest(
    val contact_name: String? = null,
    val phone_number: String? = null,
    val direction: String? = null,
    val duration_seconds: Long? = null,
    val timestamp: String? = null
)

data class EodSummaryRequest(
    val call_logs: List<CallLogRequest> = emptyList()
)

data class EodSummaryDto(
    val summary: String = "",
    val text: String = "",
    val source: String = "deterministic_fallback",
    val used_ai: Boolean = false,
    val date: String = "",
    val total_notifications: Int = 0,
    val total: Int = 0,
    val unread: Int = 0,
    val high_priority: Int = 0,
    val counts_by_category: Map<String, Int>? = null,
    val counts_by_priority: Map<String, Int>? = null,
    val call_logs_count: Int = 0,
    val call_log_count: Int = 0,
    val call_logs: List<String>? = null,
    val highlights: List<String>? = null
)

data class NextStepDto(
    val priority: String = "medium",
    val title: String = "",
    val action: String = "",
    val reason: String = "",
    val category: String? = null,
    val source: String = "notification",
    val notification_id: Long? = null
)

data class EodSummaryResponse(
    val generated_at: String? = null,
    val date: String = "",
    val eod_summary: EodSummaryDto = EodSummaryDto(),
    val next_steps: List<NextStepDto>? = null,
    val summary_source: String? = null,
    val used_ai: Boolean = false
)


data class CallScreenRequest(
    val caller_number: String,
    val caller_name: String,
    val reason: String? = null
)

data class CallScreenResponse(
    val screening_action: String = "allow",
    val risk_level: String = "low",
    val suggested_reply: String = ""
)
