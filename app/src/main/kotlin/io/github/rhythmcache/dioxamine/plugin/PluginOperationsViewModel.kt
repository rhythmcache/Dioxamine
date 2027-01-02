package io.github.rhythmcache.dioxamine.plugin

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

sealed interface PluginOperationToast {
    data class InstallSuccess(val name: String) : PluginOperationToast
    data class UpdateSuccess(val name: String, val version: String) : PluginOperationToast
    data object UpdateRejected : PluginOperationToast
    data class InstallError(val message: String) : PluginOperationToast
    data class Uninstalled(val name: String) : PluginOperationToast
}

internal interface PluginOperationsBridge {
    suspend fun installZipUri(repoToken: Any, uri: Any): PluginInstallResult
    suspend fun downloadAndInstallUpdate(
        repoToken: Any,
        manifest: PluginManifest,
        updateInfo: PluginUpdateInfo,
    ): PluginInstallResult

    suspend fun downloadAndInstallOnlinePlugin(
        appContext: Context?,
        repoToken: Any,
        plugin: PluginIndexItem,
    ): PluginInstallResult

    suspend fun uninstall(repoToken: Any, pluginId: String): Boolean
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

    override suspend fun installZipUri(repoToken: Any, uri: Any): PluginInstallResult =
        (repoToken as PluginRepository).install(uri as Uri)

    override suspend fun downloadAndInstallUpdate(
        repoToken: Any,
        manifest: PluginManifest,
        updateInfo: PluginUpdateInfo,
    ): PluginInstallResult = (repoToken as PluginRepository).downloadAndInstallUpdate(manifest, updateInfo)

    override suspend fun downloadAndInstallOnlinePlugin(
        appContext: Context?,
        repoToken: Any,
        plugin: PluginIndexItem,
    ): PluginInstallResult {
        val ctx = requireNotNull(appContext) { "Application context is required to download plugin" }
        return downloadAndInstallPlugin(ctx.applicationContext, repoToken as PluginRepository, plugin)
    }

    override suspend fun uninstall(repoToken: Any, pluginId: String): Boolean =
        (repoToken as PluginRepository).uninstall(pluginId)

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

    private val _updatingPluginIds = MutableStateFlow<Set<String>>(emptySet())
    val updatingPluginIds: StateFlow<Set<String>> = _updatingPluginIds.asStateFlow()

    private val _installingPluginIds = MutableStateFlow<Set<String>>(emptySet())
    val installingPluginIds: StateFlow<Set<String>> = _installingPluginIds.asStateFlow()

    private val _toastEvents = Channel<PluginOperationToast>(Channel.BUFFERED)
    val toastEvents: Flow<PluginOperationToast> = _toastEvents.receiveAsFlow()

    private var isInstallingZip = false
    private val uninstallingPluginIds = mutableSetOf<String>()

    fun installZipUri(repo: Any, uri: Any) {
        if (isInstallingZip) return
        isInstallingZip = true
        vmScope.launch(mainDispatcher) {
            try {
                val result = bridge.installZipUri(repo, uri)
                emitInstallToast(result)
            } finally {
                isInstallingZip = false
            }
        }
    }

    fun updatePlugin(repo: Any, manifest: PluginManifest, updateInfo: PluginUpdateInfo) {
        if (manifest.id in _updatingPluginIds.value) return
        vmScope.launch(mainDispatcher) {
            _updatingPluginIds.update { it + manifest.id }
            try {
                val result = bridge.downloadAndInstallUpdate(repo, manifest, updateInfo)
                emitInstallToast(result)
            } finally {
                _updatingPluginIds.update { it - manifest.id }
            }
        }
    }

    fun installOnlinePlugin(appContext: Context?, repo: Any, plugin: PluginIndexItem) {
        if (plugin.id in _installingPluginIds.value) return
        vmScope.launch(mainDispatcher) {
            _installingPluginIds.update { it + plugin.id }
            try {
                val result = bridge.downloadAndInstallOnlinePlugin(appContext, repo, plugin)
                emitInstallToast(result)
            } finally {
                _installingPluginIds.update { it - plugin.id }
            }
        }
    }

    fun uninstallPlugin(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        repo: Any,
        manifest: PluginManifest,
    ) {
        if (!uninstallingPluginIds.add(manifest.id)) return
        vmScope.launch(mainDispatcher) {
            try {
                val success = bridge.uninstall(repo, manifest.id)
                if (success) {
                    bridge.resetPluginPermissions(appContext, permissionStore, permissionGate, manifest.id)
                    _toastEvents.send(PluginOperationToast.Uninstalled(manifest.name))
                }
            } finally {
                uninstallingPluginIds.remove(manifest.id)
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
