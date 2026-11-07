package com.atube

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest

/** A part of a video (ms) and what SponsorBlock says it is: `action` skip, mute, full (the whole video), poi (a moment), chapter. */
data class Segment(val start: Long, val end: Long, val category: String, val action: String = "skip", val title: String? = null)

/** SponsorBlock's categories, with the colors its own extension uses on the seek bar. */
data class SbCategory(val label: String, val color: Color)

val SB_CATEGORIES = linkedMapOf(
    "sponsor" to SbCategory("Sponsor", Color(0xFF00D400)),
    "selfpromo" to SbCategory("Self-promotion", Color(0xFFFFFF00)),
    "interaction" to SbCategory("Like/subscribe reminder", Color(0xFFCC00FF)),
    "intro" to SbCategory("Intro", Color(0xFF00FFFF)),
    "outro" to SbCategory("Endcards", Color(0xFF0202ED)),
    "preview" to SbCategory("Preview/recap", Color(0xFF008FD6)),
    "hook" to SbCategory("Hook/greetings", Color(0xFF395699)),
    "music_offtopic" to SbCategory("Non-music part", Color(0xFFFF9900)),
    "filler" to SbCategory("Tangents/jokes", Color(0xFF7300FF)),
    "poi_highlight" to SbCategory("Highlight", Color(0xFFFF1684)),
    "exclusive_access" to SbCategory("Exclusive access", Color(0xFF008A5C)),
    "chapter" to SbCategory("Chapters from viewers", Color(0xFFFFD679)),
)

/** Categories that mark a moment, the whole video or chapters: they show or not, but never skip. */
val SB_MARKS = setOf("poi_highlight", "exclusive_access", "chapter")

/**
 * What to do with a category (Settings › SponsorBlock): the choice made, else skip for the ones skipped before 0.14
 * (`skipped`, the old setting) and show for the rest, as a colored part with a Skip button.
 */
fun sbChoice(cat: String, skipped: Set<String>, chosen: Set<String>): String =
    chosen.firstOrNull { it.startsWith("$cat=") }?.substringAfter('=') ?: if (cat in skipped && cat !in SB_MARKS) "skip" else "show"

fun sbChoice(cat: String) = App.prefs.let { sbChoice(cat, it.sbCategories, it.sbActions) }

/** The categories cut out of downloads, and skipped: the ones set to Skip. */
fun sbSkipped(): Set<String> = SB_CATEGORIES.keys.filter { it !in SB_MARKS && sbChoice(it) == "skip" }.toSet()

/**
 * What a segment does with its category's choice: skip, mute, show, highlight (a moment to jump to), chapter, label
 * (the whole video), or null. SponsorBlock's mute segments are never skipped.
 */
fun actionFor(seg: Segment, choice: String): String? = when {
    choice == "off" -> null
    seg.action == "poi" -> "highlight"
    seg.action == "chapter" -> "chapter"
    seg.action == "full" -> "label"
    seg.action == "mute" -> if (choice == "show") "show" else "mute"
    else -> choice
}
val SB_DEFAULT = setOf("sponsor", "selfpromo", "interaction")

/** Only the first 4 hex chars of sha256(videoId) leave the phone; the server answers for every video sharing them. */
fun sbPrefix(videoId: String): String =
    MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray()).joinToString("") { "%02x".format(it) }.take(4)

/** This video's segments (ms) from a hash-prefix response, in the wanted categories, with their action, sorted by start. */
fun sbSegments(json: String, videoId: String, categories: Set<String>): List<Segment> =
    ObjectMapper().readTree(json).filter { it.path("videoID").asText() == videoId }
        .flatMap { it.path("segments") }
        .filter { it.path("category").asText() in categories }
        .map { s ->
            val (a, b) = s.path("segment").let { it[0].asDouble() to it[1].asDouble() }
            Segment((a * 1000).toLong(), (b * 1000).toLong(), s.path("category").asText(), s.path("actionType").asText("skip"), s.path("description").textValue()?.ifBlank { null })
        }
        .sortedBy { it.start }

suspend fun sponsorSegments(videoId: String, categories: Set<String>): List<Segment> = withContext(Dispatchers.IO) {
    val cats = URLEncoder.encode(categories.joinToString(",", "[", "]") { "\"$it\"" }, "UTF-8")
    val types = URLEncoder.encode("""["skip","mute","full","poi","chapter"]""", "UTF-8")
    val req = Request.Builder().url("https://sponsor.ajay.app/api/skipSegments/${sbPrefix(videoId)}?categories=$cats&actionTypes=$types").build()
    http.newCall(req).execute().use { r ->
        when {
            r.code == 404 -> emptyList() // nothing submitted for this prefix
            !r.isSuccessful -> error("SponsorBlock HTTP ${r.code}")
            else -> sbSegments(r.body!!.string(), videoId, categories)
        }
    }
}

