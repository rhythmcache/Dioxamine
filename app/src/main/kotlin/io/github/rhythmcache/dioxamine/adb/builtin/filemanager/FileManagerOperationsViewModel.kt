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
import kotlinx.coroutines.flow.update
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

    data class UploadFinished(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val remoteDir: String,
        val lastSucceededName: String?,
        val failures: List<Pair<String, String>>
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

    data class TransferCancelledDeviceChanged(
        override val id: Long,
        override val deviceId: String = "",
        override val deviceLabel: String = ""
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
    private var droppedUploadDueToDeviceChange = false
    private var droppedDownloadDueToDeviceChange = false

    private val _activeTransfer = MutableStateFlow<FileTransferProgress?>(null)
    val activeTransfer: StateFlow<FileTransferProgress?> = _activeTransfer.asStateFlow()

    private val _latestEvent = MutableStateFlow<FileTransferEvent?>(null)
    val latestEvent: StateFlow<FileTransferEvent?> = _latestEvent.asStateFlow()

    internal fun setPendingUpload(target: FileTransferTargetHandle, remoteDir: String): Boolean {
        if (activeJob?.isActive == true) return false
        droppedUploadDueToDeviceChange = false
        pendingUpload = PendingUploadRequest(target, remoteDir)
        return true
    }

    internal fun setPendingDownload(target: FileTransferTargetHandle, item: RemoteFileItem): Boolean {
        if (activeJob?.isActive == true) return false
        droppedDownloadDueToDeviceChange = false
        pendingDownload = PendingDownloadRequest(target, item)
        return true
    }

    internal fun clearPendingForDeviceChange(deviceId: String?, clientToken: Any?) {
        val up = pendingUpload
        if (up != null && (up.target.deviceId != deviceId || up.target.clientToken !== clientToken)) {
            pendingUpload = null
            droppedUploadDueToDeviceChange = true
        }
        val down = pendingDownload
        if (down != null && (down.target.deviceId != deviceId || down.target.clientToken !== clientToken)) {
            pendingDownload = null
            droppedDownloadDueToDeviceChange = true
        }
    }

    fun startPendingUpload(appContext: Context?, uris: List<Uri>): Boolean =
        startPendingUploadItems(appContext, uris)

    internal fun startPendingUploadItems(appContext: Context?, uris: List<Any>): Boolean {
        val request = pendingUpload
        pendingUpload = null
        val dropped = droppedUploadDueToDeviceChange
        droppedUploadDueToDeviceChange = false
        if (request == null) {
            if (dropped && uris.isNotEmpty()) {
                _latestEvent.value = FileTransferEvent.TransferCancelledDeviceChanged(
                    id = nextEventId.incrementAndGet()
                )
            }
            return false
        }
        if (uris.isEmpty()) return false
        if (activeJob?.isActive == true) return false

        val target = request.target
        val remoteDir = request.remoteDir

        activeJob = operationScope.launch(ioDispatcher) {
            var lastSucceededName: String? = null
            val failures = mutableListOf<Pair<String, String>>()
            for (uri in uris) {
                var fileName = "file_${System.currentTimeMillis()}"
                try {
                    val (resolvedName, fileSize) = target.resolveNameAndSize(
                        appContext,
                        uri,
                        defaultName = fileName
                    )
                    fileName = resolvedName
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

                    target.pushFile(
                        appContext = appContext,
                        uri = uri,
                        remotePath = remoteDest,
                        onProgress = { bytesDone ->
                            if (fileSize > 0) {
                                val progress = (bytesDone.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f)
                                _activeTransfer.update { current ->
                                    if (current != null && current.remotePath == remoteDest) {
                                        current.copy(progress = progress)
                                    } else {
                                        current
                                    }
                                }
                            }
                        }
                    )
                    lastSucceededName = fileName
                } catch (e: CancellationException) {
                    withContext(mainDispatcher) { _activeTransfer.value = null }
                    throw e
                } catch (err: Exception) {
                    failures.add(fileName to (err.message ?: ""))
                }
            }

            withContext(mainDispatcher) {
                _activeTransfer.value = null
                _latestEvent.value = FileTransferEvent.UploadFinished(
                    id = nextEventId.incrementAndGet(),
                    deviceId = target.deviceId,
                    deviceLabel = target.deviceLabel,
                    remoteDir = remoteDir,
                    lastSucceededName = lastSucceededName,
                    failures = failures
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
        val dropped = droppedDownloadDueToDeviceChange
        droppedDownloadDueToDeviceChange = false
        if (request == null) {
            if (dropped && localUri != null) {
                _latestEvent.value = FileTransferEvent.TransferCancelledDeviceChanged(
                    id = nextEventId.incrementAndGet()
                )
            }
            return false
        }
        if (localUri == null) return false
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
                            _activeTransfer.update { current ->
                                if (current != null && current.remotePath == item.path) {
                                    current.copy(progress = progress)
                                } else {
                                    current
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
                withContext(mainDispatcher) { _activeTransfer.value = null }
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
