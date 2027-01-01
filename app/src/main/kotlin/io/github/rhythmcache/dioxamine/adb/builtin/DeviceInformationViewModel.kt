package io.github.rhythmcache.dioxamine.adb.builtin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.executeShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DeviceInformationViewModel(
    initialClient: AdbClient? = null,
    initialSupportsShellV2: Boolean = true,
) : ViewModel() {

    private data class DeviceInfoSpec(
        val id: String,
        @StringRes val labelRes: Int,
        val command: String,
    )

    private val specs = listOf(
        DeviceInfoSpec("model", R.string.action_device_model, "getprop ro.product.model"),
        DeviceInfoSpec("version", R.string.action_android_version, "getprop ro.build.version.release"),
        DeviceInfoSpec("battery", R.string.action_battery_info, "dumpsys battery"),
        DeviceInfoSpec("serial", R.string.action_serial_number, "getprop ro.serialno"),
        DeviceInfoSpec("cpu", R.string.action_cpu_info, "cat /proc/cpuinfo"),
        DeviceInfoSpec("uptime", R.string.action_uptime, "cat /proc/uptime"),
        DeviceInfoSpec("resolution", R.string.action_screen_resolution, "wm size"),
        DeviceInfoSpec("packages", R.string.action_installed_packages, "pm list packages | wc -l"),
    )

    private var activeClient: AdbClient? = initialClient
    private var supportsShellV2: Boolean = initialSupportsShellV2
    private var fetchJob: Job? = null

    private val _uiState = MutableStateFlow(
        DeviceInformationUiState(
            isConnected = initialClient != null,
            items = specs.map { DeviceInfoItemUi(id = it.id, labelRes = it.labelRes) },
        )
    )
    val uiState: StateFlow<DeviceInformationUiState> = _uiState.asStateFlow()

    init {
        if (initialClient != null) {
            refresh()
        }
    }

    fun updateConnection(client: AdbClient?, supportsShellV2: Boolean) {
        val clientChanged = activeClient !== client
        activeClient = client
        this.supportsShellV2 = supportsShellV2
        _uiState.update { it.copy(isConnected = client != null) }

        if (clientChanged) {
            fetchJob?.cancel()
            fetchJob = null
            if (client != null) {
                refresh()
            }
        }
    }

    fun refresh() {
        val client = activeClient ?: return
        val useShellV2 = supportsShellV2
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch(Dispatchers.IO) {
            for (spec in specs) {
                if (!isActive) break
                updateItem(spec.id) { it.copy(isRunning = true) }
                val output = runCatching {
                    client.executeShell(spec.command, useShellV2)
                }.getOrElse { err ->
                    "Error: ${err.message}"
                }
                if (!isActive) break
                updateItem(spec.id) { it.copy(output = output, isRunning = false) }
                delay(120)
            }
        }
    }

    private fun updateItem(id: String, transform: (DeviceInfoItemUi) -> DeviceInfoItemUi) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.id == id) transform(item) else item
                }
            )
        }
    }

    override fun onCleared() {
        fetchJob?.cancel()
        super.onCleared()
    }
}
