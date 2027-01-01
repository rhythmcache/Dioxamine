package io.github.rhythmcache.dioxamine.scrcpy

import androidx.compose.runtime.Immutable

internal enum class ScrcpyTab {
    CONFIGURATOR,
    LOGS,
    RECORDINGS
}

@Immutable
internal data class ScrcpyScreenUiState(
    val selectedTab: ScrcpyTab = ScrcpyTab.CONFIGURATOR,
    val isFullScreen: Boolean = false,
    val config: ScrcpyConfig = ScrcpyConfig(),
    val rememberSettings: Boolean = false,
    val allowCustomValues: Boolean = false,
    val customMaxSizes: List<Int> = emptyList(),
    val customFps: List<Int> = emptyList(),
    val customBitrates: List<Int> = emptyList(),
    val customAudioBitrates: List<Int> = emptyList(),
    val customDpis: List<Int> = emptyList(),
    val activeAddDialog: AddCustomDialogType? = null,
    val dialogInputValue: String = "",
    val dialogErrorUseInvalidNum: Boolean = false
)

internal sealed interface ScrcpyScreenToast {
    val id: Long

    data class Resource(
        override val id: Long,
        val resId: Int
    ) : ScrcpyScreenToast
}
