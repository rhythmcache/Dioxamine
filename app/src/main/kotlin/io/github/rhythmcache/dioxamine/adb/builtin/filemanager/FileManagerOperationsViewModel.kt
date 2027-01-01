package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.core.FileUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

enum class FileTransferKind {
    UPLOAD,
    DOWNLOAD
}

data class FileTransferProgress(
    val kind: FileTransferKind,
    val deviceId: String,
    val deviceLabel: String,
    val remoteDir: String,
    val remotePath: String,
    val fileName: String,
    val progress: Float = 0f
)

sealed interface FileTransferEvent {
    val id: Long
    val deviceId: String
    val deviceLabel: String

    data class UploadSucceeded(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val remoteDir: String,
        val fileName: String
    ) : FileTransferEvent

    data class UploadFailed(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val fileName: String,
        val error: String
    ) : FileTransferEvent

    data class DownloadSucceeded(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val fileName: String
    ) : FileTransferEvent

    data class DownloadFailed(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val fileName: String,
        val error: String
    ) : FileTransferEvent
}

internal interface FileTransferTargetHandle {
    val deviceId: String
    val deviceLabel: String
    val clientToken: Any?
    fun resolveNameAndSize(appContext: Context?, uri: Any, defaultName: String): Pair<String, Long>
    suspend fun pushFile(appContext: Context?, uri: Any, remotePath: String, onProgress: (Long) -> Unit)
    suspend fun pullFile(appContext: Context?, remotePath: String, uri: Any, onProgress: (Long) -> Unit)
}

internal class AdbFileTransferTargetHandle(
    override val deviceId: String,
    override val deviceLabel: String,
    private val client: AdbClient
) : FileTransferTargetHandle {
    override val clientToken: Any get() = client

    override fun resolveNameAndSize(appContext: Context?, uri: Any, defaultName: String): Pair<String, Long> {
        val context = requireNotNull(appContext) { "Application context is required to resolve file metadata" }
        return FileUtils.resolveNameAndSize(context, uri as Uri, defaultName = defaultName)
    }

    override suspend fun pushFile(appContext: Context?, uri: Any, remotePath: String, onProgress: (Long) -> Unit) {
        val context = requireNotNull(appContext) { "Application context is required to push file" }
        FileManagerHelpers.pushFile(context, client, uri as Uri, remotePath, onProgress)
    }

    override suspend fun pullFile(appContext: Context?, remotePath: String, uri: Any, onProgress: (Long) -> Unit) {
        val context = requireNotNull(appContext) { "Application context is required to pull file" }
        FileManagerHelpers.pullFile(context, client, remotePath, uri as Uri, onProgress)
    }
}

private data class PendingUploadRequest(
    val target: FileTransferTargetHandle,
    val remoteDir: String
)

private data class PendingDownloadRequest(
    val target: FileTransferTargetHandle,
    val item: RemoteFileItem
)

