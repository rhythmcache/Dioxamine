package io.github.rhythmcache.dioxamine.scrcpy

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import io.github.rhythmcache.dioxamine.scrcpy.config.CameraDevice
import io.github.rhythmcache.dioxamine.scrcpy.config.DiscoveryQueryResult
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyApp
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyAppParser
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyCameraParser
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyConfig
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyConfigStore
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyCustomOptions
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyDiscoveryCache
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyPreferencesStore

@Immutable
internal data class ScrcpyDiscoveryUiState(
    val discoveredCameras: List<CameraDevice> = emptyList(),
    val cameraDiscoveryState: DiscoveryState = DiscoveryState.IDLE,
    val discoveredApps: List<ScrcpyApp> = emptyList(),
    val appDiscoveryState: DiscoveryState = DiscoveryState.IDLE
)

internal interface ScrcpyDiscoveryBridge {
    fun getCachedCameras(deviceId: String): List<CameraDevice>?
    fun setCachedCameras(deviceId: String, cameras: List<CameraDevice>)
    fun clearCachedCameras(deviceId: String)
    fun getCachedApps(deviceId: String): List<ScrcpyApp>?
    fun setCachedApps(deviceId: String, apps: List<ScrcpyApp>)
    fun clearCachedApps(deviceId: String)
    suspend fun query(
        clientToken: Any,
        appContext: Context?,
        deviceId: String,
        arg: String
    ): DiscoveryQueryResult
    fun parseCameras(output: String): List<CameraDevice>
    fun parseApps(output: String): List<ScrcpyApp>
    fun logWarn(tag: String, msg: String) {}
    fun logError(tag: String, msg: String, cause: Throwable? = null) {}
}

internal interface ScrcpyConfigBridge {
    fun loadCustomOptions(appContext: Context?): ScrcpyCustomOptions
    fun saveCustomValues(appContext: Context?, type: AddCustomDialogType, values: List<Int>)
    fun loadDeviceConfig(appContext: Context?, deviceKey: String): ScrcpyConfig?
    fun saveDeviceConfig(appContext: Context?, deviceKey: String, config: ScrcpyConfig)
    fun isRememberEnabled(appContext: Context?, deviceKey: String?): Boolean
    fun setRememberEnabled(appContext: Context?, deviceKey: String, enabled: Boolean)
    fun resetToDefaults(appContext: Context?, deviceKey: String)
}

private object DefaultScrcpyDiscoveryBridge : ScrcpyDiscoveryBridge {
    override fun getCachedCameras(deviceId: String): List<CameraDevice>? =
        ScrcpyDiscoveryCache.getCameras(deviceId)

    override fun setCachedCameras(deviceId: String, cameras: List<CameraDevice>) {
        ScrcpyDiscoveryCache.setCameras(deviceId, cameras)
    }

    override fun clearCachedCameras(deviceId: String) {
        ScrcpyDiscoveryCache.clearCameras(deviceId)
    }

    override fun getCachedApps(deviceId: String): List<ScrcpyApp>? =
        ScrcpyDiscoveryCache.getApps(deviceId)

    override fun setCachedApps(deviceId: String, apps: List<ScrcpyApp>) {
        ScrcpyDiscoveryCache.setApps(deviceId, apps)
    }

    override fun clearCachedApps(deviceId: String) {
        ScrcpyDiscoveryCache.clearApps(deviceId)
    }

    override suspend fun query(
        clientToken: Any,
        appContext: Context?,
        deviceId: String,
        arg: String
    ): DiscoveryQueryResult {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy discovery" }
        return ScrcpyDiscoveryCache.runQuery(clientToken as AdbClient, context, deviceId, arg)
    }

    override fun parseCameras(output: String): List<CameraDevice> =
        ScrcpyCameraParser.parse(output)

    override fun parseApps(output: String): List<ScrcpyApp> =
        ScrcpyAppParser.parse(output)

    override fun logWarn(tag: String, msg: String) {
        AppLogger.w(tag, msg)
    }

    override fun logError(tag: String, msg: String, cause: Throwable?) {
        AppLogger.e(tag, msg, cause)
    }
}

