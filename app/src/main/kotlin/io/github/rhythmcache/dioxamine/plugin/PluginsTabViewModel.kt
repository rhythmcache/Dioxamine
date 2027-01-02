package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal interface PluginsTabBridge {
    fun pluginsDir(appContext: Context?): File?
    fun computePluginDirSize(appContext: Context?, pluginId: String): Long
    fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>>
    fun availableUpdatesFlow(repo: PluginRepository): StateFlow<Map<String, PluginUpdateInfo>>
    suspend fun checkForUpdates(repo: PluginRepository)
    suspend fun installZipUri(repo: PluginRepository, uri: Any): PluginInstallResult
    suspend fun downloadAndInstallUpdate(
        repo: PluginRepository,
        manifest: PluginManifest,
        updateInfo: PluginUpdateInfo,
    ): PluginInstallResult

    suspend fun uninstall(repo: PluginRepository, pluginId: String): Boolean
    fun resetPluginPermissions(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        pluginId: String,
    )

    fun readPermissionEntries(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        manifest: PluginManifest,
    ): List<PluginPermissionEntry>

    fun setPermissionPolicy(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        pluginId: String,
        permission: PluginPermission,
        policy: PermissionPolicy,
    )

    fun clearSessionPermission(
        permissionGate: PluginPermissionGate?,
        pluginId: String,
        permission: PluginPermission,
    )
}

private object DefaultPluginsTabBridge : PluginsTabBridge {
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

    override fun pluginsDir(appContext: Context?): File? =
        appContext?.let { File(it.filesDir, "plugins") }

