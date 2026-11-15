package com.treelaunch.zalith

import android.app.Application
import net.kdt.pojavlaunch.utils.ZipUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipFile

/** Regression coverage for archive extraction paths that come from downloaded/user-picked files. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ZipUtilsSecurityTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun zipExtractionRejectsEntriesThatEscapeDestination() {
        val archive = File(temporaryFolder.root, "crafted.zip")
        val destination = File(temporaryFolder.root, "output")
        val outside = File(temporaryFolder.root, "outside.txt")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("overrides/../../outside.txt"))
            zip.write("owned".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("overrides/config.txt"))
            zip.write("safe".toByteArray())
            zip.closeEntry()
        }

        ZipFile(archive).use { zip -> ZipUtils.zipExtract(zip, "overrides/", destination) }

        assertFalse("A traversal entry must not write outside the destination", outside.exists())
        assertTrue(File(destination, "config.txt").isFile)
        assertEquals("safe", File(destination, "config.txt").readText())
    }

    @Test
    fun zipExtractionAllowsEntriesInsideDestination() {
        val archive = File(temporaryFolder.root, "normal.zip")
        val destination = File(temporaryFolder.root, "output")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("overrides/nested/config.txt"))
            zip.write("ok".toByteArray())
            zip.closeEntry()
        }

        ZipFile(archive).use { zip -> ZipUtils.zipExtract(zip, "overrides/", destination) }

        assertEquals("ok", File(destination, "nested/config.txt").readText())
    }
}
