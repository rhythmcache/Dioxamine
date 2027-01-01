package io.github.rhythmcache.dioxamine.adb.builtin.reboot

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.AdbViewModel
import io.github.rhythmcache.dioxamine.adb.builtin.AdbActionTile

@Composable
fun RebootTile(
    isConnected: Boolean,
    onClick: () -> Unit
) {
    AdbActionTile(
        title = stringResource(R.string.adb_reboot_tile_title),
        description = stringResource(R.string.adb_reboot_tile_desc),
        icon = Icons.Filled.RestartAlt,
        enabled = isConnected,
        onClick = onClick
    )
}

@Composable
fun RebootScreen(
    vm: AdbViewModel,
    onBack: () -> Unit
) {
    val client = vm.activeClient()
    val activeConn = vm.devices[vm.activeDeviceId]
    val supportsShellV2 = activeConn?.supportsShellV2 ?: true

    val owner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        RebootRoute(
            client = client,
            supportsShellV2 = supportsShellV2,
            onBack = onBack,
        )
    }
}

@Composable
private fun RebootRoute(
    client: AdbClient?,
    supportsShellV2: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val rebootVm: RebootViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return RebootViewModel(
                    initialClient = client,
                    initialSupportsShellV2 = supportsShellV2,
                ) as T
            }
        }
    )
    val state by rebootVm.uiState.collectAsState()

    LaunchedEffect(client, supportsShellV2) {
        rebootVm.updateConnection(client, supportsShellV2)
    }

    LaunchedEffect(rebootVm) {
        rebootVm.events.collect { event ->
            when (event) {
                is RebootUiEvent.ShowExecutingToast -> {
                    val titleText = context.getString(event.titleRes)
                    Toast.makeText(
                        context,
                        context.getString(R.string.adb_reboot_executing, titleText),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val actions = remember(rebootVm, onBack) {
        RebootActions(
            onBack = onBack,
            onRebootClick = rebootVm::executeReboot,
        )
    }

    RebootContent(state = state, actions = actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RebootContent(
    state: RebootUiState,
    actions: RebootActions,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.adb_reboot_tile_title)) },
            navigationIcon = {
                IconButton(onClick = actions.onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null
                    )
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0)
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(state.options, key = { it.id }) { option ->
                val titleText = stringResource(option.titleRes)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            enabled = state.isConnected,
                            onClick = { actions.onRebootClick(option) }
                        ),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = option.icon,
                            contentDescription = null,
                            tint = if (state.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            modifier = Modifier.size(24.dp)
                        )

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.isConnected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(option.descriptionRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.isConnected) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        IconButton(
                            enabled = state.isConnected,
                            onClick = { actions.onRebootClick(option) }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = titleText,
                                tint = if (state.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