private object DefaultScrcpyConfigBridge : ScrcpyConfigBridge {
    override fun loadCustomOptions(appContext: Context?): ScrcpyCustomOptions {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy prefs" }
        return ScrcpyPreferencesStore(context).loadCustomOptions()
    }

    override fun saveCustomValues(appContext: Context?, type: AddCustomDialogType, values: List<Int>) {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy prefs" }
        ScrcpyPreferencesStore(context).saveCustomValues(type, values)
    }

    override fun loadDeviceConfig(appContext: Context?, deviceKey: String): ScrcpyConfig? {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy config" }
        return ScrcpyConfigStore.load(context, deviceKey)
    }

    override fun saveDeviceConfig(appContext: Context?, deviceKey: String, config: ScrcpyConfig) {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy config" }
        ScrcpyConfigStore.save(context, deviceKey, config)
    }

    override fun isRememberEnabled(appContext: Context?, deviceKey: String?): Boolean {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy config" }
        return ScrcpyConfigStore.isRememberEnabled(context, deviceKey)
    }

    override fun setRememberEnabled(appContext: Context?, deviceKey: String, enabled: Boolean) {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy config" }
        ScrcpyConfigStore.setRememberEnabled(context, deviceKey, enabled)
    }

    override fun resetToDefaults(appContext: Context?, deviceKey: String) {
        val context = requireNotNull(appContext) { "Application context is required for scrcpy config" }
        ScrcpyConfigStore.resetToDefaults(context, deviceKey)
    }
}

