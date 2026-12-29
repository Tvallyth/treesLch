package com.treelaunch.zalith.renderer

import android.content.Context
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.renderer.renderers.FreedrenoRenderer
import com.treelaunch.zalith.renderer.renderers.GL4ESRenderer
import com.treelaunch.zalith.renderer.renderers.PanfrostRenderer
import com.treelaunch.zalith.renderer.renderers.TEngineRenderer
import com.treelaunch.zalith.tengine.TEngine
import com.treelaunch.zalith.renderer.renderers.VirGLRenderer
import com.treelaunch.zalith.renderer.renderers.VulkanZinkRenderer
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.Tools

/**
 * 启动器所有渲染器总管理者，启动器内置的渲染器与渲染器插件加载的渲染器，都会加载到这里
 */
object Renderers {
    // The plugin scan now rebuilds this registry on a background thread while the UI
    // reads it, so the list is copy-on-write and the scalar state is volatile.
    private val renderers: MutableList<RendererInterface> =
        java.util.concurrent.CopyOnWriteArrayList()
    @Volatile
    private var compatibleRenderers: Pair<RenderersList, MutableList<RendererInterface>>? = null
    @Volatile
    private var currentRenderer: RendererInterface? = null
    @Volatile
    private var isInitialized: Boolean = false

    /**
     * Set when the requested renderer was not installed/compatible and a fallback
     * (GL4ES, the first compatible renderer) was silently substituted before.
     * Launch code reads and clears this to warn the user instead of staying quiet.
     */
    @Volatile
    var lastFallback: Pair<String, String>? = null
        private set

    fun consumeFallback(): Pair<String, String>? {
        val fallback = lastFallback
        lastFallback = null
        return fallback
    }

    @Synchronized
    fun init(reset: Boolean = false) {
        if (isInitialized && !reset) return
        isInitialized = true

        if (reset) {
            renderers.clear()
            compatibleRenderers = null
            currentRenderer = null
            lastFallback = null
        }

        addRenderers(
            GL4ESRenderer(),
            TEngineRenderer(),
            VulkanZinkRenderer(),
            VirGLRenderer(),
            FreedrenoRenderer(),
            PanfrostRenderer()
        )
    }

    /**
     * 获取兼容当前设备的所有渲染器
     */
    @Synchronized
    fun getCompatibleRenderers(context: Context): Pair<RenderersList, List<RendererInterface>> = compatibleRenderers ?: run {
        val deviceHasVulkan = Tools.checkVulkanSupport(context.packageManager)
        // Currently, only 32-bit x86 does not have the Zink binary
        val deviceHasZinkBinary = !(Architecture.is32BitsDevice() && Architecture.isx86Device())

        val compatibleRenderers1: MutableList<RendererInterface> = mutableListOf()
        renderers.toList().forEach { renderer ->
            // Built-in MobileGlues is arm64 + GLES 3.0 only; hiding it here also
            // makes a stored selection on an incompatible device fall back loudly.
            // The external plugin entry is NOT gated: it may ship other ABIs.
            if (renderer.getUniqueIdentifier() == TEngine.BUILTIN_UNIQUE_ID &&
                !TEngine.isBuiltInAvailable(context)) return@forEach
            if (renderer.getRendererId().contains("vulkan") && !deviceHasVulkan) return@forEach
            if (renderer.getRendererId().contains("zink") && !deviceHasZinkBinary) return@forEach
            compatibleRenderers1.add(renderer)
        }

        val rendererIdentifiers: MutableList<String> = mutableListOf()
        val rendererNames: MutableList<String> = mutableListOf()
        compatibleRenderers1.forEach { renderer ->
            rendererIdentifiers.add(renderer.getUniqueIdentifier())
            rendererNames.add(renderer.getRendererName())
        }

        val rendererPair = Pair(RenderersList(rendererIdentifiers, rendererNames), compatibleRenderers1)
        compatibleRenderers = rendererPair
        rendererPair
    }

