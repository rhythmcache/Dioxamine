package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import org.junit.Assert.assertEquals
import org.junit.Test

class FileManagerShellCommandsTest {

    @Test
    fun buildCreateFolderCommand_quotesNamesWithSingleQuotesAndSpaces() {
        val cmd = buildCreateFolderCommand("/sdcard/my 'folder' name")
        assertEquals("mkdir -p '/sdcard/my '\\''folder'\\'' name'", cmd)
    }

    @Test
    fun buildRenameCommand_quotesBothPathsWithQuotesAndSpecialChars() {
        val cmd = buildRenameCommand("/sdcard/a'b.txt", "/sdcard/c'd;rm -rf /")
        assertEquals("mv '/sdcard/a'\\''b.txt' '/sdcard/c'\\''d;rm -rf /'", cmd)
    }

    @Test
    fun buildDeleteCommand_quotesPathWithQuotes() {
        val cmd = buildDeleteCommand("/sdcard/it's a file.txt")
        assertEquals("rm -rf '/sdcard/it'\\''s a file.txt'", cmd)
    }
}
