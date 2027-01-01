package io.github.rhythmcache.dioxamine.scrcpy

import android.view.SurfaceHolder
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.input.TextFieldValue

@Immutable
internal data class ScrcpyPlayerActions(
    val onEnsureUhidDevices: () -> Unit,
    val onImeValueChange: (TextFieldValue, String) -> TextFieldValue,
    val onSendKeyStroke: (Int) -> Unit,
    val touchpadActions: ScrcpyTouchpadActions,
    val onToggleFloatingNav: () -> Unit,
    val onToggleTouchpadOverlay: () -> Unit,
    val onToggleKeyboard: (Boolean) -> Unit,
    val onToggleRecord: () -> Unit,
    val onToggleTorch: () -> Unit,
    val onToggleFullScreen: () -> Unit,
    val onRotateDevice: () -> Unit,
    val onPasteClipboard: (() -> Unit)?,
    val onStop: () -> Unit,
    val onNavBack: () -> Unit,
    val onNavHome: () -> Unit,
    val onNavRecents: () -> Unit,
    val onKeyEvent: (action: Int, keyCode: Int) -> Unit,
    val onTouchEvent: (action: Int, pointerId: Long, x: Float, y: Float, vw: Int, vh: Int) -> Unit,
    val onSurfaceCreated: (SurfaceHolder) -> Unit,
    val onSurfaceDestroyed: () -> Unit
)

internal enum class ScrcpyTab {
    CONFIGURATOR,
    LOGS,
    RECORDINGS
}

@Immutable
internal data class ScrcpyScreenUiState(
    val selectedTab: ScrcpyTab = ScrcpyTab.CONFIGURATOR,
    val isFullScreen: Boolean = false,
    val config: ScrcpyConfig = ScrcpyConfig(),
    val rememberSettings: Boolean = false,
    val allowCustomValues: Boolean = false,
    val customMaxSizes: List<Int> = emptyList(),
    val customFps: List<Int> = emptyList(),
    val customBitrates: List<Int> = emptyList(),
    val customAudioBitrates: List<Int> = emptyList(),
    val customDpis: List<Int> = emptyList(),
    val activeAddDialog: AddCustomDialogType? = null,
    val dialogInputValue: String = "",
    val dialogErrorUseInvalidNum: Boolean = false
)

internal sealed interface ScrcpyScreenToast {
    val id: Long

    data class Resource(
        override val id: Long,
        val resId: Int
    ) : ScrcpyScreenToast
}
