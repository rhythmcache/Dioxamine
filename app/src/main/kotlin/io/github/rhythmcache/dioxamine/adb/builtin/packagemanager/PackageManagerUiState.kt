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
    val hasPendingPull: Boolean = false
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
