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
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class FileManagerOperationsViewModelTest {

    private class FakeTransferTarget(
        override val deviceId: String,
        override val deviceLabel: String,
        override val clientToken: Any = Any(),
        private val onPush: suspend (String) -> Unit = {},
        private val onPull: suspend () -> Unit = {}
    ) : FileTransferTargetHandle {
        val pushCount = AtomicInteger(0)
        val pullCount = AtomicInteger(0)

        override fun resolveNameAndSize(appContext: Context?, uri: Any, defaultName: String): Pair<String, Long> =
            uri.toString() to 100L

        override suspend fun pushFile(appContext: Context?, uri: Any, remotePath: String, onProgress: (Long) -> Unit) {
            pushCount.incrementAndGet()
            onProgress(50L)
            onPush(uri.toString())
        }

        override suspend fun pullFile(appContext: Context?, remotePath: String, uri: Any, onProgress: (Long) -> Unit) {
            pullCount.incrementAndGet()
            onProgress(50L)
            onPull()
        }
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    @Test
    fun startPendingUpload_blocksDuplicateTransferWhileActive() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val opsVm = FileManagerOperationsViewModel(scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)
            val target = FakeTransferTarget(
                deviceId = "dev1",
                deviceLabel = "Pixel 8",
                onPush = {
                    started.countDown()
                    release.await(3, TimeUnit.SECONDS)
                }
            )

            assertTrue(opsVm.setPendingUpload(target, "/sdcard"))
            assertTrue(opsVm.startPendingUploadItems(null, listOf("uri1")))
            assertTrue(started.await(2, TimeUnit.SECONDS))

            assertFalse(opsVm.setPendingUpload(target, "/sdcard"))
            assertFalse(opsVm.setPendingDownload(target, RemoteFileItem("a", "/sdcard/a", false, size = 10)))

            release.countDown()
            val done = CountDownLatch(1)
            disp.executor.execute { done.countDown() }
            done.await(2, TimeUnit.SECONDS)

            assertNull(opsVm.activeTransfer.value)
            val event = opsVm.latestEvent.value as FileTransferEvent.UploadFinished
            assertEquals("Pixel 8", event.deviceLabel)
            assertEquals("uri1", event.lastSucceededName)
            assertTrue(event.failures.isEmpty())
            assertEquals(1, target.pushCount.get())
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun startPendingUpload_continuesAfterFailureAndFinishesWithAllFailuresAndSuccesses() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val opsVm = FileManagerOperationsViewModel(scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)
            val target = FakeTransferTarget(
                deviceId = "dev1",
                deviceLabel = "Pixel 8",
                onPush = { name ->
                    if (name == "first.bin") throw IOException("disk full")
                }
            )

            assertTrue(opsVm.setPendingUpload(target, "/sdcard"))
            assertTrue(opsVm.startPendingUploadItems(null, listOf("first.bin", "second.bin")))

            val done = CountDownLatch(1)
            disp.executor.execute { done.countDown() }
            done.await(2, TimeUnit.SECONDS)

            assertEquals(2, target.pushCount.get())
            val event = opsVm.latestEvent.value as FileTransferEvent.UploadFinished
            assertEquals("/sdcard", event.remoteDir)
            assertEquals("second.bin", event.lastSucceededName)
            assertEquals(listOf("first.bin" to "disk full"), event.failures)
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun clearPendingForDeviceChange_preventsDownloadAndEmitsCancelledEventWhenPickerReturns() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val opsVm = FileManagerOperationsViewModel(scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)
            val targetA = FakeTransferTarget("devA", "Device A")
            val targetB = FakeTransferTarget("devB", "Device B")

            assertTrue(opsVm.setPendingDownload(targetA, RemoteFileItem("secret.txt", "/sdcard/secret.txt", false, size = 10)))
            opsVm.clearPendingForDeviceChange(targetB.deviceId, targetB.clientToken)

            assertFalse(opsVm.startPendingDownloadItem(null, "content://dest"))
            assertEquals(0, targetA.pullCount.get())
            assertEquals(0, targetB.pullCount.get())
            assertTrue(opsVm.latestEvent.value is FileTransferEvent.TransferCancelledDeviceChanged)
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
