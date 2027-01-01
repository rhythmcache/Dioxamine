package io.github.rhythmcache.dioxamine.adb.builtin.processmanager

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProcessManagerViewModel(
    private val appContext: Context,
    initialClient: AdbClient? = null,
) : ViewModel() {

    companion object {
        private const val TAG = "ProcessManagerScreen"
        private const val AUTO_REFRESH_INTERVAL_MS = 2000L
    }

    private var activeClient: AdbClient? = initialClient
    private var processClient: ProcessManagerClient? = initialClient?.let {
        ProcessManagerClient(appContext, it)
    }

    private var rawProcesses: List<ProcessItem> = emptyList()
    private val iconMap = HashMap<String, ImageBitmap?>()

    private var refreshJob: Job? = null
    private var iconJob: Job? = null
    private var autoRefreshJob: Job? = null

    private val _uiState = MutableStateFlow(ProcessManagerUiState())
    val uiState: StateFlow<ProcessManagerUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ProcessManagerUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ProcessManagerUiEvent> = _events.asSharedFlow()

    init {
        if (processClient != null) {
            refreshProcesses()
            startAutoRefresh()
        }
    }

    fun updateClient(client: AdbClient?) {
        if (activeClient === client) return
        activeClient = client
        cancelJobs()
        processClient = client?.let { ProcessManagerClient(appContext, it) }
        rawProcesses = emptyList()
        iconMap.clear()
        _uiState.update {
            it.copy(
                memoryStats = null,
                processes = emptyList(),
                iconCache = emptyMap(),
                allCount = 0,
                userCount = 0,
                systemCount = 0,
                isLoading = false,
                isRefreshing = false,
                errorMessage = null,
                targetAppForForceStop = null,
                targetProcessForKill = null,
            )
        }
        if (processClient != null) {
            refreshProcesses()
            startAutoRefresh()
        }
    }

    fun toggleStatsExpanded() {
        _uiState.update { it.copy(statsExpanded = !it.statsExpanded) }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { state ->
            val updated = state.copy(searchQuery = query)
            updated.copy(processes = filterAndSort(rawProcesses, updated))
        }
    }

    fun clearSearchQuery() {
        onSearchQueryChange("")
    }

    fun selectFilter(filter: ProcessFilter) {
        _uiState.update { state ->
            val updated = state.copy(selectedFilter = filter)
            updated.copy(processes = filterAndSort(rawProcesses, updated))
        }
    }

    fun openSortDropdown() {
        _uiState.update { it.copy(sortDropdownExpanded = true) }
    }

    fun dismissSortDropdown() {
        _uiState.update { it.copy(sortDropdownExpanded = false) }
    }

    fun selectSort(sort: ProcessSort) {
        _uiState.update { state ->
            val updated = state.copy(selectedSort = sort, sortDropdownExpanded = false)
            updated.copy(processes = filterAndSort(rawProcesses, updated))
        }
    }

    fun requestForceStop(item: ProcessItem) {
        _uiState.update { it.copy(targetAppForForceStop = item) }
    }

    fun dismissForceStop() {
        _uiState.update { it.copy(targetAppForForceStop = null) }
    }

    fun confirmForceStop() {
        val app = _uiState.value.targetAppForForceStop ?: return
        val pClient = processClient
        val pkg = app.packageName
        _uiState.update { it.copy(targetAppForForceStop = null) }

        if (pClient != null && pkg.isNotBlank()) {
            viewModelScope.launch {
                val result = pClient.forceStop(pkg)
                if (result.isSuccess) {
                    _events.tryEmit(
                        ProcessManagerUiEvent.ShowToast(
                            messageRes = R.string.proc_toast_force_stop_success,
                            formatArgs = listOf(app.displayName),
                        )
                    )
                    refreshProcesses(silent = true)
                } else {
                    _events.tryEmit(
                        ProcessManagerUiEvent.ShowToast(
                            messageRes = R.string.proc_toast_force_stop_failed,
                            formatArgs = listOf(app.displayName, result.exceptionOrNull()?.message ?: ""),
                            isLong = true,
                        )
                    )
                }
            }
        }
    }

    fun requestKill(item: ProcessItem) {
        _uiState.update { it.copy(targetProcessForKill = item) }
    }

    fun dismissKill() {
        _uiState.update { it.copy(targetProcessForKill = null) }
    }

    fun confirmKill() {
        val proc = _uiState.value.targetProcessForKill ?: return
        val pClient = processClient
        val pid = proc.pid
        _uiState.update { it.copy(targetProcessForKill = null) }

        if (pClient != null) {
            viewModelScope.launch {
                val result = pClient.killPid(pid, 9)
                if (result.isSuccess) {
                    _events.tryEmit(
                        ProcessManagerUiEvent.ShowToast(
                            messageRes = R.string.proc_toast_kill_success,
                            formatArgs = listOf(pid),
                        )
                    )
                    refreshProcesses(silent = true)
                } else {
                    _events.tryEmit(
                        ProcessManagerUiEvent.ShowToast(
                            messageRes = R.string.proc_toast_kill_failed,
                            formatArgs = listOf(pid, result.exceptionOrNull()?.message ?: ""),
                            isLong = true,
                        )
                    )
                }
            }
        }
    }

    fun refreshProcesses(silent: Boolean = false) {
        val pClient = processClient ?: return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val currentJob = coroutineContext[Job]
            if (!silent) {
                _uiState.update {
                    if (rawProcesses.isEmpty()) it.copy(isLoading = true, errorMessage = null)
                    else it.copy(isRefreshing = true, errorMessage = null)
                }
            } else {
                _uiState.update { it.copy(errorMessage = null) }
            }

            try {
                val (mem, procs) = pClient.fetchProcesses()
                if (refreshJob !== currentJob) return@launch

                rawProcesses = procs
                val allCount = procs.size
                val userCount = procs.count { it.isUserApp }
                val systemCount = procs.count { !it.isUserApp }

                _uiState.update { state ->
                    state.copy(
                        memoryStats = mem,
                        processes = filterAndSort(procs, state),
                        allCount = allCount,
                        userCount = userCount,
                        systemCount = systemCount,
                        isLoading = false,
                        isRefreshing = false,
                    )
                }

                // Lazy load icons for apps on viewModelScope so icon loading doesn't keep refreshJob active
                val appsNeedingIcons = procs.filter {
                    it.packageName.isNotBlank() && !iconMap.containsKey(it.packageName)
                }.distinctBy { it.packageName }

                if (appsNeedingIcons.isNotEmpty() && iconJob?.isActive != true) {
                    iconJob = viewModelScope.launch(Dispatchers.IO) {
                        for (app in appsNeedingIcons) {
                            if (!isActive) break
                            val iconBytes = runCatching { pClient.fetchIcon(app.packageName) }.getOrNull()
                            if (!isActive) break
                            val bitmap = if (iconBytes != null && iconBytes.isNotEmpty()) {
                                runCatching {
                                    BitmapFactory.decodeByteArray(iconBytes, 0, iconBytes.size)?.asImageBitmap()
                                }.getOrNull()
                            } else {
                                null
                            }
                            if (!isActive) break
                            if (bitmap != null || iconBytes == null || iconBytes.isEmpty()) {
                                withContext(Dispatchers.Main) {
                                    iconMap[app.packageName] = bitmap
                                    val snapshot = HashMap(iconMap)
                                    _uiState.update { it.copy(iconCache = snapshot) }
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                if (refreshJob === currentJob) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = err.message,
                        )
                    }
                    AppLogger.e(TAG, "Failed to fetch processes: ${err.message}", err)
                }
            }
        }
    }

    private fun startAutoRefresh() {
        autoRefreshJob?.cancel()
        autoRefreshJob = viewModelScope.launch {
            while (isActive && processClient != null) {
                delay(AUTO_REFRESH_INTERVAL_MS)
                if (refreshJob?.isActive != true) {
                    refreshProcesses(silent = true)
                }
            }
        }
    }

    private fun filterAndSort(
        list: List<ProcessItem>,
        state: ProcessManagerUiState,
    ): List<ProcessItem> {
        val query = state.searchQuery
        return list.asSequence().filter { item ->
            val matchesFilter = when (state.selectedFilter) {
                ProcessFilter.ALL -> true
                ProcessFilter.USER_APPS -> item.isUserApp
                ProcessFilter.SYSTEM -> !item.isUserApp
            }
            val matchesSearch = query.isBlank() ||
                item.processName.contains(query, ignoreCase = true) ||
                item.appLabel.contains(query, ignoreCase = true) ||
                item.packageName.contains(query, ignoreCase = true) ||
                item.pid.toString().contains(query)

            matchesFilter && matchesSearch
        }.sortedWith { a, b ->
            when (state.selectedSort) {
                ProcessSort.RAM_DESC -> b.rssKb.compareTo(a.rssKb)
                ProcessSort.CPU_DESC -> b.cpuPercent.compareTo(a.cpuPercent)
                ProcessSort.PID_ASC -> a.pid.compareTo(b.pid)
                ProcessSort.NAME_ASC -> a.displayName.compareTo(b.displayName, ignoreCase = true)
            }
        }.toList()
    }

    private fun cancelJobs() {
        autoRefreshJob?.cancel()
        autoRefreshJob = null
        refreshJob?.cancel()
        refreshJob = null
        iconJob?.cancel()
        iconJob = null
    }

    override fun onCleared() {
        cancelJobs()
        super.onCleared()
    }
}
