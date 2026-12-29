package com.treelaunch.zalith.feature.skin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.roundToInt

/**
 * Draws a small front-view character from a Minecraft skin texture.
 *
 * This is deliberately a plain Canvas renderer: the old manager used a live 3D preview, which
 * was one of the heaviest screens on low-end phones. The flat preview answers the user's real
 * question ("is this the right skin?") for a fraction of the cost, and the source bitmap is
 * already cached by [SkinDecoder].
 *
 * Pixel art must stay pixel art: the paint has no bitmap filtering and no anti-aliasing, so
 * every source pixel maps to a hard-edged block of destination pixels (nearest-neighbour)
 * instead of being blended into its neighbours. Callers should still render at (or above)
 * the size the preview is displayed at — 192x384 for the main preview, 96x192 for list
 * thumbnails — so the ImageView never has to upscale.
 */
object SkinPreview {

    private const val MODEL_WIDTH = 16
    private const val MODEL_HEIGHT = 32

    // No FILTER_BITMAP_FLAG, no ANTI_ALIAS_FLAG: both blur pixel art. The flags are also
    // cleared explicitly so a future edit cannot silently re-enable smoothing.
    private val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
    }

    private val placeholderPaint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
        // Neutral mid-grey at low alpha reads as a silhouette on light and dark cards alike.
        color = Color.argb(56, 128, 128, 128)
        style = Paint.Style.FILL
    }

    /**
     * Renders a front view at any size while keeping the 1:2 character proportions.
     *
     * The arm model is detected from the texture (see [SkinTexture.detectedModel]).
     */
    @JvmStatic
    fun render(source: Bitmap, width: Int, height: Int): Bitmap =
        render(source, width, height, null)

    /**
     * Renders a front view, honouring an explicitly chosen arm model when there is one.
     *
     * @param model [SkinTexture.MODEL_SLIM] or [SkinTexture.MODEL_CLASSIC] if the user picked
     *   a model for this skin; anything else (including null) falls back to detecting the
     *   model from the texture. Detection is only a heuristic — a classic skin whose outer
     *   arm column happens to be transparent looks slim — so an explicit choice always wins.
     */
    @JvmStatic
    fun render(source: Bitmap, width: Int, height: Int, model: String?): Bitmap =
        renderSide(source, width, height, model, back = false)

    /** Back view, same proportions/model rules as [render]. */
    @JvmStatic
    fun renderBack(source: Bitmap, width: Int, height: Int, model: String?): Bitmap =
        renderSide(source, width, height, model, back = true)

    /**
     * Ely.by-style showcase: a large front character with the back view standing behind it,
     * offset to the side and slightly smaller/darker, plus a soft ground shadow. Still one
     * cached Canvas bitmap — no live 3D surface — so it stays cheap on low-end phones while
     * filling the wide landscape preview panel instead of a tiny figure in an empty card.
     */
    @JvmStatic
    fun renderShowcase(source: Bitmap, width: Int, height: Int, model: String?): Bitmap {
        val outWidth = width.coerceAtLeast(1)
        val outHeight = height.coerceAtLeast(1)
        val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val frontH = (outHeight * 0.96f).roundToInt()
        val frontW = frontH / 2
        val backH = (outHeight * 0.82f).roundToInt()
        val backW = backH / 2
        val front = render(source, frontW, frontH, model)
        val back = renderBack(source, backW, backH, model)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 0, 0, 0) }
        val groundY = outHeight * 0.985f
        canvas.drawOval(outWidth * 0.18f, groundY - outHeight * 0.035f, outWidth * 0.82f, groundY, shadow)
        val backPaint = Paint().apply { isFilterBitmap = false; alpha = 215 }
        canvas.drawBitmap(back, outWidth * 0.56f, outHeight - backH.toFloat(), backPaint)
        canvas.drawBitmap(front, outWidth * 0.20f, outHeight - frontH.toFloat(), paint)
        return out
    }

    private fun renderSide(source: Bitmap, width: Int, height: Int, model: String?, back: Boolean): Bitmap {
        val outWidth = width.coerceAtLeast(1)
        val outHeight = height.coerceAtLeast(1)
        val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val skin = SkinTexture(source)
        if (!skin.isRenderable) return out

        val slim = when (model) {
            SkinTexture.MODEL_SLIM -> true
            SkinTexture.MODEL_CLASSIC -> false
            else -> skin.detectedModel() == SkinTexture.MODEL_SLIM
        }
        // Slim arms are 3 model pixels wide, centred in the classic 4-pixel slot with a
        // 0.5px offset on each side, so the shoulders stay aligned with the torso instead
        // of the 3px texture being stretched over 4px.
        val armWidth = if (slim) 3f else 4f
        val rightArmX = (4f - armWidth) / 2f
        val leftArmX = 12f + (4f - armWidth) / 2f

        val unitX = outWidth / MODEL_WIDTH.toFloat()
        val unitY = outHeight / MODEL_HEIGHT.toFloat()

        fun part(src: Rect, x: Float, y: Float, w: Float, h: Float) {
            if (src.isEmpty) return
            // Round (never truncate) the destination edges: truncation leaves 1px gaps or
            // overlaps between neighbouring parts at sizes that are not exact multiples of
            // the model, which shows up as seams down the character.
            val dst = Rect(
                (x * unitX).roundToInt(),
                (y * unitY).roundToInt(),
                ((x + w) * unitX).roundToInt(),
                ((y + h) * unitY).roundToInt()
            )
            if (!dst.isEmpty) canvas.drawBitmap(source, src, dst, paint)
        }

        fun arm(src: Rect, x: Float) = part(armSource(src, slim), x, 8f, armWidth, 12f)
        val head = if (back) skin.headBack else skin.headFront
        val body = if (back) skin.bodyBack else skin.bodyFront
        val rArm = if (back) skin.rightArmBack else skin.rightArmFront
        val lArm = if (back) skin.leftArmBack else skin.leftArmFront
        val rLeg = if (back) skin.rightLegBack else skin.rightLegFront
        val lLeg = if (back) skin.leftLegBack else skin.leftLegFront

        // Base layer: back-to-front is irrelevant for a flat front view, but draw the torso
        // first so the head and limbs overlap it cleanly at small sizes.
        part(body, 4f, 8f, 8f, 12f)
        arm(rArm, rightArmX)
        arm(lArm, leftArmX)
        part(rLeg, 4f, 20f, 4f, 12f)
        part(lLeg, 8f, 20f, 4f, 12f)
        part(head, 4f, 0f, 8f, 8f)

        // Second layer (hat / jacket / sleeves / pants). Empty rects are skipped for compact
        // 64x32 skins, so the same code handles both layouts.
        part(if (back) skin.bodyOverlayBack else skin.bodyOverlay, 4f, 8f, 8f, 12f)
        arm(if (back) skin.rightArmOverlayBack else skin.rightArmOverlay, rightArmX)
        arm(if (back) skin.leftArmOverlayBack else skin.leftArmOverlay, leftArmX)
        part(if (back) skin.rightLegOverlayBack else skin.rightLegOverlay, 4f, 20f, 4f, 12f)
        part(if (back) skin.leftLegOverlayBack else skin.leftLegOverlay, 8f, 20f, 4f, 12f)
        part(if (back) skin.headOverlayBack else skin.headOverlay, 4f, 0f, 8f, 8f)

        return out
    }

    /**
     * The source rectangle for an arm front/overlay.
     *
     * Slim arm faces are the first 3 of the 4 columns of the classic arm box (the fourth
     * column belongs to the side face of the slim box), so a slim render crops the source
     * to 3/4 width instead of squeezing all 4 columns into 3.
     */
    private fun armSource(src: Rect, slim: Boolean): Rect {
        if (!slim || src.isEmpty) return src
        val croppedWidth = (src.width() * 3 / 4).coerceAtLeast(1)
        return Rect(src.left, src.top, src.left + croppedWidth, src.bottom)
    }

    /**
     * A neutral character silhouette shown while a preview/thumbnail is still rendering, so
     * rows do not flash empty (or show the previous skin) during fast scrolling.
     *
     * The returned bitmap is meant to be shared and reused; callers must not recycle it.
     */
    @JvmStatic
    fun placeholder(width: Int, height: Int): Bitmap {
        val outWidth = width.coerceAtLeast(1)
        val outHeight = height.coerceAtLeast(1)
        val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val unitX = outWidth / MODEL_WIDTH.toFloat()
        val unitY = outHeight / MODEL_HEIGHT.toFloat()

        fun block(x: Float, y: Float, w: Float, h: Float) {
            canvas.drawRect(
                (x * unitX).roundToInt().toFloat(),
                (y * unitY).roundToInt().toFloat(),
                ((x + w) * unitX).roundToInt().toFloat(),
                ((y + h) * unitY).roundToInt().toFloat(),
                placeholderPaint
            )
        }

        block(4f, 0f, 8f, 8f)    // head
        block(4f, 8f, 8f, 12f)   // torso
        block(0f, 8f, 4f, 12f)   // right arm
        block(12f, 8f, 4f, 12f)  // left arm
        block(4f, 20f, 4f, 12f)  // right leg
        block(8f, 20f, 4f, 12f)  // left leg
        return out
    }
}
