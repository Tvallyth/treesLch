package com.treelaunch.zalith.feature.skin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.treelaunch.zalith.feature.log.Logging
import java.io.File
import java.io.InputStream

/**
 * Decodes skin textures without ever crashing the launcher.
 */
object SkinDecoder {

    private const val TAG = "SkinDecoder"

    /** Files bigger than this are refused, they are certainly not a skin. */
    private const val MAX_FILE_SIZE = 4L * 1024 * 1024

    /** Textures bigger than this are downscaled, they are certainly not a skin. */
    private const val MAX_DIMENSION = 1024

    /**
     * Decodes a skin from a file.
     *
     * @return the decoded bitmap, or null when the file is not a usable skin
     */
    fun decode(file: File): Bitmap? {
        if (!file.exists() || !file.isFile) return null
        if (file.length() > MAX_FILE_SIZE) {
            Logging.e(TAG, "Refusing to decode an oversized skin: ${file.name}")
            return null
        }
        return try {
            decodeBitmap(file)
        } catch (e: OutOfMemoryError) {
            Logging.e(TAG, "Out of memory while decoding ${file.name}")
            null
        } catch (e: Exception) {
            Logging.e(TAG, "Failed to decode ${file.name}", e)
            null
        }
    }

    /**
     * Decodes a skin from a stream, for example the result of a document picker.
     */
    fun decode(stream: InputStream): Bitmap? {
        return try {
            val bytes = stream.readBytes()
            if (bytes.size > MAX_FILE_SIZE) return null
            val options = BitmapFactory.Options()
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            bitmap?.takeIf { it.width <= MAX_DIMENSION && it.height <= MAX_DIMENSION }
        } catch (e: OutOfMemoryError) {
            Logging.e(TAG, "Out of memory while decoding a skin")
            null
        } catch (e: Exception) {
            Logging.e(TAG, "Failed to decode a skin", e)
            null
        }
    }

    private fun decodeBitmap(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > MAX_DIMENSION || bounds.outHeight / sample > MAX_DIMENSION) {
            sample *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }
}
