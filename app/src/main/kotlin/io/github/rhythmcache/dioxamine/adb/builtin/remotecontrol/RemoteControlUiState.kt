package io.github.rhythmcache.dioxamine.adb.builtin.remotecontrol

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

@Immutable
data class RemoteControlUiState(
    val isConnected: Boolean = false,
    val isTvDetected: Boolean = false,
    val isDetecting: Boolean = true,
    val manualOverride: Boolean? = null,
    val dropdownExpanded: Boolean = false,
    val textInput: String = "",
    val showNumPad: Boolean = false,
) {
    val effectiveIsTv: Boolean
        get() = manualOverride ?: isTvDetected
}

@Immutable
data class RemoteControlActions(
    val onBack: () -> Unit,
    val onOpenTouchpad: (() -> Unit)?,
    val onOpenModeDropdown: () -> Unit,
    val onDismissModeDropdown: () -> Unit,
    val onSelectTvMode: (Boolean) -> Unit,
    val onSendKeyEvent: (Int) -> Unit,
    val onTextInputChange: (String) -> Unit,
    val onSendText: () -> Unit,
    val onToggleNumPad: () -> Unit,
)

sealed interface RemoteControlUiEvent {
    data class ShowToast(@StringRes val messageRes: Int) : RemoteControlUiEvent
}
