package io.github.rhythmcache.dioxamine.fastboot

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.fastboot.FastbootFileUtils.formatBytes
import io.github.rhythmcache.dioxamine.fastboot.FastbootFileUtils.resolveNameAndSize
import io.github.rhythmcache.dioxamine.fastboot.FastbootFileUtils.stripExtension

private data class PickedFile(val uri: Uri, val displayName: String, val size: Long)

@Immutable
data class FastbootOperationFeedbackUi(
    val isBusy: Boolean = false,
    val currentOperation: String? = null,
    val progressFraction: Float? = null,
    val progressDetail: String? = null,
    val lastOperationStatus: OperationStatus = OperationStatus.Idle,
)

@Immutable
data class FlashImageUiState(
    val pickedDisplayName: String? = null,
    val partitionName: String = "",
    val showPartitionDialog: Boolean = false,
    val feedback: FastbootOperationFeedbackUi = FastbootOperationFeedbackUi(),
)

@Immutable
data class FlashImageActions(
    val onBack: () -> Unit,
    val onChooseImage: () -> Unit,
    val onPartitionNameChange: (String) -> Unit,
    val onConfirmFlash: () -> Unit,
    val onDismissPartitionDialog: () -> Unit,
    val onDismissStatus: () -> Unit,
)

@Immutable
data class BootImageUiState(
    val pickedDisplayName: String? = null,
    val feedback: FastbootOperationFeedbackUi = FastbootOperationFeedbackUi(),
)

@Immutable
data class BootImageActions(
    val onBack: () -> Unit,
    val onChooseAndBoot: () -> Unit,
    val onDismissStatus: () -> Unit,
)

