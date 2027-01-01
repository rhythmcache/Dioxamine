package io.github.rhythmcache.dioxamine.adb.builtin.misc

import io.github.rhythmcache.dioxamine.core.ShellExecResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MiscViewModelTest {

    @Test
    fun clientChangeDuringPackageDetection_doesNotOpenClearDialog() {
        val detectionStarted = CountDownLatch(1)
        val allowDetectionToReturn = CountDownLatch(1)
        val shellReturned = CountDownLatch(1)

        val oldClient = object : MiscDeviceClient {
            override suspend fun executeShellResult(command: String, supportsShellV2: Boolean): ShellExecResult {
                detectionStarted.countDown()
                allowDetectionToReturn.await(2, TimeUnit.SECONDS)
                shellReturned.countDown()
                return ShellExecResult(
                    output = "mResumedActivity: ActivityRecord{123 u0 com.example.app/.MainActivity t1}",
                    isSuccess = true,
                    exitCode = 0,
                )
            }
        }

        val newClient = object : MiscDeviceClient {
            override suspend fun executeShellResult(command: String, supportsShellV2: Boolean): ShellExecResult {
                return ShellExecResult(output = "", isSuccess = true, exitCode = 0)
            }
        }

        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val vm = MiscViewModel(
                initialClient = oldClient,
                initialSupportsShellV2 = true,
                scopeOverride = testScope,
            )

            vm.requestClearForegroundApp()
            assertTrue("Expected detection shell call to start", detectionStarted.await(2, TimeUnit.SECONDS))

            // Switch devices while package detection is blocked
            vm.updateConnection(newClient, supportsShellV2 = true)

            // Allow the old blocking shell call to return
            allowDetectionToReturn.countDown()
            assertTrue("Expected old shell call to return", shellReturned.await(2, TimeUnit.SECONDS))
            Thread.sleep(50)

            assertNull(
                "Clear dialog must not open with old device's package after client switch",
                vm.uiState.value.pendingClearPackage
            )
        } finally {
            allowDetectionToReturn.countDown()
            testScope.cancel()
        }
    }
}
