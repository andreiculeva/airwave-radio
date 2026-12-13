package com.andreiculeva.airwave.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
private data class LibraryFile(
    val favorites: List<Station> = emptyList(),
    val recents: List<Station> = emptyList(),
    val lastStationId: String? = null,
    /** Custom logos chosen by the user: station uuid → image URL or file:// path. */
    val logos: Map<String, String> = emptyMap(),
)

/**
 * Favorites, recently played and the last played station. Stored as a small JSON file,
 * loaded synchronously at startup so the playback service can resume instantly (Android Auto).
 */
class LibraryRepository(context: Context) {
    private val file = File(context.filesDir, "library.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; prettyPrint = false }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    private val _favorites = MutableStateFlow<List<Station>>(emptyList())
    val favorites: StateFlow<List<Station>> = _favorites.asStateFlow()

    private val _recents = MutableStateFlow<List<Station>>(emptyList())
    val recents: StateFlow<List<Station>> = _recents.asStateFlow()

    private val _logos = MutableStateFlow<Map<String, String>>(emptyMap())
    val logos: StateFlow<Map<String, String>> = _logos.asStateFlow()

    @Volatile var lastStationId: String? = null
        private set

    /** Stations seen in the current process (search results, browse lists…). */
    private val sessionCache = ConcurrentHashMap<String, Station>()

    init {
        try {
            if (file.exists()) {
                val data = json.decodeFromString<LibraryFile>(file.readText())
                _favorites.value = data.favorites
                _recents.value = data.recents
                lastStationId = data.lastStationId
                _logos.value = data.logos
            }
        } catch (e: Exception) {
            Log.e("LibraryRepository", "Could not read library", e)
        }
    }

    fun remember(stations: Collection<Station>) = stations.forEach { sessionCache[it.uuid] = it }
    fun remember(station: Station) { sessionCache[station.uuid] = station }

    fun find(uuid: String): Station? =
        sessionCache[uuid] ?: _favorites.value.firstOrNull { it.uuid == uuid } ?: _recents.value.firstOrNull { it.uuid == uuid }

    val lastStation: Station? get() = lastStationId?.let { find(it) } ?: _recents.value.firstOrNull()

    /** The logo to show: the user's own choice, otherwise the directory's. */
    fun logoFor(station: Station): String = _logos.value[station.uuid] ?: station.favicon

    fun hasCustomLogo(uuid: String) = _logos.value.containsKey(uuid)

    /** Sets (or with null, resets) a custom logo for a station. */
    fun setLogo(uuid: String, url: String?) {
        val old = _logos.value[uuid]
        _logos.update { if (url == null) it - uuid else it + (uuid to url) }
        // clean up a replaced picture from the gallery
        if (old != null && old != url && old.startsWith("file:")) runCatching { File(android.net.Uri.parse(old).path!!).delete() }
        save()
    }

    fun isFavorite(uuid: String) = _favorites.value.any { it.uuid == uuid }

    fun toggleFavorite(station: Station): Boolean {
        val nowFavorite = !isFavorite(station.uuid)
        _favorites.update { list -> if (nowFavorite) list + station else list.filterNot { it.uuid == station.uuid } }
        save()
        return nowFavorite
    }

    fun removeFavorite(uuid: String) {
        _favorites.update { list -> list.filterNot { it.uuid == uuid } }
        save()
    }

    fun moveFavorite(uuid: String, delta: Int) {
        _favorites.update { list ->
            val i = list.indexOfFirst { it.uuid == uuid }
            val j = (i + delta).coerceIn(0, list.lastIndex)
            if (i < 0 || i == j) list else list.toMutableList().apply { add(j, removeAt(i)) }
        }
        save()
    }

    /** Renames a station wherever you keep it (favorites and recently played). */
    fun renameFavorite(uuid: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _favorites.update { list -> list.map { if (it.uuid == uuid) it.copy(name = clean) else it } }
        _recents.update { list -> list.map { if (it.uuid == uuid) it.copy(name = clean) else it } }
        sessionCache[uuid]?.let { sessionCache[uuid] = it.copy(name = clean) }
        save()
    }

    fun isSaved(uuid: String) = isFavorite(uuid) || _recents.value.any { it.uuid == uuid }

    fun addCustomStation(name: String, url: String): Station {
        val station = Station(
            uuid = "custom-" + UUID.randomUUID().toString(),
            name = name.trim().ifEmpty { url },
            streamUrl = url.trim(),
            hls = url.contains(".m3u8", ignoreCase = true),
            custom = true,
        )
        _favorites.update { it + station }
        save()
        return station
    }

    fun importStations(stations: List<Station>): Int {
        val existing = _favorites.value.map { it.streamUrl }.toHashSet()
        val fresh = stations.filter { existing.add(it.streamUrl) }
        if (fresh.isNotEmpty()) {
            _favorites.update { it + fresh }
            save()
        }
        return fresh.size
    }

    /** Replaces stations (matched by uuid) in favorites and recents with updated details. */
    fun updateStations(updated: Map<String, Station>) {
        if (updated.isEmpty()) return
        _favorites.update { list -> list.map { updated[it.uuid] ?: it } }
        _recents.update { list -> list.map { updated[it.uuid] ?: it } }
        updated.values.forEach { remember(it) }
        save()
    }

    fun clearRecents() {
        _recents.value = emptyList()
        save()
    }

    fun onPlayed(station: Station) {
        remember(station)
        lastStationId = station.uuid
        // keep favorites' details fresh if radio-browser updated the stream
        _recents.update { list -> (listOf(station) + list.filterNot { it.uuid == station.uuid }).take(MAX_RECENTS) }
        save()
    }

    private fun save() {
        val snapshot = LibraryFile(_favorites.value, _recents.value, lastStationId, _logos.value)
        scope.launch {
            writeLock.withLock {
                try {
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(json.encodeToString(LibraryFile.serializer(), snapshot))
                    if (!tmp.renameTo(file)) {
                        file.writeText(tmp.readText()); tmp.delete()
                    }
                } catch (e: Exception) {
                    Log.e("LibraryRepository", "Could not save library", e)
                }
            }
        }
    }

    companion object {
        const val MAX_RECENTS = 30
    }
}
