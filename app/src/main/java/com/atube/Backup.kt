@file:OptIn(UnstableApi::class)

package com.atube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * The backup player: when NewPipe can't get a video's streams, yt-dlp (the downloads' engine, with its own JS
 * runtime) finds them, and they play from here. Settings › Advanced; on by default.
 * ponytail: no quality menu, captions or chapters in backup mode.
 */

/** A stream yt-dlp found: its address, the headers that must go with it, and whether it's HLS (live). */
data class BackupStream(val url: String, val headers: Map<String, String>, val hls: Boolean)

/** One of yt-dlp's formats as far as playing goes. */
data class Fmt(val url: String?, val manifestUrl: String?, val headers: Map<String, String>?)

/** The formats to play: yt-dlp's picked pair (video + audio), else the single format it picked. */
fun pickBackup(requested: List<Fmt>, whole: Fmt): List<BackupStream> =
    requested.ifEmpty { listOf(whole) }.mapNotNull { f ->
        val u = f.url ?: return@mapNotNull null
        BackupStream(u, f.headers.orEmpty(), hls = "m3u8" in u || f.manifestUrl?.contains("m3u8") == true)
    }

/** Whether the backup is worth a try after `message`: not for what yt-dlp can't play either (age checks, private or members-only videos). */
fun backupWorth(message: String?): Boolean {
    val m = message.orEmpty().lowercase()
    return listOf("age", "private", "members", "removed", "terminated", "copyright", "not available in your country").none { it in m }
}

/** How much the next range asks for: `chunk`, or what's left before the read's end or the stream's. */
fun rangeLength(pos: Long, end: Long?, total: Long?, chunk: Long): Long = listOfNotNull(end, total).minOrNull()?.let { minOf(chunk, it - pos) } ?: chunk

/** The whole length in a ranged answer ("bytes 0-9/100" → 100); null when it doesn't say ("*"). */
fun totalOf(contentRange: String?): Long? = contentRange?.substringAfterLast('/')?.toLongOrNull()

/** The app's client without the googlevideo User-Agent interceptor: yt-dlp's own headers must reach the server as they are. */
val httpPlain: OkHttpClient by lazy { OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build() }

/**
 * A progressive stream read in bounded ranges (`chunk` bytes each, a request of its own), like `dash()`:
 * googlevideo throttles open-ended ranges (measured 4 against 172 Mbit/s, NonTube 2026-09-29).
 */
class Chunked(private val upstream: DataSource, private val chunk: Long = 10L shl 20) : DataSource {
    private lateinit var spec: DataSpec
    private var pos = 0L
    private var end = C.LENGTH_UNSET.toLong()
    private var left = 0L
    private var total: Long? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        pos = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else dataSpec.position + dataSpec.length
        next()
        return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else total?.let { it - dataSpec.position } ?: C.LENGTH_UNSET.toLong()
    }

    /** The next range from `pos`: `chunk` bytes, or less at the end. */
    private fun next() {
        if (opened) upstream.close()
        val len = rangeLength(pos, end.takeIf { it != C.LENGTH_UNSET.toLong() }, total, chunk)
        val n = upstream.open(spec.subrange(pos - spec.position, len))
        opened = true
        left = if (n != C.LENGTH_UNSET.toLong()) n else len
        if (total == null) total = totalOf(upstream.responseHeaders["Content-Range"]?.firstOrNull() ?: upstream.responseHeaders["content-range"]?.firstOrNull())
    }

    private fun atEnd() = (end != C.LENGTH_UNSET.toLong() && pos >= end) || total?.let { pos >= it } == true

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (atEnd()) return C.RESULT_END_OF_INPUT
        if (left <= 0) next()
        val r = upstream.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (r == C.RESULT_END_OF_INPUT) {
            // the range ended short: the stream did (a server that doesn't say its length)
            if (total == null || atEnd()) return C.RESULT_END_OF_INPUT
            left = 0
            return read(buffer, offset, length)
        }
        pos += r
        left -= r
        return r
    }

    override fun close() {
        if (opened) upstream.close()
        opened = false
    }

    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)
}

/** yt-dlp's streams as one source: HLS as it is, progressive ones through Chunked, video and audio merged. */
fun backupSource(streams: List<BackupStream>, meta: MediaMetadata, id: String): MediaSource {
    val sources = streams.map { s ->
        val http = OkHttpDataSource.Factory(httpPlain).setDefaultRequestProperties(s.headers)
        val item = MediaItem.Builder().setUri(s.url).setMediaId(id).setMediaMetadata(meta).build()
        if (s.hls) HlsMediaSource.Factory(http).createMediaSource(item)
        else ProgressiveMediaSource.Factory { Chunked(http.createDataSource()) }.createMediaSource(item)
    }
    return if (sources.size == 1) sources[0] else MergingMediaSource(*sources.toTypedArray())
}
