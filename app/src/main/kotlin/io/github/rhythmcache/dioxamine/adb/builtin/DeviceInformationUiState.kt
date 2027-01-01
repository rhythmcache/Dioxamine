package io.github.rhythmcache.dioxamine.adb.builtin

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

@Immutable
data class DeviceInfoItemUi(
    val id: String,
    @StringRes val labelRes: Int,
    val output: String? = null,
    val isRunning: Boolean = false,
)

@Immutable
data class DeviceInformationUiState(
    val isConnected: Boolean = false,
    val items: List<DeviceInfoItemUi> = emptyList(),
)

@Immutable
data class DeviceInformationActions(
    val onBack: () -> Unit,
    val onRefresh: () -> Unit,
)
