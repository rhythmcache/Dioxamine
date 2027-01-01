package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.Constants
import io.github.rhythmcache.dioxamine.core.FileUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

private data class PendingPushTarget(
    val deviceId: String,
    val clientToken: Any?,
    val targetDir: String
)

private data class PendingDownloadTarget(
    val item: RemoteFileItem,
    val deviceId: String,
    val clientToken: Any?
)

internal interface FileManagerClientBridge {
    val deviceId: String
    val deviceLabel: String
    val clientToken: Any?
    suspend fun ensureDxlsDaemon(appContext: Context?, daemonScope: CoroutineScope): Boolean
    suspend fun shutdownDxlsDaemon()
    suspend fun listDirectory(targetPath: String): DirectoryListingResult
    suspend fun pushFile(appContext: Context?, uri: Any, remotePath: String, onProgress: (Long) -> Unit)
    suspend fun pullFile(appContext: Context?, remotePath: String, uri: Any, onProgress: (Long) -> Unit)
    suspend fun createFolder(targetPath: String)
    suspend fun renameItem(oldPath: String, newPath: String)
    suspend fun deleteItem(targetPath: String)
}

internal class AdbFileManagerClientBridge(
    override val deviceId: String,
    override val deviceLabel: String,
    private val client: AdbClient,
    private val supportsShellV2: Boolean
) : FileManagerClientBridge {
    override val clientToken: Any get() = client

    override suspend fun ensureDxlsDaemon(appContext: Context?, daemonScope: CoroutineScope): Boolean {
        val context = requireNotNull(appContext) { "Application context is required to start dxls daemon" }
        return FileManagerHelpers.ensureDxlsDaemon(context, client, daemonScope)
    }

    override suspend fun shutdownDxlsDaemon() {
        FileManagerHelpers.shutdownDxlsDaemon(client)
    }

    override suspend fun listDirectory(targetPath: String): DirectoryListingResult {
        return FileManagerHelpers.listDirectory(client, targetPath)
    }

    override suspend fun pushFile(
        appContext: Context?,
        uri: Any,
        remotePath: String,
        onProgress: (Long) -> Unit
    ) {
        val context = requireNotNull(appContext) { "Application context is required to push file" }
        FileManagerHelpers.pushFile(context, client, uri as Uri, remotePath, onProgress)
    }

    override suspend fun pullFile(
        appContext: Context?,
        remotePath: String,
        uri: Any,
        onProgress: (Long) -> Unit
    ) {
        val context = requireNotNull(appContext) { "Application context is required to pull file" }
        FileManagerHelpers.pullFile(context, client, remotePath, uri as Uri, onProgress)
    }

    override suspend fun createFolder(targetPath: String) {
        FileManagerHelpers.createFolder(client, supportsShellV2, targetPath)
    }

    override suspend fun renameItem(oldPath: String, newPath: String) {
        FileManagerHelpers.renameItem(client, supportsShellV2, oldPath, newPath)
    }

    override suspend fun deleteItem(targetPath: String) {
        FileManagerHelpers.deleteItem(client, supportsShellV2, targetPath)
    }
}

