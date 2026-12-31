package com.treelaunch.zalith.plugins.renderer

import android.content.Context
import android.content.pm.ApplicationInfo
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.feature.update.UpdateUtils
import com.treelaunch.zalith.renderer.Renderers
import com.treelaunch.zalith.utils.path.PathManager
import com.treelaunch.zalith.utils.stringutils.StringUtilsKt
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.ZipUtils
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipFile

/**
 * FCL、ZalithLauncher 渲染器插件，同时支持使用本地渲染器插件
 * [FCL Renderer Plugin](https://github.com/FCL-Team/FCLRendererPlugin)
 */
object RendererPluginManager {
    // Rebuilt on the plugin-loader thread while the UI/game reads them.
    private val rendererPluginList: MutableList<RendererPlugin> =
        java.util.concurrent.CopyOnWriteArrayList()
    private val apkRendererPluginList: MutableList<ApkRendererPlugin> =
        java.util.concurrent.CopyOnWriteArrayList()
    private val localRendererPluginList: MutableList<LocalRendererPlugin> =
        java.util.concurrent.CopyOnWriteArrayList()

    /**
     * 获取当前渲染器插件加载的所有渲染器
     */
    @JvmStatic
    fun getRendererList(): List<RendererPlugin> = rendererPluginList.toList()

    /**
     * 移除某些已加载的渲染器
     */
    @JvmStatic
    fun removeRenderer(rendererPlugins: Collection<RendererPlugin>) {
        rendererPluginList.removeAll(rendererPlugins)
    }

    /**
     * 获取当前本地渲染器插件加载的所有渲染器
     */
    @JvmStatic
    fun getAllLocalRendererList(): List<LocalRendererPlugin> = localRendererPluginList.toList()

    /**
     * @return 是可用的
     */
    @JvmStatic
    fun isAvailable(): Boolean {
        return rendererPluginList.isNotEmpty()
    }

    /**
     * 当前选择的渲染器插件所加载的渲染器
     * 根据总渲染器管理者选择的渲染器的渲染器唯一标识符进行判断
     */
    @JvmStatic
    val selectedRendererPlugin: RendererPlugin?
        get() {
            val currentRenderer = runCatching {
                Renderers.getCurrentRenderer().getUniqueIdentifier()
            }.getOrNull()
            return rendererPluginList.find { it.uniqueIdentifier == currentRenderer }
        }

    /**
     * 清除渲染器插件
     */
    fun clearPlugin() {
        rendererPluginList.clear()
        apkRendererPluginList.clear()
        localRendererPluginList.clear()
    }

    /**
     * 当前渲染器插件是否带有配置项（软件式插件、白名单包名）
     */
    @JvmStatic
    fun getConfigurablePluginOrNull(rendererUniqueIdentifier: String): RendererPlugin? {
        val renderer = apkRendererPluginList.find { it.uniqueIdentifier == rendererUniqueIdentifier }
        return renderer?.takeIf { it.packageName in setOf(
                "com.bzlzhh.plugin.ngg",
                "com.bzlzhh.plugin.ngg.angleless",
                "com.fcl.plugin.mobileglues"
            ) }
    }

    /**
     * 解析 ZalithLauncher、FCL 渲染器插件
     * V2 (`fclPlugin_V2` meta-data -> string resource JSON) diprioritaskan;
     * bila V2 tidak ada / gagal diparse, fallback ke skema legacy
     * (`fclPlugin`/`zalithRendererPlugin`). Plugin rusak tidak boleh crash:
     * semua kegagalan parse hanya di-log dan plugin dilewati.
     */
    fun parseApkPlugin(context: Context, info: ApplicationInfo) {
        if (info.flags and ApplicationInfo.FLAG_SYSTEM != 0) return
        val metaData = info.metaData ?: return
        runCatching {
            val v2ResId = metaData.getInt("fclPlugin_V2", 0)
            if (v2ResId != 0 && parseApkPluginV2(context, info, v2ResId)) return
            if (
                metaData.getBoolean("fclPlugin", false) ||
                metaData.getBoolean("zalithRendererPlugin", false)
            ) {
                parseApkPluginLegacy(context, info)
            }
        }.onFailure { e ->
            Logging.e("RendererPluginManager", "Failed to parse renderer plugin ${info.packageName}", e)
        }
    }

