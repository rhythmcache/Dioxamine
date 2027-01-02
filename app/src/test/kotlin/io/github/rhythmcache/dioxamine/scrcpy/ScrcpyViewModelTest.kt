package io.github.rhythmcache.dioxamine.scrcpy

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyConfig

class ScrcpyViewModelTest {

    private class FakeSessionHandle : ScrcpySessionHandle {
        override var clipboardSyncEnabled: Boolean = false
        var startCount = 0
        var stopCount = 0
        var detachCount = 0
        var startRecordingCount = 0
        var stopRecordingCount = 0
        val stopJob = Job().apply { complete() }

        override fun start(holder: SurfaceHolder?) {
            startCount++
        }

        override fun stop(): Job {
            stopCount++
            return stopJob
        }

        override fun attachSurface(surface: Surface) {}
        override fun detachSurface() {
            detachCount++
        }

        override fun startRecording() {
            startRecordingCount++
        }

        override fun stopRecording() {
            stopRecordingCount++
        }

        override fun ensureUhidDevices() {}
        override fun sendCameraSetTorch(on: Boolean) {}
        override fun sendRotateDevice() {}
        override fun sendSetClipboard(text: String, paste: Boolean) {}
        override fun sendNavBack() {}
        override fun sendNavHome() {}
        override fun sendNavRecents() {}
        override fun sendKeycode(action: Int, keycode: Int) {}
        override fun sendTouchEvent(action: Int, pointerId: Long, x: Float, y: Float, vw: Int, vh: Int) {}
        override fun sendMouseMove(dx: Int, dy: Int) {}
        override fun setMouseButtonState(buttons: Int) {}
        override fun clickMouseButton(buttonMask: Int) {}
        override fun sendMouseScroll(wheel: Int, hPan: Int) {}
        override fun sendKeyStroke(hidKeyCode: Int) {}
        override fun handleImeValueChange(newBuffer: TextFieldValue, sentinel: String): TextFieldValue = newBuffer
    }

    @Test
    fun startMirroring_invalidConfig_setsValidationErrorsAndDoesNotStart() {
        var created = 0
        val vm = ScrcpyViewModel { _, _, _, _, _, _, _ ->
            created++
            FakeSessionHandle()
        }

        val invalidConfig = ScrcpyConfig(videoEnabled = false, audioEnabled = false)
        vm.startMirroring(null, null, Any(), invalidConfig, apiLevel = 30)

        assertEquals(0, created)
        assertFalse(vm.sessionState.value.isMirroring)
        assertTrue(vm.sessionState.value.validationErrors.isNotEmpty())
    }

    @Test
    fun onStartStopClicked_invalidConfig_doesNotSaveBeforeValidation() {
        val vm = ScrcpyViewModel { _, _, _, _, _, _, _ -> FakeSessionHandle() }
        var saved = false
        val invalidConfig = ScrcpyConfig(videoEnabled = false, audioEnabled = false)

        vm.onStartStopClicked(null, Any(), invalidConfig, apiLevel = 30) { saved = true }

        assertFalse(saved)
        assertFalse(vm.sessionState.value.isMirroring)
        assertTrue(vm.sessionState.value.validationErrors.isNotEmpty())
    }

    @Test
    fun startStopAndRecording_updatesStateAndAwaitsTeardown() = runBlocking {
        val handle = FakeSessionHandle()
        lateinit var triggerRecording: (Boolean) -> Unit
        lateinit var triggerError: (String) -> Unit
        val vm = ScrcpyViewModel { _, _, _, _, onError, onRecordingStateChanged, _ ->
            triggerError = onError
            triggerRecording = onRecordingStateChanged
            handle
        }

        vm.startMirroring(null, null, Any(), ScrcpyConfig(videoEnabled = false, audioEnabled = true), apiLevel = 30)
        assertEquals(1, handle.startCount)
        assertTrue(vm.sessionState.value.isMirroring)

        vm.toggleRecording()
        assertEquals(1, handle.startRecordingCount)
        triggerRecording(true)
        assertTrue(vm.sessionState.value.isRecording)

        vm.onSurfaceDestroyed()
        assertEquals(1, handle.detachCount)
        assertTrue(vm.sessionState.value.isMirroring)

        triggerError("connection lost")
        assertEquals("connection lost", vm.sessionState.value.errorMessage)
        assertFalse(vm.sessionState.value.isMirroring)
        assertFalse(vm.sessionState.value.isRecording)
        assertEquals(1, handle.stopCount)
        assertNull(vm.sessionState.value.activeSessionConfig)

        vm.awaitPreviousTeardown()
    }

