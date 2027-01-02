package io.github.rhythmcache.dioxamine.scrcpy

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.adb.AdbDeviceMode
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.AdbViewModel
import io.github.rhythmcache.dioxamine.core.DeviceConnection
import kotlinx.coroutines.Dispatchers
import io.github.rhythmcache.dioxamine.scrcpy.config.AudioSettings
import io.github.rhythmcache.dioxamine.scrcpy.config.DisplaySettings
import io.github.rhythmcache.dioxamine.scrcpy.player.ScrcpyAudioOnlyPlayer
import io.github.rhythmcache.dioxamine.scrcpy.logs.ScrcpyLogViewer
import io.github.rhythmcache.dioxamine.scrcpy.recordings.ScrcpyRecordingsViewer
import io.github.rhythmcache.dioxamine.scrcpy.player.ScrcpyTouchpadActions
import io.github.rhythmcache.dioxamine.scrcpy.player.ScrcpyVideoPlayer
import io.github.rhythmcache.dioxamine.scrcpy.config.VideoSettings

internal enum class AddCustomDialogType { MAX_SIZE, FPS, BITRATE, AUDIO_BITRATE, DPI }
internal enum class ControlSide { LEFT, TOP, RIGHT, BOTTOM }
internal enum class DiscoveryState { IDLE, LOADING, SUCCESS, EMPTY, TIMED_OUT, FAILED }

@Composable
fun ScrcpyScreen(
    vm: AdbViewModel,
    scrcpyVm: ScrcpyViewModel = viewModel(),
    onFullScreenChange: (Boolean) -> Unit = {}
) {
    val screenOwner = rememberViewModelStoreOwner()
    val activeId = vm.activeDeviceId
    val activeConn = activeId?.let { vm.devices[it] }
    val client = vm.activeClient()

    CompositionLocalProvider(LocalViewModelStoreOwner provides screenOwner) {
        ScrcpyRoute(
            activeId = activeId,
            activeConn = activeConn,
            client = client,
            scrcpyVm = scrcpyVm,
            onFullScreenChange = onFullScreenChange
        )
    }
}

