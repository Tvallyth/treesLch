package com.treelaunch.zalith.tengine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * TEngine: MobileGlues integration layer. Stage 2 bundles MobileGlues
 * (LGPL-2.1, by MobileGL-Dev) as a built-in arm64 renderer; the external
 * plugin remains selectable as an override. See THIRD_PARTY_NOTICES.md.
 *
 * Config keys/enums are verified against the pinned bundled source:
 * MobileGlues core 2.0.1 commit 99c5dbf69077621124bcd8ba97204aa295f7c955
 * (`config/settings.h` + `config/settings.cpp`) and plugin 2.0.1.1 commit
 * 60bf5134cb853db98d5c0071a803616892166232 (`MGConfig.kt`/`MGConfigCodec.kt`).
 * In that version there is no `enableExtGL43` key (removed upstream); it is
 * treated as a legacy key and stripped on save instead of being promised.
 */
object TEngine {
    const val MOBILEGLUES_PACKAGE = "com.fcl.plugin.mobileglues"
    const val MOBILEGLUES_VERSION = "2.0.1.1"
    const val DISPLAY_NAME = "TEngine (MobileGlues)"
    const val RENDERER_ID = "opengles3"
    const val LIBRARY_NAME = "libmobileglues.so"
    const val BUILTIN_UNIQUE_ID = "com.treelaunch.zalith.tengine.builtin"
    const val GL4ES_UNIQUE_ID = "8b52d82d-8f6d-4d3a-a767-dc93f8b72fc7"

    /** Legacy shared-storage location; read-only migration source, never the main folder. */
    val LEGACY_CONFIG_FILE: File get() = File("/sdcard/MG/config.json")

    private val ensureLock = Any()

    fun configDir(filesDir: File): File = File(filesDir, "mobileglues")
    fun configDir(context: Context): File = configDir(context.filesDir)

    /**
     * Idempotently create app-private `files/mobileglues` and seed
     * `config.json` only if absent, so the folder exists from the first
     * home-screen visit instead of only after save/launch/plugin scan.
     * A readable legacy `/sdcard/MG/config.json` that parses as a JSON
     * object is copied verbatim (no new permission requested); otherwise
     * verified upstream defaults are seeded. An existing config is never
     * overwritten. Bounded work: one existence check normally, at most a
     * 256 KB read when seeding.
     */
    fun ensureConfigDir(filesDir: File, legacyConfig: File = LEGACY_CONFIG_FILE): File {
        val dir = configDir(filesDir)
        synchronized(ensureLock) {
            runCatching {
                dir.mkdirs()
                val config = File(dir, "config.json")
                if (config.isFile) return dir
                val bytes = readLegacyConfig(legacyConfig)
                    ?: defaultConfigJson().toByteArray(Charsets.UTF_8)
                writeIfAbsent(config, bytes)
            }
        }
        return dir
    }

    fun ensureConfigDir(context: Context): File = ensureConfigDir(context.filesDir)

    private fun readLegacyConfig(legacy: File): ByteArray? = runCatching {
        if (!legacy.isFile || !legacy.canRead()) return null
        val length = legacy.length()
        if (length <= 0 || length > 256 * 1024) return null
        val bytes = legacy.readBytes()
        if (JsonParser.parseString(String(bytes, Charsets.UTF_8)).isJsonObject) bytes else null
    }.getOrNull()

    private fun writeIfAbsent(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "config.json.seed.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes); out.flush(); out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            runCatching { Files.move(tmp.toPath(), target.toPath()) }
            runCatching { tmp.delete() }
        }
    }

    internal fun defaultConfigJson(): String =
        GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
            .toJson(TEngineConfigStore.encode(TEngineConfig(), JsonObject()))

    fun isPluginInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(MOBILEGLUES_PACKAGE, 0); true
    }.getOrDefault(false)

    fun builtinEnv(filesDir: File): Map<String, String> {
        val dir = ensureConfigDir(filesDir)
        return linkedMapOf(
            "LIBGL_ES" to "3",
            "POJAVEXEC_EGL" to LIBRARY_NAME,
            "LIBGL_EGL" to LIBRARY_NAME,
            "MG_COUNT_LAUNCH" to "1",
            "MG_DIR_PATH" to dir.absolutePath
        )
    }

    fun isBuiltInCompatible(primaryAbi: String?, reqGlEsVersion: Int, libraryPresent: Boolean): Boolean =
        primaryAbi == "arm64-v8a" && reqGlEsVersion >= 0x30000 && libraryPresent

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

