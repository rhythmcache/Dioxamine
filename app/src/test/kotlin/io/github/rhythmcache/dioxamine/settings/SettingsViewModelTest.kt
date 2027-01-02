package io.github.rhythmcache.dioxamine.settings

import android.content.Context
import android.net.Uri
import io.github.rhythmcache.dioxamine.core.AppReleaseInfo
import io.github.rhythmcache.dioxamine.core.AppTheme
import io.github.rhythmcache.dioxamine.plugin.permissions.PermissionPolicy
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission
import io.github.rhythmcache.dioxamine.plugin.tab.PluginPermissionEntry
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionStore
import io.github.rhythmcache.dioxamine.plugin.data.PluginRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SettingsViewModelTest {

    private class FakeSettingsBridge : SettingsBridge {
        val prefFlow = MutableStateFlow(SettingsPrefState())
        val pluginsFlow = MutableStateFlow<List<PluginManifest>>(emptyList())
        var loggerEnabled = true
        var clearLogsCalls = 0
        var onClearLogsStarted: (() -> Unit)? = null
        var onClearLogsBlock: (() -> Unit)? = null
        var writeLogsCalls = 0
        var releaseGate: CompletableDeferred<Result<AppReleaseInfo>>? = null
        var releaseResult: Result<AppReleaseInfo> = Result.success(
            AppReleaseInfo(
                tagName = "v1.0",
                versionName = "1.0",
                releaseNotes = "",
                downloadUrl = "https://example.com/app.apk",
                htmlUrl = "https://example.com",
                isNewer = false,
            ),
        )
        val policyMap = mutableMapOf<Pair<String, PluginPermission>, PermissionPolicy>()

        override fun prefStateFlow(store: SettingsPreferencesStore): StateFlow<SettingsPrefState> = prefFlow
        override fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>> = pluginsFlow
        override suspend fun refreshPlugins(repo: PluginRepository) {}
        override fun setThemeMode(store: SettingsPreferencesStore, mode: AppTheme) {
            prefFlow.value = prefFlow.value.copy(themeMode = mode)
        }

        override fun setUseMonet(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setLoggingEnabled(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setAllowCustomValues(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setAutoRecord(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setKeepAlive(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setDetectLocalhost(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setAutoConnectLocalhost(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setPluginWebViewDebug(store: SettingsPreferencesStore, enabled: Boolean) {}
        override fun setAppLoggerEnabled(enabled: Boolean) {
            loggerEnabled = enabled
        }

        override fun readUriBytes(appContext: Context?, uri: Uri): ByteArray? = null
        override fun writeTextToUri(appContext: Context?, uri: Uri, text: String) {}
        override fun writeLogsZipToUri(appContext: Context?, uri: Uri) {
            writeLogsCalls++
        }

        override fun clearPersistedLogs() {
            onClearLogsStarted?.invoke()
            onClearLogsBlock?.invoke()
            clearLogsCalls++
        }

        override suspend fun fetchLatestRelease(): Result<AppReleaseInfo> {
            return releaseGate?.await() ?: releaseResult
        }

        override fun readPluginPermissions(
            permissionStore: PluginPermissionStore?,
            plugins: List<PluginManifest>,
        ): Map<String, List<PluginPermissionEntry>> =
            plugins.associate { p ->
                p.id to p.permissions.allList().mapNotNull { PluginPermission.fromManifestString(it) }.map { perm ->
                    PluginPermissionEntry(
                        permission = perm,
                        policy = policyMap[p.id to perm] ?: PermissionPolicy.ASK,
                        isSessionGranted = false,
                        isSessionDenied = false,
                    )
                }
            }

        override fun setPluginPermissionPolicy(
            permissionStore: PluginPermissionStore?,
            pluginId: String,
            permission: PluginPermission,
            policy: PermissionPolicy,
        ) {
            policyMap[pluginId to permission] = policy
        }

        override fun resetAllPluginPermissions(permissionStore: PluginPermissionStore?) {
            policyMap.clear()
        }
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    @Test
    fun checkForUpdates_guardsDuplicates_andRethrowsCancellation() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeSettingsBridge()
            val gate = CompletableDeferred<Result<AppReleaseInfo>>()
            bridge.releaseGate = gate
            val vm = SettingsViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp, ioDispatcher = disp)

            vm.checkForUpdates()
            assertTrue(vm.uiState.value.isCheckingUpdate)
            assertEquals(SettingsToast.UpdateChecking, vm.toastEvents.first())

            // Duplicate tap ignored while checking.
            vm.checkForUpdates()
            assertNull(withTimeoutOrNull(30) { vm.toastEvents.first() })

            gate.complete(Result.failure(CancellationException("cancelled")))
            val latch = CountDownLatch(1)
            disp.executor.execute { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)

            assertFalse(vm.uiState.value.isCheckingUpdate)
            assertNull(withTimeoutOrNull(30) { vm.toastEvents.first() })
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun clearLogs_runsNonCancellableEvenIfScopeCancelled() = runBlocking {
        val (scope, disp) = testScope()
        val ioDisp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val started = CountDownLatch(1)
            val allowFinish = CountDownLatch(1)
            val bridge = FakeSettingsBridge().apply {
                onClearLogsStarted = { started.countDown() }
                onClearLogsBlock = { allowFinish.await(2, TimeUnit.SECONDS) }
            }
            val vm = SettingsViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp, ioDispatcher = ioDisp)

            vm.clearLogs()
            assertTrue(started.await(2, TimeUnit.SECONDS))
            scope.cancel()
            allowFinish.countDown()

            val latch = CountDownLatch(1)
            ioDisp.executor.execute { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)

            assertEquals(1, bridge.clearLogsCalls)
        } finally {
            disp.close()
            ioDisp.close()
        }
    }

    @Test
    fun importCustomKey_loadsBytesEvenIfScopeCancelledMidRead() = runBlocking {
        val (scope, disp) = testScope()
        val ioDisp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val bridge = FakeSettingsBridge()
            val vm = SettingsViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp, ioDispatcher = ioDisp)

            val readStarted = CountDownLatch(1)
            val allowReadFinish = CountDownLatch(1)
            val loadedLatch = CountDownLatch(1)
            var loadedBytes: ByteArray? = null

            vm.importCustomKeyWithReader(
                readKeyBytes = {
                    readStarted.countDown()
                    allowReadFinish.await(2, TimeUnit.SECONDS)
                    byteArrayOf(1, 2, 3)
                },
                onKeyBytesLoaded = { bytes ->
                    loadedBytes = bytes
                    loadedLatch.countDown()
                },
            )

            assertTrue(readStarted.await(2, TimeUnit.SECONDS))
            scope.cancel()
            allowReadFinish.countDown()

            assertTrue(loadedLatch.await(2, TimeUnit.SECONDS))
            assertArrayEquals(byteArrayOf(1, 2, 3), loadedBytes)
        } finally {
            disp.close()
            ioDisp.close()
        }
    }
}
