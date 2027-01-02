package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PluginsTabViewModelTest {

    private class FakePluginsTabBridge : PluginsTabBridge {
        val installedFlow = MutableStateFlow<List<PluginManifest>>(emptyList())
        val updatesFlow = MutableStateFlow<Map<String, PluginUpdateInfo>>(emptyMap())
        val policies = mutableMapOf<Pair<String, PluginPermission>, PermissionPolicy>()
        val sessionGranted = mutableSetOf<Pair<String, PluginPermission>>()
        var cachedFeed: CachedPluginFeed? = CachedPluginFeed(updated = "2027-01-01T00:00:00Z", fetchedAtMs = 1000L, plugins = emptyList())
        var fetchResult: Result<CachedPluginFeed> = Result.success(cachedFeed!!)
        var uninstallResult = true
        var resetPermissionsCount = 0
        var onlineInstallResult: PluginInstallResult = PluginInstallResult.Error("none")

        override fun pluginsDir(appContext: Context?): File? = null
        override fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>> = installedFlow
        override fun availableUpdatesFlow(repo: PluginRepository): StateFlow<Map<String, PluginUpdateInfo>> = updatesFlow
        override suspend fun checkForUpdates(repo: PluginRepository) {}
        override suspend fun installZipUri(repo: PluginRepository, uri: Any): PluginInstallResult =
            PluginInstallResult.Error("unused")

        override suspend fun downloadAndInstallUpdate(
            repo: PluginRepository,
            manifest: PluginManifest,
            updateInfo: PluginUpdateInfo,
        ): PluginInstallResult = PluginInstallResult.Updated(manifest, manifest.copy(version = "2.0", versionCode = 2))

        override suspend fun uninstall(repo: PluginRepository, pluginId: String): Boolean = uninstallResult

        override fun resetPluginPermissions(appContext: Context?, permissionGate: PluginPermissionGate?, pluginId: String) {
            resetPermissionsCount++
        }

        override fun readPermissionEntries(
            appContext: Context?,
            permissionGate: PluginPermissionGate?,
            manifest: PluginManifest,
        ): List<PluginPermissionEntry> =
            manifest.permissions.allList()
                .mapNotNull { PluginPermission.fromManifestString(it) }
                .map { perm ->
                    PluginPermissionEntry(
                        permission = perm,
                        policy = policies[manifest.id to perm] ?: PermissionPolicy.ASK,
                        isSessionGranted = (manifest.id to perm) in sessionGranted,
                        isSessionDenied = false,
                    )
                }

        override fun setPermissionPolicy(
            appContext: Context?,
            permissionGate: PluginPermissionGate?,
            pluginId: String,
            permission: PluginPermission,
            policy: PermissionPolicy,
        ) {
            policies[pluginId to permission] = policy
            if (policy != PermissionPolicy.ASK) {
                sessionGranted.remove(pluginId to permission)
            }
        }

        override fun clearSessionPermission(
            permissionGate: PluginPermissionGate?,
            pluginId: String,
            permission: PluginPermission,
        ) {
            sessionGranted.remove(pluginId to permission)
        }

        override fun loadOnlineCache(appContext: Context?): CachedPluginFeed? = cachedFeed
        override suspend fun fetchOnlineFeed(appContext: Context?): Result<CachedPluginFeed> = fetchResult
        override suspend fun downloadAndInstallOnlinePlugin(
            appContext: Context?,
            repo: PluginRepository,
            plugin: PluginIndexItem,
        ): PluginInstallResult = onlineInstallResult
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    private fun sampleManifest(id: String = "plug.a") = PluginManifest(
        id = id,
        name = "Plugin A",
        version = "1.0",
        versionCode = 1,
        entry = "index.html",
        permissions = PluginPermissionsConfig(adb = listOf("shell")),
    )

    @Test
    fun permissionDialog_rereadsPoliciesAfterEveryWrite() {
        val (scope, disp) = testScope()
        try {
            val bridge = FakePluginsTabBridge()
            bridge.sessionGranted.add("plug.a" to PluginPermission.SHELL)
            val vm = PluginsTabViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp)
            val manifest = sampleManifest()

            vm.showPermissionsDialog(manifest)
            assertEquals(1, vm.uiState.value.permissionDialogEntries.size)
            assertEquals(PermissionPolicy.ASK, vm.uiState.value.permissionDialogEntries.first().policy)
            assertTrue(vm.uiState.value.permissionDialogEntries.first().isSessionGranted)

            vm.resetSessionPermission(manifest.id, PluginPermission.SHELL)
            assertFalse(vm.uiState.value.permissionDialogEntries.first().isSessionGranted)

            vm.setPermissionPolicy(manifest.id, PluginPermission.SHELL, PermissionPolicy.ALWAYS_ALLOW)
            assertEquals(PermissionPolicy.ALWAYS_ALLOW, vm.uiState.value.permissionDialogEntries.first().policy)

            vm.showPermissionsDialog(null)
            assertNull(vm.uiState.value.permissionsDialogManifest)
            assertTrue(vm.uiState.value.permissionDialogEntries.isEmpty())
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun refreshBrowse_emitsSuccessOrFailureToast_andRethrowsCancellation() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakePluginsTabBridge()
            val vm = PluginsTabViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp)

            vm.refreshBrowse()
            assertEquals(PluginsTabToast.BrowseRefreshed, vm.toastEvents.first())
            assertFalse(vm.uiState.value.isRefreshingBrowse)

            bridge.fetchResult = Result.failure(IOException("offline"))
            vm.refreshBrowse()
            assertEquals(PluginsTabToast.BrowseRefreshFailed("offline"), vm.toastEvents.first())
            assertFalse(vm.uiState.value.isRefreshingBrowse)

            bridge.fetchResult = Result.failure(CancellationException("cancelled"))
            vm.refreshBrowse()
            val latch = CountDownLatch(1)
            disp.executor.execute { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)
            assertFalse(vm.uiState.value.isRefreshingBrowse)
            assertNull(withTimeoutOrNull(50) { vm.toastEvents.first() })
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
