package com.treelaunch.zalith.feature.skin

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.roundToInt

/**
 * Analyses a Minecraft skin texture and exposes the UV rectangles that the 2D preview needs.
 *
 * Minecraft ships several skin layouts and they are *not* interchangeable:
 *
 *  - **Classic** (64x64): the left arm and the left leg live on their own row (y = 48..64).
 *  - **Modern** (64x64): the left leg sits at x = 16..32 and the left arm at x = 40..56, both
 *    on the bottom row.
 *  - **Compact** (64x32): there is no bottom row at all, the left side mirrors the right side.
 *
 * Instead of guessing, the layout is detected from the pixels of the texture itself, so an
 * imported skin is always rendered with the correct left arm / left leg.
 *
 * HD skins (128x128, 256x256, ...) are simply scaled versions of the same layout, which is
 * handled by [unit].
 */
class SkinTexture(val bitmap: Bitmap) {

    companion object {
        /** Width of the flat model, in Minecraft model pixels. */
        const val MODEL_WIDTH = 16

        /** Height of the flat model, in Minecraft model pixels. */
        const val MODEL_HEIGHT = 32

        private const val BASE_TEXTURE_WIDTH = 64
        private const val BASE_TEXTURE_HEIGHT = 64
        private const val COMPACT_TEXTURE_HEIGHT = 32

        /** The classic model, arms are four pixels wide. */
        const val MODEL_CLASSIC = "classic"

        /** The slim model, arms are three pixels wide. */
        const val MODEL_SLIM = "slim"

        /**
         * Checks that the given bitmap can be used as a Minecraft skin.
         *
         * A valid skin is a square texture (64x64, 128x128, ...) or a texture that is exactly
         * twice as wide as it is high (64x32, 128x64, ...).
         */
        @JvmStatic
        fun isSupportedSkin(bitmap: Bitmap): Boolean {
            val width = bitmap.width
            val height = bitmap.height
            return width >= BASE_TEXTURE_WIDTH && width % BASE_TEXTURE_WIDTH == 0 &&
                (height == width || height == width / 2)
        }
    }

    /** Texture pixels per Minecraft model pixel. */
    val unit: Float =
        if (bitmap.width >= BASE_TEXTURE_WIDTH) bitmap.width / BASE_TEXTURE_WIDTH.toFloat() else 1f

    /** True when the texture is large enough to be rendered as a full body. */
    val isRenderable: Boolean =
        bitmap.width >= BASE_TEXTURE_WIDTH && bitmap.height >= COMPACT_TEXTURE_HEIGHT

    private val layout: Layout = detectLayout()

    /** The detected skin layout. */
    enum class Layout { CLASSIC, MODERN, COMPACT }

    /** The layout this texture uses. */
    val detectedLayout: Layout get() = layout

    // --- Front facing parts, identical in every layout -------------------------------

    /** Face of the head. */
    val headFront: Rect = rect(8f, 8f, 8f, 8f)

    /** Second layer of the head (the hat). */
    val headOverlay: Rect = rect(40f, 8f, 8f, 8f)

    /** Front of the body. */
    val bodyFront: Rect = rect(20f, 20f, 8f, 12f)

    /** Second layer of the body (the jacket). */
    val bodyOverlay: Rect = rect(20f, 36f, 8f, 12f)

    /** Front of the right arm. */
    val rightArmFront: Rect = rect(44f, 20f, 4f, 12f)

    /** Second layer of the right arm (the sleeve). */
    val rightArmOverlay: Rect = rect(44f, 36f, 4f, 12f)

    /** Front of the right leg. */
    val rightLegFront: Rect = rect(4f, 20f, 4f, 12f)

    /** Second layer of the right leg (the pants). */
    val rightLegOverlay: Rect = rect(4f, 36f, 4f, 12f)

    // --- Back facing parts ------------------------------------------------------------
    // The game shows the cape from behind, so the back of the character has to be drawn
    // before the cape goes on top of it.

