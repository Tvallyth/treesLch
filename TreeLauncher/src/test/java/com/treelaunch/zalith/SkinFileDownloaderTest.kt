package com.treelaunch.zalith

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.treelaunch.zalith.utils.skin.SkinFileDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

/**
 * The skin downloader has to cope with whatever the session server returns. A fresh account, a
 * cape-only account or a transient/garbled response must not crash the launcher, and it must not
 * wipe a previously cached skin. These tests pin the parsing so a missing "SKIN" texture or a
 * malformed profile returns null instead of throwing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SkinFileDownloaderTest {

    private val downloader = SkinFileDownloader()
    private val gson = Gson()

    private fun profileWithSkin(skinUrl: String): String {
        val textures = mapOf(
            "SKIN" to mapOf("url" to skinUrl)
        )
        val value = gson.toJson(mapOf("textures" to textures))
        val encoded = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
        val profile = mapOf(
            "properties" to listOf(mapOf("name" to "textures", "value" to encoded))
        )
        return gson.toJson(profile)
    }

    @Test
    fun findsSkinUrlFromValidProfile() {
        val profile = profileWithSkin("https://textures.example/skin.png")
        assertEquals("https://textures.example/skin.png", downloader.extractSkinUrl(profile))
    }

    @Test
    fun capeOnlyProfileHasNoSkin() {
        // A profile carrying only a CAPE texture must not yield a skin URL.
        val textures = mapOf("CAPE" to mapOf("url" to "https://textures.example/cape.png"))
        val value = Base64.getEncoder().encodeToString(
            gson.toJson(mapOf("textures" to textures)).toByteArray(Charsets.UTF_8)
        )
        val profile = gson.toJson(
            mapOf("properties" to listOf(mapOf("name" to "textures", "value" to value)))
        )
        assertNull(downloader.extractSkinUrl(profile))
    }

    @Test
    fun emptyPropertiesYieldsNoSkin() {
        val profile = gson.toJson(mapOf("properties" to emptyList<Any>()))
        assertNull(downloader.extractSkinUrl(profile))
    }

    @Test
    fun missingPropertiesYieldsNoSkin() {
        assertNull(downloader.extractSkinUrl(gson.toJson(mapOf("id" to "abc"))))
    }

    @Test
    fun blankJsonYieldsNoSkin() {
        assertNull(downloader.extractSkinUrl(""))
        assertNull(downloader.extractSkinUrl(null))
    }

    @Test
    fun malformedJsonYieldsNoSkin() {
        assertNull(downloader.extractSkinUrl("{not valid json"))
    }
}