class ScrcpyScreenViewModel internal constructor(
    private val discoveryBridge: ScrcpyDiscoveryBridge = DefaultScrcpyDiscoveryBridge,
    private val configBridge: ScrcpyConfigBridge = DefaultScrcpyConfigBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    constructor() : this(
        discoveryBridge = DefaultScrcpyDiscoveryBridge,
        configBridge = DefaultScrcpyConfigBridge,
        scopeOverride = null,
        mainDispatcher = Dispatchers.Main.immediate
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _discoveryState = MutableStateFlow(ScrcpyDiscoveryUiState())
    internal val discoveryState: StateFlow<ScrcpyDiscoveryUiState> = _discoveryState.asStateFlow()

    private val _screenState = MutableStateFlow(ScrcpyScreenUiState())
    internal val screenState: StateFlow<ScrcpyScreenUiState> = _screenState.asStateFlow()

    private val _toastEvent = MutableStateFlow<ScrcpyScreenToast?>(null)
    internal val toastEvent: StateFlow<ScrcpyScreenToast?> = _toastEvent.asStateFlow()

    private val nextToastId = AtomicLong(0L)
    private var customOptionsInitialized = false
    private var lastConnected: Boolean? = null
    private var lastDeviceKey: String? = null
    private var lastDeviceId: String? = null
    private var lastCameraSourceActive = false
    private var lastVirtualSourceActive = false
    private var cameraDiscoveryJob: Job? = null
    private var appDiscoveryJob: Job? = null

    fun consumeToast(toastId: Long) {
        _toastEvent.update { current -> if (current?.id == toastId) null else current }
    }

    private fun emitToast(resId: Int) {
        _toastEvent.value = ScrcpyScreenToast.Resource(
            id = nextToastId.incrementAndGet(),
            resId = resId
        )
    }

    internal fun ensureCustomOptionsLoaded(appContext: Context?) {
        if (customOptionsInitialized) return
        customOptionsInitialized = true
        val options = configBridge.loadCustomOptions(appContext)
        _screenState.update { state ->
            var cfg = state.config
            if (!options.allowCustomValues) {
                cfg = clampDisallowedCustomValues(cfg)
            }
            state.copy(
                allowCustomValues = options.allowCustomValues,
                customMaxSizes = options.customMaxSizes,
                customFps = options.customFps,
                customBitrates = options.customBitrates,
                customAudioBitrates = options.customAudioBitrates,
                customDpis = options.customDpis,
                config = cfg
            )
        }
    }

    private fun clampDisallowedCustomValues(config: ScrcpyConfig): ScrcpyConfig {
        val defaultMaxSizes = listOf(0, 480, 720, 1080)
        val defaultFps = listOf(15, 30, 60)
        val defaultBitrates = listOf(2, 4, 8)
        val defaultAudioBitrates = listOf(64, 128, 192, 256, 320)
        val defaultDpis = listOf(null, 160, 240, 320, 420, 480)

        var newConfig = config
        if (config.maxSize !in defaultMaxSizes) newConfig = newConfig.copy(maxSize = 1080)
        if (config.maxFps !in defaultFps) newConfig = newConfig.copy(maxFps = 60)
        if (config.bitRateMbps !in defaultBitrates) newConfig = newConfig.copy(bitRateMbps = 8)
        if (config.audioBitRateKbps !in defaultAudioBitrates) newConfig = newConfig.copy(audioBitRateKbps = 128)
        if (config.newDisplayDpi !in defaultDpis) newConfig = newConfig.copy(newDisplayDpi = null)
        return newConfig
    }

    internal fun syncConnectionState(
        isDeviceConnected: Boolean,
        deviceKey: String?,
        supportsCamera: Boolean,
        supportsVirtual: Boolean,
        isMirroring: Boolean,
        activeSessionConfig: ScrcpyConfig?,
        appContext: Context?,
        onApplyOverlayFlags: (showFloatingNav: Boolean, showTouchpad: Boolean, showKeyboard: Boolean) -> Unit
    ) {
        if (lastConnected != isDeviceConnected) {
            lastConnected = isDeviceConnected
            _screenState.update {
                it.copy(selectedTab = if (isDeviceConnected) ScrcpyTab.CONFIGURATOR else ScrcpyTab.RECORDINGS)
            }
        }

        if (deviceKey != lastDeviceKey) {
            lastDeviceKey = deviceKey
            var baseConfig = activeSessionConfig ?: ScrcpyConfig()
            val remember = configBridge.isRememberEnabled(appContext, deviceKey)
            if (deviceKey != null) {
                val savedConfig = configBridge.loadDeviceConfig(appContext, deviceKey)
                if (savedConfig != null) {
                    if (!isMirroring) {
                        baseConfig = savedConfig
                        onApplyOverlayFlags(
                            savedConfig.showFloatingNav,
                            savedConfig.showTouchpad,
                            savedConfig.showKeyboard
                        )
                    }
                } else if (!isMirroring) {
                    baseConfig = ScrcpyConfig()
                    onApplyOverlayFlags(false, false, false)
                }
            }
            if (!_screenState.value.allowCustomValues) {
                baseConfig = clampDisallowedCustomValues(baseConfig)
            }
            _screenState.update {
                it.copy(config = baseConfig, rememberSettings = remember)
            }
        }

        _screenState.update { state ->
            var cfg = state.config
            if (!supportsCamera && cfg.videoSource == "camera") {
                cfg = cfg.copy(videoSource = "display")
            }
            if (!supportsVirtual && cfg.videoSource == "virtual") {
                cfg = cfg.copy(videoSource = "display")
            }
            if (cfg != state.config) state.copy(config = cfg) else state
        }
    }

    internal fun selectTab(tab: ScrcpyTab, isDeviceConnected: Boolean) {
        if (tab == ScrcpyTab.RECORDINGS || isDeviceConnected) {
            _screenState.update { it.copy(selectedTab = tab) }
        }
    }

    internal fun setFullScreen(fullScreen: Boolean) {
        _screenState.update { it.copy(isFullScreen = fullScreen) }
    }

    internal fun updateConfig(newConfig: ScrcpyConfig) {
        _screenState.update { it.copy(config = newConfig) }
    }

    internal fun saveConfigIfRemembered(appContext: Context?, deviceKey: String?, config: ScrcpyConfig = _screenState.value.config) {
        if (_screenState.value.rememberSettings && deviceKey != null) {
            configBridge.saveDeviceConfig(appContext, deviceKey, config)
        }
    }

    internal fun setRememberSettings(enabled: Boolean, deviceKey: String?, appContext: Context?) {
        if (deviceKey == null) return
        _screenState.update { it.copy(rememberSettings = enabled) }
        configBridge.setRememberEnabled(appContext, deviceKey, enabled)
        if (!enabled) {
            configBridge.resetToDefaults(appContext, deviceKey)
        }
    }

    internal fun resetDefaults(deviceKey: String?, appContext: Context?) {
        if (deviceKey == null) return
        _screenState.update { it.copy(config = ScrcpyConfig()) }
        configBridge.resetToDefaults(appContext, deviceKey)
        emitToast(R.string.scrcpy_settings_reset)
    }

    internal fun openAddDialog(type: AddCustomDialogType) {
        _screenState.update {
            it.copy(
                activeAddDialog = type,
                dialogInputValue = "",
                dialogErrorUseInvalidNum = false
            )
        }
    }

    internal fun updateDialogInput(value: String) {
        _screenState.update {
            it.copy(dialogInputValue = value, dialogErrorUseInvalidNum = false)
        }
    }

    internal fun dismissAddDialog() {
        _screenState.update { it.copy(activeAddDialog = null) }
    }

    internal fun confirmAddDialog(appContext: Context?) {
        val state = _screenState.value
        val dialogType = state.activeAddDialog ?: return
        val num = state.dialogInputValue.toIntOrNull()
        if (num == null || num <= 0) {
            _screenState.update { it.copy(dialogErrorUseInvalidNum = true) }
            return
        }

        _screenState.update { current ->
            when (dialogType) {
                AddCustomDialogType.MAX_SIZE -> {
                    val newList = (current.customMaxSizes + num).distinct().sorted()
                    configBridge.saveCustomValues(appContext, AddCustomDialogType.MAX_SIZE, newList)
                    current.copy(
                        customMaxSizes = newList,
                        config = current.config.copy(maxSize = num),
                        activeAddDialog = null
                    )
                }
                AddCustomDialogType.FPS -> {
                    val newList = (current.customFps + num).distinct().sorted()
                    configBridge.saveCustomValues(appContext, AddCustomDialogType.FPS, newList)
                    current.copy(
                        customFps = newList,
                        config = current.config.copy(maxFps = num),
                        activeAddDialog = null
                    )
                }
                AddCustomDialogType.BITRATE -> {
                    val newList = (current.customBitrates + num).distinct().sorted()
                    configBridge.saveCustomValues(appContext, AddCustomDialogType.BITRATE, newList)
                    current.copy(
                        customBitrates = newList,
                        config = current.config.copy(bitRateMbps = num),
                        activeAddDialog = null
                    )
                }
                AddCustomDialogType.AUDIO_BITRATE -> {
                    val newList = (current.customAudioBitrates + num).distinct().sorted()
                    configBridge.saveCustomValues(appContext, AddCustomDialogType.AUDIO_BITRATE, newList)
                    current.copy(
                        customAudioBitrates = newList,
                        config = current.config.copy(audioBitRateKbps = num),
                        activeAddDialog = null
                    )
                }
                AddCustomDialogType.DPI -> {
                    val newList = (current.customDpis + num).distinct().sorted()
                    configBridge.saveCustomValues(appContext, AddCustomDialogType.DPI, newList)
                    current.copy(
                        customDpis = newList,
                        config = current.config.copy(newDisplayDpi = num),
                        activeAddDialog = null
                    )
                }
            }
        }
    }

    internal fun syncDiscovery(
        activeId: String?,
        clientToken: Any?,
        appContext: Context?,
        videoSource: String,
        supportsCamera: Boolean,
        supportsVirtual: Boolean
    ) {
        val deviceChanged = activeId != lastDeviceId
        if (deviceChanged) {
            lastDeviceId = activeId
            lastCameraSourceActive = false
            lastVirtualSourceActive = false
            cameraDiscoveryJob?.cancel()
            cameraDiscoveryJob = null
            appDiscoveryJob?.cancel()
            appDiscoveryJob = null

            val cachedCameras = activeId?.let { discoveryBridge.getCachedCameras(it) } ?: emptyList()
            val cachedApps = activeId?.let { discoveryBridge.getCachedApps(it) } ?: emptyList()
            _discoveryState.value = ScrcpyDiscoveryUiState(
                discoveredCameras = cachedCameras,
                cameraDiscoveryState = if (cachedCameras.isNotEmpty()) DiscoveryState.SUCCESS else DiscoveryState.IDLE,
                discoveredApps = cachedApps,
                appDiscoveryState = if (cachedApps.isNotEmpty()) DiscoveryState.SUCCESS else DiscoveryState.IDLE
            )
        }

        val cameraActive = activeId != null && clientToken != null && supportsCamera && videoSource == "camera"
        if (cameraActive && (!lastCameraSourceActive || deviceChanged)) {
            startCameraDiscovery(activeId!!, clientToken!!, appContext)
        } else if (!cameraActive) {
            cameraDiscoveryJob?.cancel()
            cameraDiscoveryJob = null
        }
        lastCameraSourceActive = cameraActive

        val virtualActive = activeId != null && clientToken != null && supportsVirtual && videoSource == "virtual"
        if (virtualActive && (!lastVirtualSourceActive || deviceChanged)) {
            startAppDiscovery(activeId!!, clientToken!!, appContext)
        } else if (!virtualActive) {
            appDiscoveryJob?.cancel()
            appDiscoveryJob = null
        }
        lastVirtualSourceActive = virtualActive
    }

    internal fun refreshCameras(
        activeId: String?,
        clientToken: Any?,
        appContext: Context?,
        supportsCamera: Boolean,
        videoSource: String
    ) {
        if (activeId == null) return
        discoveryBridge.clearCachedCameras(activeId)
        _discoveryState.update {
            it.copy(
                discoveredCameras = emptyList(),
                cameraDiscoveryState = if (supportsCamera && videoSource == "camera") DiscoveryState.LOADING else it.cameraDiscoveryState
            )
        }
        if (clientToken != null && supportsCamera && videoSource == "camera") {
            startCameraDiscovery(activeId, clientToken, appContext)
        }
    }

    internal fun refreshApps(
        activeId: String?,
        clientToken: Any?,
        appContext: Context?,
        supportsVirtual: Boolean,
        videoSource: String
    ) {
        if (activeId == null) return
        discoveryBridge.clearCachedApps(activeId)
        _discoveryState.update {
            it.copy(
                discoveredApps = emptyList(),
                appDiscoveryState = if (supportsVirtual && videoSource == "virtual") DiscoveryState.LOADING else it.appDiscoveryState
            )
        }
        if (clientToken != null && supportsVirtual && videoSource == "virtual") {
            startAppDiscovery(activeId, clientToken, appContext)
        }
    }

    private fun startCameraDiscovery(activeId: String, clientToken: Any, appContext: Context?) {
        val cached = discoveryBridge.getCachedCameras(activeId)
        if (!cached.isNullOrEmpty()) {
            _discoveryState.update {
                it.copy(discoveredCameras = cached, cameraDiscoveryState = DiscoveryState.SUCCESS)
            }
            return
        }
        cameraDiscoveryJob?.cancel()
        _discoveryState.update { it.copy(cameraDiscoveryState = DiscoveryState.LOADING) }

        val job = vmScope.launch(mainDispatcher, start = CoroutineStart.LAZY) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val result = discoveryBridge.query(clientToken, appContext, activeId, "list_camera_sizes=true")
                if (cameraDiscoveryJob !== thisJob) return@launch
                when (result) {
                    is DiscoveryQueryResult.Success -> {
                        val parsed = discoveryBridge.parseCameras(result.output)
                        if (parsed.isNotEmpty()) {
                            discoveryBridge.setCachedCameras(activeId, parsed)
                            _discoveryState.update {
                                it.copy(discoveredCameras = parsed, cameraDiscoveryState = DiscoveryState.SUCCESS)
                            }
                        } else {
                            discoveryBridge.logWarn("ScrcpyScreen", "Discovered 0 cameras. Output: ${result.output}")
                            _discoveryState.update { it.copy(cameraDiscoveryState = DiscoveryState.EMPTY) }
                        }
                    }
                    is DiscoveryQueryResult.TimedOut -> {
                        discoveryBridge.logWarn("ScrcpyScreen", "Camera discovery timed out after ${result.timeoutMs}ms")
                        _discoveryState.update { it.copy(cameraDiscoveryState = DiscoveryState.TIMED_OUT) }
                    }
                    is DiscoveryQueryResult.Failed -> {
                        discoveryBridge.logError("ScrcpyScreen", "Camera discovery failed: ${result.reason}", result.cause)
                        _discoveryState.update { it.copy(cameraDiscoveryState = DiscoveryState.FAILED) }
                    }
                }
            } catch (e: CancellationException) {
                if (cameraDiscoveryJob === thisJob && _discoveryState.value.cameraDiscoveryState == DiscoveryState.LOADING) {
                    _discoveryState.update { it.copy(cameraDiscoveryState = DiscoveryState.IDLE) }
                }
                throw e
            } catch (e: Exception) {
                discoveryBridge.logError("ScrcpyScreen", "Failed to discover cameras", e)
                if (cameraDiscoveryJob === thisJob) {
                    _discoveryState.update { it.copy(cameraDiscoveryState = DiscoveryState.FAILED) }
                }
            }
        }
        cameraDiscoveryJob = job
        job.start()
    }

    private fun startAppDiscovery(activeId: String, clientToken: Any, appContext: Context?) {
        val cached = discoveryBridge.getCachedApps(activeId)
        if (!cached.isNullOrEmpty()) {
            _discoveryState.update {
                it.copy(discoveredApps = cached, appDiscoveryState = DiscoveryState.SUCCESS)
            }
            return
        }
        appDiscoveryJob?.cancel()
        _discoveryState.update { it.copy(appDiscoveryState = DiscoveryState.LOADING) }

        val job = vmScope.launch(mainDispatcher, start = CoroutineStart.LAZY) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                val result = discoveryBridge.query(clientToken, appContext, activeId, "list_apps=true")
                if (appDiscoveryJob !== thisJob) return@launch
                when (result) {
                    is DiscoveryQueryResult.Success -> {
                        val parsed = discoveryBridge.parseApps(result.output)
                        if (parsed.isNotEmpty()) {
                            discoveryBridge.setCachedApps(activeId, parsed)
                            _discoveryState.update {
                                it.copy(discoveredApps = parsed, appDiscoveryState = DiscoveryState.SUCCESS)
                            }
                        } else {
                            discoveryBridge.logWarn("ScrcpyScreen", "Discovered 0 apps. Output: ${result.output}")
                            _discoveryState.update { it.copy(appDiscoveryState = DiscoveryState.EMPTY) }
                        }
                    }
                    is DiscoveryQueryResult.TimedOut -> {
                        discoveryBridge.logWarn("ScrcpyScreen", "App discovery timed out after ${result.timeoutMs}ms")
                        _discoveryState.update { it.copy(appDiscoveryState = DiscoveryState.TIMED_OUT) }
                    }
                    is DiscoveryQueryResult.Failed -> {
                        discoveryBridge.logError("ScrcpyScreen", "App discovery failed: ${result.reason}", result.cause)
                        _discoveryState.update { it.copy(appDiscoveryState = DiscoveryState.FAILED) }
                    }
                }
            } catch (e: CancellationException) {
                if (appDiscoveryJob === thisJob && _discoveryState.value.appDiscoveryState == DiscoveryState.LOADING) {
                    _discoveryState.update { it.copy(appDiscoveryState = DiscoveryState.IDLE) }
                }
                throw e
            } catch (e: Exception) {
                discoveryBridge.logError("ScrcpyScreen", "Failed to discover apps", e)
                if (appDiscoveryJob === thisJob) {
                    _discoveryState.update { it.copy(appDiscoveryState = DiscoveryState.FAILED) }
                }
            }
        }
        appDiscoveryJob = job
        job.start()
    }

    override fun onCleared() {
        cameraDiscoveryJob?.cancel()
        appDiscoveryJob?.cancel()
        super.onCleared()
    }
}
