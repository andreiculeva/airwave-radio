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
        if (candidates.isEmpty()) throw FileNotFoundException("No image")

        val dir = File(ctx.cacheDir, "artwork-v2").apply { mkdirs() }
        val file = File(dir, sha1(candidates.joinToString("|")) + ".png")
        if (file.exists() && file.length() > 0) return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)

        for (source in candidates) {
            val bytes = runCatching { load(source, ctx.filesDir) }.getOrNull() ?: continue
            val bitmap = Logos.decodeSquare(bytes, SIZE) ?: continue
            val tmp = File(dir, file.name + ".tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(file)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        throw FileNotFoundException("No usable image")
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
        private const val SIZE = 320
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
