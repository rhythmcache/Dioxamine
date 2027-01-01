package io.github.rhythmcache.dioxamine.adb.builtin.touchpad

import android.content.Context
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import io.github.rhythmcache.adb.AdbClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

class TouchpadViewModel(
    private val appContext: Context,
    initialClient: AdbClient? = null,
) : ViewModel() {

    private var activeClient: AdbClient? = null
    private var activeManager: UhidControlManager? = null

    private val _uiState = MutableStateFlow(
        TouchpadUiState(isConnecting = initialClient != null)
    )
    val uiState: StateFlow<TouchpadUiState> = _uiState.asStateFlow()

    init {
        if (initialClient != null) {
            startForClient(initialClient)
        }
    }

    fun updateClient(client: AdbClient?) {
        if (activeClient === client) return
        stopAndResetSession(isConnectingNext = client != null)
        if (client != null) {
            startForClient(client)
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun selectTab(tab: Int) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun toggleSettings() {
        _uiState.update { it.copy(showSettings = !it.showSettings) }
    }

    fun onSensitivityChange(value: Float) {
        _uiState.update { it.copy(sensitivity = value) }
    }

    fun toggleQuickIme() {
        _uiState.update { it.copy(showQuickImeOnTouchpad = !it.showQuickImeOnTouchpad) }
    }

    fun toggleCtrl() {
        _uiState.update { it.copy(ctrlLatched = !it.ctrlLatched) }
    }

    fun toggleAlt() {
        _uiState.update { it.copy(altLatched = !it.altLatched) }
    }

    fun toggleShift() {
        _uiState.update { it.copy(shiftLatched = !it.shiftLatched) }
    }

    fun toggleMeta() {
        _uiState.update { it.copy(metaLatched = !it.metaLatched) }
    }

    fun onMove(dx: Int, dy: Int) {
        val state = _uiState.value
        var mask = HidKeyCodes.MOUSE_BTN_NONE
        if (state.isLeftButtonHeld) mask = mask or HidKeyCodes.MOUSE_BTN_LEFT
        if (state.isRightButtonHeld) mask = mask or HidKeyCodes.MOUSE_BTN_RIGHT
        activeManager?.sendMouseMove(dx, dy, mask)
    }

    fun onTap() {
        activeManager?.clickMouseButton(HidKeyCodes.MOUSE_BTN_LEFT)
    }

    fun onLongPress() {
        activeManager?.clickMouseButton(HidKeyCodes.MOUSE_BTN_RIGHT)
    }

    fun onScroll(wheelDelta: Int, panDelta: Int) {
        activeManager?.sendMouseScroll(wheelDelta, panDelta)
    }

    fun onLeftPressDown() {
        val updated = _uiState.updateAndGet { it.copy(isLeftButtonHeld = true) }
        updateButtonMask(left = updated.isLeftButtonHeld, right = updated.isRightButtonHeld)
    }

    fun onLeftPressUp() {
        val updated = _uiState.updateAndGet { it.copy(isLeftButtonHeld = false) }
        updateButtonMask(left = updated.isLeftButtonHeld, right = updated.isRightButtonHeld)
    }

    fun onMiddleClick() {
        activeManager?.clickMouseButton(HidKeyCodes.MOUSE_BTN_MIDDLE)
    }

    fun onRightPressDown() {
        val updated = _uiState.updateAndGet { it.copy(isRightButtonHeld = true) }
        updateButtonMask(left = updated.isLeftButtonHeld, right = updated.isRightButtonHeld)
    }

    fun onRightPressUp() {
        val updated = _uiState.updateAndGet { it.copy(isRightButtonHeld = false) }
        updateButtonMask(left = updated.isLeftButtonHeld, right = updated.isRightButtonHeld)
    }

    fun sendKey(hidCode: Int) {
        val state = _uiState.value
        val mods = getActiveModifiers(state)
        activeManager?.sendKeyStroke(hidCode, mods)
        if (state.ctrlLatched || state.altLatched || state.shiftLatched || state.metaLatched) {
            _uiState.update {
                it.copy(
                    ctrlLatched = false,
                    altLatched = false,
                    shiftLatched = false,
                    metaLatched = false,
                )
            }
        }
    }

    fun sendShortcut(hidKey: Int, mods: Int) {
        activeManager?.sendKeyStroke(hidKey, mods)
    }

    fun sendRawKeyStroke(hidCode: Int) {
        activeManager?.sendKeyStroke(hidCode)
    }

    fun handleImeValueChange(newBuffer: TextFieldValue, anchorText: String): TextFieldValue {
        val manager = activeManager
            ?: return TextFieldValue(anchorText, selection = TextRange(anchorText.length))
        return VirtualKeyboardHelper.handleImeValueChange(newBuffer, anchorText, manager)
    }

    private fun startForClient(client: AdbClient) {
        activeClient = client
        lateinit var newManager: UhidControlManager
        newManager = UhidControlManager(
            context = appContext,
            client = client,
            onConnected = {
                if (activeManager === newManager) {
                    _uiState.update { it.copy(isConnected = true, isConnecting = false) }
                }
            },
            onError = { err ->
                if (activeManager === newManager) {
                    _uiState.update {
                        it.copy(
                            isConnected = false,
                            isConnecting = false,
                            errorMessage = err,
                        )
                    }
                }
            },
        )
        activeManager = newManager
        _uiState.update { it.copy(isConnected = false, isConnecting = true, errorMessage = null) }
        newManager.start()
    }

    private fun stopAndResetSession(isConnectingNext: Boolean) {
        val oldManager = activeManager
        activeManager = null
        activeClient = null
        _uiState.update {
            it.copy(
                isConnected = false,
                isConnecting = isConnectingNext,
                errorMessage = null,
                ctrlLatched = false,
                altLatched = false,
                shiftLatched = false,
                metaLatched = false,
                isLeftButtonHeld = false,
                isRightButtonHeld = false,
            )
        }
        if (oldManager != null) {
            CoroutineScope(Dispatchers.IO).launch {
                oldManager.close()
            }
        }
    }

    private fun updateButtonMask(left: Boolean, right: Boolean) {
        var mask = HidKeyCodes.MOUSE_BTN_NONE
        if (left) mask = mask or HidKeyCodes.MOUSE_BTN_LEFT
        if (right) mask = mask or HidKeyCodes.MOUSE_BTN_RIGHT
        activeManager?.setMouseButtonState(mask)
    }

    private fun getActiveModifiers(state: TouchpadUiState): Int {
        var mods = HidKeyCodes.MOD_NONE
        if (state.ctrlLatched) mods = mods or HidKeyCodes.MOD_LEFT_CTRL
        if (state.altLatched) mods = mods or HidKeyCodes.MOD_LEFT_ALT
        if (state.shiftLatched) mods = mods or HidKeyCodes.MOD_LEFT_SHIFT
        if (state.metaLatched) mods = mods or HidKeyCodes.MOD_LEFT_GUI
        return mods
    }

    override fun onCleared() {
        stopAndResetSession(isConnectingNext = false)
        super.onCleared()
    }
}
