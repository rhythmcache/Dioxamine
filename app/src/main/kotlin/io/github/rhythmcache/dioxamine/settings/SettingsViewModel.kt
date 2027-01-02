package io.github.rhythmcache.dioxamine.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.dioxamine.core.AppLogger
import io.github.rhythmcache.dioxamine.core.AppReleaseInfo
import io.github.rhythmcache.dioxamine.core.AppTheme
import io.github.rhythmcache.dioxamine.core.DeviceInfoCollector
import io.github.rhythmcache.dioxamine.core.UpdateChecker
import io.github.rhythmcache.dioxamine.plugin.permissions.PermissionPolicy
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission
import io.github.rhythmcache.dioxamine.plugin.tab.PluginPermissionEntry
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionStore
import io.github.rhythmcache.dioxamine.plugin.data.PluginRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipOutputStream

internal interface SettingsBridge {
    fun prefStateFlow(store: SettingsPreferencesStore): StateFlow<SettingsPrefState>
    fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>>
    suspend fun refreshPlugins(repo: PluginRepository)
    fun setThemeMode(store: SettingsPreferencesStore, mode: AppTheme)
    fun setUseMonet(store: SettingsPreferencesStore, enabled: Boolean)
    fun setLoggingEnabled(store: SettingsPreferencesStore, enabled: Boolean)
    fun setAllowCustomValues(store: SettingsPreferencesStore, enabled: Boolean)
    fun setAutoRecord(store: SettingsPreferencesStore, enabled: Boolean)
    fun setKeepAlive(store: SettingsPreferencesStore, enabled: Boolean)
    fun setDetectLocalhost(store: SettingsPreferencesStore, enabled: Boolean)
    fun setAutoConnectLocalhost(store: SettingsPreferencesStore, enabled: Boolean)
    fun setPluginWebViewDebug(store: SettingsPreferencesStore, enabled: Boolean)
    fun setAppLoggerEnabled(enabled: Boolean)
    fun readUriBytes(appContext: Context?, uri: Uri): ByteArray?
    fun writeTextToUri(appContext: Context?, uri: Uri, text: String)
    fun writeLogsZipToUri(appContext: Context?, uri: Uri)
    fun clearPersistedLogs()
    suspend fun fetchLatestRelease(): Result<AppReleaseInfo>
    fun readPluginPermissions(
        permissionStore: PluginPermissionStore?,
        plugins: List<PluginManifest>,
    ): Map<String, List<PluginPermissionEntry>>

    fun setPluginPermissionPolicy(
        permissionStore: PluginPermissionStore?,
        pluginId: String,
        permission: PluginPermission,
        policy: PermissionPolicy,
    )

    fun resetAllPluginPermissions(permissionStore: PluginPermissionStore?)
}

private object DefaultSettingsBridge : SettingsBridge {
    override fun prefStateFlow(store: SettingsPreferencesStore): StateFlow<SettingsPrefState> = store.state

    override fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>> = repo.installedPlugins

    override suspend fun refreshPlugins(repo: PluginRepository) {
        repo.refresh()
    }

    override fun setThemeMode(store: SettingsPreferencesStore, mode: AppTheme) = store.setThemeMode(mode)

    override fun setUseMonet(store: SettingsPreferencesStore, enabled: Boolean) = store.setUseMonet(enabled)

    override fun setLoggingEnabled(store: SettingsPreferencesStore, enabled: Boolean) = store.setLoggingEnabled(enabled)

    override fun setAllowCustomValues(store: SettingsPreferencesStore, enabled: Boolean) = store.setAllowCustomValues(enabled)

    override fun setAutoRecord(store: SettingsPreferencesStore, enabled: Boolean) = store.setAutoRecord(enabled)

    override fun setKeepAlive(store: SettingsPreferencesStore, enabled: Boolean) = store.setKeepAlive(enabled)

    override fun setDetectLocalhost(store: SettingsPreferencesStore, enabled: Boolean) = store.setDetectLocalhost(enabled)

    override fun setAutoConnectLocalhost(store: SettingsPreferencesStore, enabled: Boolean) = store.setAutoConnectLocalhost(enabled)

    override fun setPluginWebViewDebug(store: SettingsPreferencesStore, enabled: Boolean) = store.setPluginWebViewDebug(enabled)

    override fun setAppLoggerEnabled(enabled: Boolean) {
        AppLogger.enabled = enabled
    }

    override fun readUriBytes(appContext: Context?, uri: Uri): ByteArray? {
        val ctx = requireNotNull(appContext) { "Application context required" }
        return ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }

