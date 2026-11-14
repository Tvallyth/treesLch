package com.treelaunch.zalith

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Checks that this test setup can actually draw.
 *
 * Every pixel based test in this project is meaningless when the canvas is a stub that throws
 * the drawing away, so the capability itself is asserted once, here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CanvasCapabilityTest {

    @Test
    fun drawingAPixelWorks() {
        val target = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        canvas.drawColor(Color.RED)

        assertTrue("the canvas did not paint anything", target.getPixel(4, 4) != 0)
    }

    @Test
    fun drawingPartOfABitmapWorks() {
        val source = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.GREEN)

        val target = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        canvas.drawBitmap(
            source,
            android.graphics.Rect(0, 0, 8, 8),
            android.graphics.RectF(0f, 0f, 16f, 16f),
            Paint()
        )

        assertTrue("drawBitmap with a source rect did not paint", target.getPixel(8, 8) != 0)
    }
}
