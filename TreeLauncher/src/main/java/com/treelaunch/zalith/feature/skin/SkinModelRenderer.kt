package com.treelaunch.zalith.feature.skin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws the flat, front facing version of a Minecraft skin, the same way the inventory
 * screen of the game shows the player model.
 *
 * The renderer is intentionally allocation free while drawing: the same [Paint] and
 * [RectF] instances are reused so that the preview can be animated without creating
 * garbage on every frame.
 */
class SkinModelRenderer(private val skin: SkinTexture) {

    private val bitmap: Bitmap = skin.bitmap

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val destination = RectF()
    private val source = Rect()

    /**
     * Draws the whole body inside [bounds].
     *
     * @param phase animation phase, between 0 and 1. 0 means "resting".
     */
    fun draw(canvas: Canvas, bounds: RectF, phase: Float = 0f) {
        if (bounds.width() <= 0f || bounds.height() <= 0f) return

        val scale = min(bounds.width() / SkinTexture.MODEL_WIDTH, bounds.height() / SkinTexture.MODEL_HEIGHT)
        if (scale <= 0f) return

        val left = bounds.centerX() - (SkinTexture.MODEL_WIDTH * scale) / 2f
        val top = bounds.centerY() - (SkinTexture.MODEL_HEIGHT * scale) / 2f

        // A very gentle idle animation: the upper body breathes, the arms sway.
        val wave = sin(phase * 2f * Math.PI.toFloat())
        val bob = wave * 0.35f
        val sway = wave * 0.9f

        // Legs.
        drawPart(
            canvas,
            skin.rightLegFront,
            skin.rightLegOverlay,
            left, top, 4f, 20f + bob, 4f, 12f, scale, mirror = false
        )
        drawPart(
            canvas,
            skin.leftLegFront,
            skin.rightLegOverlay,
            left, top, 8f, 20f + bob, 4f, 12f, scale, mirror = skin.mirrorLeftSide
        )

        // Body.
        drawPart(
            canvas,
            skin.bodyFront,
            skin.bodyOverlay,
            left, top, 4f, 8f + bob, 8f, 12f, scale, mirror = false
        )

        // Arms. The left arm of the model is the right arm of the character.
        drawPart(
            canvas,
            skin.rightArmFront,
            skin.rightArmOverlay,
            left, top, 0f, 8f + bob + sway, 4f, 12f, scale, mirror = false
        )
        drawPart(
            canvas,
            skin.leftArmFront,
            skin.rightArmOverlay,
            left, top, 12f, 8f + bob - sway, 4f, 12f, scale, mirror = skin.mirrorLeftSide
        )

        // Head.
        drawPart(
            canvas,
            skin.headFront,
            skin.headOverlay,
            left, top, 4f, 0f + bob, 8f, 8f, scale, mirror = false
        )
    }

    /**
     * Draws the head of the skin, centred inside [bounds].
     */
    fun drawHead(canvas: Canvas, bounds: RectF) {
        if (bounds.width() <= 0f || bounds.height() <= 0f) return

        val size = min(bounds.width(), bounds.height())
        destination.set(
            bounds.centerX() - size / 2f,
            bounds.centerY() - size / 2f,
            bounds.centerX() + size / 2f,
            bounds.centerY() + size / 2f
        )
        drawRect(canvas, skin.headFront, destination, mirror = false)
        drawRect(canvas, skin.headOverlay, destination, mirror = false)
    }

    private fun drawPart(
        canvas: Canvas,
        base: Rect,
        overlay: Rect?,
        left: Float,
        top: Float,
        modelX: Float,
        modelY: Float,
        modelW: Float,
        modelH: Float,
        scale: Float,
        mirror: Boolean
    ) {
        destination.set(
            left + modelX * scale,
            top + modelY * scale,
            left + (modelX + modelW) * scale,
            top + (modelY + modelH) * scale
        )
        drawRect(canvas, base, destination, mirror)
        overlay?.let { drawRect(canvas, it, destination, mirror) }
    }

    private fun drawRect(canvas: Canvas, src: Rect, dst: RectF, mirror: Boolean) {
        if (src.width() <= 0 || src.height() <= 0) return
        // Skip parts that do not exist in this texture (for example the overlay layers
        // of a 64x32 skin, which simply has no second layer).
        if (src.left < 0 || src.top < 0 || src.right > bitmap.width || src.bottom > bitmap.height) {
            return
        }
        source.set(src)

        canvas.save()
        if (mirror) {
            canvas.scale(-1f, 1f, dst.centerX(), dst.centerY())
        }
        canvas.drawBitmap(bitmap, source, dst, paint)
        canvas.restore()
    }
}
