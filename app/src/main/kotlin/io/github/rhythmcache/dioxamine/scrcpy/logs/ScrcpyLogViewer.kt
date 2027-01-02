package io.github.rhythmcache.dioxamine.scrcpy.logs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.AppLogger
import io.github.rhythmcache.dioxamine.core.DeviceConnection
import io.github.rhythmcache.dioxamine.core.DeviceInfoCollector
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyConfig

@Composable
fun ScrcpyLogViewer(
    modifier: Modifier = Modifier,
    activeConn: DeviceConnection?,
    config: ScrcpyConfig = ScrcpyConfig()
) {
    val screenOwner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides screenOwner) {
        ScrcpyLogViewerRoute(
            modifier = modifier,
            activeConn = activeConn,
            config = config
        )
    }
}

@Composable
private fun ScrcpyLogViewerRoute(
    modifier: Modifier = Modifier,
    activeConn: DeviceConnection?,
    config: ScrcpyConfig
) {
    val context = LocalContext.current
    val logVm: ScrcpyLogViewerViewModel = viewModel()
    val uiState by logVm.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)

    val currentActiveConn by rememberUpdatedState(activeConn)
    val currentConfig by rememberUpdatedState(config)

    val jetBrainsMonoFont = remember(context) {
        runCatching {
            FontFamily(Typeface(android.graphics.Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf")))
        }.getOrDefault(FontFamily.Monospace)
    }

    val appContext = context.applicationContext
    val clipboardManager = remember(context) {
        context.getSystemService(ClipboardManager::class.java)
    }
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        logVm.handleExportResult(uri)
    }

    val actions = remember(logVm, clipboardManager, appContext) {
        ScrcpyLogViewerActions(
            onSelectChip = logVm::selectChip,
            onCopyLogs = {
                logVm.copyLogs { tag, text ->
                    val clip = ClipData.newPlainText("scrcpy_${tag.lowercase()}_logs", text)
                    clipboardManager?.setPrimaryClip(clip)
                }
            },
            onClearLogs = logVm::clearLogs,
            onExportLogs = {
                val exportConn = currentActiveConn
                val exportConfig = currentConfig
                val started = logVm.startExport { uri ->
                    writeLogsZipToUri(appContext, uri as Uri, exportConn, exportConfig)
                }
                if (started) {
                    val filename = "scrcpy_logs_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.zip"
                    createDocumentLauncher.launch(filename)
                }
            }
        )
    }

    ScrcpyLogViewerContent(
        modifier = modifier,
        state = uiState,
        actions = actions,
        logFontFamily = jetBrainsMonoFont
    )
}

@Composable
internal fun ScrcpyLogViewerContent(
    modifier: Modifier = Modifier,
    state: ScrcpyLogViewerUiState,
    actions: ScrcpyLogViewerActions,
    logFontFamily: FontFamily = FontFamily.Monospace
) {
    val listState = rememberLazyListState()

    LaunchedEffect(state.entries.size) {
        if (state.entries.isNotEmpty()) {
            val atBottom = listState.firstVisibleItemIndex >= state.entries.size - 3
            if (atBottom) {
                listState.animateScrollToItem(state.entries.size - 1)
            }
        }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.selectedChip == ScrcpyLogChip.CLIENT,
                onClick = { actions.onSelectChip(ScrcpyLogChip.CLIENT) },
                label = { Text(stringResource(R.string.scrcpy_logs_client)) }
            )
            FilterChip(
                selected = state.selectedChip == ScrcpyLogChip.SERVER,
                onClick = { actions.onSelectChip(ScrcpyLogChip.SERVER) },
                label = { Text(stringResource(R.string.scrcpy_logs_server)) }
            )

            Spacer(Modifier.weight(1f))

            IconButton(onClick = actions.onCopyLogs) {
                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.cd_copy_logs_to_clipboard))
            }

            IconButton(onClick = actions.onClearLogs) {
                Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.cd_clear_logs))
            }

            IconButton(
                enabled = !state.isExporting,
                onClick = actions.onExportLogs
            ) {
                if (state.isExporting) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.cd_export_logs_zip))
                }
            }
        }

        val exportErrorText = state.exportError ?: if (state.exportErrorUseDefault) {
            stringResource(R.string.scrcpy_logs_export_failed)
        } else {
            null
        }
        if (exportErrorText != null) {
            Text(
                exportErrorText,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        if (state.exportSuccess) {
            Text(
                stringResource(R.string.scrcpy_logs_exported),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        if (state.copySuccess) {
            Text(
                stringResource(R.string.scrcpy_logs_copied),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        HorizontalDivider()

        if (state.entries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.scrcpy_logs_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                items(state.entries, key = { it.timestamp.toString() + it.message.hashCode() }) { entry ->
                    LogLine(entry, logFontFamily)
                }
            }
        }
    }
}

@Composable
private fun LogLine(entry: AppLogger.Entry, fontFamily: FontFamily) {
    val color = when (entry.level) {
        AppLogger.Level.ERROR -> Color(0xFFFF6E6E)
        AppLogger.Level.WARN -> Color(0xFFFFD166)
        AppLogger.Level.INFO -> Color(0xFFB0FFB0)
        AppLogger.Level.DEBUG -> Color(0xFF9E9E9E)
        AppLogger.Level.VERBOSE -> Color(0xFF757575)
    }
    Text(
        text = entry.formatted(),
        color = color,
        fontFamily = fontFamily,
        fontSize = 11.sp,
        modifier = Modifier.padding(vertical = 1.dp)
    )
}

private fun writeLogsZipToUri(context: Context, uri: Uri, activeConn: DeviceConnection?, config: ScrcpyConfig) {
    context.contentResolver.openOutputStream(uri)?.use { out ->
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("client_logs.txt"))
            zos.write(AppLogger.export(SCRCPY_LOG_TAG_CLIENT).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("server_logs.txt"))
            zos.write(AppLogger.export(SCRCPY_LOG_TAG_SERVER).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("device_info.json"))
            zos.write(DeviceInfoCollector.collect(activeConn, config).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    } ?: throw Exception("Could not open output stream for selected location")
}
