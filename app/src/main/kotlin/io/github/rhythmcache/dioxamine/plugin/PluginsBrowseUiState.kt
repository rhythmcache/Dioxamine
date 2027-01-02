package io.github.rhythmcache.dioxamine.plugin

import androidx.compose.runtime.Immutable

@Immutable
data class PluginsBrowseUiState(
    val installedPlugins: List<PluginManifest> = emptyList(),
    val feedData: CachedPluginFeed? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val errorUseDefault: Boolean = false,
    val searchQuery: String = "",
    val selectedDetailPlugin: PluginIndexItem? = null,
    val installingPluginIds: Set<String> = emptySet(),
)

sealed interface PluginsBrowseToast {
    data object Refreshed : PluginsBrowseToast
    data class RefreshFailed(val message: String?) : PluginsBrowseToast
    data class InstallSuccess(val name: String) : PluginsBrowseToast
    data class UpdateSuccess(val name: String, val version: String) : PluginsBrowseToast
    data object UpdateRejected : PluginsBrowseToast
    data class InstallError(val message: String) : PluginsBrowseToast
}

@Immutable
data class PluginsBrowseActions(
    val onRefresh: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onSelectDetailPlugin: (PluginIndexItem?) -> Unit,
    val onInstallPlugin: (PluginIndexItem) -> Unit,
    val onOpenUrl: (String) -> Unit,
)
