package com.andreiculeva.airwave.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.andreiculeva.airwave.AirwaveApp
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * Android Auto cannot fetch images from the internet, so station logos are downloaded once,
 * cached on disk and served through this provider as content:// URIs.
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        val remote = uri.getQueryParameter("u") ?: throw FileNotFoundException("No url")
        if (!remote.startsWith("http", ignoreCase = true)) throw FileNotFoundException("Unsupported url")
        val dir = File(ctx.cacheDir, "artwork").apply { mkdirs() }
        val file = File(dir, sha1(remote))
        if (!file.exists() || file.length() == 0L) {
            try {
                val request = Request.Builder().url(remote).header("User-Agent", AirwaveApp.graph.userAgent).build()
                AirwaveApp.graph.apiClient.newCall(request).execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body == null) throw FileNotFoundException("HTTP ${response.code}")
                    if (body.contentLength() > MAX_BYTES) throw FileNotFoundException("Too large")
                    val tmp = File(dir, file.name + ".tmp")
                    tmp.outputStream().use { out -> body.byteStream().copyTo(out) }
                    tmp.renameTo(file)
                }
            } catch (e: FileNotFoundException) {
                throw e
            } catch (e: Exception) {
                throw FileNotFoundException(e.message)
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/*"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        private const val MAX_BYTES = 2L * 1024 * 1024

        fun uriFor(remoteUrl: String): Uri = Uri.Builder()
            .scheme("content")
            .authority(MediaItems.ARTWORK_AUTHORITY)
            .appendPath("logo")
            .appendQueryParameter("u", remoteUrl)
            .build()

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
