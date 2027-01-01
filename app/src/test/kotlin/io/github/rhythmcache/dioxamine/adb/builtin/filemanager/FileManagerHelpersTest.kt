package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.measureTimeMillis

class FileManagerHelpersTest {

    @Test
    fun listDirectory_cancelWhileReadBlocks_closesStreamAndFinishesQuickly() {
        val readStarted = CountDownLatch(1)
        val closedLatch = CountDownLatch(1)
        val closed = AtomicBoolean(false)

        val blockingStream = object : FileManagerStream {
            override suspend fun read(buffer: ByteArray): Int {
                readStarted.countDown()
                if (!closedLatch.await(5, TimeUnit.SECONDS)) {
                    throw AssertionError("Timed out waiting for close()")
                }
                throw IOException("Stream closed")
            }

            override suspend fun write(data: ByteArray) {}

            override fun close() {
                if (closed.compareAndSet(false, true)) {
                    closedLatch.countDown()
                }
            }
        }

        val elapsedMs = measureTimeMillis {
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    FileManagerHelpers.listDirectory(
                        openStream = { blockingStream },
                        targetPath = "/sdcard"
                    )
                }

                assertTrue("Expected stream.read() to start", readStarted.await(2, TimeUnit.SECONDS))
                job.cancel()
                job.join()
            }
        }

        assertTrue("Expected stream.close() to be called on cancel", closed.get())
        assertTrue("Expected cancelled job to finish quickly, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }

    @Test
    fun ensureDxlsDaemon_cancelWhileAbiReadBlocks_closesStreamAndFinishesQuickly() {
        val readStarted = CountDownLatch(1)
        val closedLatch = CountDownLatch(1)
        val closed = AtomicBoolean(false)

        val blockingAbiStream = object : FileManagerStream {
            override suspend fun read(buffer: ByteArray): Int {
                readStarted.countDown()
                if (!closedLatch.await(5, TimeUnit.SECONDS)) {
                    throw AssertionError("Timed out waiting for close()")
                }
                throw IOException("Stream closed")
            }

            override suspend fun write(data: ByteArray) {}

            override fun close() {
                if (closed.compareAndSet(false, true)) {
                    closedLatch.countDown()
                }
            }
        }

        val elapsedMs = measureTimeMillis {
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    FileManagerHelpers.ensureDxlsDaemon(
                        openStream = { service ->
                            if (service == "localabstract:dxls") {
                                throw IOException("not running")
                            }
                            blockingAbiStream
                        },
                        pushBinary = {},
                        daemonScope = this
                    )
                }

                assertTrue("Expected abiStream.read() to start", readStarted.await(2, TimeUnit.SECONDS))
                job.cancel()
                job.join()
            }
        }

        assertTrue("Expected abiStream.close() to be called on cancel", closed.get())
        assertTrue("Expected cancelled job to finish quickly, took ${elapsedMs}ms", elapsedMs < 2_000L)
    }
}
