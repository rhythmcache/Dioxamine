package io.github.rhythmcache.dioxamine.adb.builtin.logcat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.Constants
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
import java.io.Closeable

class LogcatViewModel(
    initialClient: AdbClient? = null,
) : ViewModel() {

    companion object {
        private const val MAX_ENTRIES = 3000
        private const val TRIM_TO_ENTRIES = 2500
        private const val BATCH_FLUSH_COUNT = 40
        private const val BATCH_FLUSH_INTERVAL_MS = 80L
        private const val SEARCH_DEBOUNCE_MS = 150L
    }

    private var activeClient: AdbClient? = initialClient
    private var streamJob: Job? = null
    @Volatile
    private var activeStream: Closeable? = null
    @Volatile
    private var streamGeneration: Long = 0L
    private var searchDebounceJob: Job? = null

    private val entries = ArrayList<LogcatEntry>()
    private var nextLogId: Long = 0L
    private var debouncedSearchQuery: String = ""

    private val _uiState = MutableStateFlow(LogcatUiState())
    val uiState: StateFlow<LogcatUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<LogcatUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<LogcatUiEvent> = _events.asSharedFlow()

    init {
        if (initialClient != null) {
            startStreaming()
        }
    }

    fun updateClient(client: AdbClient?) {
        if (activeClient === client) return
        activeClient = client
        stopStreaming()
        if (client != null && _uiState.value.isStreaming) {
            startStreaming()
        }
    }

    fun toggleStreaming() {
        val next = !_uiState.value.isStreaming
        _uiState.update { it.copy(isStreaming = next) }
        if (next) {
            startStreaming()
        } else {
            stopStreaming()
        }
    }

    fun toggleAutoScroll() {
        _uiState.update { it.copy(isAutoScroll = !it.isAutoScroll) }
    }

    fun toggleSearchFilterVisibility() {
        _uiState.update { it.copy(isSearchFilterVisible = !it.isSearchFilterVisible) }
    }

    fun toggleAdvancedFilters() {
        _uiState.update { it.copy(showAdvancedFilters = !it.showAdvancedFilters) }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchDebounceJob?.cancel()
        if (query.isEmpty()) {
            debouncedSearchQuery = ""
            recomputeFilteredEntries()
        } else {
            searchDebounceJob = viewModelScope.launch {
                delay(SEARCH_DEBOUNCE_MS)
                debouncedSearchQuery = query
                recomputeFilteredEntries()
            }
        }
    }

    fun clearSearchQuery() {
        onSearchQueryChange("")
    }

    fun onTagFilterChange(tag: String) {
        _uiState.update { state ->
            state.copy(
                tagFilter = tag,
                filteredEntries = filterEntries(state.copy(tagFilter = tag)),
            )
        }
    }

    fun onPidFilterChange(pid: String) {
        _uiState.update { state ->
            state.copy(
                pidFilter = pid,
                filteredEntries = filterEntries(state.copy(pidFilter = pid)),
            )
        }
    }

    fun toggleRegex() {
        _uiState.update { state ->
            val next = !state.isRegex
            state.copy(
                isRegex = next,
                filteredEntries = filterEntries(state.copy(isRegex = next)),
            )
        }
    }

    fun toggleCaseSensitive() {
        _uiState.update { state ->
            val next = !state.isCaseSensitive
            state.copy(
                isCaseSensitive = next,
                filteredEntries = filterEntries(state.copy(isCaseSensitive = next)),
            )
        }
    }

    fun clearLevelFilters() {
        _uiState.update { state ->
            state.copy(
                selectedLevels = emptySet(),
                filteredEntries = filterEntries(state.copy(selectedLevels = emptySet())),
            )
        }
    }

    fun toggleLevelFilter(level: LogLevel) {
        _uiState.update { state ->
            val nextLevels = if (level in state.selectedLevels) {
                state.selectedLevels - level
            } else {
                state.selectedLevels + level
            }
            state.copy(
                selectedLevels = nextLevels,
                filteredEntries = filterEntries(state.copy(selectedLevels = nextLevels)),
            )
        }
    }

    fun selectEntry(entry: LogcatEntry) {
        _uiState.update { it.copy(selectedEntry = entry) }
    }

    fun dismissEntryDialog() {
        _uiState.update { it.copy(selectedEntry = null) }
    }

    fun openClearDialog() {
        _uiState.update { it.copy(showClearDialog = true) }
    }

    fun dismissClearDialog() {
        _uiState.update { it.copy(showClearDialog = false) }
    }

    fun clearScreen() {
        entries.clear()
        _uiState.update {
            it.copy(
                hasAnyEntries = false,
                filteredEntries = emptyList(),
                showClearDialog = false,
            )
        }
    }

    fun clearDeviceBuffer() {
        clearScreen()
        val client = activeClient
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                client?.open(Constants.ADB_EXEC_LOGCAT_CLEAR)?.close()
            }
        }
        _events.tryEmit(LogcatUiEvent.ShowToast(R.string.logcat_device_buffer_cleared))
    }

    fun copyFilteredLogs() {
        val currentFiltered = _uiState.value.filteredEntries
        val logsText = currentFiltered.joinToString("\n") { it.raw }
        _events.tryEmit(
            LogcatUiEvent.CopyToClipboard(
                label = "logcat",
                text = logsText,
                copiedCount = currentFiltered.size,
            )
        )
    }

    fun copySelectedEntry(entry: LogcatEntry) {
        _events.tryEmit(
            LogcatUiEvent.CopyToClipboard(
                label = "logcat_entry",
                text = entry.raw,
                copiedCount = 1,
            )
        )
        _uiState.update { it.copy(selectedEntry = null) }
    }

    private fun startStreaming() {
        val client = activeClient ?: return
        stopStreaming()
        val generation = ++streamGeneration
        streamJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val stream = client.open(Constants.ADB_EXEC_LOGCAT)
                if (!isActive || streamGeneration != generation) {
                    runCatching { stream.close() }
                    return@runCatching
                }
                activeStream = stream
                val buffer = StringBuilder()
                val byteBuf = ByteArray(16384)
                val batch = ArrayList<LogcatEntry>(64)
                var lastFlushTime = System.currentTimeMillis()
                var lastLevel = LogLevel.VERBOSE
                var lastTag = ""

                suspend fun flushBatch() {
                    if (batch.isNotEmpty()) {
                        val toAdd = ArrayList(batch)
                        batch.clear()
                        withContext(Dispatchers.Main) {
                            entries.addAll(toAdd)
                            if (entries.size > MAX_ENTRIES) {
                                val excess = entries.size - TRIM_TO_ENTRIES
                                entries.subList(0, excess).clear()
                            }
                            recomputeFilteredEntries()
                        }
                    }
                    lastFlushTime = System.currentTimeMillis()
                }

                try {
                    while (isActive) {
                        val n = stream.read(byteBuf)
                        if (n <= 0) break
                        buffer.append(String(byteBuf, 0, n, Charsets.UTF_8))

                        var lineEnd = buffer.indexOf('\n')
                        while (lineEnd != -1) {
                            val line = buffer.substring(0, lineEnd).trimEnd('\r')
                            buffer.delete(0, lineEnd + 1)
                            if (line.isNotEmpty()) {
                                val entry = LogcatParser.parse(line, ++nextLogId, lastLevel, lastTag)
                                lastLevel = entry.level
                                lastTag = entry.tag
                                batch.add(entry)
                            }
                            lineEnd = buffer.indexOf('\n')
                        }

                        val now = System.currentTimeMillis()
                        if (batch.size >= BATCH_FLUSH_COUNT || (now - lastFlushTime >= BATCH_FLUSH_INTERVAL_MS)) {
                            flushBatch()
                        }
                    }
                } finally {
                    runCatching { stream.close() }
                    if (activeStream === stream) {
                        activeStream = null
                    }
                    if (isActive) {
                        flushBatch()
                    }
                }
            }
        }
    }

    private fun stopStreaming() {
        ++streamGeneration
        streamJob?.cancel()
        streamJob = null
        val stream = activeStream
        activeStream = null
        if (stream != null) {
            runCatching { stream.close() }
        }
    }

    private fun recomputeFilteredEntries() {
        _uiState.update { state ->
            state.copy(
                hasAnyEntries = entries.isNotEmpty(),
                filteredEntries = filterEntries(state),
            )
        }
    }

    private fun filterEntries(state: LogcatUiState): List<LogcatEntry> {
        val query = debouncedSearchQuery
        val compiledRegex = if (state.isRegex && query.isNotBlank()) {
            val opts = if (state.isCaseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            runCatching { query.toRegex(opts) }.getOrNull()
        } else {
            null
        }

        val trimmedTag = state.tagFilter.trim()
        val trimmedPid = state.pidFilter.trim()

        return entries.filter { entry ->
            if (state.selectedLevels.isNotEmpty() && entry.level !in state.selectedLevels) {
                return@filter false
            }
            if (trimmedTag.isNotEmpty() && !entry.tag.contains(trimmedTag, ignoreCase = true)) {
                return@filter false
            }
            if (trimmedPid.isNotEmpty() && !entry.pid.contains(trimmedPid)) {
                return@filter false
            }
            if (query.isNotBlank()) {
                if (compiledRegex != null) {
                    if (!compiledRegex.containsMatchIn(entry.message) &&
                        !compiledRegex.containsMatchIn(entry.tag) &&
                        !compiledRegex.containsMatchIn(entry.raw)
                    ) {
                        return@filter false
                    }
                } else {
                    val ignoreCase = !state.isCaseSensitive
                    if (!entry.message.contains(query, ignoreCase = ignoreCase) &&
                        !entry.tag.contains(query, ignoreCase = ignoreCase)
                    ) {
                        return@filter false
                    }
                }
            }
            true
        }
    }

    override fun onCleared() {
        searchDebounceJob?.cancel()
        stopStreaming()
        super.onCleared()
    }
}
