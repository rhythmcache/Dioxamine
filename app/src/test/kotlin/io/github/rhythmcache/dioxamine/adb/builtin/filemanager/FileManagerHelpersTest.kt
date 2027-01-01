package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    @Test
    fun listDirectory_handlesSplitUtf8AndDoneSubstringInFilename() = runBlocking {
        val part1 = "{\"type\":\"meta\",\"readable\":true,\"writable\":true}\n" +
            "{\"type\":\"entry\",\"name\":\"foo\\\"type\\\":\\\"done\\\".txt\",\"ftype\":\"file\",\"size\":12}\n" +
            "{\"type\":\"entry\",\"name\":\"caf"
        val splitUtf8 = "café.txt".toByteArray(Charsets.UTF_8)
        // Split inside the 2-byte UTF-8 sequence for 'é' (0xC3 0xA9)
        val chunk1 = part1.toByteArray(Charsets.UTF_8) + byteArrayOf(0xC3.toByte())
        val chunk2 = byteArrayOf(0xA9.toByte()) + ".txt\",\"ftype\":\"file\",\"size\":5}\n{\"type\":\"done\"}\n".toByteArray(Charsets.UTF_8)

        val chunks = listOf(chunk1, chunk2)
        var idx = 0
        val stream = object : FileManagerStream {
            override suspend fun read(buffer: ByteArray): Int {
                if (idx >= chunks.size) return -1
                val src = chunks[idx++]
                src.copyInto(buffer)
                return src.size
            }

            override suspend fun write(data: ByteArray) {}
            override fun close() {}
        }

        val result = FileManagerHelpers.listDirectory(openStream = { stream }, targetPath = "/sdcard")
        val names = result.items.filterNot { it.isParentDir }.map { it.name }
        assertEquals(2, names.size)
        assertTrue(names.contains("foo\"type\":\"done\".txt"))
        assertTrue(names.any { it.endsWith("é.txt") })
    }
}
