package io.github.rhythmcache.dioxamine.adb.builtin.misc

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.AdbViewModel
import io.github.rhythmcache.dioxamine.adb.builtin.AdbActionTile
import kotlinx.coroutines.Dispatchers

@Composable
fun MiscTile(
    isConnected: Boolean,
    onClick: () -> Unit
) {
    AdbActionTile(
        title = stringResource(R.string.adb_misc_tile_title),
        description = stringResource(R.string.adb_misc_tile_desc),
        icon = Icons.Filled.MiscellaneousServices,
        enabled = isConnected,
        onClick = onClick
    )
}

@Composable
fun MiscScreen(
    vm: AdbViewModel,
    onBack: () -> Unit
) {
    val client = vm.activeClient()
    val activeConn = vm.devices[vm.activeDeviceId]
    val supportsShellV2 = activeConn?.supportsShellV2 ?: true
    val owner = rememberViewModelStoreOwner()

    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        MiscRoute(
            client = client,
            supportsShellV2 = supportsShellV2,
            onBack = onBack,
        )
    }
}

@Composable
private fun MiscRoute(
    client: AdbClient?,
    supportsShellV2: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val miscClient = remember(client) { client?.let(::AdbMiscDeviceClient) }
    val miscVm: MiscViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MiscViewModel(
                    initialClient = miscClient,
                    initialSupportsShellV2 = supportsShellV2,
                ) as T
            }
        }
    )
    val state by miscVm.uiState.collectAsState(context = Dispatchers.Main.immediate)

    LaunchedEffect(miscClient, supportsShellV2) {
        miscVm.updateConnection(miscClient, supportsShellV2)
    }

    LaunchedEffect(miscVm) {
        miscVm.events.collect { event ->
            when (event) {
                is MiscUiEvent.ShowToast -> {
                    Toast.makeText(
                        context,
                        context.getString(event.messageRes),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val actions = remember(miscVm, onBack) {
        MiscActions(
            onBack = onBack,
            onDismissOutput = miscVm::dismissOutput,
            onKillForegroundApp = miscVm::killForegroundApp,
            onRequestClearForegroundApp = miscVm::requestClearForegroundApp,
            onDismissClearPackage = miscVm::dismissClearPackage,
            onConfirmClearPackage = miscVm::confirmClearPackage,
            onOpenDialog = miscVm::openDialog,
            onDismissDialog = miscVm::dismissDialog,
            onToggleAutoRotate = miscVm::toggleAutoRotate,
            onExpandNotifications = miscVm::expandNotifications,
            onExpandQuickSettings = miscVm::expandQuickSettings,
            onCollapseStatusBar = miscVm::collapseStatusBar,
            onToggleShowTouches = miscVm::toggleShowTouches,
            onTogglePointerLocation = miscVm::togglePointerLocation,
            onSelectOrientation = miscVm::selectOrientation,
            onDensityInputChange = miscVm::onDensityInputChange,
            onApplyDensity = miscVm::applyDensity,
            onResetDensity = miscVm::resetDensity,
            onResWidthChange = miscVm::onResWidthChange,
            onResHeightChange = miscVm::onResHeightChange,
            onApplyResolution = miscVm::applyResolution,
            onResetResolution = miscVm::resetResolution,
            onSetStayAwake = miscVm::setStayAwake,
            onSetDemoMode = miscVm::setDemoMode,
            onSetAnimationScale = miscVm::setAnimationScale,
            onSetBatteryLevel = miscVm::setBatteryLevel,
            onSetBatteryCharging = miscVm::setBatteryCharging,
            onResetBattery = miscVm::resetBattery,
            onUrlInputChange = miscVm::onUrlInputChange,
            onOpenUrl = miscVm::openUrl,
        )
    }

    MiscContent(state = state, actions = actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MiscContent(
    state: MiscUiState,
    actions: MiscActions,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.adb_misc_tile_title)) },
            navigationIcon = {
                IconButton(onClick = actions.onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.btn_back)
                    )
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0)
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // -------------------------------------------------------------
            // APP & TASK MANAGEMENT
            // -------------------------------------------------------------
            item {
                SectionHeader(stringResource(R.string.adb_misc_section_app_process))
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_kill_app_title),
                    description = stringResource(R.string.adb_misc_kill_app_desc),
                    icon = Icons.Filled.Close,
                    isRunning = "kill_app" in state.runningActions,
                    output = state.outputs["kill_app"],
                    onExecute = actions.onKillForegroundApp,
                    onDismissOutput = { actions.onDismissOutput("kill_app") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_clear_app_title),
                    description = stringResource(R.string.adb_misc_clear_app_desc),
                    icon = Icons.Filled.CleaningServices,
                    isRunning = "clear_app" in state.runningActions,
                    output = state.outputs["clear_app"],
                    onExecute = actions.onRequestClearForegroundApp,
                    onDismissOutput = { actions.onDismissOutput("clear_app") }
                )
            }

            // -------------------------------------------------------------
            // DISPLAY & ORIENTATION
            // -------------------------------------------------------------
            item {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.adb_misc_section_display))
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_orientation_title),
                    description = stringResource(R.string.adb_misc_orientation_desc),
                    icon = Icons.Filled.ScreenRotation,
                    isRunning = "orientation" in state.runningActions,
                    output = state.outputs["orientation"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.ORIENTATION) },
                    onDismissOutput = { actions.onDismissOutput("orientation") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_auto_rotate_title),
                    description = stringResource(R.string.adb_misc_auto_rotate_desc),
                    icon = Icons.Filled.Sync,
                    isRunning = "auto_rotate" in state.runningActions,
                    output = state.outputs["auto_rotate"],
                    onExecute = actions.onToggleAutoRotate,
                    onDismissOutput = { actions.onDismissOutput("auto_rotate") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_density_title),
                    description = stringResource(R.string.adb_misc_density_desc),
                    icon = Icons.Filled.AspectRatio,
                    isRunning = "density" in state.runningActions,
                    output = state.outputs["density"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.DENSITY) },
                    onDismissOutput = { actions.onDismissOutput("density") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_resolution_title),
                    description = stringResource(R.string.adb_misc_resolution_desc),
                    icon = Icons.Filled.FitScreen,
                    isRunning = "resolution" in state.runningActions,
                    output = state.outputs["resolution"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.RESOLUTION) },
                    onDismissOutput = { actions.onDismissOutput("resolution") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_stay_awake_title),
                    description = stringResource(R.string.adb_misc_stay_awake_desc),
                    icon = Icons.Filled.Visibility,
                    isRunning = "stay_awake" in state.runningActions,
                    output = state.outputs["stay_awake"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.STAY_AWAKE) },
                    onDismissOutput = { actions.onDismissOutput("stay_awake") }
                )
            }

            // -------------------------------------------------------------
            // SYSTEM UI & NOTIFICATIONS
            // -------------------------------------------------------------
            item {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.adb_misc_section_system_ui))
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_expand_notifs_title),
                    description = stringResource(R.string.adb_misc_expand_notifs_desc),
                    icon = Icons.Filled.Notifications,
                    isRunning = "expand_notifs" in state.runningActions,
                    output = state.outputs["expand_notifs"],
                    onExecute = actions.onExpandNotifications,
                    onDismissOutput = { actions.onDismissOutput("expand_notifs") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_expand_qs_title),
                    description = stringResource(R.string.adb_misc_expand_qs_desc),
                    icon = Icons.Filled.Settings,
                    isRunning = "expand_qs" in state.runningActions,
                    output = state.outputs["expand_qs"],
                    onExecute = actions.onExpandQuickSettings,
                    onDismissOutput = { actions.onDismissOutput("expand_qs") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_collapse_statusbar_title),
                    description = stringResource(R.string.adb_misc_collapse_statusbar_desc),
                    icon = Icons.Filled.VerticalAlignTop,
                    isRunning = "collapse_statusbar" in state.runningActions,
                    output = state.outputs["collapse_statusbar"],
                    onExecute = actions.onCollapseStatusBar,
                    onDismissOutput = { actions.onDismissOutput("collapse_statusbar") }
                )
            }

            // -------------------------------------------------------------
            // DEVELOPER & UI TWEAKS
            // -------------------------------------------------------------
            item {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.adb_misc_section_dev_tweaks))
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_demo_mode_title),
                    description = stringResource(R.string.adb_misc_demo_mode_desc),
                    icon = Icons.Filled.PhotoCamera,
                    isRunning = "demo_mode" in state.runningActions,
                    output = state.outputs["demo_mode"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.DEMO_MODE) },
                    onDismissOutput = { actions.onDismissOutput("demo_mode") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_show_touches_title),
                    description = stringResource(R.string.adb_misc_show_touches_desc),
                    icon = Icons.Filled.TouchApp,
                    isRunning = "show_touches" in state.runningActions,
                    output = state.outputs["show_touches"],
                    onExecute = actions.onToggleShowTouches,
                    onDismissOutput = { actions.onDismissOutput("show_touches") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_pointer_location_title),
                    description = stringResource(R.string.adb_misc_pointer_location_desc),
                    icon = Icons.Filled.AdsClick,
                    isRunning = "pointer_location" in state.runningActions,
                    output = state.outputs["pointer_location"],
                    onExecute = actions.onTogglePointerLocation,
                    onDismissOutput = { actions.onDismissOutput("pointer_location") }
                )
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_anim_scale_title),
                    description = stringResource(R.string.adb_misc_anim_scale_desc),
                    icon = Icons.Filled.Speed,
                    isRunning = "anim_scale" in state.runningActions,
                    output = state.outputs["anim_scale"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.ANIMATION_SCALE) },
                    onDismissOutput = { actions.onDismissOutput("anim_scale") }
                )
            }

            // -------------------------------------------------------------
            // BATTERY SIMULATION
            // -------------------------------------------------------------
            item {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.adb_misc_section_battery))
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_battery_sim_title),
                    description = stringResource(R.string.adb_misc_battery_sim_desc),
                    icon = Icons.Filled.BatteryChargingFull,
                    isRunning = "battery_sim" in state.runningActions,
                    output = state.outputs["battery_sim"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.BATTERY) },
                    onDismissOutput = { actions.onDismissOutput("battery_sim") }
                )
            }

            // -------------------------------------------------------------
            // INTENT & URL
            // -------------------------------------------------------------
            item {
                Spacer(Modifier.height(6.dp))
                SectionHeader(stringResource(R.string.adb_misc_section_intent_url))
            }

            item {
                MiscActionCard(
                    title = stringResource(R.string.adb_misc_open_url_title),
                    description = stringResource(R.string.adb_misc_open_url_desc),
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    isRunning = "open_url" in state.runningActions,
                    output = state.outputs["open_url"],
                    onExecute = { actions.onOpenDialog(MiscDialogType.OPEN_URL) },
                    onDismissOutput = { actions.onDismissOutput("open_url") }
                )
            }

            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // =========================================================================
    // CONFIRMATION DIALOG FOR CLEAR ACTIVE APP DATA
    // =========================================================================

    state.pendingClearPackage?.let { pkg ->
        AlertDialog(
            onDismissRequest = actions.onDismissClearPackage,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.adb_misc_dialog_clear_title))
                }
            },
            text = {
                Text(stringResource(R.string.adb_misc_dialog_clear_msg, pkg))
            },
            confirmButton = {
                Button(
                    onClick = actions.onConfirmClearPackage,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.adb_misc_dialog_clear_btn))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = actions.onDismissClearPackage,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    // =========================================================================
    // DIALOGS FOR TILES THAT REQUIRE PARAMETERS / PRESETS
    // =========================================================================

    when (state.activeDialog) {
        MiscDialogType.ORIENTATION -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_orientation_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            stringResource(R.string.adb_misc_orientation_0) to 0,
                            stringResource(R.string.adb_misc_orientation_90) to 1,
                            stringResource(R.string.adb_misc_orientation_180) to 2,
                            stringResource(R.string.adb_misc_orientation_270) to 3
                        ).forEach { (label, value) ->
                            FilledTonalButton(
                                onClick = { actions.onSelectOrientation(label, value) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(label)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = actions.onDismissDialog,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                }
            )
        }

        MiscDialogType.DENSITY -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_density_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.currentDensityInfo.isNotBlank()) {
                            Text(
                                stringResource(R.string.adb_misc_density_current, state.currentDensityInfo),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.adb_misc_density_reading),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            stringResource(R.string.adb_misc_density_presets),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(360, 400, 420, 480, 560, 600).forEach { dpi ->
                                SuggestionChip(
                                    onClick = { actions.onDensityInputChange(dpi.toString()) },
                                    label = { Text("$dpi") },
                                    shape = RoundedCornerShape(8.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.inputDensity,
                            onValueChange = actions.onDensityInputChange,
                            placeholder = { Text(stringResource(R.string.adb_misc_density_placeholder)) },
                            label = { Text(stringResource(R.string.adb_misc_density_custom_label)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = actions.onApplyDensity,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_btn_apply))
                    }
                },
                dismissButton = {
                    Row {
                        OutlinedButton(
                            onClick = actions.onResetDensity,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.adb_misc_btn_reset_default))
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = actions.onDismissDialog,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.btn_cancel))
                        }
                    }
                }
            )
        }

        MiscDialogType.RESOLUTION -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_resolution_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.currentResInfo.isNotBlank()) {
                            Text(
                                stringResource(R.string.adb_misc_size_current, state.currentResInfo),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.adb_misc_resolution_reading),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = state.inputResWidth,
                                onValueChange = actions.onResWidthChange,
                                label = { Text(stringResource(R.string.adb_misc_resolution_width)) },
                                placeholder = { Text("1080") },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = state.inputResHeight,
                                onValueChange = actions.onResHeightChange,
                                label = { Text(stringResource(R.string.adb_misc_resolution_height)) },
                                placeholder = { Text("2400") },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                singleLine = true
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = actions.onApplyResolution,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_btn_apply))
                    }
                },
                dismissButton = {
                    Row {
                        OutlinedButton(
                            onClick = actions.onResetResolution,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.adb_misc_btn_reset_default))
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = actions.onDismissDialog,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.btn_cancel))
                        }
                    }
                }
            )
        }

        MiscDialogType.STAY_AWAKE -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_stay_awake_title)) },
                text = { Text(stringResource(R.string.adb_misc_dialog_stay_awake_msg)) },
                confirmButton = {
                    Button(
                        onClick = { actions.onSetStayAwake(true) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_btn_stay_awake_enable))
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = { actions.onSetStayAwake(false) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_btn_stay_awake_disable))
                    }
                }
            )
        }

        MiscDialogType.DEMO_MODE -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_demo_mode_title)) },
                text = { Text(stringResource(R.string.adb_misc_dialog_demo_mode_msg)) },
                confirmButton = {
                    Button(
                        onClick = { actions.onSetDemoMode(true) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_btn_demo_mode_enter))
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = { actions.onSetDemoMode(false) },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_btn_demo_mode_exit))
                    }
                }
            )
        }

        MiscDialogType.ANIMATION_SCALE -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_anim_scale_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "0x (Instant / Animations Off)" to "0",
                            "0.5x (Fast)" to "0.5",
                            "1.0x (Normal / Default)" to "1.0",
                            "1.5x (Smooth)" to "1.5",
                            "2.0x (Slow Motion)" to "2.0"
                        ).forEach { (label, scale) ->
                            FilledTonalButton(
                                onClick = { actions.onSetAnimationScale(label, scale) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(label)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = actions.onDismissDialog,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                }
            )
        }

        MiscDialogType.BATTERY -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_battery_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.adb_misc_battery_level_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(5, 20, 50, 100).forEach { lvl ->
                                OutlinedButton(
                                    onClick = { actions.onSetBatteryLevel(lvl) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(2.dp)
                                ) {
                                    Text("$lvl%")
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.adb_misc_battery_charging_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { actions.onSetBatteryCharging(true) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(stringResource(R.string.adb_misc_battery_btn_charging))
                            }
                            FilledTonalButton(
                                onClick = { actions.onSetBatteryCharging(false) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(stringResource(R.string.adb_misc_battery_btn_discharging))
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = actions.onResetBattery,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_battery_btn_reset))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = actions.onDismissDialog,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                }
            )
        }

        MiscDialogType.OPEN_URL -> {
            AlertDialog(
                onDismissRequest = actions.onDismissDialog,
                title = { Text(stringResource(R.string.adb_misc_dialog_open_url_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.adb_misc_dialog_open_url_msg), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = state.inputUrl,
                            onValueChange = actions.onUrlInputChange,
                            placeholder = { Text(stringResource(R.string.adb_misc_open_url_placeholder)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = actions.onOpenUrl,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.adb_misc_btn_open))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = actions.onDismissDialog,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                }
            )
        }

        MiscDialogType.NONE -> {}
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun MiscActionCard(
    title: String,
    description: String,
    icon: ImageVector,
    isRunning: Boolean,
    output: TileOutput?,
    onExecute: () -> Unit,
    onDismissOutput: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isRunning, onClick = onExecute)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    IconButton(
                        onClick = onExecute,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Run $title",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Expandable Output Result Section
            AnimatedVisibility(
                visible = output != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                output?.let { res ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        HorizontalDivider(
                            modifier = Modifier.padding(bottom = 8.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (res.isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (res.isError) stringResource(R.string.adb_misc_status_failed) else stringResource(R.string.adb_misc_status_success),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (res.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = res.message.resolve(),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp
                                        ),
                                        color = if (res.isError) MaterialTheme.colorScheme.onErrorContainer
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                IconButton(
                                    onClick = onDismissOutput,
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.adb_misc_status_dismiss),
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiscText.resolve(): String = when (this) {
    is MiscText.Raw -> text
    is MiscText.Resource -> stringResource(resId)
    is MiscText.ToggleSuccess -> {
        val label = stringResource(labelRes)
        val stateText = stringResource(
            if (enabled) R.string.adb_misc_state_enabled else R.string.adb_misc_state_disabled
        )
        "$label: $stateText"
    }
    is MiscText.ToggleFailure -> {
        val label = stringResource(labelRes)
        val err = detail.ifBlank { "Failed to update $label" }
        "Error: $err"
    }
}