    /**
     * 加入一些渲染器
     */
    @JvmStatic
    fun addRenderers(vararg renderers: RendererInterface) {
        renderers.forEach { renderer ->
            addRenderer(renderer)
        }
    }

    /**
     * 加入单个渲染器
     */
    @JvmStatic
    @Synchronized
    fun addRenderer(renderer: RendererInterface): Boolean {
        return if (this.renderers.any { it.getUniqueIdentifier() == renderer.getUniqueIdentifier() }) {
            Logging.w("Renderers", "The unique identifier of this renderer (${renderer.getRendererName()} - ${renderer.getUniqueIdentifier()}) conflicts with an already loaded renderer. " +
                    "Normally, this shouldn't happen. You deliberately caused this conflict, didn't you, user?")
            false
        } else {
            this.renderers.add(renderer)
            // A list cached mid-scan (before this plugin was added) must not stick.
            compatibleRenderers = null
            Logging.i("Renderers", "Renderer loaded: ${renderer.getRendererName()} (${renderer.getRendererId()} - ${renderer.getUniqueIdentifier()})")
            true
        }
    }

    /**
     * 设置当前的渲染器
     * @param context 用于初始化适配当前设备的渲染器
     * @param uniqueIdentifier 渲染器的唯一标识符，用于找到当前想要设置的渲染器
     * @param retryToFirstOnFailure 如果未找到匹配的渲染器，是否跳回渲染器列表的首个渲染器
     */
    /**
     * @return true when [uniqueIdentifier] itself was selected; false when it is not
     * installed/compatible and a fallback (or nothing) was selected instead. The
     * fallback is recorded in [lastFallback] and logged loudly: silently dropping a
     * MobileGlues/NGG selection to GL4ES made games slow for no visible reason.
     */
    @Synchronized
    fun setCurrentRenderer(context: Context, uniqueIdentifier: String, retryToFirstOnFailure: Boolean = true): Boolean {
        if (!isInitialized) throw IllegalStateException("Uninitialized renderer!")
        val compatibleRenderers = getCompatibleRenderers(context).second
        // Legacy stored value: the old default was the rendererId "opengles2",
        // which never matched GL4ES's unique identifier and always fell back.
        val requested = if (uniqueIdentifier == "opengles2")
            compatibleRenderers.firstOrNull { it.getRendererId() == "opengles2" }
                ?.getUniqueIdentifier() ?: uniqueIdentifier
        else uniqueIdentifier
        val found = compatibleRenderers.find { it.getUniqueIdentifier() == requested }
        if (found != null) {
            currentRenderer = found
            lastFallback = null
            return true
        }
        if (retryToFirstOnFailure && compatibleRenderers.isNotEmpty()) {
            val renderer = compatibleRenderers[0]
            currentRenderer = renderer
            lastFallback = uniqueIdentifier to renderer.getRendererName()
            Logging.w(
                "Renderers",
                "WARNING: selected renderer '$uniqueIdentifier' is not installed or not " +
                    "compatible; falling back to ${renderer.getRendererName()} " +
                    "(${renderer.getUniqueIdentifier()}). Install the plugin again or " +
                    "pick another renderer in settings."
            )
        } else {
            currentRenderer = null
            lastFallback = uniqueIdentifier to "none"
            Logging.w(
                "Renderers",
                "WARNING: selected renderer '$uniqueIdentifier' is not installed or not compatible"
            )
        }
        return false
    }

    /**
     * 获取当前的渲染器
     */
    fun getCurrentRenderer(): RendererInterface {
        if (!isInitialized) throw IllegalStateException("Uninitialized renderer!")
        return currentRenderer ?: throw IllegalStateException("Current renderer not set")
    }

    /**
     * 当前是否设置了渲染器
     */
    fun isCurrentRendererValid(): Boolean = isInitialized && this.currentRenderer != null
}