package com.treelaunch.zalith.plugins

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.treelaunch.zalith.plugins.driver.DriverPluginManager
import com.treelaunch.zalith.plugins.renderer.RendererPlugin
import com.treelaunch.zalith.plugins.renderer.RendererPluginManager
import com.treelaunch.zalith.renderer.RendererInterface
import com.treelaunch.zalith.renderer.Renderers
import com.treelaunch.zalith.utils.path.PathManager
import org.apache.commons.io.FileUtils

/**
 * 统一插件的加载，保证仅获取一次应用列表
 */
object PluginLoader {
    private var isInitialized: Boolean = false
    private const val PACKAGE_FLAGS =
        PackageManager.GET_META_DATA or PackageManager.GET_SHARED_LIBRARY_FILES

    @JvmStatic
    @SuppressLint("QueryPermissionsNeeded")
    fun loadAllPlugins(context: Context, force: Boolean = false) {
        if (isInitialized && !force) return
        isInitialized = true

        // A forced reload (plugin installed/uninstalled while the app is alive) must also reset
        // the Renderers registry. Otherwise stale plugin renderers stay registered: addRenderer()
        // rejects the new instance by unique id, leaving paths pointing at an old nativeLibraryDir.
        val previousRendererId = if (force) {
            runCatching { Renderers.getCurrentRenderer().getUniqueIdentifier() }.getOrNull()
        } else null
        if (force) Renderers.init(true)

        DriverPluginManager.initDriver(context, force)
        if (force) RendererPluginManager.clearPlugin()

        val queryIntentActivities =
            context.packageManager.queryIntentActivities(
                Intent("android.intent.action.MAIN"),
                PACKAGE_FLAGS
            )
        val seenPackages = mutableSetOf<String>()
        queryIntentActivities.forEach {
            val applicationInfo = it.activityInfo.applicationInfo
            if (seenPackages.add(applicationInfo.packageName)) {
                DriverPluginManager.parsePlugin(applicationInfo)
                RendererPluginManager.parseApkPlugin(context, applicationInfo)
            }
        }
        // Renderer plugins may have no MAIN activity; probe known packages directly
        // (declared in <queries>) so MobileGlues is found on Android 11+.
        for (pkg in listOf(
            "com.fcl.plugin.mobileglues",
            "com.bzlzhh.plugin.ngg",
            "com.bzlzhh.plugin.ngg.angleless"
        )) {
            if (pkg in seenPackages) continue
            runCatching {
                context.packageManager.getPackageInfo(pkg, PACKAGE_FLAGS).applicationInfo
            }.getOrNull()?.let { applicationInfo ->
                DriverPluginManager.parsePlugin(applicationInfo)
                RendererPluginManager.parseApkPlugin(context, applicationInfo)
            }
        }

        //尝试解析本地渲染器插件
        PathManager.DIR_INSTALLED_RENDERER_PLUGIN.listFiles()?.let { files ->
            files.forEach { file ->
                if (!(file.isDirectory && RendererPluginManager.parseLocalPlugin(context, file))) {
                    //不符合要求的渲染器插件，将被删除！
                    FileUtils.deleteQuietly(file)
                }
            }
        }

        if (RendererPluginManager.isAvailable()) {
            val failedToLoadList: MutableList<RendererPlugin> = mutableListOf()
            RendererPluginManager.getRendererList().forEach { rendererPlugin ->
                val isSuccess = Renderers.addRenderer(
                    object : RendererInterface {
                        override fun getRendererId(): String = rendererPlugin.id

                        override fun getUniqueIdentifier(): String = rendererPlugin.uniqueIdentifier

                        override fun getRendererName(): String = rendererPlugin.displayName

                        override fun getRendererEnv(): Lazy<Map<String, String>> = lazy { rendererPlugin.env }

                        override fun getDlopenLibrary(): Lazy<List<String>> = lazy { rendererPlugin.dlopen }

                        override fun getRendererLibrary(): String = rendererPlugin.glName

                        override fun getRendererEGL(): String = rendererPlugin.eglName
                    }
                )
                if (!isSuccess) failedToLoadList.add(rendererPlugin)
            }
            if (failedToLoadList.isNotEmpty()) RendererPluginManager.removeRenderer(failedToLoadList)
        }

        if (force && previousRendererId != null) {
            runCatching { Renderers.setCurrentRenderer(context, previousRendererId) }
        }
    }
}