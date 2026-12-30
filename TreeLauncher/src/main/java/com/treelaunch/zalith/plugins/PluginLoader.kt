package com.treelaunch.zalith.plugins

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.plugins.driver.DriverPluginManager
import com.treelaunch.zalith.plugins.renderer.RendererPlugin
import com.treelaunch.zalith.plugins.renderer.RendererPluginManager
import com.treelaunch.zalith.renderer.RendererInterface
import com.treelaunch.zalith.renderer.Renderers
import com.treelaunch.zalith.utils.path.PathManager
import org.apache.commons.io.FileUtils
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Unified plugin loading.
 *
 * Stage-1 foundation fix: scanning every installed app, parsing plugin
 * metadata and resetting the renderer registry used to run synchronously on
 * the main thread from BaseActivity.onResume(), so every resume paid the
 * full PackageManager scan and the UI janked. The scan now runs on a single
 * background thread, concurrent resume requests are coalesced into at most
 * one follow-up scan, and a signature of the plugin candidates is cached:
 * when nothing was installed/removed/updated the registry is left untouched
 * instead of being torn down and rebuilt. Callers that genuinely need the
 * registry (game launch) wait with [awaitLoaded] instead of scanning inline.
 */
object PluginLoader {
    private const val PACKAGE_FLAGS =
        PackageManager.GET_META_DATA or PackageManager.GET_SHARED_LIBRARY_FILES

