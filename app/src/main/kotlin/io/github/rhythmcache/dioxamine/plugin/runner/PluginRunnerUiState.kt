package io.github.rhythmcache.dioxamine.plugin.runner


import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import androidx.compose.runtime.Immutable

@Immutable
data class PluginRunnerUiState(
    val pluginId: String = "",
    val manifest: PluginManifest? = null,
    val isFullScreen: Boolean = false,
    val interceptBackButton: Boolean = false,
    val interceptVolumeButtons: Boolean = false,
)

sealed interface PluginRunnerEvent {
    data class ShowToast(val resId: Int) : PluginRunnerEvent
    data object WebViewGoBack : PluginRunnerEvent
    data object ClosePlugin : PluginRunnerEvent
}

@Immutable
data class PluginRunnerActions(
    val onBackClick: () -> Unit,
)
