package com.botova.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

/**
 * Stores compact, private-app-only page thumbnails so a tab keeps its visual record
 * after GeckoSession hibernation, cache trimming, and process recreation.
 *
 * Private tabs are deliberately rejected by callers and never reach this store.
 */
object TabPreviewStore {
    private const val DIRECTORY = "tab_previews"
    private val filePattern = Regex("tab_([a-f0-9]{8})_([0-9]{1,16})\\.jpg")

    private fun directory(context: Context): File = File(context.filesDir, DIRECTORY)

    fun save(context: Context, tabId: String, timestampMs: Long, bitmap: Bitmap): String? {
        if (!Regex("[a-f0-9]{8}").matches(tabId) || bitmap.isRecycled) return null
        val dir = directory(context)
        if (!dir.exists() && !dir.mkdirs()) return null
        val name = "tab_${tabId}_${timestampMs.coerceAtLeast(1L)}.jpg"
        val target = File(dir, name)
        val temp = File(dir, "$name.tmp")
        return try {
            FileOutputStream(temp).use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 76, stream)) {
                    temp.delete()
                    return null
                }
                stream.flush()
                stream.fd.sync()
            }
            if (target.exists() && !target.delete()) {
                temp.delete()
                return null
            }
            if (!temp.renameTo(target)) {
                temp.delete()
                return null
            }
            name
        } catch (_: Exception) {
            temp.delete()
            null
        }
    }

    fun load(
        context: Context,
        tabId: String,
        fileName: String?,
        maxWidth: Int = 900,
        maxHeight: Int = 1200
    ): Bitmap? {
        if (!Regex("[a-f0-9]{8}").matches(tabId)) return null
        val name = fileName?.trim() ?: return null
        val match = filePattern.matchEntire(name) ?: return null
        if (match.groupValues[1] != tabId) return null
        val file = File(directory(context), name)
        if (!file.isFile || file.length() <= 0L) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val targetWidth = maxWidth.coerceAtLeast(1)
            val targetHeight = maxHeight.coerceAtLeast(1)
            while (bounds.outWidth / sample > targetWidth || bounds.outHeight / sample > targetHeight) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            )
        } catch (_: Exception) {
            null
        }
    }

    fun delete(context: Context, tabId: String, fileName: String?) {
        if (!Regex("[a-f0-9]{8}").matches(tabId)) return
        val name = fileName?.trim() ?: return
        val match = filePattern.matchEntire(name) ?: return
        if (match.groupValues[1] != tabId) return
        try {
            File(directory(context), name).delete()
        } catch (_: Exception) {}
    }
}
