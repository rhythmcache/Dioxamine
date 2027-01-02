package io.github.rhythmcache.dioxamine.scrcpy

import android.content.Context
import android.graphics.Bitmap
import android.view.Surface
import android.view.SurfaceHolder
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.adb.builtin.touchpad.VirtualKeyboardHelper
import io.github.rhythmcache.dioxamine.core.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyConfig
import io.github.rhythmcache.dioxamine.scrcpy.recordings.RecordingsManager
import io.github.rhythmcache.dioxamine.scrcpy.session.ScrcpySession

@Immutable
data class ScrcpySessionUiState(
    val isMirroring: Boolean = false,
    val isRecording: Boolean = false,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val errorMessage: String? = null,
    val validationErrors: List<String> = emptyList(),
    val torchOn: Boolean = false,
    val showFloatingNav: Boolean = false,
    val showTouchpadOverlay: Boolean = false,
    val showKeyboard: Boolean = false,
    val activeSessionConfig: ScrcpyConfig? = null
)

internal interface ScrcpySessionHandle {
    var clipboardSyncEnabled: Boolean
    fun start(holder: SurfaceHolder? = null)
    fun stop(): Job
    fun attachSurface(surface: Surface)
    fun detachSurface()
    fun startRecording()
    fun stopRecording()
    fun ensureUhidDevices()
    fun sendCameraSetTorch(on: Boolean)
    fun sendRotateDevice()
    fun sendSetClipboard(text: String, paste: Boolean = false)
    fun sendNavBack()
    fun sendNavHome()
    fun sendNavRecents()
    fun sendKeycode(action: Int, keycode: Int)
    fun sendTouchEvent(action: Int, pointerId: Long, x: Float, y: Float, vw: Int, vh: Int)
    fun sendMouseMove(dx: Int, dy: Int)
    fun setMouseButtonState(buttons: Int)
    fun clickMouseButton(buttonMask: Int)
    fun sendMouseScroll(wheel: Int, hPan: Int = 0)
    fun sendKeyStroke(hidKeyCode: Int)
    fun handleImeValueChange(newBuffer: TextFieldValue, sentinel: String): TextFieldValue
}

private class RealScrcpySessionHandle(
    private val delegate: ScrcpySession
) : ScrcpySessionHandle {
    override var clipboardSyncEnabled: Boolean
        get() = delegate.clipboardSyncEnabled
        set(value) {
            delegate.clipboardSyncEnabled = value
        }

    override fun start(holder: SurfaceHolder?) = delegate.start(holder)
    override fun stop(): Job = delegate.stop()
    override fun attachSurface(surface: Surface) = delegate.attachSurface(surface)
    override fun detachSurface() = delegate.detachSurface()
    override fun startRecording() = delegate.startRecording()
    override fun stopRecording() = delegate.stopRecording()
    override fun ensureUhidDevices() = delegate.ensureUhidDevices()
    override fun sendCameraSetTorch(on: Boolean) = delegate.sendCameraSetTorch(on)
    override fun sendRotateDevice() = delegate.sendRotateDevice()
    override fun sendSetClipboard(text: String, paste: Boolean) = delegate.sendSetClipboard(text, paste)
    override fun sendNavBack() = delegate.sendNavBack()
    override fun sendNavHome() = delegate.sendNavHome()
    override fun sendNavRecents() = delegate.sendNavRecents()
    override fun sendKeycode(action: Int, keycode: Int) = delegate.sendKeycode(action, keycode)
    override fun sendTouchEvent(action: Int, pointerId: Long, x: Float, y: Float, vw: Int, vh: Int) =
        delegate.sendTouchEvent(action, pointerId, x, y, vw, vh)
    override fun sendMouseMove(dx: Int, dy: Int) = delegate.sendMouseMove(dx, dy)
    override fun setMouseButtonState(buttons: Int) = delegate.setMouseButtonState(buttons)
    override fun clickMouseButton(buttonMask: Int) = delegate.clickMouseButton(buttonMask)
    override fun sendMouseScroll(wheel: Int, hPan: Int) = delegate.sendMouseScroll(wheel, hPan)
    override fun sendKeyStroke(hidKeyCode: Int) = delegate.sendKeyStroke(hidKeyCode)
    override fun handleImeValueChange(newBuffer: TextFieldValue, sentinel: String): TextFieldValue =
        VirtualKeyboardHelper.handleImeValueChange(newBuffer, sentinel, delegate)
}

