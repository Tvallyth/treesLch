package com.treelaunch.zalith

import android.app.Application
import com.treelaunch.zalith.utils.file.FileTools
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pure tests for the file-name helpers used by the file picker / rename dialog.
 *
 * The rename dialog used to compute the suffix inline with
 * `name.substring(name.lastIndexOf('.'))`, which throws StringIndexOutOfBoundsException for a
 * dotless file such as "README" or "Makefile" (lastIndexOf returns -1). These tests lock the
 * safe behaviour of [FileTools.getFileExtension] so the dialog opens instead of crashing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class FileToolsTest {

    @Test
    fun extensionOfNormalFile() {
        assertEquals(".txt", FileTools.getFileExtension("notes.txt"))
        assertEquals(".json", FileTools.getFileExtension("index.json"))
    }

    @Test
    fun extensionOfFileWithMultipleDots() {
        // Only the last dot counts for a suffix.
        assertEquals(".gz", FileTools.getFileExtension("archive.tar.gz"))
    }

    @Test
    fun extensionOfFileWithoutDotIsEmpty() {
        // The crash case: "README", "Makefile", "LICENSE" must not throw and must yield "".
        assertEquals("", FileTools.getFileExtension("README"))
        assertEquals("", FileTools.getFileExtension("Makefile"))
        assertEquals("", FileTools.getFileExtension("LICENSE"))
    }

    @Test
    fun extensionOfDotfileIsWholeName() {
        // A leading-dot file (".gitignore") keeps its whole name as the suffix, never throws.
        assertEquals(".gitignore", FileTools.getFileExtension(".gitignore"))
    }

    @Test
    fun extensionOfFileEndingWithDotIsEmpty() {
        assertEquals("", FileTools.getFileExtension("file."))
    }
}
