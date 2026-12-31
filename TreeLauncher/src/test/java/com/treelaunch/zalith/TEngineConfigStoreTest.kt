package com.treelaunch.zalith

import com.treelaunch.zalith.tengine.TEngine
import com.treelaunch.zalith.tengine.TEngineConfig
import com.treelaunch.zalith.tengine.TEngineConfigStore
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TEngineConfigStoreTest {
    @Test fun preservesUnknownKeysStripsLegacyAndWritesAtomically() {
        val dir = Files.createTempDirectory("tengine").toFile()
        File(dir, "config.json").writeText(
            """{"futureKey":{"x":1},"enableNoError":2,"enableExtGL43":1,"multidrawModeArrays":"unroll"}"""
        )
        val store = TEngineConfigStore(dir)
        val cfg = store.load()
        assertEquals(2, cfg.enableNoError)
        cfg.maxGlslCacheSize = 512
        cfg.angleDepthClearFixMode = 1
        cfg.fsr1Setting = 3
        cfg.customGLVersion = 43
        store.save(cfg)
        val text = File(dir, "config.json").readText()
        assertTrue(text.contains("futureKey"))
        assertFalse("legacy GL43 key must be stripped", text.contains("enableExtGL43"))
        assertFalse(text.contains("multidrawModeArrays"))
        assertTrue(text.contains("\"angleDepthClearFixMode\": 1"))
        assertTrue(text.contains("\"fsr1Setting\": 3"))
        assertTrue(text.contains("\"customGLVersion\": 43"))
        assertFalse(File(dir, "config.json.tmp").exists())
        assertEquals(512, store.load().maxGlslCacheSize)
    }

    @Test fun defaultsMatchPinnedUpstream() {
        val cfg = TEngineConfig()
        assertEquals(1, cfg.enableANGLE)
        // Deliberate deviation from upstream Auto (0): ignore shader/program
        // errors by default, as MobileGlues notes 26.3+ needs it.
        assertEquals(2, cfg.enableNoError)
        assertFalse(cfg.enableExtComputeShader)
        assertTrue(cfg.enableExtTimerQuery)
        assertFalse(cfg.enableExtDirectStateAccess)
        assertEquals(0, cfg.angleDepthClearFixMode)
        assertEquals(32, cfg.maxGlslCacheSize)
        assertEquals(0, cfg.customGLVersion)
        assertEquals(0, cfg.fsr1Setting)
        assertNull(cfg.multidrawOrder)
    }

    @Test fun ensureSeedsDefaultsWhenAbsentAndIsIdempotent() {
        val filesDir = Files.createTempDirectory("tengine-ensure").toFile()
        val missingLegacy = File(filesDir, "no-legacy.json")
        val dir = TEngine.ensureConfigDir(filesDir, missingLegacy)
        val config = File(dir, "config.json")
        assertTrue(dir.isDirectory)
        assertTrue(config.isFile)
        val seeded = config.readText()
        assertTrue(seeded.contains("\"enableANGLE\": 1"))
        assertTrue(seeded.contains("\"enableNoError\": 2"))
        assertTrue(seeded.contains("\"maxGlslCacheSize\": 32"))
        assertFalse(seeded.contains("multidrawOrder"))
        // Second call must not overwrite user edits.
        config.writeText("""{"enableANGLE":2}""")
        TEngine.ensureConfigDir(filesDir, missingLegacy)
        assertEquals("""{"enableANGLE":2}""", config.readText())
    }

    @Test fun ensureMigratesValidLegacyCopyIfAbsent() {
        val filesDir = Files.createTempDirectory("tengine-migrate").toFile()
        val legacy = File(filesDir, "legacy.json")
        legacy.writeText("""{"enableANGLE":3,"customKey":7}""")
        val dir = TEngine.ensureConfigDir(filesDir, legacy)
        assertEquals(
            """{"enableANGLE":3,"customKey":7}""",
            File(dir, "config.json").readText()
        )
        // Existing app-private config wins over legacy on later calls.
        legacy.writeText("""{"enableANGLE":0}""")
        TEngine.ensureConfigDir(filesDir, legacy)
        assertTrue(File(dir, "config.json").readText().contains("\"enableANGLE\":3"))
    }

    @Test fun ensureSeedsDefaultsWhenLegacyCorruptOrNotObject() {
        for (bad in listOf("{broken", "[1,2]", "\"text\"", "")) {
            val filesDir = Files.createTempDirectory("tengine-bad-legacy").toFile()
            val legacy = File(filesDir, "legacy.json").apply { writeText(bad) }
            val dir = TEngine.ensureConfigDir(filesDir, legacy)
            val text = File(dir, "config.json").readText()
            assertTrue("bad legacy '$bad' must seed defaults", text.contains("\"enableANGLE\": 1"))
        }
    }

    @Test fun ensureNeverOverwritesCorruptExistingConfig() {
        val filesDir = Files.createTempDirectory("tengine-corrupt").toFile()
        val dir = File(filesDir, "mobileglues").apply { mkdirs() }
        File(dir, "config.json").writeText("{broken")
        val legacy = File(filesDir, "legacy.json").apply {
            writeText("""{"enableANGLE":3}""")
        }
        TEngine.ensureConfigDir(filesDir, legacy)
        assertEquals("{broken", File(dir, "config.json").readText())
    }

    @Test fun corruptConfigBackedUpNotDestroyed() {
        val dir = Files.createTempDirectory("tengine2").toFile()
        File(dir, "config.json").writeText("{broken")
        val store = TEngineConfigStore(dir); store.load()
        assertTrue(File(dir, "config.json.bak").exists())
        store.save(TEngineConfig(enableANGLE = 99))
        assertEquals(0, store.load().enableANGLE)
        assertFalse(store.isConfigReadable() && File(dir, "config.json").readText() == "{broken")
    }

    @Test fun resetAndMultidrawAutoAndCacheClear() {
        val dir = Files.createTempDirectory("tengine-reset").toFile()
        File(dir, "config.json").writeText(
            """{"enableANGLE":3,"multidrawOrder":"compute,unroll",""" +
                """"multidrawOrderArrays":"unroll","futureKey":1}"""
        )
        val store = TEngineConfigStore(dir)
        assertEquals("compute,unroll", store.load().multidrawOrder)
        store.resetMultidrawToAuto()
        val afterAuto = File(dir, "config.json").readText()
        assertFalse(afterAuto.contains("multidrawOrder"))
        assertTrue(afterAuto.contains("futureKey"))
        assertNull(store.load().multidrawOrder)

        File(dir, "glsl_cache.tmp").writeBytes(ByteArray(2048))
        assertEquals(2048L, store.glslCacheSizeBytes())
        assertTrue(store.clearGlslCache())
        assertEquals(0L, store.glslCacheSizeBytes())
        assertTrue(store.clearGlslCache())

        val defaults = store.resetToDefaults()
        assertEquals(TEngineConfig(), defaults)
        assertTrue(File(dir, "config.json.bak").exists())
        val reset = File(dir, "config.json").readText()
        assertFalse(reset.contains("futureKey"))
        assertTrue(reset.contains("\"enableANGLE\": 1"))
        assertTrue(store.isConfigReadable())
    }

    @Test fun glVersionClampMirrorsNative() {
        val dir = Files.createTempDirectory("tengine-gl").toFile()
        val store = TEngineConfigStore(dir)
        for ((wire, expected) in listOf(
            47 to 46, 38 to 33, 31 to 32, 0 to 0, -1 to 0, 43 to 43
        )) {
            File(dir, "config.json").writeText("""{"customGLVersion":$wire}""")
            assertEquals("wire $wire", expected, store.load().customGLVersion)
        }
        // Cache: absent defaults to 32, zero/negative disables as -1.
        File(dir, "config.json").writeText("""{}""")
        assertEquals(32, store.load().maxGlslCacheSize)
        File(dir, "config.json").writeText("""{"maxGlslCacheSize":0}""")
        assertEquals(-1, store.load().maxGlslCacheSize)
    }

    @Test fun logTail() {
        val dir = Files.createTempDirectory("tengine3").toFile()
        File(dir, "latest.log").writeText("hello")
        assertEquals("hello", TEngineConfigStore(dir).readLogTail())
        assertEquals("", TEngineConfigStore(File(dir, "nope")).readLogTail())
        File(dir, "latest.log").writeText("x".repeat(100_000) + "END")
        val tail = TEngineConfigStore(dir).readLogTail(1024)
        assertEquals(1024, tail.length)
        assertTrue(tail.endsWith("END"))
    }

    @Test fun multidrawOrderNormalisedLikeUpstream() {
        val dir = Files.createTempDirectory("tengine-md").toFile()
        val store = TEngineConfigStore(dir)
        // Case/separator-insensitive names, duplicates and unknown items
        // dropped; the surviving order is written back canonicalised.
        File(dir, "config.json").writeText(
            """{"multidrawOrder":"Compute, UNROLL, compute, bogus, multi-indirect"}"""
        )
        assertEquals("compute,unroll,multiindirect", store.load().multidrawOrder)
        store.save(store.load())
        assertTrue(File(dir, "config.json").readText()
            .contains("\"multidrawOrder\": \"compute,unroll,multiindirect\""))
        // Exact upstream default order and garbage both mean Auto (absent).
        File(dir, "config.json").writeText(
            """{"multidrawOrder":"native,multiindirect,multibasevertex,multiarrays,indirect,basevertex,unroll,compute"}"""
        )
        assertNull(store.load().multidrawOrder)
        File(dir, "config.json").writeText("""{"multidrawOrder":"bogus,also-bogus"}""")
        assertNull(store.load().multidrawOrder)
        store.save(store.load())
        assertFalse(File(dir, "config.json").readText().contains("multidrawOrder"))
    }

    @Test fun launchCountReadsStatsJson() {
        val dir = Files.createTempDirectory("tengine-stats").toFile()
        val store = TEngineConfigStore(dir)
        assertEquals(0, store.launchCount())
        File(dir, "stats.json").writeText("""{"launchCount":7,"future":1}""")
        assertEquals(7, store.launchCount())
        File(dir, "stats.json").writeText("""{"launchCount":-3}""")
        assertEquals(0, store.launchCount())
        File(dir, "stats.json").writeText("not json")
        assertEquals(0, store.launchCount())
    }
}
