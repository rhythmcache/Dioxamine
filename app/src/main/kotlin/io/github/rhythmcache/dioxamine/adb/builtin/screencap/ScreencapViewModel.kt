package io.github.rhythmcache.dioxamine.adb.builtin.screencap

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.Closeable

class ScreencapViewModel(
    initialClient: AdbClient? = null,
) : ViewModel() {

    companion object {
        private const val ADB_EXEC_SCREENCAP = "exec:screencap -p"
    }

    private var activeClient: AdbClient? = initialClient
    private var captureJob: Job? = null

    @Volatile
    private var activeStream: Closeable? = null

    @Volatile
    private var captureGeneration: Long = 0L

    private var rawPngBytes: ByteArray? = null

    private val _uiState = MutableStateFlow(
        ScreencapUiState(isConnected = initialClient != null)
    )
    val uiState: StateFlow<ScreencapUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ScreencapUiEvent>(extraBufferCapacity = 2)
    val events: SharedFlow<ScreencapUiEvent> = _events.asSharedFlow()

    init {
        if (initialClient != null) {
            captureScreenshot()
        }
    }

    fun updateClient(client: AdbClient?) {
        if (activeClient === client) return
        activeClient = client
        _uiState.update { it.copy(isConnected = client != null) }

        if (client == null) {
            cancelCapture()
            _uiState.update { it.copy(isCapturing = false) }
        } else if (_uiState.value.imageBitmap == null && !_uiState.value.isCapturing) {
            captureScreenshot()
        }
    }

    fun captureScreenshot() {
        val client = activeClient ?: return
        cancelCapture()
        val generation = ++captureGeneration
        _uiState.update { it.copy(isCapturing = true, errorMessage = null) }

        captureJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val stream = client.open(ADB_EXEC_SCREENCAP)
                if (!isActive || captureGeneration != generation) {
                    runCatching { stream.close() }
                    return@runCatching null
                }
                activeStream = stream
                try {
                    val baos = ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    var bytesRead: Int
                    while (isActive && stream.read(buffer).also { bytesRead = it } > 0) {
                        baos.write(buffer, 0, bytesRead)
                    }
                    if (!isActive || captureGeneration != generation) {
                        return@runCatching null
                    }
                    val bytes = baos.toByteArray()
                    if (bytes.isEmpty()) throw Exception("Received 0 bytes from screencap")

                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: throw Exception("Could not decode PNG screenshot image")

                    bytes to bitmap.asImageBitmap()
                } finally {
                    runCatching { stream.close() }
                    if (activeStream === stream) {
                        activeStream = null
                    }
                }
            }.onSuccess { result ->
                if (result != null && isActive && captureGeneration == generation) {
                    val (bytes, bitmap) = result
                    rawPngBytes = bytes
                    _uiState.update {
                        it.copy(
                            isCapturing = false,
                            imageBitmap = bitmap,
                            canSave = true,
                        )
                    }
                }
            }.onFailure { err ->
                if (isActive && captureGeneration == generation) {
                    _uiState.update {
                        it.copy(
                            isCapturing = false,
                            errorMessage = err.message ?: "Unknown error",
                        )
                    }
                }
            }
        }
    }

    fun requestSave() {
        if (rawPngBytes != null && !_uiState.value.isCapturing) {
            val timestamp = System.currentTimeMillis()
            _events.tryEmit(ScreencapUiEvent.LaunchSavePicker("screenshot_$timestamp.png"))
        }
    }

    fun saveToUri(uri: Uri, contentResolver: ContentResolver) {
        val bytes = rawPngBytes ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(bytes)
                    output.flush()
                }
            }.onSuccess {
                _events.tryEmit(ScreencapUiEvent.ShowToast(R.string.adb_screenshot_saved))
            }.onFailure { err ->
                _events.tryEmit(
                    ScreencapUiEvent.ShowToast(
                        messageRes = R.string.err_save_file_failed,
                        rawMessage = err.message,
                        isLong = true,
                    )
                )
            }
        }
    }

    private fun cancelCapture() {
        ++captureGeneration
        captureJob?.cancel()
        captureJob = null
        val stream = activeStream
        activeStream = null
        if (stream != null) {
            runCatching { stream.close() }
        }
    }

    override fun onCleared() {
        cancelCapture()
        super.onCleared()
    }
}
