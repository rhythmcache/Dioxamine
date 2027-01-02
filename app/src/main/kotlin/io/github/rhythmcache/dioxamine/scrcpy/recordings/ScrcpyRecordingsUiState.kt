package io.github.rhythmcache.dioxamine.scrcpy.recordings

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import java.io.File

@Immutable
data class ScrcpyRecordingsUiState(
    val recordings: List<RecordingInfo> = emptyList(),
    val thumbnails: Map<String, Bitmap?> = emptyMap(),
    val loadedThumbnails: Set<String> = emptySet(),
    val fileToDelete: File? = null
)

sealed interface ScrcpyRecordingsToast {
    val id: Long

    data class Resource(
        override val id: Long,
        val resId: Int
    ) : ScrcpyRecordingsToast
}

@Immutable
data class ScrcpyRecordingsActions(
    val onOpenRecording: (RecordingInfo) -> Unit,
    val onExportRecording: (RecordingInfo) -> Unit,
    val onRequestDeleteRecording: (RecordingInfo) -> Unit,
    val onConfirmDeleteRecording: () -> Unit,
    val onDismissDeleteDialog: () -> Unit,
    val onEnsureThumbnail: (RecordingInfo) -> Unit
)
