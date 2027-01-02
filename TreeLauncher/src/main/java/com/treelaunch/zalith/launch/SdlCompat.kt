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
 *   not GLFW. This build bundles libSDL3.so, the LWJGL 3.4.1 hybrid
 *   component and SDL input glue; an SDL-required version is still stopped
 *   before the JVM starts when that layer is missing/corrupt/wrong-ABI.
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

    // ELF e_machine values for the ABIs this launcher ships.
    private val ELF_MACHINE_BY_ABI = mapOf(
        "arm64-v8a" to 183,      // EM_AARCH64
        "armeabi-v7a" to 40,     // EM_ARM
        "x86_64" to 62,          // EM_X86_64
        "x86" to 3               // EM_386
    )

    /** Parsed ELF header facts needed by the SDL guard. */
    data class ElfInfo(val machine: Int, val is64Bit: Boolean, val maxLoadAlign: Long)

    /**
     * Parse ELF magic/class/machine and the largest PT_LOAD p_align.
     * Returns null for anything that is not a well-formed ELF header.
     * Pure byte logic so it is unit-testable without Android.
     */
    fun parseElf(bytes: ByteArray): ElfInfo? {
        if (bytes.size < 64) return null
        if (bytes[0] != 0x7F.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) return null
        val is64 = when (bytes[4].toInt()) {
            2 -> true
            1 -> false
            else -> return null
        }
        val littleEndian = when (bytes[5].toInt()) {
            1 -> true
            2 -> false
            else -> return null
        }
        fun u16(offset: Int): Int {
            val b0 = bytes[offset].toInt() and 0xFF
            val b1 = bytes[offset + 1].toInt() and 0xFF
            return if (littleEndian) b0 or (b1 shl 8) else (b0 shl 8) or b1
        }
        fun u32(offset: Int): Long {
            var value = 0L
            for (i in 0 until 4) {
                val b = bytes[offset + i].toLong() and 0xFF
                value = if (littleEndian) value or (b shl (8 * i))
                else (value shl 8) or b
            }
            return value
        }
        fun u64(offset: Int): Long {
            var value = 0L
            for (i in 0 until 8) {
                val b = bytes[offset + i].toLong() and 0xFF
                value = if (littleEndian) value or (b shl (8 * i))
                else (value shl 8) or b
            }
            return value
        }
        val machine = u16(18)
        val phoff: Long
        val phentsize: Int
        val phnum: Int
        if (is64) {
            phoff = u64(32); phentsize = u16(54); phnum = u16(56)
        } else {
            phoff = u32(28); phentsize = u16(42); phnum = u16(44)
        }
        var maxAlign = 0L
        if (phoff > 0 && phentsize > 0 && phnum in 1..256) {
            for (i in 0 until phnum) {
                val entry = phoff + i.toLong() * phentsize
                if (entry < 0 || entry + phentsize > bytes.size) break
                val type = u32(entry.toInt())
                if (type != 1L) continue // PT_LOAD only
                val align = if (is64) {
                    if (phentsize >= 56) u64(entry.toInt() + 48) else 0L
                } else {
                    if (phentsize >= 32) u32(entry.toInt() + 28) else 0L
                }
                if (align > maxAlign) maxAlign = align
            }
        }
        return ElfInfo(machine, is64, maxAlign)
    }

    fun elfMatchesAbi(info: ElfInfo?, abi: String?): Boolean {
        val expected = ELF_MACHINE_BY_ABI[abi] ?: return false
        return info != null && info.machine == expected
    }

    /**
     * Validate the SDL layer before an SDL-required launch. Returns a list
     * of human-readable problems; empty means the layer is usable.
     * [pageSize] is the device page size: a 4 KB-aligned libSDL3.so cannot
     * load on a 16 KB page-size device and must block cleanly, not crash.
     */
    fun validateSdlLayer(
        nativeLibDir: File?,
        lwjgl341Dir: File?,
        abi: String?,
        pageSize: Long
    ): List<String> {
        val problems = mutableListOf<String>()
        val sdl = nativeLibDir?.let { File(it, SDL_LIBRARY_NAME) }
        if (sdl == null || !sdl.isFile || sdl.length() == 0L) {
            problems.add("libSDL3.so missing")
        } else {
            val info = runCatching {
                sdl.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    var read = 0
                    while (read < buffer.size) {
                        val n = input.read(buffer, read, buffer.size - read)
                        if (n < 0) break
                        read += n
                    }
                    parseElf(buffer.copyOf(read))
                }
            }.getOrNull()
            if (info == null) {
                problems.add("libSDL3.so is not a valid ELF")
            } else if (!elfMatchesAbi(info, abi)) {
                problems.add("libSDL3.so ABI mismatch for $abi")
            } else if (pageSize > 4096 && info.maxLoadAlign in 1 until pageSize) {
                problems.add(
                    "libSDL3.so is ${info.maxLoadAlign}-byte aligned and cannot load " +
                        "on a $pageSize-byte page-size device"
                )
            }
        }
        val merged = lwjgl341Dir?.let { File(it, "lwjgl-3.4.1-merged-modules.jar") }
        val core = lwjgl341Dir?.let { File(it, "lwjgl.jar") }
        if (merged == null || !merged.isFile || merged.length() == 0L) {
            problems.add("LWJGL 3.4.1 merged SDL component missing")
        }
        if (core == null || !core.isFile || core.length() == 0L) {
            problems.add("LWJGL 3.4.1 core jar missing")
        }
        for (bridge in listOf("libpojavexec.so", "libexithook.so")) {
            val file = nativeLibDir?.let { File(it, bridge) }
            if (file == null || !file.isFile) problems.add("$bridge missing")
        }
        return problems
    }
}
