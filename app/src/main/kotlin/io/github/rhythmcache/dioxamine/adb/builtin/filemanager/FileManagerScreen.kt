package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Shortcut
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.AdbViewModel
import io.github.rhythmcache.dioxamine.core.DeviceConnection
import io.github.rhythmcache.dioxamine.core.formatFileSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun FileManagerScreen(
    vm: AdbViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activityOwner: ViewModelStoreOwner = remember(context) {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is ComponentActivity) break
            current = current.baseContext
        }
        current as? ViewModelStoreOwner
    } ?: checkNotNull(LocalViewModelStoreOwner.current)
    val screenOwner = rememberViewModelStoreOwner()
    val activeDeviceId = vm.activeDeviceId
    val client = vm.activeClient()
    val activeConn = vm.devices[activeDeviceId]

    CompositionLocalProvider(LocalViewModelStoreOwner provides screenOwner) {
        FileManagerRoute(
            activityOwner = activityOwner,
            activeDeviceId = activeDeviceId,
            client = client,
            activeConn = activeConn,
            daemonScope = vm.viewModelScope,
            onBack = onBack
        )
    }
}

@Composable
private fun FileManagerRoute(
    activityOwner: ViewModelStoreOwner,
    activeDeviceId: String?,
    client: AdbClient?,
    activeConn: DeviceConnection?,
    daemonScope: CoroutineScope,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val fmVm: FileManagerViewModel = viewModel()
    val opsVm: FileManagerOperationsViewModel = viewModel(viewModelStoreOwner = activityOwner)
    val rawUiState by fmVm.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val toastEvent by fmVm.toastEvent.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val activeTransfer by opsVm.activeTransfer.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val transferEvent by opsVm.latestEvent.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val uiState = remember(rawUiState, activeDeviceId, activeTransfer) {
        val transfer = activeTransfer
        val updatedList = if (transfer != null && transfer.deviceId == activeDeviceId) {
            val exists = rawUiState.fileList.any { it.path == transfer.remotePath }
            val mapped = rawUiState.fileList.map { item ->
                if (item.path == transfer.remotePath) {
                    when (transfer.kind) {
                        FileTransferKind.UPLOAD -> item.copy(isUploading = true, uploadProgress = transfer.progress)
                        FileTransferKind.DOWNLOAD -> item.copy(isDownloading = true, downloadProgress = transfer.progress)
                    }
                } else {
                    item
                }
            }
            if (!exists && transfer.kind == FileTransferKind.UPLOAD && transfer.remoteDir == rawUiState.currentPath) {
                mapped + RemoteFileItem(
                    name = transfer.fileName,
                    path = transfer.remotePath,
                    isDirectory = false,
                    isPendingUpload = true,
                    isUploading = true,
                    uploadProgress = transfer.progress
                )
            } else {
                mapped
            }
        } else {
            rawUiState.fileList
        }
        rawUiState.copy(
            activeDeviceId = activeDeviceId,
            fileList = updatedList,
            activeTransfer = transfer
        )
    }

    val pushLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        opsVm.startPendingUpload(context.applicationContext, uris)
    }

    val pullLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { localUri: Uri? ->
        opsVm.startPendingDownload(context.applicationContext, localUri)
    }

    LaunchedEffect(activeDeviceId, client, activeConn?.supportsShellV2, activeConn?.label) {
        opsVm.clearPendingForDeviceChange(activeDeviceId, client)
        val bridge = if (activeDeviceId != null && client != null && activeConn != null) {
            AdbFileManagerClientBridge(
                deviceId = activeDeviceId,
                deviceLabel = activeConn.label,
                client = client,
                supportsShellV2 = activeConn.supportsShellV2
            )
        } else {
            null
        }
        fmVm.updateConnection(bridge, context.applicationContext, daemonScope)
    }

    LaunchedEffect(transferEvent, activeDeviceId) {
        val event = transferEvent ?: return@LaunchedEffect
        when (event) {
            is FileTransferEvent.UploadFinished -> {
                if (event.deviceId == activeDeviceId && fmVm.uiState.value.currentPath == event.remoteDir) {
                    fmVm.loadDirectory(event.remoteDir, context.applicationContext)
                }
                for ((fileName, error) in event.failures) {
                    Toast.makeText(
                        context,
                        "${context.getString(R.string.file_manager_upload_failed, fileName, error)} (${event.deviceLabel})",
                        Toast.LENGTH_LONG
                    ).show()
                }
                if (event.failures.isEmpty() && event.lastSucceededName != null) {
                    Toast.makeText(
                        context,
                        "${context.getString(R.string.file_manager_upload_success, event.lastSucceededName)} (${event.deviceLabel})",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            is FileTransferEvent.DownloadSucceeded -> {
                Toast.makeText(
                    context,
                    "${context.getString(R.string.file_manager_download_success, event.fileName)} (${event.deviceLabel})",
                    Toast.LENGTH_SHORT
                ).show()
            }
            is FileTransferEvent.DownloadFailed -> {
                Toast.makeText(
                    context,
                    "${context.getString(R.string.file_manager_download_failed, event.error)} (${event.deviceLabel})",
                    Toast.LENGTH_LONG
                ).show()
            }
            is FileTransferEvent.TransferCancelledDeviceChanged -> {
                Toast.makeText(
                    context,
                    context.getString(R.string.file_manager_transfer_device_changed),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        opsVm.consumeEvent(event.id)
    }

    LaunchedEffect(toastEvent) {
        val event = toastEvent ?: return@LaunchedEffect
        val message = when (event) {
            is FileManagerToast.Resource -> {
                if (event.formatArgs.isEmpty()) {
                    context.getString(event.resId)
                } else {
                    context.getString(event.resId, *event.formatArgs.toTypedArray())
                }
            }
            is FileManagerToast.Text -> event.message
        }
        Toast.makeText(
            context,
            message,
            if (event.isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        ).show()
        fmVm.consumeToast(event.id)
    }

    BackHandler {
        fmVm.handleBack(onBack, context.applicationContext)
    }

    val actions = remember(fmVm, opsVm, context, onBack, activeDeviceId, client, activeConn?.label) {
        FileManagerActions(
            onBack = onBack,
            onNavigate = { path -> fmVm.loadDirectory(path, context.applicationContext) },
            onRefresh = { fmVm.loadDirectory(fmVm.uiState.value.currentPath, context.applicationContext) },
            onToggleSearch = { fmVm.toggleSearch() },
            onSearchQueryChange = { query -> fmVm.updateSearchQuery(query) },
            onClearSearch = { fmVm.clearSearch() },
            onPushClick = {
                if (activeDeviceId == null || client == null || activeConn == null) return@FileManagerActions
                if (!fmVm.uiState.value.isDirectoryWritable) {
                    Toast.makeText(context, context.getString(R.string.file_manager_write_denied), Toast.LENGTH_LONG).show()
                    return@FileManagerActions
                }
                val handle = AdbFileTransferTargetHandle(activeDeviceId, activeConn.label, client)
                if (opsVm.setPendingUpload(handle, fmVm.uiState.value.currentPath)) {
                    pushLauncher.launch(arrayOf("*/*"))
                } else {
                    Toast.makeText(context, context.getString(R.string.file_manager_transfer_in_progress), Toast.LENGTH_SHORT).show()
                }
            },
            onOpenCreateFolderDialog = { fmVm.openCreateFolderDialog() },
            onDialogInputChange = { value -> fmVm.updateDialogInput(value) },
            onConfirmCreateFolder = { fmVm.confirmCreateFolder(context.applicationContext) },
            onConfirmRename = { fmVm.confirmRename(context.applicationContext) },
            onConfirmDelete = { fmVm.confirmDelete(context.applicationContext) },
            onDismissDialog = { fmVm.dismissDialog() },
            onItemClick = { item ->
                if (item.isDirectory) {
                    fmVm.loadDirectory(item.path, context.applicationContext)
                } else {
                    fmVm.openPropertiesDialog(item)
                }
            },
            onOpenProperties = { item -> fmVm.openPropertiesDialog(item) },
            onDownloadItem = { item ->
                if (item.isDirectory) {
                    Toast.makeText(context, context.getString(R.string.file_manager_folder_download_unsupported), Toast.LENGTH_SHORT).show()
                    return@FileManagerActions
                }
                if (activeDeviceId == null || client == null || activeConn == null) return@FileManagerActions
                val handle = AdbFileTransferTargetHandle(activeDeviceId, activeConn.label, client)
                if (opsVm.setPendingDownload(handle, item)) {
                    pullLauncher.launch(item.name)
                } else {
                    Toast.makeText(context, context.getString(R.string.file_manager_transfer_in_progress), Toast.LENGTH_SHORT).show()
                }
            },
            onOpenRenameDialog = { item -> fmVm.openRenameDialog(item) },
            onOpenDeleteDialog = { item -> fmVm.openDeleteDialog(item) }
        )
    }

    FileManagerContent(
        state = uiState,
        actions = actions
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileManagerContent(
    state: FileManagerUiState,
    actions: FileManagerActions
) {
    val filteredList = state.filteredList

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    Column {
                        Text(stringResource(R.string.file_manager_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            state.currentPath,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(onClick = actions.onToggleSearch) {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    }
                    IconButton(onClick = actions.onPushClick) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.file_manager_push_file))
                    }
                    IconButton(onClick = actions.onOpenCreateFolderDialog) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = stringResource(R.string.file_manager_new_folder))
                    }
                    IconButton(onClick = actions.onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.cd_refresh))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            BreadcrumbBar(
                currentPath = state.currentPath,
                onNavigate = actions.onNavigate
            )

            if (state.isSearching) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = actions.onSearchQueryChange,
                    placeholder = { Text(stringResource(R.string.file_manager_search_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = actions.onClearSearch) {
                                Icon(Icons.Filled.Close, contentDescription = null)
                            }
                        }
                    }
                )
            }

            if (state.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            state.activeTransfer?.let { transfer ->
                val transferText = when (transfer.kind) {
                    FileTransferKind.UPLOAD -> stringResource(R.string.file_manager_uploading, transfer.fileName, transfer.deviceLabel)
                    FileTransferKind.DOWNLOAD -> stringResource(R.string.file_manager_downloading, transfer.fileName, transfer.deviceLabel)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = transferText,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { transfer.progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp)
                    )
                }
            }

            if (state.error != null) {
                val errorText = when (state.error) {
                    is FileManagerError.Resource -> stringResource(state.error.resId)
                    is FileManagerError.Text -> state.error.message
                }
                Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorText, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = actions.onRefresh) {
                            Text(stringResource(R.string.file_manager_retry))
                        }
                    }
                }
            } else if (filteredList.isEmpty() && !state.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.file_manager_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredList, key = { it.path }) { item ->
                        FileItemRow(
                            item = item,
                            onClick = { actions.onItemClick(item) },
                            onProperties = { actions.onOpenProperties(item) },
                            onDownload = { actions.onDownloadItem(item) },
                            onRename = { actions.onOpenRenameDialog(item) },
                            onDelete = { actions.onOpenDeleteDialog(item) }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 56.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }
        }
    }

    if (state.activeDialog == ActiveFileDialog.PROPERTIES && state.selectedItem != null) {
        val item = state.selectedItem
        val typeDir = stringResource(R.string.file_manager_prop_type_dir)
        val typeFile = stringResource(R.string.file_manager_prop_type_file)
        val typeSym = stringResource(R.string.file_manager_prop_type_symlink, if (item.isDirectory) typeDir else typeFile)
        AlertDialog(
            onDismissRequest = actions.onDismissDialog,
            title = { Text(stringResource(R.string.file_manager_properties_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PropertyRow(stringResource(R.string.file_manager_prop_name), item.name)
                    PropertyRow(stringResource(R.string.file_manager_prop_path), item.path)
                    PropertyRow(stringResource(R.string.file_manager_prop_type), if (item.isSymlink) typeSym else if (item.isDirectory) typeDir else typeFile)
                    if (item.isSymlink && item.symlinkTarget != null) {
                        PropertyRow(stringResource(R.string.file_manager_prop_link_target), "${item.path} -> ${item.symlinkTarget}")
                    }
                    if (!item.isDirectory) PropertyRow(
                        stringResource(R.string.file_manager_prop_size),
                        stringResource(R.string.file_manager_prop_size_bytes, formatFileSize(item.size), item.size)
                    )
                    if (item.permissions.isNotEmpty()) PropertyRow(stringResource(R.string.file_manager_prop_mode), item.permissions)
                }
            },
            confirmButton = {
                TextButton(onClick = actions.onDismissDialog) {
                    Text(stringResource(R.string.btn_close))
                }
            }
        )
    }

    if (state.activeDialog == ActiveFileDialog.CREATE_FOLDER) {
        AlertDialog(
            onDismissRequest = actions.onDismissDialog,
            title = { Text(stringResource(R.string.file_manager_create_folder_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.file_manager_create_folder_msg), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.dialogInputValue,
                        onValueChange = actions.onDialogInputChange,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = state.dialogInputValue.isNotBlank() && !state.isOperating,
                    onClick = actions.onConfirmCreateFolder
                ) {
                    Text(stringResource(R.string.file_manager_create))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (state.activeDialog == ActiveFileDialog.RENAME && state.selectedItem != null) {
        val item = state.selectedItem
        AlertDialog(
            onDismissRequest = actions.onDismissDialog,
            title = { Text(stringResource(R.string.file_manager_rename_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.file_manager_rename_msg), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.dialogInputValue,
                        onValueChange = actions.onDialogInputChange,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = state.dialogInputValue.isNotBlank() && state.dialogInputValue != item.path && !state.isOperating,
                    onClick = actions.onConfirmRename
                ) {
                    Text(stringResource(R.string.file_manager_rename))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (state.activeDialog == ActiveFileDialog.DELETE && state.selectedItem != null) {
        val item = state.selectedItem
        AlertDialog(
            onDismissRequest = actions.onDismissDialog,
            title = { Text(stringResource(R.string.file_manager_delete_title)) },
            text = {
                Text(stringResource(R.string.file_manager_delete_msg, item.name))
            },
            confirmButton = {
                TextButton(
                    enabled = !state.isOperating,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = actions.onConfirmDelete
                ) {
                    Text(stringResource(R.string.file_manager_action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}

@Composable
private fun BreadcrumbBar(
    currentPath: String,
    onNavigate: (String) -> Unit
) {
    val parts = remember(currentPath) {
        val segments = currentPath.split("/").filter { it.isNotEmpty() }
        val list = mutableListOf("/" to "/")
        var acc = ""
        for (seg in segments) {
            acc += "/$seg"
            list.add(seg to acc)
        }
        list
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        parts.forEachIndexed { index, (label, path) ->
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = if (index == parts.lastIndex) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (index == parts.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable { onNavigate(path) }
                    .padding(vertical = 2.dp, horizontal = 2.dp)
            )
            if (index < parts.lastIndex) {
                Text(
                    text = "/",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
            }
        }
    }
}

@Composable
private fun FileItemRow(
    item: RemoteFileItem,
    onClick: () -> Unit,
    onProperties: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val icon = when {
        item.isParentDir -> Icons.AutoMirrored.Filled.DriveFileMove
        item.hasWarnError -> Icons.Filled.Lock
        item.isDirectory -> Icons.Filled.Folder
        item.name.endsWith(".apk", true) || item.name.endsWith(".zip", true) || item.name.endsWith(".tar", true) -> Icons.Filled.Archive
        item.name.endsWith(".mp4", true) || item.name.endsWith(".mkv", true) || item.name.endsWith(".webm", true) -> Icons.Filled.Movie
        item.name.endsWith(".mp3", true) || item.name.endsWith(".wav", true) || item.name.endsWith(".flac", true) -> Icons.Filled.MusicNote
        item.name.endsWith(".jpg", true) || item.name.endsWith(".png", true) || item.name.endsWith(".webp", true) -> Icons.Filled.Image
        item.name.endsWith(".txt", true) || item.name.endsWith(".json", true) || item.name.endsWith(".xml", true) -> Icons.Filled.Description
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }

    val iconTint = when {
        item.isParentDir -> MaterialTheme.colorScheme.secondary
        item.hasWarnError -> MaterialTheme.colorScheme.error
        item.isDirectory -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (item.isPendingUpload || item.hasWarnError) Modifier.alpha(0.6f) else Modifier)
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier
                            .size(24.dp)
                            .align(Alignment.TopStart)
                    )
                    if (item.isSymlink) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .background(MaterialTheme.colorScheme.surface, shape = CircleShape)
                                .padding(1.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Shortcut,
                                contentDescription = stringResource(R.string.cd_symlink),
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (item.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!item.isParentDir) {
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (item.hasWarnError) {
                                Text(item.warnErrorMsg ?: stringResource(R.string.file_manager_access_denied), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            } else {
                                if (item.isSymlink && item.symlinkTarget != null) {
                                    Text("-> ${item.symlinkTarget}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (!item.isDirectory) {
                                    Text(formatFileSize(item.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                val formattedDate = formatMtime(item.mtime)
                                if (formattedDate.isNotEmpty()) {
                                    Text(formattedDate, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                if (!item.isParentDir) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_actions))
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.file_manager_action_properties)) },
                                leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onProperties()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.file_manager_action_download)) },
                                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onDownload()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.file_manager_action_rename)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onRename()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.file_manager_action_delete), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
            }

            if (item.isUploading) {
                LinearProgressIndicator(
                    progress = { item.uploadProgress },
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
            } else if (item.isDownloading) {
                LinearProgressIndicator(
                    progress = { item.downloadProgress },
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
            }
        }
    }
}

@Composable
private fun PropertyRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text("$label: ", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun formatMtime(epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    return try {
        val instant = java.time.Instant.ofEpochSecond(epochSeconds)
        val formatter = java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm")
            .withZone(java.time.ZoneId.systemDefault())
        formatter.format(instant)
    } catch (_: Exception) {
        ""
    }
}
