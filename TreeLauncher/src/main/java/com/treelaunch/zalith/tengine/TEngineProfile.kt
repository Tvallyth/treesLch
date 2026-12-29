package com.treelaunch.zalith.tengine

import android.content.Context
import android.opengl.EGL14
import android.opengl.GLES20
import com.treelaunch.zalith.feature.log.Logging

enum class GpuVendor { ADRENO, MALI, POWERVR, XCLIPSE, UNKNOWN }
enum class GpuTier { LOW, MID, HIGH, UNKNOWN }
enum class TEnginePreset { SAFE, BALANCED, PERFORMANCE }

data class GpuInfo(
    val vendor: GpuVendor,
    val tier: GpuTier,
    val renderer: String
) {
    val displayName: String
        get() = renderer.ifBlank { "Unknown GPU" }
}

data class AppliedProfile(
    val config: TEngineConfig,
    val resolutionRatio: Int
)

/**
 * Conservative per-GPU profiles for TEngine (MobileGlues).
 *
 * Deliberately boring: presets only flip documented MobileGlues config keys
 * plus the launcher render-resolution ratio. They never enable ANGLE, never
 * enable compute shaders on Mali/PowerVR/unknown GPUs (compute caused severe
 * regressions on low-end Mali), and never touch heap, FSR, or a custom GL
 * version the user set. Applying a preset is always an explicit user tap in
 * the TEngine dialog; nothing here runs automatically at launch.
 */
object TEngineProfiles {

    /** Pure classification from GL_VENDOR / GL_RENDERER strings (unit-testable). */
    fun classify(vendor: String?, renderer: String?): GpuInfo {
        val v = vendor.orEmpty()
        val r = renderer.orEmpty()
        val both = "$v $r".lowercase()
        val gpuVendor = when {
            "adreno" in both || "qualcomm" in both -> GpuVendor.ADRENO
            "xclipse" in both -> GpuVendor.XCLIPSE
            "mali" in both || "arm" in v.lowercase() -> GpuVendor.MALI
            "powervr" in both || "imagination" in both || "img" in both -> GpuVendor.POWERVR
            else -> GpuVendor.UNKNOWN
        }
        val tier = when (gpuVendor) {
            GpuVendor.ADRENO -> {
                val n = Regex("""adreno[^0-9]*([0-9]{3})""").find(both)
                    ?.groupValues?.get(1)?.toIntOrNull()
                when {
                    n == null -> GpuTier.UNKNOWN
                    n >= 730 -> GpuTier.HIGH
                    n >= 640 -> GpuTier.MID
                    else -> GpuTier.LOW
                }
            }
            GpuVendor.MALI -> {
                val n = Regex("""mali-?g([0-9]{2,3})""").find(both)
                    ?.groupValues?.get(1)?.toIntOrNull()
                when {
                    n == null -> GpuTier.UNKNOWN
                    n >= 700 -> GpuTier.HIGH
                    n in 60..99 -> GpuTier.MID
                    else -> GpuTier.LOW
                }
            }
            GpuVendor.XCLIPSE -> {
                val n = Regex("""xclipse[^0-9]*([0-9]{3})""").find(both)
                    ?.groupValues?.get(1)?.toIntOrNull()
                when {
                    n == null -> GpuTier.UNKNOWN
                    n >= 900 -> GpuTier.HIGH
                    n >= 500 -> GpuTier.MID
                    else -> GpuTier.LOW
                }
            }
            else -> GpuTier.UNKNOWN
        }
        return GpuInfo(gpuVendor, tier, r.trim())
    }

    /** Pure preset computation; preserves keys presets must not own. */
    fun applyPreset(gpu: GpuInfo, preset: TEnginePreset, current: TEngineConfig): AppliedProfile {
        val cfg = current.copy()
        val capable = gpu.tier == GpuTier.MID || gpu.tier == GpuTier.HIGH
        val knownModern = when (gpu.vendor) {
            GpuVendor.ADRENO, GpuVendor.XCLIPSE -> capable
            GpuVendor.MALI -> gpu.tier == GpuTier.HIGH
            else -> false
        }
        // Compute stays off except on capable Adreno/Xclipse in Performance.
        val computeOk = (gpu.vendor == GpuVendor.ADRENO || gpu.vendor == GpuVendor.XCLIPSE) && capable
        val resolution = when (preset) {
            TEnginePreset.SAFE -> {
                cfg.enableNoError = true
                cfg.enableExtGL43 = false
                cfg.enableExtComputeShader = false
                cfg.enableExtTimerQuery = false
                cfg.enableExtDirectStateAccess = false
                cfg.enableANGLE = 0
                cfg.maxGlslCacheSize = 256
                75
            }
            TEnginePreset.BALANCED -> {
                cfg.enableNoError = true
                cfg.enableExtGL43 = knownModern
                cfg.enableExtComputeShader = false
                cfg.enableExtTimerQuery = false
                cfg.enableExtDirectStateAccess = knownModern
                cfg.enableANGLE = 0
                cfg.maxGlslCacheSize = 256
                if (gpu.tier == GpuTier.LOW) 75 else 85
            }
            TEnginePreset.PERFORMANCE -> {
                cfg.enableNoError = true
                cfg.enableExtGL43 = gpu.vendor != GpuVendor.UNKNOWN && gpu.vendor != GpuVendor.POWERVR
                cfg.enableExtComputeShader = computeOk
                cfg.enableExtTimerQuery = false
                cfg.enableExtDirectStateAccess =
                    gpu.vendor != GpuVendor.UNKNOWN && gpu.vendor != GpuVendor.POWERVR
                cfg.enableANGLE = 0
                cfg.maxGlslCacheSize = 512
                if (gpu.tier == GpuTier.LOW) 85 else 100
            }
        }
        return AppliedProfile(cfg, resolution)
    }

