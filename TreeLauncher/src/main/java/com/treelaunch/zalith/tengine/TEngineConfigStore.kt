package com.treelaunch.zalith.tengine

import android.content.Context
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** TEngine stage 1: integration layer over the external MobileGlues plugin. */
object TEngine {
    const val MOBILEGLUES_PACKAGE = "com.fcl.plugin.mobileglues"
    fun configDir(context: Context): File = File(context.filesDir, "mobileglues")
    fun isPluginInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(MOBILEGLUES_PACKAGE, 0); true
    }.getOrDefault(false)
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
