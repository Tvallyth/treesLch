package com.treelaunch.zalith

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.treelaunch.zalith.feature.skin.CapeLibrary
import com.treelaunch.zalith.feature.skin.SkinTexture
import com.treelaunch.zalith.ui.view.SkinPreviewView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RuntimeEnvironment

/**
 * Draws the real preview view and counts the pixels it produced.
 *
 * A cape that the launcher accepts at import time but never paints is invisible to the user and
 * impossible to notice in a screenshot, so the drawing itself is what gets asserted here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinPreviewViewTest {

    private fun bitmap(width: Int, height: Int, color: Int = Color.rgb(51, 102, 153)): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    /** Renders the view at a fixed size and returns how many pixels were painted. */
    private fun render(view: SkinPreviewView): Bitmap {
        val target = Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888)
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(200, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 200, 400)
        view.draw(Canvas(target))
        return target
    }

    private fun paintedPixels(bitmap: Bitmap): Int {
        var painted = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (bitmap.getPixel(x, y) != 0) painted++
            }
        }
        return painted
    }

    private fun newView(): SkinPreviewView =
        SkinPreviewView(RuntimeEnvironment.getApplication()).apply {
            animated = false
            showBack = true
        }

    @Test
    fun theBackOfTheBodyIsDrawnWithoutACape() {
        val view = newView()
        view.setSkin(bitmap(64, 64))
        assertTrue("the back of the character was not drawn", paintedPixels(render(view)) > 0)
    }

    /**
     * Paints each arm of a full layout skin in a different colour and checks that the picture
     * shows them on the correct side.
     *
     * The character faces the viewer, so its right arm is on the left of the picture. Reading
     * the left arm from the right arm texture (or the reverse) is invisible on a normal skin
     * because both arms look the same, and only shows up on an asymmetric one like this.
     */
    @Test
    fun theTwoArmsAreDrawnFromTheirOwnTexture() {
        val skin = bitmap(64, 64, Color.TRANSPARENT)
        val texture = SkinTexture(skin)

        // Right arm front (x = 44..48) is red, left arm front (x = 36..40) is green.
        paint(skin, texture.rightArmFront, Color.RED)
        paint(skin, texture.leftArmFront, Color.GREEN)

        val view = SkinPreviewView(RuntimeEnvironment.getApplication()).apply {
            animated = false
            showBack = false
            setSkin(skin)
        }
        val rendered = render(view)

        // The picture is 200x400 and the model is 16x32, so the scale is 12.5 and the character
        // starts at x = 0 and y = 0. The right arm covers x = 0..4, the left arm x = 12..16.
        val leftOfPicture = averageColor(rendered, 0.0f, 0.30f, 0.30f, 0.55f)
        val rightOfPicture = averageColor(rendered, 0.70f, 1.0f, 0.30f, 0.55f)

        assertTrue(
            "the character's right arm (red) should be drawn on the left of the picture, " +
                "but the left of the picture is $leftOfPicture",
            Color.red(leftOfPicture) > Color.green(leftOfPicture)
        )
        assertTrue(
            "the character's left arm (green) should be drawn on the right of the picture, " +
                "but the right of the picture is $rightOfPicture",
            Color.green(rightOfPicture) > Color.red(rightOfPicture)
        )
    }

    private fun paint(bitmap: Bitmap, rect: android.graphics.Rect, color: Int) {
        val canvas = Canvas(bitmap)
        canvas.drawRect(
            android.graphics.RectF(
                rect.left.toFloat(), rect.top.toFloat(),
                rect.right.toFloat(), rect.bottom.toFloat()
            ),
            android.graphics.Paint().apply { this.color = color }
        )
    }

    /** The average colour of a relative rectangle of [bitmap], ignoring transparent pixels. */
    private fun averageColor(bitmap: Bitmap, l: Float, r: Float, t: Float, b: Float): Int {
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0L
        for (x in (bitmap.width * l).toInt() until (bitmap.width * r).toInt()) {
            for (y in (bitmap.height * t).toInt() until (bitmap.height * b).toInt()) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) == 0) continue
                red += Color.red(pixel)
                green += Color.green(pixel)
                blue += Color.blue(pixel)
                count++
            }
        }
        if (count == 0L) return Color.TRANSPARENT
        return Color.rgb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
    }

    @Test
    fun aModernCapeIsDrawn() {
        val withoutCape = newView().apply { setSkin(bitmap(64, 64)) }
        val baseline = paintedPixels(render(withoutCape))

        val view = newView().apply {
            setSkin(bitmap(64, 64))
            setCape(bitmap(64, 32, Color.RED))
        }

        assertTrue(
            "a 64x32 cape was accepted at import but is not drawn",
            paintedPixels(render(view)) > baseline
        )
    }

    /**
     * The old 22x17 cape is accepted by [CapeLibrary.isSupportedCape], so it has to be drawn too.
     */
    @Test
    fun aLegacyCapeIsDrawn() {
        val legacy = bitmap(22, 17, Color.RED)
        assertTrue("a 22x17 cape should be a supported cape", CapeLibrary.isSupportedCape(legacy))

        val withoutCape = newView().apply { setSkin(bitmap(64, 64)) }
        val baseline = paintedPixels(render(withoutCape))

        val view = newView().apply {
            setSkin(bitmap(64, 64))
            setCape(legacy)
        }

        assertTrue(
            "a 22x17 cape is accepted at import but never drawn, so the user sees no cape",
            paintedPixels(render(view)) > baseline
        )
    }
}
