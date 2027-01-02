package io.github.rhythmcache.dioxamine.scrcpy

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import io.github.rhythmcache.dioxamine.scrcpy.config.CameraDevice
import io.github.rhythmcache.dioxamine.scrcpy.config.DiscoveryQueryResult
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyApp

class ScrcpyDiscoveryViewModelTest {

    private class FakeDiscoveryBridge : ScrcpyDiscoveryBridge {
        val camerasCache = mutableMapOf<String, List<CameraDevice>>()
        val appsCache = mutableMapOf<String, List<ScrcpyApp>>()
        val queryCount = AtomicInteger(0)
        var nextCameraResult: DiscoveryQueryResult = DiscoveryQueryResult.Success("ok")
        var nextAppResult: DiscoveryQueryResult = DiscoveryQueryResult.Success("ok")
        var parsedCameras: List<CameraDevice> = listOf(
            CameraDevice("0", "back", "1920x1080", listOf(30, 60), listOf("1920x1080"), emptyList())
        )
        var parsedApps: List<ScrcpyApp> = listOf(ScrcpyApp("Settings", "com.android.settings", isSystem = true))

        override fun getCachedCameras(deviceId: String): List<CameraDevice>? = camerasCache[deviceId]
        override fun setCachedCameras(deviceId: String, cameras: List<CameraDevice>) {
            camerasCache[deviceId] = cameras
        }
        override fun clearCachedCameras(deviceId: String) {
            camerasCache.remove(deviceId)
        }
        override fun getCachedApps(deviceId: String): List<ScrcpyApp>? = appsCache[deviceId]
        override fun setCachedApps(deviceId: String, apps: List<ScrcpyApp>) {
            appsCache[deviceId] = apps
        }
        override fun clearCachedApps(deviceId: String) {
            appsCache.remove(deviceId)
        }

        override suspend fun query(clientToken: Any, appContext: Context?, deviceId: String, arg: String): DiscoveryQueryResult {
            queryCount.incrementAndGet()
            return if (arg.contains("camera")) nextCameraResult else nextAppResult
        }

        override fun parseCameras(output: String): List<CameraDevice> = parsedCameras
        override fun parseApps(output: String): List<ScrcpyApp> = parsedApps
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    private fun drain(disp: kotlinx.coroutines.ExecutorCoroutineDispatcher) {
        val latch = CountDownLatch(1)
        disp.executor.execute { latch.countDown() }
        latch.await(2, TimeUnit.SECONDS)
    }

    @Test
    fun syncDiscovery_queriesAndCachesCamerasAndApps() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeDiscoveryBridge()
            val vm = ScrcpyScreenViewModel(discoveryBridge = bridge, scopeOverride = scope, mainDispatcher = disp)
            val token = Any()

            vm.syncDiscovery("dev1", token, null, "camera", supportsCamera = true, supportsVirtual = true)
            drain(disp)
            assertEquals(DiscoveryState.SUCCESS, vm.discoveryState.value.cameraDiscoveryState)
            assertEquals(1, vm.discoveryState.value.discoveredCameras.size)
            assertEquals(1, bridge.queryCount.get())

            // Re-sync with cache hit should not re-query
            vm.refreshCameras("dev1", token, null, supportsCamera = true, videoSource = "camera")
            drain(disp)
            assertEquals(2, bridge.queryCount.get())

            bridge.nextAppResult = DiscoveryQueryResult.TimedOut(1000L)
            vm.syncDiscovery("dev1", token, null, "virtual", supportsCamera = true, supportsVirtual = true)
            drain(disp)
            assertEquals(DiscoveryState.TIMED_OUT, vm.discoveryState.value.appDiscoveryState)
            assertTrue(vm.discoveryState.value.discoveredApps.isEmpty())
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