    override fun writeTextToUri(appContext: Context?, uri: Uri, text: String) {
        val ctx = requireNotNull(appContext) { "Application context required" }
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(text.toByteArray(Charsets.US_ASCII))
        }
    }

    override fun writeLogsZipToUri(appContext: Context?, uri: Uri) {
        val ctx = requireNotNull(appContext) { "Application context required" }
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            ZipOutputStream(out).use { zos ->
                AppLogger.writePersistedLogsToZip(
                    zos,
                    DeviceInfoCollector.collect(includeTargetDevice = false),
                )
            }
        }
    }

    override fun clearPersistedLogs() {
        AppLogger.clearPersistedLogs()
    }

    override suspend fun fetchLatestRelease(): Result<AppReleaseInfo> =
        UpdateChecker.fetchLatestRelease()

    override fun readPluginPermissions(
        permissionStore: PluginPermissionStore?,
        plugins: List<PluginManifest>,
    ): Map<String, List<PluginPermissionEntry>> {
        val store = permissionStore ?: return emptyMap()
        return plugins.associate { plugin ->
            val entries = plugin.permissions.allList()
                .mapNotNull { PluginPermission.fromManifestString(it) }
                .map { perm ->
                    PluginPermissionEntry(
                        permission = perm,
                        policy = store.getPolicy(plugin.id, perm),
                        isSessionGranted = false,
                        isSessionDenied = false,
                    )
                }
            plugin.id to entries
        }
    }

    override fun setPluginPermissionPolicy(
        permissionStore: PluginPermissionStore?,
        pluginId: String,
        permission: PluginPermission,
        policy: PermissionPolicy,
    ) {
        permissionStore?.setPolicy(pluginId, permission, policy)
    }

    override fun resetAllPluginPermissions(permissionStore: PluginPermissionStore?) {
        permissionStore?.resetAll()
    }
}