@Composable
private fun ScrcpyRoute(
    activeId: String?,
    activeConn: DeviceConnection?,
    client: AdbClient?,
    scrcpyVm: ScrcpyViewModel,
    onFullScreenChange: (Boolean) -> Unit
) {
    val screenVm: ScrcpyScreenViewModel = viewModel()
    val screenUiState by screenVm.screenState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val toastEvent by screenVm.toastEvent.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val discoveryUiState by screenVm.discoveryState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val sessionUiState by scrcpyVm.sessionState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val context = LocalContext.current

    val isDeviceConnected = activeConn != null && client != null
    val deviceKey = activeConn?.uniqueId ?: activeConn?.id
    val apiLevel = activeConn?.apiLevel ?: 30
    val supportsAudio = apiLevel >= 30
    val supportsCamera = apiLevel >= 31
    val supportsVirtual = apiLevel >= 29

    LaunchedEffect(Unit) {
        screenVm.ensureCustomOptionsLoaded(context.applicationContext)
    }

    LaunchedEffect(isDeviceConnected, deviceKey, client, supportsCamera, supportsVirtual) {
        if (scrcpyVm.stopIfDeviceMismatch(deviceKey, client)) {
            screenVm.setFullScreen(false)
        }
        val currentSessionState = scrcpyVm.sessionState.value
        screenVm.syncConnectionState(
            isDeviceConnected = isDeviceConnected,
            deviceKey = deviceKey,
            supportsCamera = supportsCamera,
            supportsVirtual = supportsVirtual,
            isMirroring = currentSessionState.isMirroring,
            activeSessionConfig = currentSessionState.activeSessionConfig,
            appContext = context.applicationContext
        ) { nav, touchpad, keyboard ->
            scrcpyVm.applyOverlayFlags(nav, touchpad, keyboard)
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
    val isMirroring = sessionUiState.isMirroring
    val isRecording = sessionUiState.isRecording
    val isFullScreen = screenUiState.isFullScreen

    BackHandler(enabled = isFullScreen) {
        screenVm.setFullScreen(false)
    }

    LaunchedEffect(isFullScreen) {
        onFullScreenChange(isFullScreen)
    }

    DisposableEffect(Unit) {
        onDispose {
            onFullScreenChange(false)
        }
    }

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
        AdbDeviceMode.SIDELOAD -> stringResource(R.string.scrcpy_mode_sideload)
        AdbDeviceMode.RECOVERY -> stringResource(R.string.scrcpy_mode_recovery)
        AdbDeviceMode.RESCUE -> stringResource(R.string.scrcpy_mode_rescue)
        else -> stringResource(R.string.scrcpy_mode_this)
    }

    val canRecord = (config.videoEnabled || config.audioEnabled) &&
        (!config.videoEnabled || config.videoCodec in listOf("h264", "h265")) &&
        (!config.audioEnabled || config.audioCodec == "aac")

    val currentActiveId by rememberUpdatedState(activeId)
    val currentConfig by rememberUpdatedState(config)
    val currentClient by rememberUpdatedState(client)
    val currentApiLevel by rememberUpdatedState(apiLevel)
    val currentDeviceKey by rememberUpdatedState(deviceKey)
    val currentIsFullScreen by rememberUpdatedState(isFullScreen)

    val routeState = ScrcpyRouteUiState(
        screen = screenUiState,
        discovery = discoveryUiState,
        session = sessionUiState,
        isDeviceConnected = isDeviceConnected,
        deviceKey = deviceKey,
        targetLabel = activeConn?.label,
        targetAndroidVersion = activeConn?.androidVersion,
        isModeSupported = isModeSupported,
        unsupportedModeName = unsupportedModeName,
        apiLevel = apiLevel,
        supportsAudio = supportsAudio,
        supportsCamera = supportsCamera,
        supportsVirtual = supportsVirtual
    )

    val configuratorActions = remember(screenVm, scrcpyVm, context) {
        ScrcpyConfiguratorActions(
            onDismissError = scrcpyVm::dismissError,
            onSelectTab = { tab -> screenVm.selectTab(tab, currentClient != null) },
            onRefreshCameras = {
                val cfg = currentConfig
                screenVm.refreshCameras(
                    activeId = currentActiveId,
                    clientToken = currentClient,
                    appContext = context.applicationContext,
                    supportsCamera = currentApiLevel >= 31,
                    videoSource = cfg.videoSource
                )
            },
            onRefreshApps = {
                val cfg = currentConfig
                screenVm.refreshApps(
                    activeId = currentActiveId,
                    clientToken = currentClient,
                    appContext = context.applicationContext,
                    supportsVirtual = currentApiLevel >= 29,
                    videoSource = cfg.videoSource
                )
            },
            onConfigChange = screenVm::updateConfig,
            onDisplayConfigChange = { updated ->
                screenVm.updateConfig(updated)
                if (updated.videoEnabled && updated.videoSource != "camera") {
                    scrcpyVm.syncClipboardEnabled(updated.clipboardSync)
                }
                screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, updated)
            },
            onOpenAddDialog = screenVm::openAddDialog,
            onDialogInputChange = screenVm::updateDialogInput,
            onConfirmAddDialog = { screenVm.confirmAddDialog(context.applicationContext) },
            onDismissAddDialog = screenVm::dismissAddDialog,
            onShowFloatingNavChange = { next ->
                val cfg = currentConfig
                if (cfg.videoEnabled && cfg.videoSource != "camera") {
                    scrcpyVm.setShowFloatingNav(next)
                    val updated = cfg.copy(showFloatingNav = next)
                    screenVm.updateConfig(updated)
                    screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, updated)
                }
            },
            onShowTouchpadChange = { next ->
                val cfg = currentConfig
                if (cfg.videoEnabled && cfg.videoSource != "camera") {
                    scrcpyVm.setShowTouchpadOverlay(next)
                    val updated = cfg.copy(showTouchpad = next)
                    screenVm.updateConfig(updated)
                    screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, updated)
                }
            },
            onShowKeyboardChange = { next ->
                val cfg = currentConfig
                if (cfg.videoEnabled && cfg.videoSource != "camera") {
                    scrcpyVm.setShowKeyboard(next)
                    val updated = cfg.copy(showKeyboard = next)
                    screenVm.updateConfig(updated)
                    screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, updated)
                }
            },
            onSetRememberSettings = { enabled ->
                screenVm.setRememberSettings(enabled, currentDeviceKey, context.applicationContext)
            },
            onResetDefaults = {
                screenVm.resetDefaults(currentDeviceKey, context.applicationContext)
            },
            onStartOrStopMirroring = {
                val cfg = currentConfig
                if (scrcpyVm.sessionState.value.isMirroring) {
                    scrcpyVm.stopMirroring()
                    screenVm.setFullScreen(false)
                } else {
                    scrcpyVm.onStartStopClicked(
                        appContext = context.applicationContext,
                        clientToken = currentClient,
                        config = cfg,
                        apiLevel = currentApiLevel,
                        deviceKey = currentDeviceKey,
                        onValidConfig = { validCfg ->
                            screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, validCfg)
                        }
                    )
                }
            }
        )
    }

    val touchpadActions = remember(scrcpyVm) {
        ScrcpyTouchpadActions(
            onEnsureUhidDevices = scrcpyVm::ensureUhidDevices,
            onSetMouseButtonState = scrcpyVm::setMouseButtonState,
            onMouseMove = scrcpyVm::sendMouseMove,
            onMouseClick = scrcpyVm::clickMouseButton,
            onMouseScroll = scrcpyVm::sendMouseScroll,
            onSendKeyStroke = scrcpyVm::sendKeyStroke
        )
    }

    val canPaste = config.controlEnabled && config.videoSource != "camera"
    val playerActions = remember(scrcpyVm, screenVm, context, touchpadActions, canPaste) {
        ScrcpyPlayerActions(
            onEnsureUhidDevices = scrcpyVm::ensureUhidDevices,
            onImeValueChange = scrcpyVm::handleImeValueChange,
            onSendKeyStroke = scrcpyVm::sendKeyStroke,
            touchpadActions = touchpadActions,
            onToggleFloatingNav = {
                val cfg = currentConfig
                if (cfg.videoSource != "camera") {
                    val next = !scrcpyVm.sessionState.value.showFloatingNav
                    scrcpyVm.setShowFloatingNav(next)
                    val updated = cfg.copy(showFloatingNav = next)
                    screenVm.updateConfig(updated)
                    screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, updated)
                }
            },
            onToggleTouchpadOverlay = {
                val cfg = currentConfig
                if (cfg.videoSource != "camera") {
                    val next = !scrcpyVm.sessionState.value.showTouchpadOverlay
                    scrcpyVm.setShowTouchpadOverlay(next)
                    val updated = cfg.copy(showTouchpad = next)
                    screenVm.updateConfig(updated)
                    screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, updated)
                }
            },
            onToggleKeyboard = { next ->
                val cfg = currentConfig
                if (cfg.videoSource != "camera") {
                    scrcpyVm.setShowKeyboard(next)
                    val updated = cfg.copy(showKeyboard = next)
                    screenVm.updateConfig(updated)
                    screenVm.saveConfigIfRemembered(context.applicationContext, currentDeviceKey, updated)
                }
            },
            onToggleRecord = scrcpyVm::toggleRecording,
            onToggleTorch = scrcpyVm::toggleTorch,
            onToggleFullScreen = { screenVm.setFullScreen(!currentIsFullScreen) },
            onRotateDevice = scrcpyVm::sendRotateDevice,
            onPasteClipboard = if (canPaste) {
                {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = cm?.primaryClip
                    if (clip != null && clip.itemCount > 0) {
                        val text = clip.getItemAt(0)?.text?.toString()
                        if (!text.isNullOrEmpty()) {
                            scrcpyVm.pasteClipboard(text)
                        }
                    }
                }
            } else null,
            onStop = {
                scrcpyVm.stopMirroring()
                screenVm.setFullScreen(false)
            },
            onNavBack = scrcpyVm::sendNavBack,
            onNavHome = scrcpyVm::sendNavHome,
            onNavRecents = scrcpyVm::sendNavRecents,
            onKeyEvent = scrcpyVm::sendKeycode,
            onTouchEvent = { action, pointerId, x, y, vw, vh ->
                if (currentConfig.videoSource != "camera") {
                    scrcpyVm.sendTouchEvent(action, pointerId, x, y, vw, vh)
                }
            },
            onSurfaceCreated = { holder ->
                scrcpyVm.onSurfaceCreated(
                    holder = holder,
                    appContext = context.applicationContext,
                    clientToken = currentClient,
                    config = currentConfig,
                    apiLevel = currentApiLevel,
                    deviceKey = currentDeviceKey
                )
            },
            onSurfaceDestroyed = scrcpyVm::onSurfaceDestroyed,
            onSaveScreenshot = { bitmap -> scrcpyVm.saveScreenshot(context.applicationContext, bitmap) },
        )
    }

    ScrcpyScreenContent(
        state = routeState,
        actions = configuratorActions,
        playerSlot = {
            if (config.videoEnabled) {
                ScrcpyVideoPlayer(
                    modifier = Modifier.fillMaxSize(),
                    touchpadResetKey = scrcpyVm.activeSession,
                    videoWidth = sessionUiState.videoWidth,
                    videoHeight = sessionUiState.videoHeight,
                    isFullScreen = isFullScreen,
                    showFloatingNav = sessionUiState.showFloatingNav && config.videoSource != "camera",
                    showTouchpadOverlay = sessionUiState.showTouchpadOverlay && config.videoSource != "camera",
                    showKeyboard = sessionUiState.showKeyboard && config.videoSource != "camera",
                    bindVolumeKeys = config.bindVolumeKeys,
                    videoSourceIsCamera = config.videoSource == "camera",
                    torchOn = sessionUiState.torchOn,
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
                    onToggleRecord = scrcpyVm::toggleRecording,
                    onStop = {
                        scrcpyVm.stopMirroring()
                        screenVm.setFullScreen(false)
                    }
                )
            }
        },
        logsSlot = {
            ScrcpyLogViewer(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                activeConn = activeConn,
                config = config
            )
        },
        recordingsSlot = {
            ScrcpyRecordingsViewer(
                modifier = Modifier.fillMaxSize(),
                isRecording = isRecording
            )
        }
    )
}

