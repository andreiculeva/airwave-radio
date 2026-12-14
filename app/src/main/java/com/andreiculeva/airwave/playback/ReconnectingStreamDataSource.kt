package com.andreiculeva.airwave.playback

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

/**
 * Plays an endless Icecast/Shoutcast stream as one continuous byte stream that survives dropouts:
 * when the connection breaks (tunnel, weak signal, cell handover) it quietly reconnects in the
 * background while the player keeps playing what is already buffered. Also strips the in-stream
 * ICY metadata itself and reports song titles through [onStreamTitle].
 *
 * Anything that isn't a live stream (HLS playlists and segments, files, ranged requests) goes
 * straight to a normal OkHttp data source.
 */
@OptIn(UnstableApi::class)
class ReconnectingStreamDataSource(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val passthrough: DataSource,
    private val onStreamTitle: (String) -> Unit,
) : BaseDataSource(/* isNetwork = */ true) {

    @Volatile private var closed = false
    @Volatile private var currentCall: Call? = null
    private var usingPassthrough = false
    private var spec: DataSpec? = null
    private var response: Response? = null
    private var input: InputStream? = null
    private var headers: Map<String, List<String>> = emptyMap()
    private var live = false
    private var metaInt = 0
    private var untilMeta = 0
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        closed = false
        val scheme = dataSpec.uri.scheme?.lowercase()
        val path = dataSpec.uri.path?.lowercase().orEmpty()
        val plain = (scheme != "http" && scheme != "https") ||
            dataSpec.position != 0L ||
            dataSpec.length != C.LENGTH_UNSET.toLong() ||
            path.endsWith(".m3u8") || path.endsWith(".ts") || path.endsWith(".m4s")
        if (plain) {
            usingPassthrough = true
            return passthrough.open(dataSpec)
        }
        usingPassthrough = false
        spec = dataSpec
        transferInitializing(dataSpec)
        connect(dataSpec)
        if (!live) {
            // a normal file or segment: hand it over untouched
            closeConnection()
            usingPassthrough = true
            return passthrough.open(dataSpec)
        }
        opened = true
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (usingPassthrough) return passthrough.read(buffer, offset, length)
        if (length == 0) return 0
        while (true) {
            if (closed) throw InterruptedIOException("closed")
            try {
                val n = readAudio(buffer, offset, length)
                if (n < 0) { reconnect("end of stream"); continue }
                if (n > 0) bytesTransferred(n)
                return n
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                if (closed) throw e
                reconnect(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun readAudio(buffer: ByteArray, offset: Int, length: Int): Int {
        val stream = input ?: return -1
        if (metaInt > 0 && untilMeta == 0) {
            readMetadataBlock(stream)
            untilMeta = metaInt
        }
        val toRead = if (metaInt > 0) minOf(length, untilMeta) else length
        val n = stream.read(buffer, offset, toRead)
        if (n > 0 && metaInt > 0) untilMeta -= n
        return n
    }

    private fun readMetadataBlock(stream: InputStream) {
        val lengthByte = stream.read()
        if (lengthByte < 0) throw EOFException("stream ended in metadata")
        val size = lengthByte * 16
        if (size == 0) return
        val meta = ByteArray(size)
        var got = 0
        while (got < size) {
            val r = stream.read(meta, got, size - got)
            if (r < 0) throw EOFException("stream ended in metadata")
            got += r
        }
        val text = String(meta, Charsets.UTF_8).trimEnd('\u0000')
        TITLE.find(text)?.groupValues?.get(1)?.let { title ->
            runCatching { onStreamTitle(title) }
        }
    }

    private fun connect(dataSpec: DataSpec) {
        val builder = Request.Builder()
            .url(dataSpec.uri.toString())
            .header("User-Agent", userAgent)
            .header("Icy-MetaData", "1")
        dataSpec.httpRequestHeaders.forEach { (k, v) -> if (!k.equals("Icy-MetaData", ignoreCase = true)) builder.header(k, v) }
        val call = client.newCall(builder.build())
        currentCall = call
        val resp = call.execute()
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            throw IOException("HTTP $code")
        }
        val body = resp.body ?: run { resp.close(); throw IOException("empty response") }
        response = resp
        input = body.byteStream()
        val h = resp.headers
        metaInt = h["icy-metaint"]?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 0
        untilMeta = metaInt
        headers = h.toMultimap().filterKeys { !it.equals("icy-metaint", ignoreCase = true) }
        val isRadioServer = h.names().any { it.lowercase().startsWith("icy-") } ||
            (h["server"] ?: "").contains("cast", ignoreCase = true)
        live = body.contentLength() < 0 && isRadioServer
    }

    /** Reconnects with back-off (1 s, 2 s … 5 s) for up to ~10 minutes, while the buffer keeps playing. */
    private fun reconnect(reason: String) {
        val dataSpec = spec ?: throw IOException("not open")
        Log.i(TAG, "Stream interrupted ($reason), reconnecting in the background")
        CarLog.add("stream interrupted ($reason): reconnecting")
        closeConnection()
        var attempt = 0
        while (true) {
            if (closed || Thread.currentThread().isInterrupted) throw InterruptedIOException("closed")
            if (attempt > 0) {
                try { Thread.sleep(minOf(1_000L * attempt, 5_000L)) } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt(); throw InterruptedIOException("interrupted")
                }
            }
            try {
                connect(dataSpec)
                if (!live) throw IOException("stream no longer live")
                CarLog.add("stream reconnected after ${attempt + 1} attempt(s)")
                return
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                closeConnection()
                attempt++
                if (attempt >= MAX_ATTEMPTS) throw e
            }
        }
    }

    private fun closeConnection() {
        runCatching { input?.close() }
        runCatching { response?.close() }
        input = null
        response = null
    }

    override fun getUri(): Uri? = if (usingPassthrough) passthrough.uri else spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (usingPassthrough) passthrough.responseHeaders else headers

    override fun close() {
        closed = true
        currentCall?.cancel()
        if (usingPassthrough) {
            usingPassthrough = false
            passthrough.close()
            return
        }
        closeConnection()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(
        private val client: OkHttpClient,
        private val userAgent: String,
        private val onStreamTitle: (String) -> Unit,
    ) : DataSource.Factory {
        private val okHttp = OkHttpDataSource.Factory(client).setUserAgent(userAgent)
        override fun createDataSource(): DataSource =
            ReconnectingStreamDataSource(client, userAgent, okHttp.createDataSource(), onStreamTitle)
    }

    companion object {
        private const val TAG = "ReconnectingStream"
        private const val MAX_ATTEMPTS = 130 // about 10 minutes
        private val TITLE = Regex("StreamTitle='(.*?)';", RegexOption.DOT_MATCHES_ALL)
    }
}
