package com.arcturus.browser.browser.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/**
 * Copies, downsamples, and caches user-selected background images for the Navigation Rail
 * and Settings screens inside app-private `filesDir/backgrounds/`.
 */
object ChromeBackgroundImageStore {

    private const val DIR_NAME = "backgrounds"
    private const val MAX_IMAGE_BYTES = 16L * 1024L * 1024L
    const val RAIL_FILE_NAME = "rail-bg.jpg"
    const val SETTINGS_FILE_NAME = "settings-bg.jpg"

    private data class CacheEntry(val lastModified: Long, val bitmap: Bitmap)

    private val lock = Any()
    private val cache = linkedMapOf<String, CacheEntry>()

    fun saveFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        maxDimensionPx: Int,
    ): String? {
        val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
        val tempRaw = File(dir, "$fileName.raw.tmp")
        val target = File(dir, fileName)
        val tempOut = File(dir, "$fileName.tmp")
        try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                tempRaw.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMAGE_BYTES) return null
                        output.write(buffer, 0, count)
                    }
                }
                true
            } ?: false
            if (!copied) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempRaw.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeFile(tempRaw.absolutePath, decodeOpts) ?: return null
            try {
                tempOut.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
            } finally {
                bitmap.recycle()
            }
            if (target.exists()) target.delete()
            if (!tempOut.renameTo(target)) return null
            synchronized(lock) { cache.remove(target.absolutePath) }
            return target.absolutePath
        } finally {
            tempRaw.delete()
            tempOut.delete()
        }
    }

    fun decodeCached(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.isFile) return null
        val modified = file.lastModified()
        synchronized(lock) {
            val existing = cache[path]
            if (existing != null && existing.lastModified == modified && !existing.bitmap.isRecycled) {
                return existing.bitmap
            }
        }
        val decoded = BitmapFactory.decodeFile(path) ?: return null
        synchronized(lock) {
            if (cache.size >= 2) {
                val oldestKey = cache.keys.firstOrNull()
                if (oldestKey != null) cache.remove(oldestKey)
            }
            cache[path] = CacheEntry(modified, decoded)
        }
        return decoded
    }

    fun clear(path: String?) {
        if (path.isNullOrBlank()) return
        synchronized(lock) { cache.remove(path) }
        runCatching { File(path).delete() }
    }

    fun computeSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val target = maxDim.coerceAtLeast(1)
        while ((width / sample) > target * 2 || (height / sample) > target * 2) {
            sample *= 2
        }
        return sample
    }
}
