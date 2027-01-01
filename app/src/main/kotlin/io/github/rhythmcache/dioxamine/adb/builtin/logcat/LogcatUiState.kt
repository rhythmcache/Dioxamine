package io.github.rhythmcache.dioxamine.adb.builtin.logcat

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

@Immutable
data class LogcatUiState(
    val isStreaming: Boolean = true,
    val isAutoScroll: Boolean = true,
    val searchQuery: String = "",
    val isRegex: Boolean = false,
    val isCaseSensitive: Boolean = false,
    val selectedLevels: Set<LogLevel> = emptySet(),
    val tagFilter: String = "",
    val pidFilter: String = "",
    val showAdvancedFilters: Boolean = false,
    val isSearchFilterVisible: Boolean = true,
    val hasAnyEntries: Boolean = false,
    val filteredEntries: List<LogcatEntry> = emptyList(),
    val selectedEntry: LogcatEntry? = null,
    val showClearDialog: Boolean = false,
) {
    val hasActiveFilters: Boolean
        get() = searchQuery.isNotEmpty() ||
            selectedLevels.isNotEmpty() ||
            tagFilter.isNotEmpty() ||
            pidFilter.isNotEmpty()
}

@Immutable
data class LogcatActions(
    val onBack: () -> Unit,
    val onToggleStreaming: () -> Unit,
    val onCopyFilteredLogs: () -> Unit,
    val onOpenClearDialog: () -> Unit,
    val onDismissClearDialog: () -> Unit,
    val onClearScreen: () -> Unit,
    val onClearDeviceBuffer: () -> Unit,
    val onToggleSearchFilterVisibility: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onClearSearchQuery: () -> Unit,
    val onToggleAdvancedFilters: () -> Unit,
    val onTagFilterChange: (String) -> Unit,
    val onPidFilterChange: (String) -> Unit,
    val onToggleRegex: () -> Unit,
    val onToggleCaseSensitive: () -> Unit,
    val onClearLevelFilters: () -> Unit,
    val onToggleLevelFilter: (LogLevel) -> Unit,
    val onToggleAutoScroll: () -> Unit,
    val onSelectEntry: (LogcatEntry) -> Unit,
    val onDismissEntryDialog: () -> Unit,
    val onCopySelectedEntry: (LogcatEntry) -> Unit,
)

sealed interface LogcatUiEvent {
    data class CopyToClipboard(
        val label: String,
        val text: String,
        val copiedCount: Int,
    ) : LogcatUiEvent

    data class ShowToast(
        @StringRes val messageRes: Int,
        val arg: Int? = null,
    ) : LogcatUiEvent
}
