package com.treelaunch.zalith.launch

import android.content.Context
import android.os.Build
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.utils.path.PathManager
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts the LWJGL 3.4.1 Android natives (bundled as APK assets under
 * app_runtime/lwjgl/3.4.1/natives/<abi>/, from Zalith Launcher 2's
 * lwjgl-3.4.1-natives AAR) for SDL-required launches only. Versions
 * <= 26.2 keep using the existing 3.3.6 jniLibs natives untouched.
 */
object Lwjgl341Natives {
    private const val TAG = "Lwjgl341Natives"
    private const val ASSET_ROOT = "app_runtime/lwjgl/3.4.1/natives"

    val REQUIRED = listOf(
        "liblwjgl.so",
        "liblwjgl_opengl.so",
        "liblwjgl_stb.so",
        "libfreetype.so"
    )

    fun primaryAbi(): String? = Build.SUPPORTED_ABIS.firstOrNull()

    /**
     * Writable natives_directory for SDL launches. Minecraft 26.3+
     * NativeLibrariesBootstrap.loadJNA() derives jna.boot.library.path
     * from ${natives_directory}/jna at runtime, overriding launcher
     * -D args; pointing natives_directory at the read-only APK lib dir
     * makes JNA extract its desktop dispatch (libc.so.6) and fail.
     * Seed <dir>/jna/libjnidispatch.so from the bundled Android dispatch.
     */
    fun sdlNativesDirectory(versionName: String? = null): File {
        val root = File(PathManager.DIR_DATA, "natives-sdl")
        val jnaDir = File(root, "jna")
        runCatching {
            jnaDir.mkdirs()
            val extracted = versionName?.let {
                File(PathManager.DIR_CACHE, "natives/$it/libjnidispatch.so")
            }
            val src = if (extracted?.isFile == true) extracted
                else File(PathManager.DIR_NATIVE_LIB, "libjnidispatch.so")
            val dst = File(jnaDir, "libjnidispatch.so")
            if (src.isFile && (!dst.isFile || dst.length() != src.length())) {
                src.copyTo(dst, overwrite = true)
                dst.setReadable(true, false)
                dst.setExecutable(true, false)
            }
        }.onFailure { Logging.e(TAG, "JNA dispatch seed failed: ${it.message}") }
        // loadJNA may derive the boot path from java.library.path
        // (first entry = LWJGL 3.4.1 natives dir) instead of
        // natives_directory; seed the dispatch there too.
        runCatching {
            val abi = primaryAbi()
            val src = File(jnaDir, "libjnidispatch.so")
            if (abi != null && src.isFile) {
                val dst = File(nativesDir(abi), "libjnidispatch.so")
                if (!dst.isFile || dst.length() != src.length()) {
                    dst.parentFile?.mkdirs()
                    src.copyTo(dst, overwrite = true)
                    dst.setReadable(true, false)
                    dst.setExecutable(true, false)
                }
            }
        }
        return root
    }

    // Internal storage only: dlopen from external storage
    // (/storage/emulated/0/Android/data/...) is rejected by the linker
    // namespace (permitted_paths=/data:/mnt/expand:/data/data/<pkg>),
    // proven in emulator SDL proof run 53261617934.
    fun nativesDir(abi: String): File =
        File(PathManager.DIR_DATA, "lwjgl341-natives/$abi")

    /**
     * Extract (or verify) the natives for [abi]. Returns the directory, or
     * null when the ABI has no bundled natives or extraction/validation
     * fails. Existing files are re-extracted when size or ELF ABI differs.
     */
    fun prepare(context: Context, abi: String): File? {
        val assetDir = "$ASSET_ROOT/$abi"
        val names = runCatching { context.assets.list(assetDir)?.toList() }.getOrNull()
        if (names.isNullOrEmpty()) {
            Logging.e(TAG, "No LWJGL 3.4.1 natives bundled for ABI $abi")
            return null
        }
        val outDir = nativesDir(abi)
        if (!outDir.exists() && !outDir.mkdirs()) {
            Logging.e(TAG, "Could not create ${outDir.absolutePath}")
            return null
        }
        for (name in names) {
            if (!name.endsWith(".so")) continue
            val target = File(outDir, name)
            val assetSize = runCatching {
                context.assets.openFd("$assetDir/$name").use { it.length }
            }.getOrDefault(-1L)
            val upToDate = target.isFile && assetSize > 0 &&
                target.length() == assetSize && elfOk(target, abi)
            if (upToDate) continue
            val tmp = File(outDir, "$name.tmp")
            val copied = runCatching {
                context.assets.open("$assetDir/$name").use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                }
                tmp.setReadable(true, false)
                tmp.setExecutable(true, false)
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            }.getOrDefault(false)
            if (!copied || !target.isFile || !elfOk(target, abi)) {
                Logging.e(TAG, "LWJGL 3.4.1 native $name extraction/validation failed")
                tmp.delete()
                return null
            }
        }
        for (required in REQUIRED) {
            val file = File(outDir, required)
            if (!file.isFile || !elfOk(file, abi)) {
                Logging.e(TAG, "Required LWJGL 3.4.1 native missing/invalid: $required")
                return null
            }
        }
        Logging.i(TAG, "LWJGL 3.4.1 natives ready: ${outDir.absolutePath}")
        return outDir
    }

    private fun elfOk(file: File, abi: String): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        val info = runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                var read = 0
                while (read < buffer.size) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n < 0) break
                    read += n
                }
                SdlCompat.parseElf(buffer.copyOf(read))
            }
        }.getOrNull()
        return SdlCompat.elfMatchesAbi(info, abi)
    }
}
