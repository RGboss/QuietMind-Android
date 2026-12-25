package com.aivoice.copilot

import android.app.Application
import com.aivoice.copilot.data.local.CopilotDatabase
import com.aivoice.copilot.data.prefs.SettingsRepository
import com.aivoice.copilot.data.remote.ApiProvider
import com.aivoice.copilot.data.repository.NotificationRepository

class AppContainer(application: Application) {
    val database: CopilotDatabase = CopilotDatabase.getInstance(application)
    val settingsRepository: SettingsRepository = SettingsRepository(application)
    val apiProvider: ApiProvider = ApiProvider()
    val notificationRepository: NotificationRepository = NotificationRepository(
        dao = database.notificationDao(),
        settingsRepository = settingsRepository,
        apiProvider = apiProvider
    )
}

class CopilotApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
