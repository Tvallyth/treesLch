package com.treelaunch.zalith.feature.background

import android.app.ActivityManager
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.treelaunch.zalith.InfoDistributor
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.utils.path.PathManager
import com.treelaunch.zalith.utils.file.FileTools.Companion.mkdirs
import com.treelaunch.zalith.utils.image.ImageUtils.Companion.isImage
import net.kdt.pojavlaunch.Tools
import java.io.File
import java.io.FileReader
import java.io.FileWriter
import java.util.Properties

object BackgroundManager {
    private val FILE_BACKGROUND_PROPERTIES: File = File(PathManager.DIR_DATA, "background.properties")
    const val NULL: String = "null"

    /** How strong the wallpaper is blurred, in pixels. */
    private const val FROST_RADIUS = 34f

    private val defaultProperties: Properties
        get() {
            val properties = Properties()
            properties.setProperty(BackgroundType.MAIN_MENU.name, NULL)
            properties.setProperty(BackgroundType.CUSTOM_CONTROLS.name, NULL)
            properties.setProperty(BackgroundType.IN_GAME.name, NULL)
            return properties
        }

    val properties: Properties
        get() {
            FILE_BACKGROUND_PROPERTIES.apply {
                if (!exists()) {
                    return@apply
                }

                val properties = Properties()
                runCatching {
                    FileReader(this).use { fileReader ->
                        properties.load(fileReader)
                    }
                }.getOrElse { e ->
                    Logging.e("BackgroundManager", Tools.printToString(e))
                    return@apply
                }

                return properties
            }

            return defaultProperties
        }

    @JvmStatic
    fun setBackgroundImage(
        context: Context,
        backgroundType: BackgroundType,
        backgroundView: ImageView,
        callback: CallbackDrawableImageViewTarget.Callback? = null
    ) {
        // Glass needs something behind it. Without a picture the window used to fall back to a
        // flat colour, which made every translucent panel look like a plain grey box. The
        // ambient backdrop is a low contrast light field that gives the blur something to work
        // with, so the panes read as glass even with no wallpaper of their own.
        backgroundView.setImageDrawable(
            ContextCompat.getDrawable(context, R.drawable.glass_backdrop)
        )

        val backgroundImage = getBackgroundImage(backgroundType) ?: run {
            callback?.callback(false)
            return
        }

        Glide.with(context).load(backgroundImage)
            .override(backgroundView.width, backgroundView.height)
            .centerCrop()
            .into(CallbackDrawableImageViewTarget(backgroundView, callback))

        applyFrostedGlass(backgroundView)
    }

    /**
     * Blurs the wallpaper so that the glass surfaces of the launcher float on top of a frosted
     * background instead of a sharp picture.
     *
     * The blur effect is only available from Android 12 on, on older versions the wallpaper
     * stays sharp but the glass surfaces still work.
     */
    @JvmStatic
    fun applyFrostedGlass(backgroundView: ImageView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        // A full screen blur is expensive, so devices that are short on memory keep a sharp
        // wallpaper and only get the translucent glass surfaces.
        val lowRam = (backgroundView.context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true
        if (lowRam) return
        runCatching {
            backgroundView.setRenderEffect(
                RenderEffect.createBlurEffect(FROST_RADIUS, FROST_RADIUS, Shader.TileMode.CLAMP)
            )
        }.onFailure { e ->
            Logging.e("BackgroundManager", "Failed to blur the background", e)
        }
    }

    @JvmStatic
    fun clearBackgroundImage(
        backgroundView: ImageView
    ) {
        backgroundView.background = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { backgroundView.setRenderEffect(null) }
        }
        backgroundView.setImageDrawable(null)
    }

    @JvmStatic
    fun hasBackgroundImage(backgroundType: BackgroundType): Boolean {
        val pngName = properties[backgroundType.name] as String?
        return pngName != null && pngName != NULL
    }

    fun getBackgroundImage(backgroundType: BackgroundType): File? {
        if (!hasBackgroundImage(backgroundType)) return null

        val pngName = properties[backgroundType.name] as String

        val backgroundImage = File(PathManager.DIR_BACKGROUND, pngName)
        if (!backgroundImage.exists() || !isImage(backgroundImage)) return null
        return backgroundImage
    }

    private fun saveProperties(properties: Properties) {
        PathManager.DIR_BACKGROUND.apply {
            if (!exists()) mkdirs(this)
        }

        runCatching {
            properties.store(
                FileWriter(FILE_BACKGROUND_PROPERTIES),
                "${InfoDistributor.APP_NAME} Background Properties File"
            )
        }.getOrElse { e -> Logging.e("saveProperties", Tools.printToString(e)) }
    }

    fun saveProperties(map: Map<BackgroundType, String>) {
        val properties = Properties()
        properties.setProperty(
            BackgroundType.MAIN_MENU.name,
            map[BackgroundType.MAIN_MENU] ?: NULL
        )
        properties.setProperty(
            BackgroundType.CUSTOM_CONTROLS.name,
            map[BackgroundType.CUSTOM_CONTROLS] ?: NULL
        )
        properties.setProperty(
            BackgroundType.IN_GAME.name,
            map[BackgroundType.IN_GAME] ?: NULL
        )

        saveProperties(properties)
    }
}