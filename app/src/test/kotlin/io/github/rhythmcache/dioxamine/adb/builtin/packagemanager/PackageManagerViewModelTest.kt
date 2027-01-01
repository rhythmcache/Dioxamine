package io.github.rhythmcache.dioxamine.adb.builtin.packagemanager

import android.content.Context
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class PackageManagerViewModelTest {

    private fun sampleApp(pkg: String, label: String = pkg) = AppPackageItem(
        packageName = pkg,
        label = label,
        sourceDir = "/data/app/$pkg/base.apk",
        splitDirs = emptyList(),
        dataDir = "/data/user/0/$pkg",
        uid = 10001,
        isSystem = false,
        isEnabled = true,
        hasSplits = false,
        versionName = "1.0",
        versionCode = 1L,
        minSdk = 24,
        targetSdk = 34,
        firstInstallTime = 1L,
        lastUpdateTime = 1L,
        installer = "com.android.vending",
        iconBytes = ByteArray(0)
    )

    private class FakeBridge(
        override val deviceId: String,
        override val deviceLabel: String,
        private val items: List<AppPackageItem> = emptyList(),
        private val onPull: suspend () -> Unit = {}
    ) : PackageManagerClientBridge {
        override val clientToken: Any = Any()

        override suspend fun streamPackages(appContext: Context?, onItem: suspend (AppPackageItem) -> Unit) {
            items.forEach { onItem(it) }
        }

        override suspend fun pullPackage(appContext: Context?, app: AppPackageItem, uri: Any) {
            onPull()
        }

        override suspend fun executeShell(command: String): String = ""
    }

    @Test
    fun deviceSwitch_clearsDialogsAndReloadsPackages() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val vm = PackageManagerViewModel(scopeOverride = scope, ioDispatcher = Dispatchers.IO)
            val appA = sampleApp("com.dev.a", "App A")
            val appB = sampleApp("com.dev.b", "App B")

            vm.updateConnection(FakeBridge("dev-a", "Pixel A", listOf(appA)), appContext = null)
            runBlocking { vm.awaitJobsForTest() }
            assertEquals(listOf(appA), vm.uiState.value.appList)

            vm.showInfoDialog(appA)
            vm.showPermissionsDialog(appA)
            vm.showUninstallDialog(appA)

            // Switch to dev-b: dialogs must clear and dev-b packages must load
            vm.updateConnection(FakeBridge("dev-b", "Pixel B", listOf(appB)), appContext = null)
            runBlocking { vm.awaitJobsForTest() }

            val state = vm.uiState.value
            assertNull(state.selectedAppForInfo)
            assertNull(state.selectedAppForPermissions)
            assertNull(state.selectedAppForUninstall)
            assertEquals(listOf(appB), state.appList)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun pullPicker_deviceMismatch_abortsWithMessageWithoutPulling() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val pullCalled = AtomicBoolean(false)
        try {
            val vm = PackageManagerViewModel(scopeOverride = scope, ioDispatcher = Dispatchers.IO)
            val appA = sampleApp("com.dev.a", "App A")

            vm.updateConnection(FakeBridge("dev-a", "Pixel A", listOf(appA)), appContext = null)
            runBlocking { vm.awaitJobsForTest() }

            assertTrue(vm.requestPull(appA))
            assertTrue(vm.uiState.value.hasPendingPull)

            // Switch device while SAF pull picker is open
            vm.updateConnection(
                FakeBridge("dev-b", "Pixel B", onPull = { pullCalled.set(true) }),
                appContext = null
            )
            runBlocking { vm.awaitJobsForTest() }

            // Picker returns a destination URI
            vm.handlePullResult(appContext = null, uri = "content://dest/app.apk")
            runBlocking { vm.awaitJobsForTest() }

            assertFalse("Pull must not execute on mismatched device", pullCalled.get())
            assertFalse(vm.uiState.value.hasPendingPull)

            val toast = vm.toastEvent.value as? PackageManagerToast.Resource
            assertEquals(R.string.pkg_manager_pull_device_changed, toast?.resId)
            assertEquals(listOf("Pixel A"), toast?.formatArgs)
        } finally {
            scope.cancel()
        }
    }
}
