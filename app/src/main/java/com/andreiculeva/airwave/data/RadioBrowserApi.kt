package com.andreiculeva.airwave.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * Client for radio-browser.info — the largest open radio directory (50,000+ stations worldwide).
 * Servers are discovered via DNS (as recommended by the API docs) and rotated automatically on failure.
 */
class RadioBrowserApi(
    private val client: OkHttpClient,
    private val userAgent: String,
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
    private val fallbackHosts = listOf(
        "de1.api.radio-browser.info",
        "de2.api.radio-browser.info",
        "fi1.api.radio-browser.info",
    )
    @Volatile private var hosts: List<String> = fallbackHosts.shuffled()
    @Volatile private var discovered = false
    private val discoverLock = Mutex()

    /** Small in-memory cache so browsing back and forth is instant. */
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val cacheTtlMs = 10 * 60 * 1000L

    private suspend fun discoverServers() {
        if (discovered) return
        discoverLock.withLock { discoverLocked() }
    }

    private fun discoverLocked() {
        if (discovered) return
        discovered = true
        try {
            val found = InetAddress.getAllByName("all.api.radio-browser.info")
                .mapNotNull { runCatching { it.canonicalHostName }.getOrNull() }
                .filter { it.endsWith("radio-browser.info") }
                .distinct()
            if (found.isNotEmpty()) hosts = found.shuffled()
        } catch (e: Exception) {
            Log.w(TAG, "Server discovery failed, using fallback list", e)
        }
    }

    /** Directory servers, best first. */
    suspend fun serverHosts(): List<String> { discoverServers(); return hosts }

    private suspend fun get(path: String, params: Map<String, String?> = emptyMap(), useCache: Boolean = true): String =
        withContext(Dispatchers.IO) {
            discoverServers()
            val cacheKey = path + params.toSortedMap().toString()
            if (useCache) {
                cache[cacheKey]?.let { (time, body) ->
                    if (System.currentTimeMillis() - time < cacheTtlMs) return@withContext body
                }
            }
            var lastError: Exception? = null
            for (host in hosts) {
                try {
                    val url = HttpUrl.Builder().scheme("https").host(host)
                        .addPathSegments("json/$path")
                        .apply { params.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) } }
                        .build()
                    val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code} from $host")
                        val body = response.body?.string() ?: throw IOException("Empty body")
                        if (host != hosts.first()) hosts = listOf(host) + hosts.filter { it != host }
                        if (useCache) cache[cacheKey] = System.currentTimeMillis() to body
                        return@withContext body
                    }
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "Request to $host failed: ${e.message}")
                }
            }
            throw lastError ?: IOException("No radio-browser server reachable")
        }

    private fun parseStations(body: String): List<Station> {
        val seen = HashSet<String>()
        return json.decodeFromString<List<ApiStation>>(body)
            .filter { it.lastCheckOk != 0 }
            .mapNotNull { it.toStation() }
            // the directory contains many duplicates of the same stream
            .filter { seen.add(it.streamUrl.trimEnd('/').lowercase()) }
    }

    suspend fun search(
        name: String? = null,
        tag: String? = null,
        countryCode: String? = null,
        language: String? = null,
        order: String = "clickcount",
        limit: Int = 60,
        offset: Int = 0,
    ): List<Station> {
        val body = get(
            "stations/search",
            mapOf(
                "name" to name?.takeIf { it.isNotBlank() },
                "tag" to tag?.takeIf { it.isNotBlank() },
                "tagExact" to if (tag.isNullOrBlank()) null else "true",
                "countrycode" to countryCode?.takeIf { it.isNotBlank() },
                "language" to language?.takeIf { it.isNotBlank() },
                "languageExact" to if (language.isNullOrBlank()) null else "true",
                "order" to order,
                "reverse" to "true",
                "hidebroken" to "true",
                "limit" to limit.toString(),
                "offset" to offset.toString(),
            ),
        )
        return parseStations(body)
    }

    /** Free-text search: name matches first, then genre matches. */
    suspend fun smartSearch(query: String, limit: Int = 80): List<Station> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val byName = search(name = q, limit = limit)
        if (byName.size >= 25) return byName
        val byTag = runCatching { search(tag = q.lowercase(), limit = limit) }.getOrDefault(emptyList())
        val ids = byName.map { it.uuid }.toHashSet()
        return byName + byTag.filter { ids.add(it.uuid) }
    }

    suspend fun top(limit: Int = 60): List<Station> =
        parseStations(get("stations/topclick", mapOf("limit" to limit.toString(), "hidebroken" to "true")))

    suspend fun byUuids(uuids: List<String>): List<Station> {
        if (uuids.isEmpty()) return emptyList()
        return parseStations(get("stations/byuuid", mapOf("uuids" to uuids.joinToString(",")), useCache = false))
    }

    /** Finds directory entries for a stream link (used to fill in logos for imported stations). */
    suspend fun byUrl(url: String): List<Station> =
        parseStations(get("stations/byurl", mapOf("url" to url), useCache = false))

    suspend fun countries(): List<Country> =
        json.decodeFromString<List<Country>>(
            get("countries", mapOf("order" to "stationcount", "reverse" to "true", "hidebroken" to "true"))
        ).filter { it.code.length == 2 && it.stationCount > 0 }

    suspend fun tags(limit: Int = 300): List<Tag> =
        json.decodeFromString<List<Tag>>(
            get("tags", mapOf("order" to "stationcount", "reverse" to "true", "hidebroken" to "true", "limit" to limit.toString()))
        ).filter { it.name.isNotBlank() && it.name.length <= 30 }

    suspend fun languages(limit: Int = 150): List<Language> =
        json.decodeFromString<List<Language>>(
            get("languages", mapOf("order" to "stationcount", "reverse" to "true", "hidebroken" to "true", "limit" to limit.toString()))
        ).filter { it.name.isNotBlank() }

    /** Tells radio-browser a station was played (keeps its popularity ranking accurate). */
    suspend fun registerClick(uuid: String) {
        runCatching { get("url/$uuid", useCache = false) }
    }

    companion object {
        private const val TAG = "RadioBrowserApi"
    }
}
