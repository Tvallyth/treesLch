package com.treelaunch.zalith

import android.app.Application
import android.graphics.Bitmap
import com.treelaunch.zalith.feature.skin.CapeLibrary
import com.treelaunch.zalith.feature.skin.SkinTexture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests for the texture geometry used by the Skin Manager.
 *
 * Everything here runs on plain [Bitmap] objects, so it exercises the same code the screen
 * uses without needing a device or a file on disk. The plain [Application] is used on purpose:
 * the real application class initialises [com.treelaunch.zalith.utils.path.PathManager], which
 * needs a native library directory that does not exist on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CapeLibraryTest {

    private fun bitmap(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    @Test
    fun modernCapeIsAccepted() {
        assertTrue(CapeLibrary.isSupportedCape(bitmap(64, 32)))
        // HD capes are integer multiples of the vanilla size.
        assertTrue(CapeLibrary.isSupportedCape(bitmap(128, 64)))
        assertTrue(CapeLibrary.isSupportedCape(bitmap(640, 320)))
    }

    @Test
    fun legacyCapeIsAccepted() {
        assertTrue(CapeLibrary.isSupportedCape(bitmap(22, 17)))
    }

    @Test
    fun skinIsNotACape() {
        // A skin is 64x64, which is not a valid cape shape. Importing a skin as a cape has to
        // be rejected, otherwise the game draws garbage on the back of the player.
        assertFalse(CapeLibrary.isSupportedCape(bitmap(64, 64)))
    }

    @Test
    fun wrongAspectRatioIsRejected() {
        assertFalse(CapeLibrary.isSupportedCape(bitmap(64, 16)))
        assertFalse(CapeLibrary.isSupportedCape(bitmap(100, 50)))
    }

    @Test
    fun skinTextureExposesBackFacingRects() {
        val texture = SkinTexture(bitmap(64, 64))
        // The preview draws the cape over these rectangles, so they have to be real.
        listOf(
            texture.headBack,
            texture.bodyBack,
            texture.rightArmBack,
            texture.rightLegBack
        ).forEach { rect ->
            assertTrue("back rect has no size", rect.width() > 0 && rect.height() > 0)
        }
    }

    @Test
    fun skinTextureDetectsSlimModel() {
        // A 64x64 skin whose outer arm columns are transparent is a slim (Alex) skin.
        val classic = bitmap(64, 64).apply { eraseColor(0xFF336699.toInt()) }
        assertEquals(SkinTexture.MODEL_CLASSIC, SkinTexture(classic).detectedModel())

        val slim = bitmap(64, 64).apply { eraseColor(0xFF336699.toInt()) }
        // Column 47 is the outermost column of the right arm (front at x = 44..48).
        for (y in 20 until 32) slim.setPixel(47, y, 0)
        // The left arm has its own box on the bottom row, front at x = 36..40.
        for (y in 52 until 64) slim.setPixel(39, y, 0)
        assertEquals(SkinTexture.MODEL_SLIM, SkinTexture(slim).detectedModel())
    }

    @Test
    fun emptyBitmapIsRejected() {
        // Bitmap.createBitmap refuses zero, so this is the smallest possible degenerate cape.
        // The guard exists so a corrupt file cannot be stored as a cape.
        assertFalse(CapeLibrary.isSupportedCape(bitmap(1, 1)))
        assertFalse(CapeLibrary.isSupportedCape(bitmap(2, 1)))
    }
}
