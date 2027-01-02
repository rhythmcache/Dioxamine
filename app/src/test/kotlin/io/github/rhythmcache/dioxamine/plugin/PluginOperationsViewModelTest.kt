package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PluginOperationsViewModelTest {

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

        override suspend fun installZipUri(repoToken: Any, uri: Any): PluginInstallResult {
            zipInstallCalls++
            return zipGate?.await() ?: PluginInstallResult.Error("unused")
        }

        override suspend fun downloadAndInstallUpdate(
            repoToken: Any,
            manifest: PluginManifest,
            updateInfo: PluginUpdateInfo,
        ): PluginInstallResult {
            updateCalls++
            return updateGate?.await() ?: PluginInstallResult.Updated(manifest, manifest.copy(version = "2.0", versionCode = 2))
        }

        override suspend fun downloadAndInstallOnlinePlugin(
            appContext: Context?,
            repoToken: Any,
            plugin: PluginIndexItem,
        ): PluginInstallResult {
            onlineInstallCalls++
            return onlineGate?.await() ?: PluginInstallResult.Error("unused")
        }

        override suspend fun uninstall(repoToken: Any, pluginId: String): Boolean {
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
    fun updateAndOnlineInstall_trackInFlightIds_guardDuplicates_andEmitToasts() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeOperationsBridge()
            val updateGate = CompletableDeferred<PluginInstallResult>()
            val onlineGate = CompletableDeferred<PluginInstallResult>()
            bridge.updateGate = updateGate
            bridge.onlineGate = onlineGate

            val vm = PluginOperationsViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp)
            val repo = Any()
            val manifest = sampleManifest()
            val updateInfo = PluginUpdateInfo(id = manifest.id, version = "2.0", versionCode = 2, download = "https://example.com/u.zip")
            val indexItem = PluginIndexItem(id = "plug.b", name = "Plug B", version = "1.0", versionCode = 1, download = "https://example.com/b.zip")

            vm.updatePlugin(repo, manifest, updateInfo)
            vm.installOnlinePlugin(FakeContext, repo, indexItem)

            val started = CountDownLatch(1)
            disp.executor.execute { started.countDown() }
            started.await(2, TimeUnit.SECONDS)

            assertTrue(manifest.id in vm.updatingPluginIds.value)
            assertTrue(indexItem.id in vm.installingPluginIds.value)

            vm.updatePlugin(repo, manifest, updateInfo)
            vm.installOnlinePlugin(FakeContext, repo, indexItem)
            assertEquals(1, bridge.updateCalls)
            assertEquals(1, bridge.onlineInstallCalls)

            updateGate.complete(PluginInstallResult.Updated(manifest, manifest.copy(version = "2.0", versionCode = 2)))
            assertEquals(PluginOperationToast.UpdateSuccess("Plugin A", "2.0"), vm.toastEvents.first())

            onlineGate.complete(PluginInstallResult.Installed(sampleManifest("plug.b").copy(name = "Plug B")))
            assertEquals(PluginOperationToast.InstallSuccess("Plug B"), vm.toastEvents.first())

            val done = CountDownLatch(1)
            disp.executor.execute { done.countDown() }
            done.await(2, TimeUnit.SECONDS)

            assertFalse(manifest.id in vm.updatingPluginIds.value)
            assertFalse(indexItem.id in vm.installingPluginIds.value)
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
