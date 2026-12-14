package com.andreiculeva.airwave.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * "Connection buffer": when enabled, playback starts only after [bufferSeconds] of audio has been
 * downloaded. The radio then plays that far behind live and keeps the reserve, so short dead zones
 * (tunnels, weak signal) don't interrupt the music. Reads the setting live, so changes apply at the next start.
 */
@OptIn(UnstableApi::class)
class BufferAheadLoadControl(
    private val bufferSeconds: () -> Int,
) : DefaultLoadControl(
    androidx.media3.exoplayer.upstream.DefaultAllocator(/* trimOnReset = */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    // keep loading up to 3 minutes ahead (only possible when playing behind live)
    /* minBufferMs = */ 150_000,
    /* maxBufferMs = */ 180_000,
    /* bufferForPlaybackMs = */ 1_500,
    /* bufferForPlaybackAfterRebufferMs = */ 4_000,
    /* targetBufferBytes = */ C.LENGTH_UNSET,
    /* prioritizeTimeOverSizeThresholds = */ true,
    /* backBufferDurationMs = */ 0,
    /* retainBackBufferFromKeyframe = */ false,
) {

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val target = bufferSeconds()
        if (target <= 0) return super.shouldStartPlayback(parameters)
        // after a dropout, don't make the listener wait the full amount again
        val needed = if (parameters.rebuffering) minOf(target, 15) else target
        return parameters.bufferedDurationUs >= needed * 1_000_000L
    }
}

/** With a buffer, keep retrying quietly (up to every 5 s) while the reserve plays, instead of failing. */
@OptIn(UnstableApi::class)
class PatientLoadErrorPolicy(private val bufferSeconds: () -> Int) : DefaultLoadErrorHandlingPolicy(6) {
    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (bufferSeconds() > 0) Int.MAX_VALUE else super.getMinimumLoadableRetryCount(dataType)

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val base = super.getRetryDelayMsFor(loadErrorInfo)
        if (base == C.TIME_UNSET || bufferSeconds() <= 0) return base
        return minOf(1_000L * loadErrorInfo.errorCount, 5_000L)
    }
}