internal fun interface ScrcpySessionFactory {
    fun create(
        appContext: Context?,
        clientToken: Any,
        config: ScrcpyConfig,
        onDimensions: (Int, Int) -> Unit,
        onError: (String) -> Unit,
        onRecordingStateChanged: (Boolean) -> Unit,
        awaitPreviousTeardown: suspend () -> Unit
    ): ScrcpySessionHandle
}

private val DefaultScrcpySessionFactory = ScrcpySessionFactory { appContext, clientToken, config, onDimensions, onError, onRecordingStateChanged, awaitPreviousTeardown ->
    val context = requireNotNull(appContext) { "Application context is required to start ScrcpySession" }
    val session = ScrcpySession(
        context = context.applicationContext,
        client = clientToken as AdbClient,
        config = config,
        onDimensions = onDimensions,
        onError = onError,
        onRecordingStateChanged = onRecordingStateChanged,
        awaitPreviousTeardown = awaitPreviousTeardown
    )
    RealScrcpySessionHandle(session)
}

sealed interface ScrcpyToast {
    data object ScreenshotSaved : ScrcpyToast
    data object ScreenshotFailed : ScrcpyToast
}

internal fun interface ScrcpyScreenshotBridge {
    fun save(appContext: Context?, bitmap: Bitmap): Boolean
}

private val DefaultScrcpyScreenshotBridge = ScrcpyScreenshotBridge { appContext, bitmap ->
    val context = requireNotNull(appContext) { "Application context is required to save screenshot" }
    RecordingsManager.saveScreenshot(context, bitmap) != null
}

