package io.github.rhythmcache.dioxamine.fastboot

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

enum class FastbootTopTab(@StringRes val labelRes: Int) {
    ACTIONS(R.string.fastboot_tab_actions),
    SHELL(R.string.fastboot_tab_shell),
}

@Immutable
data class FastbootDeviceUi(
    val id: String,
    val label: String,
    val isUsb: Boolean,
    val isConnected: Boolean,
    val isCurrent: Boolean,
    val isTcp: Boolean,
)

@Immutable
data class FastbootActionTileUi(
    val destination: FastbootSubScreen,
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
)

@Immutable
data class FastbootConnectorUiState(
    val devices: List<FastbootDeviceUi> = emptyList(),
    val expanded: Boolean = false,
    val showAddTcpDialog: Boolean = false,
    val tcpIp: String = "",
    val tcpPort: String = "",
    val isIpValid: Boolean = true,
    val isPortValid: Boolean = true,
    val isTcpFormValid: Boolean = false,
)

@Immutable
data class FastbootShellUiState(
    val logs: List<LogEntry> = emptyList(),
    val isBusy: Boolean = false,
)

@Immutable
data class FastbootScreenUiState(
    val topTab: FastbootTopTab = FastbootTopTab.ACTIONS,
    val isConnected: Boolean = false,
    val activeSubScreen: FastbootSubScreen = FastbootSubScreen.TilesList,
    val lastOperationStatus: OperationStatus = OperationStatus.Idle,
    val actionTiles: List<FastbootActionTileUi> = emptyList(),
    val connector: FastbootConnectorUiState = FastbootConnectorUiState(),
    val shell: FastbootShellUiState = FastbootShellUiState(),
)

@Immutable
data class FastbootScreenActions(
    val onSelectTopTab: (FastbootTopTab) -> Unit,
    val onToggleConnectorExpanded: () -> Unit,
    val onOpenAddTcpDialog: () -> Unit,
    val onDismissAddTcpDialog: () -> Unit,
    val onTcpIpChange: (String) -> Unit,
    val onTcpPortChange: (String) -> Unit,
    val onConfirmAddTcp: () -> Unit,
    val onConnectDevice: (String) -> Unit,
    val onDisconnectSession: () -> Unit,
    val onForgetTcpDevice: (String) -> Unit,
    val onDismissOperationStatus: () -> Unit,
    val onOpenActionTile: (FastbootSubScreen) -> Unit,
    val onClearShellLogs: () -> Unit,
)
