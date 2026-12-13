package com.andreiculeva.airwave.playback

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.BuildConfig
import com.andreiculeva.airwave.data.Logos
import com.andreiculeva.airwave.R
import com.andreiculeva.airwave.data.Station

/**
 * Media IDs:
 *  - folders: "root", "favorites", "recents", "local", "top", "genres", "genre:<tag>", "countries", "country:<code>"
 *  - stations: "s|<uuid>|<parentFolderId>" — the parent lets "next/previous" in the car walk through the list you picked from.
 */
object MediaIds {
    const val ROOT = "root"
    const val FAVORITES = "favorites"
    const val RECENTS = "recents"
    const val LOCAL = "local"
    const val TOP = "top"
    const val GENRES = "genres"
    const val COUNTRIES = "countries"
    const val EXPLORE = "explore"
    const val RETRY_PREFIX = "retry:"
    const val INFO_PREFIX = "info:"
    const val GENRE_PREFIX = "genre:"
    const val COUNTRY_PREFIX = "country:"

    fun station(uuid: String, parent: String = "") = "s|$uuid|$parent"

    /** Returns (uuid, parent) for a station media ID, or null. */
    fun parseStation(mediaId: String): Pair<String, String>? {
        if (!mediaId.startsWith("s|")) return null
        val parts = mediaId.split('|', limit = 3)
        val uuid = parts.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return uuid to parts.getOrElse(2) { "" }
    }
}

object MediaItems {

    // Android Auto content-style hints
    private const val CONTENT_STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
    private const val CONTENT_STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
    private const val CONTENT_STYLE_SINGLE_ITEM = "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT"
    private const val STYLE_LIST = 1
    private const val STYLE_GRID = 2

    // Android Auto "custom browse actions": buttons on each station in car lists
    private const val ACTION_ROOT_LIST = "androidx.media.utils.extras.CUSTOM_BROWSER_ACTION_ROOT_LIST"
    private const val ACTION_ID_LIST = "androidx.media.utils.extras.CUSTOM_BROWSER_ACTION_ID_LIST"
    private const val ACTION_KEY_ID = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_ID"
    private const val ACTION_KEY_LABEL = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_LABEL"
    private const val ACTION_KEY_ICON = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_ICON_URI"
    const val ACTION_MEDIA_ITEM_ID = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_MEDIA_ITEM_ID"
    const val ACTION_RESULT_REFRESH = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM"
    const val ACTION_RESULT_MESSAGE = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE"
    const val ACTION_RESULT_BROWSE_NODE = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_RESULT_BROWSE_NODE"
    private const val GROUP_TITLE = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"

    const val BROWSE_ACTION_FAV_ADD = "airwave.browse.FAV_ADD"
    const val BROWSE_ACTION_FAV_REMOVE = "airwave.browse.FAV_REMOVE"
    const val BROWSE_ACTION_SIMILAR = "airwave.browse.SIMILAR"

    fun rootExtras(context: Context): Bundle = Bundle().apply {
        putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
        putInt(CONTENT_STYLE_BROWSABLE, STYLE_LIST)
        putInt(CONTENT_STYLE_PLAYABLE, STYLE_LIST)
        fun action(id: String, label: Int, icon: Int) = Bundle().apply {
            putString(ACTION_KEY_ID, id)
            putString(ACTION_KEY_LABEL, context.getString(label))
            putString(ACTION_KEY_ICON, resourceUri(context, icon).toString())
        }
        putParcelableArrayList(
            ACTION_ROOT_LIST,
            arrayListOf(
                action(BROWSE_ACTION_FAV_ADD, R.string.add_favorite, R.drawable.ic_heart_outline),
                action(BROWSE_ACTION_FAV_REMOVE, R.string.remove_favorite, R.drawable.ic_heart),
                action(BROWSE_ACTION_SIMILAR, R.string.similar_stations, R.drawable.ic_similar),
            ),
        )
    }

