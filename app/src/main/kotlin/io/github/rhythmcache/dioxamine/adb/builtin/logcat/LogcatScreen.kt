package io.github.rhythmcache.dioxamine.adb.builtin.logcat

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun LogcatScreen(
    vm: AdbViewModel,
    onBack: () -> Unit
) {
    val client = vm.activeClient()

    val owner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        LogcatRoute(
            client = client,
            onBack = onBack,
        )
    }
}

@Composable
private fun LogcatRoute(
    client: AdbClient?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val clipboardManager = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val logcatVm: LogcatViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LogcatViewModel(initialClient = client) as T
            }
        }
    )
    val state by logcatVm.uiState.collectAsState(context = Dispatchers.Main.immediate)

    LaunchedEffect(client) {
        logcatVm.updateClient(client)
    }

    LaunchedEffect(logcatVm) {
        logcatVm.events.collect { event ->
            when (event) {
                is LogcatUiEvent.CopyToClipboard -> {
                    val clip = ClipData.newPlainText(event.label, event.text)
                    clipboardManager?.setPrimaryClip(clip)
                    Toast.makeText(
                        context,
                        context.getString(R.string.logcat_logs_copied, event.copiedCount),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                is LogcatUiEvent.ShowToast -> {
                    val message = if (event.arg != null) {
                        context.getString(event.messageRes, event.arg)
                    } else {
                        context.getString(event.messageRes)
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val actions = remember(logcatVm, onBack) {
        LogcatActions(
            onBack = onBack,
            onToggleStreaming = logcatVm::toggleStreaming,
            onCopyFilteredLogs = logcatVm::copyFilteredLogs,
            onOpenClearDialog = logcatVm::openClearDialog,
            onDismissClearDialog = logcatVm::dismissClearDialog,
            onClearScreen = logcatVm::clearScreen,
            onClearDeviceBuffer = logcatVm::clearDeviceBuffer,
            onToggleSearchFilterVisibility = logcatVm::toggleSearchFilterVisibility,
            onSearchQueryChange = logcatVm::onSearchQueryChange,
            onClearSearchQuery = logcatVm::clearSearchQuery,
            onToggleAdvancedFilters = logcatVm::toggleAdvancedFilters,
            onTagFilterChange = logcatVm::onTagFilterChange,
            onPidFilterChange = logcatVm::onPidFilterChange,
            onToggleRegex = logcatVm::toggleRegex,
            onToggleCaseSensitive = logcatVm::toggleCaseSensitive,
            onClearLevelFilters = logcatVm::clearLevelFilters,
            onToggleLevelFilter = logcatVm::toggleLevelFilter,
            onToggleAutoScroll = logcatVm::toggleAutoScroll,
            onSelectEntry = logcatVm::selectEntry,
            onDismissEntryDialog = logcatVm::dismissEntryDialog,
            onCopySelectedEntry = logcatVm::copySelectedEntry,
        )
    }

    LogcatContent(state = state, actions = actions)
}

@Composable
internal fun LogcatContent(
    state: LogcatUiState,
    actions: LogcatActions,
) {
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Auto-scroll to bottom
    LaunchedEffect(state.filteredEntries.size, state.isAutoScroll) {
        if (state.isAutoScroll && state.filteredEntries.isNotEmpty()) {
            listState.scrollToItem(state.filteredEntries.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // --- Top Bar ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = actions.onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.btn_back)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.adb_logcat_tile_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (state.isStreaming) stringResource(R.string.logcat_status_streaming)
                    else stringResource(R.string.logcat_status_paused),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.isStreaming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }

            // Stream / Pause Button
            IconButton(onClick = actions.onToggleStreaming) {
                Icon(
                    imageVector = if (state.isStreaming) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isStreaming) stringResource(R.string.logcat_btn_pause)
                    else stringResource(R.string.logcat_btn_resume),
                    tint = if (state.isStreaming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }

            // Copy Filtered Logs
            IconButton(onClick = actions.onCopyFilteredLogs) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.logcat_btn_copy)
                )
            }

            // Clear Menu Button
            IconButton(onClick = actions.onOpenClearDialog) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.logcat_btn_clear)
                )
            }

            // Toggle Search & Filters Visibility (Drop down arrow)
            IconButton(onClick = actions.onToggleSearchFilterVisibility) {
                Icon(
                    imageVector = if (state.isSearchFilterVisible) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.logcat_btn_toggle_filters),
                    tint = if (state.hasActiveFilters && !state.isSearchFilterVisible) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // --- Search & Filter Bar (Collapsible) ---
        AnimatedVisibility(visible = state.isSearchFilterVisible) {
            Column {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = actions.onSearchQueryChange,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = {
                                Text(
                                    stringResource(R.string.logcat_search_hint),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                            },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = actions.onClearSearchQuery) {
                                            Icon(Icons.Filled.Clear, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    IconButton(onClick = actions.onToggleAdvancedFilters) {
                                        Icon(
                                            imageVector = Icons.Filled.Tune,
                                            contentDescription = null,
                                            tint = if (state.showAdvancedFilters || state.tagFilter.isNotEmpty() || state.pidFilter.isNotEmpty()) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        )

                        // Advanced filters (Tag & PID)
                        AnimatedVisibility(visible = state.showAdvancedFilters) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = state.tagFilter,
                                    onValueChange = actions.onTagFilterChange,
                                    modifier = Modifier.weight(1f),
                                    label = { Text(stringResource(R.string.logcat_filter_tag_hint)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                OutlinedTextField(
                                    value = state.pidFilter,
                                    onValueChange = actions.onPidFilterChange,
                                    modifier = Modifier.weight(0.7f),
                                    label = { Text(stringResource(R.string.logcat_filter_pid_hint)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // --- Chips Row (Search modifiers + Log Level chips) ---
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Regex Toggle Chip
                            FilterChip(
                                selected = state.isRegex,
                                onClick = actions.onToggleRegex,
                                label = { Text(".*", fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                                shape = RoundedCornerShape(8.dp)
                            )

                            // Case-Sensitive Toggle Chip
                            FilterChip(
                                selected = state.isCaseSensitive,
                                onClick = actions.onToggleCaseSensitive,
                                label = { Text("Aa", fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                                shape = RoundedCornerShape(8.dp)
                            )

                            Box(
                                modifier = Modifier
                                    .height(20.dp)
                                    .width(1.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            )

                            // Log Level Chips (Multi-select)
                            FilterChip(
                                selected = state.selectedLevels.isEmpty(),
                                onClick = actions.onClearLevelFilters,
                                label = { Text(stringResource(R.string.logcat_filter_all), fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                shape = RoundedCornerShape(8.dp)
                            )

                            LogLevel.entries.forEach { level ->
                                val isSelected = level in state.selectedLevels
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { actions.onToggleLevelFilter(level) },
                                    label = {
                                        Text(
                                            level.label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else level.color
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = level.color
                                    ),
                                    shape = RoundedCornerShape(8.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }

        // --- Log Output LazyColumn ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
        ) {
            if (state.filteredEntries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (!state.hasAnyEntries) stringResource(R.string.logcat_empty_waiting)
                        else stringResource(R.string.logcat_empty_filtered),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(state.filteredEntries, key = { it.id }) { entry ->
                        LogcatRow(
                            entry = entry,
                            onClick = { actions.onSelectEntry(entry) }
                        )
                    }
                }
            }

            // Auto-scroll toggle badge
            FloatingActionButton(
                onClick = {
                    val willEnable = !state.isAutoScroll
                    actions.onToggleAutoScroll()
                    if (willEnable && state.filteredEntries.isNotEmpty()) {
                        coroutineScope.launch {
                            listState.scrollToItem(state.filteredEntries.size - 1)
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .size(40.dp),
                shape = RoundedCornerShape(12.dp),
                containerColor = if (state.isAutoScroll) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.logcat_btn_autoscroll),
                    tint = if (state.isAutoScroll) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // --- Entry Detail Dialog ---
    state.selectedEntry?.let { entry ->
        AlertDialog(
            shape = RoundedCornerShape(16.dp),
            onDismissRequest = actions.onDismissEntryDialog,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = entry.level.color,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(
                            text = " ${entry.level.name} ",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = entry.tag.ifEmpty { stringResource(R.string.adb_logcat_tile_title) },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 350.dp)
                ) {
                    if (entry.timestamp.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.logcat_detail_time, entry.timestamp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (entry.pid.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.logcat_detail_pid_tid, entry.pid, entry.tid),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(8.dp))
                    SelectionContainerText(text = entry.message)
                }
            },
            confirmButton = {
                Button(
                    onClick = { actions.onCopySelectedEntry(entry) },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.logcat_btn_copy))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = actions.onDismissEntryDialog,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.cd_close))
                }
            }
        )
    }

    // --- Clear Dialog ---
    if (state.showClearDialog) {
        AlertDialog(
            shape = RoundedCornerShape(16.dp),
            onDismissRequest = actions.onDismissClearDialog,
            title = { Text(stringResource(R.string.logcat_btn_clear)) },
            text = {
                Text(stringResource(R.string.logcat_clear_dialog_msg))
            },
            confirmButton = {
                Button(
                    onClick = actions.onClearScreen,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.logcat_clear_screen))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = actions.onClearDeviceBuffer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.logcat_clear_device_buffer))
                }
            }
        )
    }
}

@Composable
fun LogcatRow(
    entry: LogcatEntry,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Level Pill
        Surface(
            color = entry.level.color,
            shape = RoundedCornerShape(3.dp),
            modifier = Modifier
                .padding(top = 2.dp, end = 6.dp)
                .width(18.dp)
        ) {
            Text(
                text = entry.level.label,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.wrapContentWidth(Alignment.CenterHorizontally)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            if (entry.tag.isNotEmpty() || entry.timestamp.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (entry.tag.isNotEmpty()) {
                        Text(
                            text = entry.tag,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = entry.level.color,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    if (entry.pid.isNotEmpty()) {
                        Text(
                            text = "${entry.pid}/${entry.tid}",
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                }
            }

            Text(
                text = entry.message,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = if (entry.level == LogLevel.ERROR || entry.level == LogLevel.FATAL) entry.level.color
                else MaterialTheme.colorScheme.onSurface,
                lineHeight = 14.sp
            )
        }
    }
}

@Composable
fun SelectionContainerText(text: String) {
    androidx.compose.foundation.text.selection.SelectionContainer {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
