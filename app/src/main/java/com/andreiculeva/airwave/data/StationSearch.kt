package com.andreiculeva.airwave.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A compact local copy of every station name in radio-browser (uuid, name, popularity, country),
 * so search can forgive typos and missing spaces, which the directory's own search cannot do.
 * Refreshed weekly; details are fetched from the directory for the top matches only.
 */
class StationIndex(private val context: Context, private val client: OkHttpClient, private val userAgent: String) {
    private val file = File(context.filesDir, "station-index.tsv")
    private val lock = Mutex()

    @Volatile private var uuids: Array<String> = emptyArray()
    @Volatile private var names: Array<String> = emptyArray() // compacted
    @Volatile private var clicks: IntArray = IntArray(0)
    @Volatile private var countries: Array<String> = emptyArray()

    val isReady get() = uuids.isNotEmpty()

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (isReady) return@withLock
            if (file.exists()) runCatching { load() }.onFailure { Log.w(TAG, "Index unreadable", it) }
        }
    }

    /** Downloads the index if missing (any network) or older than a week (Wi-Fi only). */
    suspend fun refreshIfNeeded(hosts: List<String>) = withContext(Dispatchers.IO) {
        ensureLoaded()
        val age = if (file.exists()) System.currentTimeMillis() - file.lastModified() else Long.MAX_VALUE
        val metered = (context.getSystemService(ConnectivityManager::class.java))?.isActiveNetworkMetered ?: true
        val needed = !file.exists() || (age > TimeUnit.DAYS.toMillis(7) && !metered)
        if (!needed) return@withContext
        lock.withLock {
            for (host in hosts) {
                if (runCatching { download(host) }.onFailure { Log.w(TAG, "Index download from $host failed", it) }.isSuccess) {
                    runCatching { load() }
                    break
                }
            }
        }
    }

    private fun download(host: String) {
        val request = Request.Builder()
            .url("https://$host/json/stations?hidebroken=true&order=clickcount&reverse=true")
            .header("User-Agent", userAgent)
            .build()
        val longClient = client.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
        val tmp = File(file.parentFile, file.name + ".tmp")
        longClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            val reader = JsonReader(response.body!!.charStream())
            var count = 0
            tmp.bufferedWriter().use { out ->
                reader.beginArray()
                while (reader.hasNext()) {
                    var uuid = ""; var name = ""; var click = 0; var cc = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        if (reader.peek() == JsonToken.NULL) { reader.skipValue(); continue }
                        when (key) {
                            "stationuuid" -> uuid = reader.nextString()
                            "name" -> name = reader.nextString()
                            "clickcount" -> click = runCatching { reader.nextInt() }.getOrDefault(0)
                            "countrycode" -> cc = reader.nextString()
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    val compactName = Fuzzy.compact(name)
                    if (uuid.isNotEmpty() && compactName.isNotEmpty()) {
                        out.write(uuid); out.write('\t'.code); out.write(click.toString()); out.write('\t'.code)
                        out.write(cc.uppercase()); out.write('\t'.code); out.write(compactName); out.write('\n'.code)
                        count++
                    }
                }
                reader.endArray()
            }
            if (count < 1000) throw IllegalStateException("Index too small ($count)")
        }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun load() {
        val u = ArrayList<String>(60_000); val n = ArrayList<String>(60_000)
        val c = ArrayList<Int>(60_000); val k = ArrayList<String>(60_000)
        file.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val parts = line.split('\t')
                if (parts.size == 4) {
                    u += parts[0]; c += parts[1].toIntOrNull() ?: 0; k += parts[2].intern(); n += parts[3]
                }
            }
        }
        uuids = u.toTypedArray(); names = n.toTypedArray(); clicks = c.toIntArray(); countries = k.toTypedArray()
        Log.i(TAG, "Station index loaded: ${uuids.size} stations")
    }

    /** Best-matching station uuids for [query], most relevant first. */
    fun search(query: String, homeCountry: String, limit: Int = 60): List<String> {
        val q = Fuzzy.Query(query)
        if (q.isEmpty || !isReady) return emptyList()
        val u = uuids; val n = names; val c = clicks; val k = countries
        data class Hit(val i: Int, val score: Double)
        val hits = ArrayList<Hit>()
        for (i in n.indices) {
            var s = Fuzzy.score(q, n[i])
            if (s <= 0) continue
            if (k[i] == homeCountry) s += 0.05
            // popularity as a gentle tie-breaker
            s += 0.08 * kotlin.math.ln(1.0 + c[i]) / 10.0
            hits += Hit(i, s)
        }
        return hits.sortedByDescending { it.score }.take(limit).map { u[it.i] }
    }

    companion object { private const val TAG = "StationIndex" }
}

data class SearchResult(val stations: List<Station>, val streamLink: String?)

