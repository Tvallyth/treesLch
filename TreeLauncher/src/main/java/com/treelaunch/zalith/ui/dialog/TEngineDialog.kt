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
import com.treelaunch.zalith.tengine.TEngine
import com.treelaunch.zalith.tengine.TEngineConfigStore

object TEngineDialog {
    fun show(activity: Activity) {
        val store = TEngineConfigStore(TEngine.configDir(activity))
        val cfg = store.load()
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad)
        }
        fun text(s: String) = TextView(activity).apply { text = s }.also { root.addView(it) }
        val builtIn = TEngine.isBuiltInAvailable(activity)
        val plugin = TEngine.isPluginInstalled(activity)
        when {
            builtIn && plugin -> text(activity.getString(R.string.tengine_plugin_override))
            builtIn -> text(activity.getString(R.string.tengine_builtin_available))
            plugin -> text(activity.getString(R.string.tengine_plugin_found))
            else -> text(activity.getString(R.string.tengine_unavailable))
        }
        text(activity.getString(R.string.tengine_credit))
        val sourceButton = Button(activity).apply {
            setText(R.string.tengine_source_offer)
            setOnClickListener {
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/MobileGL-Dev/MobileGlues")))
                }
            }
        }; root.addView(sourceButton)
        val switches = linkedMapOf<String, Switch>()
        fun switch(label: Int, checked: Boolean): Switch {
            val sw = Switch(activity).apply { setText(label); isChecked = checked }
            root.addView(sw); return sw
        }
        switches["noError"] = switch(R.string.tengine_no_error, cfg.enableNoError)
        switches["gl43"] = switch(R.string.tengine_gl43, cfg.enableExtGL43)
        switches["compute"] = switch(R.string.tengine_compute, cfg.enableExtComputeShader)
        switches["timer"] = switch(R.string.tengine_timer, cfg.enableExtTimerQuery)
        switches["dsa"] = switch(R.string.tengine_dsa, cfg.enableExtDirectStateAccess)

        text(activity.getString(R.string.tengine_angle))
        val angleValues = listOf(0, 2, 3)
        val angle = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Off", "ANGLE mode 2", "ANGLE mode 3"))
            setSelection(angleValues.indexOf(cfg.enableANGLE).coerceAtLeast(0))
        }; root.addView(angle)

        text(activity.getString(R.string.tengine_cache))
        val cache = EditText(activity).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(cfg.maxGlslCacheSize.toString())
        }; root.addView(cache)

        text(activity.getString(R.string.tengine_gl_version))
        val glVersion = EditText(activity).apply { setText(cfg.customGLVersion); hint = "4.0" }
        root.addView(glVersion)

        val logButton = Button(activity).apply {
            setText(R.string.tengine_view_log)
            setOnClickListener {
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
        }; root.addView(logButton)

        val scroll = ScrollView(activity).apply {
            addView(root, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setTitle(R.string.tengine_title)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.generic_confirm) { _, _ ->
                cfg.enableNoError = switches.getValue("noError").isChecked
                cfg.enableExtGL43 = switches.getValue("gl43").isChecked
                cfg.enableExtComputeShader = switches.getValue("compute").isChecked
                cfg.enableExtTimerQuery = switches.getValue("timer").isChecked
                cfg.enableExtDirectStateAccess = switches.getValue("dsa").isChecked
                cfg.enableANGLE = angleValues[angle.selectedItemPosition]
                cfg.maxGlslCacheSize = cache.text.toString().toIntOrNull() ?: cfg.maxGlslCacheSize
                cfg.customGLVersion = glVersion.text.toString()
                runCatching { store.save(cfg) }
                    .onSuccess { Toast.makeText(activity, R.string.tengine_saved, Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(activity,
                        activity.getString(R.string.tengine_save_failed, it.message ?: ""),
                        Toast.LENGTH_LONG).show() }
            }.show()
    }
}
