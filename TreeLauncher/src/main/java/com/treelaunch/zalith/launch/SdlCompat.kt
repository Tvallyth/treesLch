package com.treelaunch.zalith.launch

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Minecraft 26.2+/26.3+ compatibility decisions (pure logic, unit-tested).
 *
 * Facts this encodes:
 * - Since 26.3 the game windows/inputs through SDL3 (`org.lwjgl:lwjgl-sdl`),
 *   not GLFW. This build does NOT bundle `libSDL3.so`, the LWJGL SDL natives
 *   or SDL input glue yet, so an SDL-required version must be stopped before
 *   the JVM starts with a clear message instead of crashing natively.
 * - Since 26.4 the default graphics backend is Vulkan. TEngine/MobileGlues
 *   and GL4ES are OpenGL-over-GLES renderers, so for 26.2+ on an OpenGL/GLES
 *   renderer the backend is forced to OpenGL in options.txt before launch
 *   (`preferredGraphicsBackend:"opengl"`), never left on Default/Vulkan.
 *
 * Detection is library-first: a version JSON listing `org.lwjgl:lwjgl-sdl`
 * is SDL-required whatever its id looks like (snapshots included). The
 * numeric version is the fallback for ids like `26.3` / `26.4.1` whose JSON
 * is not downloaded yet. Snapshot ids (`26w14a`) carry no reliable release
 * number, so without the SDL library they are treated conservatively as
 * not SDL-required and are never blocked by guessing.
 */
object SdlCompat {
    const val SDL_LIBRARY_NAME = "libSDL3.so"
    const val BACKEND_KEY = "preferredGraphicsBackend"
    const val BACKEND_OPENGL_LINE = "preferredGraphicsBackend:\"opengl\""

    // `26.4.1`, `26.3`, `1.21.4`, optionally with a `-forge...`/`-pre1` suffix.
    private val LEADING_VERSION = Regex("""^(\d+)\.(\d+)(?:\.(\d+))?(?:[-+].*)?$""")

    // Loader ids embed the Minecraft version: `fabric-loader-0.16.9-26.4.1`,
    // `quilt-loader-0.27.1-beta.1-1.21.3`. Only the new 26.x scheme and the
    // old 1.x scheme are recognised, so a loader's own version (0.16.9)
    // can never be mistaken for the game version.
    private val EMBEDDED_VERSION =
        Regex("""(?:^|[-_])((?:26|1)\.\d+(?:\.\d+)?)(?:[-_]|$)""")

    private val SNAPSHOT_ID = Regex("""^\d{2}w\d{2}[a-z]$""")

    private val BACKEND_LINE =
        Regex("""^\s*preferredGraphicsBackend\s*[:=].*$""")

    /**
     * Parse a Minecraft version candidate into `[major, minor, patch]`, or
     * null when it carries no reliable release number (snapshots, blanks,
     * loader-only strings). Never throws.
     */
    fun parseMcVersion(candidate: String?): List<Int>? {
        val id = candidate?.trim().orEmpty()
        if (id.isEmpty() || SNAPSHOT_ID.matches(id)) return null
        val raw = if (id.first().isDigit()) {
            LEADING_VERSION.matchEntire(id)?.let { match ->
                listOf(
                    match.groupValues[1],
                    match.groupValues[2],
                    match.groupValues[3].ifEmpty { "0" }
                )
            }
        } else {
            EMBEDDED_VERSION.find(id)?.groupValues?.get(1)?.split(".")
        } ?: return null
        val parts = raw.map { it.toIntOrNull() ?: return null }
        // A leading 0.x is a loader version, not a Minecraft release.
        if (parts[0] <= 0) return null
        return listOf(parts[0], parts[1], parts.getOrElse(2) { 0 })
    }

    /** True when any candidate parses to at least `major.minor`. */
    fun isAtLeast(candidates: Collection<String?>, major: Int, minor: Int): Boolean =
        candidates.any { candidate ->
            val parts = parseMcVersion(candidate) ?: return@any false
            parts[0] > major || (parts[0] == major && parts[1] >= minor)
        }

    /** True when the version JSON libraries include LWJGL's SDL binding. */
    fun hasSdlLibrary(libraryNames: Collection<String?>): Boolean =
        libraryNames.any { name ->
            val parts = name?.trim()?.split(":").orEmpty()
            parts.size >= 2 && parts[0] == "org.lwjgl" &&
                (parts[1] == "lwjgl-sdl" || parts[1].startsWith("lwjgl-sdl-"))
        }

