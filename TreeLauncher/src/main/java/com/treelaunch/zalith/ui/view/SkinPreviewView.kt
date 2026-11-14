package com.treelaunch.zalith.ui.view

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.treelaunch.zalith.feature.skin.SkinDecoder
import com.treelaunch.zalith.feature.skin.SkinModelRenderer
import com.treelaunch.zalith.feature.skin.SkinTexture
import com.treelaunch.zalith.setting.AllSettings
import java.io.File

/**
 * Shows the 2D model of a Minecraft skin.
 *
 * The model is drawn with a gentle idle animation so the screen does not look static. The
 * animation is started and stopped together with the visibility of the view, so a list of
 * skins does not keep the device busy.
 */
class SkinPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /**
     * Set to false for previews that are part of a list, to save battery.
     *
     * Changing it stops or starts the animation right away.
     */
    var animated: Boolean = true
        set(value) {
            field = value
            if (value) {
                if (isAttachedToWindow) startAnimation()
            } else {
                stopAnimation()
            }
        }

    private var renderer: SkinModelRenderer? = null
    private var animator: ValueAnimator? = null
    private var phase = 0f

    private val bounds = RectF()

    /**
     * Shows the given skin.
     *
     * @param bitmap the skin texture, null clears the preview
     */
    fun setSkin(bitmap: Bitmap?) {
        renderer = bitmap?.let { buildRenderer(it) }
        invalidate()
    }

    /**
     * Shows the skin stored in the given file.
     */
    fun setSkinFile(file: File?) {
        setSkin(file?.let { SkinDecoder.decode(it) })
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = renderer ?: return
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
        current.draw(canvas, bounds, phase)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startAnimation() else stopAnimation()
    }

    private fun buildRenderer(bitmap: Bitmap): SkinModelRenderer? {
        return try {
            // HD skins are scaled down to keep the memory usage low, the layout of a skin
            // is always the same, only the resolution changes.
            val texture: Bitmap
            if (bitmap.width > 128) {
                val targetHeight = (64f * bitmap.height / bitmap.width).toInt().coerceAtLeast(32)
                texture = Bitmap.createScaledBitmap(bitmap, 64, targetHeight, true)
            } else {
                texture = bitmap
            }
            SkinModelRenderer(SkinTexture(texture))
        } catch (e: Exception) {
            null
        }
    }

    private fun startAnimation() {
        if (animator != null) return
        if (!animated) return
        if (!AllSettings.animation.getValue()) return

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                postInvalidateOnAnimation()
            }
            start()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }
}
