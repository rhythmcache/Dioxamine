package io.github.rhythmcache.dioxamine.adb.builtin.packagemanager

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.AppLogger
import io.github.rhythmcache.dioxamine.core.executeShell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

internal interface PackageManagerClientBridge {
    val deviceId: String
    val deviceLabel: String
    val clientToken: Any?
    suspend fun streamPackages(appContext: Context?, onItem: suspend (AppPackageItem) -> Unit)
    suspend fun pullPackage(appContext: Context?, app: AppPackageItem, uri: Any)
    suspend fun executeShell(command: String): String
}

internal class AdbPackageManagerClientBridge(
    override val deviceId: String,
    override val deviceLabel: String,
    private val client: AdbClient,
    private val supportsShellV2: Boolean
) : PackageManagerClientBridge {
    override val clientToken: Any get() = client

    override suspend fun streamPackages(appContext: Context?, onItem: suspend (AppPackageItem) -> Unit) {
        val context = requireNotNull(appContext) { "Application context is required to load packages" }
        PackageManagerHelpers.streamPackages(context, client, onItem)
    }

    override suspend fun pullPackage(appContext: Context?, app: AppPackageItem, uri: Any) {
        val context = requireNotNull(appContext) { "Application context is required to pull packages" }
        PackageManagerHelpers.pullPackage(context, client, app, uri as Uri)
    }

    override suspend fun executeShell(command: String): String {
        return client.executeShell(command, supportsShellV2)
    }
}

private data class PendingPullTarget(
    val app: AppPackageItem,
    val deviceId: String,
    val deviceLabel: String
)

