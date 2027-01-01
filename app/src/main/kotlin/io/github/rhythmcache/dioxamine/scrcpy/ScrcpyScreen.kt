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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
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
import kotlin.math.roundToInt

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
    val screenOwner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides screenOwner) {
        ScrcpyScreenBody(
            vm = vm,
            scrcpyVm = scrcpyVm,
            onFullScreenChange = onFullScreenChange
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScrcpyScreenBody(
    vm: AdbViewModel,
    scrcpyVm: ScrcpyViewModel,
    onFullScreenChange: (Boolean) -> Unit
) {
    val screenVm: ScrcpyScreenViewModel = viewModel()
    val screenUiState by screenVm.screenState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val toastEvent by screenVm.toastEvent.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val discoveryUiState by screenVm.discoveryState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val context = LocalContext.current
    val activeId = vm.activeDeviceId
    val activeConn = activeId?.let { vm.devices[it] }
    val client = vm.activeClient()
    val isDeviceConnected = activeConn != null && client != null

    val deviceKey = activeConn?.uniqueId ?: activeConn?.id
    val apiLevel = activeConn?.apiLevel ?: 30
    val supportsAudio = apiLevel >= 30
    val supportsCamera = apiLevel >= 31
    val supportsVirtual = apiLevel >= 29

    LaunchedEffect(Unit) {
        screenVm.ensureCustomOptionsLoaded(context.applicationContext)
    }

    LaunchedEffect(isDeviceConnected, deviceKey, supportsCamera, supportsVirtual) {
        screenVm.syncConnectionState(
            isDeviceConnected = isDeviceConnected,
            deviceKey = deviceKey,
            supportsCamera = supportsCamera,
            supportsVirtual = supportsVirtual,
            isMirroring = scrcpyVm.isMirroring,
            activeSessionConfig = scrcpyVm.activeSession?.config,
            appContext = context.applicationContext
        ) { nav, touchpad, keyboard ->
            scrcpyVm.showFloatingNav = nav
            scrcpyVm.showTouchpadOverlay = touchpad
            scrcpyVm.showKeyboard = keyboard
        }
    }

    LaunchedEffect(toastEvent) {
        val event = toastEvent ?: return@LaunchedEffect
        when (event) {
            is ScrcpyScreenToast.Resource -> {
                Toast.makeText(context, context.getString(event.resId), Toast.LENGTH_SHORT).show()
            }
        }
        screenVm.consumeToast(event.id)
    }

    val config = screenUiState.config
    val rememberSettings = screenUiState.rememberSettings
    val allowCustomValues = screenUiState.allowCustomValues
    val customMaxSizes = screenUiState.customMaxSizes
    val customFps = screenUiState.customFps
    val customBitrates = screenUiState.customBitrates
    val customAudioBitrates = screenUiState.customAudioBitrates
    val customDpis = screenUiState.customDpis
    val activeAddDialog = screenUiState.activeAddDialog
    val dialogInputValue = screenUiState.dialogInputValue
    val dialogErrorMsg = if (screenUiState.dialogErrorUseInvalidNum) {
        stringResource(R.string.err_invalid_positive_number)
    } else {
        null
    }

    val isMirroring = scrcpyVm.isMirroring
    val isRecording = scrcpyVm.isRecording
    val isFullScreen = screenUiState.isFullScreen
    val selectedTab = screenUiState.selectedTab

    BackHandler(enabled = isFullScreen) {
        screenVm.setFullScreen(false)
    }

    val canRecord = (config.videoEnabled || config.audioEnabled) &&
            (!config.videoEnabled || config.videoCodec in listOf("h264", "h265")) &&
            (!config.audioEnabled || config.audioCodec == "aac")

    LaunchedEffect(isFullScreen) {
        onFullScreenChange(isFullScreen)
    }

    val torchOn = scrcpyVm.torchOn
    val errorMessage = scrcpyVm.errorMessage

    val videoWidth = scrcpyVm.videoWidth
    val videoHeight = scrcpyVm.videoHeight

    val activeSession = scrcpyVm.activeSession

    val discoveredCameras = discoveryUiState.discoveredCameras
    val cameraDiscoveryState = discoveryUiState.cameraDiscoveryState
    val discoveredApps = discoveryUiState.discoveredApps
    val appDiscoveryState = discoveryUiState.appDiscoveryState

    LaunchedEffect(activeId, client, config.videoSource, supportsCamera, supportsVirtual) {
        screenVm.syncDiscovery(
            activeId = activeId,
            clientToken = client,
            appContext = context.applicationContext,
            videoSource = config.videoSource,
            supportsCamera = supportsCamera,
            supportsVirtual = supportsVirtual
        )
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
        screenVm.setFullScreen(false)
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

        screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, config)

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
                        val playerActions = ScrcpyPlayerActions(
                            onEnsureUhidDevices = { activeSession?.ensureUhidDevices() },
                            onImeValueChange = { newBuffer, sentinel ->
                                activeSession?.let {
                                    VirtualKeyboardHelper.handleImeValueChange(newBuffer, sentinel, it)
                                } ?: TextFieldValue(sentinel, selection = TextRange(sentinel.length))
                            },
                            onSendKeyStroke = { key -> activeSession?.sendKeyStroke(key) },
                            touchpadActions = remember(activeSession) {
                                ScrcpyTouchpadActions(
                                    onEnsureUhidDevices = { activeSession?.ensureUhidDevices() },
                                    onSetMouseButtonState = { mask -> activeSession?.setMouseButtonState(mask) },
                                    onMouseMove = { dx, dy -> activeSession?.sendMouseMove(dx, dy) },
                                    onMouseClick = { btn -> activeSession?.clickMouseButton(btn) },
                                    onMouseScroll = { wheel, pan -> activeSession?.sendMouseScroll(wheel, pan) },
                                    onSendKeyStroke = { key -> activeSession?.sendKeyStroke(key) }
                                )
                            },
                            onToggleFloatingNav = {
                                if (config.videoSource != "camera") {
                                    val next = !scrcpyVm.showFloatingNav
                                    scrcpyVm.showFloatingNav = next
                                    val updated = config.copy(showFloatingNav = next)
                                    screenVm.updateConfig(updated)
                                    screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, updated)
                                }
                            },
                            onToggleTouchpadOverlay = {
                                if (config.videoSource != "camera") {
                                    val next = !scrcpyVm.showTouchpadOverlay
                                    scrcpyVm.showTouchpadOverlay = next
                                    val updated = config.copy(showTouchpad = next)
                                    screenVm.updateConfig(updated)
                                    if (next) activeSession?.ensureUhidDevices()
                                    screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, updated)
                                }
                            },
                            onToggleKeyboard = { next ->
                                if (config.videoSource != "camera") {
                                    scrcpyVm.showKeyboard = next
                                    val updated = config.copy(showKeyboard = next)
                                    screenVm.updateConfig(updated)
                                    if (next) activeSession?.ensureUhidDevices()
                                    screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, updated)
                                }
                            },
                            onToggleRecord = { toggleRecording() },
                            onToggleTorch = {
                                scrcpyVm.torchOn = !torchOn
                                activeSession?.sendCameraSetTorch(scrcpyVm.torchOn)
                            },
                            onToggleFullScreen = { screenVm.setFullScreen(!isFullScreen) },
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
                        ScrcpyVideoPlayer(
                            modifier = Modifier.fillMaxSize(),
                            touchpadResetKey = activeSession,
                            videoWidth = videoWidth,
                            videoHeight = videoHeight,
                            isFullScreen = isFullScreen,
                            showFloatingNav = scrcpyVm.showFloatingNav && config.videoSource != "camera",
                            showTouchpadOverlay = scrcpyVm.showTouchpadOverlay && config.videoSource != "camera",
                            showKeyboard = scrcpyVm.showKeyboard && config.videoSource != "camera",
                            bindVolumeKeys = config.bindVolumeKeys,
                            videoSourceIsCamera = config.videoSource == "camera",
                            torchOn = torchOn,
                            isRecording = isRecording,
                            canRecord = canRecord,
                            actions = playerActions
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
                                onClick = { screenVm.selectTab(ScrcpyTab.CONFIGURATOR, isDeviceConnected) },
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
                                onClick = { screenVm.selectTab(ScrcpyTab.LOGS, isDeviceConnected) },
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
                                onClick = { screenVm.selectTab(ScrcpyTab.RECORDINGS, isDeviceConnected) },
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
                                                    screenVm.refreshCameras(
                                                        activeId = activeId,
                                                        clientToken = client,
                                                        appContext = context.applicationContext,
                                                        supportsCamera = supportsCamera,
                                                        videoSource = config.videoSource
                                                    )
                                                },
                                                onRefreshApps = {
                                                    screenVm.refreshApps(
                                                        activeId = activeId,
                                                        clientToken = client,
                                                        appContext = context.applicationContext,
                                                        supportsVirtual = supportsVirtual,
                                                        videoSource = config.videoSource
                                                    )
                                                },
                                                onConfigChange = screenVm::updateConfig,
                                                onOpenAddDialog = screenVm::openAddDialog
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
                                                onConfigChange = screenVm::updateConfig,
                                                onOpenAddDialog = screenVm::openAddDialog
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
                                                        val updated = config.copy(showFloatingNav = next)
                                                        screenVm.updateConfig(updated)
                                                        screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, updated)
                                                    }
                                                },
                                                onShowTouchpadChange = { next ->
                                                    if (config.videoEnabled && config.videoSource != "camera") {
                                                        scrcpyVm.showTouchpadOverlay = next
                                                        val updated = config.copy(showTouchpad = next)
                                                        screenVm.updateConfig(updated)
                                                        if (next) activeSession?.ensureUhidDevices()
                                                        screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, updated)
                                                    }
                                                },
                                                onShowKeyboardChange = { next ->
                                                    if (config.videoEnabled && config.videoSource != "camera") {
                                                        scrcpyVm.showKeyboard = next
                                                        val updated = config.copy(showKeyboard = next)
                                                        screenVm.updateConfig(updated)
                                                        if (next) activeSession?.ensureUhidDevices()
                                                        screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, updated)
                                                    }
                                                },
                                                onConfigChange = {
                                                    screenVm.updateConfig(it)
                                                    if (it.videoEnabled && it.videoSource != "camera") {
                                                        activeSession?.clipboardSyncEnabled = it.clipboardSync
                                                    }
                                                    screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, it)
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
                                                                screenVm.setRememberSettings(!rememberSettings, deviceKey, context.applicationContext)
                                                            }
                                                    ) {
                                                        Checkbox(
                                                            checked = rememberSettings,
                                                            onCheckedChange = { checked ->
                                                                screenVm.setRememberSettings(checked, deviceKey, context.applicationContext)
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
                                                            screenVm.resetDefaults(deviceKey, context.applicationContext)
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
                                                        screenVm.saveConfigIfRemembered(context.applicationContext, deviceKey, config)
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
        val dialogType = activeAddDialog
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

        AlertDialog(
            onDismissRequest = screenVm::dismissAddDialog,
            title = { Text(titleText) },
            text = {
                Column {
                    Text(msgText, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = dialogInputValue,
                        onValueChange = screenVm::updateDialogInput,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dialogErrorMsg != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(dialogErrorMsg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { screenVm.confirmAddDialog(context.applicationContext) }
                ) {
                    Text(stringResource(R.string.btn_add))
                }
            },
            dismissButton = {
                TextButton(onClick = screenVm::dismissAddDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}
