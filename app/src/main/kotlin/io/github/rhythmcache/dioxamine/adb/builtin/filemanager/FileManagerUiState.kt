package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import androidx.compose.runtime.Immutable
import io.github.rhythmcache.dioxamine.core.Constants

enum class ActiveFileDialog {
    NONE,
    PROPERTIES,
    CREATE_FOLDER,
    RENAME,
    DELETE
}

sealed interface FileManagerError {
    data class Resource(val resId: Int) : FileManagerError
    data class Text(val message: String) : FileManagerError
}

@Immutable
data class FileManagerUiState(
    val activeDeviceId: String? = null,
    val currentPath: String = Constants.DEFAULT_REMOTE_BROWSE_PATH,
    val fileList: List<RemoteFileItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: FileManagerError? = null,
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
