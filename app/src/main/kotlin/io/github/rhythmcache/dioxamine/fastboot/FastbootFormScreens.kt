package io.github.rhythmcache.dioxamine.fastboot

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rhythmcache.dioxamine.R

@Immutable
data class VariablesUiState(
    val key: String = "",
    val isBusy: Boolean = false,
    val lastOperationStatus: OperationStatus = OperationStatus.Idle,
)

@Immutable
data class VariablesActions(
    val onBack: () -> Unit,
    val onKeyChange: (String) -> Unit,
    val onGetAllVars: () -> Unit,
    val onGetVar: () -> Unit,
    val onDismissStatus: () -> Unit,
)

@Composable
fun VariablesScreen(vm: FastbootViewModel, onBack: () -> Unit) {
    var key by remember { mutableStateOf("") }
    val state = VariablesUiState(
        key = key,
        isBusy = vm.isBusy,
        lastOperationStatus = vm.lastOperationStatus,
    )
    val actions = remember(vm, onBack) {
        VariablesActions(
            onBack = onBack,
            onKeyChange = { key = it },
            onGetAllVars = vm::getAllVars,
            onGetVar = { vm.getVar(key.trim()) },
            onDismissStatus = vm::clearOperationStatus,
        )
    }
    VariablesContent(state = state, actions = actions)
}

@Composable
internal fun VariablesContent(
    state: VariablesUiState,
    actions: VariablesActions,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        FastbootDetailHeader(title = stringResource(R.string.fastboot_vars_title), onBack = actions.onBack)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.fastboot_vars_desc),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = state.key,
            onValueChange = actions.onKeyChange,
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            label = { Text(stringResource(R.string.fastboot_var_name_label)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.align(Alignment.End),
        ) {
            OutlinedButton(
                enabled = !state.isBusy,
                onClick = actions.onGetAllVars,
            ) { Text(stringResource(R.string.fastboot_btn_get_all)) }
            Button(
                enabled = state.key.isNotBlank() && !state.isBusy,
                onClick = actions.onGetVar,
            ) { Text(stringResource(R.string.fastboot_btn_get_var)) }
        }

        Spacer(modifier = Modifier.height(16.dp))
        OperationStatusCard(
            status = state.lastOperationStatus,
            onDismiss = actions.onDismissStatus,
        )
    }
}
