package com.aivoice.copilot.data.repository

import com.aivoice.copilot.data.local.LocalClassifier
import com.aivoice.copilot.data.local.NotificationDao
import com.aivoice.copilot.data.local.NotificationEntity
import com.aivoice.copilot.data.local.SyncState
import com.aivoice.copilot.data.prefs.AppSettings
import com.aivoice.copilot.data.prefs.SettingsRepository
import com.aivoice.copilot.data.remote.ApiProvider
import com.aivoice.copilot.data.remote.CallLogRequest
import com.aivoice.copilot.data.remote.CopilotApi
import com.aivoice.copilot.data.remote.EodSummaryRequest
import com.aivoice.copilot.data.remote.NotificationCreateRequest
import com.aivoice.copilot.data.remote.NotificationDto
import com.aivoice.copilot.data.remote.ReplyDraftRequest
import com.aivoice.copilot.data.remote.VoiceCommandRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class NotificationRepository(
    private val dao: NotificationDao,
    private val settingsRepository: SettingsRepository,
    private val apiProvider: ApiProvider
) {
    fun observeNotifications(): Flow<List<NotificationEntity>> = dao.observeAll()

    fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    suspend fun settings(): AppSettings = settingsRepository.settings.first()

    suspend fun handleIncomingNotification(
        packageName: String,
        appName: String,
        title: String,
        body: String,
        receivedAt: Long,
        dedupeKey: String
    ): Boolean {
        val settings = settingsRepository.settings.first()
        if (settings.muted) return false
        if (!isAllowed(appName, packageName, settings)) return false

        val localClassification = if (settings.localOnly) {
            LocalClassifier.classify(appName, title, body)
        } else {
            null
        }
        val entity = NotificationEntity(
            dedupeKey = dedupeKey,
            packageName = packageName,
            appName = appName,
            title = title,
            body = body,
            category = localClassification?.category ?: "other",
            priority = localClassification?.priority ?: "low",
            classificationSource = if (localClassification != null) "local_keyword" else "local_pending",
            matchedKeywords = localClassification?.matchedKeywords.orEmpty(),
            receivedAt = receivedAt,
            createdAt = System.currentTimeMillis(),
            syncState = if (settings.localOnly) SyncState.LOCAL_ONLY else SyncState.PENDING
        )
        val localId = dao.insert(entity)
        if (localId == -1L) return false

        if (!settings.localOnly && settings.autoSync) {
            syncOne(localId)
        }
        return true
    }

    suspend fun syncPending(): SyncResult {
        val settings = settingsRepository.settings.first()
        if (settings.localOnly) {
            return SyncResult(attempted = 0, synced = 0, failed = 0, skippedLocalOnly = true)
        }
        val pending = dao.getPendingSync()
        var synced = 0
        var failed = 0
        for (item in pending) {
            if (syncOne(item.localId)) synced++ else failed++
        }
        return SyncResult(attempted = pending.size, synced = synced, failed = failed)
    }

    private suspend fun syncOne(localId: Long): Boolean {
        val entity = dao.getById(localId) ?: return false
        if (entity.syncState == SyncState.SYNCED) return true
        val settings = settingsRepository.settings.first()
        if (settings.localOnly) {
            dao.markSyncState(localId, SyncState.LOCAL_ONLY, null)
            return false
        }
        return try {
            val dto = api().ingest(
                NotificationCreateRequest(
                    app_name = entity.appName,
                    title = entity.title,
                    body = entity.body,
                    received_at = Instant.ofEpochMilli(entity.receivedAt).toString()
                )
            )
            dao.markSynced(
                localId = localId,
                remoteId = dto.id,
                category = dto.category,
                priority = dto.priority,
                source = dto.classification_source,
                keywords = dto.matched_keywords.orEmpty(),
                isRead = dto.is_read
            )
            true
        } catch (error: Exception) {
            dao.markSyncState(localId, SyncState.FAILED, error.message ?: error.javaClass.simpleName)
            false
        }
    }

    suspend fun getDigest(filters: DigestFilters, remoteRefresh: Boolean): DigestUiModel {
        val settings = settingsRepository.settings.first()
        val localDigest = buildLocalDigest(filters)
        if (settings.localOnly || !remoteRefresh) return localDigest

        return try {
            val dto = api().digest(
                category = filters.category,
                priority = filters.priority,
                appName = filters.appName,
                unreadOnly = filters.unreadOnly
            )
            val stored = dto.items.orEmpty().mapNotNull { upsertRemote(it) }
                .sortedByDescending { it.receivedAt }
            val byCategory = dto.counts_by_category.orEmpty()
            val byPriority = dto.counts_by_priority.orEmpty()
            DigestUiModel(
                items = stored,
                total = dto.total,
                unread = dto.unread,
                countsByCategory = byCategory,
                countsByPriority = byPriority,
                summary = dto.summary?.takeIf { it.isNotBlank() }
                    ?: composeSummary(dto.total, dto.unread, byCategory, byPriority),
                summarySource = dto.summary_source ?: "local_computed",
                fromRemote = true,
                message = null
            )
        } catch (error: Exception) {
            localDigest.copy(
                message = "Backend unavailable (${error.message ?: "offline"}). Showing local data."
            )
        }
    }

    private suspend fun upsertRemote(dto: NotificationDto): NotificationEntity? {
        val existing = dao.getByRemoteId(dto.id)
        val receivedAt = parseMillis(dto.received_at)
        val createdAt = parseMillis(dto.created_at, fallback = receivedAt)
        return if (existing != null) {
            val merged = existing.copy(
                appName = dto.app_name.ifBlank { existing.appName },
                title = dto.title.ifBlank { existing.title },
                body = dto.body,
                category = dto.category,
                priority = dto.priority,
                classificationSource = dto.classification_source,
                matchedKeywords = dto.matched_keywords.orEmpty(),
                receivedAt = receivedAt,
                isRead = dto.is_read,
                syncState = SyncState.SYNCED,
                lastError = null
            )
            dao.update(merged)
            merged
        } else {
            val entity = NotificationEntity(
                remoteId = dto.id,
                dedupeKey = "remote:${dto.id}",
                appName = dto.app_name.ifBlank { "Unknown app" },
                title = dto.title.ifBlank { "(no title)" },
                body = dto.body,
                category = dto.category,
                priority = dto.priority,
                classificationSource = dto.classification_source,
                matchedKeywords = dto.matched_keywords.orEmpty(),
                receivedAt = receivedAt,
                createdAt = createdAt,
                isRead = dto.is_read,
                syncState = SyncState.SYNCED
            )
            val insertedId = dao.insert(entity)
            if (insertedId == -1L) {
                dao.getByDedupeKey(entity.dedupeKey)
            } else {
                entity.copy(localId = insertedId)
            }
        }
    }

    private suspend fun buildLocalDigest(filters: DigestFilters): DigestUiModel {
        val all = dao.getAll()
        val filtered = all.filter { item ->
            (filters.category == null || item.category == filters.category) &&
                (filters.priority == null || item.priority == filters.priority) &&
                (filters.appName == null || item.appName.contains(filters.appName, ignoreCase = true)) &&
                (!filters.unreadOnly || !item.isRead)
        }
        val byCategory = filtered.groupingBy { it.category }.eachCount()
        val byPriority = filtered.groupingBy { it.priority }.eachCount()
        val unread = filtered.count { !it.isRead }
        return DigestUiModel(
            items = filtered,
            total = filtered.size,
            unread = unread,
            countsByCategory = byCategory,
            countsByPriority = byPriority,
            summary = composeSummary(filtered.size, unread, byCategory, byPriority),
            summarySource = "local_computed",
            fromRemote = false,
            message = null
        )
    }

    private fun composeSummary(
        total: Int,
        unread: Int,
        byCategory: Map<String, Int>,
        byPriority: Map<String, Int>
    ): String {
        if (total == 0) return "No notifications match the current filters."
        val parts = mutableListOf<String>()
        parts += "$total notification${if (total == 1) "" else "s"} ($unread unread)"
        val high = byPriority["high"] ?: 0
        if (high > 0) parts += "$high high priority"
        val topCategories = byCategory.entries
            .sortedByDescending { it.value }
            .take(3)
            .joinToString(", ") { "${it.key} ${it.value}" }
        if (topCategories.isNotBlank()) parts += "top categories: $topCategories"
        return "Digest: ${parts.joinToString("; ")}."
    }

    suspend fun generateReplyDraft(
        notification: NotificationEntity,
        tone: String,
        context: String,
        instructions: String
    ): DraftOutcome {
        val settings = settingsRepository.settings.first()
        var entity = dao.getById(notification.localId) ?: notification

        if (settings.localOnly) {
            val draft = buildLocalDraft(entity, tone, context, instructions)
            dao.setReplyDraft(entity.localId, draft)
            return DraftOutcome(draft, "local_template", tone, false, null)
        }

        if (entity.remoteId == null) {
            val synced = syncOne(entity.localId)
            entity = dao.getById(entity.localId) ?: entity
            if (!synced || entity.remoteId == null) {
                val draft = buildLocalDraft(entity, tone, context, instructions)
                dao.setReplyDraft(entity.localId, draft)
                return DraftOutcome(
                    draft, "local_template", tone, false,
                    "Could not reach backend to classify this notification; generated a local draft."
                )
            }
        }

        val remoteId = entity.remoteId
        return try {
            val response = api().replyDraft(
                remoteId,
                ReplyDraftRequest(tone = tone, context = context.trim(), instructions = instructions.trim())
            )
            dao.setReplyDraft(entity.localId, response.draft)
            DraftOutcome(
                draft = response.draft,
                source = response.source,
                tone = response.tone,
                usedAi = response.used_ai,
                message = null
            )
        } catch (error: Exception) {
            val draft = buildLocalDraft(entity, tone, context, instructions)
            dao.setReplyDraft(entity.localId, draft)
            DraftOutcome(
                draft, "local_template", tone, false,
                "Backend unavailable (${error.message ?: "offline"}). Generated a local draft."
            )
        }
    }

    private fun buildLocalDraft(
        notification: NotificationEntity,
        tone: String,
        context: String,
        instructions: String
    ): String {
        val topic = notification.title.ifBlank { "your message" }
        val greeting = when (tone) {
            "friendly" -> "Hi,"
            "casual" -> "Hey,"
            "concise" -> ""
            else -> "Hello,"
        }
        val core = when (tone) {
            "friendly" -> "Thanks for reaching out about \"$topic\". I appreciate the update and will get back to you soon."
            "casual" -> "Got your note about \"$topic\" — thanks! I'll take a look and circle back shortly."
            "concise" -> "Re: \"$topic\" — understood. I'll follow up shortly."
            else -> "Thank you for your message regarding \"$topic\". I have reviewed it and will follow up with the requested details shortly."
        }
        val pieces = mutableListOf<String>()
        if (greeting.isNotBlank()) pieces += greeting
        pieces += core
        if (context.isNotBlank()) pieces += "Context: ${context.trim()}"
        if (instructions.isNotBlank()) pieces += "Requested: ${instructions.trim()}"
        if (greeting.isNotBlank()) pieces += if (tone == "casual") "Cheers" else "Best regards"
        return pieces.joinToString("\n\n")
    }

    suspend fun runVoiceCommand(text: String, appName: String? = null): VoiceOutcome {
        val trimmed = text.trim()
        val settings = settingsRepository.settings.first()
        if (trimmed.isEmpty()) {
            return VoiceOutcome("unknown", "Please say a command.", emptyList(), settings.muted)
        }
        if (settings.localOnly) return localVoice(trimmed, settings, appName, null)

        return try {
            val response = api().voiceCommand(VoiceCommandRequest(trimmed, appName))
            when (response.intent) {
                "mute" -> settingsRepository.setMuted(true)
                "unmute" -> settingsRepository.setMuted(false)
            }
            val items = response.notifications.orEmpty().mapNotNull { upsertRemote(it) }
            VoiceOutcome(
                intent = response.intent,
                spokenResponse = response.spoken_response.ifBlank { "Done." },
                notifications = items,
                muted = response.muted,
                error = null
            )
        } catch (error: Exception) {
            localVoice(trimmed, settings, appName, "Backend unavailable; used local commands.")
        }
    }

    private suspend fun localVoice(
        text: String,
        settings: AppSettings,
        appName: String?,
        error: String?
    ): VoiceOutcome {
        val lower = text.lowercase()
        val helpWords = listOf("help", "what can you do", "commands")
        val unmuteWords = listOf("unmute", "resume notifications", "turn notifications on", "enable notifications", "turn on notifications")
        val muteWords = listOf("mute", "silence notifications", "pause notifications", "do not disturb", "stop notifications", "disable notifications", "turn off notifications")
        val digestWords = listOf("summarize", "summary", "digest", "what did i miss", "catch me up", "brief", "overview")
        val listWords = listOf("show", "list", "read", "check", "notifications", "messages")

        if (helpWords.any { lower.contains(it) }) {
            return VoiceOutcome(
                intent = "help",
                spokenResponse = "Try: summarize my notifications, show urgent notifications, mute notifications, unmute notifications, or list notifications from an app.",
                muted = settings.muted,
                error = error
            )
        }
        if (unmuteWords.any { lower.contains(it) }) {
            settingsRepository.setMuted(false)
            return VoiceOutcome("unmute", "Notifications are unmuted.", muted = false, error = error)
        }
        if (muteWords.any { lower.contains(it) }) {
            settingsRepository.setMuted(true)
            return VoiceOutcome("mute", "Notifications are muted.", muted = true, error = error)
        }

        val isDigest = digestWords.any { lower.contains(it) }
        val isList = listWords.any { lower.contains(it) }
        if (!isDigest && !isList) {
            return VoiceOutcome(
                intent = "unknown",
                spokenResponse = "I couldn't match that command. Try 'summarize my notifications' or 'show urgent notifications'.",
                muted = settings.muted,
                error = error
            )
        }

        val filters = parseVoiceFilters(lower, appName)
        val local = buildLocalDigest(filters)
        if (isDigest) {
            return VoiceOutcome(
                intent = "digest",
                spokenResponse = local.summary,
                notifications = local.items.take(10),
                muted = settings.muted,
                error = error
            )
        }
        val preview = local.items.take(3).joinToString("; ") { "${it.appName}: ${it.title}" }
        val spoken = when {
            local.items.isEmpty() -> "No matching notifications."
            preview.isBlank() -> "You have ${local.total} matching notifications."
            else -> "You have ${local.total} matching notifications, including $preview."
        }
        return VoiceOutcome(
            intent = "list_notifications",
            spokenResponse = spoken,
            notifications = local.items,
            muted = settings.muted,
            error = error
        )
    }

    private fun parseVoiceFilters(lower: String, appName: String?): DigestFilters {
        val category = listOf("urgent", "finance", "work", "social", "promotions", "system")
            .firstOrNull { lower.contains(it) }
        val high = listOf("urgent", "high priority", "critical", "important", "asap", "emergency")
            .any { lower.contains(it) }
        val fromMatch = Regex("\\bfrom\\s+([a-z0-9._-]+(?:\\s+[a-z0-9._-]+)?)").find(lower)
        val candidate = fromMatch?.groupValues?.getOrNull(1)
            ?.replace(Regex("\\s+(notifications|messages)$"), "")
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "this app" }
        val resolvedApp = candidate ?: if (lower.contains("from this app")) appName else null
        return DigestFilters(
            category = category,
            priority = if (high) "high" else null,
            appName = resolvedApp?.takeIf { it.isNotBlank() },
            unreadOnly = false
        )
    }

    suspend fun markRead(localId: Long, isRead: Boolean) {
        dao.setRead(localId, isRead)
    }

    suspend fun saveDraftText(localId: Long, draft: String) {
        dao.setReplyDraft(localId, draft)
    }

    suspend fun checkHealth(): Pair<Boolean, String> {
        return try {
            val dto = api().health()
            true to "${dto.service} ${dto.version} · database ${dto.database}"
        } catch (error: Exception) {
            false to (error.message ?: "Connection failed")
        }
    }

    suspend fun getEodSummary(
        callLogs: List<CallLogRequest> = emptyList(),
        remoteRefresh: Boolean = true
    ): EodSummaryUiModel {
        val settings = settingsRepository.settings.first()
        val local = buildLocalEodSummary(callLogs)
        if (settings.localOnly || !remoteRefresh) return local
        return try {
            val dto = if (callLogs.isEmpty()) {
                api().eodSummary()
            } else {
                api().eodSummaryPost(EodSummaryRequest(call_logs = callLogs))
            }
            val eod = dto.eod_summary
            val remoteSteps = dto.next_steps.orEmpty().mapNotNull { step ->
                val action = step.action.ifBlank { step.title }.trim()
                if (action.isBlank()) {
                    null
                } else {
                    NextStepUiModel(
                        priority = step.priority.ifBlank { "medium" }.lowercase(),
                        title = step.title.ifBlank { action.trimEnd('.') },
                        action = action,
                        reason = step.reason
                    )
                }
            }
            val totalNotifications = if (eod.total_notifications > 0) {
                eod.total_notifications
            } else {
                eod.total
            }
            val callLogsCount = if (eod.call_logs_count > 0) {
                eod.call_logs_count
            } else {
                eod.call_log_count
            }
            EodSummaryUiModel(
                summary = eod.summary.ifBlank { eod.text }.ifBlank { local.summary },
                source = dto.summary_source?.takeIf { it.isNotBlank() }
                    ?: eod.source.ifBlank { "backend" },
                usedAi = dto.used_ai || eod.used_ai,
                date = dto.date.ifBlank { eod.date },
                totalNotifications = totalNotifications,
                unread = eod.unread,
                highPriority = eod.high_priority,
                callLogsCount = callLogsCount,
                nextSteps = remoteSteps.ifEmpty { local.nextSteps },
                fromRemote = true,
                message = null
            )
        } catch (error: Exception) {
            local.copy(
                message = "Backend unavailable (${error.message ?: "offline"}). Showing local EOD summary."
            )
        }
    }

    private suspend fun buildLocalEodSummary(callLogs: List<CallLogRequest>): EodSummaryUiModel {
        val dayStart = LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val today = dao.getAll().filter { it.receivedAt >= dayStart }
        val byCategory = today.groupingBy { it.category }.eachCount()
        val byPriority = today.groupingBy { it.priority }.eachCount()
        val unreadItems = today.filter { !it.isRead }
        val highPriority = byPriority["high"] ?: 0
        val missedCalls = callLogs.filter { it.direction?.contains("missed", ignoreCase = true) == true }

        val summary = if (today.isEmpty() && callLogs.isEmpty()) {
            "No notifications or call logs to summarize for today."
        } else {
            val parts = mutableListOf<String>()
            if (today.isNotEmpty()) {
                parts += "You received ${today.size} notification${if (today.size == 1) "" else "s"} today: " +
                    "$highPriority high priority and ${unreadItems.size} unread."
                val top = today.sortedWith(
                    compareBy<NotificationEntity> { priorityRank(it.priority) }
                        .thenByDescending { it.receivedAt }
                ).take(3).joinToString("; ") { "${it.title} from ${it.appName}" }
                if (top.isNotBlank()) parts += "Top items: $top."
            } else {
                parts += "No notifications were recorded today."
            }
            if (callLogs.isNotEmpty()) {
                val missedText = if (missedCalls.isNotEmpty()) ", including ${missedCalls.size} missed" else ""
                parts += "${callLogs.size} call log${if (callLogs.size == 1) "" else "s"} were included$missedText."
            }
            parts.joinToString(" ")
        }

        val steps = mutableListOf<NextStepUiModel>()
        missedCalls.take(3).forEach { call ->
            val contact = call.contact_name?.takeIf { it.isNotBlank() } ?: "unknown caller"
            steps += NextStepUiModel(
                priority = "high",
                title = "Return missed call to $contact",
                action = "Return missed call to $contact.",
                reason = "Missed call recorded recently."
            )
        }
        unreadItems.sortedWith(
            compareBy<NotificationEntity> { priorityRank(it.priority) }
                .thenByDescending { it.receivedAt }
        ).take(6).forEach { item ->
            if (item.priority == "low" && item.category in listOf("promotions", "system", "other")) {
                return@forEach
            }
            val action = when {
                item.priority == "high" && item.category == "finance" ->
                    "Review payment or finance alert: ${item.title} (${item.appName})."
                item.priority == "high" ->
                    "Review high-priority notification: ${item.title} (${item.appName})."
                item.category == "work" ->
                    "Follow up on work notification: ${item.title} (${item.appName})."
                item.category == "finance" ->
                    "Check finance notification: ${item.title} (${item.appName})."
                item.category == "social" ->
                    "Respond to message: ${item.title} (${item.appName})."
                else ->
                    "Review notification: ${item.title} (${item.appName})."
            }
            steps += NextStepUiModel(
                priority = item.priority,
                title = action.trimEnd('.'),
                action = action,
                reason = "${item.category} notification from ${item.appName}"
            )
        }
        val remainingUnread = unreadItems.size - steps.count { it.reason.contains("notification from") }
        if (remainingUnread > 0 && steps.size < 8) {
            steps += NextStepUiModel(
                priority = "low",
                title = "Review remaining unread notifications",
                action = "Review $remainingUnread remaining unread notification(s).",
                reason = "Unread notifications left at end of day."
            )
        }
        return EodSummaryUiModel(
            summary = summary,
            source = "local_computed",
            usedAi = false,
            date = LocalDate.now().toString(),
            totalNotifications = today.size,
            unread = unreadItems.size,
            highPriority = highPriority,
            callLogsCount = callLogs.size,
            nextSteps = steps.sortedBy { priorityRank(it.priority) }.take(8),
            fromRemote = false,
            message = null
        )
    }

    private fun priorityRank(priority: String?): Int = when (priority?.lowercase()) {
        "high" -> 0
        "medium" -> 1
        else -> 2
    }

    private suspend fun api(): CopilotApi {
        val baseUrl = settingsRepository.settings.first().backendUrl
        return apiProvider.api(baseUrl)
    }

    private fun isAllowed(appName: String, packageName: String, settings: AppSettings): Boolean {
        val candidates = listOf(appName, packageName).filter { it.isNotBlank() }
        fun matches(rule: String): Boolean =
            candidates.any { it.contains(rule, ignoreCase = true) }

        if (settings.blocklist.any(::matches)) return false
        if (settings.allowlist.isNotEmpty() && settings.allowlist.none(::matches)) return false
        return true
    }

    private fun parseMillis(raw: String?, fallback: Long = System.currentTimeMillis()): Long {
        if (raw.isNullOrBlank()) return fallback
        return try {
            Instant.parse(raw).toEpochMilli()
        } catch (_: Exception) {
            try {
                OffsetDateTime.parse(raw).toInstant().toEpochMilli()
            } catch (_: Exception) {
                try {
                    LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC).toEpochMilli()
                } catch (_: Exception) {
                    fallback
                }
            }
        }
    }
}
