package io.github.rhythmcache.dioxamine.plugin


import io.github.rhythmcache.dioxamine.plugin.data.PluginIndexItem
import io.github.rhythmcache.dioxamine.plugin.data.PluginInstallResult
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.data.PluginOperationsRepository
import io.github.rhythmcache.dioxamine.plugin.data.PluginUpdateInfo
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionGate
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionStore
import io.github.rhythmcache.dioxamine.plugin.tab.PluginsBrowseViewModel
import io.github.rhythmcache.dioxamine.plugin.tab.PluginsTabViewModel
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PluginOperationsViewModelTest {

    private class FakeOperationsRepo : PluginOperationsRepository {
        override suspend fun install(zipUri: Uri): PluginInstallResult = PluginInstallResult.Error("unused")
        override suspend fun installFromZipFile(file: File): PluginInstallResult = PluginInstallResult.Error("unused")
        override suspend fun downloadAndInstallUpdate(
            manifest: PluginManifest,
            updateInfo: PluginUpdateInfo,
        ): PluginInstallResult = PluginInstallResult.Error("unused")

        override suspend fun uninstall(pluginId: String): Boolean = true
    }

    private class FakeOperationsBridge : PluginOperationsBridge {
        var zipInstallCalls = 0
        var updateCalls = 0
        var onlineInstallCalls = 0
        var uninstallCalls = 0
        var resetPermissionsCount = 0
        var zipGate: CompletableDeferred<PluginInstallResult>? = null
        var updateGate: CompletableDeferred<PluginInstallResult>? = null
        var onlineGate: CompletableDeferred<PluginInstallResult>? = null
        var uninstallResult = true

        override suspend fun installZipUri(repo: PluginOperationsRepository, uri: Uri): PluginInstallResult {
            zipInstallCalls++
            return zipGate?.await() ?: PluginInstallResult.Error("unused")
        }

        override suspend fun downloadAndInstallUpdate(
            repo: PluginOperationsRepository,
            manifest: PluginManifest,
            updateInfo: PluginUpdateInfo,
        ): PluginInstallResult {
            updateCalls++
            return updateGate?.await() ?: PluginInstallResult.Updated(manifest, manifest.copy(version = "2.0", versionCode = 2))
        }

        override suspend fun downloadAndInstallOnlinePlugin(
            appContext: Context?,
            repo: PluginOperationsRepository,
            plugin: PluginIndexItem,
        ): PluginInstallResult {
            onlineInstallCalls++
            return onlineGate?.await() ?: PluginInstallResult.Error("unused")
        }

        override suspend fun uninstall(repo: PluginOperationsRepository, pluginId: String): Boolean {
            uninstallCalls++
            return uninstallResult
        }

        override fun resetPluginPermissions(
            appContext: Context?,
            permissionStore: PluginPermissionStore?,
            permissionGate: PluginPermissionGate?,
            pluginId: String,
        ) {
            resetPermissionsCount++
        }
    }

    private object FakeContext : ContextWrapper(null)

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    private fun sampleManifest(id: String = "plug.a") = PluginManifest(
        schemaVersion = 1,
        id = id,
        name = "Plugin A",
        version = "1.0",
        versionCode = 1,
        entry = "index.html",
    )

    @Test
    fun update_blocksUninstall_andOnlineInstall_whileInFlight() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeOperationsBridge()
            val updateGate = CompletableDeferred<PluginInstallResult>()
            bridge.updateGate = updateGate

            val vm = PluginOperationsViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp)
            val repo = FakeOperationsRepo()
            val manifest = sampleManifest()
            val updateInfo = PluginUpdateInfo(id = manifest.id, version = "2.0", versionCode = 2, download = "https://example.com/u.zip")

            vm.updatePlugin(repo, manifest, updateInfo)
            assertEquals(PluginBusyOperation.UPDATE, vm.busyPluginOps.value[manifest.id])

            vm.uninstallPlugin(FakeContext, null, null, repo, manifest)
            vm.updatePlugin(repo, manifest, updateInfo)

            val started = CountDownLatch(1)
            disp.executor.execute { started.countDown() }
            started.await(2, TimeUnit.SECONDS)

            assertEquals(1, bridge.updateCalls)
            assertEquals(0, bridge.uninstallCalls)

            updateGate.complete(PluginInstallResult.Updated(manifest, manifest.copy(version = "2.0", versionCode = 2)))
            assertEquals(PluginOperationToast.UpdateSuccess("Plugin A", "2.0"), vm.toastEvents.first())

            val done = CountDownLatch(1)
            disp.executor.execute { done.countDown() }
            done.await(2, TimeUnit.SECONDS)

            assertNull(vm.busyPluginOps.value[manifest.id])
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun operationsFinish_afterTabAndBrowseViewModelsAreCleared() = runBlocking {
        val (opsScope, opsDisp) = testScope()
        val (tabScope, tabDisp) = testScope()
        val (browseScope, browseDisp) = testScope()
        try {
            val bridge = FakeOperationsBridge()
            val onlineGate = CompletableDeferred<PluginInstallResult>()
            bridge.onlineGate = onlineGate

            val opsVm = PluginOperationsViewModel(bridge = bridge, scopeOverride = opsScope, mainDispatcher = opsDisp)
            val tabVm = PluginsTabViewModel(scopeOverride = tabScope, mainDispatcher = tabDisp, ioDispatcher = tabDisp)
            val browseVm = PluginsBrowseViewModel(scopeOverride = browseScope, mainDispatcher = browseDisp, ioDispatcher = browseDisp)

            val repo = FakeOperationsRepo()
            val item = PluginIndexItem(id = "plug.b", name = "Plug B", version = "1.0", versionCode = 1, download = "https://example.com/b.zip")

            opsVm.installOnlinePlugin(FakeContext, repo, item)
            assertEquals(PluginBusyOperation.INSTALL, opsVm.busyPluginOps.value[item.id])

            // Simulate user leaving Browse and Plugins tab by cancelling both screen-scoped ViewModels.
            browseScope.cancel()
            tabScope.cancel()

            val tabBrowseCleared = CountDownLatch(1)
            tabDisp.executor.execute { tabBrowseCleared.countDown() }
            tabBrowseCleared.await(2, TimeUnit.SECONDS)

            // Activity-scoped operation completes after tab & browse VMs are gone.
            onlineGate.complete(PluginInstallResult.Installed(sampleManifest("plug.b").copy(name = "Plug B")))
            assertEquals(PluginOperationToast.InstallSuccess("Plug B"), opsVm.toastEvents.first())

            val done = CountDownLatch(1)
            opsDisp.executor.execute { done.countDown() }
            done.await(2, TimeUnit.SECONDS)

            assertFalse(item.id in opsVm.busyPluginOps.value)
            assertTrue(tabVm.uiState.value.installedPlugins.isEmpty())
            assertTrue(browseVm.uiState.value.installedPlugins.isEmpty())
        } finally {
            opsScope.cancel()
            opsDisp.close()
            tabDisp.close()
            browseDisp.close()
        }
    }
}
