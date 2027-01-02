package io.github.rhythmcache.dioxamine.scrcpy.recordings

import android.content.Context
import android.graphics.Bitmap
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ScrcpyRecordingsViewModelTest {

    private class FakeRecordingsBridge(
        private val initialItems: MutableList<RecordingInfo> = mutableListOf(),
        var exportResult: Boolean = true,
        var deleteResult: Boolean = true
    ) : ScrcpyRecordingsBridge {
        override fun listRecordings(appContext: Context?): List<RecordingInfo> = initialItems.toList()
        override fun loadThumbnail(file: File): Bitmap? = null
        override fun exportRecording(appContext: Context?, file: File, uri: Any): Boolean = exportResult
        override fun deleteRecording(file: File): Boolean {
            if (deleteResult) {
                initialItems.removeAll { it.file == file }
            }
            return deleteResult
        }
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    private fun sampleRecording(name: String) = RecordingInfo(
        file = File("/tmp/$name"),
        name = name,
        sizeBytes = 1024L,
        durationMs = 5000L,
        createdAt = 1000L
    )

    @Test
    fun refresh_andDelete_updatesListAndEmitsToast() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val item = sampleRecording("clip.mp4")
            val bridge = FakeRecordingsBridge(mutableListOf(item))
            val vm = ScrcpyRecordingsViewModel(bridge = bridge, scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)

            vm.refresh(null)
            val wait1 = CountDownLatch(1)
            disp.executor.execute { wait1.countDown() }
            wait1.await(2, TimeUnit.SECONDS)
            assertEquals(listOf(item), vm.uiState.value.recordings)

            vm.requestDelete(item)
            assertEquals(item.file, vm.uiState.value.fileToDelete)

            vm.confirmDelete(null)
            val wait2 = CountDownLatch(1)
            disp.executor.execute { wait2.countDown() }
            wait2.await(2, TimeUnit.SECONDS)

            assertNull(vm.uiState.value.fileToDelete)
            assertTrue(vm.uiState.value.recordings.isEmpty())
            val toast = vm.toastEvent.value as ScrcpyRecordingsToast.Resource
            assertEquals(R.string.scrcpy_recording_deleted, toast.resId)
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun export_emitsSuccessOrFailureToast() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val item = sampleRecording("shot.png")
            val bridge = FakeRecordingsBridge(mutableListOf(item), exportResult = true)
            val vm = ScrcpyRecordingsViewModel(bridge = bridge, scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)

            var launchedMime: String? = null
            vm.requestExport(item) { _, mime -> launchedMime = mime }
            assertEquals("image/png", launchedMime)

            vm.handleExportResult(null, "content://out")
            val wait1 = CountDownLatch(1)
            disp.executor.execute { wait1.countDown() }
            wait1.await(2, TimeUnit.SECONDS)
            assertEquals(R.string.scrcpy_recording_exported, (vm.toastEvent.value as ScrcpyRecordingsToast.Resource).resId)

            bridge.exportResult = false
            vm.requestExport(item) { _, _ -> }
            vm.handleExportResult(null, "content://out")
            val wait2 = CountDownLatch(1)
            disp.executor.execute { wait2.countDown() }
            wait2.await(2, TimeUnit.SECONDS)
            assertEquals(R.string.scrcpy_recording_export_failed, (vm.toastEvent.value as ScrcpyRecordingsToast.Resource).resId)
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
