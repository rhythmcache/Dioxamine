package io.github.rhythmcache.dioxamine.plugin


import io.github.rhythmcache.dioxamine.plugin.data.PluginIndexItem
import io.github.rhythmcache.dioxamine.plugin.data.PluginInstallResult
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.data.PluginOperationsRepository
import io.github.rhythmcache.dioxamine.plugin.data.PluginRepository
import io.github.rhythmcache.dioxamine.plugin.data.PluginUpdateInfo
import io.github.rhythmcache.dioxamine.plugin.data.downloadAndInstallPlugin
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionGate
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionStore
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PluginBusyOperation {
    INSTALL,
    UPDATE,
    UNINSTALL,
}

sealed interface PluginOperationToast {
    data class InstallSuccess(val name: String) : PluginOperationToast
    data class UpdateSuccess(val name: String, val version: String) : PluginOperationToast
    data object UpdateRejected : PluginOperationToast
    data class InstallError(val message: String) : PluginOperationToast
    data class Uninstalled(val name: String) : PluginOperationToast
}

internal interface PluginOperationsBridge {
    suspend fun installZipUri(repo: PluginOperationsRepository, uri: Uri): PluginInstallResult
    suspend fun downloadAndInstallUpdate(
        repo: PluginOperationsRepository,
        manifest: PluginManifest,
        updateInfo: PluginUpdateInfo,
    ): PluginInstallResult

    suspend fun downloadAndInstallOnlinePlugin(
        appContext: Context?,
        repo: PluginOperationsRepository,
        plugin: PluginIndexItem,
    ): PluginInstallResult

    suspend fun uninstall(repo: PluginOperationsRepository, pluginId: String): Boolean
    fun resetPluginPermissions(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        pluginId: String,
    )
}

private object DefaultPluginOperationsBridge : PluginOperationsBridge {
    private fun resolveStore(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
    ): PluginPermissionStore {
        permissionStore?.let { return it }
        permissionGate?.store?.let { return it }
        val ctx = requireNotNull(appContext) { "Application context is required for PluginPermissionStore" }
        return PluginPermissionStore(ctx.applicationContext)
    }

    override suspend fun installZipUri(repo: PluginOperationsRepository, uri: Uri): PluginInstallResult =
        repo.install(uri)

    override suspend fun downloadAndInstallUpdate(
        repo: PluginOperationsRepository,
        manifest: PluginManifest,
        updateInfo: PluginUpdateInfo,
    ): PluginInstallResult = repo.downloadAndInstallUpdate(manifest, updateInfo)

    override suspend fun downloadAndInstallOnlinePlugin(
        appContext: Context?,
        repo: PluginOperationsRepository,
        plugin: PluginIndexItem,
    ): PluginInstallResult {
        val ctx = requireNotNull(appContext) { "Application context is required to download plugin" }
        return downloadAndInstallPlugin(ctx.applicationContext, repo as PluginRepository, plugin)
    }

    override suspend fun uninstall(repo: PluginOperationsRepository, pluginId: String): Boolean =
        repo.uninstall(pluginId)

    override fun resetPluginPermissions(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        pluginId: String,
    ) {
        resolveStore(appContext, permissionStore, permissionGate).resetPlugin(pluginId)
        permissionGate?.clearSession(pluginId)
    }
}

class PluginOperationsViewModel internal constructor(
    private val bridge: PluginOperationsBridge = DefaultPluginOperationsBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : ViewModel() {

    constructor() : this(
        bridge = DefaultPluginOperationsBridge,
        scopeOverride = null,
        mainDispatcher = Dispatchers.Main.immediate,
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _busyPluginOps = MutableStateFlow<Map<String, PluginBusyOperation>>(emptyMap())
    val busyPluginOps: StateFlow<Map<String, PluginBusyOperation>> = _busyPluginOps.asStateFlow()

    private val _isInstallingZip = MutableStateFlow(false)
    val isInstallingZip: StateFlow<Boolean> = _isInstallingZip.asStateFlow()

    private val _toastEvents = Channel<PluginOperationToast>(Channel.BUFFERED)
    val toastEvents: Flow<PluginOperationToast> = _toastEvents.receiveAsFlow()

    internal fun installZipUri(repo: PluginOperationsRepository, uri: Uri) {
        if (_isInstallingZip.value) return
        _isInstallingZip.value = true
        vmScope.launch(mainDispatcher) {
            try {
                val result = bridge.installZipUri(repo, uri)
                emitInstallToast(result)
            } finally {
                _isInstallingZip.value = false
            }
        }
    }

    internal fun updatePlugin(
        repo: PluginOperationsRepository,
        manifest: PluginManifest,
        updateInfo: PluginUpdateInfo,
    ) {
        if (manifest.id in _busyPluginOps.value) return
        _busyPluginOps.update { it + (manifest.id to PluginBusyOperation.UPDATE) }
        vmScope.launch(mainDispatcher) {
            try {
                val result = bridge.downloadAndInstallUpdate(repo, manifest, updateInfo)
                emitInstallToast(result)
            } finally {
                _busyPluginOps.update { it - manifest.id }
            }
        }
    }

    internal fun installOnlinePlugin(
        appContext: Context?,
        repo: PluginOperationsRepository,
        plugin: PluginIndexItem,
    ) {
        if (plugin.id in _busyPluginOps.value) return
        _busyPluginOps.update { it + (plugin.id to PluginBusyOperation.INSTALL) }
        vmScope.launch(mainDispatcher) {
            try {
                val result = bridge.downloadAndInstallOnlinePlugin(appContext, repo, plugin)
                emitInstallToast(result)
            } finally {
                _busyPluginOps.update { it - plugin.id }
            }
        }
    }

    internal fun uninstallPlugin(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        repo: PluginOperationsRepository,
        manifest: PluginManifest,
    ) {
        if (manifest.id in _busyPluginOps.value) return
        _busyPluginOps.update { it + (manifest.id to PluginBusyOperation.UNINSTALL) }
        vmScope.launch(mainDispatcher) {
            try {
                val success = bridge.uninstall(repo, manifest.id)
                if (success) {
                    bridge.resetPluginPermissions(appContext, permissionStore, permissionGate, manifest.id)
                    _toastEvents.send(PluginOperationToast.Uninstalled(manifest.name))
                }
            } finally {
                _busyPluginOps.update { it - manifest.id }
            }
        }
    }

    private suspend fun emitInstallToast(result: PluginInstallResult) {
        val toast = when (result) {
            is PluginInstallResult.Installed -> PluginOperationToast.InstallSuccess(result.manifest.name)
            is PluginInstallResult.Updated -> PluginOperationToast.UpdateSuccess(result.new.name, result.new.version)
            is PluginInstallResult.UpdateRejected -> PluginOperationToast.UpdateRejected
            is PluginInstallResult.Error -> PluginOperationToast.InstallError(result.message)
        }
        _toastEvents.send(toast)
    }
}
