package io.github.rhythmcache.dioxamine.scrcpy

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.builtin.touchpad.HidKeyCodes
import io.github.rhythmcache.dioxamine.adb.builtin.touchpad.VirtualKeyboardHelper
import io.github.rhythmcache.dioxamine.core.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun VideoSourceSettings(
    config: ScrcpyConfig,
    isMirroring: Boolean,
    supportsCamera: Boolean,
    supportsVirtual: Boolean,
    apiLevel: Int,
    onConfigChange: (ScrcpyConfig) -> Unit
) {
    Text(stringResource(R.string.section_video_source), style = MaterialTheme.typography.labelMedium)
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(
            stringResource(R.string.video_source_screen) to "display",
            stringResource(R.string.video_source_camera) to "camera",
            stringResource(R.string.video_source_virtual) to "virtual"
        ).forEach { (label, value) ->
            val isCamera = value == "camera"
            val isVirtual = value == "virtual"
            val isSupported = (!isCamera || supportsCamera) && (!isVirtual || supportsVirtual)
            FilterChip(
                selected = config.videoSource == value,
                onClick = {
                    if (isSupported) {
                        onConfigChange(
                            config.copy(
                                videoSource = value,
                                maxSize = if (value == "camera" && config.maxSize == 0) 1080 else config.maxSize
                            )
                        )
                    }
                },
                enabled = !isMirroring && isSupported,
                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
            )
        }
    }
    if (!supportsCamera) {
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.camera_source_subtitle_req, apiLevel),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    if (!supportsVirtual) {
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.virtual_source_subtitle_req, apiLevel),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun CameraSettings(
    config: ScrcpyConfig,
    isMirroring: Boolean,
    discoveredCameras: List<CameraDevice>,
    discoveryState: DiscoveryState,
    onRefreshCameras: () -> Unit = {},
    onConfigChange: (ScrcpyConfig) -> Unit
) {
    if (config.videoSource != "camera") return

    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.section_camera), style = MaterialTheme.typography.labelMedium)
        if (!isMirroring && discoveryState != DiscoveryState.LOADING) {
            IconButton(
                onClick = onRefreshCameras,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.btn_refresh),
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))

    when (discoveryState) {
        DiscoveryState.LOADING -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.camera_discovering), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.TIMED_OUT -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.camera_discovery_timed_out),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.FAILED -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.camera_discovery_failed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.EMPTY -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.camera_no_cameras_found),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.IDLE, DiscoveryState.SUCCESS -> {
            // No banner to display
        }
    }

    if (discoveredCameras.isNotEmpty()) {
        Text(stringResource(R.string.camera_selector), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            discoveredCameras.forEach { cam ->
                val label = stringResource(R.string.camera_label_format, cam.id, cam.facing)
                FilterChip(
                    selected = config.cameraId == cam.id || (config.cameraId == null && config.cameraFacing == cam.facing),
                    onClick = {
                        onConfigChange(
                            config.copy(
                                cameraId = cam.id,
                                cameraFacing = cam.facing
                            )
                        )
                    },
                    enabled = !isMirroring,
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        val activeCam = discoveredCameras.find { it.id == config.cameraId } ?: discoveredCameras.find { it.facing == config.cameraFacing } ?: discoveredCameras.first()

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.camera_resolution), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val allSizes = (activeCam.standardSizes + activeCam.highSpeedOptions.map { it.resolution }).distinct()
            allSizes.forEach { sizeStr ->
                FilterChip(
                    selected = config.cameraSize == sizeStr,
                    onClick = {
                        onConfigChange(config.copy(cameraSize = sizeStr))
                    },
                    enabled = !isMirroring,
                    label = { Text(sizeStr, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.camera_frame_rate), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val highSpeedForSize = activeCam.highSpeedOptions.find { it.resolution == config.cameraSize }
            val availableFps = if (highSpeedForSize != null) {
                (activeCam.fpsRange + highSpeedForSize.fpsList).distinct().sortedDescending()
            } else if (activeCam.fpsRange.isNotEmpty()) {
                activeCam.fpsRange.sortedDescending()
            } else {
                listOf(60, 30, 15)
            }

            availableFps.forEach { fps ->
                FilterChip(
                    selected = config.cameraFps == fps,
                    onClick = {
                        val isHighSpeed = fps >= 120
                        onConfigChange(
                            config.copy(
                                cameraFps = fps,
                                cameraHighSpeed = isHighSpeed,
                                videoCodec = if (isHighSpeed) "h264" else config.videoCodec
                            )
                        )
                    },
                    enabled = !isMirroring,
                    label = { Text(stringResource(R.string.label_fps_format, fps), style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                stringResource(R.string.camera_facing_back) to "back",
                stringResource(R.string.camera_facing_front) to "front",
                stringResource(R.string.camera_facing_external) to "external"
            ).forEach { (label, value) ->
                FilterChip(
                    selected = config.cameraFacing == value,
                    onClick = { onConfigChange(config.copy(cameraFacing = value, cameraId = null)) },
                    enabled = !isMirroring,
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
    }
}

@Composable
private fun VirtualScreenSettings(
    config: ScrcpyConfig,
    isMirroring: Boolean,
    discoveredApps: List<ScrcpyApp>,
    discoveryState: DiscoveryState,
    onRefreshApps: () -> Unit = {},
    allowCustomValues: Boolean,
    customDpis: List<Int>,
    onConfigChange: (ScrcpyConfig) -> Unit,
    onOpenAddDialog: (AddCustomDialogType) -> Unit
) {
    if (config.videoSource != "virtual") return

    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.section_virtual_screen), style = MaterialTheme.typography.labelMedium)
        if (!isMirroring && discoveryState != DiscoveryState.LOADING) {
            IconButton(
                onClick = onRefreshApps,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.btn_refresh),
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))

    when (discoveryState) {
        DiscoveryState.LOADING -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.virtual_screen_discovering),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.TIMED_OUT -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.virtual_screen_discovery_timed_out),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.FAILED -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.virtual_screen_discovery_failed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.EMPTY -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.virtual_screen_no_apps_found),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        DiscoveryState.IDLE, DiscoveryState.SUCCESS -> {
            // No banner to display
        }
    }

    Text(stringResource(R.string.virtual_screen_dpi), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            selected = config.newDisplayDpi == null,
            onClick = { onConfigChange(config.copy(newDisplayDpi = null)) },
            enabled = !isMirroring,
            label = { Text(stringResource(R.string.virtual_screen_dpi_auto), style = MaterialTheme.typography.labelSmall) }
        )
        val defaultDpis = listOf(160, 240, 320, 420, 480)
        defaultDpis.forEach { dpi ->
            FilterChip(
                selected = config.newDisplayDpi == dpi,
                onClick = { onConfigChange(config.copy(newDisplayDpi = dpi)) },
                enabled = !isMirroring,
                label = { Text(stringResource(R.string.virtual_screen_dpi_format, dpi), style = MaterialTheme.typography.labelSmall) }
            )
        }
        if (allowCustomValues) {
            customDpis.forEach { dpi ->
                FilterChip(
                    selected = config.newDisplayDpi == dpi,
                    onClick = { onConfigChange(config.copy(newDisplayDpi = dpi)) },
                    enabled = !isMirroring,
                    label = { Text(stringResource(R.string.virtual_screen_dpi_format, dpi), style = MaterialTheme.typography.labelSmall) }
                )
            }
            FilterChip(
                selected = false,
                onClick = { onOpenAddDialog(AddCustomDialogType.DPI) },
                enabled = !isMirroring,
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.label_add_chip), style = MaterialTheme.typography.labelSmall)
                    }
                }
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.virtual_screen_app), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))

    var showAppPicker by remember { mutableStateOf(false) }

    val selectedApp = discoveredApps.find { it.packageName == config.newDisplayApp }
    val displayAppName = when {
        config.newDisplayApp == null -> stringResource(R.string.virtual_screen_default_launcher)
        selectedApp != null -> selectedApp.name
        else -> config.newDisplayApp
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isMirroring) { showAppPicker = true }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Filled.Android,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = displayAppName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (config.newDisplayApp != null) {
                        Text(
                            text = config.newDisplayApp,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showAppPicker) {
        AppPickerDialog(
            currentPackage = config.newDisplayApp,
            apps = discoveredApps,
            onDismiss = { showAppPicker = false },
            onSelect = { appPackage ->
                onConfigChange(config.copy(newDisplayApp = appPackage))
                showAppPicker = false
            }
        )
    }
}

