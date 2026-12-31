package com.treelaunch.zalith

import com.treelaunch.zalith.launch.SdlCompat
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Minecraft 26.3+ SDL3 detection, OpenGL backend forcing and the anti-crash
 * guard. This build ships no libSDL3.so, so 26.3+ must be blocked cleanly
 * while <= 26.2 keeps launching exactly as before.
 */
class SdlCompatTest {

    @Test fun parsesReleaseVersions() {
        assertEquals(listOf(26, 3, 0), SdlCompat.parseMcVersion("26.3"))
        assertEquals(listOf(26, 4, 1), SdlCompat.parseMcVersion("26.4.1"))
        assertEquals(listOf(26, 2, 0), SdlCompat.parseMcVersion("26.2"))
        assertEquals(listOf(1, 21, 4), SdlCompat.parseMcVersion("1.21.4"))
        assertEquals(listOf(26, 4, 1), SdlCompat.parseMcVersion(" 26.4.1 "))
        assertEquals(listOf(26, 4, 1), SdlCompat.parseMcVersion("26.4.1-forge-54.0.1"))
    }

    @Test fun parsesLoaderEmbeddedVersions() {
        assertEquals(
            listOf(26, 4, 1),
            SdlCompat.parseMcVersion("fabric-loader-0.16.9-26.4.1")
        )
        assertEquals(
            listOf(1, 21, 3),
            SdlCompat.parseMcVersion("quilt-loader-0.27.1-beta.1-1.21.3")
        )
    }

    @Test fun snapshotsAndJunkHaveNoReleaseNumber() {
        assertNull(SdlCompat.parseMcVersion("26w14a"))
        assertNull(SdlCompat.parseMcVersion("25w02a"))
        assertNull(SdlCompat.parseMcVersion(""))
        assertNull(SdlCompat.parseMcVersion(null))
        assertNull(SdlCompat.parseMcVersion("MyCustomPack"))
        assertNull(SdlCompat.parseMcVersion("0.16.9"))
    }

    @Test fun sdlLibraryDetectionIsPrimary() {
        assertTrue(
            SdlCompat.hasSdlLibrary(listOf("org.lwjgl:lwjgl-sdl:3.4.1"))
        )
        assertTrue(
            SdlCompat.hasSdlLibrary(
                listOf("org.lwjgl:lwjgl:3.4.1", "org.lwjgl:lwjgl-sdl-natives-linux:3.4.1")
            )
        )
        assertFalse(SdlCompat.hasSdlLibrary(listOf("org.lwjgl:lwjgl-glfw:3.3.3")))
        assertFalse(SdlCompat.hasSdlLibrary(listOf(null, "", "broken")))
        assertFalse(SdlCompat.hasSdlLibrary(emptyList()))
    }

    @Test fun requiresSdlFromLibraryOrVersion() {
        // Library wins even for a snapshot id with no release number.
        assertTrue(
            SdlCompat.requiresSdl(
                listOf("26w14a"), listOf("org.lwjgl:lwjgl-sdl:3.4.1")
            )
        )
        // Version fallback when the JSON is not downloaded yet.
        assertTrue(SdlCompat.requiresSdl(listOf("26.3"), emptyList()))
        assertTrue(SdlCompat.requiresSdl(listOf("26.4.1"), emptyList()))
        assertTrue(
            SdlCompat.requiresSdl(listOf("fabric-loader-0.16.9-26.4.1"), emptyList())
        )
        // <= 26.2 and old releases stay on GLFW, never blocked.
        assertFalse(SdlCompat.requiresSdl(listOf("26.2"), emptyList()))
        assertFalse(SdlCompat.requiresSdl(listOf("26.1.2"), emptyList()))
        assertFalse(SdlCompat.requiresSdl(listOf("1.21.4"), emptyList()))
        assertFalse(
            SdlCompat.requiresSdl(
                listOf("26.2"), listOf("org.lwjgl:lwjgl-glfw:3.3.3")
            )
        )
        // Snapshot without the SDL library: conservative, not blocked.
        assertFalse(SdlCompat.requiresSdl(listOf("26w14a"), emptyList()))
    }

    @Test fun forceOpenGlFrom262OnGlesRenderersOnly() {
        assertTrue(SdlCompat.shouldForceOpenGl(listOf("26.2"), "opengles3", null))
        assertTrue(SdlCompat.shouldForceOpenGl(listOf("26.4.1"), "opengles3", null))
        assertTrue(SdlCompat.shouldForceOpenGl(listOf("26.4.1"), "opengles2", null))
        assertTrue(
            SdlCompat.shouldForceOpenGl(
                listOf("26.4.1"), "custom", "/data/plugin/libmobileglues.so"
            )
        )
        // Older versions keep their options.txt untouched.
        assertFalse(SdlCompat.shouldForceOpenGl(listOf("26.1"), "opengles3", null))
        assertFalse(SdlCompat.shouldForceOpenGl(listOf("1.21.4"), "opengles3", null))
        // A renderer that is not OpenGL/GLES is never forced.
        assertFalse(SdlCompat.shouldForceOpenGl(listOf("26.4.1"), "vulkan_zink", null))
        assertFalse(SdlCompat.shouldForceOpenGl(listOf("26.4.1"), null, null))
    }