    /** Back of the head. */
    val headBack: Rect = rect(24f, 8f, 8f, 8f)

    /** Back of the body. */
    val bodyBack: Rect = rect(32f, 20f, 8f, 12f)

    /** Back of the right arm. */
    val rightArmBack: Rect = rect(52f, 20f, 4f, 12f)

    /** Back of the right leg. */
    val rightLegBack: Rect = rect(12f, 20f, 4f, 12f)

    // --- Left side, layout dependent -------------------------------------------------

    /** Front of the left arm, or the right arm when the left side has to be mirrored. */
    val leftArmFront: Rect = when (layout) {
        Layout.CLASSIC -> rect(52f, 52f, 4f, 12f)
        Layout.MODERN -> rect(44f, 52f, 4f, 12f)
        Layout.COMPACT -> rightArmFront
    }

    /** Front of the left leg, or the right leg when the left side has to be mirrored. */
    val leftLegFront: Rect = when (layout) {
        Layout.CLASSIC -> rect(4f, 52f, 4f, 12f)
        Layout.MODERN -> rect(20f, 52f, 4f, 12f)
        Layout.COMPACT -> rightLegFront
    }

    /** True when the left arm and leg have to be drawn mirrored. */
    val mirrorLeftSide: Boolean = layout == Layout.COMPACT

    /**
     * Best effort detection of the arm model used in game.
     *
     * Slim ("Alex") skins leave the outermost column of each arm texture empty, classic ones do
     * not. The right arm front is always at x = 44..48; the left arm is either its mirror on the
     * bottom row (modern) or at x = 52..56 (classic).
     */
    fun detectedModel(): String {
        val rightArmEmpty = !hasContent(47f, 20f, 1f, 12f)
        val leftArmEmpty = when (layout) {
            Layout.CLASSIC -> !hasContent(55f, 52f, 1f, 12f)
            Layout.MODERN -> !hasContent(47f, 52f, 1f, 12f)
            Layout.COMPACT -> rightArmEmpty
        }
        return if (rightArmEmpty && leftArmEmpty) MODEL_SLIM else MODEL_CLASSIC
    }

    /**
     * Builds a texture rectangle from model coordinates.
     *
     * @param x left edge, in model pixels
     * @param y top edge, in model pixels
     * @param w width, in model pixels
     * @param h height, in model pixels
     */
    fun rect(x: Float, y: Float, w: Float, h: Float): Rect {
        val left = (x * unit).roundToInt()
        val top = (y * unit).roundToInt()
        val right = ((x + w) * unit).roundToInt()
        val bottom = ((y + h) * unit).roundToInt()
        return Rect(left, top, right, bottom)
    }

    private fun detectLayout(): Layout {
        if (!isRenderable) return Layout.COMPACT
        // Classic keeps the left leg at x = 0..16 on the bottom row, modern does not.
        if (hasContent(4f, 52f, 4f, 12f)) return Layout.CLASSIC
        // Modern moves the left leg to x = 16..32 on the bottom row.
        if (bitmap.height >= BASE_TEXTURE_HEIGHT && hasContent(20f, 52f, 4f, 12f)) {
            return Layout.MODERN
        }
        return Layout.COMPACT
    }

    /** True when at least one pixel of the given model region is not fully transparent. */
    private fun hasContent(x: Float, y: Float, w: Float, h: Float): Boolean {
        val left = (x * unit).roundToInt().coerceIn(0, bitmap.width)
        val top = (y * unit).roundToInt().coerceIn(0, bitmap.height)
        val right = ((x + w) * unit).roundToInt().coerceIn(left, bitmap.width)
        val bottom = ((y + h) * unit).roundToInt().coerceIn(top, bitmap.height)
        if (right <= left || bottom <= top) return false

        val pixels = IntArray((right - left) * (bottom - top))
        bitmap.getPixels(pixels, 0, right - left, left, top, right - left, bottom - top)
        for (pixel in pixels) {
            if (pixel ushr 24 != 0) return true
        }
        return false
    }
}
