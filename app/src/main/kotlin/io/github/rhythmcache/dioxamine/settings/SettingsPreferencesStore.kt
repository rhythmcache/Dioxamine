package io.github.rhythmcache.dioxamine.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import io.github.rhythmcache.dioxamine.core.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class SettingsPrefState(
    val themeMode: AppTheme = AppTheme.SYSTEM,
    val useMonet: Boolean = false,
    val loggingEnabled: Boolean = true,
    val allowCustomValues: Boolean = false,
    val autoRecord: Boolean = false,
    val keepAlive: Boolean = false,
    val detectLocalhost: Boolean = true,
    val autoConnectLocalhost: Boolean = false,
    val pluginWebViewDebug: Boolean = false,
)

class SettingsPreferencesStore internal constructor(
    private val prefs: SharedPreferences,
) {
    private val _state = MutableStateFlow(readFromPrefs())
    val state: StateFlow<SettingsPrefState> = _state.asStateFlow()

    // Strong reference required: SharedPreferences holds listeners weakly.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _state.value = readFromPrefs()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun readFromPrefs(): SettingsPrefState = SettingsPrefState(
        themeMode = runCatching {
            AppTheme.valueOf(prefs.getString(KEY_THEME_MODE, DEFAULT_THEME_MODE) ?: DEFAULT_THEME_MODE)
        }.getOrDefault(AppTheme.SYSTEM),
        useMonet = prefs.getBoolean(KEY_USE_MONET, false),
        loggingEnabled = prefs.getBoolean(KEY_APP_LOGGING_ENABLED, true),
        allowCustomValues = prefs.getBoolean(KEY_SCRCPY_ALLOW_CUSTOM_VALUES, false),
        autoRecord = prefs.getBoolean(KEY_SCRCPY_AUTO_RECORD, false),
        keepAlive = prefs.getBoolean(KEY_KEEP_ALIVE_ENABLED, false),
        detectLocalhost = prefs.getBoolean(KEY_ADB_DETECT_LOCALHOST, true),
        autoConnectLocalhost = prefs.getBoolean(KEY_ADB_AUTOCONNECT_LOCALHOST, false),
        pluginWebViewDebug = prefs.getBoolean(KEY_PLUGIN_WEBVIEW_DEBUG, false),
    )

    fun setThemeMode(mode: AppTheme) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun setUseMonet(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_MONET, enabled).apply()
    }

    fun setLoggingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOGGING_ENABLED, enabled).apply()
    }

    fun setAllowCustomValues(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCRCPY_ALLOW_CUSTOM_VALUES, enabled).apply()
    }

    fun setAutoRecord(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCRCPY_AUTO_RECORD, enabled).apply()
    }

    fun setKeepAlive(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_ALIVE_ENABLED, enabled).apply()
    }

    fun setDetectLocalhost(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ADB_DETECT_LOCALHOST, enabled).apply()
    }

    fun setAutoConnectLocalhost(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ADB_AUTOCONNECT_LOCALHOST, enabled).apply()
    }

    fun setPluginWebViewDebug(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PLUGIN_WEBVIEW_DEBUG, enabled).apply()
    }

    companion object {
        const val PREFS_NAME = "settings"
        const val KEY_THEME_MODE = "theme_mode"
        const val DEFAULT_THEME_MODE = "SYSTEM"
        const val KEY_USE_MONET = "use_monet"
        const val KEY_APP_LOGGING_ENABLED = "app_logging_enabled"
        const val KEY_SCRCPY_ALLOW_CUSTOM_VALUES = "scrcpy_allow_custom_values"
        const val KEY_SCRCPY_AUTO_RECORD = "scrcpy_auto_record"
        const val KEY_KEEP_ALIVE_ENABLED = "keep_alive_enabled"
        const val KEY_ADB_DETECT_LOCALHOST = "adb_detect_localhost"
        const val KEY_ADB_AUTOCONNECT_LOCALHOST = "adb_autoconnect_localhost"
        const val KEY_PLUGIN_WEBVIEW_DEBUG = "plugin_webview_debug"

        @Volatile
        private var instance: SettingsPreferencesStore? = null

        fun getInstance(context: Context): SettingsPreferencesStore {
            return instance ?: synchronized(this) {
                instance ?: SettingsPreferencesStore(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
        }
    }
}
