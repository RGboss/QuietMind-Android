package com.aivoice.copilot.data.calllog

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import com.aivoice.copilot.data.remote.CallLogRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

object CallLogReader {
    private const val MAX_RECENT_CALLS = 20
    private const val RECENT_WINDOW_MILLIS = 24L * 60L * 60L * 1000L

    fun hasPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun readRecentCalls(context: Context): List<CallLogRequest> {
        if (!hasPermission(context)) return emptyList()
        return withContext(Dispatchers.IO) {
            val results = mutableListOf<CallLogRequest>()
            val since = System.currentTimeMillis() - RECENT_WINDOW_MILLIS
            val projection = arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION
            )
            try {
                context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    projection,
                    "${CallLog.Calls.DATE} >= ?",
                    arrayOf(since.toString()),
                    "${CallLog.Calls.DATE} DESC"
                )?.use { cursor ->
                    val numberIndex = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                    val nameIndex = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                    val typeIndex = cursor.getColumnIndex(CallLog.Calls.TYPE)
                    val dateIndex = cursor.getColumnIndex(CallLog.Calls.DATE)
                    val durationIndex = cursor.getColumnIndex(CallLog.Calls.DURATION)
                    while (cursor.moveToNext() && results.size < MAX_RECENT_CALLS) {
                        val number = if (numberIndex >= 0) cursor.getString(numberIndex) else null
                        val cachedName = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                        val type = if (typeIndex >= 0) cursor.getInt(typeIndex) else 0
                        val date = if (dateIndex >= 0) cursor.getLong(dateIndex) else System.currentTimeMillis()
                        val durationSeconds = if (durationIndex >= 0) cursor.getLong(durationIndex) / 1000L else 0L
                        val direction = when (type) {
                            CallLog.Calls.INCOMING_TYPE -> "incoming"
                            CallLog.Calls.OUTGOING_TYPE -> "outgoing"
                            CallLog.Calls.MISSED_TYPE -> "missed"
                            CallLog.Calls.VOICEMAIL_TYPE -> "voicemail"
                            CallLog.Calls.REJECTED_TYPE -> "rejected"
                            CallLog.Calls.BLOCKED_TYPE -> "blocked"
                            else -> "unknown"
                        }
                        val contact = cachedName?.takeIf { it.isNotBlank() }
                            ?: number?.takeIf { it.isNotBlank() }
                            ?: "Unknown caller"
                        results += CallLogRequest(
                            contact_name = contact,
                            phone_number = number,
                            direction = direction,
                            duration_seconds = durationSeconds,
                            timestamp = Instant.ofEpochMilli(date).toString()
                        )
                    }
                }
            } catch (_: SecurityException) {
                return@withContext emptyList()
            } catch (_: Exception) {
                return@withContext emptyList()
            }
            results
        }
    }
}