@Composable
private fun AppPickerDialog(
    currentPackage: String?,
    apps: List<ScrcpyApp>,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val trimmedQuery = searchQuery.trim()
    val isCustomPackage = trimmedQuery.isNotBlank() &&
            ScrcpyAppParser.validPkgRegex.matches(trimmedQuery) &&
            apps.none { it.packageName.equals(trimmedQuery, ignoreCase = true) }

    val filteredApps = remember(searchQuery, apps) {
        if (searchQuery.isBlank()) {
            apps
        } else {
            val q = searchQuery.trim().lowercase()
            apps.filter {
                it.name.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
    }

    val userApps = remember(filteredApps) { filteredApps.filter { !it.isSystem } }
    val systemApps = remember(filteredApps) { filteredApps.filter { it.isSystem } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.virtual_screen_select_app), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.virtual_screen_search_apps)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(null) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (currentPackage == null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.virtual_screen_default_launcher),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (currentPackage == null) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    }

                    if (isCustomPackage) {
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(trimmedQuery) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (currentPackage == trimmedQuery) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.virtual_screen_use_custom_package),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = trimmedQuery,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (currentPackage == trimmedQuery) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }

                    if (apps.isEmpty() && searchQuery.isBlank()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    stringResource(R.string.virtual_screen_empty_entry_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (filteredApps.isEmpty() && !isCustomPackage && searchQuery.isNotBlank()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    stringResource(R.string.virtual_screen_no_apps_found),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (userApps.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.virtual_screen_user_apps),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                        }
                        items(userApps, key = { it.packageName }) { app ->
                            AppPickerRow(
                                app = app,
                                isSelected = currentPackage == app.packageName,
                                onClick = { onSelect(app.packageName) }
                            )
                        }
                    }

                    if (systemApps.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.virtual_screen_system_apps),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                        }
                        items(systemApps, key = { it.packageName }) { app ->
                            AppPickerRow(
                                app = app,
                                isSelected = currentPackage == app.packageName,
                                onClick = { onSelect(app.packageName) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}

@Composable
private fun AppPickerRow(
    app: ScrcpyApp,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun VideoSettings(
    config: ScrcpyConfig,
    isMirroring: Boolean,
    supportsAudio: Boolean,
    supportsCamera: Boolean,
    supportsVirtual: Boolean,
    apiLevel: Int,
    allowCustomValues: Boolean,
    customMaxSizes: List<Int>,
    customFps: List<Int>,
    customBitrates: List<Int>,
    customDpis: List<Int>,
    discoveredCameras: List<CameraDevice>,
    cameraDiscoveryState: DiscoveryState,
    discoveredApps: List<ScrcpyApp>,
    appDiscoveryState: DiscoveryState,
    onRefreshCameras: () -> Unit = {},
    onRefreshApps: () -> Unit = {},
    onConfigChange: (ScrcpyConfig) -> Unit,
    onOpenAddDialog: (AddCustomDialogType) -> Unit
) {
    Text(stringResource(R.string.section_video), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.video_enable_title), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.video_enable_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = config.videoEnabled,
            onCheckedChange = { isChecked ->
                val newConfig = if (!isChecked && supportsAudio && !config.audioEnabled) {
                    config.copy(videoEnabled = false, audioEnabled = true)
                } else {
                    config.copy(videoEnabled = isChecked)
                }
                onConfigChange(newConfig)
            },
            enabled = !isMirroring
        )
    }

    if (!config.videoEnabled) return

    Spacer(Modifier.height(8.dp))

    VideoSourceSettings(
        config = config,
        isMirroring = isMirroring,
        supportsCamera = supportsCamera,
        supportsVirtual = supportsVirtual,
        apiLevel = apiLevel,
        onConfigChange = onConfigChange
    )

    CameraSettings(
        config = config,
        isMirroring = isMirroring,
        discoveredCameras = discoveredCameras,
        discoveryState = cameraDiscoveryState,
        onRefreshCameras = onRefreshCameras,
        onConfigChange = onConfigChange
    )

    VirtualScreenSettings(
        config = config,
        isMirroring = isMirroring,
        discoveredApps = discoveredApps,
        discoveryState = appDiscoveryState,
        onRefreshApps = onRefreshApps,
        allowCustomValues = allowCustomValues,
        customDpis = customDpis,
        onConfigChange = onConfigChange,
        onOpenAddDialog = onOpenAddDialog
    )

    if (config.videoSource != "camera") {
        Text(stringResource(R.string.label_resolution), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val defaultResolutions = listOf(
                stringResource(R.string.res_1080p) to 1080,
                stringResource(R.string.res_720p) to 720,
                stringResource(R.string.res_480p) to 480,
                stringResource(R.string.res_auto) to 0
            )
            defaultResolutions.forEach { (label, value) ->
                FilterChip(
                    selected = config.maxSize == value,
                    onClick = { onConfigChange(config.copy(maxSize = value)) },
                    enabled = !isMirroring,
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
            if (allowCustomValues) {
                customMaxSizes.forEach { customVal ->
                    FilterChip(
                        selected = config.maxSize == customVal,
                        onClick = { onConfigChange(config.copy(maxSize = customVal)) },
                        enabled = !isMirroring,
                        label = { Text("${customVal}p", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { onOpenAddDialog(AddCustomDialogType.MAX_SIZE) },
                    enabled = !isMirroring,
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(stringResource(R.string.label_add_chip), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.label_frame_rate), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val defaultFps = listOf(60, 30, 15)
            defaultFps.forEach { fps ->
                FilterChip(
                    selected = config.maxFps == fps,
                    onClick = { onConfigChange(config.copy(maxFps = fps)) },
                    enabled = !isMirroring,
                    label = { Text(stringResource(R.string.label_fps_format, fps), style = MaterialTheme.typography.labelSmall) }
                )
            }
            if (allowCustomValues) {
                customFps.forEach { customVal ->
                    FilterChip(
                        selected = config.maxFps == customVal,
                        onClick = { onConfigChange(config.copy(maxFps = customVal)) },
                        enabled = !isMirroring,
                        label = { Text(stringResource(R.string.label_fps_format, customVal), style = MaterialTheme.typography.labelSmall) }
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { onOpenAddDialog(AddCustomDialogType.FPS) },
                    enabled = !isMirroring,
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(stringResource(R.string.label_add_chip), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    Text(stringResource(R.string.label_bitrate), style = MaterialTheme.typography.labelMedium)
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(8, 4, 2).forEach { mbps ->
            FilterChip(
                selected = config.bitRateMbps == mbps,
                onClick = { onConfigChange(config.copy(bitRateMbps = mbps)) },
                enabled = !isMirroring,
                label = { Text(stringResource(R.string.label_mbps_format, mbps), style = MaterialTheme.typography.labelSmall) }
            )
        }
        if (allowCustomValues) {
            customBitrates.forEach { customVal ->
                FilterChip(
                    selected = config.bitRateMbps == customVal,
                    onClick = { onConfigChange(config.copy(bitRateMbps = customVal)) },
                    enabled = !isMirroring,
                    label = { Text(stringResource(R.string.label_mbps_format, customVal), style = MaterialTheme.typography.labelSmall) }
                )
            }
            FilterChip(
                selected = false,
                onClick = { onOpenAddDialog(AddCustomDialogType.BITRATE) },
                enabled = !isMirroring,
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.label_add_chip), style = MaterialTheme.typography.labelSmall)
                    }
                }
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.label_codec), style = MaterialTheme.typography.labelMedium)
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(
            stringResource(R.string.codec_h264) to "h264",
            stringResource(R.string.codec_h265) to "h265",
            stringResource(R.string.codec_av1) to "av1",
            stringResource(R.string.codec_vp8) to "vp8",
            stringResource(R.string.codec_vp9) to "vp9"
        ).forEach { (label, value) ->
            val isEnabled = !isMirroring && (!config.cameraHighSpeed || value == "h264")
            FilterChip(
                selected = config.videoCodec == value,
                onClick = { onConfigChange(config.copy(videoCodec = value)) },
                enabled = isEnabled,
                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
            )
        }
    }
    if (config.videoCodec in listOf("av1", "vp8", "vp9")) {
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.scrcpy_recording_codec_warning),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error
        )
    }

    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.label_orientation), style = MaterialTheme.typography.labelMedium)
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf(
            stringResource(R.string.orient_normal) to "0",
            stringResource(R.string.orient_90) to "90",
            stringResource(R.string.orient_180) to "180",
            stringResource(R.string.orient_270) to "270",
            stringResource(R.string.orient_flip_0) to "flip0",
            stringResource(R.string.orient_flip_90) to "flip90",
            stringResource(R.string.orient_flip_180) to "flip180",
            stringResource(R.string.orient_flip_270) to "flip270"
        ).forEach { (label, value) ->
            FilterChip(
                selected = config.captureOrientation == value || (config.captureOrientation == null && value == "0"),
                onClick = { onConfigChange(config.copy(captureOrientation = if (value == "0") null else value)) },
                enabled = !isMirroring,
                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
            )
        }
    }
}

@Composable
internal fun AudioSettings(
    config: ScrcpyConfig,
    isMirroring: Boolean,
    supportsAudio: Boolean,
    apiLevel: Int,
    allowCustomValues: Boolean,
    customAudioBitrates: List<Int>,
    onConfigChange: (ScrcpyConfig) -> Unit,
    onOpenAddDialog: (AddCustomDialogType) -> Unit
) {
    Text(stringResource(R.string.section_audio), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.audio_enable_title), style = MaterialTheme.typography.bodyMedium)
            Text(
                if (supportsAudio) stringResource(R.string.audio_enable_subtitle_ok)
                else stringResource(R.string.audio_enable_subtitle_req, apiLevel),
                style = MaterialTheme.typography.labelSmall,
                color = if (supportsAudio) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
            )
        }
        Switch(
            checked = config.audioEnabled && supportsAudio,
            onCheckedChange = { onConfigChange(config.copy(audioEnabled = it)) },
            enabled = supportsAudio && !isMirroring
        )
    }

    if (config.audioEnabled && supportsAudio) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.label_audio_source), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                stringResource(R.string.audio_source_device) to "output",
                stringResource(R.string.audio_source_mic) to "mic"
            ).forEach { (label, value) ->
                FilterChip(
                    selected = config.effectiveAudioSource() == value ||
                        (value == "output" && config.effectiveAudioSource() == "playback"),
                    onClick = { onConfigChange(config.copy(audioSource = value, audioSourceExplicit = true)) },
                    enabled = !isMirroring,
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.label_audio_format), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                stringResource(R.string.codec_opus) to "opus",
                stringResource(R.string.codec_aac) to "aac",
                stringResource(R.string.codec_flac) to "flac",
                stringResource(R.string.codec_raw_pcm) to "raw"
            ).forEach { (label, value) ->
                FilterChip(
                    selected = config.audioCodec == value,
                    onClick = { onConfigChange(config.copy(audioCodec = value)) },
                    enabled = !isMirroring,
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        if (config.audioCodec != "aac") {
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.scrcpy_recording_codec_warning),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (config.audioCodec == "opus" || config.audioCodec == "aac") {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.label_audio_bitrate), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(64, 128, 192, 256, 320).forEach { kbps ->
                    FilterChip(
                        selected = config.audioBitRateKbps == kbps,
                        onClick = { onConfigChange(config.copy(audioBitRateKbps = kbps)) },
                        enabled = !isMirroring,
                        label = { Text("${kbps} Kbps", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                customAudioBitrates.forEach { customVal ->
                    FilterChip(
                        selected = config.audioBitRateKbps == customVal,
                        onClick = { onConfigChange(config.copy(audioBitRateKbps = customVal)) },
                        enabled = !isMirroring,
                        label = { Text("${customVal} Kbps", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (allowCustomValues) {
                    FilterChip(
                        selected = false,
                        onClick = { onOpenAddDialog(AddCustomDialogType.AUDIO_BITRATE) },
                        enabled = !isMirroring,
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(2.dp))
                                Text(stringResource(R.string.label_add_chip), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    )
                }
            }
        }

        val showAudioDup = config.effectiveAudioSource() != "mic"
        if (showAudioDup) {
            val supportsAudioDup = apiLevel >= 33
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.audio_dup_title), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (supportsAudioDup) stringResource(R.string.audio_dup_subtitle_ok)
                        else stringResource(R.string.audio_dup_subtitle_req),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (supportsAudioDup) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                }
                Switch(
                    checked = config.audioDup && supportsAudioDup,
                    onCheckedChange = { isChecked ->
                        onConfigChange(config.copy(audioDup = isChecked))
                    },
                    enabled = supportsAudioDup && !isMirroring
                )
            }
        }
    }
}

@Composable
internal fun DisplaySettings(
    config: ScrcpyConfig,
    isMirroring: Boolean,
    showFloatingNav: Boolean,
    showTouchpadOverlay: Boolean,
    showKeyboard: Boolean,
    onShowFloatingNavChange: (Boolean) -> Unit,
    onShowTouchpadChange: (Boolean) -> Unit,
    onShowKeyboardChange: (Boolean) -> Unit,
    onConfigChange: (ScrcpyConfig) -> Unit
) {
    val isCamera = config.videoSource == "camera"
    val isAudioOnly = !config.videoEnabled
    val isDisplaySupported = !isCamera && !isAudioOnly
    val disabledAlpha = 0.38f
    val unsupportedSubtitle = when {
        isCamera -> stringResource(R.string.scrcpy_not_supported_camera)
        isAudioOnly -> stringResource(R.string.scrcpy_not_supported_audio_only)
        else -> ""
    }

    Text(
        stringResource(R.string.section_display),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = if (!isDisplaySupported) MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha) else MaterialTheme.colorScheme.onSurface
    )
    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val screenOffEnabled = !isMirroring && isDisplaySupported
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.display_screen_off_title),
                style = MaterialTheme.typography.bodyMedium,
                color = if (screenOffEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha)
            )
            Text(
                if (!isDisplaySupported) unsupportedSubtitle else stringResource(R.string.display_screen_off_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = if (screenOffEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
            )
        }
        Switch(
            checked = config.turnScreenOff && isDisplaySupported,
            onCheckedChange = { onConfigChange(config.copy(turnScreenOff = it)) },
            enabled = screenOffEnabled
        )
    }

    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val navEnabled = isDisplaySupported
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.display_floating_nav_title),
                style = MaterialTheme.typography.bodyMedium,
                color = if (navEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha)
            )
            Text(
                if (!isDisplaySupported) unsupportedSubtitle else stringResource(R.string.display_floating_nav_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = if (navEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
            )
        }
        Switch(
            checked = showFloatingNav && isDisplaySupported,
            onCheckedChange = { onShowFloatingNavChange(it) },
            enabled = navEnabled
        )
    }

    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val volEnabled = isDisplaySupported
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.display_bind_volume_title),
                style = MaterialTheme.typography.bodyMedium,
                color = if (volEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha)
            )
            Text(
                if (!isDisplaySupported) unsupportedSubtitle else stringResource(R.string.display_bind_volume_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = if (volEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
            )
        }
        Switch(
            checked = config.bindVolumeKeys && isDisplaySupported,
            onCheckedChange = { onConfigChange(config.copy(bindVolumeKeys = it)) },
            enabled = volEnabled
        )
    }

    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val clipEnabled = isDisplaySupported
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.display_clipboard_sync_title),
                style = MaterialTheme.typography.bodyMedium,
                color = if (clipEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha)
            )
            Text(
                if (!isDisplaySupported) unsupportedSubtitle else stringResource(R.string.display_clipboard_sync_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = if (clipEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
            )
        }
        Switch(
            checked = config.clipboardSync && isDisplaySupported,
            onCheckedChange = { onConfigChange(config.copy(clipboardSync = it)) },
            enabled = clipEnabled
        )
    }

    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val touchpadEnabled = isDisplaySupported
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.display_touchpad_title),
                style = MaterialTheme.typography.bodyMedium,
                color = if (touchpadEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha)
            )
            Text(
                if (!isDisplaySupported) unsupportedSubtitle else stringResource(R.string.display_touchpad_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = if (touchpadEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
            )
        }
        Switch(
            checked = showTouchpadOverlay && isDisplaySupported,
            onCheckedChange = { onShowTouchpadChange(it) },
            enabled = touchpadEnabled
        )
    }

    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val keyboardEnabled = isDisplaySupported
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.display_keyboard_title),
                style = MaterialTheme.typography.bodyMedium,
                color = if (keyboardEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = disabledAlpha)
            )
            Text(
                if (!isDisplaySupported) unsupportedSubtitle else stringResource(R.string.display_keyboard_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = if (keyboardEnabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
            )
        }
        Switch(
            checked = showKeyboard && isDisplaySupported,
            onCheckedChange = { onShowKeyboardChange(it) },
            enabled = keyboardEnabled
        )
    }
}