/**
 * Wire-compatible MobileGlues config; defaults are upstream plugin defaults.
 * enableANGLE 0..3 (DisableIfPossible/EnableIfPossible/ForceDisable/ForceEnable);
 * enableNoError 0..3 (Auto/DoNotIgnore/IgnoreShaderProgram/
 * IgnoreShaderProgramFramebuffer, not a boolean);
 * angleDepthClearFixMode 0..2; maxGlslCacheSize MiB (<=0 off, written -1);
 * customGLVersion 0=default else 32/33/40..46 int; fsr1Setting 0..4
 * (experimental, default off); hideMGEnvLevel 0..1;
 * multidrawOrder null=Auto (key absent, upstream default order).
 */
data class TEngineConfig(
    var enableANGLE: Int = 1,
    var enableNoError: Int = 0,
    var enableExtComputeShader: Boolean = false,
    var enableExtTimerQuery: Boolean = true,
    var enableExtDirectStateAccess: Boolean = false,
    var angleDepthClearFixMode: Int = 0,
    var maxGlslCacheSize: Int = 32,
    var customGLVersion: Int = 0,
    var fsr1Setting: Int = 0,
    var hideMGEnvLevel: Int = 0,
    var multidrawOrder: String? = null
)

class TEngineConfigStore(private val dir: File) {
    val configFile get() = File(dir, "config.json")
    val logFile get() = File(dir, "latest.log")
    val glslCacheFile get() = File(dir, "glsl_cache.tmp")

    @Synchronized
    fun load(): TEngineConfig = decode(readRoot())

    fun isConfigReadable(): Boolean = runCatching {
        configFile.isFile &&
            JsonParser.parseString(configFile.readText(Charsets.UTF_8)).isJsonObject
    }.getOrDefault(false)

    /** Atomic write; unknown keys are preserved, legacy keys stripped. */
    @Synchronized
    fun save(config: TEngineConfig) {
        dir.mkdirs()
        writeRoot(encode(config, readRoot()))
    }

