package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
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
import java.io.File

internal interface PluginsTabBridge {
    fun pluginsDir(appContext: Context?): File?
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
    fun resetPluginPermissions(appContext: Context?, permissionGate: PluginPermissionGate?, pluginId: String)
    fun readPermissionEntries(
        appContext: Context?,
        permissionGate: PluginPermissionGate?,
        manifest: PluginManifest,
    ): List<PluginPermissionEntry>

    fun setPermissionPolicy(
        appContext: Context?,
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

    fun loadOnlineCache(appContext: Context?): CachedPluginFeed?
    suspend fun fetchOnlineFeed(appContext: Context?): Result<CachedPluginFeed>
    suspend fun downloadAndInstallOnlinePlugin(
        appContext: Context?,
        repo: PluginRepository,
        plugin: PluginIndexItem,
    ): PluginInstallResult
}

private object DefaultPluginsTabBridge : PluginsTabBridge {
    private fun resolveStore(appContext: Context?, permissionGate: PluginPermissionGate?): PluginPermissionStore {
        permissionGate?.store?.let { return it }
        val ctx = requireNotNull(appContext) { "Application context is required for PluginPermissionStore" }
        return PluginPermissionStore(ctx.applicationContext)
    }

    override fun pluginsDir(appContext: Context?): File? =
        appContext?.let { File(it.filesDir, "plugins") }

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

    override fun resetPluginPermissions(appContext: Context?, permissionGate: PluginPermissionGate?, pluginId: String) {
        resolveStore(appContext, permissionGate).resetPlugin(pluginId)
        permissionGate?.clearSession(pluginId)
    }

