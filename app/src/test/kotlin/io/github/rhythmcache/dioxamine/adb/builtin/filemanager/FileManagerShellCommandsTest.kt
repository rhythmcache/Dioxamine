package io.github.rhythmcache.dioxamine.adb.builtin.filemanager

import org.junit.Assert.assertEquals
import org.junit.Test

class FileManagerShellCommandsTest {

    @Test
    fun buildCreateFolderCommand_quotesNamesWithSingleQuotesAndSpaces() {
        val cmd = FileManagerHelpers.buildCreateFolderCommand("/sdcard/my 'folder' name")
        assertEquals("mkdir -p '/sdcard/my '\\''folder'\\'' name'", cmd)
    }

    @Test
    fun buildRenameCommand_quotesBothPathsWithQuotesAndSpecialChars() {
        val cmd = FileManagerHelpers.buildRenameCommand("/sdcard/a'b.txt", "/sdcard/c'd;rm -rf /")
        assertEquals("mv '/sdcard/a'\\''b.txt' '/sdcard/c'\\''d;rm -rf /'", cmd)
    }

    @Test
    fun buildDeleteCommand_quotesPathWithQuotes() {
        val cmd = FileManagerHelpers.buildDeleteCommand("/sdcard/it's a file.txt")
        assertEquals("rm -rf '/sdcard/it'\\''s a file.txt'", cmd)
    }
}
