package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PluginsTabViewModelTest {

    private class FakePluginsTabBridge : PluginsTabBridge {
        val installedFlow = MutableStateFlow<List<PluginManifest>>(emptyList())
        val updatesFlow = MutableStateFlow<Map<String, PluginUpdateInfo>>(emptyMap())
        val policies = mutableMapOf<Pair<String, PluginPermission>, PermissionPolicy>()
        val sessionGranted = mutableSetOf<Pair<String, PluginPermission>>()
        var uninstallResult = true
        var resetPermissionsCount = 0
        var dirSizeBytes = 4096L

        override fun pluginsDir(appContext: Context?): File? = null
        override fun computePluginDirSize(appContext: Context?, pluginId: String): Long = dirSizeBytes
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

        override fun resetPluginPermissions(
            appContext: Context?,
            permissionStore: PluginPermissionStore?,
            permissionGate: PluginPermissionGate?,
            pluginId: String,
        ) {
            resetPermissionsCount++
        }

        override fun readPermissionEntries(
            appContext: Context?,
            permissionStore: PluginPermissionStore?,
            permissionGate: PluginPermissionGate?,
            manifest: PluginManifest,
        ): List<PluginPermissionEntry> {
            return manifest.permissions.allList()
                .mapNotNull { PluginPermission.fromManifestString(it) }
                .map { perm ->
                    PluginPermissionEntry(
                        permission = perm,
                        policy = policies[manifest.id to perm] ?: PermissionPolicy.ASK,
                        isSessionGranted = (manifest.id to perm) in sessionGranted,
                        isSessionDenied = false,
                    )
                }
        }

        override fun setPermissionPolicy(
            appContext: Context?,
            permissionStore: PluginPermissionStore?,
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
    }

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
    fun showInfoDialog_loadsDirSizeOffMain() {
        val (scope, disp) = testScope()
        try {
            val bridge = FakePluginsTabBridge().apply { dirSizeBytes = 12345L }
            val vm = PluginsTabViewModel(
                bridge = bridge,
                scopeOverride = scope,
                mainDispatcher = disp,
                ioDispatcher = disp,
            )
            val manifest = sampleManifest()

            vm.showInfoDialog(manifest)
            val latch = CountDownLatch(1)
            disp.executor.execute { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)

            assertEquals(manifest, vm.uiState.value.infoDialogManifest)
            assertEquals(12345L, vm.uiState.value.infoDialogDirSizeBytes)

            vm.showInfoDialog(null)
            assertNull(vm.uiState.value.infoDialogManifest)
            assertNull(vm.uiState.value.infoDialogDirSizeBytes)
        } finally {
            scope.cancel()
            disp.close()
        }
    }
}
