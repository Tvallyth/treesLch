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
        // SDL3 env ready for 26.3+: EGL from MobileGlues, GL as GLES 3.
        assertEquals("libmobileglues.so", env["SDL_EGL_LIBRARY"])
        assertEquals("opengles3", env["SDL_OPENGL_LIBRARY"])
        val withLibDir = TEngine.builtinEnv(dir, "/data/app/lib/arm64")
        assertEquals(
            "/data/app/lib/arm64/libmobileglues.so", withLibDir["SDL_EGL_LIBRARY"]
        )
        assertEquals("opengles3", withLibDir["SDL_OPENGL_LIBRARY"])
        assertEquals("3", withLibDir["LIBGL_ES"])
        assertTrue(File(dir, "mobileglues").isDirectory)
        assertTrue(File(dir, "mobileglues/config.json").isFile)
    }

    @Test fun angleDirOnlyWhenBothAngleLibsPresent() {
        val dir = Files.createTempDirectory("tengine-angle").toFile()
        val libDir = Files.createTempDirectory("tengine-lib").toFile()
        // No ANGLE halves: MG_ANGLE_DIR must stay unset so the core keeps
        // its soname lookup instead of falling back to the system driver.
        assertFalse(TEngine.builtinEnv(dir, libDir.absolutePath).containsKey("MG_ANGLE_DIR"))
        File(libDir, "libGLESv2_angle.so").writeBytes(byteArrayOf(1))
        assertFalse(TEngine.builtinEnv(dir, libDir.absolutePath).containsKey("MG_ANGLE_DIR"))
        File(libDir, "libEGL_angle.so").writeBytes(byteArrayOf(1))
        assertEquals(
            libDir.absolutePath,
            TEngine.builtinEnv(dir, libDir.absolutePath)["MG_ANGLE_DIR"]
        )
        assertNull(TEngine.angleDirOrNull(null))
        assertNull(TEngine.angleDirOrNull(""))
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
