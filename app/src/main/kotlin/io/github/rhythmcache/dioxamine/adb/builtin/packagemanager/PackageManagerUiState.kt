package io.github.rhythmcache.dioxamine.adb.builtin.packagemanager

import androidx.compose.runtime.Immutable

enum class AppFilter {
    ALL, USER, SYSTEM, DISABLED
}

@Immutable
data class PackageManagerUiState(
    val appList: List<AppPackageItem> = emptyList(),
    val isLoading: Boolean = false,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val selectedFilter: AppFilter = AppFilter.ALL,
    val filterDropdownExpanded: Boolean = false,
    val selectedAppForInfo: AppPackageItem? = null,
    val selectedAppForPermissions: AppPackageItem? = null,
    val selectedAppForUninstall: AppPackageItem? = null,
    val isPulling: Boolean = false,
    val hasPendingPull: Boolean = false,
    val activeOperation: PackageOperationProgress? = null,
    val canInstall: Boolean = false
) {
    val allCount: Int get() = appList.size
    val userCount: Int get() = appList.count { !it.isSystem }
    val systemCount: Int get() = appList.count { it.isSystem }
    val disabledCount: Int get() = appList.count { !it.isEnabled }

    val filteredApps: List<AppPackageItem>
        get() = appList.filter { app ->
            val matchesFilter = when (selectedFilter) {
                AppFilter.ALL -> true
                AppFilter.USER -> !app.isSystem
                AppFilter.SYSTEM -> app.isSystem
                AppFilter.DISABLED -> !app.isEnabled
            }
            val matchesSearch = searchQuery.isBlank() ||
                app.label.contains(searchQuery, ignoreCase = true) ||
                app.packageName.contains(searchQuery, ignoreCase = true)
            matchesFilter && matchesSearch
        }
}

sealed interface PackageManagerToast {
    val id: Long
    val isLong: Boolean

    data class Resource(
        override val id: Long,
        val resId: Int,
        val formatArgs: List<Any> = emptyList(),
        override val isLong: Boolean = false
    ) : PackageManagerToast

    data class Text(
        override val id: Long,
        val message: String,
        override val isLong: Boolean = true
    ) : PackageManagerToast
}

@Immutable
data class PackageManagerActions(
    val onBack: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onToggleSearchActive: () -> Unit,
    val onCloseSearch: () -> Unit,
    val onRefresh: () -> Unit,
    val onFilterDropdownExpandedChange: (Boolean) -> Unit,
    val onSelectFilter: (AppFilter) -> Unit,
    val onInstallClick: () -> Unit,
    val onEnableDisableApp: (AppPackageItem) -> Unit,
    val onForceStopApp: (AppPackageItem) -> Unit,
    val onPullApp: (AppPackageItem) -> Unit,
    val onRequestUninstallApp: (AppPackageItem) -> Unit,
    val onConfirmUninstallApp: (AppPackageItem) -> Unit,
    val onDismissUninstallDialog: () -> Unit,
    val onOpenPermissionsDialog: (AppPackageItem) -> Unit,
    val onDismissPermissionsDialog: () -> Unit,
    val onGrantPermission: (permissionName: String, command: String) -> Unit,
    val onOpenInfoDialog: (AppPackageItem) -> Unit,
    val onDismissInfoDialog: () -> Unit,
    val onOpenAppSettings: (AppPackageItem) -> Unit,
)
