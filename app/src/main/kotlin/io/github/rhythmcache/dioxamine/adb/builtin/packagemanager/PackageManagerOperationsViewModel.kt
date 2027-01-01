package io.github.rhythmcache.dioxamine.adb.builtin.packagemanager

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.core.AppLogger
import io.github.rhythmcache.dioxamine.core.LONG_SHELL_TIMEOUT_MS
import io.github.rhythmcache.dioxamine.core.executeShell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

enum class PackageOperationKind {
    INSTALL,
    UNINSTALL
}

data class PackageOperationProgress(
    val kind: PackageOperationKind,
    val deviceId: String,
    val deviceLabel: String,
    val appLabel: String? = null
)

sealed interface PackageOperationEvent {
    val id: Long
    val deviceId: String
    val deviceLabel: String

    data class InstallSucceeded(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String
    ) : PackageOperationEvent

    data class InstallFailed(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val error: String
    ) : PackageOperationEvent

    data class UninstallSucceeded(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val packageName: String,
        val appLabel: String
    ) : PackageOperationEvent

    data class UninstallFailed(
        override val id: Long,
        override val deviceId: String,
        override val deviceLabel: String,
        val error: String
    ) : PackageOperationEvent
}

internal interface PackageTargetHandle {
    val deviceId: String
    val deviceLabel: String
    suspend fun install(appContext: Context?, uris: List<Any>)
    suspend fun uninstall(packageName: String): String
}

internal class AdbPackageTargetHandle(
    override val deviceId: String,
    override val deviceLabel: String,
    private val client: AdbClient,
    private val supportsShellV2: Boolean
) : PackageTargetHandle {
    @Suppress("UNCHECKED_CAST")
    override suspend fun install(appContext: Context?, uris: List<Any>) {
        val context = requireNotNull(appContext) { "Application context is required for install" }
        PackageManagerHelpers.installPackages(context, client, supportsShellV2, uris as List<Uri>)
    }

    override suspend fun uninstall(packageName: String): String {
        return client.executeShell("pm uninstall $packageName", supportsShellV2, LONG_SHELL_TIMEOUT_MS)
    }
}

class PackageManagerOperationsViewModel internal constructor(
    private val scopeOverride: CoroutineScope? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    constructor() : this(scopeOverride = null, ioDispatcher = Dispatchers.IO)

    private val operationScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val nextEventId = AtomicLong(0L)
    private var activeJob: Job? = null
    private var pendingInstallTarget: PackageTargetHandle? = null

    private val _activeOperation = MutableStateFlow<PackageOperationProgress?>(null)
    val activeOperation: StateFlow<PackageOperationProgress?> = _activeOperation.asStateFlow()

    private val _latestEvent = MutableStateFlow<PackageOperationEvent?>(null)
    val latestEvent: StateFlow<PackageOperationEvent?> = _latestEvent.asStateFlow()

    internal fun setPendingInstallTarget(target: PackageTargetHandle) {
        pendingInstallTarget = target
    }

    internal fun startPendingInstall(
        appContext: Context?,
        uris: List<Uri>
    ): Boolean = startPendingInstallItems(appContext, uris)

    internal fun startPendingInstallItems(
        appContext: Context?,
        uris: List<Any>
    ): Boolean {
        val target = pendingInstallTarget
        pendingInstallTarget = null
        if (target == null) return false
        return startInstallItems(appContext, target, uris)
    }

    internal suspend fun awaitActiveOperation() {
        activeJob?.join()
    }

    internal fun startInstall(
        appContext: Context?,
        target: PackageTargetHandle,
        uris: List<Uri>
    ): Boolean = startInstallItems(appContext, target, uris)

    internal fun startInstallItems(
        appContext: Context?,
        target: PackageTargetHandle,
        uris: List<Any>
    ): Boolean {
        if (uris.isEmpty() || activeJob?.isActive == true) {
            return false
        }
        val applicationContext = appContext?.applicationContext
        _activeOperation.value = PackageOperationProgress(
            kind = PackageOperationKind.INSTALL,
            deviceId = target.deviceId,
            deviceLabel = target.deviceLabel
        )
        activeJob = operationScope.launch(ioDispatcher) {
            try {
                target.install(applicationContext, uris)
                _latestEvent.value = PackageOperationEvent.InstallSucceeded(
                    id = nextEventId.incrementAndGet(),
                    deviceId = target.deviceId,
                    deviceLabel = target.deviceLabel
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("PkgManager", "Install failed on ${target.deviceId}", e)
                _latestEvent.value = PackageOperationEvent.InstallFailed(
                    id = nextEventId.incrementAndGet(),
                    deviceId = target.deviceId,
                    deviceLabel = target.deviceLabel,
                    error = e.message ?: ""
                )
            } finally {
                _activeOperation.value = null
            }
        }
        return true
    }

    internal fun startUninstall(
        target: PackageTargetHandle,
        packageName: String,
        appLabel: String
    ): Boolean {
        if (activeJob?.isActive == true) {
            return false
        }
        _activeOperation.value = PackageOperationProgress(
            kind = PackageOperationKind.UNINSTALL,
            deviceId = target.deviceId,
            deviceLabel = target.deviceLabel,
            appLabel = appLabel
        )
        activeJob = operationScope.launch(ioDispatcher) {
            try {
                val out = target.uninstall(packageName)
                val success = out.contains("Success", ignoreCase = true)
                _latestEvent.value = if (success) {
                    PackageOperationEvent.UninstallSucceeded(
                        id = nextEventId.incrementAndGet(),
                        deviceId = target.deviceId,
                        deviceLabel = target.deviceLabel,
                        packageName = packageName,
                        appLabel = appLabel
                    )
                } else {
                    PackageOperationEvent.UninstallFailed(
                        id = nextEventId.incrementAndGet(),
                        deviceId = target.deviceId,
                        deviceLabel = target.deviceLabel,
                        error = out.trim()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("PkgManager", "Uninstall failed for $packageName on ${target.deviceId}", e)
                _latestEvent.value = PackageOperationEvent.UninstallFailed(
                    id = nextEventId.incrementAndGet(),
                    deviceId = target.deviceId,
                    deviceLabel = target.deviceLabel,
                    error = e.message ?: ""
                )
            } finally {
                _activeOperation.value = null
            }
        }
        return true
    }

    fun consumeEvent(eventId: Long) {
        if (_latestEvent.value?.id == eventId) {
            _latestEvent.value = null
        }
    }

    companion object {
        fun shouldRefreshForDevice(event: PackageOperationEvent, activeDeviceId: String?): Boolean {
            return activeDeviceId != null && activeDeviceId == event.deviceId
        }
    }
}
