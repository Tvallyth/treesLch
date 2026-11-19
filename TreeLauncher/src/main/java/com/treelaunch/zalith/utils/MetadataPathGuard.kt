package com.treelaunch.zalith.utils

import java.io.File
import java.io.IOException

/**
 * Validation for names that come from version/asset metadata or user input.
 *
 * Two different kinds of name exist:
 *  - a simple name (control layout file names) must not contain any separator;
 *  - an asset index entry is a RELATIVE PATH inside the assets directory, so `icons/a.png` is
 *    perfectly valid. It must still be rejected when absolute or escaping through `..`.
 */
object MetadataPathGuard {
    @JvmStatic
    fun requireSafeName(value: String?, what: String) {
        if (value.isNullOrEmpty() || value.contains('/') || value.contains('\\')
            || value == ".." || value == "." || value.contains('\u0000')
        ) {
            throw IOException("Unsafe $what: $value")
        }
    }

    @JvmStatic
    fun isSafeName(value: String?): Boolean = !value.isNullOrEmpty() &&
        !value.contains('/') && !value.contains('\\') && value != ".." && value != "."

    @JvmStatic
    fun requireRelativePath(value: String?, what: String) {
        if (value.isNullOrEmpty() || value.contains('\u0000') ||
            value.startsWith('/') || value.startsWith('\\')
        ) throw IOException("Unsafe $what: $value")
        for (part in value.split('/', '\\')) {
            if (part == ".." || part == ".") throw IOException("Unsafe $what: $value")
        }
    }

    @JvmStatic
    fun isSafeRelativePath(value: String?): Boolean = try {
        requireRelativePath(value, "path")
        true
    } catch (_: IOException) {
        false
    }

    /** Resolves a metadata path and proves it stays inside [baseDir]. */
    @JvmStatic
    fun resolveUnder(baseDir: File, relative: String, what: String): File {
        requireRelativePath(relative, what)
        val base = baseDir.canonicalFile
        val file = File(base, relative).canonicalFile
        if (file != base && !file.path.startsWith(base.path + File.separator)) {
            throw IOException("Unsafe $what: $relative")
        }
        return file
    }
}
