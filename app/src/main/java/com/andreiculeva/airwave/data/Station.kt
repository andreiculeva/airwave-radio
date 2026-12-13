package com.andreiculeva.airwave.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A radio station, as stored locally (favorites, recents) and shown in the UI. */
@Serializable
data class Station(
    val uuid: String,
    val name: String,
    val streamUrl: String,
    val homepage: String = "",
    val favicon: String = "",
    val tags: String = "",
    val country: String = "",
    val countryCode: String = "",
    val language: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val hls: Boolean = false,
    val votes: Int = 0,
    val clicks: Int = 0,
    val custom: Boolean = false,
) {
    val tagList: List<String>
        get() = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** "🇮🇹 Italy · pop, hits · 128 kbps" */
    val subtitle: String
        get() {
            val parts = mutableListOf<String>()
            val flag = flagEmoji(countryCode)
            when {
                country.isNotBlank() -> parts += (if (flag.isNotEmpty()) "$flag " else "") + country
                flag.isNotEmpty() -> parts += flag
            }
            tagList.take(2).takeIf { it.isNotEmpty() }?.let { parts += it.joinToString(", ") }
            quality.takeIf { it.isNotEmpty() }?.let { parts += it }
            return parts.joinToString(" · ")
        }

    val quality: String
        get() = when {
            bitrate > 0 && codec.isNotBlank() -> "$bitrate kbps ${codec.uppercase()}"
            bitrate > 0 -> "$bitrate kbps"
            else -> codec.uppercase()
        }
}

fun flagEmoji(countryCode: String): String {
    val code = countryCode.trim().uppercase()
    if (code.length != 2 || !code.all { it in 'A'..'Z' }) return ""
    val sb = StringBuilder()
    code.forEach { sb.appendCodePoint(0x1F1E6 + (it - 'A')) }
    return sb.toString()
}

/** Raw station record of the radio-browser.info API. */
@Serializable
data class ApiStation(
    @SerialName("stationuuid") val uuid: String = "",
    val name: String? = null,
    val url: String? = null,
    @SerialName("url_resolved") val urlResolved: String? = null,
    val homepage: String? = null,
    val favicon: String? = null,
    val tags: String? = null,
    val country: String? = null,
    @SerialName("countrycode") val countryCode: String? = null,
    val language: String? = null,
    val codec: String? = null,
    val bitrate: Int? = null,
    val hls: Int? = null,
    val votes: Int? = null,
    @SerialName("clickcount") val clickCount: Int? = null,
    @SerialName("lastcheckok") val lastCheckOk: Int? = null,
) {
    fun toStation(): Station? {
        val stream = urlResolved?.takeIf { it.isNotBlank() } ?: url?.takeIf { it.isNotBlank() } ?: return null
        val cleanName = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (uuid.isBlank()) return null
        return Station(
            uuid = uuid,
            name = cleanName,
            streamUrl = stream.trim(),
            homepage = homepage.orEmpty().trim(),
            favicon = favicon.orEmpty().trim(),
            tags = tags.orEmpty(),
            country = country.orEmpty(),
            countryCode = countryCode.orEmpty(),
            language = language.orEmpty(),
            codec = codec.orEmpty(),
            bitrate = bitrate ?: 0,
            hls = (hls ?: 0) == 1 || stream.contains(".m3u8", ignoreCase = true),
            votes = votes ?: 0,
            clicks = clickCount ?: 0,
        )
    }
}

@Serializable
data class Country(
    val name: String = "",
    @SerialName("iso_3166_1") val code: String = "",
    @SerialName("stationcount") val stationCount: Int = 0,
)

@Serializable
data class Tag(
    val name: String = "",
    @SerialName("stationcount") val stationCount: Int = 0,
)

@Serializable
data class Language(
    val name: String = "",
    @SerialName("stationcount") val stationCount: Int = 0,
)