class SettingsViewModel internal constructor(
    private val bridge: SettingsBridge = DefaultSettingsBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    constructor() : this(
        bridge = DefaultSettingsBridge,
        scopeOverride = null,
        mainDispatcher = Dispatchers.Main.immediate,
        ioDispatcher = Dispatchers.IO,
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _toastEvents = Channel<SettingsToast>(Channel.BUFFERED)
    val toastEvents: Flow<SettingsToast> = _toastEvents.receiveAsFlow()

    private var boundStore: SettingsPreferencesStore? = null
    private var boundRepo: PluginRepository? = null
    private var boundPermStore: PluginPermissionStore? = null
    private var boundAppContext: Context? = null
    private var prefsJob: Job? = null
    private var pluginsJob: Job? = null

    fun bind(
        appContext: Context?,
        store: SettingsPreferencesStore,
        pluginRepo: PluginRepository?,
        permissionStore: PluginPermissionStore?,
    ) {
        val context = appContext?.applicationContext
        val storeChanged = boundStore !== store
        val repoChanged = boundRepo !== pluginRepo
        val permStoreChanged = boundPermStore !== permissionStore
        boundStore = store
        boundRepo = pluginRepo
        boundPermStore = permissionStore
        boundAppContext = context

        if (storeChanged) {
            val flow = bridge.prefStateFlow(store)
            _uiState.update { it.copy(prefs = flow.value) }
            bridge.setAppLoggerEnabled(flow.value.loggingEnabled)
            prefsJob?.cancel()
            prefsJob = vmScope.launch(mainDispatcher) {
                flow.collect { prefState ->
                    _uiState.update { it.copy(prefs = prefState) }
                    bridge.setAppLoggerEnabled(prefState.loggingEnabled)
                }
            }
        }

        if (repoChanged && pluginRepo != null) {
            val flow = bridge.installedPluginsFlow(pluginRepo)
            _uiState.update { state ->
                state.copy(
                    installedPlugins = flow.value,
                    pluginPermissions = bridge.readPluginPermissions(boundPermStore, flow.value),
                )
            }
            pluginsJob?.cancel()
            pluginsJob = vmScope.launch(mainDispatcher) {
                flow.collect { list ->
                    _uiState.update { state ->
                        state.copy(
                            installedPlugins = list,
                            pluginPermissions = bridge.readPluginPermissions(boundPermStore, list),
                        )
                    }
                }
            }
        } else if (permStoreChanged) {
            _uiState.update { state ->
                state.copy(pluginPermissions = bridge.readPluginPermissions(boundPermStore, state.installedPlugins))
            }
        }
    }

    fun setThemeMode(mode: AppTheme) {
        boundStore?.let { bridge.setThemeMode(it, mode) }
    }

    fun setUseMonet(enabled: Boolean) {
        boundStore?.let { bridge.setUseMonet(it, enabled) }
    }

    fun setLoggingEnabled(enabled: Boolean) {
        bridge.setAppLoggerEnabled(enabled)
        boundStore?.let { bridge.setLoggingEnabled(it, enabled) }
    }

    fun setAllowCustomValues(enabled: Boolean) {
        boundStore?.let { bridge.setAllowCustomValues(it, enabled) }
    }

    fun setAutoRecord(enabled: Boolean) {
        boundStore?.let { bridge.setAutoRecord(it, enabled) }
    }

    fun setKeepAlive(enabled: Boolean) {
        boundStore?.let { bridge.setKeepAlive(it, enabled) }
    }

    fun setDetectLocalhost(enabled: Boolean) {
        boundStore?.let { bridge.setDetectLocalhost(it, enabled) }
    }

    fun setAutoConnectLocalhost(enabled: Boolean) {
        boundStore?.let { bridge.setAutoConnectLocalhost(it, enabled) }
    }

    fun setPluginWebViewDebug(enabled: Boolean) {
        boundStore?.let { bridge.setPluginWebViewDebug(it, enabled) }
    }

    fun showPluginPermissionsDialog(show: Boolean) {
        if (show) {
            boundRepo?.let { repo ->
                vmScope.launch(mainDispatcher) {
                    bridge.refreshPlugins(repo)
                }
            }
            _uiState.update { state ->
                state.copy(
                    showPluginPermissionsDialog = true,
                    pluginPermissions = bridge.readPluginPermissions(boundPermStore, state.installedPlugins),
                )
            }
        } else {
            _uiState.update { it.copy(showPluginPermissionsDialog = false) }
        }
    }

    fun setPluginPermissionPolicy(pluginId: String, permission: PluginPermission, policy: PermissionPolicy) {
        bridge.setPluginPermissionPolicy(boundPermStore, pluginId, permission, policy)
        _uiState.update { state ->
            state.copy(pluginPermissions = bridge.readPluginPermissions(boundPermStore, state.installedPlugins))
        }
    }

    fun resetAllPluginPermissions() {
        bridge.resetAllPluginPermissions(boundPermStore)
        _uiState.update { state ->
            state.copy(pluginPermissions = bridge.readPluginPermissions(boundPermStore, state.installedPlugins))
        }
    }

    fun showRegenDialog(show: Boolean) {
        _uiState.update { it.copy(showRegenDialog = show) }
    }

    fun showClearLogsDialog(show: Boolean) {
        _uiState.update { it.copy(showClearLogsDialog = show) }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(updateDialogRelease = null) }
    }

    fun notifyToast(toast: SettingsToast) {
        _toastEvents.trySend(toast)
    }

    fun importCustomKey(uri: Uri, onKeyBytesLoaded: (ByteArray) -> Unit) {
        importCustomKeyWithReader(
            readKeyBytes = { bridge.readUriBytes(boundAppContext, uri) },
            onKeyBytesLoaded = onKeyBytesLoaded,
        )
    }

    internal fun importCustomKeyWithReader(
        readKeyBytes: () -> ByteArray?,
        onKeyBytesLoaded: (ByteArray) -> Unit,
    ) {
        vmScope.launch(mainDispatcher) {
            withContext(NonCancellable) {
                val bytes = withContext(ioDispatcher) {
                    runCatching { readKeyBytes() }.getOrNull()
                }
                if (bytes != null) {
                    onKeyBytesLoaded(bytes)
                }
            }
        }
    }

    fun exportPrivateKey(uri: Uri, pemText: String?, missingKeyMessage: String) {
        vmScope.launch(mainDispatcher) {
            val result = withContext(NonCancellable + ioDispatcher) {
                runCatching {
                    val text = pemText ?: throw Exception(missingKeyMessage)
                    bridge.writeTextToUri(boundAppContext, uri, text)
                }
            }
            result.onSuccess {
                _toastEvents.send(SettingsToast.KeyExported)
            }.onFailure { e ->
                _toastEvents.send(SettingsToast.ExportFailed(e.message ?: ""))
            }
        }
    }

    fun exportLogs(uri: Uri) {
        vmScope.launch(mainDispatcher) {
            val result = withContext(NonCancellable + ioDispatcher) {
                runCatching { bridge.writeLogsZipToUri(boundAppContext, uri) }
            }
            result.onSuccess {
                _toastEvents.send(SettingsToast.LogsExported)
            }.onFailure { e ->
                _toastEvents.send(SettingsToast.ExportFailed(e.message ?: ""))
            }
        }
    }

    fun clearLogs() {
        _uiState.update { it.copy(showClearLogsDialog = false) }
        vmScope.launch(mainDispatcher) {
            withContext(NonCancellable + ioDispatcher) {
                bridge.clearPersistedLogs()
            }
            _toastEvents.send(SettingsToast.LogsCleared)
        }
    }

    fun checkForUpdates() {
        if (_uiState.value.isCheckingUpdate) return
        _uiState.update { it.copy(isCheckingUpdate = true) }
        _toastEvents.trySend(SettingsToast.UpdateChecking)
        vmScope.launch(mainDispatcher) {
            try {
                val result = bridge.fetchLatestRelease()
                result.onSuccess { release ->
                    if (release.isNewer) {
                        _uiState.update { it.copy(updateDialogRelease = release) }
                    } else {
                        _toastEvents.send(SettingsToast.UpdateAlreadyLatest)
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    _toastEvents.send(SettingsToast.UpdateCheckFailed(err.localizedMessage))
                }
            } finally {
                _uiState.update { it.copy(isCheckingUpdate = false) }
            }
        }
    }
}
