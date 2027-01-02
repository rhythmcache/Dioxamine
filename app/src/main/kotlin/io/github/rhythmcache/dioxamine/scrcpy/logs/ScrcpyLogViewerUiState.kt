package io.github.rhythmcache.dioxamine.scrcpy.logs

import androidx.compose.runtime.Immutable
import io.github.rhythmcache.dioxamine.core.AppLogger

enum class ScrcpyLogChip {
    CLIENT,
    SERVER
}

@Immutable
data class ScrcpyLogViewerUiState(
    val selectedChip: ScrcpyLogChip = ScrcpyLogChip.CLIENT,
    val entries: List<AppLogger.Entry> = emptyList(),
    val isExporting: Boolean = false,
    val exportError: String? = null,
    val exportErrorUseDefault: Boolean = false,
    val exportSuccess: Boolean = false,
    val copySuccess: Boolean = false
)

@Immutable
data class ScrcpyLogViewerActions(
    val onSelectChip: (ScrcpyLogChip) -> Unit,
    val onCopyLogs: () -> Unit,
    val onClearLogs: () -> Unit,
    val onExportLogs: () -> Unit
)
