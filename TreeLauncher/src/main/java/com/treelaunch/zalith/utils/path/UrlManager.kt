package com.treelaunch.zalith.utils.path

import com.treelaunch.zalith.BuildConfig
import com.treelaunch.zalith.InfoDistributor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UrlManager {
    companion object {
        private const val URL_USER_AGENT: String = "${InfoDistributor.LAUNCHER_NAME}/${BuildConfig.VERSION_NAME}"
        @JvmField
        val TIME_OUT = Pair(8000, TimeUnit.MILLISECONDS)
        /**
         * Read (idle) timeout for a single socket. Kept separate from the connect timeout: on slow
         * mobile data with many parallel downloads, a healthy connection can easily go 8s without
         * receiving a byte, which used to abort the whole install with "SocketTimeoutException".
         */
        @JvmField
        val READ_TIME_OUT = 30000
        // Test seam: a stalled socket cannot be reproduced in milliseconds with the production
        // 30s idle timeout. Tests can shorten it; production never writes it.
        private val readTimeoutMs = AtomicInteger(READ_TIME_OUT)

        @JvmStatic
        fun getReadTimeoutMs(): Int = readTimeoutMs.get()

        @JvmStatic
        fun setReadTimeoutMs(ms: Int) {
            readTimeoutMs.set(ms.coerceIn(1, 300_000))
        }

        const val URL_GITHUB_HOME: String = "https://api.github.com/repos/Tvallyth/treesLch/contents/"
        const val URL_MCMOD: String = "https://www.mcmod.cn/"
        const val URL_MINECRAFT: String = "https://www.minecraft.net/"
        const val URL_MINECRAFT_VERSION_REPOS: String = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        const val URL_SUPPORT: String = "https://github.com/Tvallyth/treesLch"
        const val URL_HOME: String = "https://github.com/Tvallyth/treesLch"
        const val URL_FCL_RENDERER_PLUGIN: String = "https://github.com/ShirosakiMio/FCLRendererPlugin/releases/tag/Renderer"
        const val URL_FCL_DRIVER_PLUGIN: String = "https://github.com/FCL-Team/FCLDriverPlugin/releases/tag/Turnip"

        @JvmStatic
        fun createConnection(url: URL): URLConnection {
            val connection = url.openConnection()
            connection.setRequestProperty("User-Agent", URL_USER_AGENT)
            connection.setConnectTimeout(TIME_OUT.first)
            connection.setReadTimeout(readTimeoutMs.get())

            return connection
        }

        @JvmStatic
        @Throws(IOException::class)
        fun createHttpConnection(url: URL): HttpURLConnection {
            return createConnection(url) as HttpURLConnection
        }

        @JvmStatic
        fun createRequestBuilder(url: String): Request.Builder {
            return createRequestBuilder(url, null)
        }

        @JvmStatic
        fun createRequestBuilder(url: String, body: RequestBody?): Request.Builder {
            val request = Request.Builder().url(url).header("User-Agent", URL_USER_AGENT)
            body?.let{ request.post(it) }
            return request
        }

        @JvmStatic
        fun createOkHttpClient(): OkHttpClient = createOkHttpClientBuilder().build()

        /**
         * 创建一个OkHttpClient，可自定义一些内容
         */
        @JvmStatic
        fun createOkHttpClientBuilder(action: (OkHttpClient.Builder) -> Unit = { }): OkHttpClient.Builder {
            // callTimeout bounds the WHOLE request (connect + body). 8s total failed skin downloads
            // and logins on slow mobile data, so connect/read are bounded separately and the whole
            // call gets a generous ceiling instead.
            return OkHttpClient.Builder()
                .connectTimeout(TIME_OUT.first.toLong(), TIME_OUT.second)
                .readTimeout(getReadTimeoutMs().toLong(), TimeUnit.MILLISECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .apply(action)
        }
    }
}