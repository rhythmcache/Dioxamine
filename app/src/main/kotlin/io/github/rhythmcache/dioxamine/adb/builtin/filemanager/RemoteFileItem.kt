package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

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
    var isPendingUpload: Boolean = false,
    var isUploading: Boolean = false,
    var isDownloading: Boolean = false,
    var uploadProgress: Float = 0f,
    var downloadProgress: Float = 0f
)
