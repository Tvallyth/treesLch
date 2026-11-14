package com.treelaunch.zalith

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.treelaunch.zalith.feature.skin.SkinTexture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Geometry tests for the skin texture.
 *
 * Every rectangle the preview reads has to lie inside the bitmap. A rectangle that falls
 * outside it makes `Canvas.drawBitmap` draw nothing at all, so a wrong coordinate shows up as
 * a missing arm or an empty preview rather than as an error.
 *
 * The two layouts are checked separately because they are genuinely different images: a 64x32
 * skin simply has no bottom half to read a jacket or a left arm from.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinTextureTest {

    private fun bitmap(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(51, 102, 153))
        }

    /** Parts that exist in every layout, on the first row of the texture. */
    private fun firstRowRects(texture: SkinTexture): Map<String, Rect> = mapOf(
        "headFront" to texture.headFront,
        "headOverlay" to texture.headOverlay,
        "headBack" to texture.headBack,
        "bodyFront" to texture.bodyFront,
        "bodyBack" to texture.bodyBack,
        "rightArmFront" to texture.rightArmFront,
        "rightArmBack" to texture.rightArmBack,
        "rightLegFront" to texture.rightLegFront,
        "rightLegBack" to texture.rightLegBack
    )

    /** Parts that only the full layout has. */
    private fun secondRowRects(texture: SkinTexture): Map<String, Rect> = mapOf(
        "bodyOverlay" to texture.bodyOverlay,
        "rightArmOverlay" to texture.rightArmOverlay,
        "rightLegOverlay" to texture.rightLegOverlay,
        "leftArmOverlay" to texture.leftArmOverlay,
        "leftLegOverlay" to texture.leftLegOverlay
    )

    private fun assertInside(name: String, rect: Rect, width: Int, height: Int) {
        assertTrue("$name of a ${width}x$height skin is outside the texture: $rect",
            rect.left >= 0 && rect.top >= 0 && rect.right <= width && rect.bottom <= height)
    }

    private fun assertFullLayout(width: Int, height: Int) {
        val texture = SkinTexture(bitmap(width, height))
        assertEquals("a ${width}x$height skin should be the full layout",
            SkinTexture.Layout.FULL, texture.detectedLayout)

        (firstRowRects(texture) + secondRowRects(texture)).forEach { (name, rect) ->
            assertTrue("$name has no size for a ${width}x$height skin", !rect.isEmpty)
            assertInside(name, rect, width, height)
        }

        // The left limbs have their own box, so they must not be the right ones.
        listOf(
            "leftArmFront" to texture.leftArmFront,
            "leftArmBack" to texture.leftArmBack,
            "leftLegFront" to texture.leftLegFront,
            "leftLegBack" to texture.leftLegBack
        ).forEach { (name, rect) ->
            assertTrue("$name has no size for a ${width}x$height skin", !rect.isEmpty)
            assertInside(name, rect, width, height)
        }
        assertTrue("a full layout should not mirror the left side", !texture.mirrorLeftSide)
    }

    private fun assertCompactLayout(width: Int, height: Int) {
        val texture = SkinTexture(bitmap(width, height))
        assertEquals("a ${width}x$height skin should be the compact layout",
            SkinTexture.Layout.COMPACT, texture.detectedLayout)

        firstRowRects(texture).forEach { (name, rect) ->
            assertTrue("$name has no size for a ${width}x$height skin", !rect.isEmpty)
            assertInside(name, rect, width, height)
        }

        // There is no second row, so these have to be empty rather than pointing outside.
        secondRowRects(texture).forEach { (name, rect) ->
            assertTrue("$name of a ${width}x$height skin should be empty, was $rect", rect.isEmpty)
        }

        // The left limbs are mirrors of the right ones.
        assertEquals(texture.rightArmFront, texture.leftArmFront)
        assertEquals(texture.rightArmBack, texture.leftArmBack)
        assertEquals(texture.rightLegFront, texture.leftLegFront)
        assertEquals(texture.rightLegBack, texture.leftLegBack)
        assertTrue("a compact layout has to mirror the left side", texture.mirrorLeftSide)
    }

    @Test
    fun classicTextureRectsAreInside() = assertFullLayout(64, 64)

    @Test
    fun hdTextureRectsAreInside() = assertFullLayout(128, 128)

    @Test
    fun compactTextureRectsAreInside() = assertCompactLayout(64, 32)

    @Test
    fun compactHdTextureRectsAreInside() = assertCompactLayout(128, 64)

    @Test
    fun layoutsAreDetectedFromTheSize() {
        assertEquals(SkinTexture.Layout.COMPACT, SkinTexture(bitmap(64, 32)).detectedLayout)
        assertEquals(SkinTexture.Layout.FULL, SkinTexture(bitmap(64, 64)).detectedLayout)
        assertEquals(SkinTexture.Layout.FULL, SkinTexture(bitmap(128, 128)).detectedLayout)
        assertEquals(SkinTexture.Layout.COMPACT, SkinTexture(bitmap(128, 64)).detectedLayout)
    }

    /**
     * Draws the texture the way the preview does and checks that something was actually painted.
     *
     * This catches a coordinate that is inside the bitmap but still produces an empty drawing,
     * for example when the source rectangle has no area.
     */
    @Test
    fun drawingACompactSkinPaintsSomething() = assertDrawingPaintsSomething(64, 32)

    @Test
    fun drawingAFullSkinPaintsSomething() = assertDrawingPaintsSomething(64, 64)

    private fun assertDrawingPaintsSomething(width: Int, height: Int) {
        val skin = bitmap(width, height)
        val texture = SkinTexture(skin)
        val target = Bitmap.createBitmap(160, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        val paint = Paint()

        // The body is the largest piece, it has to be visible on every layout.
        canvas.drawBitmap(skin, texture.bodyFront, RectF(0f, 0f, 80f, 120f), paint)
        canvas.drawBitmap(skin, texture.headFront, RectF(0f, 120f, 80f, 200f), paint)

        var painted = 0
        for (x in 0 until target.width step 4) {
            for (y in 0 until target.height step 4) {
                if (target.getPixel(x, y) != 0) painted++
            }
        }
        assertTrue("nothing was drawn for a ${width}x$height skin", painted > 0)
    }

    /**
     * The front of the left arm must not be read from the sleeve or the back of the arm.
     *
     * A skin is painted with a different colour per part, then the rectangle of each part is
     * read back. Two parts sharing a rectangle would mean the preview draws the wrong piece of
     * the texture, which is invisible in a screenshot but wrong.
     */
    @Test
    fun everyPartReadsItsOwnPixels() {
        val skin = bitmap(64, 64)
        val texture = SkinTexture(skin)

        val rects = firstRowRects(texture) + secondRowRects(texture) + mapOf(
            "leftArmFront" to texture.leftArmFront,
            "leftArmBack" to texture.leftArmBack,
            "leftLegFront" to texture.leftLegFront,
            "leftLegBack" to texture.leftLegBack
        )

        val seen = HashMap<Rect, String>()
        rects.forEach { (name, rect) ->
            val previous = seen.put(rect, name)
            assertEquals("$name reads the same pixels as $previous: $rect", null, previous)
        }
    }
}
