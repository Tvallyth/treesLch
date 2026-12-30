package com.treelaunch.zalith.renderer.renderers

import com.treelaunch.zalith.renderer.RendererInterface
import com.treelaunch.zalith.tengine.TEngine
import com.treelaunch.zalith.utils.path.PathManager
import java.io.File

/**
 * Built-in MobileGlues renderer (arm64 only).
 *
 * The unique identifier is deliberately NOT the external plugin package
 * (com.fcl.plugin.mobileglues): the plugin stays registered next to this
 * entry and remains selectable as an override. Both share rendererId
 * "opengles3" so the native bridge/GLFW paths behave identically; only the
 * library path and env source differ.
 */
class TEngineRenderer(
    private val filesDirProvider: () -> File = { PathManager.DIR_FILE },
    private val nativeLibDirProvider: () -> String = { PathManager.DIR_NATIVE_LIB }
) : RendererInterface {
    override fun getRendererId(): String = TEngine.RENDERER_ID

    override fun getUniqueIdentifier(): String = TEngine.BUILTIN_UNIQUE_ID

    override fun getRendererName(): String = TEngine.DISPLAY_NAME

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        TEngine.builtinEnv(filesDirProvider(), nativeLibDirProvider())
    }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    // Absolute path: unambiguous for dlopen and LWJGL, and immune to a
    // same-soname plugin library shadowing it via LD_LIBRARY_PATH.
    override fun getRendererLibrary(): String =
        File(nativeLibDirProvider(), TEngine.LIBRARY_NAME).absolutePath

    override fun getRendererEGL(): String =
        File(nativeLibDirProvider(), TEngine.LIBRARY_NAME).absolutePath
}
