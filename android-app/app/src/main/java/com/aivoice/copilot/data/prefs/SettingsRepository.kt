package com.aivoice.copilot.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "copilot_settings")

const val DEFAULT_BACKEND_URL = "http://127.0.0.1:8004"
const val DEFAULT_EOD_SUMMARY_TIME = "20:00"

data class AppSettings(
    val backendUrl: String = DEFAULT_BACKEND_URL,
    val allowlist: Set<String> = emptySet(),
    val blocklist: Set<String> = emptySet(),
    val localOnly: Boolean = false,
    val autoSync: Boolean = true,
    val muted: Boolean = false,
    val eodSummaryTime: String = DEFAULT_EOD_SUMMARY_TIME,
    val callScreeningEnabled: Boolean = true
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val backendUrl = stringPreferencesKey("backend_url")
        val allowlist = stringPreferencesKey("allowlist")
        val blocklist = stringPreferencesKey("blocklist")
        val localOnly = booleanPreferencesKey("local_only")
        val autoSync = booleanPreferencesKey("auto_sync")
        val muted = booleanPreferencesKey("muted")
        val eodSummaryTime = stringPreferencesKey("eod_summary_time")
        val callScreeningEnabled = booleanPreferencesKey("call_screening_enabled")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            backendUrl = prefs[Keys.backendUrl]?.takeIf { it.isNotBlank() } ?: DEFAULT_BACKEND_URL,
            allowlist = parseRuleText(prefs[Keys.allowlist].orEmpty()),
            blocklist = parseRuleText(prefs[Keys.blocklist].orEmpty()),
            localOnly = prefs[Keys.localOnly] ?: false,
            autoSync = prefs[Keys.autoSync] ?: true,
            muted = prefs[Keys.muted] ?: false,
            eodSummaryTime = normalizeTime(prefs[Keys.eodSummaryTime] ?: DEFAULT_EOD_SUMMARY_TIME),
            callScreeningEnabled = prefs[Keys.callScreeningEnabled] ?: true
        )
    }

    suspend fun setBackendUrl(url: String) {
        context.dataStore.edit { it[Keys.backendUrl] = url.trim().ifBlank { DEFAULT_BACKEND_URL } }
    }

    suspend fun setAllowlist(entries: Collection<String>) {
        context.dataStore.edit { it[Keys.allowlist] = formatRuleText(entries) }
    }

    suspend fun setBlocklist(entries: Collection<String>) {
        context.dataStore.edit { it[Keys.blocklist] = formatRuleText(entries) }
    }

    suspend fun setLocalOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.localOnly] = enabled }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        context.dataStore.edit { it[Keys.autoSync] = enabled }
    }

    suspend fun setMuted(enabled: Boolean) {
        context.dataStore.edit { it[Keys.muted] = enabled }
    }

    suspend fun setCallScreeningEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.callScreeningEnabled] = enabled }
    }

    suspend fun setEodSummaryTime(time: String) {
        context.dataStore.edit {
            it[Keys.eodSummaryTime] = normalizeTime(time)
        }
    }

    companion object {
        private val TIME_PATTERN = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

        fun isValidTime(time: String): Boolean = TIME_PATTERN.matches(time.trim())

        fun normalizeTime(time: String): String {
            val trimmed = time.trim()
            return if (isValidTime(trimmed)) trimmed else DEFAULT_EOD_SUMMARY_TIME
        }

        fun parseRuleText(text: String): Set<String> {
            return text.split(',', '\n', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { it.lowercase() }
                .toSet()
        }

        private fun formatRuleText(entries: Collection<String>): String {
            return entries.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
        }
    }
}
