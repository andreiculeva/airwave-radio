package com.andreiculeva.airwave.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.andreiculeva.airwave.AirwaveApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

/** Imports stations from playlists or a Transistor backup, and fills in missing logos from the directory. */
object Importer {
    private const val TAG = "Importer"
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    @Serializable
    private data class TransistorCollection(val stations: List<TransistorStation> = emptyList())

    @Serializable
    private data class TransistorStation(
        val uuid: String = "",
        val name: String = "",
        val streamUris: List<String> = emptyList(),
        val stream: Int = 0,
        val homepage: String = "",
        val remoteImageLocation: String = "",
        val radioBrowserStationUuid: String = "",
    )

    /** Returns the number of stations added, or -1 if the file could not be read. */
    suspend fun importFile(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val bytes = runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()
            ?: return@withContext -1
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        val library = AirwaveApp.graph.library
        val added = if (isZip) importTransistorBackup(context, bytes) else {
            val stations = parsePlaylistText(bytes.toString(Charsets.UTF_8))
            if (stations.isEmpty()) return@withContext -1
            library.importStations(stations)
        }
        if (added < 0) return@withContext -1
        fillMissingLogos()
        added
    }

    /** Transistor's "Back up collection" zip: collection.json plus each station's image. */
    private fun importTransistorBackup(context: Context, bytes: ByteArray): Int {
        var collectionJson: String? = null
        val images = HashMap<String, ByteArray>() // transistor uuid -> image
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                when {
                    entry.isDirectory -> Unit
                    name.endsWith("collection.json") -> collectionJson = zip.readBytes().toString(Charsets.UTF_8)
                    name.endsWith("station-image.jpg") || name.endsWith("station-image-small.jpg") -> {
                        val uuid = name.split('/').dropLast(1).lastOrNull().orEmpty()
                        val data = zip.readBytes()
                        // keep the large image when both exist
                        if (uuid.isNotEmpty() && (name.endsWith("station-image.jpg") || uuid !in images)) images[uuid] = data
                    }
                }
            }
        }
        val collection = runCatching { json.decodeFromString(TransistorCollection.serializer(), collectionJson ?: return -1) }
            .getOrElse { Log.w(TAG, "Bad Transistor backup", it); return -1 }

        val library = AirwaveApp.graph.library
        val logoDir = File(context.filesDir, "logos").apply { mkdirs() }
        val stations = collection.stations.mapNotNull { t ->
            val url = t.streamUris.getOrNull(t.stream) ?: t.streamUris.firstOrNull() ?: return@mapNotNull null
            val directoryId = t.radioBrowserStationUuid.trim()
            Station(
                uuid = directoryId.ifEmpty { "custom-" + t.uuid.ifEmpty { UUID.randomUUID().toString() } },
                name = t.name.ifBlank { url },
                streamUrl = url,
                homepage = t.homepage,
                favicon = t.remoteImageLocation.takeIf { it.startsWith("http", true) }.orEmpty(),
                hls = url.contains(".m3u8", true),
                custom = directoryId.isEmpty(),
            ).also { station ->
                // bring over the exact logo Transistor was showing
                images[t.uuid]?.let { data ->
                    Logos.decodeSquare(data, 512, minSize = 1)?.let { bmp ->
                        val file = File(logoDir, station.uuid.replace(Regex("[^A-Za-z0-9-]"), "_") + "-t.png")
                        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        library.setLogo(station.uuid, Uri.fromFile(file).toString())
                    }
                }
            }
        }
        return library.importStations(stations)
    }

    fun parsePlaylistText(text: String): List<Station> {
        val result = mutableListOf<Station>()
        val lines = text.lines().map { it.trim() }
        if (lines.any { it.startsWith("File", ignoreCase = true) && it.contains('=') }) {
            val files = mutableMapOf<String, String>()
            val titles = mutableMapOf<String, String>()
            lines.forEach { l ->
                val key = l.substringBefore('=')
                val value = l.substringAfter('=', "").trim()
                when {
                    key.startsWith("File", true) -> files[key.drop(4)] = value
                    key.startsWith("Title", true) -> titles[key.drop(5)] = value
                }
            }
            files.forEach { (n, url) -> if (url.startsWith("http")) result += custom(titles[n] ?: url, url) }
        } else {
            var pendingName: String? = null
            lines.forEach { l ->
                when {
                    l.startsWith("#EXTINF", ignoreCase = true) -> pendingName = l.substringAfter(',', "").trim().ifEmpty { null }
                    l.startsWith("http", ignoreCase = true) -> { result += custom(pendingName ?: l, l); pendingName = null }
                }
            }
        }
        return result
    }

    private fun custom(name: String, url: String) = Station(
        uuid = "custom-" + UUID.randomUUID().toString(),
        name = name,
        streamUrl = url,
        hls = url.contains(".m3u8", ignoreCase = true),
        custom = true,
    )

    @Volatile private var lookedUp = HashSet<String>()

    /**
     * Stations added by link or playlist have no logo. Look them up in radio-browser by stream link
     * (then by exact name) and copy over logo, website, genre, country and quality.
     */
    suspend fun fillMissingLogos() = withContext(Dispatchers.IO) {
        val graph = AirwaveApp.graph
        val library = graph.library
        val candidates = (library.favorites.value + library.recents.value)
            .distinctBy { it.uuid }
            .filter { it.favicon.isBlank() && !library.hasCustomLogo(it.uuid) && lookedUp.add(it.uuid) }
        if (candidates.isEmpty()) return@withContext
        val updates = HashMap<String, Station>()
        for (s in candidates) {
            val match = runCatching {
                graph.api.byUrl(s.streamUrl).firstOrNull()
                    ?: graph.api.byUrl(s.streamUrl.trimEnd('/')).firstOrNull()
                    ?: if (!s.name.startsWith("http", true)) graph.api.search(name = s.name, limit = 10)
                        .firstOrNull { it.name.equals(s.name, ignoreCase = true) } else null
            }.getOrNull() ?: continue
            val nameIsLink = s.name.startsWith("http", ignoreCase = true)
            updates[s.uuid] = s.copy(
                name = if (nameIsLink) match.name else s.name,
                favicon = match.favicon,
                homepage = s.homepage.ifBlank { match.homepage },
                tags = s.tags.ifBlank { match.tags },
                country = s.country.ifBlank { match.country },
                countryCode = s.countryCode.ifBlank { match.countryCode },
                codec = s.codec.ifBlank { match.codec },
                bitrate = if (s.bitrate > 0) s.bitrate else match.bitrate,
            )
        }
        withContext(Dispatchers.Main) { library.updateStations(updates) }
    }
}
