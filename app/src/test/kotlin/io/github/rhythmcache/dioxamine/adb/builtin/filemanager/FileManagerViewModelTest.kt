package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class FileManagerViewModelTest {

    private class FakeBridge(
        override val deviceId: String,
        override val deviceLabel: String = deviceId,
        override val clientToken: Any = Any(),
        private val onList: suspend (String) -> DirectoryListingResult = { path ->
            DirectoryListingResult(
                currentPath = path,
                items = listOf(RemoteFileItem(name = "file_$deviceId.txt", path = "$path/file_$deviceId.txt", isDirectory = false, size = 100L)),
                isDirectoryWritable = true
            )
        },
        private val onDelete: suspend (String) -> Unit = {}
    ) : FileManagerClientBridge {
        val shutdownCalled = AtomicBoolean(false)
        val pullCount = AtomicInteger(0)

        override suspend fun ensureDxlsDaemon(appContext: Context?, daemonScope: CoroutineScope): Boolean = true
        override suspend fun shutdownDxlsDaemon() {
            shutdownCalled.set(true)
        }

        override suspend fun listDirectory(targetPath: String): DirectoryListingResult = onList(targetPath)

        override suspend fun pushFile(appContext: Context?, uri: Any, remotePath: String, onProgress: (Long) -> Unit) {}

        override suspend fun pullFile(appContext: Context?, remotePath: String, uri: Any, onProgress: (Long) -> Unit) {
            pullCount.incrementAndGet()
        }

        override suspend fun createFolder(targetPath: String) {}
        override suspend fun renameItem(oldPath: String, newPath: String) {}
        override suspend fun deleteItem(targetPath: String) = onDelete(targetPath)
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    @Test
    fun updateConnection_switchDevice_shutsDownOldDxlsAndResetsState() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val vm = FileManagerViewModel(scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)
            val bridgeA = FakeBridge("devA")
            val bridgeB = FakeBridge("devB")

            vm.updateConnection(bridgeA, null, scope)
            // Wait for initial load
            val waitA = CountDownLatch(1)
            scope.coroutineContext[kotlinx.coroutines.Job]?.let {
                disp.executor.execute { waitA.countDown() }
            }
            waitA.await(2, TimeUnit.SECONDS)

            val itemA = RemoteFileItem(name = "old.txt", path = "/sdcard/old.txt", isDirectory = false)
            vm.openRenameDialog(itemA)
            assertEquals(ActiveFileDialog.RENAME, vm.uiState.value.activeDialog)

            vm.updateConnection(bridgeB, null, scope)
            val waitB = CountDownLatch(1)
            disp.executor.execute { waitB.countDown() }
            waitB.await(2, TimeUnit.SECONDS)

            assertTrue("Expected old bridge dxls shutdown on switch", bridgeA.shutdownCalled.get())
            assertFalse("Expected new bridge dxls not shut down yet", bridgeB.shutdownCalled.get())
            assertEquals(ActiveFileDialog.NONE, vm.uiState.value.activeDialog)
            assertNull(vm.uiState.value.selectedItem)
            assertTrue(vm.uiState.value.fileList.any { it.name == "file_devB.txt" })
            assertFalse(vm.uiState.value.fileList.any { it.name == "file_devA.txt" })
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun requestDownload_switchDeviceBeforeUriResult_doesNotPullFromNewDevice() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val vm = FileManagerViewModel(scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)
            val bridgeA = FakeBridge("devA")
            val bridgeB = FakeBridge("devB")

            vm.updateConnection(bridgeA, null, scope)
            val itemA = RemoteFileItem(name = "secret.txt", path = "/sdcard/secret.txt", isDirectory = false, size = 10L)
            vm.requestDownload(itemA) {}

            // Device switches while picker is open
            vm.updateConnection(bridgeB, null, scope)

            vm.handlePullItem("content://test/file", null)
            assertEquals(0, bridgeB.pullCount.get())
            assertEquals(0, bridgeA.pullCount.get())
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun confirmDelete_shellFailure_emitsToastEvent() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeBridge(
                deviceId = "dev1",
                onDelete = { throw java.io.IOException("Permission denied") }
            )
            val vm = FileManagerViewModel(scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)
            vm.updateConnection(bridge, null, scope)
            val item = RemoteFileItem(name = "locked.txt", path = "/sdcard/locked.txt", isDirectory = false)
            vm.openDeleteDialog(item)
            vm.confirmDelete(null)

            val wait = CountDownLatch(1)
            disp.executor.execute { wait.countDown() }
            wait.await(2, TimeUnit.SECONDS)

            val toast = vm.toastEvent.value as FileManagerToast.Text
            assertEquals("Permission denied", toast.message)
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