    override fun computePluginDirSize(appContext: Context?, pluginId: String): Long {
        val baseDir = pluginsDir(appContext) ?: return 0L
        val dir = File(baseDir, pluginId)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    override fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>> =
        repo.installedPlugins

    override fun availableUpdatesFlow(repo: PluginRepository): StateFlow<Map<String, PluginUpdateInfo>> =
        repo.availableUpdates

    override suspend fun checkForUpdates(repo: PluginRepository) {
        repo.checkForUpdates()
    }

    override suspend fun installZipUri(repo: PluginRepository, uri: Any): PluginInstallResult =
        repo.install(uri as Uri)

    override suspend fun downloadAndInstallUpdate(
        repo: PluginRepository,
        manifest: PluginManifest,
        updateInfo: PluginUpdateInfo,
    ): PluginInstallResult = repo.downloadAndInstallUpdate(manifest, updateInfo)

    override suspend fun uninstall(repo: PluginRepository, pluginId: String): Boolean =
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

    override fun readPermissionEntries(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        manifest: PluginManifest,
    ): List<PluginPermissionEntry> {
        val store = resolveStore(appContext, permissionStore, permissionGate)
        return manifest.permissions.allList()
            .mapNotNull { PluginPermission.fromManifestString(it) }
            .map { perm ->
                PluginPermissionEntry(
                    permission = perm,
                    policy = store.getPolicy(manifest.id, perm),
                    isSessionGranted = permissionGate?.isSessionGranted(manifest.id, perm) == true,
                    isSessionDenied = permissionGate?.isSessionDenied(manifest.id, perm) == true,
                )
            }
    }

    override fun setPermissionPolicy(
        appContext: Context?,
        permissionStore: PluginPermissionStore?,
        permissionGate: PluginPermissionGate?,
        pluginId: String,
        permission: PluginPermission,
        policy: PermissionPolicy,
    ) {
        resolveStore(appContext, permissionStore, permissionGate).setPolicy(pluginId, permission, policy)
        if (policy != PermissionPolicy.ASK) {
            permissionGate?.clearSessionPermission(pluginId, permission)
        }
    }

    override fun clearSessionPermission(
        permissionGate: PluginPermissionGate?,
        pluginId: String,
        permission: PluginPermission,
    ) {
        permissionGate?.clearSessionPermission(pluginId, permission)
    }
}

class PluginsTabViewModel internal constructor(
    private val bridge: PluginsTabBridge = DefaultPluginsTabBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    constructor() : this(
        bridge = DefaultPluginsTabBridge,
        scopeOverride = null,
        mainDispatcher = Dispatchers.Main.immediate,
        ioDispatcher = Dispatchers.IO,
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(PluginsTabUiState())
    val uiState: StateFlow<PluginsTabUiState> = _uiState.asStateFlow()

    private val _toastEvents = Channel<PluginsTabToast>(Channel.BUFFERED)
    val toastEvents: Flow<PluginsTabToast> = _toastEvents.receiveAsFlow()

    private var boundRepo: PluginRepository? = null
    private var boundPermissionGate: PluginPermissionGate? = null
    private var boundPermissionStore: PluginPermissionStore? = null
    private var boundAppContext: Context? = null
    private var repoObserversJob: Job? = null
    private var dirSizeJob: Job? = null
    private var isInstallingZip = false
    private val uninstallingPluginIds = mutableSetOf<String>()

    fun bind(
        appContext: Context?,
        repo: PluginRepository,
        permissionGate: PluginPermissionGate?,
        permissionStore: PluginPermissionStore? = null,
    ) {
        val context = appContext?.applicationContext
        val repoChanged = boundRepo !== repo
        boundRepo = repo
        boundPermissionGate = permissionGate
        boundPermissionStore = permissionStore
        boundAppContext = context

        if (_uiState.value.pluginsDir == null && context != null) {
            _uiState.update { it.copy(pluginsDir = bridge.pluginsDir(context)) }
        }

        if (repoChanged) {
            val installedFlow = bridge.installedPluginsFlow(repo)
            val updatesFlow = bridge.availableUpdatesFlow(repo)
            _uiState.update {
                it.copy(
                    installedPlugins = installedFlow.value,
                    availableUpdates = updatesFlow.value,
                )
            }
            repoObserversJob?.cancel()
            repoObserversJob = vmScope.launch(mainDispatcher) {
                launch {
                    installedFlow.collect { list ->
                        _uiState.update { it.copy(installedPlugins = list) }
                        bridge.checkForUpdates(repo)
                    }
                }
                launch {
                    updatesFlow.collect { updates ->
                        _uiState.update { it.copy(availableUpdates = updates) }
                    }
                }
            }
        }
    }

    fun selectTopTab(tab: PluginTopTab) {
        _uiState.update { it.copy(selectedTopTab = tab) }
    }

    fun showInfoDialog(manifest: PluginManifest?) {
        dirSizeJob?.cancel()
        if (manifest == null) {
            _uiState.update {
                it.copy(infoDialogManifest = null, infoDialogDirSizeBytes = null)
            }
            return
        }
        _uiState.update {
            it.copy(infoDialogManifest = manifest, infoDialogDirSizeBytes = null)
        }
        dirSizeJob = vmScope.launch(mainDispatcher) {
            val size = withContext(ioDispatcher) {
                bridge.computePluginDirSize(boundAppContext, manifest.id)
            }
            _uiState.update { state ->
                if (state.infoDialogManifest?.id == manifest.id) {
                    state.copy(infoDialogDirSizeBytes = size)
                } else {
                    state
                }
            }
        }
    }

    fun showPermissionsDialog(manifest: PluginManifest?) {
        if (manifest == null) {
            _uiState.update {
                it.copy(permissionsDialogManifest = null, permissionDialogEntries = emptyList())
            }
        } else {
            val entries = bridge.readPermissionEntries(
                boundAppContext,
                boundPermissionStore,
                boundPermissionGate,
                manifest,
            )
            _uiState.update {
                it.copy(permissionsDialogManifest = manifest, permissionDialogEntries = entries)
            }
        }
    }

    fun showUninstallConfirm(manifest: PluginManifest?) {
        _uiState.update { it.copy(uninstallConfirmManifest = manifest) }
    }

    fun setPermissionPolicy(pluginId: String, permission: PluginPermission, policy: PermissionPolicy) {
        bridge.setPermissionPolicy(
            boundAppContext,
            boundPermissionStore,
            boundPermissionGate,
            pluginId,
            permission,
            policy,
        )
        refreshPermissionEntriesIfShowing(pluginId)
    }

    fun resetSessionPermission(pluginId: String, permission: PluginPermission) {
        bridge.clearSessionPermission(boundPermissionGate, pluginId, permission)
        refreshPermissionEntriesIfShowing(pluginId)
    }

    private fun refreshPermissionEntriesIfShowing(pluginId: String) {
        val showing = _uiState.value.permissionsDialogManifest ?: return
        if (showing.id != pluginId) return
        val entries = bridge.readPermissionEntries(
            boundAppContext,
            boundPermissionStore,
            boundPermissionGate,
            showing,
        )
        _uiState.update { it.copy(permissionDialogEntries = entries) }
    }

    fun installZipUri(uri: Any) {
        val repo = boundRepo ?: return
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

    fun updatePlugin(manifest: PluginManifest, updateInfo: PluginUpdateInfo) {
        val repo = boundRepo ?: return
        if (manifest.id in _uiState.value.updatingPluginIds) return
        vmScope.launch(mainDispatcher) {
            _uiState.update { it.copy(updatingPluginIds = it.updatingPluginIds + manifest.id) }
            try {
                val result = bridge.downloadAndInstallUpdate(repo, manifest, updateInfo)
                emitInstallToast(result)
            } finally {
                _uiState.update { it.copy(updatingPluginIds = it.updatingPluginIds - manifest.id) }
            }
        }
    }

    fun confirmUninstall(manifest: PluginManifest) {
        val repo = boundRepo ?: return
        _uiState.update { it.copy(uninstallConfirmManifest = null) }
        if (!uninstallingPluginIds.add(manifest.id)) return
        vmScope.launch(mainDispatcher) {
            try {
                val success = bridge.uninstall(repo, manifest.id)
                if (success) {
                    bridge.resetPluginPermissions(
                        boundAppContext,
                        boundPermissionStore,
                        boundPermissionGate,
                        manifest.id,
                    )
                    _toastEvents.send(PluginsTabToast.Uninstalled(manifest.name))
                }
            } finally {
                uninstallingPluginIds.remove(manifest.id)
            }
        }
    }

    private suspend fun emitInstallToast(result: PluginInstallResult) {
        val toast = when (result) {
            is PluginInstallResult.Installed -> PluginsTabToast.InstallSuccess(result.manifest.name)
            is PluginInstallResult.Updated -> PluginsTabToast.UpdateSuccess(result.new.name, result.new.version)
            is PluginInstallResult.UpdateRejected -> PluginsTabToast.UpdateRejected
            is PluginInstallResult.Error -> PluginsTabToast.InstallError(result.message)
        }
        _toastEvents.send(toast)
    }
}