    /**
     * SDL-required = SDL library present (primary, snapshot-proof) or a
     * release version of 26.3+. Versions <= 26.2 without the SDL library
     * keep the existing GLFW path untouched.
     */
    fun requiresSdl(
        candidates: Collection<String?>,
        libraryNames: Collection<String?>
    ): Boolean = hasSdlLibrary(libraryNames) || isAtLeast(candidates, 26, 3)

    /**
     * OpenGL/GLES renderer = an `opengles*` renderer id (TEngine builtin and
     * the MobileGlues plugin are `opengles3`, GL4ES is `opengles2`) or a
     * plugin whose EGL library is a known OpenGL translator. A renderer
     * that could drive Minecraft's native Vulkan backend is never forced.
     */
    fun isOpenGlRenderer(rendererId: String?, eglName: String?): Boolean {
        val id = rendererId?.trim()?.lowercase().orEmpty()
        if (id.startsWith("opengles")) return true
        val egl = eglName?.trim()?.lowercase().orEmpty()
        return egl.contains("mobileglues") || egl.contains("gl4es")
    }

    /**
     * Force Prefer OpenGL from 26.2 up on OpenGL/GLES renderers. 26.2 is
     * included (per-version forcing in other launchers starts there) so the
     * key is already correct before a 26.4 first launch can pick Vulkan.
     */
    fun shouldForceOpenGl(
        candidates: Collection<String?>,
        rendererId: String?,
        eglName: String?
    ): Boolean = isAtLeast(candidates, 26, 2) && isOpenGlRenderer(rendererId, eglName)

    /**
     * options.txt lines with the backend forced to OpenGL. Every other line
     * is preserved exactly and in order; an existing backend key in any
     * spelling (`:"vulkan"`, `:default`, ` = "vulkan"`) is replaced in
     * place, duplicates are dropped, and the key is appended when absent.
     */
    fun openGlBackendEntries(lines: List<String>): List<String> {
        val result = ArrayList<String>(lines.size + 1)
        var written = false
        for (line in lines) {
            if (BACKEND_LINE.matches(line)) {
                if (!written) {
                    result.add(BACKEND_OPENGL_LINE)
                    written = true
                }
                // Duplicate backend keys are dropped: whichever one the
                // game would have honoured, it must not win over OpenGL.
            } else {
                result.add(line)
            }
        }
        if (!written) result.add(BACKEND_OPENGL_LINE)
        return result
    }

    /**
     * Atomically write the forced backend into `<gameDir>/options.txt`,
     * creating the file (with just the backend line) when absent. Returns
     * true when the file changed. Throws on IO failure; the caller logs a
     * warning and still launches, mirroring the frame-rate cap.
     */
    fun writeOpenGlBackend(gameDir: File): Boolean {
        gameDir.mkdirs()
        val options = File(gameDir, "options.txt")
        val lines = if (options.isFile) {
            options.readText(Charsets.UTF_8).lines()
                .let { if (it.lastOrNull() == "") it.dropLast(1) else it }
        } else {
            emptyList()
        }
        val updated = openGlBackendEntries(lines)
        if (updated == lines) return false
        val tmp = File(gameDir, "options.txt.sdl.tmp")
        FileOutputStream(tmp).use { out ->
            out.write((updated.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(), options.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: Exception) {
            Files.move(
                tmp.toPath(), options.toPath(), StandardCopyOption.REPLACE_EXISTING
            )
        }
        return true
    }

    /** True when a real `libSDL3.so` exists in any of [dirs]. */
    fun hasSdlNative(dirs: Collection<File?>): Boolean =
        dirs.any { dir -> dir != null && File(dir, SDL_LIBRARY_NAME).isFile }

    /**
     * The anti-crash guard: block only an SDL-required version with no SDL
     * native layer. <= 26.2 and a future build that ships libSDL3.so both
     * pass through untouched.
     */
    fun shouldBlockLaunch(requiresSdl: Boolean, sdlNativePresent: Boolean): Boolean =
        requiresSdl && !sdlNativePresent

    /**
     * SDL environment for TEngine (MobileGlues), ready for the SDL layer:
     * SDL must load EGL from MobileGlues itself (absolute path, immune to
     * soname shadowing) and treat the GL library as GLES 3. Harmless on
     * GLFW versions, which never read these variables.
     */
    fun tengineSdlEnv(nativeLibDir: String?): Map<String, String> {
        val egl = if (nativeLibDir.isNullOrBlank()) {
            "libmobileglues.so"
        } else {
            File(nativeLibDir, "libmobileglues.so").absolutePath
        }
        return linkedMapOf(
            "SDL_EGL_LIBRARY" to egl,
            "SDL_OPENGL_LIBRARY" to "opengles3"
        )
    }
}