class PackageManagerViewModel internal constructor(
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

    private val _uiState = MutableStateFlow(PackageManagerUiState())
    val uiState: StateFlow<PackageManagerUiState> = _uiState.asStateFlow()

    private val _toastEvent = MutableStateFlow<PackageManagerToast?>(null)
    val toastEvent: StateFlow<PackageManagerToast?> = _toastEvent.asStateFlow()

    private val nextToastId = AtomicLong(0L)
    private var currentBridge: PackageManagerClientBridge? = null
    private var pendingPullTarget: PendingPullTarget? = null
    private var loadJob: Job? = null
    private var pullJob: Job? = null
    private val actionJobs = mutableSetOf<Job>()

    internal fun updateConnection(bridge: PackageManagerClientBridge?, appContext: Context?) {
        val sameConnection = currentBridge?.deviceId == bridge?.deviceId &&
            currentBridge?.clientToken === bridge?.clientToken
        if (sameConnection) {
            currentBridge = bridge
            return
        }

        cancelJobs()
        currentBridge = bridge

        _uiState.update {
            it.copy(
                appList = emptyList(),
                isLoading = false,
                isPulling = false,
                selectedAppForInfo = null,
                selectedAppForPermissions = null,
                selectedAppForUninstall = null
            )
        }

        if (bridge != null) {
            loadPackages(appContext)
        }
    }

    fun loadPackages(appContext: Context?) {
        val bridge = currentBridge ?: return
        val targetDeviceId = bridge.deviceId
        val applicationContext = appContext?.applicationContext

        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, appList = emptyList()) }

        val launched = vmScope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            try {
                bridge.streamPackages(applicationContext) { item ->
                    currentCoroutineContext().ensureActive()
                    withContext(mainDispatcher) {
                        if (currentBridge?.deviceId == targetDeviceId && loadJob === currentJob) {
                            _uiState.update { state -> state.copy(appList = state.appList + item) }
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                withContext(mainDispatcher) {
                    if (currentBridge?.deviceId == targetDeviceId && loadJob === currentJob) {
                        _uiState.update { it.copy(isLoading = false) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Exception) {
                currentCoroutineContext().ensureActive()
                AppLogger.e("PKGDUMP_DIAGNOSTIC", ">>> [PKGDUMP_DIAGNOSTIC] STREAM_FAILED: ${err.message}", err)
                withContext(mainDispatcher) {
                    if (currentBridge?.deviceId == targetDeviceId && loadJob === currentJob) {
                        _uiState.update { it.copy(isLoading = false) }
                        emitResourceToast(R.string.pkg_manager_dump_failed, listOf(err.message ?: ""), isLong = true)
                    }
                }
            }
        }
        loadJob = launched
        launched.start()
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleSearchActive() {
        _uiState.update { it.copy(isSearchActive = !it.isSearchActive) }
    }

    fun closeSearch() {
        _uiState.update { it.copy(isSearchActive = false, searchQuery = "") }
    }

    fun setFilterDropdownExpanded(expanded: Boolean) {
        _uiState.update { it.copy(filterDropdownExpanded = expanded) }
    }

    fun selectFilter(filter: AppFilter) {
        _uiState.update { it.copy(selectedFilter = filter, filterDropdownExpanded = false) }
    }

    fun showInfoDialog(app: AppPackageItem?) {
        _uiState.update { it.copy(selectedAppForInfo = app) }
    }

    fun showPermissionsDialog(app: AppPackageItem?) {
        _uiState.update { it.copy(selectedAppForPermissions = app) }
    }

    fun showUninstallDialog(app: AppPackageItem?) {
        _uiState.update { it.copy(selectedAppForUninstall = app) }
    }

    fun requestPull(app: AppPackageItem): Boolean {
        if (pullJob?.isActive == true) return false
        val bridge = currentBridge ?: return false
        pendingPullTarget = PendingPullTarget(
            app = app,
            deviceId = bridge.deviceId,
            deviceLabel = bridge.deviceLabel
        )
        _uiState.update { it.copy(hasPendingPull = true) }
        return true
    }

    fun cancelPendingPull() {
        pendingPullTarget = null
        _uiState.update { it.copy(hasPendingPull = false) }
    }

    fun handlePullResult(appContext: Context?, uri: Any?) {
        val pending = pendingPullTarget
        pendingPullTarget = null
        _uiState.update { it.copy(hasPendingPull = false) }

        if (uri == null || pending == null || pullJob?.isActive == true) return

        val bridge = currentBridge
        if (bridge == null || bridge.deviceId != pending.deviceId) {
            emitResourceToast(
                R.string.pkg_manager_pull_device_changed,
                listOf(pending.deviceLabel),
                isLong = true
            )
            return
        }

        val applicationContext = appContext?.applicationContext
        val targetDeviceId = bridge.deviceId
        _uiState.update { it.copy(isPulling = true) }

        pullJob = vmScope.launch(ioDispatcher) {
            try {
                bridge.pullPackage(applicationContext, pending.app, uri)
                currentCoroutineContext().ensureActive()
                withContext(mainDispatcher) {
                    if (currentBridge?.deviceId == targetDeviceId) {
                        emitResourceToast(R.string.pkg_manager_pull_success, listOf(pending.app.label), isLong = false)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                AppLogger.e("PkgManager", "Pull failed for ${pending.app.packageName}", e)
                withContext(mainDispatcher) {
                    if (currentBridge?.deviceId == targetDeviceId) {
                        emitResourceToast(R.string.pkg_manager_pull_failed, listOf(e.message ?: ""), isLong = true)
                    }
                }
            } finally {
                withContext(mainDispatcher) {
                    _uiState.update { it.copy(isPulling = false) }
                }
            }
        }
    }

    fun toggleEnableDisable(app: AppPackageItem) {
        val bridge = currentBridge ?: return
        val targetDeviceId = bridge.deviceId
        launchAction {
            val action = if (app.isEnabled) "disable-user --user 0" else "enable"
            val cmd = "pm $action ${app.packageName}"
            val out = bridge.executeShell(cmd)
            currentCoroutineContext().ensureActive()
            withContext(mainDispatcher) {
                if (currentBridge?.deviceId != targetDeviceId) return@withContext

                val success = out.contains(app.packageName, ignoreCase = true) ||
                    out.contains("new state", ignoreCase = true) ||
                    out.isBlank()
                if (success) {
                    _uiState.update { state ->
                        state.copy(
                            appList = state.appList.map {
                                if (it.packageName == app.packageName) it.copy(isEnabled = !app.isEnabled) else it
                            }
                        )
                    }
                    val msgRes = if (app.isEnabled) R.string.pkg_manager_disable_success else R.string.pkg_manager_enable_success
                    emitResourceToast(msgRes, listOf(app.label), isLong = false)
                } else {
                    emitTextToast(out.trim(), isLong = true)
                }
            }
        }
    }

    fun forceStop(app: AppPackageItem) {
        val bridge = currentBridge ?: return
        val targetDeviceId = bridge.deviceId
        launchAction {
            bridge.executeShell("am force-stop ${app.packageName}")
            currentCoroutineContext().ensureActive()
            withContext(mainDispatcher) {
                if (currentBridge?.deviceId == targetDeviceId) {
                    emitResourceToast(R.string.pkg_manager_force_stop_success, listOf(app.label), isLong = false)
                }
            }
        }
    }

    fun openAppSettings(app: AppPackageItem) {
        val bridge = currentBridge ?: return
        launchAction {
            bridge.executeShell("am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:${app.packageName}")
        }
    }

    fun grantPermission(permissionName: String, command: String) {
        val bridge = currentBridge ?: return
        val targetDeviceId = bridge.deviceId
        launchAction {
            val out = bridge.executeShell(command).trim()
            currentCoroutineContext().ensureActive()
            withContext(mainDispatcher) {
                if (currentBridge?.deviceId != targetDeviceId) return@withContext

                val isError = out.contains("Error", ignoreCase = true) ||
                    out.contains("Exception", ignoreCase = true) ||
                    out.contains("SecurityException", ignoreCase = true) ||
                    out.contains("not requested", ignoreCase = true) ||
                    out.contains("Operation not allowed", ignoreCase = true) ||
                    out.contains("Failure", ignoreCase = true) ||
                    out.contains("unknown", ignoreCase = true)
                if (isError) {
                    emitResourceToast(R.string.pkg_manager_perm_failed, listOf(out), isLong = true)
                } else {
                    emitResourceToast(R.string.pkg_manager_perm_granted, listOf(permissionName), isLong = false)
                }
            }
        }
    }

    fun removePackageIfActive(deviceId: String, packageName: String) {
        if (currentBridge?.deviceId != deviceId) return
        _uiState.update { state ->
            state.copy(appList = state.appList.filterNot { it.packageName == packageName })
        }
    }

    fun consumeToast(toastId: Long) {
        if (_toastEvent.value?.id == toastId) {
            _toastEvent.value = null
        }
    }

    internal suspend fun awaitJobsForTest() {
        loadJob?.join()
        pullJob?.join()
        actionJobs.toList().forEach { it.join() }
    }

    private fun launchAction(block: suspend () -> Unit) {
        val job = vmScope.launch(ioDispatcher) {
            block()
        }
        synchronized(actionJobs) {
            actionJobs.add(job)
        }
        job.invokeOnCompletion {
            synchronized(actionJobs) {
                actionJobs.remove(job)
            }
        }
    }

    private fun cancelJobs() {
        loadJob?.cancel()
        loadJob = null
        pullJob?.cancel()
        pullJob = null
        synchronized(actionJobs) {
            actionJobs.toList().forEach { it.cancel() }
            actionJobs.clear()
        }
    }

    private fun emitResourceToast(resId: Int, formatArgs: List<Any> = emptyList(), isLong: Boolean) {
        _toastEvent.value = PackageManagerToast.Resource(
            id = nextToastId.incrementAndGet(),
            resId = resId,
            formatArgs = formatArgs,
            isLong = isLong
        )
    }

    private fun emitTextToast(message: String, isLong: Boolean) {
        _toastEvent.value = PackageManagerToast.Text(
            id = nextToastId.incrementAndGet(),
            message = message,
            isLong = isLong
        )
    }

    override fun onCleared() {
        cancelJobs()
        super.onCleared()
    }
}