    /** Back up current config to config.json.bak, then write clean defaults. */
    @Synchronized
    fun resetToDefaults(): TEngineConfig {
        dir.mkdirs()
        runCatching {
            if (configFile.isFile) {
                Files.copy(
                    configFile.toPath(), File(dir, "config.json.bak").toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        }
        val defaults = TEngineConfig()
        writeRoot(encode(defaults, JsonObject()))
        return defaults
    }

    /** MultiDraw back to Auto: drop global + per-entry orders and legacy keys. */
    @Synchronized
    fun resetMultidrawToAuto() {
        if (!configFile.isFile) return
        val root = readRoot()
        MULTIDRAW_KEYS.forEach { root.remove(it) }
        LEGACY_KEYS.forEach { root.remove(it) }
        writeRoot(root)
    }

    fun glslCacheSizeBytes(): Long =
        runCatching { glslCacheFile.takeIf { it.isFile }?.length() ?: 0L }.getOrDefault(0L)

    @Synchronized
    fun clearGlslCache(): Boolean = runCatching {
        !glslCacheFile.exists() || glslCacheFile.delete()
    }.getOrDefault(false)

    fun readLogTail(maxBytes: Int = 64 * 1024): String {
        if (!logFile.isFile) return ""
        return runCatching {
            RandomAccessFile(logFile, "r").use { raf ->
                val length = raf.length()
                val start = maxOf(0L, length - maxBytes)
                val bytes = ByteArray((length - start).toInt())
                raf.seek(start); raf.readFully(bytes)
                String(bytes, Charsets.UTF_8)
            }
        }.getOrDefault("")
    }

    private fun writeRoot(root: JsonObject) {
        val tmp = File(dir, "config.json.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(
                GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
                    .toJson(root).toByteArray(Charsets.UTF_8)
            )
            out.flush(); out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(), configFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: Exception) {
            Files.move(tmp.toPath(), configFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun readRoot(): JsonObject {
        if (!configFile.isFile) return JsonObject()
        return runCatching {
            JsonParser.parseString(configFile.readText(Charsets.UTF_8)).asJsonObject
        }.getOrElse {
            runCatching {
                Files.copy(
                    configFile.toPath(), File(dir, "config.json.bak").toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
            JsonObject()
        }
    }

    companion object {
        val MULTIDRAW_ENTRY_ORDER_KEYS = listOf(
            "multidrawOrderArrays", "multidrawOrderElements",
            "multidrawOrderElementsBaseVertex", "multidrawOrderArraysIndirect",
            "multidrawOrderElementsIndirect"
        )
        val MULTIDRAW_KEYS = listOf("multidrawOrder") + MULTIDRAW_ENTRY_ORDER_KEYS
        val LEGACY_KEYS = listOf(
            "enableExtGL43", "multidrawMode", "multidrawDisableBackends",
            "multidrawModeArrays", "multidrawModeElements",
            "multidrawModeElementsBaseVertex", "multidrawModeArraysIndirect",
            "multidrawModeElementsIndirect"
        )
        val GL_VERSION_VALUES = listOf(0, 32, 33, 40, 41, 42, 43, 44, 45, 46)

        internal fun decode(root: JsonObject): TEngineConfig {
            val defaults = TEngineConfig()
            fun int(key: String): Int? {
                val element = root.get(key) ?: return null
                if (!element.isJsonPrimitive) return null
                val primitive = element.asJsonPrimitive
                return runCatching {
                    if (primitive.isNumber) primitive.asInt
                    else primitive.asString.trim().toInt()
                }.getOrNull()
            }
            fun bool(key: String, def: Boolean): Boolean = int(key)?.let { it > 0 } ?: def
            fun str(key: String): String? = root.get(key)
                ?.takeIf { it.isJsonPrimitive }
                ?.let { runCatching { it.asString }.getOrNull() }
                ?.takeIf { it.isNotBlank() }
            return TEngineConfig(
                enableANGLE = int("enableANGLE")?.takeIf { it in 0..3 } ?: 0,
                enableNoError = int("enableNoError")?.takeIf { it in 0..3 } ?: defaults.enableNoError,
                enableExtComputeShader = bool("enableExtComputeShader", defaults.enableExtComputeShader),
                enableExtTimerQuery = bool("enableExtTimerQuery", defaults.enableExtTimerQuery),
                enableExtDirectStateAccess = bool(
                    "enableExtDirectStateAccess", defaults.enableExtDirectStateAccess
                ),
                angleDepthClearFixMode = int("angleDepthClearFixMode")
                    ?.takeIf { it in 0..2 } ?: defaults.angleDepthClearFixMode,
                maxGlslCacheSize = when (val v = int("maxGlslCacheSize")) {
                    null -> defaults.maxGlslCacheSize
                    else -> if (v > 0) v.coerceAtMost(8192) else -1
                },
                customGLVersion = normalizeGlVersion(int("customGLVersion")),
                fsr1Setting = int("fsr1Setting")?.takeIf { it in 0..4 } ?: defaults.fsr1Setting,
                hideMGEnvLevel = int("hideMGEnvLevel")?.takeIf { it in 0..1 }
                    ?: defaults.hideMGEnvLevel,
                multidrawOrder = str("multidrawOrder")
            )
        }

        internal fun normalizeGlVersion(wire: Int?): Int = when {
            wire == null || wire <= 0 -> 0
            wire > 46 -> 46
            wire in 34..39 -> 33
            wire in 1..31 -> 32
            else -> wire
        }

        internal fun encode(config: TEngineConfig, root: JsonObject): JsonObject {
            LEGACY_KEYS.forEach { root.remove(it) }
            root.addProperty("enableANGLE", config.enableANGLE.takeIf { it in 0..3 } ?: 0)
            root.addProperty("enableNoError", config.enableNoError.takeIf { it in 0..3 } ?: 0)
            root.addProperty("enableExtComputeShader", if (config.enableExtComputeShader) 1 else 0)
            root.addProperty("enableExtTimerQuery", if (config.enableExtTimerQuery) 1 else 0)
            root.addProperty(
                "enableExtDirectStateAccess", if (config.enableExtDirectStateAccess) 1 else 0
            )
            root.addProperty(
                "angleDepthClearFixMode",
                config.angleDepthClearFixMode.takeIf { it in 0..2 } ?: 0
            )
            root.addProperty(
                "maxGlslCacheSize",
                if (config.maxGlslCacheSize > 0) config.maxGlslCacheSize.coerceAtMost(8192) else -1
            )
            root.addProperty("customGLVersion", normalizeGlVersion(config.customGLVersion))
            root.addProperty("fsr1Setting", config.fsr1Setting.takeIf { it in 0..4 } ?: 0)
            root.addProperty("hideMGEnvLevel", config.hideMGEnvLevel.takeIf { it in 0..1 } ?: 0)
            val order = config.multidrawOrder?.takeIf { it.isNotBlank() }
            if (order == null) root.remove("multidrawOrder")
            else root.addProperty("multidrawOrder", order)
            return root
        }
    }
}
