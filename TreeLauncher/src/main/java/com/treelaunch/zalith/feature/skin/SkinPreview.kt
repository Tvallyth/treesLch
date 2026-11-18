package com.treelaunch.zalith.feature.skin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect

/**
 * Draws a small front-view character from a Minecraft skin texture.
 *
 * This is deliberately a plain Canvas renderer: the old manager used a live 3D preview, which
 * was one of the heaviest screens on low-end phones. The flat preview answers the user's real
 * question ("is this the right skin?") for a fraction of the cost, and the source bitmap is
 * already cached by [SkinDecoder].
 */
object SkinPreview {

    private const val MODEL_WIDTH = 16
    private const val MODEL_HEIGHT = 32

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Renders a front view at any size while keeping the 1:2 character proportions. */
    @JvmStatic
    fun render(source: Bitmap, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val skin = SkinTexture(source)
        if (!skin.isRenderable) return out

        val unitX = width / MODEL_WIDTH.toFloat()
        val unitY = height / MODEL_HEIGHT.toFloat()

        fun part(src: Rect, x: Float, y: Float, w: Float, h: Float) {
            if (src.isEmpty) return
            val dst = Rect(
                (x * unitX).toInt(),
                (y * unitY).toInt(),
                ((x + w) * unitX).toInt(),
                ((y + h) * unitY).toInt()
            )
            if (!dst.isEmpty) canvas.drawBitmap(source, src, dst, paint)
        }

        // Base layer: back-to-front is irrelevant for a flat front view, but draw the torso
        // first so the head and limbs overlap it cleanly at small sizes.
        part(skin.bodyFront, 4f, 8f, 8f, 12f)
        part(skin.rightArmFront, 0f, 8f, 4f, 12f)
        part(skin.leftArmFront, 12f, 8f, 4f, 12f)
        part(skin.rightLegFront, 4f, 20f, 4f, 12f)
        part(skin.leftLegFront, 8f, 20f, 4f, 12f)
        part(skin.headFront, 4f, 0f, 8f, 8f)

        // Second layer (hat / jacket / sleeves / pants). Empty rects are skipped for compact
        // 64x32 skins, so the same code handles both layouts.
        part(skin.bodyOverlay, 4f, 8f, 8f, 12f)
        part(skin.rightArmOverlay, 0f, 8f, 4f, 12f)
        part(skin.leftArmOverlay, 12f, 8f, 4f, 12f)
        part(skin.rightLegOverlay, 4f, 20f, 4f, 12f)
        part(skin.leftLegOverlay, 8f, 20f, 4f, 12f)
        part(skin.headOverlay, 4f, 0f, 8f, 8f)

        return out
    }
}