    fun artworkUri(context: Context, station: Station): Uri {
        val logo = AirwaveApp.graph.library.logoFor(station)
            .takeIf { it.startsWith("http", ignoreCase = true) || it.startsWith("file:", ignoreCase = true) }
        val websiteIcon = Logos.websiteIcon(station.homepage)
        return if (logo == null && websiteIcon == null) resourceUri(context, R.drawable.ic_station_default)
        else ArtworkProvider.uriFor(logo, websiteIcon)
    }

    fun resourceUri(context: Context, resId: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName)
        .appendPath(context.resources.getResourceTypeName(resId))
        .appendPath(context.resources.getResourceEntryName(resId))
        .build()

    fun metadata(context: Context, station: Station, streamTitle: String? = null): MediaMetadata {
        val song = streamTitle?.takeIf { it.isNotBlank() && !it.equals(station.name, ignoreCase = true) }
        return MediaMetadata.Builder()
            .setTitle(song ?: station.name)
            .setDisplayTitle(song ?: station.name)
            .setArtist(if (song != null) station.name else station.subtitle.ifBlank { null })
            .setSubtitle(if (song != null) station.name else station.subtitle.ifBlank { null })
            .setStation(station.name)
            .setGenre(station.tagList.firstOrNull())
            .setArtworkUri(artworkUri(context, station))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setExtras(Bundle().apply { putString(EXTRA_STATION_UUID, station.uuid) })
            .build()
    }

    /** A playable item. [resolvedUrl] is the actual stream after playlist (.pls/.m3u) resolution. */
    fun playable(context: Context, station: Station, parent: String = "", resolvedUrl: String? = null): MediaItem {
        val url = resolvedUrl ?: station.streamUrl
        return MediaItem.Builder()
            .setMediaId(MediaIds.station(station.uuid, parent))
            .setUri(url)
            .apply { if (station.hls || url.contains(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setMediaMetadata(metadata(context, station))
            .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(8_000).build())
            .build()
    }

    /**
     * A station in a car list (no stream URI needed until it is played), with a heart and a
     * "similar stations" button, optionally under a section heading.
     */
    fun browseStation(
        context: Context,
        station: Station,
        parent: String,
        favorite: Boolean = false,
        group: String? = null,
    ): MediaItem {
        val base = metadata(context, station)
        val extras = Bundle(base.extras ?: Bundle()).apply {
            val actions = arrayListOf(if (favorite) BROWSE_ACTION_FAV_REMOVE else BROWSE_ACTION_FAV_ADD)
            if (station.tagList.isNotEmpty()) actions += BROWSE_ACTION_SIMILAR
            putStringArrayList(ACTION_ID_LIST, actions)
            group?.let { putString(GROUP_TITLE, it) }
        }
        return MediaItem.Builder()
            .setMediaId(MediaIds.station(station.uuid, parent))
            .setMediaMetadata(base.buildUpon().setExtras(extras).build())
            .build()
    }

    /** A message row ("no favorites yet", "tap to retry"); tapping a retry row reloads the list. */
    fun message(context: Context, id: String, title: String, iconRes: Int? = null): MediaItem =
        folder(context, id, title, iconRes = iconRes, mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    fun folder(
        context: Context,
        id: String,
        title: String,
        subtitle: String? = null,
        iconRes: Int? = null,
        childrenAsGrid: Boolean = false,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS,
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(CONTENT_STYLE_PLAYABLE, if (childrenAsGrid) STYLE_GRID else STYLE_LIST)
            putInt(CONTENT_STYLE_BROWSABLE, STYLE_LIST)
            putInt(CONTENT_STYLE_SINGLE_ITEM, if (childrenAsGrid) STYLE_GRID else STYLE_LIST)
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(mediaType)
                    .apply { iconRes?.let { setArtworkUri(resourceUri(context, it)) } }
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    const val EXTRA_STATION_UUID = "com.andreiculeva.airwave.STATION_UUID"
    val ARTWORK_AUTHORITY = BuildConfig.APPLICATION_ID + ".artwork"
}
