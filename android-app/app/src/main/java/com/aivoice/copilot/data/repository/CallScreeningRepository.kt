package com.aivoice.copilot.data.repository

import com.aivoice.copilot.calls.CallScreeningOutcome
import com.aivoice.copilot.calls.LocalCallScreener
import com.aivoice.copilot.data.local.ScreenedCallDao
import com.aivoice.copilot.data.local.ScreenedCallEntity
import com.aivoice.copilot.data.prefs.SettingsRepository
import com.aivoice.copilot.data.remote.ApiProvider
import com.aivoice.copilot.data.remote.CallScreenRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class CallScreeningRepository(
    private val dao: ScreenedCallDao,
    private val settingsRepository: SettingsRepository,
    private val apiProvider: ApiProvider
) {
    fun observeScreenedCalls(): Flow<List<ScreenedCallEntity>> = dao.observeRecent()

    suspend fun screenIncomingCall(
        callerNumber: String,
        callerName: String,
        reason: String? = null
    ): CallScreeningOutcome {
        val settings = settingsRepository.settings.first()
        if (!settings.callScreeningEnabled) {
            return CallScreeningOutcome(
                screeningAction = "allow",
                riskLevel = "low",
                suggestedReply = LocalCallScreener.replyFor("allow"),
                logged = false
            )
        }

        val outcome = if (settings.localOnly) {
            LocalCallScreener.screen(callerNumber, callerName, reason)
        } else {
            val remote = withTimeoutOrNull(1200) {
                try {
                    val dto = apiProvider.api(settings.backendUrl).screenCall(
                        CallScreenRequest(
                            caller_number = callerNumber,
                            caller_name = callerName,
                            reason = reason
                        )
                    )
                    val action = dto.screening_action.lowercase()
                        .takeIf { it in setOf("allow", "silence", "reject") }
                        ?: return@withTimeoutOrNull null
                    val risk = dto.risk_level.lowercase()
                        .takeIf { it in setOf("low", "medium", "high") }
                        ?: when (action) {
                            "reject" -> "high"
                            "silence" -> "medium"
                            else -> "low"
                        }
                    CallScreeningOutcome(
                        screeningAction = action,
                        riskLevel = risk,
                        suggestedReply = dto.suggested_reply.ifBlank {
                            LocalCallScreener.replyFor(action)
                        }
                    )
                } catch (_: Exception) {
                    null
                }
            }
            remote ?: LocalCallScreener.screen(callerNumber, callerName, reason)
        }

        dao.insert(
            ScreenedCallEntity(
                callerNumber = callerNumber.ifBlank { "Unknown" },
                callerName = callerName.ifBlank { "Unknown caller" },
                screeningAction = outcome.screeningAction,
                riskLevel = outcome.riskLevel,
                suggestedReply = outcome.suggestedReply,
                reason = reason?.trim()?.ifBlank { null },
                screenedAt = System.currentTimeMillis()
            )
        )
        return outcome
    }
}
