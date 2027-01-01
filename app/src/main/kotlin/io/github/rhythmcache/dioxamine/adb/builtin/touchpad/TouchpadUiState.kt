package io.github.rhythmcache.dioxamine.adb.builtin.touchpad

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.input.TextFieldValue

@Immutable
data class TouchpadUiState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val errorMessage: String? = null,
    val selectedTab: Int = 0,
    val sensitivity: Float = 1.2f,
    val showSettings: Boolean = false,
    val showQuickImeOnTouchpad: Boolean = false,
    val ctrlLatched: Boolean = false,
    val altLatched: Boolean = false,
    val shiftLatched: Boolean = false,
    val metaLatched: Boolean = false,
    val isLeftButtonHeld: Boolean = false,
    val isRightButtonHeld: Boolean = false,
)

@Immutable
data class TouchpadActions(
    val onBack: () -> Unit,
    val onDismissError: () -> Unit,
    val onSelectTab: (Int) -> Unit,
    val onToggleSettings: () -> Unit,
    val onSensitivityChange: (Float) -> Unit,
    val onToggleQuickIme: () -> Unit,
    val onMove: (Int, Int) -> Unit,
    val onTap: () -> Unit,
    val onLongPress: () -> Unit,
    val onScroll: (Int, Int) -> Unit,
    val onLeftPressDown: () -> Unit,
    val onLeftPressUp: () -> Unit,
    val onMiddleClick: () -> Unit,
    val onRightPressDown: () -> Unit,
    val onRightPressUp: () -> Unit,
    val onToggleCtrl: () -> Unit,
    val onToggleAlt: () -> Unit,
    val onToggleShift: () -> Unit,
    val onToggleMeta: () -> Unit,
    val onKeyPress: (Int) -> Unit,
    val onShortcut: (Int, Int) -> Unit,
    val onRawKeyStroke: (Int) -> Unit,
    val onImeValueChange: (TextFieldValue, String) -> TextFieldValue,
)
