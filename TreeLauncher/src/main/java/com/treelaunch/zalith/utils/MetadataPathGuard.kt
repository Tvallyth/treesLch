package com.treelaunch.zalith.utils

import java.io.IOException

/**
 * Pure validation for names that come from version/asset metadata. Custom versions, modpacks and
 * cached JSON are untrusted: a name containing a path separator or `..` can escape the launcher's
 * own directories. Kept separate from the downloader so the rule can be unit-tested.
 */
object MetadataPathGuard {
    @JvmStatic
    fun requireSafeName(value: String?, what: String) {
        if (value.isNullOrEmpty() || value.contains('/') || value.contains('\\') || value.contains("..")) {
            throw IOException("Unsafe $what in version metadata: $value")
        }
    }

    @JvmStatic
    fun isSafeName(value: String?): Boolean = !value.isNullOrEmpty() &&
        !value.contains('/') && !value.contains('\\') && !value.contains("..")
}
