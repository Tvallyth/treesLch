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
        // Legs.
        drawPart(canvas, texture.rightLegFront, left, top, 4f, 20f + bob, 4f, 12f, scale)
        drawPart(canvas, texture.rightLegFront, left, top, 8f, 20f + bob, 4f, 12f, scale, mirror = texture.mirrorLeftSide)

        // Arms.
        drawPart(canvas, texture.rightArmFront, left, top, 0f, 8f + bob, 4f, 12f, scale)
        drawPart(canvas, texture.rightArmFront, left, top, 12f, 8f + bob, 4f, 12f, scale, mirror = true)

        // Body and head.
        drawPart(canvas, texture.bodyFront, left, top, 4f, 8f + bob, 8f, 12f, scale)
        drawPart(canvas, texture.headFront, left, top, 4f, 0f + bob, 8f, 8f, scale)

        // The overlay (hat layer) goes on top, if the skin has one.
        drawPart(canvas, texture.headOverlay, left, top, 4f, 0f + bob, 8f, 8f, scale)
        drawPart(canvas, texture.bodyOverlay, left, top, 4f, 8f + bob, 8f, 12f, scale)
    }

    private fun drawBack(
        canvas: Canvas,
        texture: SkinTexture,
        left: Float, top: Float, scale: Float, bob: Float
    ) {
        // The body is drawn from the back, so the cape has a shape to sit on.
        drawPart(canvas, texture.rightLegBack, left, top, 4f, 20f + bob, 4f, 12f, scale)
        drawPart(canvas, texture.rightLegBack, left, top, 8f, 20f + bob, 4f, 12f, scale, mirror = texture.mirrorLeftSide)
        drawPart(canvas, texture.rightArmBack, left, top, 0f, 8f + bob, 4f, 12f, scale)
        drawPart(canvas, texture.rightArmBack, left, top, 12f, 8f + bob, 4f, 12f, scale, mirror = true)
        drawPart(canvas, texture.bodyBack, left, top, 4f, 8f + bob, 8f, 12f, scale)
        drawPart(canvas, texture.headBack, left, top, 4f, 0f + bob, 8f, 8f, scale)

        // The cape hangs from the shoulders down over the back.
        drawCape(canvas, left, top, scale, bob)
    }

    /**
     * Draws the cape over the back of the character.
     *
     * A cape texture is 64x32 (or a multiple). The front facing part is the 10x16 rectangle at
     * the top left, which is the piece the game shows from behind.
     */
    private fun drawCape(canvas: Canvas, left: Float, top: Float, scale: Float, bob: Float) {
        val bitmap = cape ?: return
        if (bitmap.width < 64 || bitmap.height < 32) return

        val unitX = bitmap.width / 64f
        val unitY = bitmap.height / 32f

        source.set(
            (1 * unitX).toInt(),
            (1 * unitY).toInt(),
            (11 * unitX).toInt(),
            (17 * unitY).toInt()
        )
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
     * Draws one rectangle of the skin texture.
     *
     * @param mirror draw the part flipped horizontally, for the left side of the body
     */
    private fun drawPart(
        canvas: Canvas,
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
            canvas.drawBitmap(skin!!.bitmap, source, destination, paint)
            canvas.restore()
        } else {
            canvas.drawBitmap(skin!!.bitmap, source, destination, paint)
        }
    }
}
