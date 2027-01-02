package io.github.rhythmcache.dioxamine.plugin

import androidx.compose.runtime.Immutable
import java.io.File

@Immutable
data class PluginPermissionEntry(
    val permission: PluginPermission,
    val policy: PermissionPolicy,
    val isSessionGranted: Boolean,
    val isSessionDenied: Boolean,
)

@Immutable
data class PluginsTabUiState(
    val selectedTopTab: PluginTopTab = PluginTopTab.INSTALLED,
    val installedPlugins: List<PluginManifest> = emptyList(),
    val availableUpdates: Map<String, PluginUpdateInfo> = emptyMap(),
    val updatingPluginIds: Set<String> = emptySet(),
    val pluginsDir: File? = null,
    val infoDialogManifest: PluginManifest? = null,
    val permissionsDialogManifest: PluginManifest? = null,
    val permissionDialogEntries: List<PluginPermissionEntry> = emptyList(),
    val uninstallConfirmManifest: PluginManifest? = null,
    val feedData: CachedPluginFeed? = null,
    val isLoadingBrowse: Boolean = false,
    val isRefreshingBrowse: Boolean = false,
    val browseError: String? = null,
    val browseErrorUseDefault: Boolean = false,
    val searchQuery: String = "",
    val selectedDetailPlugin: PluginIndexItem? = null,
    val installingPluginIds: Set<String> = emptySet(),
)

sealed interface PluginsTabToast {
    data class InstallSuccess(val name: String) : PluginsTabToast
    data class UpdateSuccess(val name: String, val version: String) : PluginsTabToast
    data object UpdateRejected : PluginsTabToast
    data class InstallError(val message: String) : PluginsTabToast
    data class Uninstalled(val name: String) : PluginsTabToast
    data object BrowseRefreshed : PluginsTabToast
    data class BrowseRefreshFailed(val message: String?) : PluginsTabToast
}

@Immutable
data class PluginsTabActions(
    val onSelectTopTab: (PluginTopTab) -> Unit,
    val onOpenPlugin: (String) -> Unit,
    val onPickZipClick: () -> Unit,
    val onUpdatePlugin: (PluginManifest, PluginUpdateInfo) -> Unit,
    val onShowInfoDialog: (PluginManifest?) -> Unit,
    val onShowPermissionsDialog: (PluginManifest?) -> Unit,
    val onShowUninstallConfirm: (PluginManifest?) -> Unit,
    val onConfirmUninstall: (PluginManifest) -> Unit,
    val onSetPermissionPolicy: (pluginId: String, permission: PluginPermission, policy: PermissionPolicy) -> Unit,
    val onResetSessionPermission: (pluginId: String, permission: PluginPermission) -> Unit,
    val onRefreshBrowse: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onSelectDetailPlugin: (PluginIndexItem?) -> Unit,
    val onInstallOnlinePlugin: (PluginIndexItem) -> Unit,
    val onOpenUrl: (String) -> Unit,
)
