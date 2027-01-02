package io.github.rhythmcache.dioxamine.scrcpy.logs

import io.github.rhythmcache.dioxamine.core.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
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

class ScrcpyLogViewerViewModelTest {

    private class FakeLogBridge : ScrcpyLogBridge {
        val updatesFlow = MutableSharedFlow<Long>(extraBufferCapacity = 4)
        override val updates: Flow<Long> = updatesFlow

        val logsByTag = mutableMapOf(
            SCRCPY_LOG_TAG_CLIENT to mutableListOf(AppLogger.Entry(1L, SCRCPY_LOG_TAG_CLIENT, AppLogger.Level.INFO, "client-1")),
            SCRCPY_LOG_TAG_SERVER to mutableListOf(AppLogger.Entry(2L, SCRCPY_LOG_TAG_SERVER, AppLogger.Level.INFO, "server-1"))
        )

        override fun getEntries(tag: String): List<AppLogger.Entry> = logsByTag[tag]?.toList() ?: emptyList()
        override fun export(tag: String): String = getEntries(tag).joinToString("\n") { it.message }
        override fun clear(tag: String) {
            logsByTag[tag]?.clear()
        }
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    @Test
    fun selectChip_andClearLogs_updatesEntriesForSelectedChip() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeLogBridge()
            val vm = ScrcpyLogViewerViewModel(bridge = bridge, scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)

            assertEquals(ScrcpyLogChip.CLIENT, vm.uiState.value.selectedChip)
            assertEquals(listOf("client-1"), vm.uiState.value.entries.map { it.message })

            vm.selectChip(ScrcpyLogChip.SERVER)
            assertEquals(ScrcpyLogChip.SERVER, vm.uiState.value.selectedChip)
            assertEquals(listOf("server-1"), vm.uiState.value.entries.map { it.message })

            vm.clearLogs()
            assertTrue(vm.uiState.value.entries.isEmpty())
            assertEquals(listOf("client-1"), bridge.getEntries(SCRCPY_LOG_TAG_CLIENT).map { it.message })
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun handleExportResult_handlesCancelSuccessAndFailure() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val vm = ScrcpyLogViewerViewModel(bridge = FakeLogBridge(), scopeOverride = scope, ioDispatcher = disp, mainDispatcher = disp)

            assertTrue(vm.startExport())
            assertTrue(vm.uiState.value.isExporting)
            vm.handleExportResult(uri = null)
            assertFalse(vm.uiState.value.isExporting)
            assertFalse(vm.uiState.value.exportSuccess)

            var exportedLabel: String? = null
            var currentLabel = "device-a"
            val captured = currentLabel
            assertTrue(vm.startExport { exportedLabel = captured })
            currentLabel = "device-b"
            vm.handleExportResult(uri = "content://logs.zip")
            val done1 = CountDownLatch(1)
            disp.executor.execute { done1.countDown() }
            done1.await(2, TimeUnit.SECONDS)
            assertEquals("device-a", exportedLabel)
            assertFalse(vm.uiState.value.isExporting)
            assertTrue(vm.uiState.value.exportSuccess)
            assertNull(vm.uiState.value.exportError)

            assertTrue(vm.startExport { throw IOException("disk full") })
            vm.handleExportResult(uri = "content://logs.zip")
            val done2 = CountDownLatch(1)
            disp.executor.execute { done2.countDown() }
            done2.await(2, TimeUnit.SECONDS)
            assertFalse(vm.uiState.value.isExporting)
            assertFalse(vm.uiState.value.exportSuccess)
            assertEquals("disk full", vm.uiState.value.exportError)
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
