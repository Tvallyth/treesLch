package com.treelaunch.zalith

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import com.treelaunch.zalith.feature.skin.SkinLibrary
import com.treelaunch.zalith.feature.skin.SkinTexture
import com.treelaunch.zalith.utils.path.PathManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Tests how a skin is stored when it is imported.
 *
 * The model is not cosmetic: a slim skin handed to the game as a classic one has its arms drawn
 * from the wrong part of the texture, so the player sees a broken model in game. The model is
 * therefore detected from the texture at import time instead of being assumed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinImportTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun providePathManager() {
        PathManager.DIR_USER_SKIN_LIB = folder.newFolder("skin_lib")
        PathManager.DIR_USER_SKIN = folder.newFolder("user_skin")
        PathManager.DIR_LAUNCHER_LOG = folder.newFolder("logs").absolutePath
    }

    private fun skinFile(name: String, slim: Boolean): File {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(51, 102, 153))
        if (slim) {
            // A slim skin leaves the outermost column of every arm face empty.
            for (y in 20 until 32) {
                bitmap.setPixel(47, y, 0)
                bitmap.setPixel(39, y + 32, 0)
            }
        }
        val file = folder.newFile(name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    @Test
    fun aSlimSkinIsStoredAsSlim() {
        val entry = SkinLibrary.importSkin(skinFile("slim.png", true), "Slim")
        assertNotNull("the skin was not imported", entry)
        assertEquals(
            "a slim skin was stored as classic, so the game will draw its arms wrong",
            SkinTexture.MODEL_SLIM,
            SkinLibrary.modelOf(entry!!)
        )
    }

    @Test
    fun aClassicSkinIsStoredAsClassic() {
        val entry = SkinLibrary.importSkin(skinFile("classic.png", false), "Classic")
        assertNotNull(entry)
        assertEquals(SkinTexture.MODEL_CLASSIC, SkinLibrary.modelOf(entry!!))
    }

    /** An explicit model always wins, the user is allowed to override the detection. */
    @Test
    fun anExplicitModelIsKept() {
        val entry = SkinLibrary.importSkin(skinFile("forced.png", false), "Forced", SkinTexture.MODEL_SLIM)
        assertNotNull(entry)
        assertEquals(SkinTexture.MODEL_SLIM, SkinLibrary.modelOf(entry!!))
    }
}
