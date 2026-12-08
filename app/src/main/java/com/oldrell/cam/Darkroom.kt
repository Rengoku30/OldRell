package com.oldrell.cam

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Where photos go. Developed photos land in Pictures/OldRell via MediaStore; with a
 * develop wait (roadmap D1) they sit in app storage until the roll ends or an hour passes.
 */
class Darkroom(private val ctx: Context) {
    private val undeveloped = File(ctx.filesDir, "undeveloped").apply { mkdirs() }

    fun newName(suffix: String = "") =
        "OLDRELL_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + suffix + ".jpg"

    /** Saves a finished print: straight to the gallery, or held back to "develop". Returns the gallery uri or null. */
    fun store(bmp: Bitmap, develop: Int): Uri? {
        if (develop == 0) return publish(bmp, newName(), "Pictures/OldRell")
        File(undeveloped, newName()).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return null
    }

    fun publish(bmp: Bitmap, name: String, folder: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            ctx.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            Log.e("Darkroom", "save failed", e)
            ctx.contentResolver.delete(uri, null, null)
            null
        }
    }

    fun pendingCount() = undeveloped.listFiles()?.size ?: 0

    /** Moves held-back photos into the gallery: all of them, or those older than an hour. */
    fun develop(all: Boolean): Int {
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000
        var n = 0
        for (f in undeveloped.listFiles().orEmpty().sortedBy { it.name }) {
            if (!all && f.lastModified() > cutoff) continue
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, f.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/OldRell")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: continue
            try {
                ctx.contentResolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } }
                ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                f.delete() // only after the gallery copy is complete
                n++
            } catch (e: Exception) {
                Log.e("Darkroom", "develop failed", e)
                ctx.contentResolver.delete(uri, null, null)
            }
        }
        return n
    }
}
