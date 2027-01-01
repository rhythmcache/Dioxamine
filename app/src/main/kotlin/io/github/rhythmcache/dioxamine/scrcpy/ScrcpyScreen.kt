package io.github.rhythmcache.dioxamine.scrcpy

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import io.github.rhythmcache.dioxamine.adb.builtin.touchpad.HidKeyCodes
import io.github.rhythmcache.dioxamine.adb.builtin.touchpad.VirtualKeyboardHelper
import io.github.rhythmcache.dioxamine.core.AppLogger
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.AdbViewModel
import io.github.rhythmcache.adb.AdbDeviceMode
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

private enum class ScrcpyTab { CONFIGURATOR, LOGS, RECORDINGS }
internal enum class AddCustomDialogType { MAX_SIZE, FPS, BITRATE, AUDIO_BITRATE, DPI }
internal enum class ControlSide { LEFT, TOP, RIGHT, BOTTOM }
internal enum class DiscoveryState { IDLE, LOADING, SUCCESS, EMPTY, TIMED_OUT, FAILED }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScrcpyScreen(
    vm: AdbViewModel,
    scrcpyVm: ScrcpyViewModel = viewModel(),
    onFullScreenChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val activeId = vm.activeDeviceId
    val activeConn = activeId?.let { vm.devices[it] }
    val client = vm.activeClient()
    val isDeviceConnected = activeConn != null && client != null

    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val allowCustomValues = remember(prefs) { prefs.getBoolean("scrcpy_allow_custom_values", false) }

    var customMaxSizes by remember {
        mutableStateOf(
            prefs.getStringSet("scrcpy_custom_max_sizes", emptySet())
                ?.mapNotNull { it.toIntOrNull() }?.sorted() ?: emptyList()
        )
    }
    var customFps by remember {
        mutableStateOf(
            prefs.getStringSet("scrcpy_custom_fps", emptySet())
                ?.mapNotNull { it.toIntOrNull() }?.sorted() ?: emptyList()
        )
    }
    var customBitrates by remember {
        mutableStateOf(
            prefs.getStringSet("scrcpy_custom_bitrates", emptySet())
                ?.mapNotNull { it.toIntOrNull() }?.sorted() ?: emptyList()
        )
    }
    var customAudioBitrates by remember {
        mutableStateOf(
            prefs.getStringSet("scrcpy_custom_audio_bitrates", emptySet())
                ?.mapNotNull { it.toIntOrNull() }?.sorted() ?: emptyList()
        )
    }
    var customDpis by remember {
        mutableStateOf(
            prefs.getStringSet("scrcpy_custom_dpis", emptySet())
                ?.mapNotNull { it.toIntOrNull() }?.sorted() ?: emptyList()
        )
    }

    var activeAddDialog by remember { mutableStateOf<AddCustomDialogType?>(null) }
    var dialogInputValue by remember { mutableStateOf("") }
    var dialogErrorMsg by remember { mutableStateOf<String?>(null) }

    val deviceKey = activeConn?.uniqueId ?: activeConn?.id
    var config by remember(deviceKey) {
        mutableStateOf(scrcpyVm.activeSession?.config ?: ScrcpyConfig())
    }
    var rememberSettings by remember(deviceKey) {
        mutableStateOf(ScrcpyConfigStore.isRememberEnabled(context, deviceKey))
    }

    LaunchedEffect(deviceKey) {
        if (deviceKey != null) {
            val savedConfig = ScrcpyConfigStore.load(context, deviceKey)
            if (savedConfig != null) {
                if (!scrcpyVm.isMirroring) {
                    config = savedConfig
                    scrcpyVm.showFloatingNav = savedConfig.showFloatingNav
                    scrcpyVm.showTouchpadOverlay = savedConfig.showTouchpad
                    scrcpyVm.showKeyboard = savedConfig.showKeyboard
                }
            } else if (!scrcpyVm.isMirroring) {
                config = ScrcpyConfig()
                scrcpyVm.showFloatingNav = false
                scrcpyVm.showTouchpadOverlay = false
                scrcpyVm.showKeyboard = false
            }
            rememberSettings = ScrcpyConfigStore.isRememberEnabled(context, deviceKey)
        }
    }

    val isMirroring = scrcpyVm.isMirroring
    val isRecording = scrcpyVm.isRecording
    var isFullScreen by remember { mutableStateOf(false) }

    BackHandler(enabled = isFullScreen) {
        isFullScreen = false
    }
    var selectedTab by remember(isDeviceConnected) {
        mutableStateOf(if (isDeviceConnected) ScrcpyTab.CONFIGURATOR else ScrcpyTab.RECORDINGS)
    }

    val canRecord = (config.videoEnabled || config.audioEnabled) &&
            (!config.videoEnabled || config.videoCodec in listOf("h264", "h265")) &&
            (!config.audioEnabled || config.audioCodec == "aac")

    LaunchedEffect(isDeviceConnected) {
        if (!isDeviceConnected) {
            selectedTab = ScrcpyTab.RECORDINGS
        }
    }

    LaunchedEffect(isFullScreen) {
        onFullScreenChange(isFullScreen)
    }

    LaunchedEffect(allowCustomValues) {
        if (!allowCustomValues) {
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
            config = newConfig
        }
    }

    val torchOn = scrcpyVm.torchOn
    val errorMessage = scrcpyVm.errorMessage

    val videoWidth = scrcpyVm.videoWidth
    val videoHeight = scrcpyVm.videoHeight

    val activeSession = scrcpyVm.activeSession

    var discoveredCameras by remember(activeId) {
        mutableStateOf(activeId?.let { ScrcpyDiscoveryCache.getCameras(it) } ?: emptyList())
    }
    var cameraDiscoveryState by remember(activeId) {
        mutableStateOf(
            if (activeId != null && !ScrcpyDiscoveryCache.getCameras(activeId).isNullOrEmpty()) {
                DiscoveryState.SUCCESS
            } else {
                DiscoveryState.IDLE
            }
        )
    }
    var refreshCamerasTrigger by remember { mutableIntStateOf(0) }

    var discoveredApps by remember(activeId) {
        mutableStateOf(activeId?.let { ScrcpyDiscoveryCache.getApps(it) } ?: emptyList())
    }
    var appDiscoveryState by remember(activeId) {
        mutableStateOf(
            if (activeId != null && !ScrcpyDiscoveryCache.getApps(activeId).isNullOrEmpty()) {
                DiscoveryState.SUCCESS
            } else {
                DiscoveryState.IDLE
            }
        )
    }
    var refreshAppsTrigger by remember { mutableIntStateOf(0) }

    val apiLevel = activeConn?.apiLevel ?: 30
    val supportsAudio = apiLevel >= 30
    val supportsCamera = apiLevel >= 31
    val supportsVirtual = apiLevel >= 29

    LaunchedEffect(supportsCamera) {
        if (!supportsCamera && config.videoSource == "camera") {
            config = config.copy(videoSource = "display")
        }
    }

    LaunchedEffect(supportsVirtual) {
        if (!supportsVirtual && config.videoSource == "virtual") {
            config = config.copy(videoSource = "display")
        }
    }

    LaunchedEffect(activeId, config.videoSource, refreshCamerasTrigger) {
        val currentActiveId = activeId ?: return@LaunchedEffect
        val currentClient = client ?: return@LaunchedEffect

        if (supportsCamera && config.videoSource == "camera") {
            val cached = ScrcpyDiscoveryCache.getCameras(currentActiveId)
            if (!cached.isNullOrEmpty()) {
                discoveredCameras = cached
                cameraDiscoveryState = DiscoveryState.SUCCESS
                return@LaunchedEffect
            }
            cameraDiscoveryState = DiscoveryState.LOADING
            try {
                when (val result = ScrcpyDiscoveryCache.runQuery(currentClient, context, currentActiveId, "list_camera_sizes=true")) {
                    is DiscoveryQueryResult.Success -> {
                        val parsed = ScrcpyCameraParser.parse(result.output)
                        if (parsed.isNotEmpty()) {
                            ScrcpyDiscoveryCache.setCameras(currentActiveId, parsed)
                            discoveredCameras = parsed
                            cameraDiscoveryState = DiscoveryState.SUCCESS
                        } else {
                            AppLogger.w("ScrcpyScreen", "Discovered 0 cameras. Output: ${result.output}")
                            cameraDiscoveryState = DiscoveryState.EMPTY
                        }
                    }
                    is DiscoveryQueryResult.TimedOut -> {
                        AppLogger.w("ScrcpyScreen", "Camera discovery timed out after ${result.timeoutMs}ms")
                        cameraDiscoveryState = DiscoveryState.TIMED_OUT
                    }
                    is DiscoveryQueryResult.Failed -> {
                        AppLogger.e("ScrcpyScreen", "Camera discovery failed: ${result.reason}", result.cause)
                        cameraDiscoveryState = DiscoveryState.FAILED
                    }
                }
            } catch (e: CancellationException) {
                if (cameraDiscoveryState == DiscoveryState.LOADING) {
                    cameraDiscoveryState = DiscoveryState.IDLE
                }
                throw e
            } catch (e: Exception) {
                AppLogger.e("ScrcpyScreen", "Failed to discover cameras", e)
                cameraDiscoveryState = DiscoveryState.FAILED
            }
        }
    }

    LaunchedEffect(activeId, config.videoSource, refreshAppsTrigger) {
        val currentActiveId = activeId ?: return@LaunchedEffect
        val currentClient = client ?: return@LaunchedEffect

        if (supportsVirtual && config.videoSource == "virtual") {
            val cached = ScrcpyDiscoveryCache.getApps(currentActiveId)
            if (!cached.isNullOrEmpty()) {
                discoveredApps = cached
                appDiscoveryState = DiscoveryState.SUCCESS
                return@LaunchedEffect
            }
            appDiscoveryState = DiscoveryState.LOADING
            try {
                when (val result = ScrcpyDiscoveryCache.runQuery(currentClient, context, currentActiveId, "list_apps=true")) {
                    is DiscoveryQueryResult.Success -> {
                        val parsed = ScrcpyAppParser.parse(result.output)
                        if (parsed.isNotEmpty()) {
                            ScrcpyDiscoveryCache.setApps(currentActiveId, parsed)
                            discoveredApps = parsed
                            appDiscoveryState = DiscoveryState.SUCCESS
                        } else {
                            AppLogger.w("ScrcpyScreen", "Discovered 0 apps. Output: ${result.output}")
                            appDiscoveryState = DiscoveryState.EMPTY
                        }
                    }
                    is DiscoveryQueryResult.TimedOut -> {
                        AppLogger.w("ScrcpyScreen", "App discovery timed out after ${result.timeoutMs}ms")
                        appDiscoveryState = DiscoveryState.TIMED_OUT
                    }
                    is DiscoveryQueryResult.Failed -> {
                        AppLogger.e("ScrcpyScreen", "App discovery failed: ${result.reason}", result.cause)
                        appDiscoveryState = DiscoveryState.FAILED
                    }
                }
            } catch (e: CancellationException) {
                if (appDiscoveryState == DiscoveryState.LOADING) {
                    appDiscoveryState = DiscoveryState.IDLE
                }
                throw e
            } catch (e: Exception) {
                AppLogger.e("ScrcpyScreen", "Failed to discover apps", e)
                appDiscoveryState = DiscoveryState.FAILED
            }
        }
    }

    val isModeSupported = activeConn == null || activeConn.mode !in setOf(AdbDeviceMode.SIDELOAD, AdbDeviceMode.RECOVERY, AdbDeviceMode.RESCUE)
    val unsupportedModeName = when (activeConn?.mode) {
        AdbDeviceMode.SIDELOAD -> "Sideload"
        AdbDeviceMode.RECOVERY -> "Recovery"
        AdbDeviceMode.RESCUE -> "Rescue"
        else -> "this"
    }

    fun stopMirroring() {
        scrcpyVm.stopMirroring()
        isFullScreen = false
    }

    DisposableEffect(Unit) {
        onDispose {
            onFullScreenChange(false)
        }
    }

    fun startMirroring(holder: SurfaceHolder? = null) {
        val activeClient = client ?: return
        val validationErrors = config.validate(apiLevel)
        if (validationErrors.isNotEmpty()) {
            scrcpyVm.errorMessage = context.getString(R.string.scrcpy_invalid_config_prefix) + validationErrors.joinToString("\n") { "\u2022 $it" }
            scrcpyVm.isMirroring = false
            return
        }

        if (rememberSettings && deviceKey != null) {
            ScrcpyConfigStore.save(context, deviceKey, config)
        }

        val isDisplayMode = config.videoEnabled && config.videoSource != "camera"
        scrcpyVm.showFloatingNav = if (isDisplayMode) config.showFloatingNav else false
        scrcpyVm.showTouchpadOverlay = if (isDisplayMode) config.showTouchpad else false
        scrcpyVm.showKeyboard = if (isDisplayMode) config.showKeyboard else false

        val session = ScrcpySession(
            context = context.applicationContext,
            client = activeClient,
            config = config,
            onDimensions = { w, h ->
                scrcpyVm.videoWidth = w
                scrcpyVm.videoHeight = h
            },
            onError = { msg ->
                if (scrcpyVm.isMirroring) {
                    scrcpyVm.errorMessage = msg
                    scrcpyVm.stopMirroring()
                }
            },
            onRecordingStateChanged = { recording ->
                scrcpyVm.isRecording = recording
            },
            awaitPreviousTeardown = {
                scrcpyVm.awaitPreviousTeardown()
            }
        )
        scrcpyVm.activeSession = session
        scrcpyVm.isMirroring = true
        session.start(holder)
    }

    fun toggleRecording() {
        val session = activeSession ?: return
        if (isRecording) {
            session.stopRecording()
        } else {
            session.startRecording()
        }
    }

    val fixedPlayerHeight = 280.dp
    val scrollState = rememberScrollState()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = if (isFullScreen) {
                    Modifier.fillMaxSize().background(Color.Black)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(fixedPlayerHeight)
                        .background(Color.Black)
                },
                contentAlignment = Alignment.Center
            ) {
                if (isMirroring) {
                    if (config.videoEnabled) {
                        ScrcpyVideoPlayer(
                            modifier = Modifier.fillMaxSize(),
                            session = activeSession,
                            videoWidth = videoWidth,
                            videoHeight = videoHeight,
                            isFullScreen = isFullScreen,
                            showFloatingNav = scrcpyVm.showFloatingNav && config.videoSource != "camera",
                            onToggleFloatingNav = {
                                if (config.videoSource != "camera") {
                                    val next = !scrcpyVm.showFloatingNav
                                    scrcpyVm.showFloatingNav = next
                                    config = config.copy(showFloatingNav = next)
                                    if (rememberSettings && deviceKey != null) {
                                        ScrcpyConfigStore.save(context, deviceKey, config)
                                    }
                                }
                            },
                            showTouchpadOverlay = scrcpyVm.showTouchpadOverlay && config.videoSource != "camera",
                            onToggleTouchpadOverlay = {
                                if (config.videoSource != "camera") {
                                    val next = !scrcpyVm.showTouchpadOverlay
                                    scrcpyVm.showTouchpadOverlay = next
                                    config = config.copy(showTouchpad = next)
                                    if (next) activeSession?.ensureUhidDevices()
                                    if (rememberSettings && deviceKey != null) {
                                        ScrcpyConfigStore.save(context, deviceKey, config)
                                    }
                                }
                            },
                            showKeyboard = scrcpyVm.showKeyboard && config.videoSource != "camera",
                            onToggleKeyboard = { next ->
                                if (config.videoSource != "camera") {
                                    scrcpyVm.showKeyboard = next
                                    config = config.copy(showKeyboard = next)
                                    if (next) activeSession?.ensureUhidDevices()
                                    if (rememberSettings && deviceKey != null) {
                                        ScrcpyConfigStore.save(context, deviceKey, config)
                                    }
                                }
                            },
                            bindVolumeKeys = config.bindVolumeKeys,
                            videoSourceIsCamera = config.videoSource == "camera",
                            torchOn = torchOn,
                            isRecording = isRecording,
                            canRecord = canRecord,
                            onToggleRecord = { toggleRecording() },
                            onToggleTorch = {
                                scrcpyVm.torchOn = !torchOn
                                activeSession?.sendCameraSetTorch(scrcpyVm.torchOn)
                            },
                            onToggleFullScreen = { isFullScreen = !isFullScreen },
                            onRotateDevice = { activeSession?.sendRotateDevice() },
                            onPasteClipboard = if (config.controlEnabled && config.videoSource != "camera") {
                                {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clip = cm?.primaryClip
                                    if (clip != null && clip.itemCount > 0) {
                                        val text = clip.getItemAt(0)?.text?.toString()
                                        if (!text.isNullOrEmpty()) {
                                            activeSession?.sendSetClipboard(text, paste = true)
                                        }
                                    }
                                }
                            } else null,
                            onStop = { stopMirroring() },
                            onNavBack = { activeSession?.sendNavBack() },
                            onNavHome = { activeSession?.sendNavHome() },
                            onNavRecents = { activeSession?.sendNavRecents() },
                            onKeyEvent = { action, keyCode ->
                                activeSession?.sendKeycode(action, keyCode)
                            },
                            onTouchEvent = { action, pointerId, x, y, vw, vh ->
                                if (config.videoSource != "camera") {
                                    activeSession?.sendTouchEvent(action, pointerId, x, y, vw, vh)
                                }
                            },
                            onSurfaceCreated = { holder ->
                                val existingSession = activeSession
                                if (existingSession != null && isMirroring) {
                                    existingSession.attachSurface(holder.surface)
                                } else {
                                    startMirroring(holder)
                                }
                            },
                            onSurfaceDestroyed = {
                                activeSession?.detachSurface()
                            }
                        )
                    } else {
                        ScrcpyAudioOnlyPlayer(
                            modifier = Modifier.fillMaxSize(),
                            config = config,
                            isRecording = isRecording,
                            canRecord = canRecord,
                            onToggleRecord = { toggleRecording() },
                            onStop = { stopMirroring() }
                        )
                    }
                } else if (errorMessage != null) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(44.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.scrcpy_mirroring_failed),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { scrcpyVm.errorMessage = null }) {
                            Text(stringResource(R.string.btn_dismiss), color = MaterialTheme.colorScheme.error)
                        }
                    }
                } else if (!isDeviceConnected) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.scrcpy_no_device_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.scrcpy_no_device_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                } else if (!isModeSupported) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.scrcpy_mode_not_supported, unsupportedModeName),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.scrcpy_mode_not_supported_desc, unsupportedModeName),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.scrcpy_mirroring_idle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
            }
            if (!isFullScreen) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Text(stringResource(R.string.scrcpy_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        Text(
                            if (activeConn?.androidVersion != null) {
                                stringResource(R.string.scrcpy_target_version, activeConn.label, activeConn.androidVersion)
                            } else if (activeConn != null) {
                                stringResource(R.string.scrcpy_target, activeConn.label)
                            } else {
                                stringResource(R.string.no_devices_connected)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        Spacer(Modifier.height(8.dp))

                        val disabledTabColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

                        PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                            Tab(
                                selected = selectedTab == ScrcpyTab.CONFIGURATOR,
                                onClick = { if (isDeviceConnected) selectedTab = ScrcpyTab.CONFIGURATOR },
                                enabled = isDeviceConnected,
                                unselectedContentColor = if (isDeviceConnected) MaterialTheme.colorScheme.onSurfaceVariant else disabledTabColor,
                                text = {
                                    Text(
                                        text = stringResource(R.string.scrcpy_tab_configurator),
                                        color = if (isDeviceConnected) Color.Unspecified else disabledTabColor,
                                    )
                                },
                            )
                            Tab(
                                selected = selectedTab == ScrcpyTab.LOGS,
                                onClick = { if (isDeviceConnected) selectedTab = ScrcpyTab.LOGS },
                                enabled = isDeviceConnected,
                                unselectedContentColor = if (isDeviceConnected) MaterialTheme.colorScheme.onSurfaceVariant else disabledTabColor,
                                text = {
                                    Text(
                                        text = stringResource(R.string.scrcpy_tab_logs),
                                        color = if (isDeviceConnected) Color.Unspecified else disabledTabColor,
                                    )
                                },
                            )
                            Tab(
                                selected = selectedTab == ScrcpyTab.RECORDINGS,
                                onClick = { selectedTab = ScrcpyTab.RECORDINGS },
                                text = { Text(stringResource(R.string.scrcpy_tab_recordings)) },
                            )
                        }

                        when (selectedTab) {
                            ScrcpyTab.CONFIGURATOR -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(scrollState)
                                        .padding(16.dp)
                                ) {
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(16.dp)) {
                                            VideoSettings(
                                                config = config,
                                                isMirroring = isMirroring,
                                                supportsAudio = supportsAudio,
                                                supportsCamera = supportsCamera,
                                                supportsVirtual = supportsVirtual,
                                                apiLevel = apiLevel,
                                                allowCustomValues = allowCustomValues,
                                                customMaxSizes = customMaxSizes,
                                                customFps = customFps,
                                                customBitrates = customBitrates,
                                                customDpis = customDpis,
                                                discoveredCameras = discoveredCameras,
                                                cameraDiscoveryState = cameraDiscoveryState,
                                                discoveredApps = discoveredApps,
                                                appDiscoveryState = appDiscoveryState,
                                                onRefreshCameras = {
                                                    activeId?.let { ScrcpyDiscoveryCache.clearCameras(it) }
                                                    discoveredCameras = emptyList()
                                                    if (supportsCamera && config.videoSource == "camera") {
                                                        cameraDiscoveryState = DiscoveryState.LOADING
                                                    }
                                                    refreshCamerasTrigger++
                                                },
                                                onRefreshApps = {
                                                    activeId?.let { ScrcpyDiscoveryCache.clearApps(it) }
                                                    discoveredApps = emptyList()
                                                    if (supportsVirtual && config.videoSource == "virtual") {
                                                        appDiscoveryState = DiscoveryState.LOADING
                                                    }
                                                    refreshAppsTrigger++
                                                },
                                                onConfigChange = { config = it },
                                                onOpenAddDialog = { type ->
                                                    activeAddDialog = type
                                                    dialogInputValue = ""
                                                    dialogErrorMsg = null
                                                }
                                            )

                                            Spacer(Modifier.height(12.dp))
                                            HorizontalDivider()
                                            Spacer(Modifier.height(12.dp))

                                            AudioSettings(
                                                config = config,
                                                isMirroring = isMirroring,
                                                supportsAudio = supportsAudio,
                                                apiLevel = apiLevel,
                                                allowCustomValues = allowCustomValues,
                                                customAudioBitrates = customAudioBitrates,
                                                onConfigChange = { config = it },
                                                onOpenAddDialog = { type ->
                                                    activeAddDialog = type
                                                    dialogInputValue = ""
                                                    dialogErrorMsg = null
                                                }
                                            )

                                            Spacer(Modifier.height(12.dp))
                                            HorizontalDivider()
                                            Spacer(Modifier.height(12.dp))

                                            DisplaySettings(
                                                config = config,
                                                isMirroring = isMirroring,
                                                showFloatingNav = scrcpyVm.showFloatingNav,
                                                showTouchpadOverlay = scrcpyVm.showTouchpadOverlay,
                                                showKeyboard = scrcpyVm.showKeyboard,
                                                onShowFloatingNavChange = { next ->
                                                    if (config.videoEnabled && config.videoSource != "camera") {
                                                        scrcpyVm.showFloatingNav = next
                                                        config = config.copy(showFloatingNav = next)
                                                        if (rememberSettings && deviceKey != null) {
                                                            ScrcpyConfigStore.save(context, deviceKey, config)
                                                        }
                                                    }
                                                },
                                                onShowTouchpadChange = { next ->
                                                    if (config.videoEnabled && config.videoSource != "camera") {
                                                        scrcpyVm.showTouchpadOverlay = next
                                                        config = config.copy(showTouchpad = next)
                                                        if (next) activeSession?.ensureUhidDevices()
                                                        if (rememberSettings && deviceKey != null) {
                                                            ScrcpyConfigStore.save(context, deviceKey, config)
                                                        }
                                                    }
                                                },
                                                onShowKeyboardChange = { next ->
                                                    if (config.videoEnabled && config.videoSource != "camera") {
                                                        scrcpyVm.showKeyboard = next
                                                        config = config.copy(showKeyboard = next)
                                                        if (next) activeSession?.ensureUhidDevices()
                                                        if (rememberSettings && deviceKey != null) {
                                                            ScrcpyConfigStore.save(context, deviceKey, config)
                                                        }
                                                    }
                                                },
                                                onConfigChange = {
                                                    config = it
                                                    if (config.videoEnabled && config.videoSource != "camera") {
                                                        activeSession?.clipboardSyncEnabled = it.clipboardSync
                                                    }
                                                    if (rememberSettings && deviceKey != null) {
                                                        ScrcpyConfigStore.save(context, deviceKey, it)
                                                    }
                                                }
                                            )

                                            Spacer(Modifier.height(16.dp))

                                            if (isDeviceConnected && deviceKey != null) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clickable(enabled = !isMirroring) {
                                                                val next = !rememberSettings
                                                                rememberSettings = next
                                                                ScrcpyConfigStore.setRememberEnabled(context, deviceKey, next)
                                                                if (!next) {
                                                                    ScrcpyConfigStore.resetToDefaults(context, deviceKey)
                                                                }
                                                            }
                                                    ) {
                                                        Checkbox(
                                                            checked = rememberSettings,
                                                            onCheckedChange = { checked ->
                                                                rememberSettings = checked
                                                                ScrcpyConfigStore.setRememberEnabled(context, deviceKey, checked)
                                                                if (!checked) {
                                                                    ScrcpyConfigStore.resetToDefaults(context, deviceKey)
                                                                }
                                                            },
                                                            enabled = !isMirroring
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(
                                                            text = stringResource(R.string.scrcpy_remember_settings),
                                                            style = MaterialTheme.typography.bodyMedium
                                                        )
                                                    }

                                                    TextButton(
                                                        onClick = {
                                                            config = ScrcpyConfig()
                                                            ScrcpyConfigStore.resetToDefaults(context, deviceKey)
                                                            Toast.makeText(context, context.getString(R.string.scrcpy_settings_reset), Toast.LENGTH_SHORT).show()
                                                        },
                                                        enabled = !isMirroring
                                                    ) {
                                                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(stringResource(R.string.scrcpy_btn_reset_defaults))
                                                    }
                                                }

                                                Spacer(Modifier.height(8.dp))
                                            }

                                            if (errorMessage != null) {
                                                Text(errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                                Spacer(Modifier.height(8.dp))
                                            }

                                            Button(
                                                onClick = {
                                                    scrcpyVm.errorMessage = null
                                                    if (isMirroring) {
                                                        stopMirroring()
                                                    } else {
                                                        if (rememberSettings && deviceKey != null) {
                                                            ScrcpyConfigStore.save(context, deviceKey, config)
                                                        }
                                                        if (config.videoEnabled) {
                                                            scrcpyVm.isMirroring = true
                                                        } else {
                                                            scrcpyVm.isMirroring = true
                                                            startMirroring(null)
                                                        }
                                                    }
                                                },
                                                enabled = isDeviceConnected && isModeSupported,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(if (isMirroring) Icons.Filled.Stop else Icons.AutoMirrored.Filled.ScreenShare, contentDescription = null)
                                                Spacer(Modifier.width(8.dp))
                                                Text(if (isMirroring) stringResource(R.string.scrcpy_stop_mirroring) else stringResource(R.string.scrcpy_start_mirroring))
                                            }
                                        }
                                    }
                                }
                            }
                            ScrcpyTab.LOGS -> {
                                ScrcpyLogViewer(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    activeConn = activeConn,
                                    config = config
                                )
                            }
                            ScrcpyTab.RECORDINGS -> {
                                ScrcpyRecordingsViewer(
                                    modifier = Modifier.fillMaxSize(),
                                    isRecording = isRecording
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (activeAddDialog != null) {
        val dialogType = activeAddDialog!!
        val titleText = when (dialogType) {
            AddCustomDialogType.MAX_SIZE -> stringResource(R.string.dialog_add_max_size_title)
            AddCustomDialogType.FPS -> stringResource(R.string.dialog_add_fps_title)
            AddCustomDialogType.BITRATE -> stringResource(R.string.dialog_add_bitrate_title)
            AddCustomDialogType.AUDIO_BITRATE -> stringResource(R.string.dialog_add_audio_bitrate_title)
            AddCustomDialogType.DPI -> stringResource(R.string.dialog_add_dpi_title)
        }
        val msgText = when (dialogType) {
            AddCustomDialogType.MAX_SIZE -> stringResource(R.string.dialog_add_max_size_msg)
            AddCustomDialogType.FPS -> stringResource(R.string.dialog_add_fps_msg)
            AddCustomDialogType.BITRATE -> stringResource(R.string.dialog_add_bitrate_msg)
            AddCustomDialogType.AUDIO_BITRATE -> stringResource(R.string.dialog_add_audio_bitrate_msg)
            AddCustomDialogType.DPI -> stringResource(R.string.dialog_add_dpi_msg)
        }
        val invalidNumMsg = stringResource(R.string.err_invalid_positive_number)

        AlertDialog(
            onDismissRequest = { activeAddDialog = null },
            title = { Text(titleText) },
            text = {
                Column {
                    Text(msgText, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = dialogInputValue,
                        onValueChange = {
                            dialogInputValue = it
                            dialogErrorMsg = null
                        },
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dialogErrorMsg != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(dialogErrorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val num = dialogInputValue.toIntOrNull()
                        if (num == null || num <= 0) {
                            dialogErrorMsg = invalidNumMsg
                        } else {
                            when (dialogType) {
                                AddCustomDialogType.MAX_SIZE -> {
                                    val newList = (customMaxSizes + num).distinct().sorted()
                                    customMaxSizes = newList
                                    prefs.edit().putStringSet("scrcpy_custom_max_sizes", newList.map { it.toString() }.toSet()).apply()
                                    config = config.copy(maxSize = num)
                                }
                                AddCustomDialogType.FPS -> {
                                    val newList = (customFps + num).distinct().sorted()
                                    customFps = newList
                                    prefs.edit().putStringSet("scrcpy_custom_fps", newList.map { it.toString() }.toSet()).apply()
                                    config = config.copy(maxFps = num)
                                }
                                AddCustomDialogType.BITRATE -> {
                                    val newList = (customBitrates + num).distinct().sorted()
                                    customBitrates = newList
                                    prefs.edit().putStringSet("scrcpy_custom_bitrates", newList.map { it.toString() }.toSet()).apply()
                                    config = config.copy(bitRateMbps = num)
                                }
                                AddCustomDialogType.AUDIO_BITRATE -> {
                                    val newList = (customAudioBitrates + num).distinct().sorted()
                                    customAudioBitrates = newList
                                    prefs.edit().putStringSet("scrcpy_custom_audio_bitrates", newList.map { it.toString() }.toSet()).apply()
                                    config = config.copy(audioBitRateKbps = num)
                                }
                                AddCustomDialogType.DPI -> {
                                    val newList = (customDpis + num).distinct().sorted()
                                    customDpis = newList
                                    prefs.edit().putStringSet("scrcpy_custom_dpis", newList.map { it.toString() }.toSet()).apply()
                                    config = config.copy(newDisplayDpi = num)
                                }
                            }
                            activeAddDialog = null
                        }
                    }
                ) {
                    Text(stringResource(R.string.btn_add))
                }
            },
            dismissButton = {
                TextButton(onClick = { activeAddDialog = null }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}