// ---- DeArrow: community titles and thumbnails, from the SponsorBlock team ------------------------

/** A video's DeArrow branding: a better title and a thumbnail time (seconds), each when the community gave one. */
data class Branding(val title: String?, val thumbAt: Double?)

/** DeArrow marks words to keep as typed with ">"; the mark isn't shown (its own cleanUnformattedTitle). */
fun cleanTitle(t: String): String = t.replace(Regex("""(^|\s)>(\S)"""), "$1$2").trim()

/**
 * DeArrow's own rule (dataFetching.ts): the first title and the first thumbnail, unless voted below 0 and not
 * locked. One marked `original` means YouTube's own is the right one, so it stays.
 */
fun dearrowBranding(json: String, videoId: String): Branding? {
    val n = ObjectMapper().readTree(json).path(videoId).takeIf { it.isObject } ?: return null
    fun first(key: String) = n.path(key).firstOrNull()
        ?.takeIf { it.path("locked").asBoolean() || it.path("votes").asInt() >= 0 }
        ?.takeIf { !it.path("original").asBoolean() }
    return Branding(
        first("titles")?.path("title")?.asText()?.let(::cleanTitle)?.ifBlank { null },
        first("thumbnails")?.path("timestamp")?.takeIf { it.isNumber }?.asDouble(),
    )
}

fun dearrowThumb(videoId: String, at: Double) = "https://dearrow-thumb.ajay.app/api/v1/getThumbnail?videoID=$videoId&time=$at"

/** Branding per video, asked once per video by the same 4-character hash prefix as SponsorBlock. */
object Dearrow {
    val brands = mutableStateMapOf<String, Branding>()
    private val asked = HashSet<String>()

    fun want(id: String) {
        if (!asked.add(id)) return
        App.scope.launch {
            val b = runCatching {
                withContext(Dispatchers.IO) {
                    http.newCall(Request.Builder().url("https://sponsor.ajay.app/api/branding/${sbPrefix(id)}").build()).execute().use { r ->
                        if (r.isSuccessful) dearrowBranding(r.body!!.string(), id) else null
                    }
                }
            }.getOrNull()
            if (b != null) brands[id] = b
        }
    }
}

// ---- Return YouTube Dislike --------------------------------------------------------------------

/** The dislike count in a votes response: an estimate from the extension's users and archived counts. */
fun rydDislikes(json: String): Long? = ObjectMapper().readTree(json).path("dislikes").takeIf { it.isNumber }?.asLong()

/** Sends the video id to returnyoutubedislikeapi.com, so it is off unless turned on in Settings. */
suspend fun dislikes(videoId: String): Long? = withContext(Dispatchers.IO) {
    http.newCall(Request.Builder().url("https://returnyoutubedislikeapi.com/votes?videoId=$videoId").build()).execute().use { r ->
        if (r.isSuccessful) rydDislikes(r.body!!.string()) else null
    }
}

// ---- whole-video labels ---------------------------------------------------------------------------

/** A hash-prefix answer of /api/videoLabels: each video's label (its first full-video category). */
fun sbLabels(json: String): Map<String, String> =
    ObjectMapper().readTree(json).associate { it.path("videoID").asText() to it.path("segments").firstOrNull()?.path("category")?.asText().orEmpty() }
        .filterValues { it.isNotEmpty() }

/**
 * SponsorBlock's whole-video labels (sponsored, self-promotion, exclusive access) for the cards: asked once per hash
 * prefix (only 4 characters of the id's hash leave the phone), like DeArrow's.
 */
object Labels {
    val of = mutableStateMapOf<String, String>()
    private val asked = HashSet<String>()

    suspend fun want(id: String) {
        val p = sbPrefix(id)
        if (!asked.add(p)) return
        runCatching {
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url("https://sponsor.ajay.app/api/videoLabels/$p").build()).execute().use { r ->
                    if (r.isSuccessful) sbLabels(r.body!!.string()) else emptyMap()
                }
            }
        }.onSuccess { of.putAll(it) }.onFailure { asked.remove(p) }
    }
}
