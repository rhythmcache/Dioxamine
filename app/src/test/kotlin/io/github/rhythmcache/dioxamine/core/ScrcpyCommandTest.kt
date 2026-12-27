package io.github.rhythmcache.dioxamine.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrcpyCommandTest {
    @Test
    fun `kill command targets one scid and not its own shell`() {
        val command = Constants.scrcpyKillCommand(Constants.SCRCPY_SCID_MIRROR)
        val pattern = Regex(command.substringAfter("'").substringBefore("'"))
        assertTrue(pattern.containsMatchIn("app_process / ScrcpyLauncher scid=${Constants.SCRCPY_SCID_MIRROR}"))
        assertFalse(pattern.containsMatchIn("app_process / Server 5.0.1 scid=${Constants.SCRCPY_SCID_TOUCHPAD}"))
        assertFalse(pattern.containsMatchIn(command))
    }

    @Test
    fun `scrcpy options stay off the process command line`() {
        val command = Constants.scrcpyServerCommand(Constants.SCRCPY_SCID_MIRROR, "max_fps=60 ".repeat(50))
        val processArgs = command.substring(command.indexOf("app_process"))
        assertEquals("app_process / ScrcpyLauncher scid=${Constants.SCRCPY_SCID_MIRROR}", processArgs)
    }
}
