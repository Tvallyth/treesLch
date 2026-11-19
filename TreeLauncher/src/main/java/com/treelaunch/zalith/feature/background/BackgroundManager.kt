package com.treelaunch.zalith.feature.background

import android.content.Context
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


    private val defaultProperties: Properties
        get() {
            val properties = Properties()
            properties.setProperty(BackgroundType.MAIN_MENU.name, NULL)
            properties.setProperty(BackgroundType.CUSTOM_CONTROLS.name, NULL)
            properties.setProperty(BackgroundType.IN_GAME.name, NULL)
            return properties
        }

    /** Parsed once and reused until the file changes; the old getter re-read it on every call. */
    private var cachedProperties: Properties? = null
    private var cachedStamp = -1L

    val properties: Properties
        get() {
            val file = FILE_BACKGROUND_PROPERTIES
            if (!file.exists()) return defaultProperties
            val stamp = file.lastModified()
            cachedProperties?.let { if (cachedStamp == stamp) return it }

            val properties = Properties()
            runCatching {
                FileReader(file).use { fileReader -> properties.load(fileReader) }
            }.getOrElse { e ->
                Logging.e("BackgroundManager", Tools.printToString(e))
                return defaultProperties
            }
            cachedProperties = properties
            cachedStamp = stamp
            return properties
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

        // Loading before layout hands Glide override(0, 0), which decodes the wallpaper at full
        // resolution on the main thread. Wait for real dimensions and skip unchanged reloads.
        if (backgroundView.width <= 0 || backgroundView.height <= 0) {
            backgroundView.post { setBackgroundImage(context, backgroundType, backgroundView, callback) }
            return
        }
        // Include the file timestamp: replacing a wallpaper at the same path must reload it.
        val tag = backgroundImage.absolutePath + "|" + backgroundImage.lastModified()
        if (backgroundView.tag == tag) {
            callback?.callback(true)
            return
        }
        backgroundView.tag = tag
        Glide.with(context).load(backgroundImage)
            .override(backgroundView.width, backgroundView.height)
            .centerCrop()
            .into(CallbackDrawableImageViewTarget(backgroundView) { loaded ->
                // A failed decode must not poison the cache tag; otherwise the same broken image
                // is considered "already applied" forever.
                if (!loaded) backgroundView.tag = null
                callback?.callback(loaded)
            })
    }

    /**
     * Intentionally a no-op.
     *
     * A full-screen RenderEffect blur re-renders the whole wallpaper every frame and was the
     * main reason the launcher felt heavy on the home screen. The glass surfaces already read
     * as translucent panes on their own, so the expensive blur is no longer applied. Kept as a
     * method so existing callers do not need to change.
     */
    @JvmStatic
    fun applyFrostedGlass(backgroundView: ImageView) = Unit

    @JvmStatic
    fun clearBackgroundImage(
        backgroundView: ImageView
    ) {
        backgroundView.background = null
        backgroundView.setImageDrawable(null)
        backgroundView.tag = null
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
            cachedProperties = null
            cachedStamp = -1L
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