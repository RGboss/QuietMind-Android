package com.aivoice.copilot.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScreenedCallDao {
    @Query("SELECT * FROM screened_calls ORDER BY screenedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<ScreenedCallEntity>>

    @Query("SELECT * FROM screened_calls ORDER BY screenedAt DESC")
    suspend fun getAll(): List<ScreenedCallEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: ScreenedCallEntity): Long

    @Query("DELETE FROM screened_calls")
    suspend fun clearAll()
}
