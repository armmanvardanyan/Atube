package com.atube

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.io.IOException
import kotlin.math.abs

/**
 * The artist and song a music video's title names, the way LRCLIB knows them: "Artist - Song (Official Video)" →
 * ("Artist", "Song"). Without a dash the channel is the artist ("Artist - Topic", "ArtistVEVO"). Null when unclear.
 */
fun songOf(title: String, uploader: String?): Pair<String, String>? {
    val clean = title
        .replace(Regex("""\s*[(\[][^)\]]*\b(official|lyrics?|audio|video|visuali[sz]er|hd|hq|4k|remaster(ed)?|live|mv)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(ft|feat)\.?\s.*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""["“”]"""), "")
        .trim()
    val parts = clean.split(Regex("""\s+[-–—]\s+"""), limit = 2)
    val channel = uploader?.replace(Regex("""\s*-\s*Topic$"""), "")?.replace(Regex("""\s*VEVO$""", RegexOption.IGNORE_CASE), "")?.trim()
    val song = if (parts.size == 2) parts[0].trim() to parts[1].trim() else channel?.let { it to clean } ?: return null
    return song.takeIf { it.first.isNotBlank() && it.second.isNotBlank() }
}

/**
 * LRC lyrics as timed lines: "[01:02.34] words" (a line can carry several times, for a repeated chorus), shifted by
 * an "[offset:ms]" tag (+ shows them sooner). Each line lasts until the next one; empty lines (pauses) end the one
 * before but aren't shown.
 */
fun parseLrc(lrc: String): List<Sentence> {
    val offset = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE).find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val stamp = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    val timed = mutableListOf<Pair<Long, String>>()
    lrc.lineSequence().forEach { line ->
        val stamps = stamp.findAll(line).toList()
        if (stamps.isEmpty()) return@forEach
        val text = line.substring(stamps.last().range.last + 1).trim()
        stamps.forEach { m ->
            val (mm, ss, frac) = m.destructured
            val ms = mm.toLong() * 60_000 + ss.toLong() * 1000 + (frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L)
            timed += (ms - offset).coerceAtLeast(0) to text
        }
    }
    val sorted = timed.sortedBy { it.first }
    return sorted.mapIndexedNotNull { i, (start, text) ->
        text.takeIf { it.isNotBlank() }?.let { Sentence(start, sorted.getOrNull(i + 1)?.first ?: (start + 5000), it) }
    }
}

/** LRCLIB takes anyone's uploads, and some are junk (2026-10-26, Rick Astley's exact match: "[00:00.00]probe"); real lyrics have a few lines. */
fun realLyrics(text: String?): Boolean = (text?.lines()?.count { it.isNotBlank() } ?: 0) >= 5

/**
 * Lyrics for music videos from LRCLIB (free, no key; it asks apps to say who they are, and throttles when busy).
 * Asked only when the user opens them (or keeps them on the video), and kept a week per video, misses too.
 */
object Lyrics {
    /** What LRCLIB has: synced lines, or only the plain text. */
    class Found(val synced: List<Sentence>, val plain: String?, val lrc: String?) {
        val isEmpty get() = synced.isEmpty() && plain.isNullOrBlank()
    }

    /** The open video's lyrics (its id and them), for the lines over the video. */
    var shown by mutableStateOf<Pair<String, Found>?>(null)

    private const val WEEK = 7 * 24 * 3_600_000L

    suspend fun find(info: StreamInfo): Found? {
        val dir = File(App.instance.cacheDir, "lyrics").apply { mkdirs() }
        val cached = File(dir, "${info.id}.json")
        val m = ObjectMapper()
        runCatching { m.readTree(cached) }.getOrNull()?.takeIf { System.currentTimeMillis() - it.path("at").asLong() < WEEK }?.let { c ->
            return foundOf(c.path("synced").textValue(), c.path("plain").textValue())?.also { shown = info.id to it }
        }
        val (artist, track) = songOf(info.name, info.uploaderName) ?: return null
        val hit = io { lookup(artist, track, info.duration) }
        cached.writeText(m.writeValueAsString(m.createObjectNode().put("at", System.currentTimeMillis())
            .put("synced", hit?.path("syncedLyrics")?.textValue()).put("plain", hit?.path("plainLyrics")?.textValue())))
        return foundOf(hit?.path("syncedLyrics")?.textValue(), hit?.path("plainLyrics")?.textValue())?.also { shown = info.id to it }
    }

    private fun foundOf(synced: String?, plain: String?): Found? {
        val s = synced?.takeIf(::realLyrics)
        return Found(s?.let(::parseLrc).orEmpty(), plain?.takeIf(::realLyrics), s).takeIf { !it.isEmpty }
    }

    /** /api/get by artist, song and length (±2 s); else /api/search, the nearest length within 3 s, synced first. Junk is passed over. */
    internal suspend fun lookup(artist: String, track: String, durationSec: Long): JsonNode? {
        val get = "https://lrclib.net/api/get".toHttpUrl().newBuilder().addQueryParameter("artist_name", artist).addQueryParameter("track_name", track)
            .apply { if (durationSec > 0) addQueryParameter("duration", "$durationSec") }.build()
        fun JsonNode.real() = realLyrics(path("syncedLyrics").textValue()) || realLyrics(path("plainLyrics").textValue())
        call(get.toString())?.takeIf { it.real() }?.let { return it }
        val search = "https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("q", "$artist $track").build()
        val found = call(search.toString())?.toList().orEmpty()
        val near = found.filter { it.real() && (durationSec <= 0 || abs(it.path("duration").asDouble() - durationSec) <= 3) }
            .sortedBy { abs(it.path("duration").asDouble() - durationSec) }
        return near.firstOrNull { realLyrics(it.path("syncedLyrics").textValue()) } ?: near.firstOrNull()
    }

    /** One LRCLIB call; null on 404; once more after a 503 (it's busy). */
    private suspend fun call(url: String): JsonNode? {
        repeat(2) { attempt ->
            val req = Request.Builder().url(url).header("User-Agent", "Atube/${BuildConfig.VERSION_NAME} (Android)").build()
            http.newCall(req).execute().use { r ->
                when {
                    r.code == 404 -> return null
                    r.code == 503 && attempt == 0 -> { delay(((r.header("Retry-After")?.toLongOrNull() ?: 1) * 1000).coerceAtMost(5000)); return@repeat }
                    !r.isSuccessful -> throw IOException("Lyrics: HTTP ${r.code}")
                    else -> return ObjectMapper().readTree(r.body!!.string())
                }
            }
        }
        throw IOException("Lyrics: LRCLIB is busy")
    }
}
