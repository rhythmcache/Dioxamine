package io.github.rhythmcache.dioxamine.adb.builtin.screencap

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import kotlinx.coroutines.Dispatchers

@Composable
fun ScreencapTile(
    isConnected: Boolean,
    onClick: () -> Unit
) {
    AdbActionTile(
        title = stringResource(R.string.adb_screenshot_tile_title),
        description = stringResource(R.string.adb_screenshot_tile_desc),
        icon = Icons.Filled.PhotoCamera,
        enabled = isConnected,
        onClick = onClick
    )
}

@Composable
fun ScreencapScreen(
    vm: AdbViewModel,
    onBack: () -> Unit
) {
    val client = vm.activeClient()

    val owner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        ScreencapRoute(
            client = client,
            onBack = onBack,
        )
    }
}

@Composable
private fun ScreencapRoute(
    client: AdbClient?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val screencapVm: ScreencapViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ScreencapViewModel(initialClient = client) as T
            }
        }
    )
    val state by screencapVm.uiState.collectAsState(context = Dispatchers.Main.immediate)

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri: Uri? ->
        if (uri != null) {
            screencapVm.saveToUri(uri, context.contentResolver)
        }
    }

    LaunchedEffect(client) {
        screencapVm.updateClient(client)
    }

    LaunchedEffect(screencapVm) {
        screencapVm.events.collect { event ->
            when (event) {
                is ScreencapUiEvent.LaunchSavePicker -> {
                    saveLauncher.launch(event.suggestedFileName)
                }
                is ScreencapUiEvent.ShowToast -> {
                    val text = event.rawMessage ?: context.getString(event.messageRes)
                    val duration = if (event.isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                    Toast.makeText(context, text, duration).show()
                }
            }
        }
    }

    val actions = remember(screencapVm, onBack) {
        ScreencapActions(
            onBack = onBack,
            onCapture = screencapVm::captureScreenshot,
            onSaveClick = screencapVm::requestSave,
        )
    }

    ScreencapContent(state = state, actions = actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScreencapContent(
    state: ScreencapUiState,
    actions: ScreencapActions,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.adb_screenshot_tile_title)) },
            navigationIcon = {
                IconButton(onClick = actions.onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null
                    )
                }
            },
            actions = {
                if (state.canSave && !state.isCapturing) {
                    IconButton(onClick = actions.onSaveClick) {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = stringResource(R.string.adb_screenshot_save_btn)
                        )
                    }
                }
                IconButton(
                    enabled = state.isConnected && !state.isCapturing,
                    onClick = actions.onCapture
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.adb_screenshot_take_btn)
                    )
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0)
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                state.isCapturing -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.adb_screenshot_capturing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                state.errorMessage != null -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.adb_screenshot_failed, state.errorMessage),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = actions.onCapture) {
                            Text(stringResource(R.string.fastboot_retry))
                        }
                    }
                }
                state.imageBitmap != null -> {
                    Card(
                        modifier = Modifier.fillMaxSize(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = state.imageBitmap,
                                contentDescription = stringResource(R.string.adb_screenshot_tile_title),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        }
                    }
                }
                else -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Filled.PhotoCamera,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.adb_screenshot_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
