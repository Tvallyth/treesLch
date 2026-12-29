package com.treelaunch.zalith

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import com.treelaunch.zalith.feature.skin.Skin3DRenderer
import com.treelaunch.zalith.feature.skin.SkinPreview
import com.treelaunch.zalith.feature.skin.SkinTexture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinPreviewTest {

    private fun skin(): Bitmap =
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            // Body + head faces red; overlays stay transparent.
            for (y in 8 until 20) for (x in 20 until 28) setPixel(x, y, Color.RED)
            for (y in 0 until 8) for (x in 8 until 16) setPixel(x, y, Color.RED)
            for (y in 20 until 32) for (x in 44 until 48) setPixel(x, y, Color.RED)
            // Right-arm front face (44,20)-(48,32): paint columns distinct colors.
            for (y in 20 until 32) {
                setPixel(44, y, Color.GREEN)
                setPixel(47, y, Color.BLUE)
            }
        }

    @Test
    fun `preview is sharp - no blended pixels at arm edge`() {
        val out = SkinPreview.render(skin(), 192, 384, SkinTexture.MODEL_CLASSIC)
        // Arm occupies x 0..48 (4 units * 12px). Interior must be pure source colors.
        val colors = (0 until 48).map { out.getPixel(it, 150) }.toSet()
        assertTrue("expected pure green column, got $colors", Color.GREEN in colors)
        assertTrue("expected pure blue column, got $colors", Color.BLUE in colors)
    }

    @Test
    fun `slim arm is narrower than classic arm`() {
        val classic = SkinPreview.render(skin(), 192, 384, SkinTexture.MODEL_CLASSIC)
        val slim = SkinPreview.render(skin(), 192, 384, SkinTexture.MODEL_SLIM)
        fun paintedWidth(b: Bitmap): Int =
            (0 until 60).count { Color.alpha(b.getPixel(it, 150)) > 0 }
        assertTrue(
            "slim ${paintedWidth(slim)} should be < classic ${paintedWidth(classic)}",
            paintedWidth(slim) < paintedWidth(classic)
        )
    }

    @Test
    fun `3d render paints character and rotates`() {
        fun painted(b: Bitmap): Int {
            var n = 0
            for (y in 0 until b.height step 4) for (x in 0 until b.width step 4)
                if (Color.alpha(b.getPixel(x, y)) > 0) n++
            return n
        }
        val front = Skin3DRenderer.render(skin(), 320, 560, SkinTexture.MODEL_CLASSIC, 0f, 0.08f)
        val turned = Skin3DRenderer.render(skin(), 320, 560, SkinTexture.MODEL_CLASSIC, 1.2f, 0.08f)
        val back = Skin3DRenderer.render(skin(), 320, 560, SkinTexture.MODEL_SLIM, 3.14f, 0.08f)
        assertTrue("front painted ${painted(front)}", painted(front) > 200)
        assertTrue("turned painted ${painted(turned)}", painted(turned) > 100)
        assertTrue("back painted ${painted(back)}", painted(back) > 100)
        // Rotation must actually change the image.
        var diff = 0
        for (y in 0 until 560 step 4) for (x in 0 until 320 step 4)
            if (front.getPixel(x, y) != turned.getPixel(x, y)) diff++
        assertTrue("rotation changed only $diff sampled pixels", diff > 50)
    }

    @Test
    fun `placeholder has requested size`() {
        val p = SkinPreview.placeholder(96, 192)
        assertEquals(96, p.width)
        assertEquals(192, p.height)
    }
}
