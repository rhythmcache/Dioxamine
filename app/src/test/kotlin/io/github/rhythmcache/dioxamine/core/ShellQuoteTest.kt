package io.github.rhythmcache.dioxamine.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ShellQuoteTest {
    /** Runs a real shell, so the test checks what a shell makes of the quoting. */
    private fun echo(arg: String): String {
        val process = ProcessBuilder("sh", "-c", "printf %s ${shellQuote(arg)}").start()
        return process.inputStream.readBytes().toString(Charsets.UTF_8)
    }

    @Test
    fun `special characters stay literal`() {
        listOf("plain", "it's", "''", "a b", "\$(id)", "`id`", "x'; echo hacked; '", "a\\b", "été 日本", "*").forEach {
            assertEquals(it, echo(it))
        }
    }
}