private fun FastbootViewModel.toOperationFeedbackUi(): FastbootOperationFeedbackUi {
    val progress = currentProgress
    val hasDeterminate = progress != null && progress.total > 0
    val fraction = if (hasDeterminate) {
        (progress!!.current.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    val detail = if (hasDeterminate) {
        val percent = ((progress!!.current.toDouble() / progress.total.toDouble()) * 100).toInt()
        "$percent% (${formatBytes(progress.current)} / ${formatBytes(progress.total)})"
    } else {
        null
    }
    return FastbootOperationFeedbackUi(
        isBusy = isBusy,
        currentOperation = currentOperation,
        progressFraction = fraction,
        progressDetail = detail,
        lastOperationStatus = lastOperationStatus,
    )
}

@Composable
private fun OperationFeedback(
    feedback: FastbootOperationFeedbackUi,
    onDismissStatus: () -> Unit,
) {
    if (feedback.isBusy) {
        Spacer(modifier = Modifier.height(24.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = feedback.currentOperation ?: stringResource(R.string.fastboot_working_placeholder),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (feedback.progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { feedback.progressFraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    feedback.progressDetail?.let { detail ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    } else if (feedback.lastOperationStatus !is OperationStatus.Idle) {
        Spacer(modifier = Modifier.height(24.dp))
        OperationStatusCard(status = feedback.lastOperationStatus, onDismiss = onDismissStatus)
    }
}

@Composable
fun FlashImageScreen(vm: FastbootViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var picked by remember { mutableStateOf<PickedFile?>(null) }
    var partitionName by remember { mutableStateOf("") }
    var showPartitionDialog by remember { mutableStateOf(false) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = resolveNameAndSize(context, uri)
            picked = PickedFile(uri, name, size)
            partitionName = stripExtension(name)
            showPartitionDialog = true
        }
    }

    val state = FlashImageUiState(
        pickedDisplayName = picked?.displayName,
        partitionName = partitionName,
        showPartitionDialog = showPartitionDialog && picked != null,
        feedback = vm.toOperationFeedbackUi(),
    )

    val actions = remember(vm, onBack, context) {
        FlashImageActions(
            onBack = onBack,
            onChooseImage = { pickerLauncher.launch(arrayOf("*/*")) },
            onPartitionNameChange = { partitionName = it },
            onConfirmFlash = {
                showPartitionDialog = false
                val file = picked
                if (file != null) {
                    val pfd = context.contentResolver.openFileDescriptor(file.uri, "r")
                    if (pfd != null) {
                        val job = vm.flashImage(
                            partition = partitionName.trim(),
                            fd = pfd.fileDescriptor,
                            size = file.size,
                            displayName = file.displayName,
                        )
                        job.invokeOnCompletion { runCatching { pfd.close() } }
                    }
                }
            },
            onDismissPartitionDialog = { showPartitionDialog = false },
            onDismissStatus = vm::clearOperationStatus,
        )
    }

    FlashImageContent(state = state, actions = actions)
}

@Composable
internal fun FlashImageContent(
    state: FlashImageUiState,
    actions: FlashImageActions,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FastbootDetailHeader(title = stringResource(R.string.fastboot_flash_title), onBack = actions.onBack)
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.fastboot_flash_desc),
            style = MaterialTheme.typography.bodyMedium,
        )

        Spacer(modifier = Modifier.height(24.dp))

        FastbootActionTile(
            icon = Icons.Filled.FileUpload,
            title = stringResource(R.string.fastboot_choose_image),
            description = state.pickedDisplayName ?: stringResource(R.string.fastboot_no_file_selected),
            enabled = !state.feedback.isBusy,
            onClick = actions.onChooseImage,
        )

        OperationFeedback(
            feedback = state.feedback,
            onDismissStatus = actions.onDismissStatus,
        )
    }

    if (state.showPartitionDialog && state.pickedDisplayName != null) {
        AlertDialog(
            onDismissRequest = actions.onDismissPartitionDialog,
            title = { Text(stringResource(R.string.fastboot_dialog_flash_partition_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.fastboot_dialog_flash_partition_msg, state.pickedDisplayName),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = state.partitionName,
                        onValueChange = actions.onPartitionNameChange,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        label = { Text(stringResource(R.string.fastboot_partition_name_label)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = state.partitionName.isNotBlank(),
                    onClick = actions.onConfirmFlash,
                ) { Text(stringResource(R.string.fastboot_btn_flash)) }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissPartitionDialog) {
                    Text(stringResource(R.string.fastboot_btn_cancel))
                }
            },
        )
    }
}

@Composable
fun BootImageScreen(vm: FastbootViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var displayName by remember { mutableStateOf<String?>(null) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = resolveNameAndSize(context, uri)
            displayName = name
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            if (pfd != null) {
                val job = vm.bootImage(fd = pfd.fileDescriptor, size = size, displayName = name)
                job.invokeOnCompletion { runCatching { pfd.close() } }
            }
        }
    }

    val state = BootImageUiState(
        pickedDisplayName = displayName,
        feedback = vm.toOperationFeedbackUi(),
    )

    val actions = remember(vm, onBack) {
        BootImageActions(
            onBack = onBack,
            onChooseAndBoot = { pickerLauncher.launch(arrayOf("*/*")) },
            onDismissStatus = vm::clearOperationStatus,
        )
    }

    BootImageContent(state = state, actions = actions)
}

@Composable
internal fun BootImageContent(
    state: BootImageUiState,
    actions: BootImageActions,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FastbootDetailHeader(title = stringResource(R.string.fastboot_boot_title), onBack = actions.onBack)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.fastboot_boot_desc),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(24.dp))
        FastbootActionTile(
            icon = Icons.Filled.PlayCircle,
            title = stringResource(R.string.fastboot_choose_image_and_boot),
            description = state.pickedDisplayName ?: stringResource(R.string.fastboot_no_file_selected),
            enabled = !state.feedback.isBusy,
            onClick = actions.onChooseAndBoot,
        )
        OperationFeedback(
            feedback = state.feedback,
            onDismissStatus = actions.onDismissStatus,
        )
    }
}
