package io.github.rhythmcache.dioxamine.adb.builtin.remotecontrol

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.executeShell
import io.github.rhythmcache.dioxamine.core.executeShellResult
import io.github.rhythmcache.dioxamine.core.shellQuote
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

class RemoteControlViewModel(
    initialClient: AdbClient? = null,
) : ViewModel() {

    companion object {
        private const val CMD_DETECT_TV =
            "getprop ro.build.characteristics; echo '---'; pm list features"
    }

    private var activeClient: AdbClient? = initialClient
    private var detectJob: Job? = null

    private val _uiState = MutableStateFlow(
        RemoteControlUiState(
            isConnected = initialClient != null,
            isDetecting = initialClient != null,
        )
    )
    val uiState: StateFlow<RemoteControlUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<RemoteControlUiEvent>(extraBufferCapacity = 2)
    val events: SharedFlow<RemoteControlUiEvent> = _events.asSharedFlow()

    init {
        if (initialClient != null) {
            detectDeviceType(initialClient)
        }
    }

    fun updateClient(client: AdbClient?) {
        if (activeClient === client) return
        activeClient = client
        detectJob?.cancel()
        detectJob = null
        if (client != null) {
            _uiState.update { it.copy(isConnected = true) }
            detectDeviceType(client)
        } else {
            _uiState.update { it.copy(isConnected = false, isDetecting = false) }
        }
    }

    fun openModeDropdown() {
        _uiState.update { it.copy(dropdownExpanded = true) }
    }

    fun dismissModeDropdown() {
        _uiState.update { it.copy(dropdownExpanded = false) }
    }

    fun selectTvMode(isTv: Boolean) {
        _uiState.update { it.copy(manualOverride = isTv, dropdownExpanded = false) }
    }

    fun onTextInputChange(text: String) {
        _uiState.update { it.copy(textInput = text) }
    }

    fun toggleNumPad() {
        _uiState.update { it.copy(showNumPad = !it.showNumPad) }
    }

    fun sendKeyEvent(keyCode: Int) {
        val client = activeClient ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                client.executeShell("input keyevent $keyCode", supportsShellV2 = true)
            }
        }
    }

    fun sendText() {
        val client = activeClient ?: return
        val text = _uiState.value.textInput
        if (text.isBlank()) return
        _uiState.update { it.copy(textInput = "") }

        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                client.executeShellResult(
                    "input text ${shellQuote(text.replace(" ", "%s"))}",
                    supportsShellV2 = true
                )
            }.getOrNull()
            if (result?.isSuccess != true) {
                _events.tryEmit(RemoteControlUiEvent.ShowToast(R.string.remote_control_text_failed))
            }
        }
    }

    private fun detectDeviceType(client: AdbClient) {
        detectJob?.cancel()
        _uiState.update { it.copy(isDetecting = true) }
        detectJob = viewModelScope.launch(Dispatchers.IO) {
            val isTv = try {
                val output = client.executeShell(CMD_DETECT_TV, supportsShellV2 = true)
                output.contains("tv", ignoreCase = true) ||
                    output.contains("leanback", ignoreCase = true) ||
                    output.contains("television", ignoreCase = true)
            } catch (_: Exception) {
                false
            }
            if (isActive && activeClient === client) {
                _uiState.update { it.copy(isTvDetected = isTv, isDetecting = false) }
            }
        }
    }

    override fun onCleared() {
        detectJob?.cancel()
        super.onCleared()
    }
}
