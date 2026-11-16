package com.treelaunch.zalith.feature

import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.ui.subassembly.about.SponsorMeta
import com.treelaunch.zalith.utils.http.CallUtils
import com.treelaunch.zalith.utils.http.CallUtils.CallbackListener
import com.treelaunch.zalith.utils.path.UrlManager
import com.treelaunch.zalith.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Tools
import okhttp3.Call
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.Objects

class CheckSponsor {
    companion object {
        private var sponsorMeta: SponsorMeta? = null
        private var isChecking = false

        @JvmStatic
        fun getSponsorData(): SponsorMeta? {
            return sponsorMeta
        }

        @JvmStatic
        fun check(listener: CheckListener) {
            if (isChecking) {
                listener.onFailure()
                return
            }
            isChecking = true

            sponsorMeta?.let {
                listener.onSuccessful(sponsorMeta)
                isChecking = false
                return
            }

            CallUtils(object : CallbackListener {
                override fun onFailure(call: Call?) {
                    listener.onFailure()
                    isChecking = false
                }

                @Throws(IOException::class)
                override fun onResponse(call: Call?, response: Response?) {
                    // The guard must be released on every exit path, including a listener that
                    // throws or an early return. A stuck guard silently disables sponsor loading.
                    try {
                        if (response == null) {
                            Logging.e("CheckSponsor", "Sponsor request returned no response")
                            listener.onFailure()
                        } else if (!response.isSuccessful) {
                            Logging.e("CheckSponsor", "Unexpected code ${response.code}")
                            listener.onFailure()
                        } else {
                            runCatching {
                                val responseBody = response.body?.string()
                                    ?: throw IOException("Sponsor response has no body")

                                val originJson = JSONObject(responseBody)
                                val rawBase64 = originJson.getString("content")
                                //base64解码，因为这里读取的是一个经过Base64加密后的文本
                                val rawJson = StringUtils.decodeBase64(rawBase64)

                                // Gson can leave `sponsors` null (Java field, missing/invalid JSON),
                                // so treat an absent/empty list as a normal "no data" result and
                                // avoid a non-local return that would skip the guard reset.
                                val parsed = Tools.GLOBAL_GSON
                                    .fromJson(rawJson, SponsorMeta::class.java)
                                    .takeIf { it?.sponsors?.isNotEmpty() == true }
                                if (parsed == null) {
                                    listener.onFailure()
                                } else {
                                    sponsorMeta = parsed
                                    listener.onSuccessful(parsed)
                                }
                            }.getOrElse { e ->
                                Logging.e("Load Sponsor Data", "Failed to resolve sponsor list.", e)
                                listener.onFailure()
                            }
                        }
                    } finally {
                        isChecking = false
                    }
                }
            }, "${UrlManager.URL_GITHUB_HOME}launcher_sponsor.json", null).enqueue()
        }
    }

    interface CheckListener {
        fun onFailure()

        fun onSuccessful(data: SponsorMeta?)
    }
}
