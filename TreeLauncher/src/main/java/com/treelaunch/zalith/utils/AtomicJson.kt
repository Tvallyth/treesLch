package com.treelaunch.zalith.utils

import com.treelaunch.zalith.feature.log.Logging
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Atomic JSON persistence for the small index/settings files the launcher owns.
 *
 * The old pattern was `FileOutputStream(file)` (truncate in place). A crash or power loss during
 * the write left truncated JSON, and every reader answered that with an empty collection which
 * was then written straight back over the file — permanent silent data loss.
 */
object AtomicJson {
    private const val TAG = "AtomicJson"

    /** Writes via a sibling temp file and an atomic rename where the filesystem supports it. */
    @JvmStatic
    fun write(file: File, content: String): Boolean {
        var temp: File? = null
        return try {
            file.parentFile?.mkdirs()
            temp = File(file.parentFile, "${file.name}.tmp")
            temp!!.writeText(content, Charsets.UTF_8)
            try {
                Files.move(
                    temp!!.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
                )
            } catch (e: IOException) {
                // Some filesystems do not support ATOMIC_MOVE; a plain replace is still safer
                // than truncating the original in place.
                Files.move(temp!!.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (e: Exception) {
            Logging.e(TAG, "Failed to write ${file.name} atomically", e)
            temp?.delete()
            false
        }
    }

    /** Moves an unreadable file aside so the next launch does not silently replace it. */
    @JvmStatic
    fun preserveUnreadable(file: File) {
        if (!file.exists()) return
        runCatching {
            val backup = File(file.parentFile, "${file.name}.corrupt")
            Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Logging.w(TAG, "Preserved unreadable ${file.name} as ${backup.name}")
        }.onFailure { Logging.w(TAG, "Could not preserve unreadable ${file.name}", it) }
    }
}