/** One search entry point for the app and Android Auto: fuzzy names, stream links and websites. */
class StationSearch(
    private val api: RadioBrowserApi,
    private val index: StationIndex,
    private val library: LibraryRepository,
    private val homeCountry: () -> String,
) {
    private val urlLike = Regex("""^(https?://)?([\w-]+\.)+[a-z]{2,}(:\d+)?(/\S*)?$""", RegexOption.IGNORE_CASE)

    suspend fun search(raw: String): SearchResult = coroutineScope {
        val query = raw.trim()
        if (query.length < 2) return@coroutineScope SearchResult(emptyList(), null)
        val isLink = urlLike.matches(query) && !query.contains(' ')
        val streamLink = query.takeIf { isLink && it.startsWith("http", ignoreCase = true) }

        // For links and domains, also search by the site's name: "www.radiohotstyle.it" -> "radiohotstyle"
        val nameQuery = if (isLink) siteName(query) else query

        val exact = async { runCatching { api.search(name = nameQuery, limit = 60) }.getOrDefault(emptyList()) }
        val byLink = async {
            if (streamLink == null) emptyList()
            else runCatching { api.byUrl(streamLink) }.getOrDefault(emptyList()) +
                runCatching { api.byUrl(streamLink.trimEnd('/')) }.getOrDefault(emptyList())
        }
        val fuzzy = async { fuzzyRemote(nameQuery) }
        val tag = async {
            if (isLink) emptyList() else runCatching { api.search(tag = query.lowercase(), limit = 40) }.getOrDefault(emptyList())
        }

        val q = Fuzzy.Query(nameQuery)
        val needle = query.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
        val local = (library.favorites.value + library.recents.value).distinctBy { it.uuid }.filter { s ->
            Fuzzy.score(q, Fuzzy.compact(s.name)) > 0 ||
                (isLink && (s.streamUrl.lowercase().contains(needle) || s.homepage.lowercase().contains(needle)))
        }

        val all = LinkedHashMap<String, Pair<Station, Double>>()
        fun add(list: List<Station>, boost: Double) = list.forEach { s ->
            val sc = Fuzzy.score(q, Fuzzy.compact(s.name)).let { if (it <= 0 && boost >= 1.0) 0.6 else it }
            if (sc <= 0) return@forEach
            val total = sc + boost + 0.08 * kotlin.math.ln(1.0 + s.clicks) / 10.0 +
                (if (s.countryCode.equals(homeCountry(), true)) 0.05 else 0.0)
            val prev = all[s.uuid]
            if (prev == null || prev.second < total) all[s.uuid] = s to total
        }
        add(byLink.await(), 2.0)       // exact stream link: always first
        add(local, 1.0)                // your own stations
        add(exact.await(), 0.0)
        add(fuzzy.await(), 0.0)
        // genre matches come after name matches
        tag.await().forEach { s -> if (s.uuid !in all) all[s.uuid] = s to 0.3 + 0.08 * kotlin.math.ln(1.0 + s.clicks) / 10.0 }

        val stations = all.values.sortedByDescending { it.second }.map { it.first }.take(100)
        library.remember(stations)
        SearchResult(stations, streamLink)
    }

    /** Typo-tolerant name matches: from the local index when ready, otherwise from name fragments. */
    private suspend fun fuzzyRemote(query: String): List<Station> {
        index.ensureLoaded()
        if (index.isReady) {
            val ids = withContext(Dispatchers.Default) { index.search(query, homeCountry()) }
            if (ids.isEmpty()) return emptyList()
            val details = runCatching { ids.chunked(40).flatMap { api.byUuids(it) } }.getOrDefault(emptyList())
            val order = ids.withIndex().associate { it.value to it.index }
            return details.sortedBy { order[it.uuid] ?: Int.MAX_VALUE }
        }
        // Fallback before the index exists: search pieces of the name, then score the results locally
        val c = Fuzzy.compact(query)
        if (c.length < 5) return emptyList()
        val pieces = linkedSetOf(c.take(4), c.takeLast(5), c.substring(c.length / 2 - 2, c.length / 2 + 2))
        return coroutineScope {
            pieces.flatMap { p ->
                listOf(
                    async { runCatching { api.search(name = p, limit = 150) }.getOrDefault(emptyList()) },
                    async { runCatching { api.search(name = p, countryCode = homeCountry(), limit = 100) }.getOrDefault(emptyList()) },
                )
            }.awaitAll().flatten().distinctBy { it.uuid }
        }
    }

    private fun siteName(link: String): String {
        val withScheme = if (link.startsWith("http", true)) link else "https://$link"
        val host = runCatching { Uri.parse(withScheme).host }.getOrNull().orEmpty().lowercase()
        val labels = host.removePrefix("www.").split('.').filter { it.isNotEmpty() }
        // skip generic stream-host labels like "stream", "live", "icecast"
        val generic = setOf("stream", "streams", "live", "radio", "icecast", "shoutcast", "listen", "player", "media", "edge", "cdn", "audio")
        return labels.dropLast(1).firstOrNull { it !in generic && it.any(Char::isLetter) && it.length >= 3 }
            ?: labels.firstOrNull().orEmpty()
    }
}
