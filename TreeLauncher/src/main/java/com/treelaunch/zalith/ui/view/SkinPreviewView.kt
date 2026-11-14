package com.treelaunch.zalith.ui.view

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.treelaunch.zalith.feature.skin.SkinDecoder
import com.treelaunch.zalith.feature.skin.SkinTexture
import com.treelaunch.zalith.setting.AllSettings
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import java.io.File

/**
 * Shows a Minecraft skin as a flat character, plus the cape on its back.
 *
 * This is deliberately a 2D drawing and not a 3D model. A flat character is what the game
 * itself shows in the inventory, it is cheap to draw on any device, and it makes the skin and
 * the cape readable at a glance. The view flips between the front and the back so the cape can
 * actually be seen: the front shows the face and the body, the back shows the cape.
 *
 * Drawing is allocation free: the same [Paint] and [Rect] instances are reused for every frame,
 * so the idle animation does not create garbage.
 */
class SkinPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** Set to false for previews inside a list, to save battery. */
    var animated: Boolean = true
        set(value) {
            field = value
            if (value) {
                if (isAttachedToWindow) startAnimation()
            } else {
                stopAnimation()
            }
        }

    /** True to show the back of the character, where the cape is drawn. */
    var showBack: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var skin: SkinTexture? = null
    private var cape: Bitmap? = null

    private var animator: ValueAnimator? = null
    private var phase = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val destination = RectF()
    private val bounds = RectF()

    /** Shows the given skin texture, null clears it. */
    fun setSkin(bitmap: Bitmap?) {
        skin = bitmap?.let { SkinTexture(it) }
        invalidate()
    }

    /** Sets the cape texture drawn on the back, null removes it. */
    fun setCape(bitmap: Bitmap?) {
        cape = bitmap
        invalidate()
    }

    /** Loads a skin straight from a file, off the main thread. */
    fun loadSkin(file: File?) {
        setSkin(file?.let { SkinDecoder.decode(it) })
    }

    /** Loads a cape straight from a file. */
    fun loadCape(file: File?) {
        setCape(file?.let { SkinDecoder.decode(it) })
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animated) startAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    private fun startAnimation() {
        if (animator != null) return
        // A gentle bob is all this needs, and 20 fps is plenty for it. Running it at the display
        // refresh rate would wake the device up for no visible gain, on a screen the user only
        // looks at while picking a skin.
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val value = it.animatedValue as Float
                // Skip the frames that would not move the character by a whole pixel.
                if (abs(value - phase) < 0.01f) return@addUpdateListener
                phase = value
                invalidate()
            }
            start()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        val texture = skin ?: return
        if (width <= 0 || height <= 0) return

        // A slow breathing bob, kept tiny so the character stays readable.
        val wave = sin(phase * 2f * Math.PI.toFloat())
        val bob = wave * 0.6f

        bounds.set(0f, 0f, width.toFloat(), height.toFloat())

        val scale = min(
            bounds.width() / SkinTexture.MODEL_WIDTH,
            bounds.height() / SkinTexture.MODEL_HEIGHT
        )
        if (scale <= 0f) return

        val left = bounds.centerX() - (SkinTexture.MODEL_WIDTH * scale) / 2f
        val top = bounds.centerY() - (SkinTexture.MODEL_HEIGHT * scale) / 2f

        if (showBack) {
            drawBack(canvas, texture, left, top, scale, bob)
        } else {
            drawFront(canvas, texture, left, top, scale, bob)
        }
    }

    private fun drawFront(
        canvas: Canvas,
        texture: SkinTexture,
        left: Float, top: Float, scale: Float, bob: Float
    ) {
        val mirrored = texture.mirrorLeftSide

        // Legs. The character's right leg is on the left of the picture, as in the game.
        drawPart(canvas, texture, texture.rightLegFront, left, top, 4f, 20f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.leftLegFront, left, top, 8f, 20f + bob, 4f, 12f, scale, mirrored)

        // Arms.
        drawPart(canvas, texture, texture.rightArmFront, left, top, 0f, 8f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.leftArmFront, left, top, 12f, 8f + bob, 4f, 12f, scale, mirrored)

        // Body and head.
        drawPart(canvas, texture, texture.bodyFront, left, top, 4f, 8f + bob, 8f, 12f, scale)
        drawPart(canvas, texture, texture.headFront, left, top, 4f, 0f + bob, 8f, 8f, scale)

        // The second layer goes on top. It only exists on the full layout, where the
        // rectangles are real; on a compact skin they are empty and nothing is drawn.
        drawPart(canvas, texture, texture.rightLegOverlay, left, top, 4f, 20f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.leftLegOverlay, left, top, 8f, 20f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.rightArmOverlay, left, top, 0f, 8f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.leftArmOverlay, left, top, 12f, 8f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.bodyOverlay, left, top, 4f, 8f + bob, 8f, 12f, scale)
        drawPart(canvas, texture, texture.headOverlay, left, top, 4f, 0f + bob, 8f, 8f, scale)
    }

    private fun drawBack(
        canvas: Canvas,
        texture: SkinTexture,
        left: Float, top: Float, scale: Float, bob: Float
    ) {
        val mirrored = texture.mirrorLeftSide

        // The body is drawn from the back, so the cape has a shape to sit on.
        drawPart(canvas, texture, texture.rightLegBack, left, top, 4f, 20f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.leftLegBack, left, top, 8f, 20f + bob, 4f, 12f, scale, mirrored)
        drawPart(canvas, texture, texture.rightArmBack, left, top, 0f, 8f + bob, 4f, 12f, scale)
        drawPart(canvas, texture, texture.leftArmBack, left, top, 12f, 8f + bob, 4f, 12f, scale, mirrored)
        drawPart(canvas, texture, texture.bodyBack, left, top, 4f, 8f + bob, 8f, 12f, scale)
        drawPart(canvas, texture, texture.headBack, left, top, 4f, 0f + bob, 8f, 8f, scale)

        // The cape hangs from the shoulders down over the back.
        drawCape(canvas, left, top, scale, bob)
    }

    /**
     * Draws the cape over the back of the character.
     *
     * Two cape textures exist and both are accepted by [com.treelaunch.zalith.feature.skin.CapeLibrary]:
     *
     *  - the modern 64x32 one, where the cape is the 10x16 rectangle at (1, 1);
     *  - the old 22x17 one, where the cape is the 10x16 rectangle at (0, 0).
     *
     * Reading a legacy cape with the coordinates of a modern one would sample the wrong part of
     * the image, so the layout is picked from the size of the texture.
     */
    private fun drawCape(canvas: Canvas, left: Float, top: Float, scale: Float, bob: Float) {
        val bitmap = cape ?: return
        if (scale <= 0f) return

        val face = capeFace(bitmap) ?: return
        source.set(face[0], face[1], face[2], face[3])
        if (source.width() <= 0 || source.height() <= 0) return

        // The cape is wider than the body: it hangs from the shoulders to the knees.
        destination.set(
            left + 2.2f * scale,
            top + (8f + bob) * scale,
            left + 13.8f * scale,
            top + (24f + bob) * scale
        )
        canvas.drawBitmap(bitmap, source, destination, paint)
    }

    /**
     * The rectangle of the cape face inside [bitmap], or null when the texture is not a cape.
     *
     * @return `[left, top, right, bottom]` in texture pixels
     */
    private fun capeFace(bitmap: Bitmap): IntArray? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null

        // Modern cape: 64x32 and any multiple of it, the face starts one pixel in.
        if (width % 64 == 0 && height % 32 == 0 && width / 64 == height / 32) {
            val unitX = width / 64f
            val unitY = height / 32f
            return intArrayOf(
                (1 * unitX).toInt(),
                (1 * unitY).toInt(),
                (11 * unitX).toInt(),
                (17 * unitY).toInt()
            )
        }

        // Legacy cape: 22x17 and any multiple of it, the face starts at the top left corner.
        if (width % 22 == 0 && height % 17 == 0 && width / 22 == height / 17) {
            val unitX = width / 22f
            val unitY = height / 17f
            return intArrayOf(
                0,
                0,
                (10 * unitX).toInt(),
                (16 * unitY).toInt()
            )
        }

        return null
    }

    /**
     * Draws one rectangle of the skin texture.
     *
     * An empty rectangle means "this part does not exist in this texture", which is how a
     * compact skin asks for the second layer to be skipped, so it is not an error.
     *
     * @param mirror draw the part flipped horizontally, for the left side of a compact skin
     */
    private fun drawPart(
        canvas: Canvas,
        texture: SkinTexture,
        rect: Rect,
        left: Float, top: Float,
        x: Float, y: Float, w: Float, h: Float,
        scale: Float,
        mirror: Boolean = false
    ) {
        if (rect.width() <= 0 || rect.height() <= 0) return
        source.set(rect)
        destination.set(
            left + x * scale,
            top + y * scale,
            left + (x + w) * scale,
            top + (y + h) * scale
        )
        if (mirror) {
            canvas.save()
            canvas.scale(-1f, 1f, destination.centerX(), destination.centerY())
            canvas.drawBitmap(texture.bitmap, source, destination, paint)
            canvas.restore()
        } else {
            canvas.drawBitmap(texture.bitmap, source, destination, paint)
        }
    }
}
