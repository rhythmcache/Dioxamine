package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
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
import kotlinx.coroutines.withContext

internal interface PluginsBrowseBridge {
    fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>>
    fun loadOnlineCache(appContext: Context?): CachedPluginFeed?
    suspend fun fetchOnlineFeed(appContext: Context?): Result<CachedPluginFeed>
    suspend fun downloadAndInstallOnlinePlugin(
        appContext: Context?,
        repo: PluginRepository,
        plugin: PluginIndexItem,
    ): PluginInstallResult
}

private object DefaultPluginsBrowseBridge : PluginsBrowseBridge {
    override fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>> =
        repo.installedPlugins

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

class PluginsBrowseViewModel internal constructor(
    private val bridge: PluginsBrowseBridge = DefaultPluginsBrowseBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    constructor() : this(
        bridge = DefaultPluginsBrowseBridge,
        scopeOverride = null,
        mainDispatcher = Dispatchers.Main.immediate,
        ioDispatcher = Dispatchers.IO,
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _uiState = MutableStateFlow(PluginsBrowseUiState())
    val uiState: StateFlow<PluginsBrowseUiState> = _uiState.asStateFlow()

    private val _toastEvents = Channel<PluginsBrowseToast>(Channel.BUFFERED)
    val toastEvents: Flow<PluginsBrowseToast> = _toastEvents.receiveAsFlow()

    private var boundRepo: PluginRepository? = null
    private var boundAppContext: Context? = null
    private var repoObserverJob: Job? = null
    private var initialized = false

    fun bind(appContext: Context?, repo: PluginRepository) {
        val context = appContext?.applicationContext
        val repoChanged = boundRepo !== repo
        boundRepo = repo
        boundAppContext = context

        if (repoChanged) {
            val flow = bridge.installedPluginsFlow(repo)
            _uiState.update { it.copy(installedPlugins = flow.value) }
            repoObserverJob?.cancel()
            repoObserverJob = vmScope.launch(mainDispatcher) {
                flow.collect { list ->
                    _uiState.update { it.copy(installedPlugins = list) }
                }
            }
        }

        if (!initialized) {
            initialized = true
            initFeed()
        }
    }

    private fun initFeed() {
        vmScope.launch(mainDispatcher) {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val cached = withContext(ioDispatcher) {
                    bridge.loadOnlineCache(boundAppContext)
                }
                if (cached != null) {
                    _uiState.update { it.copy(feedData = cached) }
                } else {
                    val result = bridge.fetchOnlineFeed(boundAppContext)
                    result.fold(
                        onSuccess = { feed ->
                            _uiState.update {
                                it.copy(feedData = feed, error = null, errorUseDefault = false)
                            }
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            val msg = err.message
                            _uiState.update {
                                it.copy(error = msg, errorUseDefault = msg == null)
                            }
                        },
                    )
                }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun refresh() {
        if (_uiState.value.isRefreshing || _uiState.value.isLoading) return
        vmScope.launch(mainDispatcher) {
            _uiState.update { it.copy(isRefreshing = true) }
            try {
                val result = bridge.fetchOnlineFeed(boundAppContext)
                result.fold(
                    onSuccess = { feed ->
                        _uiState.update {
                            it.copy(feedData = feed, error = null, errorUseDefault = false)
                        }
                        _toastEvents.send(PluginsBrowseToast.Refreshed)
                    },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        _toastEvents.send(PluginsBrowseToast.RefreshFailed(err.message))
                    },
                )
            } finally {
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectDetailPlugin(plugin: PluginIndexItem?) {
        _uiState.update { it.copy(selectedDetailPlugin = plugin) }
    }

    fun installPlugin(plugin: PluginIndexItem) {
        val repo = boundRepo ?: return
        if (plugin.id in _uiState.value.installingPluginIds) return
        vmScope.launch(mainDispatcher) {
            _uiState.update { it.copy(installingPluginIds = it.installingPluginIds + plugin.id) }
            try {
                val result = bridge.downloadAndInstallOnlinePlugin(boundAppContext, repo, plugin)
                val toast = when (result) {
                    is PluginInstallResult.Installed -> PluginsBrowseToast.InstallSuccess(result.manifest.name)
                    is PluginInstallResult.Updated -> PluginsBrowseToast.UpdateSuccess(result.new.name, result.new.version)
                    is PluginInstallResult.UpdateRejected -> PluginsBrowseToast.UpdateRejected
                    is PluginInstallResult.Error -> PluginsBrowseToast.InstallError(result.message)
                }
                _toastEvents.send(toast)
            } finally {
                _uiState.update { it.copy(installingPluginIds = it.installingPluginIds - plugin.id) }
            }
        }
    }
}
