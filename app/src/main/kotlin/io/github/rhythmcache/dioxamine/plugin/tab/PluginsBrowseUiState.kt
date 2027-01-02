package io.github.rhythmcache.dioxamine.plugin.tab


import io.github.rhythmcache.dioxamine.plugin.PluginBusyOperation
import io.github.rhythmcache.dioxamine.plugin.data.CachedPluginFeed
import io.github.rhythmcache.dioxamine.plugin.data.PluginIndexItem
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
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
    val busyPluginOps: Map<String, PluginBusyOperation> = emptyMap(),
)

sealed interface PluginsBrowseToast {
    data object Refreshed : PluginsBrowseToast
    data class RefreshFailed(val message: String?) : PluginsBrowseToast
}

@Immutable
data class PluginsBrowseActions(
    val onRefresh: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onSelectDetailPlugin: (PluginIndexItem?) -> Unit,
    val onInstallPlugin: (PluginIndexItem) -> Unit,
    val onOpenUrl: (String) -> Unit,
)
