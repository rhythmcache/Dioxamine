package io.github.rhythmcache.dioxamine.settings

import androidx.compose.runtime.Immutable
import io.github.rhythmcache.dioxamine.core.AppReleaseInfo
import io.github.rhythmcache.dioxamine.core.AppTheme
import io.github.rhythmcache.dioxamine.plugin.permissions.PermissionPolicy
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission
import io.github.rhythmcache.dioxamine.plugin.tab.PluginPermissionEntry

@Immutable
data class SettingsUiState(
    val prefs: SettingsPrefState = SettingsPrefState(),
    val installedPlugins: List<PluginManifest> = emptyList(),
    val pluginPermissions: Map<String, List<PluginPermissionEntry>> = emptyMap(),
    val showPluginPermissionsDialog: Boolean = false,
    val showRegenDialog: Boolean = false,
    val showClearLogsDialog: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val updateDialogRelease: AppReleaseInfo? = null,
)

sealed interface SettingsToast {
    data object KeyExported : SettingsToast
    data object LogsExported : SettingsToast
    data object LogsCleared : SettingsToast
    data class ExportFailed(val message: String) : SettingsToast
    data object UpdateChecking : SettingsToast
    data object UpdateAlreadyLatest : SettingsToast
    data class UpdateCheckFailed(val message: String?) : SettingsToast
    data object NotificationPermissionDenied : SettingsToast
    data object BatteryOptDenied : SettingsToast
}

@Immutable
data class SettingsActions(
    val onSetThemeMode: (AppTheme) -> Unit,
    val onSetUseMonet: (Boolean) -> Unit,
    val onSelectLanguageTag: (String?) -> Unit,
    val onImportKeyClick: () -> Unit,
    val onExportKeyClick: () -> Unit,
    val onShowRegenDialog: (Boolean) -> Unit,
    val onConfirmRegenKey: () -> Unit,
    val onSetDetectLocalhost: (Boolean) -> Unit,
    val onSetAutoConnectLocalhost: (Boolean) -> Unit,
    val onSetKeepAlive: (Boolean) -> Unit,
    val onSetAllowCustomValues: (Boolean) -> Unit,
    val onSetAutoRecord: (Boolean) -> Unit,
    val onSetLoggingEnabled: (Boolean) -> Unit,
    val onExportLogsClick: () -> Unit,
    val onShowClearLogsDialog: (Boolean) -> Unit,
    val onConfirmClearLogs: () -> Unit,
    val onSetPluginWebViewDebug: (Boolean) -> Unit,
    val onShowPluginPermissionsDialog: (Boolean) -> Unit,
    val onSetPluginPermissionPolicy: (pluginId: String, permission: PluginPermission, policy: PermissionPolicy) -> Unit,
    val onResetAllPluginPermissions: () -> Unit,
    val onCheckForUpdates: () -> Unit,
    val onDismissUpdateDialog: () -> Unit,
    val onOpenUrl: (String) -> Unit,
)
