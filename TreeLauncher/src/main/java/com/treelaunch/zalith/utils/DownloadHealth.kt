package com.treelaunch.zalith.utils

/**
 * A 4xx response means "this file is not on this host". It must not trip the circuit breaker or
 * the whole install stops after two missing assets. Timeouts, 408 and 429 are real host problems.
 */
object DownloadHealth {
    @JvmStatic
    fun isClientError(failure: Throwable?): Boolean {
        var cause = failure
        while (cause != null) {
            val message = cause.message
            if (message != null && message.contains("HTTP 4") &&
                !message.contains("HTTP 408") && !message.contains("HTTP 429")
            ) return true
            cause = cause.cause
        }
        return false
    }

    /** OkHttp throws this when a CDN closes the body before Content-Length is satisfied. */
    @JvmStatic
    fun isTruncated(failure: Throwable?): Boolean {
        var cause = failure
        while (cause != null) {
            val message = cause.message
            if (message != null && (message.contains("unexpected end of stream")
                    || message.contains("Incomplete download"))) return true
            cause = cause.cause
        }
        return false
    }
}
