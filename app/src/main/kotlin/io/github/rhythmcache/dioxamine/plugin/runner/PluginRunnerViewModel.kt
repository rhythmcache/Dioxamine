package io.github.rhythmcache.dioxamine.plugin.runner


import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionGate
import android.content.Context
import androidx.lifecycle.ViewModel
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.DeviceConnection
import io.github.rhythmcache.dioxamine.fastboot.FastbootDevice
import io.github.rhythmcache.fastboot.FastbootClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal interface PluginRunnerBridgeHandle {
    val rawBridge: DioxaminePluginBridge?
    fun dispatchBackButton()
    fun dispatchVolumeButton(button: String, action: String, keyCode: Int, repeatCount: Int)
    suspend fun closeAllPortMappings()
    fun closeAllSessions()
}

private class RealPluginRunnerBridgeHandle(
    private val delegate: DioxaminePluginBridge,
) : PluginRunnerBridgeHandle {
    override val rawBridge: DioxaminePluginBridge
        get() = delegate

    override fun dispatchBackButton() = delegate.dispatchBackButton()

    override fun dispatchVolumeButton(button: String, action: String, keyCode: Int, repeatCount: Int) =
        delegate.dispatchVolumeButton(button = button, action = action, keyCode = keyCode, repeatCount = repeatCount)

    override suspend fun closeAllPortMappings() = delegate.closeAllPortMappings()

    override fun closeAllSessions() = delegate.closeAllSessions()
}

internal fun interface PluginRunnerBridgeFactory {
    fun create(
        appContext: Context?,
        manifest: PluginManifest,
        declaredPermissions: List<PluginPermission>,
        getActiveClient: () -> AdbClient?,
        getActiveDevice: () -> DeviceConnection?,
        getActiveFastbootClient: () -> FastbootClient?,
        getActiveFastbootDevice: () -> FastbootDevice?,
        permissionGate: PluginPermissionGate,
        dialogGate: PluginDialogGate,
        safBridge: PluginSafBridge,
        scope: CoroutineScope,
        evaluateJs: (String) -> Unit,
        onFullScreenChanged: (Boolean) -> Unit,
        onClosePlugin: () -> Unit,
        onDefaultBack: () -> Unit,
        onInterceptBackButtonChanged: (Boolean) -> Unit,
        onInterceptVolumeButtonsChanged: (Boolean) -> Unit,
    ): PluginRunnerBridgeHandle
}

private val DefaultPluginRunnerBridgeFactory = PluginRunnerBridgeFactory { appContext, manifest, declaredPermissions, getActiveClient, getActiveDevice, getActiveFastbootClient, getActiveFastbootDevice, permissionGate, dialogGate, safBridge, scope, evaluateJs, onFullScreenChanged, onClosePlugin, onDefaultBack, onInterceptBackButtonChanged, onInterceptVolumeButtonsChanged ->
    val context = requireNotNull(appContext) { "Application context is required to create DioxaminePluginBridge" }
    val bridge = DioxaminePluginBridge(
        context = context.applicationContext,
        pluginId = manifest.id,
        pluginName = manifest.name,
        declaredPermissions = declaredPermissions,
        getActiveClient = getActiveClient,
        getActiveDevice = getActiveDevice,
        getActiveFastbootClient = getActiveFastbootClient,
        getActiveFastbootDevice = getActiveFastbootDevice,
        permissionGate = permissionGate,
        dialogGate = dialogGate,
        safBridge = safBridge,
        scope = scope,
        evaluateJs = evaluateJs,
        onFullScreenChanged = onFullScreenChanged,
        onClosePlugin = onClosePlugin,
        onDefaultBack = onDefaultBack,
        initialInterceptBackButton = manifest.interceptBackButton,
        initialInterceptVolumeButtons = manifest.interceptVolumeButtons,
        onInterceptBackButtonChanged = onInterceptBackButtonChanged,
        onInterceptVolumeButtonsChanged = onInterceptVolumeButtonsChanged,
    )
    RealPluginRunnerBridgeHandle(bridge)
}

