package com.aivoice.copilot.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object SyncState {
    const val PENDING = "pending"
    const val SYNCED = "synced"
    const val FAILED = "failed"
    const val LOCAL_ONLY = "local_only"
}

@Entity(
    tableName = "notifications",
    indices = [
        Index(value = ["dedupeKey"], unique = true),
        Index(value = ["remoteId"]),
        Index(value = ["receivedAt"])
    ]
)
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true)
    val localId: Long = 0,
    val remoteId: Long? = null,
    val dedupeKey: String,
    val packageName: String = "",
    val appName: String,
    val title: String,
    val body: String = "",
    val category: String = "other",
    val priority: String = "low",
    val classificationSource: String = "local_pending",
    val matchedKeywords: List<String> = emptyList(),
    val receivedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val syncState: String = SyncState.PENDING,
    val replyDraft: String? = null,
    val lastError: String? = null
)
