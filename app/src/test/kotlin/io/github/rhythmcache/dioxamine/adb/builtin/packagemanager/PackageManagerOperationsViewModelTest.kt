package io.github.rhythmcache.dioxamine.adb.builtin.packagemanager

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PackageManagerOperationsViewModelTest {

    private class FakeTargetHandle(
        override val deviceId: String,
        override val deviceLabel: String,
        private val onInstall: suspend (Context?, List<Any>) -> Unit = { _, _ -> },
        private val onUninstall: suspend (String) -> String = { "Success" }
    ) : PackageTargetHandle {
        override suspend fun install(appContext: Context?, uris: List<Any>) = onInstall(appContext, uris)
        override suspend fun uninstall(packageName: String): String = onUninstall(packageName)
    }

    @Test
    fun install_boundToCapturedDevice_survivesScreenLeaveAndDeviceSwitch_andBlocksDuplicates() {
        val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val installStarted = CountDownLatch(1)
        val allowInstallFinish = CountDownLatch(1)
        val installFinished = CountDownLatch(1)
        val deviceAInstallCount = AtomicInteger(0)
        val deviceBInstallCount = AtomicInteger(0)

        try {
            val opsVm = PackageManagerOperationsViewModel(
                scopeOverride = activityScope,
                ioDispatcher = Dispatchers.IO
            )
            val deviceA = FakeTargetHandle(
                deviceId = "dev-a",
                deviceLabel = "Pixel A",
                onInstall = { _, _ ->
                    deviceAInstallCount.incrementAndGet()
                    installStarted.countDown()
                    assertTrue(allowInstallFinish.await(3, TimeUnit.SECONDS))
                    installFinished.countDown()
                }
            )
            val deviceB = FakeTargetHandle(
                deviceId = "dev-b",
                deviceLabel = "Pixel B",
                onInstall = { _, _ ->
                    deviceBInstallCount.incrementAndGet()
                }
            )

            val dummyUris = listOf("file:///tmp/app.apk")

            assertTrue(opsVm.startInstallItems(appContext = null, target = deviceA, uris = dummyUris))
            assertTrue("Expected install to start", installStarted.await(2, TimeUnit.SECONDS))

            // Simulate leaving the screen (cancelling screen scope) and switching active device to dev-b
            screenScope.cancel()

            // Duplicate install/uninstall runs must be blocked while active
            assertFalse(opsVm.startInstallItems(appContext = null, target = deviceB, uris = dummyUris))
            assertFalse(opsVm.startUninstall(target = deviceB, packageName = "com.example.app", appLabel = "Example"))

            // Progress remains visible for returning to the screen
            val progress = opsVm.activeOperation.value
            assertNotNull(progress)
            assertEquals(PackageOperationKind.INSTALL, progress?.kind)
            assertEquals("dev-a", progress?.deviceId)
            assertEquals("Pixel A", progress?.deviceLabel)

            allowInstallFinish.countDown()
            assertTrue("Expected install on dev-a to finish", installFinished.await(2, TimeUnit.SECONDS))
            Thread.sleep(50)

            assertEquals(1, deviceAInstallCount.get())
            assertEquals(0, deviceBInstallCount.get())
            assertNull(opsVm.activeOperation.value)

            val event = opsVm.latestEvent.value as? PackageOperationEvent.InstallSucceeded
            assertNotNull(event)
            assertEquals("dev-a", event?.deviceId)
            assertEquals("Pixel A", event?.deviceLabel)

            // Refresh only if active device matches target device
            assertTrue(PackageManagerOperationsViewModel.shouldRefreshForDevice(event!!, "dev-a"))
            assertFalse(PackageManagerOperationsViewModel.shouldRefreshForDevice(event, "dev-b"))
        } finally {
            allowInstallFinish.countDown()
            screenScope.cancel()
            activityScope.cancel()
        }
    }

    @Test
    fun uninstall_blocksDuplicates_andReportsDeviceOnCompletion() {
        val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val uninstallStarted = CountDownLatch(1)
        val allowUninstallFinish = CountDownLatch(1)

        try {
            val opsVm = PackageManagerOperationsViewModel(
                scopeOverride = activityScope,
                ioDispatcher = Dispatchers.IO
            )
            val deviceA = FakeTargetHandle(
                deviceId = "dev-a",
                deviceLabel = "Pixel A",
                onUninstall = {
                    uninstallStarted.countDown()
                    assertTrue(allowUninstallFinish.await(3, TimeUnit.SECONDS))
                    "Success"
                }
            )

            assertTrue(opsVm.startUninstall(deviceA, "com.example.app", "Example"))
            assertTrue(uninstallStarted.await(2, TimeUnit.SECONDS))
            assertFalse(opsVm.startUninstall(deviceA, "com.other.app", "Other"))

            allowUninstallFinish.countDown()
            Thread.sleep(50)

            val event = opsVm.latestEvent.value as? PackageOperationEvent.UninstallSucceeded
            assertNotNull(event)
            assertEquals("dev-a", event?.deviceId)
            assertEquals("Pixel A", event?.deviceLabel)
            assertEquals("com.example.app", event?.packageName)
            assertEquals("Example", event?.appLabel)
        } finally {
            allowUninstallFinish.countDown()
            activityScope.cancel()
        }
    }
}
