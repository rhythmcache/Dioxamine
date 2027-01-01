package io.github.rhythmcache.dioxamine.adb.builtin.reboot

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.Constants
import io.github.rhythmcache.dioxamine.core.executeShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RebootViewModel(
    initialClient: AdbClient? = null,
    initialSupportsShellV2: Boolean = true,
) : ViewModel() {

    private data class RebootOptionSpec(
        val ui: RebootOptionUi,
        val shellCommand: String,
    )

    private val optionSpecs = listOf(
        RebootOptionSpec(
            ui = RebootOptionUi(
                id = "system",
                icon = Icons.Filled.RestartAlt,
                titleRes = R.string.adb_reboot_system_title,
                descriptionRes = R.string.adb_reboot_system_desc,
            ),
            shellCommand = Constants.CMD_REBOOT_SYSTEM,
        ),
        RebootOptionSpec(
            ui = RebootOptionUi(
                id = "bootloader",
                icon = Icons.Filled.SettingsApplications,
                titleRes = R.string.adb_reboot_bootloader_title,
                descriptionRes = R.string.adb_reboot_bootloader_desc,
            ),
            shellCommand = Constants.CMD_REBOOT_BOOTLOADER,
        ),
        RebootOptionSpec(
            ui = RebootOptionUi(
                id = "recovery",
                icon = Icons.Filled.Build,
                titleRes = R.string.adb_reboot_recovery_title,
                descriptionRes = R.string.adb_reboot_recovery_desc,
            ),
            shellCommand = Constants.CMD_REBOOT_RECOVERY,
        ),
        RebootOptionSpec(
            ui = RebootOptionUi(
                id = "fastboot",
                icon = Icons.Filled.Bolt,
                titleRes = R.string.adb_reboot_fastboot_title,
                descriptionRes = R.string.adb_reboot_fastboot_desc,
            ),
            shellCommand = Constants.CMD_REBOOT_FASTBOOT,
        ),
        RebootOptionSpec(
            ui = RebootOptionUi(
                id = "shutdown",
                icon = Icons.Filled.PowerSettingsNew,
                titleRes = R.string.adb_reboot_shutdown_title,
                descriptionRes = R.string.adb_reboot_shutdown_desc,
            ),
            shellCommand = Constants.CMD_SHUTDOWN,
        ),
    )

    private var activeClient: AdbClient? = initialClient
    private var supportsShellV2: Boolean = initialSupportsShellV2

    private val _uiState = MutableStateFlow(
        RebootUiState(
            isConnected = initialClient != null,
            options = optionSpecs.map { it.ui },
        )
    )
    val uiState: StateFlow<RebootUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<RebootUiEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<RebootUiEvent> = _events.asSharedFlow()

    fun updateConnection(client: AdbClient?, supportsShellV2: Boolean) {
        this.activeClient = client
        this.supportsShellV2 = supportsShellV2
        _uiState.update { it.copy(isConnected = client != null) }
    }

    fun executeReboot(option: RebootOptionUi) {
        val targetClient = activeClient ?: return
        val spec = optionSpecs.firstOrNull { it.ui.id == option.id } ?: return
        val useShellV2 = supportsShellV2

        _events.tryEmit(RebootUiEvent.ShowExecutingToast(spec.ui.titleRes))
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                targetClient.executeShell(spec.shellCommand, useShellV2)
            }
        }
    }
}
