package com.andreiculeva.airwave.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Helpers for station logos: fallbacks, user-picked pictures and normalising images for Android Auto. */
object Logos {

    /** Smallest logo worth showing; tiny 16 px favicons look worse than the colored initial. */
    const val MIN_SIZE = 48

    /** High-resolution website icon, used when a station has no (working) logo. */
    fun websiteIcon(homepage: String): String? {
        val home = homepage.trim()
        if (!home.startsWith("http", ignoreCase = true)) return null
        val host = runCatching { Uri.parse(home).host }.getOrNull()?.takeIf { it.contains('.') } ?: return null
        return "https://www.google.com/s2/favicons?domain=${Uri.encode(host)}&sz=256"
    }

    /** Copies a picture from the gallery into app storage as a square PNG and returns its file:// URL. */
    suspend fun saveFromGallery(context: Context, uuid: String, source: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(source)!!.use { it.readBytes() }
            val bitmap = decodeSquare(bytes, 512) ?: return@runCatching null
            val dir = File(context.filesDir, "logos").apply { mkdirs() }
            val safe = uuid.replace(Regex("[^A-Za-z0-9-]"), "_")
            val file = File(dir, "$safe-${System.currentTimeMillis()}.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    /**
     * Decodes any image Android understands (PNG, JPEG, WebP, GIF, BMP, ICO, HEIF), centers it on a
     * square canvas and scales it to [size]. Returns null for unreadable or tiny images.
     */
    fun decodeSquare(bytes: ByteArray, size: Int, minSize: Int = MIN_SIZE): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth < minSize || bounds.outHeight < minSize) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= size && bounds.outHeight / (sample * 2) >= size) sample *= 2
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // logos with transparency look best on white in the car
        if (src.hasAlpha()) canvas.drawColor(Color.WHITE)
        // square-ish logos fill the whole tile (crop); wide or tall ones are fitted
        val ratio = src.width.toFloat() / src.height
        val fill = ratio in 0.8f..1.25f
        val scale = if (fill) maxOf(size.toFloat() / src.width, size.toFloat() / src.height)
        else minOf(size.toFloat() / src.width, size.toFloat() / src.height)
        val w = (src.width * scale).toInt()
        val h = (src.height * scale).toInt()
        val left = (size - w) / 2
        val top = (size - h) / 2
        canvas.drawBitmap(src, null, Rect(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