    /**
     * Parse plugin V2: meta-data `fclPlugin_V2` adalah resource id string
     * berisi JSON config di APK plugin.
     * @return true bila berhasil terdaftar
     */
    private fun parseApkPluginV2(context: Context, info: ApplicationInfo, configResId: Int): Boolean {
        val configJson = runCatching {
            context.packageManager.getResourcesForApplication(info).getString(configResId)
        }.getOrElse { e ->
            Logging.e("RendererPluginManager", "Failed to read V2 config of ${info.packageName}", e)
            return false
        }
        val config = runCatching {
            Tools.GLOBAL_GSON.fromJson(configJson, RendererConfigV2::class.java)
        }.getOrElse { e ->
            Logging.e("RendererPluginManager", "Failed to parse V2 config of ${info.packageName}", e)
            return false
        } ?: return false

        val rendererId = config.rendererId?.takeIf { it.isNotBlank() } ?: return false
        val glPath = config.rendererGLPath?.takeIf { it.isNotBlank() } ?: return false
        val eglPath = config.rendererEGLPath?.takeIf { it.isNotBlank() } ?: return false
        val nativeLibraryDir = info.nativeLibraryDir ?: return false
        val packageName = info.packageName

        val envList = mutableMapOf<String, String>()
        val dlopenList = mutableListOf<String>()
        config.dlopenLibPaths.orEmpty()
            .filter { it.isNotBlank() }
            .forEach { dlopenList.add(it.resolveNativePath(nativeLibraryDir)) }
        config.env.orEmpty().forEach { env ->
            val key = env.key?.takeIf { it.isNotBlank() } ?: return@forEach
            // POJAV_RENDERER sudah diwakili rendererId
            if (key == "POJAV_RENDERER") return@forEach
            val value = when (env.type) {
                "SelectableEnv" -> if (env.check == false) null else env.items?.defaultValue
                "CustomizableEnv" -> env.defaultValue?.takeIf { it.isNotEmpty() }
                "ToggleableEnv" -> if (env.toggle == false) null
                    else env.value?.resolveNativePath(nativeLibraryDir)
                // NormalEnv dan tipe tak dikenal yang punya value: perlakukan fixed
                else -> env.value?.resolveNativePath(nativeLibraryDir)
            } ?: return@forEach
            if (key == "DLOPEN") {
                value.split(",").filter { it.isNotBlank() }.forEach { dlopenList.add(it) }
            } else {
                envList[key] = value
            }
        }
        applyMobileGluesDefaults(context, packageName, envList, nativeLibraryDir)

        // min/maxMCVer terparse tapi belum ditegakkan: RendererPlugin tidak
        // punya field versi dan tidak ada filter versi di jalur ini.
        if (config.minMCVer != null || config.maxMCVer != null) {
            Logging.i(
                "RendererPluginManager",
                "Renderer plugin $packageName MC version range: ${config.minMCVer}..${config.maxMCVer} (not enforced)"
            )
        }

        val displayName = config.displayName?.takeIf { it.isNotBlank() } ?: rendererId
        val plugin = ApkRendererPlugin(
            rendererId,
            "$displayName (${pluginSourceLabel(context, info)})",
            packageName,
            glPath.resolveNativePath(nativeLibraryDir),
            eglPath.resolveNativePath(nativeLibraryDir),
            nativeLibraryDir,
            envList,
            dlopenList,
            packageName
        )
        rendererPluginList.add(plugin)
        apkRendererPluginList.add(plugin)
        return true
    }