    private val knownPluginPackages = listOf(
        "com.fcl.plugin.mobileglues",
        "com.bzlzhh.plugin.ngg",
        "com.bzlzhh.plugin.ngg.angleless"
    )

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "plugin-loader").apply { isDaemon = true }
    }

    private val stateLock = Object()

    @Volatile
    private var isInitialized: Boolean = false

    @Volatile
    private var scanning: Boolean = false

    /** A resume arrived while a scan was running; run exactly one more scan. */
    private var pendingForce: Boolean = false
    private var pendingContext: Context? = null

    /** Signature of the candidates the current registry was built from. */
    @Volatile
    private var lastSignature: String? = null

    /** One-shot listeners notified (on the loader thread) when a scan settles. */
    private val completionListeners = mutableListOf<() -> Unit>()

    @JvmStatic
    fun isScanning(): Boolean = scanning

    /**
     * Run [listener] once the current/next scan finishes, so a settings screen
     * opened mid-scan can refresh its renderer list instead of showing a
     * plugin-less list until it is reopened. Runs immediately if idle.
     */
    @JvmStatic
    fun addOnScanCompleteListener(listener: () -> Unit) {
        val runNow = synchronized(stateLock) {
            if (scanning) {
                completionListeners.add(listener)
                false
            } else true
        }
        if (runNow) runCatching { listener() }
    }

    private fun processName(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            runCatching {
                val activityThread = Class.forName("android.app.ActivityThread")
                activityThread.getMethod("currentProcessName").invoke(null) as? String
            }.getOrNull()
        }

    /** True in the :game process, where a resume must never trigger a scan. */
    @JvmStatic
    fun isGameProcess(): Boolean = processName()?.endsWith(":game") == true

    /**
     * True only in the :launcher process. Resume-triggered rescans belong there
     * alone: :game and :gui_installer load the registry once at start (awaited
     * before use) and must not pay for, or mutate, it on every resume.
     */
    @JvmStatic
    fun isLauncherProcess(): Boolean = processName()?.endsWith(":launcher") == true

    /**
     * Request a plugin scan. Always asynchronous and safe to call from the
     * main thread on every resume: repeat calls while a scan is running are
     * coalesced, and an unchanged plugin set is a cache hit.
     */
    @JvmStatic
    fun loadAllPlugins(context: Context, force: Boolean = false) {
        if (isInitialized && !force) return
        val appContext = context.applicationContext ?: context
        synchronized(stateLock) {
            if (scanning) {
                pendingForce = pendingForce || force
                pendingContext = appContext
                return
            }
            scanning = true
        }
        executor.execute { runScanLoop(appContext, force) }
    }

    /**
     * Block until no scan is running (or [timeoutMs] elapses). For launch
     * paths that must pick a renderer from a complete registry; never call
     * this from a resume path.
     *
     * @return true when the registry is settled.
     */
    @JvmStatic
    fun awaitLoaded(timeoutMs: Long = 10_000L): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        synchronized(stateLock) {
            while (scanning) {
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
                if (remainingMs <= 0) {
                    Logging.w("PluginLoader", "Timed out waiting for plugin scan")
                    return false
                }
                try {
                    stateLock.wait(remainingMs)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    Logging.w("PluginLoader", "Interrupted waiting for plugin scan")
                    return false
                }
            }
        }
        return true
    }

    private fun runScanLoop(firstContext: Context, firstForce: Boolean) {
        var context = firstContext
        var force = firstForce
        while (true) {
            try {
                scan(context, force)
            } catch (t: Throwable) {
                // A broken plugin or PackageManager hiccup must never take the
                // launcher down with it; the previous registry stays usable.
                Logging.e("PluginLoader", "Plugin scan failed", t)
            }
            var listeners: List<() -> Unit>? = null
            synchronized(stateLock) {
                if (pendingContext != null) {
                    context = pendingContext!!
                    force = pendingForce
                    pendingContext = null
                    pendingForce = false
                } else {
                    scanning = false
                    stateLock.notifyAll()
                    listeners = completionListeners.toList()
                    completionListeners.clear()
                }
            }
            val settled = listeners ?: continue
            // Outside the lock: a listener may itself request a scan.
            settled.forEach { runCatching { it() } }
            return
        }
    }

    @SuppressLint("QueryPermissionsNeeded")
    private fun scan(context: Context, force: Boolean) {
        val startedAt = System.nanoTime()

        // Collect candidates first (background thread): only apps that carry
        // plugin metadata, plus the known renderer packages that may have no
        // MAIN activity and must be probed directly (declared in <queries>).
        val candidates = LinkedHashMap<String, ApplicationInfo>()
        context.packageManager.queryIntentActivities(
            Intent("android.intent.action.MAIN"),
            PACKAGE_FLAGS
        ).forEach { resolveInfo ->
            val info = resolveInfo.activityInfo.applicationInfo
            if (info.packageName !in candidates && isPluginCandidate(info)) {
                candidates[info.packageName] = info
            }
        }
        for (pkg in knownPluginPackages) {
            if (pkg in candidates) continue
            runCatching {
                context.packageManager.getPackageInfo(pkg, PACKAGE_FLAGS).applicationInfo
            }.getOrNull()?.let { candidates[pkg] = it }
        }
        val localPluginFiles = PathManager.DIR_INSTALLED_RENDERER_PLUGIN.listFiles()
            ?.sortedBy { it.name }
            .orEmpty()

        val signature = buildSignature(candidates.values, localPluginFiles)
        if (isInitialized && !force && signature == lastSignature) {
            Logging.i(
                "PluginLoader",
                "Plugin set unchanged (${candidates.size} candidates), registry kept " +
                    "(${elapsedMs(startedAt)} ms, background)"
            )
            return
        }

        // A forced reload (plugin installed/uninstalled while the app is alive)
        // must also reset the Renderers registry. Otherwise stale plugin
        // renderers stay registered: addRenderer() rejects the new instance by
        // unique id, leaving paths pointing at an old nativeLibraryDir.
        val previousRendererId = if (isInitialized) {
            runCatching { Renderers.getCurrentRenderer().getUniqueIdentifier() }.getOrNull()
        } else null
        Renderers.init(true)
        DriverPluginManager.initDriver(context, true)
        RendererPluginManager.clearPlugin()

        candidates.values.forEach { info ->
            DriverPluginManager.parsePlugin(info)
            RendererPluginManager.parseApkPlugin(context, info)
        }

        // Local renderer plugins that do not parse are ignored, never
        // deleted: a transient arch/config mismatch must not destroy user data.
        localPluginFiles.forEach { file ->
            if (file.isDirectory) RendererPluginManager.parseLocalPlugin(context, file)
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

        if (previousRendererId != null) {
            runCatching { Renderers.setCurrentRenderer(context, previousRendererId) }
        }

        val parsedSomething = RendererPluginManager.getRendererList().isNotEmpty() ||
            DriverPluginManager.getDriverNameList().size > 1
        // If candidates exist but none parsed, a transient failure (plugin mid-update)
        // must not be cached as "unchanged" forever; retry on the next resume.
        lastSignature = if (candidates.isEmpty() || parsedSomething) signature else null
        isInitialized = true
        Logging.i(
            "PluginLoader",
            "Plugin scan done: ${candidates.size} candidates, " +
                "${RendererPluginManager.getRendererList().size} renderer plugins " +
                "(${elapsedMs(startedAt)} ms, background)"
        )
    }

    private fun isPluginCandidate(info: ApplicationInfo): Boolean {
        if (info.packageName in knownPluginPackages) return true
        val metaData = info.metaData ?: return false
        return metaData.getBoolean("fclPlugin", false) ||
            metaData.getBoolean("zalithRendererPlugin", false) ||
            metaData.getInt("fclPlugin_V2", 0) != 0
    }

    /**
     * Identity of the plugin set. sourceDir changes on every update/reinstall,
     * so an updated plugin invalidates the cache even with the same package.
     */
    private fun buildSignature(candidates: Collection<ApplicationInfo>, localFiles: List<File>): String {
        val builder = StringBuilder()
        candidates.sortedBy { it.packageName }.forEach { info ->
            builder.append(info.packageName).append('|')
                .append(info.sourceDir).append('|')
                .append(info.nativeLibraryDir).append('|')
                .append(info.enabled).append(';')
        }
        localFiles.forEach { file ->
            builder.append(file.name).append('|')
            // Deep fingerprint: editing a local plugin's config inside its folder
            // changes neither the folder mtime nor its entry count.
            appendFingerprint(builder, file, depth = 0)
            builder.append(';')
        }
        return builder.toString()
    }

    private fun appendFingerprint(builder: StringBuilder, file: File, depth: Int) {
        builder.append(file.lastModified()).append(':').append(file.length()).append(',')
        if (file.isDirectory && depth < 4) {
            file.listFiles()?.sortedBy { it.name }?.forEach { child ->
                builder.append(child.name).append('=')
                appendFingerprint(builder, child, depth + 1)
            }
        }
    }

    private fun elapsedMs(startedAtNanos: Long): Long =
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)
}
