package com.andreiculeva.airwave.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.R
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.ui.MainActivity
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * The heart of the app: plays streams, exposes the station library to Android Auto / Bluetooth /
 * the lock screen, reconnects on network drops and resumes automatically when the car connects.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private val graph get() = AirwaveApp.graph
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private var connectivity: ConnectivityManager? = null

    // reconnect state
    private var retryCount = 0
    private var retryRunnable: Runnable? = null
    private var pausedAt = 0L

    /** True while the phone is connected to Android Auto. */
    private var inCar = false
    private val carObserver = androidx.lifecycle.Observer<Int> { type ->
        val nowInCar = type == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_PROJECTION
        if (nowInCar != inCar) {
            inCar = nowInCar
            CarLog.add(if (inCar) "Android Auto session started" else "Android Auto session ended")
            updateCustomLayout()
        }
    }
    private var carConnection: androidx.car.app.connection.CarConnection? = null

    // auto-resume in the car
    private var carPauseAt = 0L
    private var lastCarResume = 0L
    private val clearIntentAfterCarPause = Runnable {
        // the car is still there, so that pause was a real "stop" from the driver
        if (carPauseAt != 0L && !player.playWhenReady) graph.settings.resumeIntent = false
        carPauseAt = 0L
    }
    private val audioDeviceCallback = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>?) {
            // car audio disappeared right after the car's pause: the car was switched off, keep resuming
            if (carPauseAt != 0L && SystemClock.elapsedRealtime() - carPauseAt < CAR_PAUSE_WINDOW_MS) {
                handler.removeCallbacks(clearIntentAfterCarPause)
                carPauseAt = 0L
                graph.settings.resumeIntent = true
                CarLog.add("car switched off while playing: will resume next time")
                Log.i(TAG, "Car switched off while playing; will resume next time")
            }
        }
    }

    private fun startCarPauseWindow() {
        carPauseAt = SystemClock.elapsedRealtime()
        handler.removeCallbacks(clearIntentAfterCarPause)
        handler.postDelayed(clearIntentAfterCarPause, CAR_PAUSE_WINDOW_MS)
    }

    private fun maybeResumeForCar() {
        val now = SystemClock.elapsedRealtime()
        when {
            !graph.settings.autoPlayInCar.value -> { CarLog.add("auto-resume skipped: turned off in Settings"); return }
            !graph.settings.resumeIntent -> { CarLog.add("auto-resume skipped: radio was stopped last time"); return }
            player.playWhenReady -> return
            now - lastCarResume < 60_000 -> return
        }
        lastCarResume = now
        CarLog.add("auto-resume: starting last station")
        Log.i(TAG, "Android Auto connected, resuming last station")
        resumeLastStation()
    }

    // sleep timer
    private var sleepJob: Job? = null
    private var sleepAt = 0L

    // what's on
    private var currentUuid: String? = null
    private var lastStreamTitle: String? = null

    /** Lists shown in Android Auto, kept so next/previous can walk through them. */
    private val folderCache = ConcurrentHashMap<String, List<Station>>()
    private val searchCache = ConcurrentHashMap<String, List<Station>>()

    override fun onCreate() {
        super.onCreate()

        // Radio streams reconnect in the background on dropouts while the buffer keeps playing
        val httpFactory = ReconnectingStreamDataSource.Factory(graph.streamClient, graph.userAgent) { title ->
            handler.post { scheduleStreamTitle(title) }
        }
        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(PatientLoadErrorPolicy { graph.settings.bufferSeconds.value })

        // Optional "connection buffer": play behind live and keep a reserve for dead zones.
        val loadControl = BufferAheadLoadControl({ graph.settings.bufferSeconds.value })

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // "previous" should always go to the previous station, never restart the stream
            .setMaxSeekToPreviousPositionMs(Long.MAX_VALUE / 4)
            .build()
        // REPEAT_ONE: if a server ends the stream, reconnect to the same station instead of skipping
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.addListener(playerListener)

        val sessionActivity = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(sessionActivity)
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) }
        )

        runCatching {
            getSystemService(android.media.AudioManager::class.java)?.registerAudioDeviceCallback(audioDeviceCallback, handler)
        }

        carConnection = runCatching { androidx.car.app.connection.CarConnection(this) }.getOrNull()
        carConnection?.type?.observeForever(carObserver)

        connectivity = getSystemService(ConnectivityManager::class.java)
        runCatching { connectivity?.registerDefaultNetworkCallback(networkCallback) }

        // keep the heart button in sync when favorites change from the app
        scope.launch { graph.library.favorites.drop(1).collect { updateCustomLayout() } }
        // a new logo picked in the app shows up immediately in the car / notification
        scope.launch { graph.library.logos.drop(1).collect { refreshCurrentMetadata() } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // keep playing in the background when the app is swiped away; otherwise shut down
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        runCatching { connectivity?.unregisterNetworkCallback(networkCallback) }
        carConnection?.type?.removeObserver(carObserver)
        runCatching { getSystemService(android.media.AudioManager::class.java)?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        handler.removeCallbacks(clearIntentAfterCarPause)
        cancelRetry()
        sleepJob?.cancel()
        scope.cancel()
        session.release()
        player.release()
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------------
    // Player events: reconnecting, metadata, history
    // ---------------------------------------------------------------------------------------------

    private val playerListener = object : Player.Listener {

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback error (${error.errorCodeName}), will reconnect", error)
            if (player.playWhenReady) scheduleRetry()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                retryCount = 0
                cancelRetry()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                graph.settings.resumeIntent = true
                carPauseAt = 0L
                handler.removeCallbacks(clearIntentAfterCarPause)
                val wasPausedFor = if (pausedAt > 0) SystemClock.elapsedRealtime() - pausedAt else 0L
                pausedAt = 0L
                when {
                    player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0 -> handler.post { player.prepare() }
                    // jump back to "live" after a longer pause instead of playing stale audio
                    wasPausedFor > 20_000 && player.mediaItemCount > 0 -> handler.post { goLive() }
                }
            } else {
                pausedAt = SystemClock.elapsedRealtime()
                cancelRetry()
                // A car/headphone disconnect keeps the intent, so Android Auto can continue next time.
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    val byCar = runCatching { session.controllerForCurrentRequest?.packageName in CAR_PACKAGES }.getOrDefault(false)
                    // Android Auto also sends "pause" when the car is switched off: wait to see if the car goes away
                    if (byCar) startCarPauseWindow() else graph.settings.resumeIntent = false
                } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                    graph.settings.resumeIntent = false
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val uuid = mediaItem?.mediaId?.let { MediaIds.parseStation(it)?.first }
            if (uuid == null || uuid == currentUuid) return
            currentUuid = uuid
            lastStreamTitle = null
            retryCount = 0
            graph.library.find(uuid)?.let { station ->
                graph.library.onPlayed(station)
                if (!station.custom) scope.launch(Dispatchers.IO) { graph.api.registerClick(station.uuid) }
            }
            updateCustomLayout()
        }

        override fun onMetadata(metadata: Metadata) {
            for (i in 0 until metadata.length()) {
                when (val entry = metadata.get(i)) {
                    is IcyInfo -> applyStreamTitle(entry.title)
                    is IcyHeaders -> Unit
                }
            }
        }
    }

    /**
     * Song titles arrive when the audio is downloaded; when playing behind live (connection buffer)
     * show them when that part is actually heard.
     */
    private fun scheduleStreamTitle(title: String) {
        val uuid = currentUuid
        val delayMs = (player.bufferedPosition - player.currentPosition).coerceIn(0L, 300_000L)
        handler.postDelayed({ if (currentUuid == uuid) applyStreamTitle(title) }, delayMs)
    }

    /** Shows "Artist – Song" from the stream as the title everywhere (app, lock screen, car). */
    private fun applyStreamTitle(raw: String?) {
        val title = raw?.trim()?.trim('-', ' ')?.takeIf { it.length > 1 }
        if (title == lastStreamTitle) return
        lastStreamTitle = title
        val index = player.currentMediaItemIndex
        val item = player.currentMediaItem ?: return
        val uuid = MediaIds.parseStation(item.mediaId)?.first ?: return
        val station = graph.library.find(uuid) ?: return
        val updated = item.buildUpon().setMediaMetadata(MediaItems.metadata(this, station, title)).build()
        runCatching { player.replaceMediaItem(index, updated) }
    }

    private fun refreshCurrentMetadata() {
        val index = player.currentMediaItemIndex
        val item = player.currentMediaItem ?: return
        val station = MediaIds.parseStation(item.mediaId)?.first?.let { graph.library.find(it) } ?: return
        val updated = item.buildUpon().setMediaMetadata(MediaItems.metadata(this, station, lastStreamTitle)).build()
        runCatching { player.replaceMediaItem(index, updated) }
    }

    private fun goLive() {
        if (player.mediaItemCount == 0) return
        player.seekToDefaultPosition()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }

    private fun scheduleRetry() {
        if (retryRunnable != null) return
        val delayMs = minOf(30_000L, 1_000L shl minOf(retryCount, 5))
        retryCount++
        val runnable = Runnable {
            retryRunnable = null
            if (player.playWhenReady && player.mediaItemCount > 0) {
                Log.i(TAG, "Reconnecting (attempt $retryCount)")
                player.seekToDefaultPosition()
                player.prepare()
            }
        }
        retryRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun cancelRetry() {
        retryRunnable?.let { handler.removeCallbacks(it) }
        retryRunnable = null
    }

    /** Network came back: reconnect right away instead of waiting for the back-off. */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post {
                val pending = retryRunnable ?: return@post
                handler.removeCallbacks(pending)
                retryCount = 0
                pending.run()
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Building playlists
    // ---------------------------------------------------------------------------------------------

    private suspend fun stationFor(uuid: String): Station? {
        graph.library.find(uuid)?.let { return it }
        if (uuid.startsWith("custom-")) return null
        return runCatching { graph.api.byUuids(listOf(uuid)).firstOrNull() }.getOrNull()?.also { graph.library.remember(it) }
    }

    private suspend fun resolveItem(station: Station, parent: String): MediaItem =
        MediaItems.playable(this, station, parent, StreamResolver.resolve(station.streamUrl))

    private suspend fun resolveAll(stations: List<Station>, parent: String): List<MediaItem> = kotlinx.coroutines.coroutineScope {
        stations.map { s -> async { resolveItem(s, parent) } }.awaitAll()
    }

    /** Picking one station from a list queues the whole list, so next/previous switch stations. */
    private suspend fun expandToPlaylist(station: Station, parent: String): Pair<List<Station>, Int> {
        val list = when {
            parent.isNotEmpty() -> folderCache[parent] ?: runCatching { loadFolder(parent) }.getOrNull()
            graph.library.isFavorite(station.uuid) -> graph.library.favorites.value
            else -> null
        }?.take(MAX_QUEUE)
        val index = list?.indexOfFirst { it.uuid == station.uuid } ?: -1
        return if (list != null && index >= 0) list to index else listOf(station) to 0
    }

    private suspend fun searchStations(query: String): List<Station> {
        searchCache[query]?.let { return it }
        // Voice requests in the car ("play Radio Deejay on Airwave") only pick from your favorites
        val q = com.andreiculeva.airwave.data.Fuzzy.Query(query)
        return graph.library.favorites.value
            .map { it to com.andreiculeva.airwave.data.Fuzzy.score(q, com.andreiculeva.airwave.data.Fuzzy.compact(it.name)) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .also { searchCache[query] = it }
    }

    private suspend fun lastSessionPlaylist(): MediaSession.MediaItemsWithStartPosition? {
        val station = graph.library.lastStation ?: return null
        val (list, index) = expandToPlaylist(station, "")
        return MediaSession.MediaItemsWithStartPosition(resolveAll(list, ""), index, C.TIME_UNSET)
    }

    private fun resumeLastStation() {
        scope.launch {
            val playlist = lastSessionPlaylist() ?: return@launch
            if (player.isPlaying) return@launch
            player.setMediaItems(playlist.mediaItems, playlist.startIndex, C.TIME_UNSET)
            player.prepare()
            player.play()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Android Auto / media browser tree
    // ---------------------------------------------------------------------------------------------

    private suspend fun loadFolder(id: String): List<Station> {
        val lib = graph.library
        val stations = when {
            id == MediaIds.FAVORITES -> lib.favorites.value
            id == MediaIds.RECENTS -> lib.recents.value
            id == MediaIds.LOCAL -> graph.api.search(countryCode = graph.countryCode, limit = 100)
            id == MediaIds.TOP -> graph.api.top(100)
            id.startsWith(MediaIds.GENRE_PREFIX) -> graph.api.search(tag = id.removePrefix(MediaIds.GENRE_PREFIX), limit = 100)
            id.startsWith(MediaIds.COUNTRY_PREFIX) -> graph.api.search(countryCode = id.removePrefix(MediaIds.COUNTRY_PREFIX), limit = 100)
            else -> emptyList()
        }
        lib.remember(stations)
        folderCache[id] = stations
        return stations
    }

    /** Android Auto shows these as tabs (it supports up to 4). */
    /** In the car: just your favorites. Stations are added from the phone. */
    private fun rootChildren(): List<MediaItem> = listOf(
        MediaItems.folder(this, MediaIds.FAVORITES, getString(R.string.favorites), iconRes = R.drawable.ic_folder_favorites, childrenAsGrid = true),
    )

    private fun exploreChildren(): List<MediaItem> = listOf(
        MediaItems.folder(this, MediaIds.TOP, getString(R.string.trending_worldwide), iconRes = R.drawable.ic_folder_trending),
        MediaItems.folder(this, MediaIds.GENRES, getString(R.string.genres), iconRes = R.drawable.ic_folder_genres, mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_GENRES),
        MediaItems.folder(this, MediaIds.COUNTRIES, getString(R.string.countries), iconRes = R.drawable.ic_folder_countries, mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
    )

    private fun stationItems(stations: List<Station>, parent: String, group: (Station) -> String? = { null }): List<MediaItem> =
        stations.map { MediaItems.browseStation(this, it, parent, graph.library.isFavorite(it.uuid), group(it)) }

    private suspend fun childrenOf(parentId: String): List<MediaItem> = when {
        parentId.startsWith(MediaIds.RETRY_PREFIX) -> childrenOf(parentId.removePrefix(MediaIds.RETRY_PREFIX))
        parentId.startsWith(MediaIds.INFO_PREFIX) -> emptyList()
        else -> try {
            directChildrenOf(parentId)
        } catch (e: Exception) {
            Log.w(TAG, "Browse $parentId failed", e)
            listOf(MediaItems.message(this, MediaIds.RETRY_PREFIX + parentId, getString(R.string.car_load_error)))
        }
    }

    private suspend fun directChildrenOf(parentId: String): List<MediaItem> = when (parentId) {
        MediaIds.ROOT -> rootChildren()
        MediaIds.SUGGESTED -> {
            // "For you": favorites only (Google recommends about 10)
            val favorites = graph.library.favorites.value
            folderCache[MediaIds.FAVORITES] = favorites
            stationItems(favorites.take(10), MediaIds.FAVORITES)
        }
        MediaIds.FAVORITES -> {
            val favorites = graph.library.favorites.value
            folderCache[MediaIds.FAVORITES] = favorites
            if (favorites.isEmpty()) listOf(MediaItems.message(this, MediaIds.INFO_PREFIX + "fav", getString(R.string.car_empty_favorites), R.drawable.ic_folder_favorites))
            else stationItems(favorites, MediaIds.FAVORITES)
        }
        // nothing else is offered in the car
        MediaIds.RECENTS, MediaIds.LOCAL, MediaIds.TOP, MediaIds.EXPLORE, MediaIds.COUNTRIES -> emptyList()
        MediaIds.GENRES -> CAR_GENRES.map { (tag, label) ->
            MediaItems.folder(this, MediaIds.GENRE_PREFIX + tag, getString(label))
        }
        MediaIds.COUNTRIES -> graph.api.countries().take(80).map { c ->
            MediaItems.folder(
                this, MediaIds.COUNTRY_PREFIX + c.code,
                java.util.Locale("", c.code).getDisplayCountry().ifBlank { c.name },
                resources.getQuantityString(R.plurals.station_count, c.stationCount, c.stationCount),
            )
        }
        else -> if (parentId.startsWith("search:")) stationItems(folderCache[parentId].orEmpty(), parentId) else emptyList()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(CMD_TOGGLE_FAVORITE)
                .add(CMD_SLEEP_TIMER)
                .add(CMD_SLEEP_CYCLE)
                .add(SessionCommand(MediaItems.BROWSE_ACTION_FAV_ADD, Bundle.EMPTY))
                .add(SessionCommand(MediaItems.BROWSE_ACTION_FAV_REMOVE, Bundle.EMPTY))
                .add(SessionCommand(MediaItems.BROWSE_ACTION_SIMILAR, Bundle.EMPTY))
                .build()
            // Live radio: no seeking / ±10s buttons
            val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .remove(Player.COMMAND_SEEK_BACK)
                .remove(Player.COMMAND_SEEK_FORWARD)
                .remove(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                .build()
            CarLog.add("connect ${CarLog.shortPkg(controller.packageName)} (v${controller.controllerVersion})")
            // Car started: continue the radio if it was playing when the car was switched off.
            // (Android Auto connects in compatibility mode, where onPostConnect is never called.)
            if (controller.packageName in CAR_PACKAGES) handler.postDelayed({ maybeResumeForCar() }, 800)
            val isCar = controller.packageName in CAR_PACKAGES
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(playerCommands)
                .setCustomLayout(if (isCar || inCar) ImmutableList.of() else customLayout())
                .build()
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            // Car started: continue the radio if it was playing when the car was switched off.
            if (controller.packageName in CAR_PACKAGES) maybeResumeForCar()
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            CarLog.add(
                "root ${CarLog.shortPkg(browser.packageName)} suggested=${params?.isSuggested} recent=${params?.isRecent} " +
                    "offline=${params?.isOffline} hints=${params?.extras?.keySet()?.joinToString(",")}"
            )
            // Android Auto's "For you" page asks for suggestions: answer with favorites only
            val rootId = if (params?.isSuggested == true) MediaIds.SUGGESTED else MediaIds.ROOT
            val root = MediaItems.folder(this@PlaybackService, rootId, "Airwave", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            val rootParams = LibraryParams.Builder()
                .setSuggested(params?.isSuggested == true)
                .setExtras(MediaItems.rootExtras(this@PlaybackService))
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, rootParams))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val all = childrenOf(parentId)
            val from = (page * pageSize).coerceAtMost(all.size)
            val to = (from + pageSize).coerceAtMost(all.size)
            CarLog.add("list '$parentId' for ${CarLog.shortPkg(browser.packageName)}: ${all.size} items" +
                all.take(3).joinToString(prefix = " [", postfix = if (all.size > 3) ", …]" else "]") { it.mediaMetadata.title.toString() })
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            val parsed = MediaIds.parseStation(mediaId)
            val station = if (parsed != null) stationFor(parsed.first) else null
            if (parsed != null && station != null) {
                LibraryResult.ofItem(MediaItems.browseStation(this@PlaybackService, station, parsed.second, graph.library.isFavorite(station.uuid)), null)
            } else (rootChildren() + exploreChildren()).firstOrNull { it.mediaId == mediaId }?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            val results = searchStations(query)
            session.notifySearchResultChanged(browser, query, results.size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val results = searchStations(query)
            folderCache["search:$query"] = results
            val from = (page * pageSize).coerceAtMost(results.size)
            val to = (from + pageSize).coerceAtMost(results.size)
            // your own stations first under their own heading, then everything else
            val mine = (graph.library.favorites.value + graph.library.recents.value).map { it.uuid }.toHashSet()
            val yours = getString(R.string.your_stations)
            val others = getString(R.string.search_results)
            LibraryResult.ofItemList(
                ImmutableList.copyOf(stationItems(results.subList(from, to), "search:$query") { if (it.uuid in mine) yours else others }),
                params,
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            mediaItems.mapNotNull { item -> resolveRequest(item)?.let { (station, parent) -> resolveItem(station, parent) } }.toMutableList()
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            CarLog.add("play ${mediaItems.firstOrNull()?.mediaId} (${mediaItems.size} items) from ${CarLog.shortPkg(controller.packageName)}")
            if (mediaItems.size == 1) {
                val (station, parent) = resolveRequest(mediaItems[0])
                    ?: throw IllegalArgumentException("Unknown station ${mediaItems[0].mediaId}")
                val (list, index) = expandToPlaylist(station, parent)
                MediaSession.MediaItemsWithStartPosition(resolveAll(list, parent), index, C.TIME_UNSET)
            } else {
                val resolved = mediaItems.mapNotNull { item -> resolveRequest(item)?.let { resolveItem(it.first, it.second) } }
                MediaSession.MediaItemsWithStartPosition(resolved, startIndex.coerceIn(0, maxOf(0, resolved.lastIndex)), C.TIME_UNSET)
            }
        }

        /** Called by Android Auto, the system media controls and Bluetooth "play" when nothing is loaded. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            CarLog.add("resume request from ${CarLog.shortPkg(controller.packageName)}")
            lastSessionPlaylist() ?: throw UnsupportedOperationException("Nothing played yet")
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_TOGGLE_FAVORITE -> {
                    val uuid = player.currentMediaItem?.mediaId?.let { MediaIds.parseStation(it)?.first }
                    graph.library.find(uuid ?: "")?.let { graph.library.toggleFavorite(it) }
                    updateCustomLayout()
                }
                ACTION_SLEEP_TIMER -> setSleepTimer(args.getInt(EXTRA_MINUTES, 0))
                ACTION_SLEEP_CYCLE -> setSleepTimer(if (sleepAt > 0) 0 else 30)
                MediaItems.BROWSE_ACTION_FAV_ADD, MediaItems.BROWSE_ACTION_FAV_REMOVE -> {
                    val uuid = args.getString(MediaItems.ACTION_MEDIA_ITEM_ID)?.let { MediaIds.parseStation(it)?.first }
                    val station = uuid?.let { graph.library.find(it) }
                        ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE))
                    val wantFavorite = customCommand.customAction == MediaItems.BROWSE_ACTION_FAV_ADD
                    if (graph.library.isFavorite(station.uuid) != wantFavorite) graph.library.toggleFavorite(station)
                    updateCustomLayout()
                    session.let { if (it is MediaLibrarySession) it.notifyChildrenChanged(MediaIds.FAVORITES, graph.library.favorites.value.size, null) }
                    return Futures.immediateFuture(
                        SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply {
                            putBoolean(MediaItems.ACTION_RESULT_REFRESH, true)
                            putString(MediaItems.ACTION_RESULT_MESSAGE, getString(if (wantFavorite) R.string.added_to_favorites else R.string.removed_from_favorites))
                        })
                    )
                }
                MediaItems.BROWSE_ACTION_SIMILAR -> {
                    val uuid = args.getString(MediaItems.ACTION_MEDIA_ITEM_ID)?.let { MediaIds.parseStation(it)?.first }
                    val tag = uuid?.let { graph.library.find(it) }?.tagList?.firstOrNull()
                        ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE))
                    return Futures.immediateFuture(
                        SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply {
                            putString(MediaItems.ACTION_RESULT_BROWSE_NODE, MediaIds.GENRE_PREFIX + tag.lowercase())
                        })
                    )
                }
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    /** Media ID → station (+ the folder it was picked from). Handles voice search ("play jazz on Airwave"). */
    private suspend fun resolveRequest(item: MediaItem): Pair<Station, String>? {
        MediaIds.parseStation(item.mediaId)?.let { (uuid, parent) ->
            return stationFor(uuid)?.let { it to parent }
        }
        val query = item.requestMetadata.searchQuery?.toString()
        if (!query.isNullOrBlank()) {
            return searchStations(query).firstOrNull()?.let { it to "search:$query" }
        }
        if (item.mediaId.isEmpty() && query != null) {
            // empty voice query ("play Airwave"): last station
            return graph.library.lastStation?.let { it to "" }
        }
        return null
    }

    // ---------------------------------------------------------------------------------------------
    // Favorite button & sleep timer
    // ---------------------------------------------------------------------------------------------

    private fun customLayout(): ImmutableList<CommandButton> {
        val uuid = player.currentMediaItem?.mediaId?.let { MediaIds.parseStation(it)?.first }
        val fav = uuid != null && graph.library.isFavorite(uuid)
        @Suppress("DEPRECATION")
        val button = CommandButton.Builder()
            .setDisplayName(getString(if (fav) R.string.remove_favorite else R.string.add_favorite))
            .setIconResId(if (fav) R.drawable.ic_heart else R.drawable.ic_heart_outline)
            .setSessionCommand(CMD_TOGGLE_FAVORITE)
            .build()
        val sleeping = sleepAt > 0
        @Suppress("DEPRECATION")
        val sleep = CommandButton.Builder()
            .setDisplayName(getString(if (sleeping) R.string.turn_off else R.string.sleep_timer_30))
            .setIconResId(if (sleeping) R.drawable.ic_sleep_on else R.drawable.ic_sleep)
            .setSessionCommand(CMD_SLEEP_CYCLE)
            .build()
        return ImmutableList.of(button, sleep)
    }

    private fun updateCustomLayout() {
        if (!::session.isInitialized) return
        // Android Auto shows only play/pause and previous/next; the phone keeps heart and sleep timer
        session.setCustomLayout(if (inCar) ImmutableList.of() else customLayout())
    }

    private fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleepAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        publishSleep()
        if (minutes <= 0) return
        sleepJob = scope.launch {
            delay(minutes * 60_000L - 15_000L)
            // gentle 15 s fade-out
            for (step in 15 downTo 1) {
                player.volume = step / 15f
                delay(1_000)
            }
            player.pause()
            player.volume = 1f
            sleepAt = 0L
            publishSleep()
        }
    }

    private fun publishSleep() {
        updateCustomLayout()
        session.setSessionExtras(Bundle().apply { putLong(EXTRA_SLEEP_AT, sleepAt) })
    }

    companion object {
        private const val TAG = "PlaybackService"
        private const val MAX_QUEUE = 100
        private const val CAR_PAUSE_WINDOW_MS = 20_000L

        const val ACTION_TOGGLE_FAVORITE = "airwave.TOGGLE_FAVORITE"
        const val ACTION_SLEEP_TIMER = "airwave.SLEEP_TIMER"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_SLEEP_AT = "sleep_at"

        val CMD_TOGGLE_FAVORITE = SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)
        val CMD_SLEEP_TIMER = SessionCommand(ACTION_SLEEP_TIMER, Bundle.EMPTY)
        const val ACTION_SLEEP_CYCLE = "airwave.SLEEP_CYCLE"
        val CMD_SLEEP_CYCLE = SessionCommand(ACTION_SLEEP_CYCLE, Bundle.EMPTY)

        private val CAR_PACKAGES = setOf(
            "com.google.android.projection.gearhead", // Android Auto
            "com.google.android.carassistant",
            "com.google.android.apps.automotive.media", // Android Automotive OS
        )

        /** Genres shown in the car (tag on radio-browser → label). */
        val CAR_GENRES = listOf(
            "pop" to R.string.genre_pop, "rock" to R.string.genre_rock, "news" to R.string.genre_news,
            "dance" to R.string.genre_dance, "hits" to R.string.genre_hits, "jazz" to R.string.genre_jazz,
            "classical" to R.string.genre_classical, "electronic" to R.string.genre_electronic,
            "hip hop" to R.string.genre_hiphop, "80s" to R.string.genre_80s, "90s" to R.string.genre_90s,
            "oldies" to R.string.genre_oldies, "chillout" to R.string.genre_chillout, "lounge" to R.string.genre_lounge,
            "talk" to R.string.genre_talk, "sports" to R.string.genre_sports, "country" to R.string.genre_country,
            "latin" to R.string.genre_latin, "reggae" to R.string.genre_reggae, "metal" to R.string.genre_metal,
            "soul" to R.string.genre_soul, "blues" to R.string.genre_blues, "ambient" to R.string.genre_ambient,
            "indie" to R.string.genre_indie,
        )
    }
}
