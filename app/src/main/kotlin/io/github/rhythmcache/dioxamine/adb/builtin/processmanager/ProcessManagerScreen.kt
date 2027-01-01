package io.github.rhythmcache.dioxamine.adb.builtin.processmanager

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.AdbViewModel
import kotlinx.coroutines.Dispatchers

@Composable
fun ProcessManagerScreen(
    vm: AdbViewModel,
    onBack: () -> Unit
) {
    val client = vm.activeClient()
    val owner = rememberViewModelStoreOwner()

    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        ProcessManagerRoute(
            client = client,
            onBack = onBack,
        )
    }
}

@Composable
private fun ProcessManagerRoute(
    client: AdbClient?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val procVm: ProcessManagerViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ProcessManagerViewModel(
                    appContext = context.applicationContext,
                    initialClient = client,
                ) as T
            }
        }
    )
    val state by procVm.uiState.collectAsState(context = Dispatchers.Main.immediate)

    LaunchedEffect(client) {
        procVm.updateClient(client)
    }

    LaunchedEffect(procVm) {
        procVm.events.collect { event ->
            when (event) {
                is ProcessManagerUiEvent.ShowToast -> {
                    val message = if (event.formatArgs.isEmpty()) {
                        context.getString(event.messageRes)
                    } else {
                        context.getString(event.messageRes, *event.formatArgs.toTypedArray())
                    }
                    val duration = if (event.isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                    Toast.makeText(context, message, duration).show()
                }
            }
        }
    }

    BackHandler(onBack = onBack)

    val actions = remember(procVm, onBack) {
        ProcessManagerActions(
            onBack = onBack,
            onToggleStatsExpanded = procVm::toggleStatsExpanded,
            onRefresh = { procVm.refreshProcesses() },
            onSearchQueryChange = procVm::onSearchQueryChange,
            onClearSearchQuery = procVm::clearSearchQuery,
            onSelectFilter = procVm::selectFilter,
            onOpenSortDropdown = procVm::openSortDropdown,
            onDismissSortDropdown = procVm::dismissSortDropdown,
            onSelectSort = procVm::selectSort,
            onRequestForceStop = procVm::requestForceStop,
            onDismissForceStop = procVm::dismissForceStop,
            onConfirmForceStop = procVm::confirmForceStop,
            onRequestKill = procVm::requestKill,
            onDismissKill = procVm::dismissKill,
            onConfirmKill = procVm::confirmKill,
        )
    }

    ProcessManagerContent(state = state, actions = actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProcessManagerContent(
    state: ProcessManagerUiState,
    actions: ProcessManagerActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.proc_manager_title), fontWeight = FontWeight.Bold)
                        if (state.memoryStats != null) {
                            Text(
                                text = stringResource(
                                    R.string.proc_manager_processes_count,
                                    state.allCount,
                                    state.userCount,
                                    state.systemCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.btn_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = actions.onToggleStatsExpanded) {
                        Icon(
                            imageVector = if (state.statsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = stringResource(R.string.cd_expand_collapse)
                        )
                    }
                    IconButton(
                        onClick = actions.onRefresh,
                        enabled = !state.isLoading && !state.isRefreshing
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.btn_refresh)
                        )
                    }
                },
                windowInsets = WindowInsets(0)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // Loading progress bar during silent refresh
            if (state.isRefreshing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
            } else {
                Spacer(Modifier.height(2.dp))
            }

            // System Memory & CPU Usage Cards (Collapsible)
            AnimatedVisibility(visible = state.statsExpanded && state.memoryStats != null) {
                state.memoryStats?.let { mem ->
                    Column {
                        Spacer(Modifier.height(6.dp))

                        // System Memory Hero Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.proc_manager_ram_usage),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.proc_manager_ram_used_format,
                                            mem.formattedUsed,
                                            mem.formattedTotal,
                                            (mem.usedRatio * 100).toInt()
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { mem.usedRatio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))

                        // CPU Usage Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.proc_manager_cpu_usage),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.proc_manager_cpu_format,
                                            mem.formattedCpu,
                                            mem.cpuCoreCount
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.tertiary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { mem.cpuUsageRatio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = MaterialTheme.colorScheme.tertiary,
                                    trackColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }

            if (!state.statsExpanded || state.memoryStats == null) {
                Spacer(Modifier.height(6.dp))
            }

            // Search Bar
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = actions.onSearchQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.proc_manager_search_placeholder)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = actions.onClearSearchQuery) {
                            Icon(Icons.Filled.Clear, contentDescription = null)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(Modifier.height(8.dp))

            // Filter Chips and Sort Menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    FilterChip(
                        selected = state.selectedFilter == ProcessFilter.ALL,
                        onClick = { actions.onSelectFilter(ProcessFilter.ALL) },
                        label = { Text(stringResource(R.string.proc_filter_all, state.allCount), style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = state.selectedFilter == ProcessFilter.USER_APPS,
                        onClick = { actions.onSelectFilter(ProcessFilter.USER_APPS) },
                        label = { Text(stringResource(R.string.proc_filter_apps, state.userCount), style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = state.selectedFilter == ProcessFilter.SYSTEM,
                        onClick = { actions.onSelectFilter(ProcessFilter.SYSTEM) },
                        label = { Text(stringResource(R.string.proc_filter_system, state.systemCount), style = MaterialTheme.typography.labelSmall) }
                    )
                }

                Box {
                    IconButton(onClick = actions.onOpenSortDropdown) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = state.sortDropdownExpanded,
                        onDismissRequest = actions.onDismissSortDropdown
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.proc_sort_ram)) },
                            onClick = { actions.onSelectSort(ProcessSort.RAM_DESC) },
                            leadingIcon = {
                                if (state.selectedSort == ProcessSort.RAM_DESC) {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.proc_sort_cpu)) },
                            onClick = { actions.onSelectSort(ProcessSort.CPU_DESC) },
                            leadingIcon = {
                                if (state.selectedSort == ProcessSort.CPU_DESC) {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.proc_sort_pid)) },
                            onClick = { actions.onSelectSort(ProcessSort.PID_ASC) },
                            leadingIcon = {
                                if (state.selectedSort == ProcessSort.PID_ASC) {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.proc_sort_name)) },
                            onClick = { actions.onSelectSort(ProcessSort.NAME_ASC) },
                            leadingIcon = {
                                if (state.selectedSort == ProcessSort.NAME_ASC) {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                }
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Main List View
            if (state.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.proc_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (state.errorMessage != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = actions.onRefresh) {
                            Text(stringResource(R.string.btn_retry))
                        }
                    }
                }
            } else if (state.processes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.proc_empty_list),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(
                        items = state.processes,
                        key = { it.pid }
                    ) { item ->
                        ProcessItemCard(
                            item = item,
                            icon = if (item.packageName.isNotBlank()) state.iconCache[item.packageName] else null,
                            onForceStop = { actions.onRequestForceStop(item) },
                            onKill = { actions.onRequestKill(item) }
                        )
                    }
                }
            }
        }
    }

    // Force Stop Dialog
    state.targetAppForForceStop?.let { app ->
        AlertDialog(
            onDismissRequest = actions.onDismissForceStop,
            icon = { Icon(Icons.Filled.Stop, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = {
                Text(stringResource(R.string.proc_dialog_force_stop_title, app.displayName))
            },
            text = {
                Text(stringResource(R.string.proc_dialog_force_stop_msg))
            },
            confirmButton = {
                Button(
                    onClick = actions.onConfirmForceStop,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.proc_btn_force_stop))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissForceStop) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    // Kill PID Dialog
    state.targetProcessForKill?.let { proc ->
        AlertDialog(
            onDismissRequest = actions.onDismissKill,
            icon = { Icon(Icons.Filled.Dangerous, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = {
                Text(stringResource(R.string.proc_dialog_kill_pid_title, proc.displayName, proc.pid))
            },
            text = {
                Text(stringResource(R.string.proc_dialog_kill_pid_msg))
            },
            confirmButton = {
                Button(
                    onClick = actions.onConfirmKill,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.proc_btn_kill))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissKill) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}

@Composable
private fun ProcessItemCard(
    item: ProcessItem,
    icon: ImageBitmap?,
    onForceStop: () -> Unit,
    onKill: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (icon != null) {
                    Image(
                        bitmap = icon,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (item.isUserApp) {
                    Icon(
                        Icons.Filled.Android,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                } else {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            // Main Info
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.processName != item.displayName) {
                    Text(
                        text = item.processName,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(4.dp))

                // Badges & Metrics Row
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // RAM Badge
                    Text(
                        text = item.formattedRam,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    // CPU Badge
                    Text(
                        text = "\u2022  " + stringResource(R.string.proc_badge_cpu, item.formattedCpu),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary
                    )

                    // PID Badge
                    Text(
                        text = "\u2022  " + stringResource(R.string.proc_badge_pid, item.pid),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Quick Actions
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.isUserApp && item.packageName.isNotBlank()) {
                    IconButton(
                        onClick = onForceStop,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.Stop,
                            contentDescription = stringResource(R.string.proc_action_force_stop),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onKill,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.proc_action_kill_pid),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