class FileManagerViewModel internal constructor(
    private val scopeOverride: CoroutineScope? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    constructor() : this(
        scopeOverride = null,
        ioDispatcher = Dispatchers.IO,
        mainDispatcher = Dispatchers.Main.immediate
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(FileManagerUiState())
    val uiState: StateFlow<FileManagerUiState> = _uiState.asStateFlow()

    private val _toastEvent = MutableStateFlow<FileManagerToast?>(null)
    val toastEvent: StateFlow<FileManagerToast?> = _toastEvent.asStateFlow()

    private val nextToastId = AtomicLong(0L)
    private var currentBridge: FileManagerClientBridge? = null
    private var daemonScope: CoroutineScope? = null
    private var pendingPushTarget: PendingPushTarget? = null
    private var pendingDownloadTarget: PendingDownloadTarget? = null
    private var loadJob: Job? = null
    private val actionJobs = mutableSetOf<Job>()

    internal fun updateConnection(bridge: FileManagerClientBridge?, appContext: Context?, daemonScope: CoroutineScope) {
        this.daemonScope = daemonScope
        val sameConnection = currentBridge?.deviceId == bridge?.deviceId &&
            currentBridge?.clientToken === bridge?.clientToken
        if (sameConnection) {
            currentBridge = bridge
            return
        }

        val previousBridge = currentBridge
        currentBridge = bridge
        pendingPushTarget = null
        pendingDownloadTarget = null
        loadJob?.cancel()
        loadJob = null
        actionJobs.forEach { it.cancel() }
        actionJobs.clear()

        if (previousBridge != null) {
            shutdownBridgeDxls(previousBridge, daemonScope)
        }

        _uiState.value = FileManagerUiState()
        if (bridge != null) {
            loadDirectory(_uiState.value.currentPath, appContext)
        }
    }

    private fun shutdownBridgeDxls(bridge: FileManagerClientBridge, scope: CoroutineScope) {
        scope.launch(ioDispatcher) {
            try {
                bridge.shutdownDxlsDaemon()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    override fun onCleared() {
        val bridge = currentBridge
        val scope = daemonScope
        currentBridge = null
        if (bridge != null && scope != null) {
            shutdownBridgeDxls(bridge, scope)
        }
        super.onCleared()
    }

    fun consumeToast(toastId: Long) {
        _toastEvent.update { current -> if (current?.id == toastId) null else current }
    }

    private fun emitResourceToast(resId: Int, vararg formatArgs: Any, isLong: Boolean = false) {
        _toastEvent.value = FileManagerToast.Resource(
            id = nextToastId.incrementAndGet(),
            resId = resId,
            formatArgs = formatArgs.toList(),
            isLong = isLong
        )
    }

    private fun emitTextToast(message: String, isLong: Boolean = true) {
        _toastEvent.value = FileManagerToast.Text(
            id = nextToastId.incrementAndGet(),
            message = message,
            isLong = isLong
        )
    }

    fun loadDirectory(targetPath: String, appContext: Context?) {
        val bridge = currentBridge ?: return
        val scopeForDaemon = daemonScope ?: vmScope
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, error = null) }

        val job = vmScope.launch(ioDispatcher) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val daemonReady = bridge.ensureDxlsDaemon(appContext, scopeForDaemon)
                if (!daemonReady) {
                    throw DxlsDaemonConnectionException()
                }
                val result = bridge.listDirectory(targetPath)
                withContext(mainDispatcher) {
                    if (loadJob !== thisJob) return@withContext
                    _uiState.update {
                        it.copy(
                            currentPath = result.currentPath,
                            fileList = result.items,
                            isDirectoryWritable = result.isDirectoryWritable,
                            isLoading = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: DxlsDaemonConnectionException) {
                withContext(mainDispatcher) {
                    if (loadJob !== thisJob) return@withContext
                    _uiState.update {
                        it.copy(
                            error = FileManagerError.Resource(R.string.file_manager_daemon_connect_failed),
                            isLoading = false
                        )
                    }
                }
            } catch (_: DirectoryNotReadableException) {
                withContext(mainDispatcher) {
                    if (loadJob !== thisJob) return@withContext
                    _uiState.update {
                        it.copy(
                            error = FileManagerError.Resource(R.string.file_manager_read_denied),
                            isLoading = false
                        )
                    }
                }
            } catch (err: Exception) {
                withContext(mainDispatcher) {
                    if (loadJob !== thisJob) return@withContext
                    val msg = err.message?.takeIf { it.isNotBlank() }
                    _uiState.update {
                        it.copy(
                            error = if (msg != null) {
                                FileManagerError.Text(msg)
                            } else {
                                FileManagerError.Resource(R.string.file_manager_list_failed)
                            },
                            isLoading = false
                        )
                    }
                }
            }
        }
        loadJob = job
    }

    fun toggleSearch() {
        _uiState.update { it.copy(isSearching = !it.isSearching) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearSearch() {
        _uiState.update { it.copy(searchQuery = "") }
    }

    fun handleBack(onNavigateBack: () -> Unit, appContext: Context?) {
        val state = _uiState.value
        if (state.activeDialog != ActiveFileDialog.NONE) {
            dismissDialog()
        } else if (state.isSearching) {
            _uiState.update { it.copy(isSearching = false, searchQuery = "") }
        } else if (state.currentPath != Constants.DEFAULT_REMOTE_BROWSE_PATH && state.currentPath != "/") {
            val parent = java.io.File(state.currentPath).parent ?: Constants.DEFAULT_REMOTE_BROWSE_PATH
            loadDirectory(parent, appContext)
        } else {
            onNavigateBack()
        }
    }

    fun requestPush(launchPicker: () -> Unit) {
        val bridge = currentBridge ?: return
        if (!_uiState.value.isDirectoryWritable) {
            emitResourceToast(R.string.file_manager_write_denied, isLong = true)
        } else {
            pendingPushTarget = PendingPushTarget(
                deviceId = bridge.deviceId,
                clientToken = bridge.clientToken,
                targetDir = _uiState.value.currentPath
            )
            launchPicker()
        }
    }

    fun handlePushUris(uris: List<Uri>, appContext: Context) {
        val target = pendingPushTarget
        pendingPushTarget = null
        val bridge = currentBridge ?: return
        if (target == null || target.deviceId != bridge.deviceId || target.clientToken !== bridge.clientToken) {
            return
        }
        if (uris.isEmpty()) return
        val targetDir = target.targetDir

        val job = vmScope.launch(ioDispatcher) {
            for (uri in uris) {
                val (fileName, fileSize) = FileUtils.resolveNameAndSize(
                    appContext,
                    uri,
                    defaultName = "file_${System.currentTimeMillis()}"
                )
                val remoteDest = if (targetDir == "/") "/$fileName" else "$targetDir/$fileName"
                val pendingItem = RemoteFileItem(
                    name = fileName,
                    path = remoteDest,
                    isDirectory = false,
                    size = fileSize,
                    isPendingUpload = true,
                    isUploading = true
                )

                withContext(mainDispatcher) {
                    _uiState.update { state ->
                        state.copy(fileList = state.fileList.filterNot { it.path == remoteDest } + pendingItem)
                    }
                }

                try {
                    bridge.pushFile(
                        appContext = appContext,
                        uri = uri,
                        remotePath = remoteDest,
                        onProgress = { bytesDone ->
                            if (fileSize > 0) {
                                val progress = (bytesDone.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f)
                                vmScope.launch(mainDispatcher) {
                                    _uiState.update { state ->
                                        state.copy(
                                            fileList = state.fileList.map {
                                                if (it.path == remoteDest) it.copy(uploadProgress = progress) else it
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                    withContext(mainDispatcher) {
                        _uiState.update { state ->
                            state.copy(
                                fileList = state.fileList.map {
                                    if (it.path == remoteDest) {
                                        it.copy(isUploading = false, isPendingUpload = false, uploadProgress = 1f)
                                    } else {
                                        it
                                    }
                                }
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Exception) {
                    withContext(mainDispatcher) {
                        emitResourceToast(
                            R.string.file_manager_upload_failed,
                            fileName,
                            err.message ?: "",
                            isLong = true
                        )
                        _uiState.update { state ->
                            state.copy(fileList = state.fileList.filter { it.path != remoteDest })
                        }
                    }
                }
            }
            withContext(mainDispatcher) {
                if (currentBridge === bridge) {
                    loadDirectory(targetDir, appContext)
                }
            }
        }
        trackActionJob(job)
    }

    private fun trackActionJob(job: Job) {
        actionJobs.add(job)
        job.invokeOnCompletion {
            vmScope.launch(mainDispatcher) {
                actionJobs.remove(job)
            }
        }
    }

    fun requestDownload(item: RemoteFileItem, launchPicker: (String) -> Unit) {
        val bridge = currentBridge ?: return
        _uiState.update { it.copy(selectedItem = item) }
        if (item.isDirectory) {
            emitResourceToast(R.string.file_manager_folder_download_unsupported)
        } else {
            pendingDownloadTarget = PendingDownloadTarget(
                item = item,
                deviceId = bridge.deviceId,
                clientToken = bridge.clientToken
            )
            launchPicker(item.name)
        }
    }

    fun handlePullUri(localUri: Uri?, appContext: Context) {
        handlePullItem(localUri, appContext)
    }

    internal fun handlePullItem(localUri: Any?, appContext: Context?) {
        val target = pendingDownloadTarget
        pendingDownloadTarget = null
        val bridge = currentBridge ?: return
        if (target == null || target.deviceId != bridge.deviceId || target.clientToken !== bridge.clientToken) {
            return
        }
        val item = target.item
        if (localUri == null) return

        val job = vmScope.launch(ioDispatcher) {
            withContext(mainDispatcher) {
                _uiState.update { state ->
                    state.copy(
                        fileList = state.fileList.map {
                            if (it.path == item.path) it.copy(isDownloading = true, downloadProgress = 0f) else it
                        }
                    )
                }
            }

            try {
                bridge.pullFile(
                    appContext = appContext,
                    remotePath = item.path,
                    uri = localUri,
                    onProgress = { bytesDone ->
                        if (item.size > 0) {
                            val progress = (bytesDone.toFloat() / item.size.toFloat()).coerceIn(0f, 1f)
                            vmScope.launch(mainDispatcher) {
                                _uiState.update { state ->
                                    state.copy(
                                        fileList = state.fileList.map {
                                            if (it.path == item.path) it.copy(downloadProgress = progress) else it
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
                withContext(mainDispatcher) {
                    _uiState.update { state ->
                        state.copy(
                            fileList = state.fileList.map {
                                if (it.path == item.path) it.copy(isDownloading = false, downloadProgress = 1f) else it
                            }
                        )
                    }
                    emitResourceToast(R.string.file_manager_download_success, item.name)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                withContext(mainDispatcher) {
                    _uiState.update { state ->
                        state.copy(
                            fileList = state.fileList.map {
                                if (it.path == item.path) it.copy(isDownloading = false) else it
                            }
                        )
                    }
                    emitResourceToast(R.string.file_manager_download_failed, err.message ?: "", isLong = true)
                }
            }
        }
        trackActionJob(job)
    }

    fun openPropertiesDialog(item: RemoteFileItem) {
        _uiState.update { it.copy(selectedItem = item, activeDialog = ActiveFileDialog.PROPERTIES) }
    }

    fun openCreateFolderDialog() {
        if (!_uiState.value.isDirectoryWritable) {
            emitResourceToast(R.string.file_manager_write_denied, isLong = true)
        } else {
            _uiState.update { it.copy(dialogInputValue = "", activeDialog = ActiveFileDialog.CREATE_FOLDER) }
        }
    }

    fun openRenameDialog(item: RemoteFileItem) {
        _uiState.update {
            it.copy(
                selectedItem = item,
                dialogInputValue = item.path,
                activeDialog = ActiveFileDialog.RENAME
            )
        }
    }

    fun openDeleteDialog(item: RemoteFileItem) {
        _uiState.update { it.copy(selectedItem = item, activeDialog = ActiveFileDialog.DELETE) }
    }

    fun updateDialogInput(value: String) {
        _uiState.update { it.copy(dialogInputValue = value) }
    }

    fun dismissDialog() {
        _uiState.update { it.copy(activeDialog = ActiveFileDialog.NONE) }
    }

    fun confirmCreateFolder(appContext: Context?) {
        val state = _uiState.value
        val name = state.dialogInputValue.trim()
        val bridge = currentBridge ?: return
        if (name.isEmpty()) return

        _uiState.update { it.copy(isOperating = true) }
        val job = vmScope.launch(ioDispatcher) {
            val target = if (state.currentPath == "/") "/$name" else "${state.currentPath}/$name"
            var errorMsg: String? = null
            var hasError = false
            try {
                bridge.createFolder(target)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                hasError = true
                errorMsg = err.message?.takeIf { it.isNotBlank() }
            }
            withContext(mainDispatcher) {
                if (currentBridge === bridge) {
                    _uiState.update { it.copy(isOperating = false, activeDialog = ActiveFileDialog.NONE) }
                    if (hasError) {
                        if (errorMsg != null) {
                            emitTextToast(errorMsg!!)
                        } else {
                            emitResourceToast(R.string.file_manager_create_folder_failed, isLong = true)
                        }
                    } else {
                        loadDirectory(state.currentPath, appContext)
                    }
                }
            }
        }
        trackActionJob(job)
    }

    fun confirmRename(appContext: Context?) {
        val state = _uiState.value
        val item = state.selectedItem ?: return
        val newPath = state.dialogInputValue.trim()
        val bridge = currentBridge ?: return
        if (newPath.isEmpty()) return

        _uiState.update { it.copy(isOperating = true) }
        val job = vmScope.launch(ioDispatcher) {
            var errorMsg: String? = null
            var hasError = false
            try {
                bridge.renameItem(item.path, newPath)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                hasError = true
                errorMsg = err.message?.takeIf { it.isNotBlank() }
            }
            withContext(mainDispatcher) {
                if (currentBridge === bridge) {
                    _uiState.update { it.copy(isOperating = false, activeDialog = ActiveFileDialog.NONE) }
                    if (hasError) {
                        if (errorMsg != null) {
                            emitTextToast(errorMsg!!)
                        } else {
                            emitResourceToast(R.string.file_manager_rename_failed, isLong = true)
                        }
                    } else {
                        loadDirectory(state.currentPath, appContext)
                    }
                }
            }
        }
        trackActionJob(job)
    }

    fun confirmDelete(appContext: Context?) {
        val state = _uiState.value
        val item = state.selectedItem ?: return
        val bridge = currentBridge ?: return

        _uiState.update { it.copy(isOperating = true) }
        val job = vmScope.launch(ioDispatcher) {
            var errorMsg: String? = null
            var hasError = false
            try {
                bridge.deleteItem(item.path)
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                hasError = true
                errorMsg = err.message?.takeIf { it.isNotBlank() }
            }
            withContext(mainDispatcher) {
                if (currentBridge === bridge) {
                    _uiState.update { it.copy(isOperating = false, activeDialog = ActiveFileDialog.NONE) }
                    if (hasError) {
                        if (errorMsg != null) {
                            emitTextToast(errorMsg!!)
                        } else {
                            emitResourceToast(R.string.file_manager_delete_failed, isLong = true)
                        }
                    } else {
                        loadDirectory(state.currentPath, appContext)
                    }
                }
            }
        }
        trackActionJob(job)
    }
}
