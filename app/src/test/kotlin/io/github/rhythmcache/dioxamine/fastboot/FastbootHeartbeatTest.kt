package io.github.rhythmcache.dioxamine.fastboot

import io.github.rhythmcache.fastboot.FastbootClient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class FastbootHeartbeatTest {

    @Test
    fun probeTcpSessionAlive_unblocksAndReturnsNull_whenServerHandshakesThenHangs() {
        val server = ServerSocket(0)
        val serverReady = CountDownLatch(1)
        val holdOpen = CountDownLatch(1)

        val serverThread = thread(isDaemon = true) {
            runCatching {
                server.accept().use { clientSocket ->
                    val input = clientSocket.getInputStream()
                    val output = clientSocket.getOutputStream()

                    // 1. Read "FB01" handshake and reply "FB01"
                    val handshake = ByteArray(4)
                    var read = 0
                    while (read < 4) {
                        val n = input.read(handshake, read, 4 - read)
                        if (n < 0) return@use
                        read += n
                    }
                    output.write("FB01".toByteArray(Charsets.US_ASCII))
                    output.flush()
                    serverReady.countDown()

                    // 2. Drain incoming "getvar:version" frame and then never reply
                    val header = ByteArray(8)
                    var hRead = 0
                    while (hRead < 8) {
                        val n = input.read(header, hRead, 8 - hRead)
                        if (n < 0) return@use
                        hRead += n
                    }
                    holdOpen.await(5, TimeUnit.SECONDS)
                }
            }
        }

        try {
            val client = FastbootClient.connectTcp("127.0.0.1", server.localPort)
            assertTrue(serverReady.await(2, TimeUnit.SECONDS))

            val commandMutex = Mutex()
            var probeResult: Boolean? = true
            val elapsedMs = kotlin.system.measureTimeMillis {
                runBlocking {
                    assertTrue(commandMutex.tryLock())
                    try {
                        probeResult = probeTcpSessionAlive(client, timeoutMs = 250L)
                    } finally {
                        commandMutex.unlock()
                    }
                }
            }

            assertNull("Expected timeout (null) when server hangs after handshake", probeResult)
            assertTrue("Expected watchdog to unblock well before 3s, took ${elapsedMs}ms", elapsedMs < 3_000L)
            assertTrue("Expected commandMutex to be released", commandMutex.tryLock())
            commandMutex.unlock()
        } finally {
            holdOpen.countDown()
            runCatching { server.close() }
            serverThread.join(1000)
        }
    }
}
