package com.treelaunch.zalith.utils.skin

import com.google.gson.JsonObject
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.utils.path.UrlManager
import com.treelaunch.zalith.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.DownloadUtils
import okhttp3.Request
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.FileOutputStream

class SkinFileDownloader {
    private val mClient = UrlManager.createOkHttpClient()

    /**
     * Downloads the skin of an account from a Yggdrasil session server.
     *
     * A profile without a skin (a freshly created account, or one that only has a cape) has no
     * `textures.SKIN` entry. In that case this method returns without touching the cached skin
     * file, so a previously working skin is never wiped just because the server reported "no skin".
     */
    @Throws(Exception::class)
    fun yggdrasil(url: String, skinFile: File, uuid: String) {
        val profileJson = DownloadUtils.downloadString("${url.removeSuffix("/")}/session/minecraft/profile/$uuid")
        val skinUrl = extractSkinUrl(profileJson) ?: run {
            Logging.i("SkinLoader", "The profile has no skin, keeping the existing one")
            return
        }
        // Only remove the previously cached skin once we know there is something to download.
        if (skinFile.exists()) FileUtils.deleteQuietly(skinFile)
        downloadSkin(skinUrl, skinFile)
    }

    /**
     * Reads the skin URL out of a Yggdrasil profile JSON.
     *
     * Every step is null-safe: a missing `properties` array, an empty list, a cape-only profile
     * or a malformed texture value all yield `null` instead of throwing.
     *
     * @return the skin URL, or null when the profile does not carry one
     */
    fun extractSkinUrl(profileJson: String?): String? {
        if (profileJson.isNullOrBlank()) return null
        val profile = runCatching {
            Tools.GLOBAL_GSON.fromJson(profileJson, JsonObject::class.java)
        }.getOrNull() ?: return null

        val properties = profile.getAsJsonArray("properties") ?: return null
        for (element in properties) {
            if (!element.isJsonObject) continue
            val obj = element.asJsonObject
            val name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString
            if (name != "textures") continue

            val value = obj.get("value")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            val decoded = runCatching {
                Tools.GLOBAL_GSON.fromJson(StringUtils.decodeBase64(value), JsonObject::class.java)
            }.getOrNull() ?: continue

            val skin = decoded.getAsJsonObject("textures")?.getAsJsonObject("SKIN") ?: continue
            return skin.get("url")?.takeIf { it.isJsonPrimitive }?.asString
        }
        return null
    }

    private fun downloadSkin(url: String, skinFile: File) {
        skinFile.parentFile?.apply {
            if (!exists()) mkdirs()
        }

        val request = Request.Builder()
            .url(url)
            .build()

        mClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException("Unexpected code $response")
            }

            try {
                response.body?.byteStream()?.use { inputStream ->
                    FileOutputStream(skinFile).use { outputStream ->
                        val buffer = ByteArray(4096)
                        var bytesRead: Int
                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                            outputStream.write(buffer, 0, bytesRead)
                        }
                    }
                }
            } catch (e: Exception) {
                Logging.e("SkinFileDownloader", "Failed to download skin file", e)
            }
        }
    }
}
