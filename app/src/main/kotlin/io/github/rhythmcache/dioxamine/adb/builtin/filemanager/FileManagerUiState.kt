package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import androidx.compose.runtime.Immutable

enum class ActiveFileDialog {
    NONE,
    PROPERTIES,
    CREATE_FOLDER,
    RENAME,
    DELETE
}

@Immutable
data class FileManagerUiState(
    val activeDeviceId: String? = null,
    val currentPath: String = "/sdcard",
    val fileList: List<RemoteFileItem> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isDirectoryWritable: Boolean = true,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val selectedItem: RemoteFileItem? = null,
    val activeDialog: ActiveFileDialog = ActiveFileDialog.NONE,
    val dialogInputValue: String = "",
    val isOperating: Boolean = false,
    val activeTransfer: FileTransferProgress? = null
) {
    val filteredList: List<RemoteFileItem>
        get() = if (searchQuery.isEmpty()) {
            fileList
        } else {
            fileList.filter { it.isParentDir || it.name.contains(searchQuery, ignoreCase = true) }
        }
}

sealed interface FileManagerToast {
    val id: Long
    val isLong: Boolean

    data class Resource(
        override val id: Long,
        val resId: Int,
        val formatArgs: List<Any> = emptyList(),
        override val isLong: Boolean = false
    ) : FileManagerToast

    data class Text(
        override val id: Long,
        val message: String,
        override val isLong: Boolean = true
    ) : FileManagerToast
}

@Immutable
data class FileManagerActions(
    val onBack: () -> Unit,
    val onNavigate: (String) -> Unit,
    val onRefresh: () -> Unit,
    val onToggleSearch: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onClearSearch: () -> Unit,
    val onPushClick: () -> Unit,
    val onOpenCreateFolderDialog: () -> Unit,
    val onDialogInputChange: (String) -> Unit,
    val onConfirmCreateFolder: () -> Unit,
    val onConfirmRename: () -> Unit,
    val onConfirmDelete: () -> Unit,
    val onDismissDialog: () -> Unit,
    val onItemClick: (RemoteFileItem) -> Unit,
    val onOpenProperties: (RemoteFileItem) -> Unit,
    val onDownloadItem: (RemoteFileItem) -> Unit,
    val onOpenRenameDialog: (RemoteFileItem) -> Unit,
    val onOpenDeleteDialog: (RemoteFileItem) -> Unit
)
