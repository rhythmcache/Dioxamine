package io.github.rhythmcache.dioxamine.adb.builtin.reboot

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

@Immutable
data class RebootOptionUi(
    val id: String,
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
)

@Immutable
data class RebootUiState(
    val isConnected: Boolean = false,
    val options: List<RebootOptionUi> = emptyList(),
)

@Immutable
data class RebootActions(
    val onBack: () -> Unit,
    val onRebootClick: (RebootOptionUi) -> Unit,
)

sealed interface RebootUiEvent {
    data class ShowExecutingToast(@StringRes val titleRes: Int) : RebootUiEvent
}
