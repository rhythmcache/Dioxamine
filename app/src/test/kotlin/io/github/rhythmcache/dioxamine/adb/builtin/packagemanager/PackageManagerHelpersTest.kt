package io.github.rhythmcache.dioxamine.adb.builtin.packagemanager

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.measureTimeMillis

class PackageManagerHelpersTest {

    @Test
    fun streamPackages_cancelWhileKillStreamReadBlocks_closesStreamAndFinishesQuickly() {
        val readStarted = CountDownLatch(1)
        val closedLatch = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        val execOpened = AtomicBoolean(false)

        val blockingKillStream = object : PackageAgentStream {
            override suspend fun read(buffer: ByteArray): Int {
                readStarted.countDown()
                if (!closedLatch.await(5, TimeUnit.SECONDS)) {
                    throw AssertionError("Timed out waiting for close()")
                }
                throw IOException("Stream closed")
            }

            override suspend fun recv(): ByteArray? = null

            override fun close() {
                if (closed.compareAndSet(false, true)) {
                    closedLatch.countDown()
                }
            }
        }

        val elapsedMs = measureTimeMillis {
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    PackageManagerHelpers.streamPackages(
                        openStream = { service ->
                            if (service.startsWith("exec:")) {
                                execOpened.set(true)
                            }
                            blockingKillStream
                        },
                        pushAgentJar = {},
                        onItem = {}
                    )
                }

                assertTrue("Expected killStream.read() to start", readStarted.await(2, TimeUnit.SECONDS))
                job.cancel()
                job.join()
            }
        }

        assertTrue("Expected killStream.close() to be called on cancel", closed.get())
        assertFalse("Expected exec stream not to open after killStream cancel", execOpened.get())
        assertTrue("Expected cancelled job to finish quickly, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }

    @Test
    fun streamPackages_cancelWhileExecStreamRecvBlocks_closesStreamAndFinishesQuickly() {
        val recvStarted = CountDownLatch(1)
        val closedLatch = CountDownLatch(1)
        val execClosed = AtomicBoolean(false)

        val quickKillStream = object : PackageAgentStream {
            override suspend fun read(buffer: ByteArray): Int = -1
            override suspend fun recv(): ByteArray? = null
            override fun close() {}
        }

        val blockingExecStream = object : PackageAgentStream {
            override suspend fun read(buffer: ByteArray): Int = -1

            override suspend fun recv(): ByteArray? {
                recvStarted.countDown()
                if (!closedLatch.await(5, TimeUnit.SECONDS)) {
                    throw AssertionError("Timed out waiting for close()")
                }
                throw IOException("Stream closed")
            }

            override fun close() {
                if (execClosed.compareAndSet(false, true)) {
                    closedLatch.countDown()
                }
            }
        }

        val elapsedMs = measureTimeMillis {
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    PackageManagerHelpers.streamPackages(
                        openStream = { service ->
                            if (service.startsWith("exec:")) blockingExecStream else quickKillStream
                        },
                        pushAgentJar = {},
                        onItem = {}
                    )
                }

                assertTrue("Expected exec stream recv() to start", recvStarted.await(2, TimeUnit.SECONDS))
                job.cancel()
                job.join()
            }
        }

        assertTrue("Expected exec stream close() to be called on cancel", execClosed.get())
        assertTrue("Expected cancelled job to finish quickly, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }
}
