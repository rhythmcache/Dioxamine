package io.github.rhythmcache.dioxamine.adb.builtin.misc

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.ShellResult
import io.github.rhythmcache.dioxamine.core.executeShellResult
import io.github.rhythmcache.dioxamine.core.shellQuote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

interface MiscDeviceClient {
    suspend fun executeShellResult(command: String, supportsShellV2: Boolean): ShellResult
}

class AdbMiscDeviceClient(val client: AdbClient) : MiscDeviceClient {
    override suspend fun executeShellResult(command: String, supportsShellV2: Boolean): ShellResult {
        return client.executeShellResult(command, supportsShellV2)
    }

    override fun equals(other: Any?): Boolean = other is AdbMiscDeviceClient && other.client === client
    override fun hashCode(): Int = System.identityHashCode(client)
}

class MiscViewModel(
    private val appContext: Context? = null,
    initialClient: MiscDeviceClient? = null,
    initialSupportsShellV2: Boolean = true,
    private val scopeOverride: CoroutineScope? = null,
) : ViewModel() {

    private val vmScope: CoroutineScope
        get() = scopeOverride ?: viewModelScope

    private var activeClient: MiscDeviceClient? = initialClient
    private var supportsShellV2: Boolean = initialSupportsShellV2

    private val actionJobs = HashMap<String, Job>()
    private var dialogInfoJob: Job? = null

    private val _uiState = MutableStateFlow(MiscUiState())
    val uiState: StateFlow<MiscUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<MiscUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<MiscUiEvent> = _events.asSharedFlow()

    fun updateConnection(client: MiscDeviceClient?, supportsShellV2: Boolean) {
        val clientChanged = activeClient != client
        activeClient = client
        this.supportsShellV2 = supportsShellV2
        if (clientChanged) {
            cancelAllJobs()
            _uiState.update {
                it.copy(
                    runningActions = emptySet(),
                    activeDialog = MiscDialogType.NONE,
                    pendingClearPackage = null,
                )
            }
        }
    }

    fun dismissOutput(id: String) {
        _uiState.update { it.copy(outputs = it.outputs - id) }
    }

    fun openDialog(type: MiscDialogType) {
        when (type) {
            MiscDialogType.DENSITY -> {
                _uiState.update { it.copy(currentDensityInfo = "", activeDialog = type) }
                fetchDialogInfo("wm density") { info ->
                    _uiState.update { it.copy(currentDensityInfo = info) }
                }
            }
            MiscDialogType.RESOLUTION -> {
                _uiState.update { it.copy(currentResInfo = "", activeDialog = type) }
                fetchDialogInfo("wm size") { info ->
                    _uiState.update { it.copy(currentResInfo = info) }
                }
            }
            else -> _uiState.update { it.copy(activeDialog = type) }
        }
    }

    fun dismissDialog() {
        dialogInfoJob?.cancel()
        dialogInfoJob = null
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
    }

    fun dismissClearPackage() {
        _uiState.update { it.copy(pendingClearPackage = null) }
    }

    fun killForegroundApp() {
        val client = activeClient
        if (client == null) {
            _events.tryEmit(MiscUiEvent.ShowToast(R.string.adb_misc_not_connected))
            return
        }
        val useShellV2 = supportsShellV2
        setRunning("kill_app", true)
        launchAction("kill_app") {
            val pkg = detectForegroundPackage(client, useShellV2)
            currentCoroutineContext().ensureActive()
            if (pkg != null) {
                runActionSuspend("kill_app", client, useShellV2, "am force-stop $pkg") {
                    "Force stopped package: $pkg"
                }
            } else {
                setRunning("kill_app", false)
                setOutput("kill_app", TileOutput(appContext?.getString(R.string.adb_misc_no_foreground_app) ?: "No foreground app detected", isError = true))
            }
        }
    }

    fun requestClearForegroundApp() {
        val client = activeClient
        if (client == null) {
            _events.tryEmit(MiscUiEvent.ShowToast(R.string.adb_misc_not_connected))
            return
        }
        val useShellV2 = supportsShellV2
        setRunning("clear_app", true)
        launchAction("clear_app") {
            val pkg = detectForegroundPackage(client, useShellV2)
            currentCoroutineContext().ensureActive()
            setRunning("clear_app", false)
            if (pkg != null) {
                _uiState.update { it.copy(pendingClearPackage = pkg) }
            } else {
                setOutput("clear_app", TileOutput(appContext?.getString(R.string.adb_misc_no_foreground_app) ?: "No foreground app detected", isError = true))
            }
        }
    }

    fun confirmClearPackage() {
        val targetPkg = _uiState.value.pendingClearPackage ?: return
        _uiState.update { it.copy(pendingClearPackage = null) }
        executeAction("clear_app", "pm clear $targetPkg") {
            "Cleared all data for package: $targetPkg\n$it"
        }
    }

    fun toggleAutoRotate() {
        toggleSetting(
            id = "auto_rotate",
            table = "system",
            key = "accelerometer_rotation",
            label = appContext?.getString(R.string.adb_misc_auto_rotate_title) ?: "Auto-rotate",
        )
    }

    fun toggleShowTouches() {
        toggleSetting(
            id = "show_touches",
            table = "system",
            key = "show_touches",
            label = appContext?.getString(R.string.adb_misc_show_touches_title) ?: "Show touches",
        )
    }

    fun togglePointerLocation() {
        toggleSetting(
            id = "pointer_location",
            table = "system",
            key = "pointer_location",
            label = appContext?.getString(R.string.adb_misc_pointer_location_title) ?: "Pointer location",
        )
    }

    fun expandNotifications() {
        executeAction("expand_notifs", "cmd statusbar expand-notifications || service call statusbar 1") {
            "Notification shade expanded."
        }
    }

    fun expandQuickSettings() {
        executeAction("expand_qs", "cmd statusbar expand-settings || service call statusbar 2") {
            "Quick Settings panel expanded."
        }
    }

    fun collapseStatusBar() {
        executeAction("collapse_statusbar", "cmd statusbar collapse || service call statusbar 3") {
            "Status bar collapsed."
        }
    }

    fun selectOrientation(label: String, value: Int) {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        executeAction("orientation", "settings put system accelerometer_rotation 0 && settings put system user_rotation $value") {
            "Screen orientation set to: $label (Rotation: $value)"
        }
    }

    fun onDensityInputChange(value: String) {
        _uiState.update { it.copy(inputDensity = value) }
    }

    fun applyDensity() {
        val dpi = _uiState.value.inputDensity.trim().toIntOrNull()
        if (dpi == null || dpi !in 72..1200) {
            _events.tryEmit(MiscUiEvent.ShowToast(R.string.adb_misc_density_invalid))
        } else {
            _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
            executeAction("density", "wm density $dpi && wm density")
        }
    }

    fun resetDensity() {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        executeAction("density", "wm density reset && wm density") {
            "Reset to physical display density.\n$it"
        }
    }

    fun onResWidthChange(value: String) {
        _uiState.update { it.copy(inputResWidth = value) }
    }

    fun onResHeightChange(value: String) {
        _uiState.update { it.copy(inputResHeight = value) }
    }

    fun applyResolution() {
        val state = _uiState.value
        val width = state.inputResWidth.trim().toIntOrNull()
        val height = state.inputResHeight.trim().toIntOrNull()
        if (width == null || height == null || width !in 240..10000 || height !in 240..10000) {
            _events.tryEmit(MiscUiEvent.ShowToast(R.string.adb_misc_resolution_invalid))
        } else {
            _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
            executeAction("resolution", "wm size ${width}x${height} && wm size")
        }
    }

    fun resetResolution() {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        executeAction("resolution", "wm size reset && wm size") {
            "Reset to physical display size.\n$it"
        }
    }

    fun setStayAwake(enabled: Boolean) {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        if (enabled) {
            executeAction("stay_awake", "svc power stayon true || settings put global stay_on_while_plugged_in 7") {
                "Screen will stay awake while connected to USB."
            }
        } else {
            executeAction("stay_awake", "svc power stayon false || settings put global stay_on_while_plugged_in 0") {
                "Normal screen timeout restored."
            }
        }
    }

    fun setDemoMode(enter: Boolean) {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        if (enter) {
            executeAction(
                "demo_mode",
                "settings put global sysui_demo_allowed 1 && am broadcast -a com.android.systemui.demo -e command enter && am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200 && am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false && am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e mobile show -e datatype lte -e level 4 && am broadcast -a com.android.systemui.demo -e command notifications -e visible false"
            ) {
                "Demo Mode active: 100% battery, 12:00 clock, notifications hidden."
            }
        } else {
            executeAction("demo_mode", "am broadcast -a com.android.systemui.demo -e command exit") {
                "Exited Demo Mode. Normal status bar restored."
            }
        }
    }

    fun setAnimationScale(label: String, scale: String) {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        executeAction(
            "anim_scale",
            "settings put global window_animation_scale $scale && settings put global transition_animation_scale $scale && settings put global animator_duration_scale $scale"
        ) {
            "Window, transition, and animator scales set to $label ($scale)"
        }
    }

    fun setBatteryLevel(level: Int) {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        executeAction("battery_sim", "dumpsys battery set level $level && dumpsys battery")
    }

    fun setBatteryCharging(charging: Boolean) {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        val cmd = if (charging) {
            "dumpsys battery set status 2 && dumpsys battery set ac 1 && dumpsys battery"
        } else {
            "dumpsys battery set status 3 && dumpsys battery set ac 0 && dumpsys battery"
        }
        executeAction("battery_sim", cmd)
    }

    fun resetBattery() {
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        executeAction("battery_sim", "dumpsys battery reset && dumpsys battery") {
            "Battery simulation reset to real hardware state."
        }
    }

    fun onUrlInputChange(value: String) {
        _uiState.update { it.copy(inputUrl = value) }
    }

    fun openUrl() {
        val trimmedUrl = _uiState.value.inputUrl.trim()
        if (trimmedUrl.isBlank()) return
        val formattedUrl = if (!trimmedUrl.startsWith("http://", ignoreCase = true) &&
            !trimmedUrl.startsWith("https://", ignoreCase = true) &&
            !trimmedUrl.contains("://")
        ) {
            "https://$trimmedUrl"
        } else {
            trimmedUrl
        }
        val escapedArg = shellQuote(formattedUrl)
        _uiState.update { it.copy(activeDialog = MiscDialogType.NONE) }
        executeAction("open_url", "am start -a android.intent.action.VIEW -d $escapedArg") {
            "Opened URL: $formattedUrl"
        }
    }

    private fun fetchDialogInfo(command: String, onSuccess: (String) -> Unit) {
        val client = activeClient ?: return
        val useShellV2 = supportsShellV2
        dialogInfoJob?.cancel()
        dialogInfoJob = vmScope.launch(Dispatchers.IO) {
            val output = try {
                client.executeShellResult(command, useShellV2).output
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            currentCoroutineContext().ensureActive()
            if (output != null) {
                onSuccess(output.trim())
            }
        }
    }

    private fun executeAction(
        id: String,
        command: String,
        customOutputSuccess: ((String) -> String)? = null,
    ) {
        val client = activeClient
        if (client == null) {
            _events.tryEmit(MiscUiEvent.ShowToast(R.string.adb_misc_not_connected))
            return
        }
        val useShellV2 = supportsShellV2
        setRunning(id, true)
        launchAction(id) {
            runActionSuspend(id, client, useShellV2, command, customOutputSuccess)
        }
    }

    private suspend fun runActionSuspend(
        id: String,
        client: MiscDeviceClient,
        useShellV2: Boolean,
        command: String,
        customOutputSuccess: ((String) -> String)? = null,
    ) {
        try {
            val result = client.executeShellResult(command, useShellV2)
            currentCoroutineContext().ensureActive()
            val isError = !result.isSuccess
            val displayText = if (!isError && customOutputSuccess != null) {
                customOutputSuccess(result.output)
            } else {
                result.output.ifBlank { appContext?.getString(R.string.adb_misc_executed_success) ?: "Executed successfully" }
            }
            setOutput(id, TileOutput(displayText, isError))
            setRunning(id, false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            setOutput(id, TileOutput("Error: ${e.message}", isError = true))
            setRunning(id, false)
        }
    }

    private fun toggleSetting(id: String, table: String, key: String, label: String) {
        val client = activeClient ?: return
        val useShellV2 = supportsShellV2
        setRunning(id, true)
        launchAction(id) {
            try {
                val current = client.executeShellResult("settings get $table $key", useShellV2)
                currentCoroutineContext().ensureActive()
                val currentVal = current.output.trim()
                val nextVal = if (currentVal == "1") "0" else "1"
                val setResult = client.executeShellResult("settings put $table $key $nextVal", useShellV2)
                currentCoroutineContext().ensureActive()
                if (setResult.isSuccess) {
                    val stateText = if (nextVal == "1") {
                        appContext?.getString(R.string.adb_misc_state_enabled) ?: "Enabled"
                    } else {
                        appContext?.getString(R.string.adb_misc_state_disabled) ?: "Disabled"
                    }
                    setOutput(id, TileOutput("$label: $stateText", isError = false))
                } else {
                    val err = setResult.output.ifBlank { "Failed to update $label" }
                    setOutput(id, TileOutput("Error: $err", isError = true))
                }
                setRunning(id, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                setOutput(id, TileOutput("Error: ${e.message}", isError = true))
                setRunning(id, false)
            }
        }
    }

    private suspend fun detectForegroundPackage(
        client: MiscDeviceClient,
        useShellV2: Boolean,
    ): String? {
        var dump = try {
            client.executeShellResult(
                "dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity'",
                useShellV2
            ).output
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
        currentCoroutineContext().ensureActive()

        if (dump.isBlank()) {
            dump = try {
                client.executeShellResult(
                    "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'",
                    useShellV2
                ).output
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
            currentCoroutineContext().ensureActive()
        }

        val regex = Regex("""(?:\s|u0\s+|/)([a-zA-Z0-9_]+(?:\.[a-zA-Z0-9_]+)+)/""")
        var pkg = regex.find(dump)?.groups?.get(1)?.value

        if (pkg == null) {
            val fallbackRegex = Regex("""([a-zA-Z0-9_]+(?:\.[a-zA-Z0-9_]+)+)""")
            pkg = fallbackRegex.findAll(dump)
                .map { it.value }
                .firstOrNull { it != "android" && !it.startsWith("com.android.server") && it.contains('.') }
        }
        return pkg
    }

    private fun launchAction(id: String, block: suspend () -> Unit) {
        actionJobs[id]?.cancel()
        actionJobs[id] = vmScope.launch(Dispatchers.IO) {
            block()
        }
    }

    private fun setRunning(id: String, running: Boolean) {
        _uiState.update { state ->
            val next = if (running) state.runningActions + id else state.runningActions - id
            state.copy(runningActions = next)
        }
    }

    private fun setOutput(id: String, output: TileOutput) {
        _uiState.update { state ->
            state.copy(outputs = state.outputs + (id to output))
        }
    }

    private fun cancelAllJobs() {
        dialogInfoJob?.cancel()
        dialogInfoJob = null
        actionJobs.values.forEach { it.cancel() }
        actionJobs.clear()
    }

    override fun onCleared() {
        cancelAllJobs()
        super.onCleared()
    }
}