class PluginRunnerViewModel internal constructor(
    private val bridgeFactory: PluginRunnerBridgeFactory = DefaultPluginRunnerBridgeFactory,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    constructor() : this(
        bridgeFactory = DefaultPluginRunnerBridgeFactory,
        mainDispatcher = Dispatchers.Main,
        ioDispatcher = Dispatchers.IO,
    )

    private val _uiState = MutableStateFlow(PluginRunnerUiState())
    val uiState: StateFlow<PluginRunnerUiState> = _uiState.asStateFlow()

    private val _events = Channel<PluginRunnerEvent>(Channel.BUFFERED)
    val events: Flow<PluginRunnerEvent> = _events.receiveAsFlow()

    private val _jsEvents = Channel<String>(Channel.UNLIMITED)
    val jsEvents: Flow<String> = _jsEvents.receiveAsFlow()

    private var activePluginId: String? = null
    private var activeBridge: PluginRunnerBridgeHandle? = null
    private var bridgeScope: CoroutineScope? = null
    private var disposed = false

    private var lastBackPressTime = 0L
    private var rapidBackPressCount = 0

    internal fun ensureBridgeForPlugin(
        pluginId: String,
        manifest: PluginManifest?,
        appContext: Context?,
        getActiveClient: () -> AdbClient?,
        getActiveDevice: () -> DeviceConnection?,
        getActiveFastbootClient: () -> FastbootClient?,
        getActiveFastbootDevice: () -> FastbootDevice?,
        permissionGate: PluginPermissionGate,
        dialogGate: PluginDialogGate,
        safBridge: PluginSafBridge,
    ): PluginRunnerBridgeHandle? {
        if (manifest == null) {
            if (activePluginId != null) {
                dispose()
            }
            _uiState.value = PluginRunnerUiState(pluginId = pluginId, manifest = null)
            return null
        }

        if (activePluginId == manifest.id && activeBridge != null && !disposed) {
            return activeBridge
        }

        dispose()
        disposed = false
        activePluginId = manifest.id
        lastBackPressTime = 0L
        rapidBackPressCount = 0

        val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
        bridgeScope = scope

        _uiState.value = PluginRunnerUiState(
            pluginId = manifest.id,
            manifest = manifest,
            isFullScreen = manifest.fullscreen,
            interceptBackButton = manifest.interceptBackButton,
            interceptVolumeButtons = manifest.interceptVolumeButtons,
        )

        val declaredPermissions = manifest.permissions.allList().mapNotNull {
            PluginPermission.fromManifestString(it)
        }

        val handle = bridgeFactory.create(
            appContext = appContext,
            manifest = manifest,
            declaredPermissions = declaredPermissions,
            getActiveClient = getActiveClient,
            getActiveDevice = getActiveDevice,
            getActiveFastbootClient = getActiveFastbootClient,
            getActiveFastbootDevice = getActiveFastbootDevice,
            permissionGate = permissionGate,
            dialogGate = dialogGate,
            safBridge = safBridge,
            scope = scope,
            evaluateJs = { script -> _jsEvents.trySend(script) },
            onFullScreenChanged = { enable ->
                _uiState.update { it.copy(isFullScreen = enable) }
            },
            onClosePlugin = {
                _events.trySend(PluginRunnerEvent.ClosePlugin)
            },
            onDefaultBack = {
                _events.trySend(PluginRunnerEvent.WebViewGoBack)
            },
            onInterceptBackButtonChanged = { enable ->
                _uiState.update { it.copy(interceptBackButton = enable) }
            },
            onInterceptVolumeButtonsChanged = { enable ->
                _uiState.update { it.copy(interceptVolumeButtons = enable) }
            },
        )
        activeBridge = handle
        return handle
    }

    fun handleBackPress(nowMs: Long = System.currentTimeMillis()) {
        if (_uiState.value.interceptBackButton) {
            if (nowMs - lastBackPressTime < 2000L) {
                rapidBackPressCount++
            } else {
                rapidBackPressCount = 1
            }
            lastBackPressTime = nowMs

            if (rapidBackPressCount >= 3) {
                _events.trySend(PluginRunnerEvent.ShowToast(R.string.plugin_force_exit_done))
                _events.trySend(PluginRunnerEvent.ClosePlugin)
            } else {
                if (rapidBackPressCount == 2) {
                    _events.trySend(PluginRunnerEvent.ShowToast(R.string.plugin_force_exit_prompt))
                }
                activeBridge?.dispatchBackButton()
            }
        } else {
            _events.trySend(PluginRunnerEvent.WebViewGoBack)
        }
    }

    fun dispatchVolumeButton(button: String, action: String, keyCode: Int, repeatCount: Int) {
        activeBridge?.dispatchVolumeButton(
            button = button,
            action = action,
            keyCode = keyCode,
            repeatCount = repeatCount,
        )
    }

    internal fun disposeIfCurrent(expectedHandle: PluginRunnerBridgeHandle?) {
        if (expectedHandle == null || expectedHandle !== activeBridge) return
        dispose()
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        val bridge = activeBridge
        val scope = bridgeScope
        activeBridge = null
        bridgeScope = null
        activePluginId = null

        if (bridge != null && scope != null) {
            val cleanupJob = scope.launch(ioDispatcher) {
                bridge.closeAllPortMappings()
            }
            bridge.closeAllSessions()
            cleanupJob.invokeOnCompletion {
                scope.cancel()
            }
        } else {
            scope?.cancel()
        }
    }

    override fun onCleared() {
        super.onCleared()
        dispose()
    }
}
