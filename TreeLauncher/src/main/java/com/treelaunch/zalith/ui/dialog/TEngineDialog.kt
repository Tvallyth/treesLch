package com.treelaunch.zalith.ui.dialog

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.version.VersionsManager
import com.treelaunch.zalith.setting.AllSettings
import com.treelaunch.zalith.tengine.SodiumInstaller
import com.treelaunch.zalith.tengine.TEngine
import com.treelaunch.zalith.tengine.TEngineConfig
import com.treelaunch.zalith.tengine.TEngineConfigStore
import com.treelaunch.zalith.tengine.TEngineCrashFallback
import com.treelaunch.zalith.tengine.GpuVendor
import com.treelaunch.zalith.tengine.TEnginePreset
import com.treelaunch.zalith.tengine.TEngineProfiles
import java.io.File
import java.util.Locale

object TEngineDialog {
    fun show(activity: Activity) {
        // Seed files/mobileglues + config.json before loading, so opening the
        // dialog (the single TEngine entry point, on the home screen)
        // always finds a real config.
        val dir = TEngine.ensureConfigDir(activity)
        val store = TEngineConfigStore(dir)
        var cfg = store.load()
        var pendingResolution: Int? = null
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad)
        }
        fun section(): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }.also { root.addView(it) }
        val headerBox = section()
        val presetBox = section()
        val toggleBox = section()
        val sodiumBox = section()
        val advancedToggle = Button(activity).apply { text = "Pengaturan lanjutan ▸" }
        root.addView(advancedToggle)
        val advancedBox = section().apply { visibility = android.view.View.GONE }
        advancedToggle.setOnClickListener {
            val show = advancedBox.visibility != android.view.View.VISIBLE
            advancedBox.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE
            advancedToggle.text = if (show) "Pengaturan lanjutan ▾" else "Pengaturan lanjutan ▸"
        }
        var current: LinearLayout = headerBox
        fun text(s: String) = TextView(activity).apply { text = s }.also { current.addView(it) }
        fun button(label: String, onClick: () -> Unit) = Button(activity).apply {
            text = label
            setOnClickListener { onClick() }
        }.also { current.addView(it) }
        fun formatBytes(bytes: Long): String = when {
            bytes <= 0 -> "0 B"
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0))
        }

        val builtIn = TEngine.isBuiltInAvailable(activity)
        val plugin = TEngine.isPluginInstalled(activity)
        when {
            builtIn && plugin -> text(activity.getString(R.string.tengine_plugin_override))
            builtIn -> text(activity.getString(R.string.tengine_builtin_available))
            plugin -> text(activity.getString(R.string.tengine_plugin_found))
            else -> text(activity.getString(R.string.tengine_unavailable))
        }
        val gpu = TEngineProfiles.detectGpu()
        text(
            activity.getString(
                R.string.tengine_gpu_detected, gpu.displayName,
                gpu.vendor.name.lowercase(), gpu.tier.name.lowercase()
            )
        )
        val diagnostics = text("")
        fun refreshDiagnostics() {
            diagnostics.text = "Diagnostics: MobileGlues ${TEngine.MOBILEGLUES_VERSION} • cache ${formatBytes(store.glslCacheSizeBytes())} • launches ${store.launchCount()}"
        }
        refreshDiagnostics()
        if (TEngineCrashFallback.isPending(activity)) {
            text(activity.getString(R.string.tengine_fallback_armed))
            val clearButton = button(activity.getString(R.string.tengine_fallback_clear)) {}
            clearButton.setOnClickListener {
                TEngineCrashFallback.clear(activity)
                Toast.makeText(
                    activity, R.string.tengine_fallback_cleared, Toast.LENGTH_SHORT
                ).show()
                clearButton.isEnabled = false
            }
        }
        text("MobileGlues (LGPL-2.1) • Sodium optional, not bundled")
        current = advancedBox
        button(activity.getString(R.string.tengine_source_offer)) {
            runCatching {
                activity.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/MobileGL-Dev/MobileGlues")
                    )
                )
            }
        }

        current = sodiumBox
        // ---- Sodium: opt-in, per selected instance, never bundled. ----
        text(activity.getString(R.string.tengine_sodium_title))
        val sodiumStatus = text("")
        val sodiumButton = button("") {}
        fun sodiumTarget(): SodiumInstaller.Target? {
            val version = runCatching { VersionsManager.getCurrentVersion() }.getOrNull()
                ?: return null
            val info = runCatching { version.getVersionInfo() }.getOrNull()
            val loaders = info?.loaderInfo?.map { it.name }.orEmpty()
            val loader = listOf("NeoForge", "Fabric", "Quilt", "Forge", "OptiFine")
                .firstOrNull { candidate -> loaders.any { it.equals(candidate, true) } }
                ?: loaders.firstOrNull().orEmpty()
            return SodiumInstaller.Target(
                minecraftVersion = info?.minecraftVersion.orEmpty(),
                loaderName = loader,
                rendererId = runCatching { version.getRenderer() }.getOrDefault(""),
                modsDir = File(runCatching { version.getGameDir() }.getOrNull() ?: return null, "mods")
            ).also { target ->
                // Keep the selected version name for the status line.
                sodiumVersionName = version.getVersionName()
                if (loaders.any { it.equals("OptiFine", true) } &&
                    SodiumInstaller.loaderSlug(target.loaderName) != null
                ) {
                    sodiumOptiFineLoader = true
                } else {
                    sodiumOptiFineLoader = false
                }
            }
        }
        fun refreshSodium() {
            val target = sodiumTarget()
            val scan = target?.let { SodiumInstaller.scan(it.modsDir) }
            val conflicts = (scan?.conflicts.orEmpty() +
                if (sodiumOptiFineLoader) listOf("OptiFine") else emptyList()).distinct()
            val present = scan?.enabledSodium ?: scan?.disabledSodium
            when {
                scan?.enabledSodium != null -> {
                    sodiumStatus.text = activity.getString(
                        R.string.tengine_sodium_status_present, scan.enabledSodium.name
                    )
                    sodiumButton.text = activity.getString(
                        R.string.tengine_sodium_disable, scan.enabledSodium.name
                    )
                    sodiumButton.isEnabled = true
                    sodiumButton.setOnClickListener {
                        runCatching { SodiumInstaller.setEnabled(scan.enabledSodium, false) }
                            .onSuccess {
                                Toast.makeText(
                                    activity,
                                    activity.getString(R.string.tengine_sodium_toggled, it.name),
                                    Toast.LENGTH_SHORT
                                ).show()
                                refreshSodium()
                            }
                            .onFailure {
                                Toast.makeText(
                                    activity,
                                    activity.getString(
                                        R.string.tengine_sodium_failed, it.message ?: ""
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                    }
                }
                scan?.disabledSodium != null &&
                    SodiumInstaller.blocker(target, conflicts) == SodiumInstaller.Blocker.NONE -> {
                    sodiumStatus.text = activity.getString(
                        R.string.tengine_sodium_status_present, scan.disabledSodium.name
                    )
                    sodiumButton.text = activity.getString(
                        R.string.tengine_sodium_enable, scan.disabledSodium.name
                    )
                    sodiumButton.isEnabled = true
                    sodiumButton.setOnClickListener {
                        runCatching { SodiumInstaller.setEnabled(scan.disabledSodium, true) }
                            .onSuccess {
                                Toast.makeText(
                                    activity,
                                    activity.getString(R.string.tengine_sodium_toggled, it.name),
                                    Toast.LENGTH_SHORT
                                ).show()
                                refreshSodium()
                            }
                            .onFailure {
                                Toast.makeText(
                                    activity,
                                    activity.getString(
                                        R.string.tengine_sodium_failed, it.message ?: ""
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                    }
                }
                else -> {
                    sodiumButton.text = activity.getString(R.string.tengine_sodium_install)
                    when (SodiumInstaller.blocker(target, conflicts)) {
                        SodiumInstaller.Blocker.NONE -> {
                            sodiumStatus.text = activity.getString(
                                R.string.tengine_sodium_status_ready,
                                sodiumVersionName,
                                target!!.minecraftVersion,
                                target.loaderName
                            )
                            sodiumButton.isEnabled = true
                            sodiumButton.setOnClickListener {
                                sodiumButton.isEnabled = false
                                Thread {
                                    val result = runCatching { SodiumInstaller.install(target) }
                                    activity.runOnUiThread {
                                        if (activity.isFinishing || activity.isDestroyed) {
                                            return@runOnUiThread
                                        }
                                        result
                                            .onSuccess { release ->
                                                Toast.makeText(
                                                    activity,
                                                    activity.getString(
                                                        R.string.tengine_sodium_installed,
                                                        release.filename
                                                    ),
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                            .onFailure { error ->
                                                Toast.makeText(
                                                    activity,
                                                    activity.getString(
                                                        R.string.tengine_sodium_failed,
                                                        error.message ?: error.javaClass.simpleName
                                                    ),
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        refreshSodium()
                                    }
                                }.start()
                            }
                        }
                        SodiumInstaller.Blocker.NO_VERSION_INFO -> {
                            sodiumStatus.text =
                                activity.getString(R.string.tengine_sodium_status_no_version)
                            sodiumButton.isEnabled = false
                        }
                        SodiumInstaller.Blocker.UNSUPPORTED_LOADER -> {
                            sodiumStatus.text = activity.getString(
                                R.string.tengine_sodium_status_loader,
                                target?.loaderName?.ifBlank { "vanilla" } ?: "vanilla"
                            )
                            sodiumButton.isEnabled = false
                        }
                        SodiumInstaller.Blocker.QUILT_TOO_NEW -> {
                            sodiumStatus.text = activity.getString(
                                R.string.tengine_sodium_status_quilt,
                                target?.minecraftVersion ?: ""
                            )
                            sodiumButton.isEnabled = false
                        }
                        SodiumInstaller.Blocker.RENDERER_NOT_MOBILEGLUES -> {
                            sodiumStatus.text =
                                activity.getString(R.string.tengine_sodium_status_renderer)
                            sodiumButton.isEnabled = false
                        }
                        SodiumInstaller.Blocker.CONFLICT -> {
                            sodiumStatus.text = activity.getString(
                                R.string.tengine_sodium_status_conflict,
                                conflicts.joinToString(", ")
                            )
                            sodiumButton.isEnabled = false
                        }
                    }
                    if (present != null && scan?.enabledSodium == null) {
                        sodiumStatus.text = sodiumStatus.text.toString() + " (" +
                            activity.getString(
                                R.string.tengine_sodium_status_present, present.name
                            ) + ")"
                    }
                }
            }
        }
        refreshSodium()

        current = toggleBox
        // ---- MobileGlues options (verified keys only). ----
        val switches = linkedMapOf<String, Switch>()
        fun switch(label: Int, checked: Boolean): Switch {
            val sw = Switch(activity).apply { setText(label); isChecked = checked }
            current.addView(sw); return sw
        }
        switches["compute"] = switch(R.string.tengine_compute, cfg.enableExtComputeShader && (gpu.vendor == GpuVendor.ADRENO || gpu.vendor == GpuVendor.XCLIPSE)).apply { isEnabled = (gpu.vendor == GpuVendor.ADRENO || gpu.vendor == GpuVendor.XCLIPSE) }
        switches["timer"] = switch(R.string.tengine_timer, cfg.enableExtTimerQuery)
        switches["dsa"] = switch(R.string.tengine_dsa, cfg.enableExtDirectStateAccess)
        switches["hideMg"] = switch(R.string.tengine_hide_mg, cfg.hideMGEnvLevel > 0)

        current = advancedBox
        fun spinner(label: Int, options: List<String>, values: List<Int>, cur: Int): Spinner {
            text(activity.getString(label))
            val sp = Spinner(activity).apply {
                adapter = ArrayAdapter(
                    activity, android.R.layout.simple_spinner_dropdown_item, options
                )
                setSelection(values.indexOf(cur).coerceAtLeast(0))
            }
            current.addView(sp)
            return sp
        }
        val noErrorValues = listOf(0, 1, 2, 3)
        val noError = spinner(
            R.string.tengine_no_error,
            listOf(
                "Auto", "Do not ignore errors",
                "Ignore shader/program errors",
                "Ignore shader/program + framebuffer errors"
            ),
            noErrorValues, cfg.enableNoError
        )
        val angleValues = listOf(0, 1, 2, 3)
        val angle = spinner(
            R.string.tengine_angle,
            listOf(
                "Disable if possible", "Enable if possible",
                "Force disable", "Force enable"
            ),
            angleValues, cfg.enableANGLE
        )
        val depthValues = listOf(0, 1, 2)
        val depthClear = spinner(
            R.string.tengine_depth_clear,
            listOf("Disabled", "Mode 1", "Mode 2 (existing configs only)"),
            depthValues, cfg.angleDepthClearFixMode
        )
        val fsrValues = listOf(0, 1, 2, 3, 4)
        val fsr = spinner(
            R.string.tengine_fsr1,
            listOf("Off", "Ultra Quality", "Quality", "Balanced", "Performance"),
            fsrValues, cfg.fsr1Setting
        )
        val glValues = TEngineConfigStore.GL_VERSION_VALUES
        val glVersion = spinner(
            R.string.tengine_gl_version,
            glValues.map { if (it == 0) "Default (4.0)" else "${it / 10}.${it % 10}" },
            glValues, cfg.customGLVersion
        )

        text(activity.getString(R.string.tengine_cache))
        val cache = EditText(activity).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(cfg.maxGlslCacheSize.toString())
        }; current.addView(cache)
        val clearCacheButton = button("") {}
        fun refreshCacheButton() {
            clearCacheButton.text = activity.getString(
                R.string.tengine_cache_clear, formatBytes(store.glslCacheSizeBytes())
            )
        }
        refreshCacheButton()
        clearCacheButton.setOnClickListener {
            val ok = store.clearGlslCache()
            Toast.makeText(
                activity,
                if (ok) R.string.tengine_cache_cleared else R.string.tengine_cache_clear_failed,
                Toast.LENGTH_SHORT
            ).show()
            refreshCacheButton(); refreshDiagnostics()
        }

        val multidrawStatus = text("")
        fun refreshMultidraw() {
            multidrawStatus.text = cfg.multidrawOrder?.let {
                activity.getString(R.string.tengine_multidraw_custom, it)
            } ?: activity.getString(R.string.tengine_multidraw_auto)
        }
        refreshMultidraw()
        button(activity.getString(R.string.tengine_multidraw_reset)) {
            runCatching {
                // Persist current UI state first would surprise; reset only
                // the MultiDraw keys on disk and mirror Auto in memory.
                store.resetMultidrawToAuto()
                cfg.multidrawOrder = null
                refreshMultidraw()
                Toast.makeText(
                    activity, R.string.tengine_multidraw_reset_done, Toast.LENGTH_SHORT
                ).show()
            }.onFailure {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.tengine_save_failed, it.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        fun refreshControls() {
            switches.getValue("compute").isChecked = cfg.enableExtComputeShader
            switches.getValue("timer").isChecked = cfg.enableExtTimerQuery
            switches.getValue("dsa").isChecked = cfg.enableExtDirectStateAccess
            switches.getValue("hideMg").isChecked = cfg.hideMGEnvLevel > 0
            noError.setSelection(noErrorValues.indexOf(cfg.enableNoError).coerceAtLeast(0))
            angle.setSelection(angleValues.indexOf(cfg.enableANGLE).coerceAtLeast(0))
            depthClear.setSelection(
                depthValues.indexOf(cfg.angleDepthClearFixMode).coerceAtLeast(0)
            )
            fsr.setSelection(fsrValues.indexOf(cfg.fsr1Setting).coerceAtLeast(0))
            glVersion.setSelection(glValues.indexOf(cfg.customGLVersion).coerceAtLeast(0))
            cache.setText(cfg.maxGlslCacheSize.toString())
            refreshMultidraw(); refreshDiagnostics(); refreshCacheButton()
        }

        current = presetBox
        val presetStatus = text("")
        val presetRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun presetButton(label: Int, preset: TEnginePreset) {
            val presetBtn = Button(activity).apply {
                setText(label)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
                setOnClickListener {
                    val applied = TEngineProfiles.applyPreset(gpu, preset, cfg)
                    cfg = applied.config
                    pendingResolution = applied.resolutionRatio
                    refreshControls()
                    presetStatus.text = activity.getString(
                        R.string.tengine_preset_applied,
                        activity.getString(label), applied.resolutionRatio
                    )
                }
            }
            presetRow.addView(presetBtn)
        }
        presetButton(R.string.tengine_preset_safe, TEnginePreset.SAFE)
        presetButton(R.string.tengine_preset_balanced, TEnginePreset.BALANCED)
        presetButton(R.string.tengine_preset_performance, TEnginePreset.PERFORMANCE)
        current.addView(presetRow)

        current = advancedBox
        button(activity.getString(R.string.tengine_reset_config)) {
            AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
                .setTitle(R.string.tengine_reset_config)
                .setMessage(R.string.tengine_reset_config_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.generic_confirm) { _, _ ->
                    runCatching { store.resetToDefaults() }
                        .onSuccess { defaults: TEngineConfig ->
                            cfg = defaults
                            pendingResolution = null
                            refreshControls()
                            Toast.makeText(
                                activity, R.string.tengine_reset_config_done, Toast.LENGTH_LONG
                            ).show()
                        }
                        .onFailure {
                            Toast.makeText(
                                activity,
                                activity.getString(
                                    R.string.tengine_save_failed, it.message ?: ""
                                ),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                }.show()
        }

        button(activity.getString(R.string.tengine_view_log)) {
            val log = store.readLogTail()
            val tv = TextView(activity).apply {
                text = log.ifBlank { activity.getString(R.string.tengine_log_empty) }
                setPadding(pad, pad, pad, pad); textSize = 11f
                setTextIsSelectable(true)
            }
            AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
                .setTitle(R.string.tengine_log_title)
                .setView(ScrollView(activity).apply { addView(tv) })
                .setPositiveButton(android.R.string.ok, null).show()
        }

        val scroll = ScrollView(activity).apply {
            addView(
                root, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setTitle(R.string.tengine_title)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.generic_confirm) { _, _ ->
                cfg.enableExtComputeShader = switches.getValue("compute").isChecked
                cfg.enableExtTimerQuery = switches.getValue("timer").isChecked
                cfg.enableExtDirectStateAccess = switches.getValue("dsa").isChecked
                cfg.hideMGEnvLevel = if (switches.getValue("hideMg").isChecked) 1 else 0
                cfg.enableNoError = noErrorValues[noError.selectedItemPosition]
                cfg.enableANGLE = angleValues[angle.selectedItemPosition]
                cfg.angleDepthClearFixMode = depthValues[depthClear.selectedItemPosition]
                cfg.fsr1Setting = fsrValues[fsr.selectedItemPosition]
                cfg.customGLVersion = glValues[glVersion.selectedItemPosition]
                cfg.maxGlslCacheSize = cache.text.toString().toIntOrNull() ?: cfg.maxGlslCacheSize
                runCatching {
                    TEngine.ensureConfigDir(activity)
                    store.save(cfg)
                    pendingResolution?.let { AllSettings.resolutionRatio.put(it).save() }
                }
                    .onSuccess {
                        Toast.makeText(activity, R.string.tengine_saved, Toast.LENGTH_SHORT).show()
                    }
                    .onFailure {
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.tengine_save_failed, it.message ?: ""),
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }.show()
    }

    // Transient status helpers for the Sodium section (single dialog at a time).
    private var sodiumVersionName: String = ""
    private var sodiumOptiFineLoader: Boolean = false
}
