package io.github.rhythmcache.dioxamine.plugin.runner


import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionGate
import android.content.Context
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PluginRunnerViewModelTest {

    private class FakeBridgeHandle : PluginRunnerBridgeHandle {
        override val rawBridge: DioxaminePluginBridge? = null
        var backDispatchCount = 0
        var portCloseCount = 0
        var sessionCloseCount = 0
        val callOrder = mutableListOf<String>()

        override fun dispatchBackButton() {
            backDispatchCount++
        }

        override fun dispatchVolumeButton(button: String, action: String, keyCode: Int, repeatCount: Int) {}

        override suspend fun closeAllPortMappings() {
            portCloseCount++
            callOrder.add("ports")
        }

        override fun closeAllSessions() {
            sessionCloseCount++
            callOrder.add("sessions")
        }
    }

    private fun sampleManifest(
        id: String,
        fullscreen: Boolean = false,
        interceptBack: Boolean = false,
        interceptVol: Boolean = false,
    ) = PluginManifest(
        schemaVersion = 1,
        id = id,
        name = "Plugin $id",
        version = "1.0",
        versionCode = 1,
        entry = "index.html",
        fullscreen = fullscreen,
        interceptBackButton = interceptBack,
        interceptVolumeButtons = interceptVol,
    )

    @Test
    fun dispose_isIdempotent_andCancelsScopeAfterCleanup() = runBlocking {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val handle = FakeBridgeHandle()
            var capturedScope: CoroutineScope? = null
            var capturedEvalJs: ((String) -> Unit)? = null
            val vm = PluginRunnerViewModel(
                bridgeFactory = { _, _, _, _, _, _, _, _, _, _, scope, evaluateJs, _, _, _, _, _ ->
                    capturedScope = scope
                    capturedEvalJs = evaluateJs
                    handle
                },
                mainDispatcher = disp,
                ioDispatcher = disp,
            )

            vm.ensureBridgeForPlugin(
                pluginId = "plug.a",
                manifest = sampleManifest("plug.a", fullscreen = true, interceptBack = true),
                appContext = null as Context?,
                getActiveClient = { null },
                getActiveDevice = { null },
                getActiveFastbootClient = { null },
                getActiveFastbootDevice = { null },
                permissionGate = PluginPermissionGate(),
                dialogGate = PluginDialogGate(),
                safBridge = PluginSafBridge(FakeContext),
            )
            assertTrue(vm.uiState.value.isFullScreen)
            assertTrue(vm.uiState.value.interceptBackButton)

            capturedEvalJs?.invoke("window.ping()")
            assertEquals("window.ping()", vm.jsEvents.first())

            vm.dispose()
            vm.dispose()

            val latch = CountDownLatch(1)
            disp.executor.execute { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)

            assertEquals(1, handle.portCloseCount)
            assertEquals(1, handle.sessionCloseCount)
            assertFalse(capturedScope!!.isActive)
        } finally {
            disp.close()
        }
    }

    @Test
    fun handleBackPress_handlesNormalAndTripleTapForceExit() = runBlocking {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val handle = FakeBridgeHandle()
            val vm = PluginRunnerViewModel(
                bridgeFactory = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> handle },
                mainDispatcher = disp,
                ioDispatcher = disp,
            )

            vm.ensureBridgeForPlugin(
                pluginId = "plug.b",
                manifest = sampleManifest("plug.b", interceptBack = true),
                appContext = null as Context?,
                getActiveClient = { null },
                getActiveDevice = { null },
                getActiveFastbootClient = { null },
                getActiveFastbootDevice = { null },
                permissionGate = PluginPermissionGate(),
                dialogGate = PluginDialogGate(),
                safBridge = PluginSafBridge(FakeContext),
            )

            vm.handleBackPress(nowMs = 1000L)
            assertEquals(1, handle.backDispatchCount)

            vm.handleBackPress(nowMs = 1500L)
            assertEquals(2, handle.backDispatchCount)
            assertEquals(PluginRunnerEvent.ShowToast(R.string.plugin_force_exit_prompt), vm.events.first())

            vm.handleBackPress(nowMs = 2000L)
            assertEquals(PluginRunnerEvent.ShowToast(R.string.plugin_force_exit_done), vm.events.first())
            assertEquals(PluginRunnerEvent.ClosePlugin, vm.events.first())

            vm.dispose()
        } finally {
            disp.close()
        }
    }

    @Test
    fun disposeIfCurrent_withStaleHandle_doesNotDisposeActiveBridge() = runBlocking {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val handleA = FakeBridgeHandle()
            val handleB = FakeBridgeHandle()
            var count = 0
            val vm = PluginRunnerViewModel(
                bridgeFactory = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ ->
                    if (count++ == 0) handleA else handleB
                },
                mainDispatcher = disp,
                ioDispatcher = disp,
            )

            val returnedA = vm.ensureBridgeForPlugin(
                pluginId = "plug.a",
                manifest = sampleManifest("plug.a"),
                appContext = null as Context?,
                getActiveClient = { null },
                getActiveDevice = { null },
                getActiveFastbootClient = { null },
                getActiveFastbootDevice = { null },
                permissionGate = PluginPermissionGate(),
                dialogGate = PluginDialogGate(),
                safBridge = PluginSafBridge(FakeContext),
            )
            // Switching to plug.b disposes plug.a; stale disposeIfCurrent(returnedA) must leave plug.b open.
            val returnedB = vm.ensureBridgeForPlugin(
                pluginId = "plug.b",
                manifest = sampleManifest("plug.b"),
                appContext = null as Context?,
                getActiveClient = { null },
                getActiveDevice = { null },
                getActiveFastbootClient = { null },
                getActiveFastbootDevice = { null },
                permissionGate = PluginPermissionGate(),
                dialogGate = PluginDialogGate(),
                safBridge = PluginSafBridge(FakeContext),
            )
            vm.disposeIfCurrent(returnedA)

            val latch1 = CountDownLatch(1)
            disp.executor.execute { latch1.countDown() }
            latch1.await(2, TimeUnit.SECONDS)

            assertEquals(1, handleA.sessionCloseCount)
            assertEquals(0, handleB.sessionCloseCount)
            assertEquals(0, handleB.portCloseCount)

            vm.disposeIfCurrent(returnedB)
            val latch2 = CountDownLatch(1)
            disp.executor.execute { latch2.countDown() }
            latch2.await(2, TimeUnit.SECONDS)

            assertEquals(1, handleB.sessionCloseCount)
            assertEquals(1, handleB.portCloseCount)
        } finally {
            disp.close()
        }
    }

    @Test
    fun disposeIfCurrent_nullToRealManifest_doesNotDisposeNewBridge() = runBlocking {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val handleA = FakeBridgeHandle()
            val vm = PluginRunnerViewModel(
                bridgeFactory = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> handleA },
                mainDispatcher = disp,
                ioDispatcher = disp,
            )

            val nullHandle = vm.ensureBridgeForPlugin(
                pluginId = "plug.a",
                manifest = null,
                appContext = null as Context?,
                getActiveClient = { null },
                getActiveDevice = { null },
                getActiveFastbootClient = { null },
                getActiveFastbootDevice = { null },
                permissionGate = PluginPermissionGate(),
                dialogGate = PluginDialogGate(),
                safBridge = PluginSafBridge(FakeContext),
            )
            val realHandle = vm.ensureBridgeForPlugin(
                pluginId = "plug.a",
                manifest = sampleManifest("plug.a"),
                appContext = null as Context?,
                getActiveClient = { null },
                getActiveDevice = { null },
                getActiveFastbootClient = { null },
                getActiveFastbootDevice = { null },
                permissionGate = PluginPermissionGate(),
                dialogGate = PluginDialogGate(),
                safBridge = PluginSafBridge(FakeContext),
            )

            vm.disposeIfCurrent(nullHandle)
            val latch = CountDownLatch(1)
            disp.executor.execute { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)

            assertEquals(0, handleA.sessionCloseCount)
            assertEquals(0, handleA.portCloseCount)

            vm.disposeIfCurrent(realHandle)
        } finally {
            disp.close()
        }
    }

    private object FakeContext : android.content.ContextWrapper(null)
}
