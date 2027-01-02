package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PluginsBrowseViewModelTest {

    private class FakeBrowseBridge : PluginsBrowseBridge {
        val installedFlow = MutableStateFlow<List<PluginManifest>>(emptyList())
        var cachedFeed: CachedPluginFeed? = CachedPluginFeed(updated = "2027-01-01T00:00:00Z", fetchedAtMs = 1000L, plugins = emptyList())
        var fetchResult: Result<CachedPluginFeed> = Result.success(cachedFeed!!)
        var fetchGate: CompletableDeferred<Result<CachedPluginFeed>>? = null
        var fetchCancelled = false

        override fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>> = installedFlow
        override fun loadOnlineCache(appContext: Context?): CachedPluginFeed? = cachedFeed
        override suspend fun fetchOnlineFeed(appContext: Context?): Result<CachedPluginFeed> {
            val gate = fetchGate
            if (gate != null) {
                return try {
                    gate.await()
                } catch (e: CancellationException) {
                    fetchCancelled = true
                    throw e
                }
            }
            return fetchResult
        }

        override suspend fun downloadAndInstallOnlinePlugin(
            appContext: Context?,
            repo: PluginRepository,
            plugin: PluginIndexItem,
        ): PluginInstallResult = PluginInstallResult.Error("unused")
    }

    private fun testScope(): Pair<CoroutineScope, kotlinx.coroutines.ExecutorCoroutineDispatcher> {
        val disp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        return CoroutineScope(SupervisorJob() + disp) to disp
    }

    @Test
    fun refresh_emitsSuccessOrFailureToast_andRethrowsCancellation() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeBrowseBridge()
            val vm = PluginsBrowseViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp)

            vm.refresh()
            assertEquals(PluginsBrowseToast.Refreshed, vm.toastEvents.first())
            val done1 = CountDownLatch(1)
            disp.executor.execute { done1.countDown() }
            done1.await(2, TimeUnit.SECONDS)
            assertFalse(vm.uiState.value.isRefreshing)

            bridge.fetchResult = Result.failure(IOException("offline"))
            vm.refresh()
            assertEquals(PluginsBrowseToast.RefreshFailed("offline"), vm.toastEvents.first())
            val done2 = CountDownLatch(1)
            disp.executor.execute { done2.countDown() }
            done2.await(2, TimeUnit.SECONDS)
            assertFalse(vm.uiState.value.isRefreshing)

            bridge.fetchResult = Result.failure(CancellationException("cancelled"))
            vm.refresh()
            val latch = CountDownLatch(1)
            disp.executor.execute { latch.countDown() }
            latch.await(2, TimeUnit.SECONDS)
            assertFalse(vm.uiState.value.isRefreshing)
            assertNull(withTimeoutOrNull(50) { vm.toastEvents.first() })
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun browseStateResets_andJobsCancel_whenScopeIsCancelled() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeBrowseBridge()
            val gate = CompletableDeferred<Result<CachedPluginFeed>>()
            bridge.fetchGate = gate

            val vm1 = PluginsBrowseViewModel(bridge = bridge, scopeOverride = scope, mainDispatcher = disp)
            vm1.updateSearchQuery("adb")
            vm1.selectDetailPlugin(
                PluginIndexItem(
                    id = "plug.x",
                    name = "Plug X",
                    version = "1.0",
                    versionCode = 1,
                    download = "https://example.com/x.zip",
                ),
            )
            vm1.refresh()

            val started = CountDownLatch(1)
            disp.executor.execute { started.countDown() }
            started.await(2, TimeUnit.SECONDS)
            assertTrue(vm1.uiState.value.isRefreshing)

            // Clearing the ViewModel's scope cancels in-flight browse jobs, and a fresh VM resets UI state.
            scope.cancel()
            val cancelled = CountDownLatch(1)
            disp.executor.execute { cancelled.countDown() }
            cancelled.await(2, TimeUnit.SECONDS)
            assertTrue(bridge.fetchCancelled)

            val (scope2, disp2) = testScope()
            try {
                val vm2 = PluginsBrowseViewModel(bridge = FakeBrowseBridge(), scopeOverride = scope2, mainDispatcher = disp2)
                assertEquals("", vm2.uiState.value.searchQuery)
                assertNull(vm2.uiState.value.selectedDetailPlugin)
                assertFalse(vm2.uiState.value.isRefreshing)
            } finally {
                scope2.cancel()
                disp2.close()
            }
        } finally {
            disp.close()
        }
    }

    @Test
    fun refresh_ignoresDuplicateCallsWhileInFlight() = runBlocking {
        val (scope, disp) = testScope()
        try {
            val bridge = FakeBrowseBridge()
            val gate = CompletableDeferred<Result<CachedPluginFeed>>()
            bridge.fetchGate = gate
            var fetchCalls = 0
            val countingBridge = object : PluginsBrowseBridge by bridge {
                override suspend fun fetchOnlineFeed(appContext: Context?): Result<CachedPluginFeed> {
                    fetchCalls++
                    return bridge.fetchOnlineFeed(appContext)
                }
            }
            val vm = PluginsBrowseViewModel(bridge = countingBridge, scopeOverride = scope, mainDispatcher = disp)

            vm.refresh()
            val started = CountDownLatch(1)
            disp.executor.execute { started.countDown() }
            started.await(2, TimeUnit.SECONDS)
            assertTrue(vm.uiState.value.isRefreshing)

            vm.refresh()
            assertEquals(1, fetchCalls)

            gate.complete(Result.success(bridge.cachedFeed!!))
            assertEquals(PluginsBrowseToast.Refreshed, vm.toastEvents.first())
        } finally {
            scope.cancel()
            disp.close()
        }
    }

    @Test
    fun initFeed_setsIsLoadingTrueDuringCacheRead_andResetsOnCompletion() {
        val (scope, disp) = testScope()
        val ioDisp = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val cacheStarted = CountDownLatch(1)
            val allowCacheReturn = CountDownLatch(1)
            val feed = CachedPluginFeed(updated = "2027-01-01T00:00:00Z", fetchedAtMs = 1000L, plugins = emptyList())
            val bridge = object : PluginsBrowseBridge {
                val installedFlow = MutableStateFlow<List<PluginManifest>>(emptyList())
                override fun installedPluginsFlow(repo: PluginRepository): StateFlow<List<PluginManifest>> = installedFlow
                override fun loadOnlineCache(appContext: Context?): CachedPluginFeed? {
                    cacheStarted.countDown()
                    allowCacheReturn.await(2, TimeUnit.SECONDS)
                    return feed
                }

                override suspend fun fetchOnlineFeed(appContext: Context?): Result<CachedPluginFeed> =
                    Result.success(feed)

                override suspend fun downloadAndInstallOnlinePlugin(
                    appContext: Context?,
                    repo: PluginRepository,
                    plugin: PluginIndexItem,
                ): PluginInstallResult = PluginInstallResult.Error("unused")
            }

            val vm = PluginsBrowseViewModel(
                bridge = bridge,
                scopeOverride = scope,
                mainDispatcher = disp,
                ioDispatcher = ioDisp,
            )

            // Trigger initFeed via refresh-guarded bind? Call initFeed indirectly by binding a repo-less mock?
            // Use reflection to invoke private initFeed() or verify via bind-less path:
            val initMethod = PluginsBrowseViewModel::class.java.getDeclaredMethod("initFeed")
            initMethod.isAccessible = true
            initMethod.invoke(vm)

            assertTrue(cacheStarted.await(2, TimeUnit.SECONDS))
            assertTrue(vm.uiState.value.isLoading)

            allowCacheReturn.countDown()
            val ioDone = CountDownLatch(1)
            ioDisp.executor.execute { ioDone.countDown() }
            ioDone.await(2, TimeUnit.SECONDS)
            val mainDone = CountDownLatch(1)
            disp.executor.execute { mainDone.countDown() }
            mainDone.await(2, TimeUnit.SECONDS)

            assertFalse(vm.uiState.value.isLoading)
            assertEquals(feed, vm.uiState.value.feedData)
        } finally {
            scope.cancel()
            disp.close()
            ioDisp.close()
        }
    }
}
