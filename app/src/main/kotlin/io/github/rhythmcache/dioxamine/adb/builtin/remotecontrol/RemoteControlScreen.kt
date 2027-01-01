package io.github.rhythmcache.dioxamine.adb.builtin.remotecontrol

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
fun RemoteControlScreen(
    vm: AdbViewModel,
    onBack: () -> Unit,
    onOpenTouchpad: (() -> Unit)? = null
) {
    val client = vm.activeClient()

    val owner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        RemoteControlRoute(
            client = client,
            onBack = onBack,
            onOpenTouchpad = onOpenTouchpad,
        )
    }
}

@Composable
private fun RemoteControlRoute(
    client: AdbClient?,
    onBack: () -> Unit,
    onOpenTouchpad: (() -> Unit)?,
) {
    val context = LocalContext.current
    val remoteVm: RemoteControlViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return RemoteControlViewModel(initialClient = client) as T
            }
        }
    )
    val state by remoteVm.uiState.collectAsState(context = Dispatchers.Main.immediate)

    LaunchedEffect(client) {
        remoteVm.updateClient(client)
    }

    LaunchedEffect(remoteVm) {
        remoteVm.events.collect { event ->
            when (event) {
                is RemoteControlUiEvent.ShowToast -> {
                    Toast.makeText(
                        context,
                        context.getString(event.messageRes),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val actions = remember(remoteVm, onBack, onOpenTouchpad) {
        RemoteControlActions(
            onBack = onBack,
            onOpenTouchpad = onOpenTouchpad,
            onOpenModeDropdown = remoteVm::openModeDropdown,
            onDismissModeDropdown = remoteVm::dismissModeDropdown,
            onSelectTvMode = remoteVm::selectTvMode,
            onSendKeyEvent = remoteVm::sendKeyEvent,
            onTextInputChange = remoteVm::onTextInputChange,
            onSendText = remoteVm::sendText,
            onToggleNumPad = remoteVm::toggleNumPad,
        )
    }

    RemoteControlContent(state = state, actions = actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteControlContent(
    state: RemoteControlUiState,
    actions: RemoteControlActions,
) {
    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            title = {
                Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = actions.onOpenModeDropdown)
                            .padding(vertical = 4.dp, horizontal = 4.dp)
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.remote_control_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (state.dropdownExpanded) Icons.Filled.ArrowDropUp else Icons.Filled.ArrowDropDown,
                                    contentDescription = stringResource(R.string.cd_select_mode)
                                )
                            }
                            Text(
                                text = when {
                                    !state.isConnected -> stringResource(R.string.adb_misc_not_connected)
                                    state.isDetecting -> stringResource(R.string.remote_detecting_device)
                                    state.effectiveIsTv -> stringResource(
                                        if (state.isTvDetected) R.string.remote_mode_tv_detected else R.string.remote_mode_tv
                                    )
                                    else -> stringResource(
                                        if (!state.isTvDetected) R.string.remote_mode_standard_detected else R.string.remote_mode_standard
                                    )
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.effectiveIsTv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = state.dropdownExpanded,
                        onDismissRequest = actions.onDismissModeDropdown
                    ) {
                        val tvLabel = stringResource(if (state.isTvDetected) R.string.remote_mode_tv_detected else R.string.remote_mode_tv)
                        val standardLabel = stringResource(if (!state.isTvDetected) R.string.remote_mode_standard_detected else R.string.remote_mode_standard)

                        DropdownMenuItem(
                            text = {
                                Text(
                                    tvLabel,
                                    fontWeight = if (state.effectiveIsTv) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = { actions.onSelectTvMode(true) },
                            leadingIcon = {
                                if (state.effectiveIsTv) {
                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    standardLabel,
                                    fontWeight = if (!state.effectiveIsTv) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = { actions.onSelectTvMode(false) },
                            leadingIcon = {
                                if (!state.effectiveIsTv) {
                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        )
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = actions.onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            },
            actions = {
                if (actions.onOpenTouchpad != null) {
                    IconButton(onClick = actions.onOpenTouchpad) {
                        Icon(
                            imageVector = Icons.Filled.Mouse,
                            contentDescription = stringResource(R.string.cd_open_touchpad),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Power & Volume Row
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RemoteIconButton(
                        icon = Icons.Filled.PowerSettingsNew,
                        contentDescription = stringResource(R.string.cd_power),
                        tint = MaterialTheme.colorScheme.error,
                        onClick = { actions.onSendKeyEvent(26) } // KEYCODE_POWER
                    )
                    RemoteIconButton(
                        icon = Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = stringResource(R.string.cd_mute),
                        onClick = { actions.onSendKeyEvent(164) } // KEYCODE_VOLUME_MUTE
                    )
                    RemoteIconButton(
                        icon = Icons.AutoMirrored.Filled.VolumeDown,
                        contentDescription = stringResource(R.string.cd_volume_down),
                        onClick = { actions.onSendKeyEvent(25) } // KEYCODE_VOLUME_DOWN
                    )
                    RemoteIconButton(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = stringResource(R.string.cd_volume_up),
                        onClick = { actions.onSendKeyEvent(24) } // KEYCODE_VOLUME_UP
                    )
                }
            }

            // D-Pad Directional Pad
            Card(
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                modifier = Modifier.size(240.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    // D-Pad Up
                    IconButton(
                        onClick = { actions.onSendKeyEvent(19) }, // KEYCODE_DPAD_UP
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .size(56.dp)
                    ) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.cd_nav_up), modifier = Modifier.size(36.dp))
                    }

                    // D-Pad Down
                    IconButton(
                        onClick = { actions.onSendKeyEvent(20) }, // KEYCODE_DPAD_DOWN
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .size(56.dp)
                    ) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.cd_nav_down), modifier = Modifier.size(36.dp))
                    }

                    // D-Pad Left
                    IconButton(
                        onClick = { actions.onSendKeyEvent(21) }, // KEYCODE_DPAD_LEFT
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 12.dp)
                            .size(56.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.cd_nav_left), modifier = Modifier.size(36.dp))
                    }

                    // D-Pad Right
                    IconButton(
                        onClick = { actions.onSendKeyEvent(22) }, // KEYCODE_DPAD_RIGHT
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 12.dp)
                            .size(56.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.cd_nav_right), modifier = Modifier.size(36.dp))
                    }

                    // D-Pad Center (OK / Select)
                    Surface(
                        onClick = { actions.onSendKeyEvent(23) }, // KEYCODE_DPAD_CENTER
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(72.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.btn_ok),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }

            // Navigation Buttons Row (Back, Home, Recents, Menu)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RemoteIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_nav_back),
                        onClick = { actions.onSendKeyEvent(4) } // KEYCODE_BACK
                    )
                    RemoteIconButton(
                        icon = Icons.Filled.RadioButtonUnchecked,
                        contentDescription = stringResource(R.string.cd_nav_home),
                        onClick = { actions.onSendKeyEvent(3) } // KEYCODE_HOME
                    )
                    RemoteIconButton(
                        icon = Icons.Filled.CropSquare,
                        contentDescription = stringResource(R.string.cd_nav_recents),
                        onClick = { actions.onSendKeyEvent(187) } // KEYCODE_APP_SWITCH
                    )
                    RemoteIconButton(
                        icon = Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.cd_nav_menu),
                        onClick = { actions.onSendKeyEvent(82) } // KEYCODE_MENU
                    )
                }
            }

            // Android TV Specific Controls Section (Media & TV Controls)
            AnimatedVisibility(
                visible = state.effectiveIsTv,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // TV Special Actions Row
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                stringResource(R.string.remote_section_tv_controls),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                RemoteActionButton(label = stringResource(R.string.remote_tv_guide), icon = Icons.AutoMirrored.Filled.List) { actions.onSendKeyEvent(172) } // KEYCODE_GUIDE
                                RemoteActionButton(label = stringResource(R.string.remote_tv_input), icon = Icons.AutoMirrored.Filled.Input) { actions.onSendKeyEvent(178) } // KEYCODE_TV_INPUT
                                RemoteActionButton(label = stringResource(R.string.remote_tv_ch_up), icon = Icons.Filled.ExpandLess) { actions.onSendKeyEvent(166) } // KEYCODE_CHANNEL_UP
                                RemoteActionButton(label = stringResource(R.string.remote_tv_ch_down), icon = Icons.Filled.ExpandMore) { actions.onSendKeyEvent(167) } // KEYCODE_CHANNEL_DOWN
                                RemoteActionButton(label = stringResource(R.string.remote_tv_search), icon = Icons.Filled.Search) { actions.onSendKeyEvent(84) } // KEYCODE_SEARCH
                            }
                        }
                    }

                    // Media Playback Controls
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.remote_media_controls), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                RemoteIconButton(icon = Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.cd_previous)) { actions.onSendKeyEvent(88) }
                                RemoteIconButton(icon = Icons.Filled.FastRewind, contentDescription = stringResource(R.string.cd_rewind)) { actions.onSendKeyEvent(89) }
                                RemoteIconButton(icon = Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.cd_play_pause), tint = MaterialTheme.colorScheme.primary) { actions.onSendKeyEvent(85) }
                                RemoteIconButton(icon = Icons.Filled.FastForward, contentDescription = stringResource(R.string.cd_fast_forward)) { actions.onSendKeyEvent(90) }
                                RemoteIconButton(icon = Icons.Filled.SkipNext, contentDescription = stringResource(R.string.cd_next)) { actions.onSendKeyEvent(87) }
                            }
                        }
                    }
                }
            }

            // Minimalist Input Injection Bar
            RemoteInputBar(
                value = state.textInput,
                onValueChange = actions.onTextInputChange,
                onSendText = actions.onSendText,
                showNumPad = state.showNumPad,
                onToggleNumPad = actions.onToggleNumPad
            )

            // Numeric Pad Drawer (0-9 keycodes)
            AnimatedVisibility(visible = state.showNumPad) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.remote_numeric_keypad), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        val rows = listOf(
                            listOf(7 to 14, 8 to 15, 9 to 16),
                            listOf(4 to 11, 5 to 12, 6 to 13),
                            listOf(1 to 8, 2 to 9, 3 to 10),
                            listOf(0 to 7)
                        )
                        for (row in rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                for ((num, keyCode) in row) {
                                    OutlinedButton(
                                        onClick = { actions.onSendKeyEvent(keyCode) },
                                        modifier = Modifier.size(56.dp),
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(0.dp)
                                    ) {
                                        Text(num.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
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
private fun RemoteInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSendText: () -> Unit,
    showNumPad: Boolean,
    onToggleNumPad: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused },
        placeholder = {
            Text(
                text = stringResource(R.string.remote_text_placeholder),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Keyboard,
                contentDescription = stringResource(R.string.cd_keyboard),
                tint = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value.isNotEmpty()) {
                    IconButton(onClick = onSendText) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.cd_send_text),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(onClick = onToggleNumPad) {
                    Icon(
                        imageVector = Icons.Filled.Dialpad,
                        contentDescription = stringResource(R.string.cd_toggle_numpad),
                        tint = if (showNumPad) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSendText() }),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = Color.Transparent
        )
    )
}

@Composable
private fun RemoteIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun RemoteActionButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}
