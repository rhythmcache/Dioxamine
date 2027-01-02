package io.github.rhythmcache.dioxamine

import android.app.Application
import io.github.rhythmcache.dioxamine.core.AppLogger
import io.github.rhythmcache.dioxamine.settings.SettingsPreferencesStore

class DioxamineApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val settingsStore = SettingsPreferencesStore.getInstance(this)
        AppLogger.enabled = settingsStore.state.value.loggingEnabled
        AppLogger.init(this)
    }
}
