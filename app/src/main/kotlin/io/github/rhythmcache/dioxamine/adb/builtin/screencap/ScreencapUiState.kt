package io.github.rhythmcache.dioxamine.adb.builtin.screencap

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

@Immutable
data class ScreencapUiState(
    val isConnected: Boolean = false,
    val isCapturing: Boolean = false,
    val imageBitmap: ImageBitmap? = null,
    val canSave: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class ScreencapActions(
    val onBack: () -> Unit,
    val onCapture: () -> Unit,
    val onSaveClick: () -> Unit,
)

sealed interface ScreencapUiEvent {
    data class LaunchSavePicker(val suggestedFileName: String) : ScreencapUiEvent
    data class ShowToast(
        @StringRes val messageRes: Int,
        val rawMessage: String? = null,
        val isLong: Boolean = false,
    ) : ScreencapUiEvent
}
