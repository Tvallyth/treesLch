package com.treelaunch.zalith.tengine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * TEngine: MobileGlues integration layer. Stage 2 bundles MobileGlues
 * (LGPL-2.1, by MobileGL-Dev) as a built-in arm64 renderer; the external
 * plugin remains selectable as an override. See THIRD_PARTY_NOTICES.md.
 */
object TEngine {
    const val MOBILEGLUES_PACKAGE = "com.fcl.plugin.mobileglues"
    const val MOBILEGLUES_VERSION = "2.0.1.1"
    const val DISPLAY_NAME = "TEngine (MobileGlues)"
    const val RENDERER_ID = "opengles3"
    const val LIBRARY_NAME = "libmobileglues.so"

    /**
     * Stable, version-free unique identifier for the built-in renderer.
     * Must never equal [MOBILEGLUES_PACKAGE]: Renderers rejects duplicate
     * identifiers, so reusing the package id would silently unregister the
     * external plugin and break the override.
     */
    const val BUILTIN_UNIQUE_ID = "com.treelaunch.zalith.tengine.builtin"

    /** GL4ES unique identifier, the one-shot crash-fallback target. */
    const val GL4ES_UNIQUE_ID = "8b52d82d-8f6d-4d3a-a767-dc93f8b72fc7"

    fun configDir(filesDir: File): File = File(filesDir, "mobileglues")
    fun configDir(context: Context): File = configDir(context.filesDir)

    fun isPluginInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(MOBILEGLUES_PACKAGE, 0); true
    }.getOrDefault(false)

    /**
     * Environment for the built-in renderer, mirroring the official plugin
     * manifest (LIBGL_ES=3, POJAVEXEC_EGL/LIBGL_EGL=libmobileglues.so,
     * MG_COUNT_LAUNCH=1) plus the app-private MG_DIR_PATH shared with the
     * settings dialog and the external plugin override.
     */
    fun builtinEnv(filesDir: File): Map<String, String> {
        val dir = configDir(filesDir)
        dir.mkdirs()
        return linkedMapOf(
            "LIBGL_ES" to "3",
            "POJAVEXEC_EGL" to LIBRARY_NAME,
            "LIBGL_EGL" to LIBRARY_NAME,
            "MG_COUNT_LAUNCH" to "1",
            "MG_DIR_PATH" to dir.absolutePath
        )
    }

    /** Pure compatibility predicate (unit-testable). */
    fun isBuiltInCompatible(primaryAbi: String?, reqGlEsVersion: Int, libraryPresent: Boolean): Boolean =
        primaryAbi == "arm64-v8a" && reqGlEsVersion >= 0x30000 && libraryPresent

    /**
     * Built-in availability on this device/process. Uses the process ABI
     * (SUPPORTED_ABIS[0]), not device capability: a 32-bit process on an
     * arm64 phone cannot load the arm64 library.
     */
    fun isBuiltInAvailable(context: Context): Boolean {
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull()
        val reqGlEs = runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
                .deviceConfigurationInfo.reqGlEsVersion
        }.getOrDefault(0)
        val libraryPresent = File(context.applicationInfo.nativeLibraryDir, LIBRARY_NAME).isFile
        return isBuiltInCompatible(primaryAbi, reqGlEs, libraryPresent)
    }
}

data class TEngineConfig(
    var enableANGLE: Int = 0,
    var enableNoError: Boolean = false,
    var enableExtGL43: Boolean = false,
    var enableExtComputeShader: Boolean = false,
    var enableExtTimerQuery: Boolean = false,
    var enableExtDirectStateAccess: Boolean = false,
    var maxGlslCacheSize: Int = 256,
    var customGLVersion: String = "",
    var fsr1Setting: Int = 0,
    var hideMGEnvLevel: Int = 0
)

class TEngineConfigStore(private val dir: File) {
    val configFile get() = File(dir, "config.json")
    val logFile get() = File(dir, "latest.log")

    @Synchronized
    fun load(): TEngineConfig {
        val root = readRoot()
        fun int(key: String, def: Int) = root.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.let { runCatching { it.asInt }.getOrNull() } ?: def
        fun bool(key: String) = root.get(key)?.let {
            when {
                it.isJsonPrimitive && it.asJsonPrimitive.isBoolean -> it.asBoolean
                it.isJsonPrimitive && it.asJsonPrimitive.isNumber -> it.asInt != 0
                else -> false
            }
        } ?: false
        fun str(key: String) = root.get(key)?.takeIf { it.isJsonPrimitive }?.asString ?: ""
        return TEngineConfig(
            enableANGLE = int("enableANGLE", 0).takeIf { it in setOf(0, 2, 3) } ?: 0,
            enableNoError = bool("enableNoError"),
            enableExtGL43 = bool("enableExtGL43"),
            enableExtComputeShader = bool("enableExtComputeShader"),
            enableExtTimerQuery = bool("enableExtTimerQuery"),
            enableExtDirectStateAccess = bool("enableExtDirectStateAccess"),
            maxGlslCacheSize = int("maxGlslCacheSize", 256).coerceIn(0, 8192),
            customGLVersion = str("customGLVersion"),
            fsr1Setting = int("fsr1Setting", 0).coerceIn(0, 4),
            hideMGEnvLevel = int("hideMGEnvLevel", 0).coerceIn(0, 2)
        )
    }

    /** Atomic write; unknown keys written by MobileGlues/other tools are preserved. */
    @Synchronized
    fun save(config: TEngineConfig) {
        dir.mkdirs()
        val root = readRoot()
        root.addProperty("enableANGLE", config.enableANGLE.takeIf { it in setOf(0, 2, 3) } ?: 0)
        root.addProperty("enableNoError", if (config.enableNoError) 1 else 0)
        root.addProperty("enableExtGL43", if (config.enableExtGL43) 1 else 0)
        root.addProperty("enableExtComputeShader", if (config.enableExtComputeShader) 1 else 0)
        root.addProperty("enableExtTimerQuery", if (config.enableExtTimerQuery) 1 else 0)
        root.addProperty("enableExtDirectStateAccess", if (config.enableExtDirectStateAccess) 1 else 0)
        root.addProperty("maxGlslCacheSize", config.maxGlslCacheSize.coerceIn(0, 8192))
        if (config.customGLVersion.isBlank()) root.remove("customGLVersion")
        else root.addProperty("customGLVersion", config.customGLVersion.trim())
        root.addProperty("fsr1Setting", config.fsr1Setting.coerceIn(0, 4))
        root.addProperty("hideMGEnvLevel", config.hideMGEnvLevel.coerceIn(0, 2))
        val tmp = File(dir, "config.json.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
                .toJson(root).toByteArray(Charsets.UTF_8))
            out.flush(); out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), configFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), configFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun readLogTail(maxBytes: Int = 64 * 1024): String {
        if (!logFile.isFile) return ""
        return runCatching {
            val bytes = logFile.readBytes()
            String(bytes.copyOfRange(maxOf(0, bytes.size - maxBytes), bytes.size), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun readRoot(): JsonObject {
        if (!configFile.isFile) return JsonObject()
        return runCatching {
            JsonParser.parseString(configFile.readText(Charsets.UTF_8)).asJsonObject
        }.getOrElse {
            // Never silently destroy a corrupt config: keep a backup for diagnosis.
            runCatching {
                Files.copy(configFile.toPath(), File(dir, "config.json.bak").toPath(),
                    StandardCopyOption.REPLACE_EXISTING)
            }
            JsonObject()
        }
    }
}
