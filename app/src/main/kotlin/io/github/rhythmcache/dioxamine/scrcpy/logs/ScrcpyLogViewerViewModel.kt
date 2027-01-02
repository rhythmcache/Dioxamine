package io.github.rhythmcache.dioxamine.scrcpy.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.dioxamine.core.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val SCRCPY_LOG_TAG_CLIENT = "SCRCPY_CLIENT"
internal const val SCRCPY_LOG_TAG_SERVER = "SCRCPY_SERVER"

internal interface ScrcpyLogBridge {
    val updates: Flow<Long>
    fun getEntries(tag: String): List<AppLogger.Entry>
    fun export(tag: String): String
    fun clear(tag: String)
}

private object AppLoggerBridge : ScrcpyLogBridge {
    override val updates: Flow<Long> = AppLogger.updates
    override fun getEntries(tag: String): List<AppLogger.Entry> = AppLogger.getEntries(tag)
    override fun export(tag: String): String = AppLogger.export(tag)
    override fun clear(tag: String) = AppLogger.clear(tag)
}

class ScrcpyLogViewerViewModel internal constructor(
    private val bridge: ScrcpyLogBridge = AppLoggerBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    constructor() : this(
        bridge = AppLoggerBridge,
        scopeOverride = null,
        ioDispatcher = Dispatchers.IO,
        mainDispatcher = Dispatchers.Main.immediate
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(ScrcpyLogViewerUiState())
    val uiState: StateFlow<ScrcpyLogViewerUiState> = _uiState.asStateFlow()

    private var copyResetJob: Job? = null

    init {
        refreshEntries()
        vmScope.launch(mainDispatcher) {
            bridge.updates.collect {
                refreshEntries()
            }
        }
    }

    private fun currentTag(chip: ScrcpyLogChip = _uiState.value.selectedChip): String =
        if (chip == ScrcpyLogChip.CLIENT) SCRCPY_LOG_TAG_CLIENT else SCRCPY_LOG_TAG_SERVER

    private fun refreshEntries() {
        val tag = currentTag()
        _uiState.update { it.copy(entries = bridge.getEntries(tag)) }
    }

    fun selectChip(chip: ScrcpyLogChip) {
        _uiState.update {
            it.copy(
                selectedChip = chip,
                entries = bridge.getEntries(currentTag(chip))
            )
        }
    }

    fun copyLogs(onCopyToClipboard: (tag: String, text: String) -> Unit) {
        val tag = currentTag()
        val text = bridge.export(tag)
        onCopyToClipboard(tag, text)
        _uiState.update { it.copy(copySuccess = true) }
        copyResetJob?.cancel()
        copyResetJob = vmScope.launch(mainDispatcher) {
            delay(1500)
            _uiState.update { it.copy(copySuccess = false) }
        }
    }

    fun clearLogs() {
        bridge.clear(currentTag())
        refreshEntries()
    }

    private var pendingExportAction: (suspend (uri: Any) -> Unit)? = null

    fun startExport(onExportUri: suspend (uri: Any) -> Unit = {}): Boolean {
        if (_uiState.value.isExporting) return false
        pendingExportAction = onExportUri
        _uiState.update {
            it.copy(
                isExporting = true,
                exportError = null,
                exportErrorUseDefault = false,
                exportSuccess = false
            )
        }
        return true
    }

    fun handleExportResult(uri: Any?) {
        val action = pendingExportAction
        pendingExportAction = null
        if (uri == null || action == null) {
            _uiState.update { it.copy(isExporting = false) }
            return
        }
        vmScope.launch(mainDispatcher) {
            try {
                withContext(ioDispatcher) {
                    action(uri)
                }
                _uiState.update { it.copy(exportSuccess = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message
                _uiState.update {
                    it.copy(
                        exportError = msg,
                        exportErrorUseDefault = msg == null
                    )
                }
            } finally {
                _uiState.update { it.copy(isExporting = false) }
            }
        }
    }
}