    @Test
    fun stopIfDeviceMismatch_stopsOnlyWhenDeviceOrClientChanges() {
        val handle = FakeSessionHandle()
        val vm = ScrcpyViewModel { _, _, _, _, _, _, _ -> handle }
        val clientA = Any()
        val clientB = Any()

        vm.startMirroring(
            holder = null,
            appContext = null,
            clientToken = clientA,
            config = ScrcpyConfig(videoEnabled = false, audioEnabled = true),
            apiLevel = 30,
            deviceKey = "dev-a"
        )
        assertTrue(vm.sessionState.value.isMirroring)

        assertFalse(vm.stopIfDeviceMismatch("dev-a", clientA))
        assertTrue(vm.sessionState.value.isMirroring)

        assertTrue(vm.stopIfDeviceMismatch("dev-b", clientB))
        assertFalse(vm.sessionState.value.isMirroring)
        assertEquals(1, handle.stopCount)
    }

    @Test
    fun onSurfaceCreated_afterStopMirroring_doesNotStartZombieSession() {
        var created = 0
        val vm = ScrcpyViewModel { _, _, _, _, _, _, _ ->
            created++
            FakeSessionHandle()
        }
        val config = ScrcpyConfig(videoEnabled = true, audioEnabled = false)
        val client = Any()

        vm.onStartStopClicked(null, client, config, apiLevel = 30, deviceKey = "dev-a")
        assertTrue(vm.sessionState.value.isMirroring)

        vm.stopMirroring()
        assertFalse(vm.sessionState.value.isMirroring)

        val dummyHolder = java.lang.reflect.Proxy.newProxyInstance(
            SurfaceHolder::class.java.classLoader,
            arrayOf(SurfaceHolder::class.java)
        ) { _, _, _ -> null } as SurfaceHolder

        vm.onSurfaceCreated(dummyHolder, null, client, config, apiLevel = 30, deviceKey = "dev-a")
        assertEquals(0, created)
        assertFalse(vm.sessionState.value.isMirroring)
    }

    @Test
    fun saveScreenshotInternal_runsOnIo_emitsToast_andAlwaysRecyclesBitmap() = runBlocking {
        val ioDisp = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + ioDisp)
        try {
            val vm = ScrcpyViewModel(
                sessionFactory = { _, _, _, _, _, _, _ -> FakeSessionHandle() },
                scopeOverride = scope,
                ioDispatcher = ioDisp,
            )
            var recycled = 0
            val latch = java.util.concurrent.CountDownLatch(1)
            vm.saveScreenshotInternal(
                save = { true },
                recycle = {
                    recycled++
                    latch.countDown()
                },
            )
            assertTrue(latch.await(2, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(1, recycled)
            assertEquals(ScrcpyToast.ScreenshotSaved, withTimeout(2000) { vm.toastEvents.first() })

            val failLatch = java.util.concurrent.CountDownLatch(1)
            vm.saveScreenshotInternal(
                save = { throw RuntimeException("disk full") },
                recycle = {
                    recycled++
                    failLatch.countDown()
                },
            )
            assertTrue(failLatch.await(2, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(2, recycled)
            assertEquals(ScrcpyToast.ScreenshotFailed, withTimeout(2000) { vm.toastEvents.first() })
        } finally {
            scope.cancel()
            ioDisp.close()
        }
    }
}
