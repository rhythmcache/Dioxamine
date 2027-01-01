package io.github.rhythmcache.dioxamine.fastboot

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.fastboot.FastbootClient

enum class FastbootRebootOptionId {
    SYSTEM,
    BOOTLOADER,
    RECOVERY,
    FASTBOOT,
    CONTINUE,
    SHUTDOWN,
}

enum class FastbootLockOptionId {
    UNLOCK,
    LOCK,
    UNLOCK_CRITICAL,
    LOCK_CRITICAL,
    GET_UNLOCK_ABILITY,
}

@Immutable
data class FastbootRebootOptionUi(
    val id: FastbootRebootOptionId,
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
)

@Immutable
data class FastbootLockOptionUi(
    val id: FastbootLockOptionId,
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    val description: String,
)

@Immutable
data class FastbootRebootUiState(
    val isBusy: Boolean = false,
    val lastOperationStatus: OperationStatus = OperationStatus.Idle,
    val options: List<FastbootRebootOptionUi> = emptyList(),
)

@Immutable
data class FastbootRebootActions(
    val onBack: () -> Unit,
    val onDismissStatus: () -> Unit,
    val onSelectOption: (FastbootRebootOptionUi) -> Unit,
)

@Immutable
data class FastbootLockUiState(
    val isBusy: Boolean = false,
    val lastOperationStatus: OperationStatus = OperationStatus.Idle,
    val options: List<FastbootLockOptionUi> = emptyList(),
)

@Immutable
data class FastbootLockActions(
    val onBack: () -> Unit,
    val onDismissStatus: () -> Unit,
    val onSelectOption: (FastbootLockOptionUi) -> Unit,
)

private val rebootOptionItems = listOf(
    FastbootRebootOptionUi(
        id = FastbootRebootOptionId.SYSTEM,
        icon = Icons.Filled.RestartAlt,
        titleRes = R.string.fastboot_reboot_system_title,
        descriptionRes = R.string.fastboot_reboot_system_desc,
    ),
    FastbootRebootOptionUi(
        id = FastbootRebootOptionId.BOOTLOADER,
        icon = Icons.Filled.SettingsApplications,
        titleRes = R.string.fastboot_reboot_bootloader_title,
        descriptionRes = R.string.fastboot_reboot_bootloader_desc,
    ),
    FastbootRebootOptionUi(
        id = FastbootRebootOptionId.RECOVERY,
        icon = Icons.Filled.Build,
        titleRes = R.string.fastboot_reboot_recovery_title,
        descriptionRes = R.string.fastboot_reboot_recovery_desc,
    ),
    FastbootRebootOptionUi(
        id = FastbootRebootOptionId.FASTBOOT,
        icon = Icons.Filled.Bolt,
        titleRes = R.string.fastboot_reboot_fastboot_title,
        descriptionRes = R.string.fastboot_reboot_fastboot_desc,
    ),
    FastbootRebootOptionUi(
        id = FastbootRebootOptionId.CONTINUE,
        icon = Icons.Filled.PlayArrow,
        titleRes = R.string.fastboot_continue_boot_title,
        descriptionRes = R.string.fastboot_continue_boot_desc,
    ),
    FastbootRebootOptionUi(
        id = FastbootRebootOptionId.SHUTDOWN,
        icon = Icons.Filled.PowerSettingsNew,
        titleRes = R.string.fastboot_shutdown_title,
        descriptionRes = R.string.fastboot_shutdown_desc,
    ),
)

private val lockOptionItems = listOf(
    FastbootLockOptionUi(FastbootLockOptionId.UNLOCK, Icons.Filled.LockOpen, R.string.fastboot_unlock_bootloader_title, "flashing unlock"),
    FastbootLockOptionUi(FastbootLockOptionId.LOCK, Icons.Filled.Lock, R.string.fastboot_lock_bootloader_title, "flashing lock"),
    FastbootLockOptionUi(FastbootLockOptionId.UNLOCK_CRITICAL, Icons.Filled.LockOpen, R.string.fastboot_unlock_critical_title, "flashing unlock_critical"),
    FastbootLockOptionUi(FastbootLockOptionId.LOCK_CRITICAL, Icons.Filled.Lock, R.string.fastboot_lock_critical_title, "flashing lock_critical"),
    FastbootLockOptionUi(FastbootLockOptionId.GET_UNLOCK_ABILITY, Icons.AutoMirrored.Filled.HelpOutline, R.string.fastboot_check_unlock_title, "flashing get_unlock_ability"),
)

