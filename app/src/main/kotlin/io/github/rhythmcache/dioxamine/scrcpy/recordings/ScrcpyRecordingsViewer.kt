package io.github.rhythmcache.dioxamine.scrcpy.recordings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class CreateDocumentWithMimeTypeContract : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent {
        val (fileName, mimeType) = input
        return Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_TITLE, fileName)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        return if (resultCode != Activity.RESULT_OK || intent == null) null else intent.data
    }
}

@Composable
fun ScrcpyRecordingsViewer(
    modifier: Modifier = Modifier,
    isRecording: Boolean = false
) {
    val screenOwner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides screenOwner) {
        ScrcpyRecordingsRoute(
            modifier = modifier,
            isRecording = isRecording
        )
    }
}

@Composable
private fun ScrcpyRecordingsRoute(
    modifier: Modifier = Modifier,
    isRecording: Boolean
) {
    val context = LocalContext.current
    val recVm: ScrcpyRecordingsViewModel = viewModel()
    val uiState by recVm.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    val toastEvent by recVm.toastEvent.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)

    LaunchedEffect(isRecording) {
        recVm.refresh(context.applicationContext)
    }

    LaunchedEffect(toastEvent) {
        val event = toastEvent ?: return@LaunchedEffect
        when (event) {
            is ScrcpyRecordingsToast.Resource -> {
                Toast.makeText(context, context.getString(event.resId), Toast.LENGTH_SHORT).show()
            }
        }
        recVm.consumeToast(event.id)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = remember { CreateDocumentWithMimeTypeContract() }
    ) { uri: Uri? ->
        recVm.handleExportResult(context.applicationContext, uri)
    }

    val actions = remember(recVm, context) {
        ScrcpyRecordingsActions(
            onOpenRecording = { recording -> RecordingsManager.openRecording(context, recording.file) },
            onExportRecording = { recording ->
                recVm.requestExport(recording) { fileName, mimeType ->
                    exportLauncher.launch(fileName to mimeType)
                }
            },
            onRequestDeleteRecording = recVm::requestDelete,
            onConfirmDeleteRecording = { recVm.confirmDelete(context.applicationContext) },
            onDismissDeleteDialog = recVm::dismissDeleteDialog,
            onEnsureThumbnail = recVm::ensureThumbnailLoaded
        )
    }

    ScrcpyRecordingsContent(
        modifier = modifier,
        state = uiState,
        actions = actions
    )
}

@Composable
internal fun ScrcpyRecordingsContent(
    modifier: Modifier = Modifier,
    state: ScrcpyRecordingsUiState,
    actions: ScrcpyRecordingsActions
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy \u2022 h:mm a", Locale.getDefault()) }

    if (state.fileToDelete != null) {
        AlertDialog(
            onDismissRequest = actions.onDismissDeleteDialog,
            title = { Text(stringResource(R.string.scrcpy_recording_delete_confirm)) },
            text = { Text(stringResource(R.string.scrcpy_recording_delete_confirm_msg)) },
            confirmButton = {
                TextButton(onClick = actions.onConfirmDeleteRecording) {
                    Text(stringResource(R.string.btn_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissDeleteDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (state.recordings.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Filled.VideoFile,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.scrcpy_recording_empty),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.scrcpy_recording_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(state.recordings, key = { it.file.absolutePath }) { recording ->
                val key = recording.file.absolutePath
                LaunchedEffect(key) {
                    actions.onEnsureThumbnail(recording)
                }
                RecordingCard(
                    recording = recording,
                    thumbnail = state.thumbnails[key],
                    thumbnailLoaded = key in state.loadedThumbnails,
                    dateFormat = dateFormat,
                    onOpen = { actions.onOpenRecording(recording) },
                    onExport = { actions.onExportRecording(recording) },
                    onDelete = { actions.onRequestDeleteRecording(recording) }
                )
            }
        }
    }
}

@Composable
private fun RecordingCard(
    recording: RecordingInfo,
    thumbnail: android.graphics.Bitmap?,
    thumbnailLoaded: Boolean,
    dateFormat: SimpleDateFormat,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!thumbnailLoaded) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        } else {
                            val isImage = recording.file.extension.equals("png", ignoreCase = true)
                            Icon(
                                imageVector = if (isImage) Icons.Filled.Image else Icons.Filled.VideoFile,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }

                // Duration badge
                if (recording.durationMs > 0) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = RecordingsManager.formatDuration(recording.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = recording.file.nameWithoutExtension,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${RecordingsManager.formatFileSize(recording.sizeBytes)} \u2022 ${dateFormat.format(Date(recording.createdAt))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onExport) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = stringResource(R.string.btn_export),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.btn_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
