package com.treelaunch.zalith

import com.treelaunch.zalith.tengine.TEngineConfig
import com.treelaunch.zalith.tengine.TEngineConfigStore
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TEngineConfigStoreTest {
    @Test fun preservesUnknownKeysAndWritesAtomically() {
        val dir = Files.createTempDirectory("tengine").toFile()
        File(dir, "config.json").writeText("""{"futureKey":{"x":1},"enableNoError":1}""")
        val store = TEngineConfigStore(dir)
        val cfg = store.load(); assertTrue(cfg.enableNoError)
        cfg.enableExtGL43 = true; cfg.maxGlslCacheSize = 512; store.save(cfg)
        val text = File(dir, "config.json").readText()
        assertTrue(text.contains("futureKey")); assertTrue(text.contains("\"enableExtGL43\": 1"))
        assertFalse(File(dir, "config.json.tmp").exists())
        assertEquals(512, store.load().maxGlslCacheSize)
    }
    @Test fun corruptConfigBackedUpNotDestroyed() {
        val dir = Files.createTempDirectory("tengine2").toFile()
        File(dir, "config.json").writeText("{broken")
        val store = TEngineConfigStore(dir); store.load()
        assertTrue(File(dir, "config.json.bak").exists())
        store.save(TEngineConfig(enableANGLE = 99))
        assertEquals(0, store.load().enableANGLE)
    }
    @Test fun logTail() {
        val dir = Files.createTempDirectory("tengine3").toFile()
        File(dir, "latest.log").writeText("hello")
        assertEquals("hello", TEngineConfigStore(dir).readLogTail())
        assertEquals("", TEngineConfigStore(File(dir, "nope")).readLogTail())
    }
}
