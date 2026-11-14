package com.treelaunch.zalith

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.treelaunch.zalith.feature.skin.LocalSkinServer
import com.treelaunch.zalith.utils.path.PathManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * End to end test of the local Yggdrasil server.
 *
 * The server is what makes a custom skin and a custom cape show up in game, so it is worth
 * checking against a real socket instead of trusting the code by reading it. The test starts
 * the server on the loopback interface, asks it for a profile exactly like authlib-injector
 * does, and decodes the texture property it answers with.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class LocalSkinServerTest {

    private val tempDir = File(System.getProperty("java.io.tmpdir"), "tl-skin-test-${System.nanoTime()}")

    /**
     * `PathManager` is filled in by the real application class on a device. On the JVM it has to
     * be provided, otherwise the logger (which the server uses) cannot open its file.
     */
    @Before
    fun providePathManager() {
        tempDir.mkdirs()
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        PathManager.DIR_NATIVE_LIB = ctx.applicationInfo.nativeLibraryDir ?: tempDir.absolutePath
        PathManager.DIR_FILE = ctx.filesDir
        PathManager.DIR_DATA = ctx.filesDir.parentFile!!.absolutePath
        PathManager.DIR_CACHE = ctx.cacheDir
        PathManager.DIR_LAUNCHER_LOG = File(tempDir, "log").absolutePath
        PathManager.DIR_GAME_HOME = tempDir.absolutePath
        PathManager.DIR_ACCOUNT_NEW = File(ctx.filesDir, "accounts").absolutePath
        PathManager.DIR_USER_SKIN = File(ctx.filesDir, "user_skin")
        PathManager.DIR_USER_SKIN_LIB = File(ctx.filesDir, "user_skin_lib")
        PathManager.DIR_RUNTIME_MOD = null
        PathManager.DIR_CUSTOM_MOUSE = File(tempDir, "mouse").absolutePath
        PathManager.DIR_BACKGROUND = File(tempDir, "background")
        PathManager.DIR_APP_CACHE = ctx.cacheDir
        PathManager.DIR_MULTIRT_HOME = File(tempDir, "runtimes").absolutePath
        PathManager.DIR_CACHE_STRING = File(ctx.cacheDir, "string_cache").absolutePath
        PathManager.DIR_ADDONS_INFO_CACHE = File(ctx.cacheDir, "addons").absolutePath
        PathManager.DIR_INSTALLED_RENDERER_PLUGIN = File(ctx.filesDir, "renderer_plugins")
        PathManager.FILE_SETTINGS = File(ctx.filesDir, "launcher_settings.json")
        PathManager.FILE_PROFILE_PATH = File(ctx.filesDir, "profile_path.json")
        PathManager.FILE_CTRLDEF_FILE = File(tempDir, "controlmap/default.json").absolutePath
        PathManager.FILE_VERSION_LIST = File(ctx.filesDir, "version_list.json").absolutePath
        PathManager.FILE_NEWBIE_GUIDE = File(ctx.filesDir, "newbie_guide.json")
    }

    @After
    fun tearDown() {
        LocalSkinServer.stop()
        tempDir.deleteRecursively()
    }

    private fun png(name: String, bytes: ByteArray = byteArrayOf(1, 2, 3, 4)): File {
        tempDir.mkdirs()
        return File(tempDir, name).apply { writeBytes(bytes) }
    }

    private fun get(url: String): Pair<Int, ByteArray> {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            requestMethod = "GET"
        }
        val code = connection.responseCode
        val body = if (code in 200..299) {
            connection.inputStream.use { it.readBytes() }
        } else {
            ByteArray(0)
        }
        connection.disconnect()
        return code to body
    }

    /** Decodes the base64 `textures` property of a profile, like the game does. */
    private fun texturesOf(profile: JsonObject): JsonObject {
        val property = profile.getAsJsonArray("properties")
            .first { it.asJsonObject.get("name").asString == "textures" }
            .asJsonObject
        val decoded = Base64.getDecoder().decode(property.get("value").asString)
        return JsonParser.parseString(String(decoded, Charsets.UTF_8))
            .asJsonObject.getAsJsonObject("textures")
    }

    @Test
    fun profileCarriesTheCape() {
        val skin = png("skin.png")
        val cape = png("cape.png", byteArrayOf(9, 9, 9))

        assertTrue(
            "the server did not start",
            LocalSkinServer.start(skin, "0123456789abcdef0123456789abcdef", "Tester", "classic", cape)
        )

        val (code, body) = get("${LocalSkinServer.baseUrl}/sessionserver/session/minecraft/profile/0123456789abcdef0123456789abcdef")
        assertEquals(200, code)

        val textures = texturesOf(JsonParser.parseString(String(body, Charsets.UTF_8)).asJsonObject)
        assertNotNull("the profile has no SKIN", textures.getAsJsonObject("SKIN"))
        val capeEntry = textures.getAsJsonObject("CAPE")
        assertNotNull("the profile has no CAPE", capeEntry)

        // The cape URL has to be downloadable, otherwise the game shows a missing texture.
        val (capeCode, capeBody) = get(capeEntry.get("url").asString)
        assertEquals(200, capeCode)
        assertTrue("the served cape is empty", capeBody.isNotEmpty())
        assertTrue("the served cape is not the imported one", capeBody.contentEquals(byteArrayOf(9, 9, 9)))
    }

    @Test
    fun profileWithoutCapeHasNoCapeEntry() {
        val skin = png("skin2.png")
        assertTrue(LocalSkinServer.start(skin, "aaaabbbbccccddddeeeeffff00001111", "NoCape", "classic", null))

        val (code, body) = get("${LocalSkinServer.baseUrl}/sessionserver/session/minecraft/profile/aaaabbbbccccddddeeeeffff00001111")
        assertEquals(200, code)

        val textures = texturesOf(JsonParser.parseString(String(body, Charsets.UTF_8)).asJsonObject)
        assertNotNull(textures.getAsJsonObject("SKIN"))
        assertNull("an account without a cape must not advertise one", textures.get("CAPE"))
    }

    @Test
    fun slimModelIsReportedToTheGame() {
        val skin = png("slim.png")
        assertTrue(LocalSkinServer.start(skin, "11112222333344445555666677778888", "Slim", "slim", null))

        val (_, body) = get("${LocalSkinServer.baseUrl}/sessionserver/session/minecraft/profile/11112222333344445555666677778888")
        val property = JsonParser.parseString(String(body, Charsets.UTF_8)).asJsonObject
            .getAsJsonArray("properties")
            .first { it.asJsonObject.get("name").asString == "textures" }
            .asJsonObject
        val decoded = String(Base64.getDecoder().decode(property.get("value").asString), Charsets.UTF_8)
        val skinObject = JsonParser.parseString(decoded).asJsonObject
            .getAsJsonObject("textures").getAsJsonObject("SKIN")
        assertEquals("slim", skinObject.getAsJsonObject("metadata").get("model").asString)
    }

    @Test
    fun unknownProfileDoesNotLeakTheLocalSkin() {
        val skin = png("skin3.png")
        assertTrue(LocalSkinServer.start(skin, "99998888777766665555444433332222", "Owner", "classic", null))

        // Another player's UUID must not receive the local skin.
        val (code, body) = get("${LocalSkinServer.baseUrl}/sessionserver/session/minecraft/profile/00000000000000000000000000000000")
        // Either proxied from Mojang (200) or "no content" (204), never the local skin.
        assertTrue("unexpected status $code", code == 200 || code == 204)
        if (code == 200) {
            val text = String(body, Charsets.UTF_8)
            assertTrue("the local skin leaked to another player", !text.contains("Owner"))
        }
    }
}
