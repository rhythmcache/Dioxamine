package io.github.rhythmcache.dioxamine.adb.builtin.misc

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

@Immutable
sealed interface MiscText {
    data class Raw(val text: String) : MiscText
    data class Resource(@StringRes val resId: Int) : MiscText
    data class ToggleSuccess(@StringRes val labelRes: Int, val enabled: Boolean) : MiscText
    data class ToggleFailure(@StringRes val labelRes: Int, val detail: String) : MiscText
}

@Immutable
data class TileOutput(
    val message: MiscText,
    val isError: Boolean = false
)

enum class MiscDialogType {
    NONE,
    ORIENTATION,
    DENSITY,
    RESOLUTION,
    STAY_AWAKE,
    DEMO_MODE,
    ANIMATION_SCALE,
    BATTERY,
    OPEN_URL
}

@Immutable
data class MiscUiState(
    val outputs: Map<String, TileOutput> = emptyMap(),
    val runningActions: Set<String> = emptySet(),
    val activeDialog: MiscDialogType = MiscDialogType.NONE,
    val pendingClearPackage: String? = null,
    val inputDensity: String = "",
    val currentDensityInfo: String = "",
    val inputResWidth: String = "",
    val inputResHeight: String = "",
    val currentResInfo: String = "",
    val inputUrl: String = "",
)

@Immutable
data class MiscActions(
    val onBack: () -> Unit,
    val onDismissOutput: (String) -> Unit,
    val onKillForegroundApp: () -> Unit,
    val onRequestClearForegroundApp: () -> Unit,
    val onDismissClearPackage: () -> Unit,
    val onConfirmClearPackage: () -> Unit,
    val onOpenDialog: (MiscDialogType) -> Unit,
    val onDismissDialog: () -> Unit,
    val onToggleAutoRotate: () -> Unit,
    val onExpandNotifications: () -> Unit,
    val onExpandQuickSettings: () -> Unit,
    val onCollapseStatusBar: () -> Unit,
    val onToggleShowTouches: () -> Unit,
    val onTogglePointerLocation: () -> Unit,
    val onSelectOrientation: (label: String, value: Int) -> Unit,
    val onDensityInputChange: (String) -> Unit,
    val onApplyDensity: () -> Unit,
    val onResetDensity: () -> Unit,
    val onResWidthChange: (String) -> Unit,
    val onResHeightChange: (String) -> Unit,
    val onApplyResolution: () -> Unit,
    val onResetResolution: () -> Unit,
    val onSetStayAwake: (Boolean) -> Unit,
    val onSetDemoMode: (Boolean) -> Unit,
    val onSetAnimationScale: (label: String, scale: String) -> Unit,
    val onSetBatteryLevel: (Int) -> Unit,
    val onSetBatteryCharging: (Boolean) -> Unit,
    val onResetBattery: () -> Unit,
    val onUrlInputChange: (String) -> Unit,
    val onOpenUrl: () -> Unit,
)

sealed interface MiscUiEvent {
    data class ShowToast(@StringRes val messageRes: Int) : MiscUiEvent
}