    /** Parse plugin legacy `renderer` = "<id>:<glName>:<eglName>". */
    private fun parseApkPluginLegacy(context: Context, info: ApplicationInfo) {
        val metaData = info.metaData ?: return
        val rendererString = metaData.getString("renderer") ?: return
        val renderer = rendererString.split(":")
        if (renderer.size < 3 || renderer[0].isBlank() || renderer[1].isBlank() || renderer[2].isBlank()) {
            Logging.i(
                "RendererPluginManager",
                "Invalid legacy renderer string from ${info.packageName}: $rendererString"
            )
            return
        }
        val nativeLibraryDir = info.nativeLibraryDir ?: return
        val packageName = info.packageName

        var rendererId: String = renderer[0]
        val envList = mutableMapOf<String, String>()
        val dlopenList = mutableListOf<String>()
        (metaData.getString("pojavEnv") ?: "").split(":").forEach { envString ->
            val separator = envString.indexOf('=')
            if (separator <= 0) return@forEach
            val key = envString.substring(0, separator)
            val value = envString.substring(separator + 1)
            when (key) {
                "POJAV_RENDERER" -> if (value.isNotBlank()) rendererId = value
                "DLOPEN" -> value.split(",").filter { it.isNotBlank() }
                    .forEach { dlopenList.add(it.resolveNativePath(nativeLibraryDir)) }
                "LIB_MESA_NAME", "MESA_LIBRARY" ->
                    envList[key] = value.resolveNativePath(nativeLibraryDir, forceNativeDir = true)
                else -> envList[key] = value.resolveNativePath(nativeLibraryDir)
            }
        }
        applyMobileGluesDefaults(context, packageName, envList, nativeLibraryDir)

        val des = metaData.getString("des")?.takeIf { it.isNotBlank() } ?: rendererId
        val plugin = ApkRendererPlugin(
            rendererId,
            "$des (${pluginSourceLabel(context, info)})",
            packageName,
            renderer[1].resolveNativePath(nativeLibraryDir),
            renderer[2].progressEglName(nativeLibraryDir),
            nativeLibraryDir,
            envList,
            dlopenList,
            packageName
        )
        rendererPluginList.add(plugin)
        apkRendererPluginList.add(plugin)
    }

    private fun pluginSourceLabel(context: Context, info: ApplicationInfo): String =
        context.getString(
            R.string.setting_renderer_from_plugins,
            runCatching {
                context.packageManager.getApplicationLabel(info)
            }.getOrElse {
                context.getString(R.string.generic_unknown)
            }
        )

    /**
     * TEngine: MobileGlues membaca config.json/latest.log dari MG_DIR_PATH.
     * Paksa app-private files/mobileglues agar UI config TEngine dan game
     * selalu membaca folder yang sama (plugin default /sdcard/MG membuat
     * config user diabaikan diam-diam).
     */
    private fun applyMobileGluesDefaults(
        context: Context,
        packageName: String,
        envList: MutableMap<String, String>,
        pluginNativeDir: String
    ) {
        if (packageName == "com.fcl.plugin.mobileglues") {
            val tengine = com.treelaunch.zalith.tengine.TEngine
            val dir = tengine.ensureConfigDir(context)
            envList["MG_DIR_PATH"] = dir.absolutePath
            envList.putIfAbsent("LIBGL_ES", "3")
            // Same unified env as the built-in renderer: count the launch
            // in stats.json (older plugin metadata may not set it) and
            // borrow this launcher's ANGLE, which MobileGlues expects the
            // launcher to provide (MG_ANGLE_DIR, upstream gles/loader.cpp).
            envList.putIfAbsent("MG_COUNT_LAUNCH", "1")
            // SDL3 (Minecraft 26.3+): same env as built-in TEngine, pointing
            // at the plugin's own MobileGlues. putIfAbsent so a plugin that
            // ships its own SDL values keeps them.
            com.treelaunch.zalith.launch.SdlCompat.tengineSdlEnv(pluginNativeDir)
                .forEach { (key, value) -> envList.putIfAbsent(key, value) }
            tengine.angleDirOrNull(context.applicationInfo.nativeLibraryDir)
                ?.let { envList.putIfAbsent("MG_ANGLE_DIR", it) }
        }
    }

    /**
     * Prefix `**` (format DSL V2: `**|libxxx.so`) dan awalan `/` (legacy)
     * diganti nativeLibraryDir plugin. [forceNativeDir] untuk nama library
     * polos yang memang harus ditempel nativeLibraryDir (LIB_MESA_NAME dll).
     */
    private fun String.resolveNativePath(libPath: String, forceNativeDir: Boolean = false): String =
        when {
            startsWith("**|") -> "$libPath/${removePrefix("**|")}"
            startsWith("**/") -> "$libPath/${removePrefix("**/")}"
            startsWith("**") -> "$libPath/${removePrefix("**")}"
            startsWith("/") -> "$libPath$this"
            forceNativeDir -> "$libPath/$this"
            else -> this
        }

