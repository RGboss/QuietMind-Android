package com.aivoice.copilot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aivoice.copilot.CopilotApplication
import com.aivoice.copilot.data.calllog.CallLogReader
import com.aivoice.copilot.data.local.NotificationEntity
import com.aivoice.copilot.data.local.ScreenedCallEntity
import com.aivoice.copilot.data.prefs.AppSettings
import com.aivoice.copilot.data.prefs.SettingsRepository
import com.aivoice.copilot.data.remote.ApiProvider
import com.aivoice.copilot.data.repository.DigestFilters
import com.aivoice.copilot.data.repository.DigestUiModel
import com.aivoice.copilot.data.repository.EodSummaryUiModel
import com.aivoice.copilot.notifications.EodSummaryScheduler
import com.aivoice.copilot.voice.SpeechUiState
import com.aivoice.copilot.voice.VoiceRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HealthUiState(
    val checking: Boolean = false,
    val ok: Boolean? = null,
    val message: String? = null
)

data class VoiceQueryState(
    val loading: Boolean = false,
    val lastQuery: String? = null,
    val response: String? = null,
    val intent: String? = null,
    val notifications: List<NotificationEntity> = emptyList(),
    val error: String? = null
)

data class ReplyDraftState(
    val loading: Boolean = false,
    val draft: String? = null,
    val source: String? = null,
    val tone: String = "professional",
    val usedAi: Boolean = false,
    val message: String? = null
)

class CopilotViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as CopilotApplication).container
    private val repository = container.notificationRepository
    private val settingsRepository = container.settingsRepository
    private val callScreeningRepository = container.callScreeningRepository
    private val speechRecognizer = VoiceRecognizer(application)

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val notifications: StateFlow<List<NotificationEntity>> = repository.observeNotifications()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pendingCount: StateFlow<Int> = repository.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val screenedCalls: StateFlow<List<ScreenedCallEntity>> =
        callScreeningRepository.observeScreenedCalls()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val speechState: StateFlow<SpeechUiState> = speechRecognizer.state

    private val _digest = MutableStateFlow(DigestUiModel())
    val digest: StateFlow<DigestUiModel> = _digest

    private val _digestFilters = MutableStateFlow(DigestFilters())
    val digestFilters: StateFlow<DigestFilters> = _digestFilters

    private val _digestLoading = MutableStateFlow(false)
    val digestLoading: StateFlow<Boolean> = _digestLoading

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage

    private val _health = MutableStateFlow(HealthUiState())
    val health: StateFlow<HealthUiState> = _health

    private val _voice = MutableStateFlow(VoiceQueryState())
    val voice: StateFlow<VoiceQueryState> = _voice

    private val _draftTarget = MutableStateFlow<NotificationEntity?>(null)
    val draftTarget: StateFlow<NotificationEntity?> = _draftTarget

    private val _draftState = MutableStateFlow(ReplyDraftState())
    val draftState: StateFlow<ReplyDraftState> = _draftState

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    private val _eodSummary = MutableStateFlow(EodSummaryUiModel())
    val eodSummary: StateFlow<EodSummaryUiModel> = _eodSummary

    private val _eodLoading = MutableStateFlow(false)
    val eodLoading: StateFlow<Boolean> = _eodLoading

    init {
        viewModelScope.launch {
            _digest.value = repository.getDigest(_digestFilters.value, remoteRefresh = false)
            repository.observeNotifications().collect {
                if (!_digest.value.fromRemote) {
                    _digest.value = repository.getDigest(_digestFilters.value, remoteRefresh = false)
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { current ->
                if (current.localOnly && _digest.value.fromRemote) {
                    refreshDigest(remoteRefresh = false)
                }
            }
        }
    }

    fun refreshDigest(remoteRefresh: Boolean = true) {
        viewModelScope.launch {
            _digestLoading.value = true
            val filters = _digestFilters.value
            val useRemote = remoteRefresh && !settings.value.localOnly
            _digest.value = repository.getDigest(filters, useRemote)
            _digestLoading.value = false
        }
    }

    fun setCategoryFilter(category: String?) {
        _digestFilters.value = _digestFilters.value.copy(category = category)
        refreshDigest()
    }

    fun setPriorityFilter(priority: String?) {
        _digestFilters.value = _digestFilters.value.copy(priority = priority)
        refreshDigest()
    }

    fun setAppFilter(appName: String?) {
        _digestFilters.value = _digestFilters.value.copy(appName = appName?.trim()?.ifBlank { null })
        refreshDigest()
    }

    fun setUnreadOnly(unreadOnly: Boolean) {
        _digestFilters.value = _digestFilters.value.copy(unreadOnly = unreadOnly)
        refreshDigest()
    }

    fun clearFilters() {
        _digestFilters.value = DigestFilters()
        refreshDigest()
    }

    fun syncNow() {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            val result = repository.syncPending()
            _syncMessage.value = result.describe()
            _syncing.value = false
            refreshDigest(remoteRefresh = true)
        }
    }

    fun clearSyncMessage() {
        _syncMessage.value = null
    }

    fun checkHealth() {
        viewModelScope.launch {
            _health.value = HealthUiState(checking = true)
            val (ok, message) = repository.checkHealth()
            _health.value = HealthUiState(checking = false, ok = ok, message = message)
        }
    }

    fun refreshEodSummary() {
        if (_eodLoading.value) return
        viewModelScope.launch {
            _eodLoading.value = true
            try {
                val app = getApplication<Application>()
                val currentSettings = settingsRepository.settings.first()
                val callLogs = if (CallLogReader.hasPermission(app)) {
                    CallLogReader.readRecentCalls(app)
                } else {
                    emptyList()
                }
                _eodSummary.value = repository.getEodSummary(
                    callLogs = callLogs,
                    remoteRefresh = !currentSettings.localOnly
                )
            } finally {
                _eodLoading.value = false
            }
        }
    }

    fun saveEodSummaryTime(raw: String): Boolean {
        val trimmed = raw.trim()
        if (!SettingsRepository.isValidTime(trimmed)) {
            _notice.value = "Enter time as HH:mm (24-hour), e.g. 20:00."
            return false
        }
        val normalized = SettingsRepository.normalizeTime(trimmed)
        viewModelScope.launch {
            settingsRepository.setEodSummaryTime(normalized)
            EodSummaryScheduler.schedule(getApplication(), normalized)
            _notice.value = "EOD summary scheduled daily at $normalized."
            refreshEodSummary()
        }
        return true
    }

    fun openDraft(notification: NotificationEntity) {
        _draftTarget.value = notification
        _draftState.value = ReplyDraftState(draft = notification.replyDraft)
    }

    fun closeDraft() {
        _draftTarget.value = null
        _draftState.value = ReplyDraftState()
    }

    fun generateReplyDraft(tone: String, context: String, instructions: String) {
        val target = _draftTarget.value ?: return
        viewModelScope.launch {
            _draftState.value = ReplyDraftState(loading = true, tone = tone)
            val outcome = repository.generateReplyDraft(target, tone, context, instructions)
            _draftState.value = ReplyDraftState(
                loading = false,
                draft = outcome.draft,
                source = outcome.source,
                tone = outcome.tone,
                usedAi = outcome.usedAi,
                message = outcome.message
            )
        }
    }

    fun updateDraftText(text: String) {
        _draftState.value = _draftState.value.copy(draft = text)
    }

    fun saveDraftText() {
        val target = _draftTarget.value ?: return
        val draft = _draftState.value.draft ?: return
        viewModelScope.launch {
            repository.saveDraftText(target.localId, draft)
            _draftState.value = _draftState.value.copy(message = "Draft saved locally.")
        }
    }

    fun setRead(notification: NotificationEntity, isRead: Boolean) {
        viewModelScope.launch {
            repository.markRead(notification.localId, isRead)
        }
    }

    fun startListening() {
        speechRecognizer.startListening { text -> submitVoiceQuery(text) }
    }

    fun stopListening() {
        speechRecognizer.stopListening()
    }

    fun resetSpeech() {
        speechRecognizer.reset()
    }

    fun reportSpeechError(message: String) {
        speechRecognizer.setError(message)
    }

    fun submitVoiceQuery(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _voice.value = VoiceQueryState(loading = true, lastQuery = trimmed)
            val outcome = repository.runVoiceCommand(trimmed)
            _voice.value = VoiceQueryState(
                loading = false,
                lastQuery = trimmed,
                response = outcome.spokenResponse,
                intent = outcome.intent,
                notifications = outcome.notifications,
                error = outcome.error
            )
        }
    }

    fun clearVoiceQuery() {
        _voice.value = VoiceQueryState()
        speechRecognizer.reset()
    }

    fun saveBackendUrl(raw: String): Boolean {
        if (!ApiProvider.isValidBaseUrl(raw)) {
            _notice.value = "Enter a valid backend URL, e.g. http://127.0.0.1:8004"
            return false
        }
        val normalized = ApiProvider.normalizeBaseUrl(raw).removeSuffix("/")
        viewModelScope.launch {
            settingsRepository.setBackendUrl(normalized)
            _health.value = HealthUiState()
            _notice.value = "Backend URL saved."
        }
        return true
    }

    fun saveAllowlist(text: String) {
        viewModelScope.launch {
            settingsRepository.setAllowlist(SettingsRepository.parseRuleText(text))
            _notice.value = "Allowlist saved."
        }
    }

    fun saveBlocklist(text: String) {
        viewModelScope.launch {
            settingsRepository.setBlocklist(SettingsRepository.parseRuleText(text))
            _notice.value = "Blocklist saved."
        }
    }

    fun savePrivacyLists(allowText: String, blockText: String) {
        viewModelScope.launch {
            settingsRepository.setAllowlist(SettingsRepository.parseRuleText(allowText))
            settingsRepository.setBlocklist(SettingsRepository.parseRuleText(blockText))
            _notice.value = "Privacy lists saved."
        }
    }

    fun setLocalOnly(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLocalOnly(enabled)
            _notice.value = if (enabled) {
                "Local-only mode enabled: notifications stay on this device."
            } else {
                "Local-only mode disabled: notifications may sync to the backend."
            }
            refreshDigest(remoteRefresh = !enabled)
            refreshEodSummary()
        }
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoSync(enabled)
            _notice.value = if (enabled) "Auto-sync enabled." else "Auto-sync disabled."
        }
    }

    fun setMuted(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setMuted(enabled)
            _notice.value = if (enabled) "Notification capture paused." else "Notification capture resumed."
        }
    }

    fun setCallScreeningEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setCallScreeningEnabled(enabled)
            _notice.value = if (enabled) {
                "Call Screening enabled."
            } else {
                "Call Screening disabled."
            }
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    override fun onCleared() {
        speechRecognizer.destroy()
        super.onCleared()
    }
}