@Composable
internal fun ScrcpyScreenContent(
    state: ScrcpyRouteUiState,
    actions: ScrcpyConfiguratorActions,
    playerSlot: @Composable () -> Unit,
    logsSlot: @Composable () -> Unit,
    recordingsSlot: @Composable () -> Unit
) {
    val screenState = state.screen
    val sessionState = state.session
    val discoveryState = state.discovery
    val config = screenState.config
    val isFullScreen = screenState.isFullScreen
    val isMirroring = sessionState.isMirroring
    val errorMessage = sessionState.errorMessage ?: if (sessionState.validationErrors.isNotEmpty()) {
        stringResource(R.string.scrcpy_invalid_config_prefix) +
            sessionState.validationErrors.joinToString("\n") { "\u2022 $it" }
    } else {
        null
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
                    playerSlot()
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
                        TextButton(onClick = actions.onDismissError) {
                            Text(stringResource(R.string.btn_dismiss), color = MaterialTheme.colorScheme.error)
                        }
                    }
                } else if (!state.isDeviceConnected) {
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
                } else if (!state.isModeSupported) {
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
                            stringResource(R.string.scrcpy_mode_not_supported, state.unsupportedModeName),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.scrcpy_mode_not_supported_desc, state.unsupportedModeName),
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
                        Text(
                            stringResource(R.string.scrcpy_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        Text(
                            if (state.targetLabel != null && state.targetAndroidVersion != null) {
                                stringResource(R.string.scrcpy_target_version, state.targetLabel, state.targetAndroidVersion)
                            } else if (state.targetLabel != null) {
                                stringResource(R.string.scrcpy_target, state.targetLabel)
                            } else {
                                stringResource(R.string.no_devices_connected)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        Spacer(Modifier.height(8.dp))

                        val disabledTabColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

                        PrimaryTabRow(selectedTabIndex = screenState.selectedTab.ordinal) {
                            Tab(
                                selected = screenState.selectedTab == ScrcpyTab.CONFIGURATOR,
                                onClick = { actions.onSelectTab(ScrcpyTab.CONFIGURATOR) },
                                enabled = state.isDeviceConnected,
                                unselectedContentColor = if (state.isDeviceConnected) MaterialTheme.colorScheme.onSurfaceVariant else disabledTabColor,
                                text = {
                                    Text(
                                        text = stringResource(R.string.scrcpy_tab_configurator),
                                        color = if (state.isDeviceConnected) Color.Unspecified else disabledTabColor,
                                    )
                                },
                            )
                            Tab(
                                selected = screenState.selectedTab == ScrcpyTab.LOGS,
                                onClick = { actions.onSelectTab(ScrcpyTab.LOGS) },
                                enabled = state.isDeviceConnected,
                                unselectedContentColor = if (state.isDeviceConnected) MaterialTheme.colorScheme.onSurfaceVariant else disabledTabColor,
                                text = {
                                    Text(
                                        text = stringResource(R.string.scrcpy_tab_logs),
                                        color = if (state.isDeviceConnected) Color.Unspecified else disabledTabColor,
                                    )
                                },
                            )
                            Tab(
                                selected = screenState.selectedTab == ScrcpyTab.RECORDINGS,
                                onClick = { actions.onSelectTab(ScrcpyTab.RECORDINGS) },
                                text = { Text(stringResource(R.string.scrcpy_tab_recordings)) },
                            )
                        }

                        when (screenState.selectedTab) {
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
                                                supportsAudio = state.supportsAudio,
                                                supportsCamera = state.supportsCamera,
                                                supportsVirtual = state.supportsVirtual,
                                                apiLevel = state.apiLevel,
                                                allowCustomValues = screenState.allowCustomValues,
                                                customMaxSizes = screenState.customMaxSizes,
                                                customFps = screenState.customFps,
                                                customBitrates = screenState.customBitrates,
                                                customDpis = screenState.customDpis,
                                                discoveredCameras = discoveryState.discoveredCameras,
                                                cameraDiscoveryState = discoveryState.cameraDiscoveryState,
                                                discoveredApps = discoveryState.discoveredApps,
                                                appDiscoveryState = discoveryState.appDiscoveryState,
                                                onRefreshCameras = actions.onRefreshCameras,
                                                onRefreshApps = actions.onRefreshApps,
                                                onConfigChange = actions.onConfigChange,
                                                onOpenAddDialog = actions.onOpenAddDialog
                                            )

                                            Spacer(Modifier.height(12.dp))
                                            HorizontalDivider()
                                            Spacer(Modifier.height(12.dp))

                                            AudioSettings(
                                                config = config,
                                                isMirroring = isMirroring,
                                                supportsAudio = state.supportsAudio,
                                                apiLevel = state.apiLevel,
                                                allowCustomValues = screenState.allowCustomValues,
                                                customAudioBitrates = screenState.customAudioBitrates,
                                                onConfigChange = actions.onConfigChange,
                                                onOpenAddDialog = actions.onOpenAddDialog
                                            )

                                            Spacer(Modifier.height(12.dp))
                                            HorizontalDivider()
                                            Spacer(Modifier.height(12.dp))

                                            DisplaySettings(
                                                config = config,
                                                isMirroring = isMirroring,
                                                showFloatingNav = sessionState.showFloatingNav,
                                                showTouchpadOverlay = sessionState.showTouchpadOverlay,
                                                showKeyboard = sessionState.showKeyboard,
                                                onShowFloatingNavChange = actions.onShowFloatingNavChange,
                                                onShowTouchpadChange = actions.onShowTouchpadChange,
                                                onShowKeyboardChange = actions.onShowKeyboardChange,
                                                onConfigChange = actions.onDisplayConfigChange
                                            )

                                            Spacer(Modifier.height(16.dp))

                                            if (state.isDeviceConnected && state.deviceKey != null) {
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
                                                                actions.onSetRememberSettings(!screenState.rememberSettings)
                                                            }
                                                    ) {
                                                        Checkbox(
                                                            checked = screenState.rememberSettings,
                                                            onCheckedChange = actions.onSetRememberSettings,
                                                            enabled = !isMirroring
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(
                                                            text = stringResource(R.string.scrcpy_remember_settings),
                                                            style = MaterialTheme.typography.bodyMedium
                                                        )
                                                    }

                                                    TextButton(
                                                        onClick = actions.onResetDefaults,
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
                                                onClick = actions.onStartOrStopMirroring,
                                                enabled = state.isDeviceConnected && state.isModeSupported,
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
                            ScrcpyTab.LOGS -> logsSlot()
                            ScrcpyTab.RECORDINGS -> recordingsSlot()
                        }
                    }
                }
            }
        }
    }

    val dialogType = screenState.activeAddDialog
    if (dialogType != null) {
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
        val dialogErrorMsg = if (screenState.dialogErrorUseInvalidNum) {
            stringResource(R.string.err_invalid_positive_number)
        } else {
            null
        }

        AlertDialog(
            onDismissRequest = actions.onDismissAddDialog,
            title = { Text(titleText) },
            text = {
                Column {
                    Text(msgText, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = screenState.dialogInputValue,
                        onValueChange = actions.onDialogInputChange,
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
                TextButton(onClick = actions.onConfirmAddDialog) {
                    Text(stringResource(R.string.btn_add))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissAddDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}
