package com.aivoice.copilot.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [NotificationEntity::class, ScreenedCallEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class CopilotDatabase : RoomDatabase() {
    abstract fun notificationDao(): NotificationDao
    abstract fun screenedCallDao(): ScreenedCallDao

    companion object {
        @Volatile
        private var instance: CopilotDatabase? = null

        fun getInstance(context: Context): CopilotDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CopilotDatabase::class.java,
                    "copilot.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
        }
    }
}
