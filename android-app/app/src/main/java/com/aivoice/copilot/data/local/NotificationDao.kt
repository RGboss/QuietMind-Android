package com.aivoice.copilot.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY receivedAt DESC")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Query("SELECT * FROM notifications ORDER BY receivedAt DESC")
    suspend fun getAll(): List<NotificationEntity>

    @Query("SELECT * FROM notifications WHERE localId = :localId LIMIT 1")
    suspend fun getById(localId: Long): NotificationEntity?

    @Query("SELECT * FROM notifications WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getByRemoteId(remoteId: Long): NotificationEntity?

    @Query("SELECT * FROM notifications WHERE dedupeKey = :dedupeKey LIMIT 1")
    suspend fun getByDedupeKey(dedupeKey: String): NotificationEntity?

    @Query("SELECT * FROM notifications WHERE syncState IN ('pending', 'failed') ORDER BY receivedAt ASC LIMIT :limit")
    suspend fun getPendingSync(limit: Int = 50): List<NotificationEntity>

    @Query("SELECT COUNT(*) FROM notifications WHERE syncState IN ('pending', 'failed')")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: NotificationEntity): Long

    @Update
    suspend fun update(entity: NotificationEntity)

    @Query(
        "UPDATE notifications SET remoteId = :remoteId, category = :category, " +
            "priority = :priority, classificationSource = :source, matchedKeywords = :keywords, " +
            "isRead = :isRead, syncState = 'synced', lastError = NULL WHERE localId = :localId"
    )
    suspend fun markSynced(
        localId: Long,
        remoteId: Long,
        category: String,
        priority: String,
        source: String,
        keywords: List<String>,
        isRead: Boolean
    )

    @Query("UPDATE notifications SET syncState = :state, lastError = :error WHERE localId = :localId")
    suspend fun markSyncState(localId: Long, state: String, error: String?)

    @Query("UPDATE notifications SET isRead = :isRead WHERE localId = :localId")
    suspend fun setRead(localId: Long, isRead: Boolean)

    @Query("UPDATE notifications SET replyDraft = :draft WHERE localId = :localId")
    suspend fun setReplyDraft(localId: Long, draft: String?)

    @Query("DELETE FROM notifications")
    suspend fun clearAll()
}
