package io.github.rhythmcache.dioxamine.scrcpy.recordings

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

internal interface ScrcpyRecordingsBridge {
    fun listRecordings(appContext: Context?): List<RecordingInfo>
    fun loadThumbnail(file: File): Bitmap?
    fun exportRecording(appContext: Context?, file: File, uri: Any): Boolean
    fun deleteRecording(file: File): Boolean
}

private object DefaultRecordingsBridge : ScrcpyRecordingsBridge {
    override fun listRecordings(appContext: Context?): List<RecordingInfo> {
        val context = requireNotNull(appContext) { "Application context is required to list recordings" }
        return RecordingsManager.listRecordings(context)
    }

    override fun loadThumbnail(file: File): Bitmap? =
        RecordingsManager.getRecordingThumbnail(file)

    override fun exportRecording(appContext: Context?, file: File, uri: Any): Boolean {
        val context = requireNotNull(appContext) { "Application context is required to export recording" }
        return RecordingsManager.exportRecording(context, file, uri as Uri)
    }

    override fun deleteRecording(file: File): Boolean =
        RecordingsManager.deleteRecording(file)
}

class ScrcpyRecordingsViewModel internal constructor(
    private val bridge: ScrcpyRecordingsBridge = DefaultRecordingsBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    constructor() : this(
        bridge = DefaultRecordingsBridge,
        scopeOverride = null,
        ioDispatcher = Dispatchers.IO,
        mainDispatcher = Dispatchers.Main.immediate
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(ScrcpyRecordingsUiState())
    val uiState: StateFlow<ScrcpyRecordingsUiState> = _uiState.asStateFlow()

    private val _toastEvent = MutableStateFlow<ScrcpyRecordingsToast?>(null)
    val toastEvent: StateFlow<ScrcpyRecordingsToast?> = _toastEvent.asStateFlow()

    private val nextToastId = AtomicLong(0L)
    private var pendingExportFile: File? = null
    private val inFlightThumbnails = mutableSetOf<String>()

    fun consumeToast(toastId: Long) {
        _toastEvent.update { current -> if (current?.id == toastId) null else current }
    }

    private fun emitToast(resId: Int) {
        _toastEvent.value = ScrcpyRecordingsToast.Resource(
            id = nextToastId.incrementAndGet(),
            resId = resId
        )
    }

    fun refresh(appContext: Context?) {
        vmScope.launch(mainDispatcher) {
            try {
                val list = withContext(ioDispatcher) {
                    bridge.listRecordings(appContext)
                }
                _uiState.update { it.copy(recordings = list) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun ensureThumbnailLoaded(recording: RecordingInfo) {
        val key = recording.file.absolutePath
        if (key in _uiState.value.loadedThumbnails || !inFlightThumbnails.add(key)) {
            return
        }
        vmScope.launch(mainDispatcher) {
            try {
                val bitmap = withContext(ioDispatcher) {
                    bridge.loadThumbnail(recording.file)
                }
                _uiState.update { state ->
                    state.copy(
                        thumbnails = state.thumbnails + (key to bitmap),
                        loadedThumbnails = state.loadedThumbnails + key
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { state ->
                    state.copy(loadedThumbnails = state.loadedThumbnails + key)
                }
            } finally {
                inFlightThumbnails.remove(key)
            }
        }
    }

    fun requestExport(recording: RecordingInfo, launchPicker: (fileName: String, mimeType: String) -> Unit) {
        pendingExportFile = recording.file
        val isImage = recording.file.extension.equals("png", ignoreCase = true)
        val mimeType = if (isImage) "image/png" else "video/mp4"
        launchPicker(recording.name, mimeType)
    }

    fun handleExportResult(appContext: Context?, uri: Any?) {
        val file = pendingExportFile
        pendingExportFile = null
        if (uri == null || file == null) return
        vmScope.launch(mainDispatcher) {
            try {
                val success = withContext(ioDispatcher) {
                    bridge.exportRecording(appContext, file, uri)
                }
                emitToast(if (success) R.string.scrcpy_recording_exported else R.string.scrcpy_recording_export_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emitToast(R.string.scrcpy_recording_export_failed)
            }
        }
    }

    fun requestDelete(recording: RecordingInfo) {
        _uiState.update { it.copy(fileToDelete = recording.file) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(fileToDelete = null) }
    }

    fun confirmDelete(appContext: Context?) {
        val file = _uiState.value.fileToDelete ?: return
        _uiState.update { it.copy(fileToDelete = null) }
        vmScope.launch(mainDispatcher) {
            try {
                val success = withContext(ioDispatcher) {
                    bridge.deleteRecording(file)
                }
                if (success) {
                    emitToast(R.string.scrcpy_recording_deleted)
                }
                val list = withContext(ioDispatcher) {
                    bridge.listRecordings(appContext)
                }
                _uiState.update { it.copy(recordings = list) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }
}
