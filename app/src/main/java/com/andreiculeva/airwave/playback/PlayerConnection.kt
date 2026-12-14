package com.andreiculeva.airwave.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Station
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayerUiState(
    val station: Station? = null,
    val isPlaying: Boolean = false,
    val wantsToPlay: Boolean = false,
    val isBuffering: Boolean = false,
    val isReconnecting: Boolean = false,
    val streamTitle: String? = null,
    val sleepAt: Long = 0L,
    val hasQueue: Boolean = false,
    /** Seconds of audio downloaded ahead of what you hear. */
    val bufferedSeconds: Int = 0,
)

/** App-side handle to the [PlaybackService] through a Media3 [MediaController]. */
class PlayerConnection(private val context: Context) {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) = refresh()
                override fun onDisconnected(controller: MediaController) {
                    this@PlayerConnection.controller = null
                    controllerFuture = null
                }
            })
            .buildAsync()
        controllerFuture = future
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: run { controllerFuture = null; return@addListener }
            controller = c
            c.addListener(listener)
            refresh()
            pending.toList().forEach { it(c) }
            pending.clear()
        }, MoreExecutors.directExecutor())
    }

    private fun withController(action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) action(c) else { pending += action; connect() }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    private fun refresh() {
        val c = controller ?: return
        val uuid = c.currentMediaItem?.mediaId?.let { MediaIds.parseStation(it)?.first }
        val station = uuid?.let { AirwaveApp.graph.library.find(it) }
        val title = c.mediaMetadata.title?.toString()
        val wants = c.playWhenReady
        _state.value = PlayerUiState(
            station = station,
            isPlaying = c.isPlaying,
            wantsToPlay = wants,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            isReconnecting = wants && c.playerError != null,
            streamTitle = title?.takeIf { station != null && !it.equals(station.name, ignoreCase = true) },
            sleepAt = c.sessionExtras.getLong(PlaybackService.EXTRA_SLEEP_AT, 0L),
            hasQueue = c.mediaItemCount > 1,
            bufferedSeconds = ((c.totalBufferedDuration) / 1000).toInt().coerceAtLeast(0),
        )
        ensureTicker()
    }

    // the buffer level isn't reported as an event, so refresh it every second while playing
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private var ticking = false
    private val tick = object : Runnable {
        override fun run() {
            val c = controller
            if (c == null || !c.playWhenReady) { ticking = false; return }
            refresh()
            ticker.postDelayed(this, 1000)
        }
    }
    private fun ensureTicker() {
        if (!ticking && controller?.playWhenReady == true) { ticking = true; ticker.postDelayed(tick, 1000) }
    }

    /** Plays [station]; [queue] (the list it was picked from) makes next/previous switch stations. */
    fun play(station: Station, queue: List<Station> = emptyList()) {
        val lib = AirwaveApp.graph.library
        lib.remember(station)
        lib.remember(queue)
        withController { c ->
            if (c.currentMediaItem?.mediaId?.let { MediaIds.parseStation(it)?.first } == station.uuid) {
                if (!c.playWhenReady) c.play()
                return@withController
            }
            if (queue.size > 1 && queue.any { it.uuid == station.uuid }) {
                val list = queue.take(100)
                val items = list.map { MediaItem.Builder().setMediaId(MediaIds.station(it.uuid)).build() }
                c.setMediaItems(items, list.indexOfFirst { it.uuid == station.uuid }, C.TIME_UNSET)
            } else {
                c.setMediaItem(MediaItem.Builder().setMediaId(MediaIds.station(station.uuid)).build())
            }
            c.prepare()
            c.play()
        }
    }

    fun togglePlay() = withController { c ->
        if (c.playWhenReady) c.pause()
        else {
            if (c.mediaItemCount == 0) {
                AirwaveApp.graph.library.lastStation?.let { play(it) }
                return@withController
            }
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun stop() = withController { it.pause() }

    fun next() = withController { c ->
        if (c.hasNextMediaItem()) c.seekToNextMediaItem() else if (c.mediaItemCount > 1) c.seekTo(0, C.TIME_UNSET)
        c.play()
    }

    fun previous() = withController { c ->
        if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem() else if (c.mediaItemCount > 1) c.seekTo(c.mediaItemCount - 1, C.TIME_UNSET)
        c.play()
    }

    fun setSleepTimer(minutes: Int) = withController { c ->
        c.sendCustomCommand(
            SessionCommand(PlaybackService.ACTION_SLEEP_TIMER, Bundle.EMPTY),
            Bundle().apply { putInt(PlaybackService.EXTRA_MINUTES, minutes) },
        )
    }

    /** Resume the last station if nothing is playing (used for "resume on launch"). */
    fun resumeLastIfIdle() = withController { c ->
        if (!c.playWhenReady) AirwaveApp.graph.library.lastStation?.let { play(it) }
    }
}
