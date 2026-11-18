package com.treelaunch.zalith

import com.treelaunch.zalith.feature.skin.SkinLibrary
import com.treelaunch.zalith.utils.AtomicJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Guards the fixes for "a truncated JSON file silently wiped all settings/skins". */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class AtomicJsonTest {

    @Test
    fun writeReplacesTheWholeFile() {
        val dir = File(System.getProperty("java.io.tmpdir"), "tl-atomic-${System.nanoTime()}")
        dir.mkdirs()
        val file = File(dir, "index.json")
        file.writeText("{\"old\":\"aaaaaaaaaaaaaaaaaaaaaaaa\"}")
        assertTrue(AtomicJson.write(file, "{\"new\":1}"))
        assertEquals("{\"new\":1}", file.readText())
        assertFalse(File(dir, "index.json.tmp").exists())
    }

    @Test
    fun storedNamesCannotEscapeTheLibrary() {
        assertTrue(SkinLibrary.isValidStoredName("550e8400-e29b-41d4-a716-446655440000.png"))
        assertFalse(SkinLibrary.isValidStoredName("../../outside.png"))
        assertFalse(SkinLibrary.isValidStoredName("/absolute/path.png"))
        assertFalse(SkinLibrary.isValidStoredName("a/b.png"))
        assertFalse(SkinLibrary.isValidStoredName(".."))
    }
}
