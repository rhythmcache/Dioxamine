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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

class PluginsTabViewModelTest {

    private class FakePluginsTabBridge : PluginsTabBridge {
        val installedFlow = MutableStateFlow<List<PluginManifest>>(emptyList())
        val updatesFlow = MutableStateFlow<Map<String, PluginUpdateInfo>>(emptyMap())
        val policies = mutableMapOf<Pair<String, PluginPermission>, PermissionPolicy>()
        val sessionGranted = mutableSetOf<Pair<String, PluginPermission>>()
        var lastPassedPermissionStore: PluginPermissionStore? = null
        var uninstallResult = true
        var resetPermissionsCount = 0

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

        override fun resetPluginPermissions(
            appContext: Context?,
            permissionStore: PluginPermissionStore?,
            permissionGate: PluginPermissionGate?,
            pluginId: String,
        ) {
            lastPassedPermissionStore = permissionStore
            resetPermissionsCount++
        }

        override fun readPermissionEntries(
            appContext: Context?,
            permissionStore: PluginPermissionStore?,
            permissionGate: PluginPermissionGate?,
            manifest: PluginManifest,
        ): List<PluginPermissionEntry> {
            lastPassedPermissionStore = permissionStore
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
            lastPassedPermissionStore = permissionStore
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
    fun permissionDialog_rereadsPoliciesAfterEveryWrite_andForwardsExplicitStore() {
        val (scope, disp) = testScope()
        try {
            val bridge = FakePluginsTabBridge()
            bridge.sessionGranted.add("plug.a" to PluginPermission.SHELL)
            val vm = PluginsTabViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp)
            val manifest = sampleManifest()
            val explicitStore = PluginPermissionStore::class.java.let { null as PluginPermissionStore? }

            vm.showPermissionsDialog(manifest)
            assertEquals(1, vm.uiState.value.permissionDialogEntries.size)
            assertEquals(PermissionPolicy.ASK, vm.uiState.value.permissionDialogEntries.first().policy)
            assertTrue(vm.uiState.value.permissionDialogEntries.first().isSessionGranted)
            assertSame(explicitStore, bridge.lastPassedPermissionStore)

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
}