    /**
     * 从本地 `/files/renderer_plugins/` 目录下尝试解析渲染器插件
     * @return 是否是符合要求的插件
     *
     * 渲染器文件夹格式
     * renderer_plugins/
     * ----文件夹名称/
     * --------renderer_config.json (存放渲染器具体信息的配置文件)
     * --------libs/ (渲染器`.so`文件的存放目录)
     * ------------arm64-v8a/ (arm64架构)
     * ----------------渲染器库文件.so
     * ------------armeabi-v7a/ (arm32架构)
     * ----------------渲染器库文件.so
     * ------------x86/ (x86架构)
     * ----------------渲染器库文件.so
     * ------------x86_64/ (x86_64架构)
     * ----------------渲染器库文件.so
     */
    fun parseLocalPlugin(context: Context, directory: File): Boolean {
        val archModel: String = UpdateUtils.getArchModel(Architecture.getDeviceArchitecture()) ?: return false
        val libsDirectory: File = File(directory, "libs/$archModel").takeIf { it.exists() && it.isDirectory } ?: return false
        val rendererConfigFile: File = File(directory, "config").takeIf { it.exists() && it.isFile } ?: return false
        val rendererConfig: RendererConfig = runCatching {
            Tools.GLOBAL_GSON.fromJson(readLocalRendererPluginConfig(rendererConfigFile), RendererConfig::class.java)
        }.getOrElse { e ->
            Logging.e("LocalRendererPlugin", "Failed to parse the configuration file", e)
            return false
        }
        val uniqueIdentifier = directory.name
        rendererConfig.run {
            val libPath = libsDirectory.absolutePath

            val plugin = LocalRendererPlugin(
                rendererId,
                "$rendererDisplayName (${
                    context.getString(
                        R.string.setting_renderer_from_plugins,
                        uniqueIdentifier
                    )
                })",
                uniqueIdentifier,
                glName,
                eglName.progressEglName(libPath),
                libPath,
                pojavEnv.filter { it.key != "POJAV_RENDERER" },
                dlopenList ?: emptyList(),
                directory
            )

            rendererPluginList.add(plugin)
            localRendererPluginList.add(plugin)
        }
        return true
    }

    private fun String.progressEglName(libPath: String): String =
        if (startsWith("/")) "$libPath$this"
        else this

    private fun readLocalRendererPluginConfig(configFile: File): String {
        return FileInputStream(configFile).use { fileInputStream ->
            DataInputStream(fileInputStream).use { dataInputStream ->
                dataInputStream.readUTF()
            }
        }
    }

    /**
     * 导入本地渲染器插件
     */
    fun importLocalRendererPlugin(pluginFile: File): Boolean {
        if (!pluginFile.exists() || !pluginFile.isFile) {
            Logging.i("importLocalRendererPlugin", "The compressed file does not exist or is not a valid file.")
            return false
        }

        return try {
            ZipFile(pluginFile).use { pluginZip ->
                val configEntry = pluginZip.entries().asSequence().find { it.name == "config" }
                    ?: throw IllegalArgumentException("The plugin package does not meet the requirements!")

                pluginZip.getInputStream(configEntry).use { inputStream ->
                    DataInputStream(inputStream).use { dataInputStream ->
                        val configContent = dataInputStream.readUTF()
                        Tools.GLOBAL_GSON.fromJson(configContent, RendererConfig::class.java)
                    }
                }

                val pluginFolder = File(
                    PathManager.DIR_INSTALLED_RENDERER_PLUGIN,
                    StringUtilsKt.generateUniqueUUID(
                        { string ->
                            string.replace("-", "").substring(0, 8)
                        },
                        { uuid ->
                            File(PathManager.DIR_INSTALLED_RENDERER_PLUGIN, uuid).exists()
                        }
                    )
                )

                ZipUtils.zipExtract(pluginZip, "", pluginFolder)
            }
            true
        } catch (e: Exception) {
            Logging.i("importLocalRendererPlugin", "Error: ${e.message}")
            false
        }
    }
}

/** Model JSON config V2; semua nullable karena Gson mengisi via refleksi. */
private data class RendererConfigV2(
    val displayName: String? = null,
    val rendererId: String? = null,
    val rendererGLPath: String? = null,
    val rendererEGLPath: String? = null,
    val dlopenLibPaths: List<String>? = null,
    val env: List<EnvV2>? = null,
    val minMCVer: String? = null,
    val maxMCVer: String? = null
)

/** Satu entri env V2 (Normal/Selectable/Customizable/Toggleable digabung). */
private data class EnvV2(
    val type: String? = null,
    val key: String? = null,
    val value: String? = null,
    val check: Boolean? = null,
    val toggle: Boolean? = null,
    val defaultValue: String? = null,
    val items: EnvItemsV2? = null
)

private data class EnvItemsV2(
    val defaultValue: String? = null,
    val values: List<String>? = null
)