    override fun readPermissionEntries(
        appContext: Context?,
        permissionGate: PluginPermissionGate?,
        manifest: PluginManifest,
    ): List<PluginPermissionEntry> {
        val store = resolveStore(appContext, permissionGate)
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
        permissionGate: PluginPermissionGate?,
        pluginId: String,
        permission: PluginPermission,
        policy: PermissionPolicy,
    ) {
        resolveStore(appContext, permissionGate).setPolicy(pluginId, permission, policy)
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

    override fun loadOnlineCache(appContext: Context?): CachedPluginFeed? {
        val ctx = appContext ?: return null
        return PluginOnlineRepositoryManager(ctx.applicationContext).loadCache()
    }

    override suspend fun fetchOnlineFeed(appContext: Context?): Result<CachedPluginFeed> {
        val ctx = requireNotNull(appContext) { "Application context is required to fetch plugin feed" }
        return PluginOnlineRepositoryManager(ctx.applicationContext).fetchFromNetwork()
    }

    override suspend fun downloadAndInstallOnlinePlugin(
        appContext: Context?,
        repo: PluginRepository,
        plugin: PluginIndexItem,
    ): PluginInstallResult {
        val ctx = requireNotNull(appContext) { "Application context is required to download plugin" }
        return downloadAndInstallPlugin(ctx.applicationContext, repo, plugin)
    }
}

class PluginsTabViewModel internal constructor(
    private val bridge: PluginsTabBridge = DefaultPluginsTabBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : ViewModel() {

    constructor() : this(
        bridge = DefaultPluginsTabBridge,
        scopeOverride = null,
        mainDispatcher = Dispatchers.Main.immediate,
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(PluginsTabUiState())
    val uiState: StateFlow<PluginsTabUiState> = _uiState.asStateFlow()

    private val _toastEvents = Channel<PluginsTabToast>(Channel.BUFFERED)
    val toastEvents: Flow<PluginsTabToast> = _toastEvents.receiveAsFlow()

    private var boundRepo: PluginRepository? = null
    private var boundPermissionGate: PluginPermissionGate? = null
    private var boundAppContext: Context? = null
    private var repoObserversJob: Job? = null
    private var browseInitialized = false

    fun bind(
        appContext: Context?,
        repo: PluginRepository,
        permissionGate: PluginPermissionGate?,
    ) {
        val context = appContext?.applicationContext
        val repoChanged = boundRepo !== repo
        boundRepo = repo
        boundPermissionGate = permissionGate
        boundAppContext = context

        if (_uiState.value.pluginsDir == null && context != null) {
            _uiState.update { it.copy(pluginsDir = bridge.pluginsDir(context)) }
        }

        if (repoChanged) {
            repoObserversJob?.cancel()
            repoObserversJob = vmScope.launch(mainDispatcher) {
                launch {
                    bridge.installedPluginsFlow(repo).collect { list ->
                        _uiState.update { it.copy(installedPlugins = list) }
                        bridge.checkForUpdates(repo)
                    }
                }
                launch {
                    bridge.availableUpdatesFlow(repo).collect { updates ->
                        _uiState.update { it.copy(availableUpdates = updates) }
                    }
                }
            }
        }

        if (!browseInitialized) {
            browseInitialized = true
            initBrowseFeed()
        }
    }

    private fun initBrowseFeed() {
        vmScope.launch(mainDispatcher) {
            val cached = bridge.loadOnlineCache(boundAppContext)
            if (cached != null) {
                _uiState.update { it.copy(feedData = cached) }
            } else {
                _uiState.update { it.copy(isLoadingBrowse = true) }
                try {
                    val result = bridge.fetchOnlineFeed(boundAppContext)
                    result.fold(
                        onSuccess = { feed ->
                            _uiState.update {
                                it.copy(feedData = feed, browseError = null, browseErrorUseDefault = false)
                            }
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            val msg = err.message
                            _uiState.update {
                                it.copy(browseError = msg, browseErrorUseDefault = msg == null)
                            }
                        },
                    )
                } finally {
                    _uiState.update { it.copy(isLoadingBrowse = false) }
                }
            }
        }
    }

    fun selectTopTab(tab: PluginTopTab) {
        _uiState.update { it.copy(selectedTopTab = tab) }
    }

    fun showInfoDialog(manifest: PluginManifest?) {
        _uiState.update { it.copy(infoDialogManifest = manifest) }
    }

    fun showPermissionsDialog(manifest: PluginManifest?) {
        if (manifest == null) {
            _uiState.update {
                it.copy(permissionsDialogManifest = null, permissionDialogEntries = emptyList())
            }
        } else {
            val entries = bridge.readPermissionEntries(boundAppContext, boundPermissionGate, manifest)
            _uiState.update {
                it.copy(permissionsDialogManifest = manifest, permissionDialogEntries = entries)
            }
        }
    }

    fun showUninstallConfirm(manifest: PluginManifest?) {
        _uiState.update { it.copy(uninstallConfirmManifest = manifest) }
    }

    fun setPermissionPolicy(pluginId: String, permission: PluginPermission, policy: PermissionPolicy) {
        bridge.setPermissionPolicy(boundAppContext, boundPermissionGate, pluginId, permission, policy)
        refreshPermissionEntriesIfShowing(pluginId)
    }

    fun resetSessionPermission(pluginId: String, permission: PluginPermission) {
        bridge.clearSessionPermission(boundPermissionGate, pluginId, permission)
        refreshPermissionEntriesIfShowing(pluginId)
    }

    private fun refreshPermissionEntriesIfShowing(pluginId: String) {
        val showing = _uiState.value.permissionsDialogManifest ?: return
        if (showing.id != pluginId) return
        val entries = bridge.readPermissionEntries(boundAppContext, boundPermissionGate, showing)
        _uiState.update { it.copy(permissionDialogEntries = entries) }
    }

    fun installZipUri(uri: Any) {
        val repo = boundRepo ?: return
        vmScope.launch(mainDispatcher) {
            val result = bridge.installZipUri(repo, uri)
            emitInstallToast(result)
        }
    }

    fun updatePlugin(manifest: PluginManifest, updateInfo: PluginUpdateInfo) {
        val repo = boundRepo ?: return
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
        vmScope.launch(mainDispatcher) {
            val success = bridge.uninstall(repo, manifest.id)
            if (success) {
                bridge.resetPluginPermissions(boundAppContext, boundPermissionGate, manifest.id)
                _toastEvents.send(PluginsTabToast.Uninstalled(manifest.name))
            }
        }
    }

    fun refreshBrowse() {
        vmScope.launch(mainDispatcher) {
            _uiState.update { it.copy(isRefreshingBrowse = true) }
            try {
                val result = bridge.fetchOnlineFeed(boundAppContext)
                result.fold(
                    onSuccess = { feed ->
                        _uiState.update {
                            it.copy(feedData = feed, browseError = null, browseErrorUseDefault = false)
                        }
                        _toastEvents.send(PluginsTabToast.BrowseRefreshed)
                    },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        _toastEvents.send(PluginsTabToast.BrowseRefreshFailed(err.message))
                    },
                )
            } finally {
                _uiState.update { it.copy(isRefreshingBrowse = false) }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectDetailPlugin(plugin: PluginIndexItem?) {
        _uiState.update { it.copy(selectedDetailPlugin = plugin) }
    }

    fun installOnlinePlugin(plugin: PluginIndexItem) {
        val repo = boundRepo ?: return
        vmScope.launch(mainDispatcher) {
            _uiState.update { it.copy(installingPluginIds = it.installingPluginIds + plugin.id) }
            try {
                val result = bridge.downloadAndInstallOnlinePlugin(boundAppContext, repo, plugin)
                emitInstallToast(result)
            } finally {
                _uiState.update { it.copy(installingPluginIds = it.installingPluginIds - plugin.id) }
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
