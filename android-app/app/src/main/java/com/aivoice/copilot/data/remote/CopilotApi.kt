package com.aivoice.copilot.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface CopilotApi {
    @GET("health")
    suspend fun health(): HealthDto

    @POST("notifications/ingest")
    suspend fun ingest(@Body payload: NotificationCreateRequest): NotificationDto

    @GET("notifications/digest")
    suspend fun digest(
        @Query("category") category: String? = null,
        @Query("priority") priority: String? = null,
        @Query("app_name") appName: String? = null,
        @Query("unread_only") unreadOnly: Boolean = false,
        @Query("limit") limit: Int = 50
    ): DigestDto

    @POST("notifications/{id}/reply-draft")
    suspend fun replyDraft(
        @Path("id") notificationId: Long,
        @Body payload: ReplyDraftRequest
    ): ReplyDraftResponse

    @POST("voice/command")
    suspend fun voiceCommand(@Body payload: VoiceCommandRequest): VoiceCommandResponse

    @GET("eod/summary")
    suspend fun eodSummary(
        @Query("call_logs") callLogs: List<String>? = null
    ): EodSummaryResponse

    @POST("eod/summary")
    suspend fun eodSummaryPost(@Body payload: EodSummaryRequest): EodSummaryResponse

    @POST("calls/screen")
    suspend fun screenCall(@Body payload: CallScreenRequest): CallScreenResponse
}
