package com.treelaunch.zalith

import com.treelaunch.zalith.renderer.renderers.TEngineRenderer
import com.treelaunch.zalith.tengine.TEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TEngineRendererTest {
    @Test fun identityDoesNotCollideWithExternalPlugin() {
        val dir = Files.createTempDirectory("tengine-renderer").toFile()
        val renderer = TEngineRenderer({ dir }, { "/data/app/lib/arm64" })
        assertEquals("opengles3", renderer.getRendererId())
        assertEquals("TEngine (MobileGlues)", renderer.getRendererName())
        // Reusing the plugin package id would unregister the external override.
        assertNotEquals(TEngine.MOBILEGLUES_PACKAGE, renderer.getUniqueIdentifier())
        assertEquals(TEngine.BUILTIN_UNIQUE_ID, renderer.getUniqueIdentifier())
        assertEquals("/data/app/lib/arm64/libmobileglues.so", renderer.getRendererLibrary())
        assertEquals("/data/app/lib/arm64/libmobileglues.so", renderer.getRendererEGL())
        assertTrue(renderer.getDlopenLibrary().value.isEmpty())
    }

    @Test fun envMirrorsPluginManifestWithAppPrivateDir() {
        val dir = Files.createTempDirectory("tengine-env").toFile()
        val env = TEngine.builtinEnv(dir)
        assertEquals("3", env["LIBGL_ES"])
        assertEquals("libmobileglues.so", env["POJAVEXEC_EGL"])
        assertEquals("libmobileglues.so", env["LIBGL_EGL"])
        assertEquals("1", env["MG_COUNT_LAUNCH"])
        assertEquals(File(dir, "mobileglues").absolutePath, env["MG_DIR_PATH"])
        assertTrue(File(dir, "mobileglues").isDirectory)
        assertTrue(File(dir, "mobileglues/config.json").isFile)
    }

    @Test fun compatibilityPredicateTruthTable() {
        assertTrue(TEngine.isBuiltInCompatible("arm64-v8a", 0x30000, true))
        assertTrue(TEngine.isBuiltInCompatible("arm64-v8a", 0x30200, true))
        assertFalse(TEngine.isBuiltInCompatible("armeabi-v7a", 0x30000, true))
        assertFalse(TEngine.isBuiltInCompatible("x86_64", 0x30000, true))
        assertFalse(TEngine.isBuiltInCompatible("x86", 0x30000, true))
        assertFalse(TEngine.isBuiltInCompatible(null, 0x30000, true))
        assertFalse(TEngine.isBuiltInCompatible("arm64-v8a", 0x20000, true))
        assertFalse(TEngine.isBuiltInCompatible("arm64-v8a", 0x30000, false))
    }
}
