package io.github.rhythmcache.dioxamine.fastboot

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.isValidIp
import io.github.rhythmcache.dioxamine.adb.isValidPort
import io.github.rhythmcache.dioxamine.adb.parseIpAndPort
import io.github.rhythmcache.dioxamine.core.DeviceTransport

private val fastbootActionTiles = listOf(
    FastbootActionTileUi(FastbootSubScreen.Reboot, Icons.Filled.RestartAlt, R.string.fastboot_tile_reboot_title, R.string.fastboot_tile_reboot_desc),
    FastbootActionTileUi(FastbootSubScreen.FlashImage, Icons.Filled.FileUpload, R.string.fastboot_tile_flash_title, R.string.fastboot_tile_flash_desc),
    FastbootActionTileUi(FastbootSubScreen.BootImage, Icons.Filled.PlayCircle, R.string.fastboot_tile_boot_title, R.string.fastboot_tile_boot_desc),
    FastbootActionTileUi(FastbootSubScreen.LockState, Icons.Filled.Lock, R.string.fastboot_tile_lock_title, R.string.fastboot_tile_lock_desc),
    FastbootActionTileUi(FastbootSubScreen.Variables, Icons.Filled.Info, R.string.fastboot_tile_vars_title, R.string.fastboot_tile_vars_desc),
)

@Composable
fun FastbootScreen(vm: FastbootViewModel) {
    var topTab by remember { mutableStateOf(FastbootTopTab.ACTIONS) }
    var activeSubScreen by remember { mutableStateOf<FastbootSubScreen>(FastbootSubScreen.TilesList) }
    var connectorExpanded by remember { mutableStateOf(false) }
    var showAddTcpDialog by remember { mutableStateOf(false) }
    var tcpIp by remember { mutableStateOf("") }
    var tcpPort by remember { mutableStateOf("") }

    BackHandler(enabled = topTab == FastbootTopTab.ACTIONS && activeSubScreen != FastbootSubScreen.TilesList) {
        activeSubScreen = FastbootSubScreen.TilesList
    }

    val deviceUis = vm.devices.values.map { device ->
        val isCurrent = device.id == vm.connectedDeviceId
        val isConnected = isCurrent && vm.isConnected
        FastbootDeviceUi(
            id = device.id,
            label = device.label,
            isUsb = device.transport == DeviceTransport.USB,
            isConnected = isConnected,
            isCurrent = isCurrent,
            isTcp = device.transport == DeviceTransport.TCP,
        )
    }

    val isIpValid = tcpIp.isEmpty() || isValidIp(tcpIp)
    val isPortValid = tcpPort.isEmpty() || isValidPort(tcpPort)
    val isTcpFormValid = isValidIp(tcpIp) && isPortValid

    val state = FastbootScreenUiState(
        topTab = topTab,
        isConnected = vm.isConnected,
        activeSubScreen = activeSubScreen,
        lastOperationStatus = vm.lastOperationStatus,
        actionTiles = fastbootActionTiles,
        connector = FastbootConnectorUiState(
            devices = deviceUis,
            expanded = connectorExpanded,
            showAddTcpDialog = showAddTcpDialog,
            tcpIp = tcpIp,
            tcpPort = tcpPort,
            isIpValid = isIpValid,
            isPortValid = isPortValid,
            isTcpFormValid = isTcpFormValid,
        ),
    )

    val actions = remember(vm) {
        FastbootScreenActions(
            onSelectTopTab = { tab ->
                topTab = tab
                if (tab != FastbootTopTab.ACTIONS) {
                    activeSubScreen = FastbootSubScreen.TilesList
                }
            },
            onToggleConnectorExpanded = { connectorExpanded = !connectorExpanded },
            onOpenAddTcpDialog = {
                tcpIp = ""
                tcpPort = ""
                showAddTcpDialog = true
            },
            onDismissAddTcpDialog = { showAddTcpDialog = false },
            onTcpIpChange = { input ->
                val (parsedIp, parsedPort) = parseIpAndPort(input)
                tcpIp = parsedIp
                if (parsedPort != null) {
                    tcpPort = parsedPort
                }
            },
            onTcpPortChange = { input ->
                tcpPort = input.filter { it.isDigit() }
            },
            onConfirmAddTcp = {
                val p = tcpPort.toIntOrNull() ?: 5554
                vm.connectTcp(tcpIp.trim(), p)
                showAddTcpDialog = false
            },
            onConnectDevice = vm::connect,
            onDisconnectSession = vm::closeSession,
            onForgetTcpDevice = vm::forgetTcpDevice,
            onDismissOperationStatus = vm::clearOperationStatus,
            onOpenActionTile = { destination ->
                vm.clearOperationStatus()
                activeSubScreen = destination
            },
        )
    }

    val onSubScreenBack: () -> Unit = { activeSubScreen = FastbootSubScreen.TilesList }

    FastbootScreenContent(
        state = state,
        actions = actions,
        subScreenSlot = {
            when (activeSubScreen) {
                FastbootSubScreen.Reboot -> RebootScreen(vm, onSubScreenBack)
                FastbootSubScreen.FlashImage -> FlashImageScreen(vm, onSubScreenBack)
                FastbootSubScreen.BootImage -> BootImageScreen(vm, onSubScreenBack)
                FastbootSubScreen.LockState -> LockStateScreen(vm, onSubScreenBack)
                FastbootSubScreen.Variables -> VariablesScreen(vm, onSubScreenBack)
                FastbootSubScreen.TilesList -> {}
            }
        },
        shellTabSlot = {
            FastbootShellRoute(vm = vm)
        },
    )
}

