package io.github.rhythmcache.dioxamine.plugin.tab


import io.github.rhythmcache.dioxamine.plugin.PluginBusyOperation
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.data.PluginUpdateInfo
import io.github.rhythmcache.dioxamine.plugin.permissions.PermissionPolicy
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission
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
    val busyPluginOps: Map<String, PluginBusyOperation> = emptyMap(),
    val isInstallingZip: Boolean = false,
    val pluginsDir: File? = null,
    val infoDialogManifest: PluginManifest? = null,
    val infoDialogDirSizeBytes: Long? = null,
    val permissionsDialogManifest: PluginManifest? = null,
    val permissionDialogEntries: List<PluginPermissionEntry> = emptyList(),
    val uninstallConfirmManifest: PluginManifest? = null,
)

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
    val onOpenUrl: (String) -> Unit,
)