@Composable
fun RebootScreen(vm: FastbootViewModel, onBack: () -> Unit) {
    val state = FastbootRebootUiState(
        isBusy = vm.isBusy,
        lastOperationStatus = vm.lastOperationStatus,
        options = rebootOptionItems,
    )
    val actions = remember(vm, onBack) {
        FastbootRebootActions(
            onBack = onBack,
            onDismissStatus = vm::clearOperationStatus,
            onSelectOption = { option ->
                when (option.id) {
                    FastbootRebootOptionId.SYSTEM -> vm.reboot(FastbootClient.RebootTarget.SYSTEM)
                    FastbootRebootOptionId.BOOTLOADER -> vm.reboot(FastbootClient.RebootTarget.BOOTLOADER)
                    FastbootRebootOptionId.RECOVERY -> vm.reboot(FastbootClient.RebootTarget.RECOVERY)
                    FastbootRebootOptionId.FASTBOOT -> vm.reboot(FastbootClient.RebootTarget.FASTBOOT)
                    FastbootRebootOptionId.CONTINUE -> vm.continueBoot()
                    FastbootRebootOptionId.SHUTDOWN -> vm.shutdown()
                }
            },
        )
    }
    FastbootRebootContent(state = state, actions = actions)
}

@Composable
internal fun FastbootRebootContent(
    state: FastbootRebootUiState,
    actions: FastbootRebootActions,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FastbootDetailHeader(title = stringResource(R.string.fastboot_reboot_title), onBack = actions.onBack)
        Spacer(modifier = Modifier.height(8.dp))

        OperationStatusCard(
            status = state.lastOperationStatus,
            onDismiss = actions.onDismissStatus,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.options, key = { it.id }) { option ->
                FastbootActionTile(
                    icon = option.icon,
                    title = stringResource(option.titleRes),
                    description = stringResource(option.descriptionRes),
                    enabled = !state.isBusy,
                    onClick = { actions.onSelectOption(option) },
                )
            }
        }
    }
}

@Composable
fun LockStateScreen(vm: FastbootViewModel, onBack: () -> Unit) {
    val state = FastbootLockUiState(
        isBusy = vm.isBusy,
        lastOperationStatus = vm.lastOperationStatus,
        options = lockOptionItems,
    )
    val actions = remember(vm, onBack) {
        FastbootLockActions(
            onBack = onBack,
            onDismissStatus = vm::clearOperationStatus,
            onSelectOption = { option ->
                when (option.id) {
                    FastbootLockOptionId.UNLOCK -> vm.setLockMode(FastbootClient.LockMode.UNLOCK)
                    FastbootLockOptionId.LOCK -> vm.setLockMode(FastbootClient.LockMode.LOCK)
                    FastbootLockOptionId.UNLOCK_CRITICAL -> vm.setLockMode(FastbootClient.LockMode.UNLOCK_CRITICAL)
                    FastbootLockOptionId.LOCK_CRITICAL -> vm.setLockMode(FastbootClient.LockMode.LOCK_CRITICAL)
                    FastbootLockOptionId.GET_UNLOCK_ABILITY -> vm.getUnlockAbility()
                }
            },
        )
    }
    FastbootLockStateContent(state = state, actions = actions)
}

@Composable
internal fun FastbootLockStateContent(
    state: FastbootLockUiState,
    actions: FastbootLockActions,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FastbootDetailHeader(title = stringResource(R.string.fastboot_lock_title), onBack = actions.onBack)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.fastboot_lock_warning),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(16.dp))

        OperationStatusCard(
            status = state.lastOperationStatus,
            onDismiss = actions.onDismissStatus,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.options, key = { it.id }) { option ->
                FastbootActionTile(
                    icon = option.icon,
                    title = stringResource(option.titleRes),
                    description = option.description,
                    enabled = !state.isBusy,
                    onClick = { actions.onSelectOption(option) },
                )
            }
        }
    }
}
