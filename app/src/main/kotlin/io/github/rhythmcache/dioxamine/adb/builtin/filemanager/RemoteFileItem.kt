package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import androidx.compose.runtime.Immutable

@Immutable
data class RemoteFileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val isSymlink: Boolean = false,
    val isParentDir: Boolean = false,
    val size: Long = 0L,
    val permissions: String = "",
    val mtime: Long = 0L,
    val symlinkTarget: String? = null,
    val hasWarnError: Boolean = false,
    val warnErrorMsg: String? = null,
    val isPendingUpload: Boolean = false,
    val isUploading: Boolean = false,
    val isDownloading: Boolean = false,
    val uploadProgress: Float = 0f,
    val downloadProgress: Float = 0f
)
