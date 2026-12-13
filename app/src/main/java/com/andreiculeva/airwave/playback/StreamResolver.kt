package com.andreiculeva.airwave.playback

import com.andreiculeva.airwave.AirwaveApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/** Turns playlist links (.pls / .m3u / .asx) into the real stream URL ExoPlayer can play. */
object StreamResolver {
    private val cache = ConcurrentHashMap<String, String>()

    private fun looksLikePlaylist(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".pls") || path.endsWith(".m3u") || path.endsWith(".asx") || path.endsWith(".xspf")
    }

    suspend fun resolve(url: String): String {
        if (!looksLikePlaylist(url)) return url
        cache[url]?.let { return it }
        return withContext(Dispatchers.IO) {
            val resolved = runCatching {
                val request = Request.Builder().url(url).header("User-Agent", AirwaveApp.graph.userAgent).build()
                AirwaveApp.graph.apiClient.newCall(request).execute().use { response ->
                    val text = response.body?.let { body ->
                        // never read an actual audio stream into memory
                        val source = body.source()
                        source.request(64 * 1024)
                        source.buffer.clone().readUtf8()
                    }.orEmpty()
                    parse(text)
                }
            }.getOrNull()
            (resolved ?: url).also { cache[url] = it }
        }
    }

    fun parse(text: String): String? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        // PLS: File1=http://...
        lines.firstOrNull { it.startsWith("File", ignoreCase = true) && it.contains("=") }
            ?.substringAfter('=')?.trim()?.takeIf { it.startsWith("http", true) }?.let { return it }
        // ASX / XSPF: href="http..." or <location>http...</location>
        Regex("""(?:href\s*=\s*"|<location>)(https?://[^"<]+)""", RegexOption.IGNORE_CASE).find(text)
            ?.groupValues?.get(1)?.let { return it.trim() }
        // M3U: first line that is a URL
        return lines.firstOrNull { !it.startsWith("#") && it.startsWith("http", ignoreCase = true) }
    }
}
