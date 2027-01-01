package io.github.rhythmcache.dioxamine.scrcpy

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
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

class ScrcpyScreenViewModel internal constructor(
    private val discoveryBridge: ScrcpyDiscoveryBridge = DefaultScrcpyDiscoveryBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : ViewModel() {

    constructor() : this(
        discoveryBridge = DefaultScrcpyDiscoveryBridge,
        scopeOverride = null,
        mainDispatcher = Dispatchers.Main.immediate
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _discoveryState = MutableStateFlow(ScrcpyDiscoveryUiState())
    internal val discoveryState: StateFlow<ScrcpyDiscoveryUiState> = _discoveryState.asStateFlow()

    private var lastDeviceId: String? = null
    private var lastCameraSourceActive = false
    private var lastVirtualSourceActive = false
    private var cameraDiscoveryJob: Job? = null
    private var appDiscoveryJob: Job? = null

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
