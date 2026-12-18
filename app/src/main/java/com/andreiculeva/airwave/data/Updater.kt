package com.andreiculeva.airwave.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Checks GitHub releases for a newer version, downloads the APK and opens the system installer. */
object Updater {
    private const val LATEST_API = "https://api.github.com/repos/andreiculeva/airwave-radio/releases/latest"
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class Asset(val name: String = "", @SerialName("browser_download_url") val url: String = "", val size: Long = 0)
    @Serializable private data class Release(@SerialName("tag_name") val tag: String = "", val body: String? = null, val assets: List<Asset> = emptyList())

    data class Update(val version: String, val notes: String, val apkUrl: String, val size: Long)

    /** "1.2.3" -> comparable list; anything unparsable counts as 0. */
    private fun parse(v: String) = v.trim().removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 } + listOf(0, 0, 0)

    fun isNewer(candidate: String, current: String = BuildConfig.VERSION_NAME): Boolean {
        val a = parse(candidate); val b = parse(current)
        for (i in 0 until 3) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    /** Returns the newer release, null when up to date; throws when GitHub can't be reached. */
    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(LATEST_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", AirwaveApp.graph.userAgent)
            .build()
        val release = AirwaveApp.graph.apiClient.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            json.decodeFromString(Release.serializer(), r.body!!.string())
        }
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") } ?: return@withContext null
        val version = release.tag.removePrefix("v")
        if (!isNewer(version)) null
        else Update(version, release.body.orEmpty().trim(), apk.url, apk.size)
    }

    /** Downloads the APK, reporting progress 0..1. Returns the file. */
    suspend fun download(context: Context, update: Update, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "Airwave-${update.version}.apk")
        val request = Request.Builder().url(update.apkUrl).header("User-Agent", AirwaveApp.graph.userAgent).build()
        AirwaveApp.graph.apiClient.newBuilder().readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
            .newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("empty download")
                val total = body.contentLength().takeIf { it > 0 } ?: update.size
                var done = 0L
                file.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) withContext(Dispatchers.Main) { onProgress((done.toFloat() / total).coerceIn(0f, 1f)) }
                        }
                    }
                }
            }
        file
    }

    /** True if Android already lets Airwave install apps (asked once, the first time). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