    @Test fun backendEntriesReplaceAnyFormatAndPreserveOthers() {
        assertEquals(
            listOf("fullscreen:true", "preferredGraphicsBackend:\"opengl\"", "maxFps:60"),
            SdlCompat.openGlBackendEntries(
                listOf("fullscreen:true", "preferredGraphicsBackend:\"vulkan\"", "maxFps:60")
            )
        )
        assertEquals(
            listOf("preferredGraphicsBackend:\"opengl\""),
            SdlCompat.openGlBackendEntries(listOf("preferredGraphicsBackend:default"))
        )
        assertEquals(
            listOf("preferredGraphicsBackend:\"opengl\""),
            SdlCompat.openGlBackendEntries(listOf("preferredGraphicsBackend = \"vulkan\""))
        )
        // Duplicates dropped, first position kept.
        assertEquals(
            listOf("preferredGraphicsBackend:\"opengl\"", "guiScale:2"),
            SdlCompat.openGlBackendEntries(
                listOf(
                    "preferredGraphicsBackend:\"vulkan\"",
                    "guiScale:2",
                    "preferredGraphicsBackend:\"default\""
                )
            )
        )
        // Absent key appended; other lines byte-identical.
        assertEquals(
            listOf("lang:en_us", "preferredGraphicsBackend:\"opengl\""),
            SdlCompat.openGlBackendEntries(listOf("lang:en_us"))
        )
        assertEquals(
            listOf("preferredGraphicsBackend:\"opengl\""),
            SdlCompat.openGlBackendEntries(emptyList())
        )
        // A different key that merely contains the name is untouched.
        assertEquals(
            listOf("xpreferredGraphicsBackend:\"vulkan\"", "preferredGraphicsBackend:\"opengl\""),
            SdlCompat.openGlBackendEntries(listOf("xpreferredGraphicsBackend:\"vulkan\""))
        )
    }

    @Test fun writeOpenGlBackendCreatesAndRewritesAtomically() {
        val dir = Files.createTempDirectory("sdl-options").toFile()
        // Absent file: created with just the backend line.
        assertTrue(SdlCompat.writeOpenGlBackend(dir))
        assertEquals(
            "preferredGraphicsBackend:\"opengl\"\n",
            File(dir, "options.txt").readText()
        )
        // Already correct: no rewrite.
        assertFalse(SdlCompat.writeOpenGlBackend(dir))
        // Existing file: other lines preserved exactly, no tmp left behind.
        File(dir, "options.txt").writeText(
            "fullscreen:true\npreferredGraphicsBackend:\"vulkan\"\nmaxFps:60\n"
        )
        assertTrue(SdlCompat.writeOpenGlBackend(dir))
        assertEquals(
            "fullscreen:true\npreferredGraphicsBackend:\"opengl\"\nmaxFps:60\n",
            File(dir, "options.txt").readText()
        )
        assertFalse(File(dir, "options.txt.sdl.tmp").exists())
    }

    @Test fun guardBlocksOnlySdlRequiredWithoutNative() {
        val dir = Files.createTempDirectory("sdl-native").toFile()
        assertFalse(SdlCompat.hasSdlNative(listOf(dir, null)))
        assertTrue(SdlCompat.shouldBlockLaunch(requiresSdl = true, sdlNativePresent = false))
        assertFalse(SdlCompat.shouldBlockLaunch(requiresSdl = false, sdlNativePresent = false))
        assertFalse(SdlCompat.shouldBlockLaunch(requiresSdl = true, sdlNativePresent = true))
        // A future build shipping libSDL3.so passes the guard untouched.
        File(dir, "libSDL3.so").writeBytes(byteArrayOf(1))
        assertTrue(SdlCompat.hasSdlNative(listOf(null, dir)))
    }

    @Test fun tengineSdlEnvPointsAtMobileGlues() {
        val env = SdlCompat.tengineSdlEnv("/data/app/lib/arm64")
        assertEquals("/data/app/lib/arm64/libmobileglues.so", env["SDL_EGL_LIBRARY"])
        assertEquals("opengles3", env["SDL_OPENGL_LIBRARY"])
        // No native dir known: soname fallback, still GLES 3.
        val fallback = SdlCompat.tengineSdlEnv(null)
        assertEquals("libmobileglues.so", fallback["SDL_EGL_LIBRARY"])
        assertEquals("opengles3", fallback["SDL_OPENGL_LIBRARY"])
    }
}