@Composable
private fun FastbootShellRoute(vm: FastbootViewModel) {
    FastbootShellContent(
        logs = vm.logs,
        isBusy = vm.isBusy,
        onClearLogs = vm::clearLogs,
        shellInputSlot = { modifier ->
            ShellInputBar(vm = vm, modifier = modifier)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FastbootScreenContent(
    state: FastbootScreenUiState,
    actions: FastbootScreenActions,
    subScreenSlot: @Composable () -> Unit,
    shellTabSlot: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        FastbootDeviceConnectorCardContent(
            state = state.connector,
            actions = actions,
        )

        PrimaryTabRow(selectedTabIndex = state.topTab.ordinal) {
            FastbootTopTab.entries.forEach { tab ->
                Tab(
                    selected = state.topTab == tab,
                    onClick = { actions.onSelectTopTab(tab) },
                    text = { Text(stringResource(tab.labelRes)) },
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when (state.topTab) {
                FastbootTopTab.ACTIONS -> {
                    if (state.activeSubScreen == FastbootSubScreen.TilesList) {
                        FastbootActionsListContent(
                            isConnected = state.isConnected,
                            lastOperationStatus = state.lastOperationStatus,
                            tiles = state.actionTiles,
                            onDismissStatus = actions.onDismissOperationStatus,
                            onOpenTile = actions.onOpenActionTile,
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            subScreenSlot()
                        }
                    }
                }
                FastbootTopTab.SHELL -> {
                    shellTabSlot()
                }
            }
        }
    }
}

@Composable
private fun FastbootDeviceConnectorCardContent(
    state: FastbootConnectorUiState,
    actions: FastbootScreenActions,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (state.devices.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = actions.onToggleConnectorExpanded),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Usb,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.fastboot_no_device_status),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        state.devices.forEach { device ->
                            FilterChip(
                                selected = device.isConnected,
                                onClick = {
                                    if (!device.isConnected) {
                                        actions.onConnectDevice(device.id)
                                    }
                                },
                                label = {
                                    Text(
                                        device.label,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (device.isUsb) Icons.Filled.Usb else Icons.Filled.Wifi,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = actions.onOpenAddTcpDialog) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.cd_add_device)
                        )
                    }
                    IconButton(onClick = actions.onToggleConnectorExpanded) {
                        Icon(
                            if (state.expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = stringResource(R.string.cd_expand_collapse)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.expanded) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))

                    if (state.devices.isEmpty()) {
                        Text(
                            stringResource(R.string.fastboot_no_device_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        state.devices.forEach { device ->
                            FastbootDeviceRowContent(
                                device = device,
                                onConnect = { actions.onConnectDevice(device.id) },
                                onDisconnect = actions.onDisconnectSession,
                                onForgetTcp = { actions.onForgetTcpDevice(device.id) },
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }
    }

    if (state.showAddTcpDialog) {
        AlertDialog(
            onDismissRequest = actions.onDismissAddTcpDialog,
            title = { Text(stringResource(R.string.dialog_add_tcp_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.tcpIp,
                        onValueChange = actions.onTcpIpChange,
                        label = { Text(stringResource(R.string.label_ip_address)) },
                        placeholder = {
                            Text(
                                "192.168.1.100",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        },
                        singleLine = true,
                        isError = !state.isIpValid,
                        supportingText = if (!state.isIpValid) {
                            { Text(stringResource(R.string.err_invalid_ip_format), color = MaterialTheme.colorScheme.error) }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.tcpPort,
                        onValueChange = actions.onTcpPortChange,
                        label = { Text(stringResource(R.string.label_port)) },
                        placeholder = { Text("5554") },
                        singleLine = true,
                        isError = !state.isPortValid,
                        supportingText = if (!state.isPortValid) {
                            { Text(stringResource(R.string.err_invalid_port_range), color = MaterialTheme.colorScheme.error) }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = actions.onConfirmAddTcp,
                    enabled = state.isTcpFormValid
                ) {
                    Text(stringResource(R.string.btn_connect))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissAddTcpDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}

@Composable
private fun FastbootDeviceRowContent(
    device: FastbootDeviceUi,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onForgetTcp: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                if (device.isUsb) Icons.Filled.Usb else Icons.Filled.Wifi,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (device.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    device.label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (device.isCurrent) FontWeight.SemiBold else FontWeight.Normal
                )
                Text(
                    text = if (device.isConnected) {
                        stringResource(R.string.fastboot_connected)
                    } else {
                        stringResource(R.string.fastboot_detected_not_connected)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (device.isConnected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (device.isConnected) {
                TextButton(onClick = onDisconnect) {
                    Text(stringResource(R.string.fastboot_disconnect))
                }
            } else {
                TextButton(onClick = onConnect) {
                    Text(stringResource(R.string.btn_connect))
                }
            }
            if (device.isTcp) {
                IconButton(onClick = onForgetTcp) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_remove),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun FastbootActionsListContent(
    isConnected: Boolean,
    lastOperationStatus: OperationStatus,
    tiles: List<FastbootActionTileUi>,
    onDismissStatus: () -> Unit,
    onOpenTile: (FastbootSubScreen) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (!isConnected) {
            Text(
                text = stringResource(R.string.fastboot_no_device_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        OperationStatusCard(
            status = lastOperationStatus,
            onDismiss = onDismissStatus,
            modifier = Modifier.padding(bottom = 12.dp),
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(tiles, key = { it.titleRes }) { spec ->
                FastbootActionTile(
                    icon = spec.icon,
                    title = stringResource(spec.titleRes),
                    description = stringResource(spec.descriptionRes),
                    enabled = isConnected,
                    onClick = { onOpenTile(spec.destination) },
                )
            }
        }
    }
}

@Composable
private fun FastbootShellContent(
    logs: List<LogEntry>,
    isBusy: Boolean,
    onClearLogs: () -> Unit,
    shellInputSlot: @Composable (Modifier) -> Unit,
) {
    val listState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) listState.animateScrollToItem(logs.size - 1)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.fastboot_log_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClearLogs) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.fastboot_clear_log))
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (logs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Filled.Terminal,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.fastboot_shell_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(logs) { entry -> LogLine(entry) }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            shellInputSlot(Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

@Composable
private fun LogLine(entry: LogEntry) {
    val (prefix, color) = when (entry.level) {
        LogLevel.COMMAND -> "\$ " to MaterialTheme.colorScheme.primary
        LogLevel.INFO -> "  " to MaterialTheme.colorScheme.onSurfaceVariant
        LogLevel.RESULT -> "  " to MaterialTheme.colorScheme.onSurface
        LogLevel.ERROR -> "! " to MaterialTheme.colorScheme.error
        LogLevel.SYSTEM -> "# " to MaterialTheme.colorScheme.tertiary
    }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = entry.formattedTime(),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(
            text = prefix + entry.text,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = color,
        )
    }
}
