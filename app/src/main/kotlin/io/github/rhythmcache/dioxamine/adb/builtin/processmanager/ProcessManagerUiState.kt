package io.github.rhythmcache.dioxamine.adb.builtin.processmanager

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

@Immutable
data class ProcessManagerUiState(
    val memoryStats: SystemMemoryStats? = null,
    val processes: List<ProcessItem> = emptyList(),
    val iconCache: Map<String, ImageBitmap?> = emptyMap(),
    val allCount: Int = 0,
    val userCount: Int = 0,
    val systemCount: Int = 0,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val searchQuery: String = "",
    val selectedFilter: ProcessFilter = ProcessFilter.ALL,
    val selectedSort: ProcessSort = ProcessSort.RAM_DESC,
    val sortDropdownExpanded: Boolean = false,
    val statsExpanded: Boolean = true,
    val targetAppForForceStop: ProcessItem? = null,
    val targetProcessForKill: ProcessItem? = null,
)

@Immutable
data class ProcessManagerActions(
    val onBack: () -> Unit,
    val onToggleStatsExpanded: () -> Unit,
    val onRefresh: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onClearSearchQuery: () -> Unit,
    val onSelectFilter: (ProcessFilter) -> Unit,
    val onOpenSortDropdown: () -> Unit,
    val onDismissSortDropdown: () -> Unit,
    val onSelectSort: (ProcessSort) -> Unit,
    val onRequestForceStop: (ProcessItem) -> Unit,
    val onDismissForceStop: () -> Unit,
    val onConfirmForceStop: () -> Unit,
    val onRequestKill: (ProcessItem) -> Unit,
    val onDismissKill: () -> Unit,
    val onConfirmKill: () -> Unit,
)

sealed interface ProcessManagerUiEvent {
    data class ShowToast(
        @StringRes val messageRes: Int,
        val formatArgs: List<Any> = emptyList(),
        val isLong: Boolean = false,
    ) : ProcessManagerUiEvent
}