class ScrcpyViewModel internal constructor(
    private val sessionFactory: ScrcpySessionFactory = DefaultScrcpySessionFactory,
    private val screenshotBridge: ScrcpyScreenshotBridge = DefaultScrcpyScreenshotBridge,
    private val scopeOverride: CoroutineScope? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    constructor() : this(
        sessionFactory = DefaultScrcpySessionFactory,
        screenshotBridge = DefaultScrcpyScreenshotBridge,
        scopeOverride = null,
        ioDispatcher = Dispatchers.IO,
    )

    internal constructor(sessionFactory: ScrcpySessionFactory) : this(
        sessionFactory = sessionFactory,
        screenshotBridge = DefaultScrcpyScreenshotBridge,
        scopeOverride = null,
        ioDispatcher = Dispatchers.IO,
    )

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private val _toastEvents = Channel<ScrcpyToast>(Channel.BUFFERED)
    val toastEvents = _toastEvents.receiveAsFlow()

    private val _sessionState = MutableStateFlow(ScrcpySessionUiState())
    val sessionState: StateFlow<ScrcpySessionUiState> = _sessionState.asStateFlow()

    internal var activeSession: ScrcpySessionHandle? = null
        private set

    private var activeSessionDeviceKey: String? = null
    private var activeSessionClientToken: Any? = null

    @Volatile private var previousTeardownJob: Job? = null

    internal fun onStartStopClicked(
        appContext: Context?,
        clientToken: Any?,
        config: ScrcpyConfig,
        apiLevel: Int,
        deviceKey: String? = null,
        onValidConfig: (ScrcpyConfig) -> Unit = {}
    ) {
        dismissError()
        if (_sessionState.value.isMirroring) {
            stopMirroring()
        } else {
            val validationErrors = config.validate(apiLevel)
            if (validationErrors.isNotEmpty()) {
                _sessionState.update {
                    it.copy(
                        validationErrors = validationErrors,
                        errorMessage = null,
                        isMirroring = false
                    )
                }
                return
            }
            onValidConfig(config)
            activeSessionDeviceKey = deviceKey
            activeSessionClientToken = clientToken
            if (config.videoEnabled) {
                _sessionState.update { it.copy(isMirroring = true) }
            } else {
                _sessionState.update { it.copy(isMirroring = true) }
                startMirroring(null, appContext, clientToken, config, apiLevel, deviceKey)
            }
        }
    }

    internal fun onSurfaceCreated(
        holder: SurfaceHolder,
        appContext: Context?,
        clientToken: Any?,
        config: ScrcpyConfig,
        apiLevel: Int,
        deviceKey: String? = activeSessionDeviceKey
    ) {
        if (!_sessionState.value.isMirroring) return
        val existingSession = activeSession
        if (existingSession != null) {
            existingSession.attachSurface(holder.surface)
        } else {
            startMirroring(holder, appContext, clientToken, config, apiLevel, deviceKey)
        }
    }

    internal fun onSurfaceDestroyed() {
        activeSession?.detachSurface()
    }

    internal fun startMirroring(
        holder: SurfaceHolder?,
        appContext: Context?,
        clientToken: Any?,
        config: ScrcpyConfig,
        apiLevel: Int,
        deviceKey: String? = activeSessionDeviceKey
    ) {
        val activeClient = clientToken ?: return
        val validationErrors = config.validate(apiLevel)
        if (validationErrors.isNotEmpty()) {
            _sessionState.update {
                it.copy(
                    validationErrors = validationErrors,
                    errorMessage = null,
                    isMirroring = false
                )
            }
            return
        }

        val isDisplayMode = config.videoEnabled && config.videoSource != "camera"
        activeSession?.stop()?.let { previousTeardownJob = it }
        activeSession = null
        val session = sessionFactory.create(
            appContext = appContext,
            clientToken = activeClient,
            config = config,
            onDimensions = { w, h ->
                _sessionState.update { it.copy(videoWidth = w, videoHeight = h) }
            },
            onError = { msg ->
                if (_sessionState.value.isMirroring) {
                    _sessionState.update { it.copy(errorMessage = msg, validationErrors = emptyList()) }
                    stopMirroring()
                }
            },
            onRecordingStateChanged = { recording ->
                _sessionState.update { it.copy(isRecording = recording) }
            },
            awaitPreviousTeardown = {
                awaitPreviousTeardown()
            }
        )
        activeSession = session
        activeSessionDeviceKey = deviceKey
        activeSessionClientToken = activeClient
        _sessionState.update {
            it.copy(
                isMirroring = true,
                errorMessage = null,
                validationErrors = emptyList(),
                showFloatingNav = if (isDisplayMode) config.showFloatingNav else false,
                showTouchpadOverlay = if (isDisplayMode) config.showTouchpad else false,
                showKeyboard = if (isDisplayMode) config.showKeyboard else false,
                activeSessionConfig = config
            )
        }
        session.start(holder)
    }

    fun stopIfDeviceMismatch(deviceKey: String?, clientToken: Any?): Boolean {
        if (!_sessionState.value.isMirroring) return false
        val keyMismatch = activeSessionDeviceKey != null && activeSessionDeviceKey != deviceKey
        val clientMismatch = activeSessionClientToken != null && activeSessionClientToken !== clientToken
        if (keyMismatch || clientMismatch || deviceKey == null || clientToken == null) {
            stopMirroring()
            return true
        }
        return false
    }

    fun stopMirroring() {
        activeSession?.stop()?.let { previousTeardownJob = it }
        activeSession = null
        activeSessionDeviceKey = null
        activeSessionClientToken = null
        _sessionState.update {
            it.copy(
                isMirroring = false,
                isRecording = false,
                videoWidth = null,
                videoHeight = null,
                torchOn = false,
                showKeyboard = false,
                activeSessionConfig = null
            )
        }
    }

    fun toggleRecording() {
        val session = activeSession ?: return
        if (_sessionState.value.isRecording) {
            session.stopRecording()
        } else {
            session.startRecording()
        }
    }

    fun toggleTorch() {
        val next = !_sessionState.value.torchOn
        _sessionState.update { it.copy(torchOn = next) }
        activeSession?.sendCameraSetTorch(next)
    }

    fun applyOverlayFlags(showFloatingNav: Boolean, showTouchpad: Boolean, showKeyboard: Boolean) {
        _sessionState.update {
            it.copy(
                showFloatingNav = showFloatingNav,
                showTouchpadOverlay = showTouchpad,
                showKeyboard = showKeyboard
            )
        }
    }

    fun setShowFloatingNav(show: Boolean) {
        _sessionState.update { it.copy(showFloatingNav = show) }
    }

    fun setShowTouchpadOverlay(show: Boolean) {
        _sessionState.update { it.copy(showTouchpadOverlay = show) }
        if (show) activeSession?.ensureUhidDevices()
    }

    fun setShowKeyboard(show: Boolean) {
        _sessionState.update { it.copy(showKeyboard = show) }
        if (show) activeSession?.ensureUhidDevices()
    }

    fun syncClipboardEnabled(enabled: Boolean) {
        activeSession?.clipboardSyncEnabled = enabled
    }

    fun dismissError() {
        _sessionState.update { it.copy(errorMessage = null, validationErrors = emptyList()) }
    }

    fun ensureUhidDevices() {
        activeSession?.ensureUhidDevices()
    }

    fun handleImeValueChange(newBuffer: TextFieldValue, sentinel: String): TextFieldValue =
        activeSession?.handleImeValueChange(newBuffer, sentinel)
            ?: TextFieldValue(sentinel, selection = TextRange(sentinel.length))

    fun sendKeyStroke(hidKeyCode: Int) {
        activeSession?.sendKeyStroke(hidKeyCode)
    }

    fun setMouseButtonState(buttons: Int) {
        activeSession?.setMouseButtonState(buttons)
    }

    fun sendMouseMove(dx: Int, dy: Int) {
        activeSession?.sendMouseMove(dx, dy)
    }

    fun clickMouseButton(buttonMask: Int) {
        activeSession?.clickMouseButton(buttonMask)
    }

    fun sendMouseScroll(wheel: Int, hPan: Int) {
        activeSession?.sendMouseScroll(wheel, hPan)
    }

    fun sendRotateDevice() {
        activeSession?.sendRotateDevice()
    }

    fun pasteClipboard(text: String) {
        if (text.isNotEmpty()) {
            activeSession?.sendSetClipboard(text, paste = true)
        }
    }

    fun sendNavBack() {
        activeSession?.sendNavBack()
    }

    fun sendNavHome() {
        activeSession?.sendNavHome()
    }

    fun sendNavRecents() {
        activeSession?.sendNavRecents()
    }

    fun sendKeycode(action: Int, keyCode: Int) {
        activeSession?.sendKeycode(action, keyCode)
    }

    fun sendTouchEvent(action: Int, pointerId: Long, x: Float, y: Float, vw: Int, vh: Int) {
        activeSession?.sendTouchEvent(action, pointerId, x, y, vw, vh)
    }

    fun saveScreenshot(appContext: Context?, bitmap: Bitmap) {
        saveScreenshotInternal(
            save = { screenshotBridge.save(appContext, bitmap) },
            recycle = { bitmap.recycle() },
        )
    }

    internal fun saveScreenshotInternal(
        save: () -> Boolean,
        recycle: () -> Unit,
    ) {
        vmScope.launch(ioDispatcher) {
            try {
                val saved = try {
                    save()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    runCatching {
                        AppLogger.e("SCRCPY_CLIENT", "Failed to save screenshot: ${e.message}", e)
                    }
                    false
                }
                _toastEvents.trySend(if (saved) ScrcpyToast.ScreenshotSaved else ScrcpyToast.ScreenshotFailed)
            } finally {
                recycle()
            }
        }
    }

    suspend fun awaitPreviousTeardown() {
        val job = previousTeardownJob ?: return
        job.join()
        if (previousTeardownJob === job) {
            previousTeardownJob = null
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopMirroring()
    }
}