class FileManagerOperationsViewModel internal constructor(
    private val scopeOverride: CoroutineScope? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    constructor() : this(
        scopeOverride = null,
        ioDispatcher = Dispatchers.IO,
        mainDispatcher = Dispatchers.Main.immediate
    )

    private val operationScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val nextEventId = AtomicLong(0L)
    private var activeJob: Job? = null
    private var pendingUpload: PendingUploadRequest? = null
    private var pendingDownload: PendingDownloadRequest? = null

    private val _activeTransfer = MutableStateFlow<FileTransferProgress?>(null)
    val activeTransfer: StateFlow<FileTransferProgress?> = _activeTransfer.asStateFlow()

    private val _latestEvent = MutableStateFlow<FileTransferEvent?>(null)
    val latestEvent: StateFlow<FileTransferEvent?> = _latestEvent.asStateFlow()

    internal fun setPendingUpload(target: FileTransferTargetHandle, remoteDir: String): Boolean {
        if (activeJob?.isActive == true) return false
        pendingUpload = PendingUploadRequest(target, remoteDir)
        return true
    }

    internal fun setPendingDownload(target: FileTransferTargetHandle, item: RemoteFileItem): Boolean {
        if (activeJob?.isActive == true) return false
        pendingDownload = PendingDownloadRequest(target, item)
        return true
    }

    internal fun clearPendingForDeviceChange(deviceId: String?, clientToken: Any?) {
        val up = pendingUpload
        if (up != null && (up.target.deviceId != deviceId || up.target.clientToken !== clientToken)) {
            pendingUpload = null
        }
        val down = pendingDownload
        if (down != null && (down.target.deviceId != deviceId || down.target.clientToken !== clientToken)) {
            pendingDownload = null
        }
    }

    fun startPendingUpload(appContext: Context?, uris: List<Uri>): Boolean =
        startPendingUploadItems(appContext, uris)

    internal fun startPendingUploadItems(appContext: Context?, uris: List<Any>): Boolean {
        val request = pendingUpload
        pendingUpload = null
        if (request == null || uris.isEmpty()) return false
        if (activeJob?.isActive == true) return false

        val target = request.target
        val remoteDir = request.remoteDir

        activeJob = operationScope.launch(ioDispatcher) {
            var lastSucceededName: String? = null
            for (uri in uris) {
                val (fileName, fileSize) = target.resolveNameAndSize(
                    appContext,
                    uri,
                    defaultName = "file_${System.currentTimeMillis()}"
                )
                val remoteDest = if (remoteDir == "/") "/$fileName" else "$remoteDir/$fileName"

                withContext(mainDispatcher) {
                    _activeTransfer.value = FileTransferProgress(
                        kind = FileTransferKind.UPLOAD,
                        deviceId = target.deviceId,
                        deviceLabel = target.deviceLabel,
                        remoteDir = remoteDir,
                        remotePath = remoteDest,
                        fileName = fileName,
                        progress = 0f
                    )
                }

                try {
                    target.pushFile(
                        appContext = appContext,
                        uri = uri,
                        remotePath = remoteDest,
                        onProgress = { bytesDone ->
                            if (fileSize > 0) {
                                val progress = (bytesDone.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f)
                                operationScope.launch(mainDispatcher) {
                                    val current = _activeTransfer.value
                                    if (current != null && current.remotePath == remoteDest) {
                                        _activeTransfer.value = current.copy(progress = progress)
                                    }
                                }
                            }
                        }
                    )
                    lastSucceededName = fileName
                } catch (e: CancellationException) {
                    operationScope.launch(mainDispatcher) { _activeTransfer.value = null }
                    throw e
                } catch (err: Exception) {
                    withContext(mainDispatcher) {
                        _activeTransfer.value = null
                        _latestEvent.value = FileTransferEvent.UploadFailed(
                            id = nextEventId.incrementAndGet(),
                            deviceId = target.deviceId,
                            deviceLabel = target.deviceLabel,
                            fileName = fileName,
                            error = err.message ?: ""
                        )
                    }
                    return@launch
                }
            }

            withContext(mainDispatcher) {
                _activeTransfer.value = null
                _latestEvent.value = FileTransferEvent.UploadSucceeded(
                    id = nextEventId.incrementAndGet(),
                    deviceId = target.deviceId,
                    deviceLabel = target.deviceLabel,
                    remoteDir = remoteDir,
                    fileName = lastSucceededName ?: ""
                )
            }
        }
        return true
    }

    fun startPendingDownload(appContext: Context?, localUri: Uri?): Boolean =
        startPendingDownloadItem(appContext, localUri)

    internal fun startPendingDownloadItem(appContext: Context?, localUri: Any?): Boolean {
        val request = pendingDownload
        pendingDownload = null
        if (request == null || localUri == null) return false
        if (activeJob?.isActive == true) return false

        val target = request.target
        val item = request.item
        val remoteDir = item.path.substringBeforeLast('/').ifEmpty { "/" }

        activeJob = operationScope.launch(ioDispatcher) {
            withContext(mainDispatcher) {
                _activeTransfer.value = FileTransferProgress(
                    kind = FileTransferKind.DOWNLOAD,
                    deviceId = target.deviceId,
                    deviceLabel = target.deviceLabel,
                    remoteDir = remoteDir,
                    remotePath = item.path,
                    fileName = item.name,
                    progress = 0f
                )
            }

            try {
                target.pullFile(
                    appContext = appContext,
                    remotePath = item.path,
                    uri = localUri,
                    onProgress = { bytesDone ->
                        if (item.size > 0) {
                            val progress = (bytesDone.toFloat() / item.size.toFloat()).coerceIn(0f, 1f)
                            operationScope.launch(mainDispatcher) {
                                val current = _activeTransfer.value
                                if (current != null && current.remotePath == item.path) {
                                    _activeTransfer.value = current.copy(progress = progress)
                                }
                            }
                        }
                    }
                )
                withContext(mainDispatcher) {
                    _activeTransfer.value = null
                    _latestEvent.value = FileTransferEvent.DownloadSucceeded(
                        id = nextEventId.incrementAndGet(),
                        deviceId = target.deviceId,
                        deviceLabel = target.deviceLabel,
                        fileName = item.name
                    )
                }
            } catch (e: CancellationException) {
                operationScope.launch(mainDispatcher) { _activeTransfer.value = null }
                throw e
            } catch (err: Exception) {
                withContext(mainDispatcher) {
                    _activeTransfer.value = null
                    _latestEvent.value = FileTransferEvent.DownloadFailed(
                        id = nextEventId.incrementAndGet(),
                        deviceId = target.deviceId,
                        deviceLabel = target.deviceLabel,
                        fileName = item.name,
                        error = err.message ?: ""
                    )
                }
            }
        }
        return true
    }

    fun consumeEvent(eventId: Long) {
        _latestEvent.value = _latestEvent.value?.takeIf { it.id != eventId }
    }
}
