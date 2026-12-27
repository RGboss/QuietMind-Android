package com.aivoice.copilot.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "screened_calls")
data class ScreenedCallEntity(
    @PrimaryKey(autoGenerate = true)
    val localId: Long = 0,
    val callerNumber: String,
    val callerName: String,
    val screeningAction: String,
    val riskLevel: String,
    val suggestedReply: String = "",
    val reason: String? = null,
    val screenedAt: Long = System.currentTimeMillis()
)
