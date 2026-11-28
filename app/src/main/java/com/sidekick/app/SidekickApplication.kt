package com.sidekick.app

import android.app.Application
import com.sidekick.app.ai.GeminiApiClient
import com.sidekick.app.data.BlockedAppsRepository
import com.sidekick.app.data.SecurePreferences
import com.sidekick.app.data.SidekickPreferences
import com.sidekick.app.skills.SkillRegistry

class SidekickApplication : Application() {

    lateinit var securePreferences: SecurePreferences
        private set

    lateinit var sidekickPreferences: SidekickPreferences
        private set

    lateinit var blockedAppsRepository: BlockedAppsRepository
        private set

    lateinit var skillRegistry: SkillRegistry
        private set

    lateinit var geminiApiClient: GeminiApiClient
        private set

    lateinit var gitHubReleaseClient: com.sidekick.app.update.GitHubReleaseClient
        private set

    override fun onCreate() {
        super.onCreate()
        securePreferences = SecurePreferences(this)
        sidekickPreferences = SidekickPreferences(this)
        blockedAppsRepository = BlockedAppsRepository(this)
        skillRegistry = SkillRegistry()
        geminiApiClient = GeminiApiClient()
        gitHubReleaseClient = com.sidekick.app.update.GitHubReleaseClient()

        if (sidekickPreferences.autoCheckUpdates) {
            com.sidekick.app.update.UpdateCheckWorker.schedule(this)
        }
    }
}
