package com.treelaunch.zalith.feature.skin

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.roundToInt

/**
 * Analyses a Minecraft skin texture and exposes the UV rectangles that the 2D preview needs.
 *
 * A skin texture is a flat unwrap of the character, and Minecraft ships two shapes of it:
 *
 *  - **Full** (64x64, 128x128, ...): the left arm and the left leg have their own box on the
 *    bottom half of the image (y = 48..64), and the second layer (hat, jacket, sleeves, pants)
 *    lives on the row at y = 32..48.
 *  - **Compact** (64x32, 128x64, ...): the image stops at y = 32. There is no second layer and
 *    no box for the left limbs, so the game mirrors the right side of the body instead.
 *
 * Reading a compact texture with the coordinates of a full one silently draws nothing, because
 * every rectangle of the second row falls outside the image. [hasSecondRow] is what tells the
 * two apart, and it is decided from the image size alone: the pixels of a texture cannot tell
 * you how tall the file is.
 *
 * HD skins (128x128, 256x256, ...) are scaled versions of the same layout, which is handled by
 * [unit].
 *
 * ## Where the numbers come from
 *
 * Every box of the unwrap is a cuboid of `w x h x d` placed at `(x, y)`, and its six faces are
 * laid out around it:
 *
 * ```
 *        +-------+-------+
 *        |  top  |bottom |      (w x d each)
 * +------+-------+-------+
 * | left | front | right |      front is w x h, the sides are d x h
 * +------+-------+-------+
 *               | back  |
 *               +-------+
 * ```
 *
 * That is the only source of the coordinates below, so the faces of one part never overlap and
 * a part can never be read from the face of its neighbour.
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

    /**
     * True when the texture has the second row (model y = 32..64).
     *
     * Only the full layout has it. It holds the second layer of the body and the boxes of the
     * left arm and the left leg; a compact texture has none of that.
     */
    val hasSecondRow: Boolean = bitmap.height >= BASE_TEXTURE_HEIGHT * unit

    /** The detected skin layout. */
    enum class Layout {
        /** 64x64 and up: the left limbs have their own box, the second layer exists. */
        FULL,

        /** 64x32 and up: no second layer, the left side of the body is mirrored. */
        COMPACT
    }

    /** The layout this texture uses. */
    val detectedLayout: Layout = if (hasSecondRow) Layout.FULL else Layout.COMPACT

    // --- Front facing parts, identical in every layout -------------------------------

    /** Face of the head. */
    val headFront: Rect = rect(8f, 8f, 8f, 8f)

    /** Second layer of the head (the hat). On the first row, so compact skins have it too. */
    val headOverlay: Rect = rect(40f, 8f, 8f, 8f)

    /** Front of the body. */
    val bodyFront: Rect = rect(20f, 20f, 8f, 12f)

    /** Front of the right arm. */
    val rightArmFront: Rect = rect(44f, 20f, 4f, 12f)

    /** Front of the right leg. */
    val rightLegFront: Rect = rect(4f, 20f, 4f, 12f)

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

    // --- Second layer, only on the full layout ---------------------------------------
    // These live on the row at y = 32..48. A compact texture stops at y = 32, so they are
    // left empty there and the preview simply skips them.

    /** Second layer of the body (the jacket). */
    val bodyOverlay: Rect = secondRow(20f, 36f, 8f, 12f)

    /** Second layer of the right arm (the sleeve). */
    val rightArmOverlay: Rect = secondRow(44f, 36f, 4f, 12f)

    /** Second layer of the right leg (the pants). */
    val rightLegOverlay: Rect = secondRow(4f, 36f, 4f, 12f)

    /** Back of the second layer (hat/jacket/sleeve/pants backs). */
    val headOverlayBack: Rect = rect(56f, 8f, 8f, 8f)
    val bodyOverlayBack: Rect = secondRow(32f, 36f, 8f, 12f)
    val rightArmOverlayBack: Rect = secondRow(52f, 36f, 4f, 12f)
    val rightLegOverlayBack: Rect = secondRow(12f, 36f, 4f, 12f)

    // --- Left side, layout dependent -------------------------------------------------

    /**
     * Front of the left arm.
     *
     * On the full layout it has its own box on the bottom row. A compact texture has no such
     * box, so the right arm is mirrored, which is exactly what the game does.
     */
    val leftArmFront: Rect =
        if (hasSecondRow) rect(36f, 52f, 4f, 12f) else rightArmFront

    /** Back of the left arm. */
    val leftArmBack: Rect =
        if (hasSecondRow) rect(44f, 52f, 4f, 12f) else rightArmBack

    /** Second layer of the left arm (the sleeve). */
    val leftArmOverlay: Rect =
        if (hasSecondRow) rect(52f, 52f, 4f, 12f) else Rect()

    /** Front of the left leg. */
    val leftLegFront: Rect =
        if (hasSecondRow) rect(20f, 52f, 4f, 12f) else rightLegFront

    /** Back of the left leg. */
    val leftLegBack: Rect =
        if (hasSecondRow) rect(28f, 52f, 4f, 12f) else rightLegBack

    /** Second layer of the left leg (the pants). */
    val leftLegOverlay: Rect =
        if (hasSecondRow) rect(4f, 52f, 4f, 12f) else Rect()

    val leftArmOverlayBack: Rect =
        if (hasSecondRow) rect(60f, 52f, 4f, 12f) else Rect()
    val leftLegOverlayBack: Rect =
        if (hasSecondRow) rect(12f, 52f, 4f, 12f) else Rect()

    /** True when the left arm and leg have to be drawn mirrored. */
    val mirrorLeftSide: Boolean = !hasSecondRow

    /**
     * Best effort detection of the arm model used in game.
     *
     * Slim ("Alex") skins are authored in the same four pixel wide box as classic ones, but
     * leave the outermost column of every arm face empty. Checking that column on both arms is
     * what tells the two models apart.
     */
    fun detectedModel(): String {
        // Outermost column of the front of the right arm (x = 44..48).
        val rightArmEmpty = !hasContent(47f, 20f, 1f, 12f)
        // Outermost column of the front of the left arm (x = 36..40), or the same column as
        // the right arm when the left side is only a mirror of it.
        val leftArmEmpty = if (hasSecondRow) !hasContent(39f, 52f, 1f, 12f) else rightArmEmpty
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

    /**
     * Like [rect], but empty when the texture has no second row.
     *
     * Returning an empty rectangle instead of one outside the image keeps the caller honest:
     * [Rect.isEmpty] is true, so nothing is drawn, and no coordinate ever points at a pixel
     * that does not exist.
     */
    private fun secondRow(x: Float, y: Float, w: Float, h: Float): Rect =
        if (hasSecondRow) rect(x, y, w, h) else Rect()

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