    @Volatile
    private var cached: GpuInfo? = null

    /**
     * One cached EGL probe for GL_VENDOR/GL_RENDERER, mirroring the existing
     * ZHTools.isAdrenoGPU pattern. Any failure yields UNKNOWN, which every
     * preset treats as the safest case. Never throws.
     */
    fun detectGpu(): GpuInfo {
        cached?.let { return it }
        val info = runCatching { probe() }
            .onFailure { Logging.w("TEngine", "GPU probe failed, using unknown profile", it) }
            .getOrDefault(GpuInfo(GpuVendor.UNKNOWN, GpuTier.UNKNOWN, ""))
        cached = info
        Logging.i("TEngine", "GPU detected: vendor=${info.vendor} tier=${info.tier} renderer=${info.renderer}")
        return info
    }

    private fun probe(): GpuInfo {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
        var context = EGL14.EGL_NO_CONTEXT
        try {
            check(EGL14.eglInitialize(display, null, 0, null, 0)) { "eglInitialize failed" }
            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
            val num = IntArray(1)
            check(
                EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0) && num[0] > 0
            ) { "eglChooseConfig failed" }
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(
                display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0
            )
            check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
            check(
                EGL14.eglMakeCurrent(
                    display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, context
                )
            ) { "eglMakeCurrent failed" }
            return classify(
                GLES20.glGetString(GLES20.GL_VENDOR),
                GLES20.glGetString(GLES20.GL_RENDERER)
            )
        } finally {
            runCatching {
                EGL14.eglMakeCurrent(
                    display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                )
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }
    }
}

/**
 * Crash fallback for the built-in TEngine renderer.
 *
 * Two consecutive early (<= 3 min) exits with a GL/native signature while
 * TEngine was selected arm a one-shot fallback: the next launch uses GL4ES
 * for that launch only, loudly, without rewriting the user's renderer
 * selection. A run that survives past the early window resets the counter.
 * One crash never triggers it (mods crash too), and non-TEngine renderers
 * are never touched.
 */
object TEngineCrashFallback {
    const val EARLY_WINDOW_MS = 180_000L
    const val REQUIRED_CONSECUTIVE = 2
    private const val PREFS = "tengine_fallback"
    private const val KEY_COUNT = "early_gl_crashes"
    private const val KEY_PENDING = "pending_gl4es_once"

    private val signatures = listOf(
        "SIGSEGV", "Fatal signal", "EGL_BAD", "Failed to create window",
        "Pixel format not accelerated", "libmobileglues", "GLFW error"
    )

    data class Decision(val count: Int, val armFallback: Boolean)

    /** Pure decision logic (unit-testable). */
    fun decide(
        previousCount: Int,
        wasBuiltInTEngine: Boolean,
        durationMs: Long,
        logTail: String
    ): Decision {
        if (!wasBuiltInTEngine) return Decision(0, false)
        if (durationMs > EARLY_WINDOW_MS) return Decision(0, false)
        val glCrash = signatures.any { logTail.contains(it, ignoreCase = true) }
        if (!glCrash) return Decision(previousCount, false)
        val count = previousCount + 1
        return if (count >= REQUIRED_CONSECUTIVE) Decision(0, true)
        else Decision(count, false)
    }

    fun recordLaunchOutcome(
        context: Context,
        rendererUniqueId: String,
        durationMs: Long,
        logTail: String
    ) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val decision = decide(
                prefs.getInt(KEY_COUNT, 0),
                rendererUniqueId == TEngine.BUILTIN_UNIQUE_ID,
                durationMs,
                logTail
            )
            val editor = prefs.edit().putInt(KEY_COUNT, decision.count)
            if (decision.armFallback) editor.putBoolean(KEY_PENDING, true)
            editor.commit()
            if (decision.armFallback) {
                Logging.w(
                    "TEngine",
                    "Two consecutive early GL/native crashes with TEngine; " +
                        "next launch will use GL4ES once (selection unchanged)"
                )
            }
        }.onFailure { Logging.w("TEngine", "Could not record launch outcome", it) }
    }

    fun isPending(context: Context): Boolean = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PENDING, false)
    }.getOrDefault(false)

    /** Consume the one-shot fallback. Returns true only when it was armed. */
    fun consumePending(context: Context): Boolean = runCatching {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_PENDING, false)) return@runCatching false
        prefs.edit().putBoolean(KEY_PENDING, false).putInt(KEY_COUNT, 0).commit()
        true
    }.getOrDefault(false)

    fun clear(context: Context) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_PENDING, false).putInt(KEY_COUNT, 0).commit()
        }
    }
}
