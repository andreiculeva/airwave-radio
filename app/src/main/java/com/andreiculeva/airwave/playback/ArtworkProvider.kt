package com.andreiculeva.airwave.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Logos
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * Android Auto cannot fetch images from the internet and is picky about formats, so station logos are
 * downloaded once, converted to a clean square PNG, cached and served as content:// URIs.
 * Tries the station's logo first, then its website icon; user-picked pictures are served from app storage.
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        val candidates = listOfNotNull(uri.getQueryParameter("u"), uri.getQueryParameter("h")).filter { it.isNotBlank() }
        val dir = File(ctx.cacheDir, "artwork-v3").apply { mkdirs() }
        val key = sha1(candidates.joinToString("|").ifEmpty { "default" })
        val file = File(dir, "$key.png")

        // Android Auto asks for the same picture several times at once: build each one only once
        val lock = locks.getOrPut(key) { Any() }
        synchronized(lock) {
            if (!file.exists() || file.length() == 0L) {
                val bitmap = candidates.firstNotNullOfOrNull { source ->
                    runCatching { load(source, ctx.filesDir) }.getOrNull()?.let { Logos.decodeSquare(it, SIZE) }
                } ?: defaultPicture(ctx)
                val tmp = File.createTempFile(key, ".tmp", dir)
                tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (!tmp.renameTo(file)) { tmp.delete(); throw FileNotFoundException("Could not cache artwork") }
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** The radio picture for stations without a usable logo, rendered as a crisp bitmap. */
    private fun defaultPicture(ctx: android.content.Context): Bitmap {
        val drawable = androidx.core.content.ContextCompat.getDrawable(ctx, com.andreiculeva.airwave.R.drawable.ic_station_default)!!
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, SIZE, SIZE)
        drawable.draw(android.graphics.Canvas(bmp))
        return bmp
    }

    private fun load(source: String, filesDir: File): ByteArray? {
        if (source.startsWith("file:", ignoreCase = true)) {
            val f = File(Uri.parse(source).path ?: return null)
            // only pictures the user picked inside the app
            if (!f.canonicalPath.startsWith(File(filesDir, "logos").canonicalPath)) return null
            return f.readBytes()
        }
        if (!source.startsWith("http", ignoreCase = true)) return null
        val request = Request.Builder().url(source).header("User-Agent", AirwaveApp.graph.userAgent).build()
        AirwaveApp.graph.apiClient.newCall(request).execute().use { response ->
            val body = response.body ?: return null
            if (!response.isSuccessful || body.contentLength() > MAX_BYTES) return null
            return body.bytes().takeIf { it.size <= MAX_BYTES }
        }
    }

    override fun getType(uri: Uri): String = "image/png"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        private const val SIZE = 512
        private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
        private const val MAX_BYTES = 3L * 1024 * 1024

        fun uriFor(primary: String?, fallback: String?): Uri = Uri.Builder()
            .scheme("content")
            .authority(MediaItems.ARTWORK_AUTHORITY)
            .appendPath("logo")
            .apply {
                primary?.takeIf { it.isNotBlank() }?.let { appendQueryParameter("u", it) }
                fallback?.takeIf { it.isNotBlank() }?.let { appendQueryParameter("h", it) }
            }
            .build()

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
