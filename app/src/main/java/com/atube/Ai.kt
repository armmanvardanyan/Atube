package com.atube

import java.util.concurrent.TimeUnit
import java.io.InterruptedIOException
import com.fasterxml.jackson.databind.node.ObjectNode
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import java.io.IOException
import java.util.Locale

// ---- captions as text (pure, unit-tested) ------------------------------------------------------

/** One caption line and when it shows. */
data class Line(val startMs: Long, val endMs: Long, val text: String)

/** A caption time: "00:01:02.300", "62.3s" or "62300ms". */
fun captionTime(t: String): Long? = when {
    t.endsWith("ms") -> t.dropLast(2).toDoubleOrNull()?.toLong()
    t.endsWith("s") -> t.dropLast(1).toDoubleOrNull()?.let { (it * 1000).toLong() }
    ':' in t -> t.split(':').takeIf { it.size == 3 }?.let { (h, m, s) ->
        val sec = s.replace(',', '.').toDoubleOrNull() ?: return null
        ((h.toLongOrNull() ?: return null) * 3600 + (m.toLongOrNull() ?: return null) * 60) * 1000 + (sec * 1000).toLong()
    }
    else -> null
}

private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#\\d+|amp|lt|gt|quot|apos|nbsp);")

private fun unescape(s: String) = ENTITY.replace(s) { m ->
    when (val e = m.groupValues[1]) {
        "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
        else -> (if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())?.let { String(Character.toChars(it)) } ?: m.value
    }
}

private fun clean(s: String) = unescape(s.replace(Regex("<br\\s*/?>"), " ").replace(Regex("<[^>]+>"), "")).replace(Regex("\\s+"), " ").trim()

/** YouTube's captions (TTML, or WebVTT) as lines, in order. */
fun parseCaptions(text: String): List<Line> {
    if (text.trimStart().startsWith("WEBVTT")) {
        return Regex("""(\S+) --> (\S+)[^\n]*\n((?:.+\n?)+)""").findAll(text.replace("\r", "")).mapNotNull { m ->
            val a = captionTime(m.groupValues[1].let { if (it.count { c -> c == ':' } == 1) "00:$it" else it }) ?: return@mapNotNull null
            val b = captionTime(m.groupValues[2].let { if (it.count { c -> c == ':' } == 1) "00:$it" else it }) ?: a + 2000
            clean(m.groupValues[3]).takeIf { it.isNotEmpty() }?.let { Line(a, b, it) }
        }.toList()
    }
    return Regex("""<p\b([^>]*)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL).findAll(text).mapNotNull { m ->
        fun attr(name: String) = Regex("""\b$name="([^"]+)"""").find(m.groupValues[1])?.groupValues?.get(1)?.let(::captionTime)
        val begin = attr("begin") ?: return@mapNotNull null
        val end = attr("end") ?: attr("dur")?.let { begin + it } ?: (begin + 2000)
        clean(m.groupValues[2]).takeIf { it.isNotEmpty() }?.let { Line(begin, end, it) }
    }.toList()
}

/** A sentence of the captions and when it is spoken: what gets translated and shown. */
data class Sentence(val startMs: Long, val endMs: Long, val text: String)

private fun ends(word: String) = word.trimEnd('"', '\'', ')', '”', '’').let { it.endsWith('.') || it.endsWith('?') || it.endsWith('!') || it.endsWith('…') }

/**
 * Captions regrouped into sentences for translation. Automatic captions cut sentences into pieces of a few words
 * (two on screen at a time), and a piece translated alone loses its meaning. Pieces join up to a sentence end
 * (. ? ! …), a lyric line (♪ … ♪), a sound note ([Music]) or a pause of 1.5 s; without punctuation, about
 * `maxWords` words end at a piece boundary. `fillers` ("uh", "um" in English) are left out, and one after 8 words
 * ends a sentence (speakers pause there). Each word's time is estimated within its piece.
 */
fun sentences(lines: List<Line>, maxWords: Int = 16, fillers: Set<String> = emptySet()): List<Sentence> {
    val out = mutableListOf<Sentence>()
    val words = mutableListOf<String>()
    var start = 0L
    var end = 0L
    fun flush() {
        if (words.isNotEmpty()) out += Sentence(start, end, words.joinToString(" "))
        words.clear()
    }
    lines.forEachIndexed { i, l ->
        val next = lines.getOrNull(i + 1)?.startMs
        val ownEnd = if (next != null && next < l.endMs) next.coerceAtLeast(l.startMs + 1) else l.endMs // pieces overlap
        val ws = l.text.split(' ').filter { it.isNotBlank() }
        val sound = l.text.startsWith('[') && l.text.endsWith(']')
        if (sound) flush()
        val per = (ownEnd - l.startMs) / ws.size.coerceAtLeast(1)
        ws.forEachIndexed { k, w ->
            if (w.lowercase().trim(',', '.', '?', '!') in fillers) {
                if (words.size >= 8) flush()
                return@forEachIndexed
            }
            if (words.isEmpty()) start = l.startMs + per * k
            words += w
            end = l.startMs + per * (k + 1)
            if (ends(w) && !sound) flush()
        }
        end = ownEnd
        val lyric = l.text.endsWith('♪')
        val pause = next == null || next - l.endMs >= 1500
        if (sound || lyric || pause || words.size >= maxWords) flush()
    }
    flush()
    return out
}

/** Spoken English fillers: automatic captions write them out, and they only confuse a translation. */
val EN_FILLERS = setOf("uh", "um", "uhm", "umm", "erm", "hmm")

/** About 30 seconds of captions, starting at a time. */
data class Para(val startMs: Long, val text: String) {
    override fun toString() = "[${clock(startMs / 1000)}] $text"
}

fun paragraphs(lines: List<Line>, spanMs: Long = 30_000): List<Para> {
    val out = mutableListOf<Para>()
    var start = -1L
    val buf = StringBuilder()
    for (l in lines) {
        if (start >= 0 && l.startMs - start >= spanMs) {
            out += Para(start, buf.toString())
            buf.clear()
            start = -1
        }
        if (start < 0) start = l.startMs
        if (buf.isNotEmpty()) buf.append(' ')
        buf.append(l.text)
    }
    if (start >= 0) out += Para(start, buf.toString())
    return out
}

/**
 * Paragraphs in parts small enough for Gemini Nano: its input must stay under 4000 tokens, so a part holds at
 * most `maxChars` (about 1750 tokens of English), which leaves room for the instructions.
 */
fun parts(paras: List<Para>, maxChars: Int = 7000): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    for (p in paras) {
        val s = p.toString().take(maxChars)
        if (cur.isNotEmpty() && cur.length + s.length + 1 > maxChars) {
            out += cur.toString()
            cur.clear()
        }
        if (cur.isNotEmpty()) cur.append('\n')
        cur.append(s)
    }
    if (cur.isNotEmpty()) out += cur.toString()
    return out
}

private val STOP = setOf(
    "the", "and", "for", "are", "was", "what", "when", "where", "who", "why", "how", "did", "does", "about", "this", "that",
    "with", "from", "they", "their", "there", "video", "say", "says", "said", "his", "her", "him", "she", "you", "your", "have",
)

/** For a question: the paragraphs that share the most words with it (in time order), else the video's start. */
fun relevant(paras: List<Para>, question: String, maxChars: Int = 7000): List<Para> {
    val words = Regex("[\\p{L}\\p{N}]{3,}").findAll(question.lowercase()).map { it.value }.filter { it !in STOP }.toSet()
    val scored = paras.map { p -> p to words.count { w -> p.text.lowercase().contains(w) } }
    val ranked = if (scored.all { it.second == 0 }) paras else scored.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    val picked = mutableListOf<Para>()
    var size = 0
    for (p in ranked) {
        if (size + p.text.length > maxChars) break
        picked += p
        size += p.text.length + 10
    }
    return picked.sortedBy { it.startMs }
}

/** A point the model made, at a time of the video when it gave one. */
data class Point(val ms: Long?, val text: String)

private val TIME = Regex("""^\[?(\d{1,2}:\d{2}(?::\d{2})?)]?\s*[-–—:)]?\s*""")

fun clockMs(t: String): Long? = t.split(':').mapNotNull { it.toLongOrNull() }.takeIf { it.size in 2..3 }?.fold(0L) { a, x -> a * 60 + x }?.times(1000)

/** The model's lines, like "[2:31] point", "- 2:31 – point" or "* **[2:31]** point", as points. */
fun parsePoints(out: String): List<Point> = out.lines().mapNotNull { raw ->
    val l = raw.trim().trimStart('-', '*', '•', ' ').replace("**", "").trim()
    if (l.isEmpty()) return@mapNotNull null
    val m = TIME.find(l)
    if (m == null) Point(null, l) else Point(clockMs(m.groupValues[1]), l.substring(m.range.last + 1).trim()).takeIf { it.text.isNotEmpty() }
}

/** Chapters from the model's topics: in order, inside the video, at least a minute apart, the first at 0:00. */
fun tidyChapters(points: List<Point>, durationMs: Long): List<Chapter> {
    val out = mutableListOf<Chapter>()
    points.filter { it.ms != null && it.ms in 0 until durationMs }.sortedBy { it.ms }.forEach { p ->
        if (out.isEmpty() || p.ms!! - out.last().startMs >= 60_000) out += Chapter(p.text.take(60), p.ms!!, null)
    }
    if (out.isNotEmpty() && out[0].startMs > 0) out[0] = out[0].copy(startMs = 0)
    return out.takeIf { it.size >= 2 }.orEmpty()
}

/** A feed rule Gemini Nano made from plain words. Minutes 0 = no limit. */
data class AiRule(val words: List<String>, val minMinutes: Int, val maxMinutes: Int, val hideLive: Boolean, val hidePremieres: Boolean, val hideWatched: Boolean)

/** The form the model fills in (labels kept, "none" where nothing applies). */
fun parseRuleForm(out: String): AiRule {
    fun v(label: String) = out.lines().map { it.trim().trimStart('-', '*', ' ') }.firstOrNull { it.startsWith(label, ignoreCase = true) }
        ?.substringAfter(':')?.trim()?.trimEnd('.')
    fun yes(label: String) = v(label)?.startsWith("yes", ignoreCase = true) == true
    fun minutes(label: String) = v(label)?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() } ?: 0
    val words = v("hide words")?.split(',')?.map { it.trim().trim('"', '\'', '“', '”') }
        ?.filter { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }.orEmpty()
    return AiRule(words, minutes("shortest minutes"), minutes("longest minutes"), yes("hide live"), yes("hide premieres"), yes("hide watched"))
}

/** What a rule will do, in words, before the user applies it. */
fun describe(r: AiRule): String = listOfNotNull(
    r.words.takeIf { it.isNotEmpty() }?.joinToString(", ", "Hide titles with ") { "“$it”" },
    when {
        r.minMinutes > 0 && r.maxMinutes > 0 -> "only ${r.minMinutes}–${r.maxMinutes} min"
        r.minMinutes > 0 -> "only over ${r.minMinutes} min"
        r.maxMinutes > 0 -> "only under ${r.maxMinutes} min"
        else -> null
    },
    "hide live streams".takeIf { r.hideLive },
    "hide premieres".takeIf { r.hidePremieres },
    "hide watched".takeIf { r.hideWatched },
).joinToString(" · ").ifEmpty { "Nothing to change" }

/** Google Translate's web answer: segments of [translated, original, …]; their translations joined. */
fun parseTranslation(json: String): String = ObjectMapper().readTree(json).path(0).joinToString("") { it.path(0).asText("") }

// ---- Gemini Nano ---------------------------------------------------------------------------------

/**
 * Gemini Nano through ML Kit's Prompt API: it runs on the phone (Android AICore), so nothing leaves it. It answers
 * only while Atube is on screen, and Android limits how much each app may ask.
 */
object Nano {
    /** Why it can't answer yet (checking, needs the download, downloading, unavailable), or "" when ready. */
    var status by mutableStateOf("")
    var ready by mutableStateOf(false)
    /** The phone can get Gemini Nano but hasn't yet: a large one-time download, started only by the user. */
    var needsDownload by mutableStateOf(false)
    private val model by lazy { Generation.getClient() }
    private var downloading = false

    /** True when Gemini Nano can answer. A model already downloading is followed; a new download waits for download(). */
    suspend fun prepare(): Boolean {
        if (ready) return true
        status = "Checking Gemini Nano…"
        ready = try {
            when (model.checkStatus()) {
                FeatureStatus.AVAILABLE -> true
                FeatureStatus.DOWNLOADING -> fetch()
                FeatureStatus.DOWNLOADABLE -> false.also {
                    needsDownload = true
                    status = "Gemini Nano needs a one-time download. It's large, so use Wi-Fi."
                }
                else -> false.also { status = "Gemini Nano isn't available on this phone yet. Update Android AICore in the Play Store." }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false.also { status = why(e) }
        }
        if (ready) status = ""
        return ready
    }

    /** The user's Download: AICore fetches the model (shared by every app that uses it). */
    fun download() {
        if (downloading) return
        App.scope.launch {
            ready = try {
                fetch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false.also { status = why(e) }
            }
            if (ready) {
                status = ""
                needsDownload = false
            }
        }
    }

    private suspend fun fetch(): Boolean {
        downloading = true
        var total = 0L
        var ok = false
        status = "Downloading Gemini Nano…"
        try {
            model.download().collect { s ->
                when (s) {
                    is DownloadStatus.DownloadStarted -> total = s.bytesToDownload
                    is DownloadStatus.DownloadProgress -> if (total > 0) status = "Downloading Gemini Nano: ${s.totalBytesDownloaded * 100 / total}% of ${total / 1_000_000} MB"
                    is DownloadStatus.DownloadFailed -> status = why(s.e)
                    else -> ok = true // DownloadCompleted
                }
            }
        } finally {
            downloading = false
        }
        return ok
    }

    /** One answer, at a low temperature (facts, not stories). Busy: waits and tries again, twice. */
    suspend fun ask(prompt: String, maxTokens: Int = 400): String {
        var wait = 1000L
        repeat(3) {
            try {
                val r = model.generateContent(generateContentRequest(TextPart(prompt)) {
                    temperature = .2f
                    topK = 16
                    maxOutputTokens = maxTokens
                })
                return r.candidates.firstOrNull()?.text.orEmpty().trim()
            } catch (e: GenAiException) {
                if (e.errorCode != GenAiException.ErrorCode.BUSY) throw e
                delay(e.retryDelay.toMillis().takeIf { it > 0 } ?: wait)
                wait *= 2
            }
        }
        throw IOException("Gemini Nano is busy. Try again in a minute.")
    }

    fun why(e: Throwable): String = when ((e as? GenAiException)?.errorCode) {
        GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> "Gemini Nano only works while Atube is on screen."
        GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> "Android's limit for Gemini Nano is used up for now. Try again later."
        GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE -> "Not enough free space to download Gemini Nano."
        GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE, GenAiException.ErrorCode.AICORE_INCOMPATIBLE -> "Update Android AICore in the Play Store, then try again."
        GenAiException.ErrorCode.NOT_AVAILABLE, GenAiException.ErrorCode.NOT_SUPPORTED -> "Gemini Nano isn't available on this phone."
        GenAiException.ErrorCode.REQUEST_TOO_LARGE -> "That was too long for Gemini Nano."
        else -> e.message ?: e.javaClass.simpleName
    }
}

// ---- what the AI does for a video --------------------------------------------------------------

/** The captions to read: English (a person's before the automatic), else the first track there is. */
fun captionTrack(subs: List<SubtitlesStream>): SubtitlesStream? =
    subs.filter { it.languageTag.startsWith("en") }.minByOrNull { it.isAutoGenerated } ?: subs.firstOrNull()

/** The captions to read, with their language ("en"). */
suspend fun captionsOf(info: StreamInfo): Pair<String, List<Line>> {
    val s = captionTrack(Playback.subtitles(info)) ?: throw IOException("This video has no captions to read.")
    val text = io {
        http.newCall(Request.Builder().url(s.content).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Captions: HTTP ${r.code}")
            r.body!!.string()
        }
    }
    return s.languageTag.substringBefore('-') to parseCaptions(text).ifEmpty { throw IOException("This video's captions are empty.") }
}

suspend fun captionLines(info: StreamInfo): List<Line> = captionsOf(info).second

/** One video's AI results, kept while the app runs. */
class VideoAi {
    var lines: List<Line>? = null
    var summary by mutableStateOf<List<Point>?>(null)
    val answers = mutableStateListOf<Pair<String, String>>()
    var comments by mutableStateOf<String?>(null)
    var chapters by mutableStateOf(0)
    var busy by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    suspend fun lines(info: StreamInfo) = lines ?: captionLines(info).also { lines = it }

    /** Runs one task: one at a time, with its progress in `busy` and its failure in `error`. */
    fun run(what: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = what
        error = null
        App.scope.launch {
            try {
                if (!Nano.prepare()) throw IOException(Nano.status)
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Nano.why(e)
            } finally {
                busy = null
            }
        }
    }
}

object Ai {
    private val videos = HashMap<String, VideoAi>()
    fun of(id: String) = videos.getOrPut(id) { VideoAi() }

    /** Runs with a text budget of 7000 characters, and once more with half when Gemini Nano says it was too large. */
    private suspend fun <T> budget(block: suspend (Int) -> T): T = try {
        block(7000)
    } catch (e: GenAiException) {
        if (e.errorCode != GenAiException.ErrorCode.REQUEST_TOO_LARGE) throw e
        block(3500)
    }

    /** Key points with times: each part of the captions gives 3, then the best 5 of them all. */
    suspend fun summarize(info: StreamInfo, v: VideoAi) = budget { max ->
        val ps = parts(paragraphs(v.lines(info)), max)
        val notes = ps.mapIndexed { i, part ->
            if (ps.size > 1) v.busy = "Reading part ${i + 1} of ${ps.size}…"
            Nano.ask(
                "Below is part of the captions of a YouTube video. Each paragraph starts with its time.\n" +
                    "List the 3 most important points of this part. Write each point on its own line, starting with the time where it is discussed, like:\n" +
                    "[1:23] The point in one sentence.\n\nCaptions:\n$part",
            )
        }
        val text = if (notes.size == 1) notes[0] else {
            v.busy = "Putting it together…"
            Nano.ask(
                "These are notes on the YouTube video \"${info.name}\", in order. Choose the 5 most important points and write each on its own line, keeping its time, like:\n" +
                    "[1:23] The point in one sentence.\n\nNotes:\n${notes.joinToString("\n").take(max)}",
            )
        }
        v.summary = parsePoints(text).ifEmpty { listOf(Point(null, text)) }
    }

    /** A question about the video, answered from the captions that share its words. */
    suspend fun answer(info: StreamInfo, v: VideoAi, question: String) = budget { max ->
        val context = relevant(paragraphs(v.lines(info)), question, max).joinToString("\n")
        val out = Nano.ask(
            "Answer the question using only these captions from the YouTube video \"${info.name}\". Each paragraph starts with its time. " +
                "Say where in the video the answer is, like [1:23]. If the captions don't answer it, say so.\n\n" +
                "Captions:\n$context\n\nQuestion: $question\nAnswer:",
        )
        v.answers += question to out
    }

    /** Chapters for a video without any: the topics of each part, tidied, then shown on the seek bar. */
    suspend fun chapters(info: StreamInfo, v: VideoAi) = budget { max ->
        val ps = parts(paragraphs(v.lines(info)), max)
        val found = ps.flatMapIndexed { i, part ->
            if (ps.size > 1) v.busy = "Reading part ${i + 1} of ${ps.size}…"
            parsePoints(
                Nano.ask(
                    "Below is part of the captions of a YouTube video. Each paragraph starts with its time.\n" +
                        "Split it into its main topics. For each topic write one line with the time it starts and a short title of at most 6 words, like:\n" +
                        "[1:23] Short title\n\nCaptions:\n$part",
                ),
            )
        }
        val chs = tidyChapters(found, info.duration * 1000)
        if (chs.isEmpty()) throw IOException("Gemini Nano didn't find separate topics in this video.")
        if (Playback.current?.id == info.id) Playback.useAiChapters(chs)
        v.chapters = chs.size
    }

    /** What viewers say, from the first 40 or so comments. */
    suspend fun comments(info: StreamInfo, v: VideoAi) = budget { max ->
        val (first, more) = commentPages(info.url)
        val (items, next) = first()
        val all = items + (next?.let { runCatching { more(it).first }.getOrNull() }.orEmpty())
        if (all.isEmpty()) throw IOException("No comments to read.")
        val text = all.take(50).joinToString("\n") { "- " + html(it.commentText).text.replace("\n", " ").take(300) }.take(max)
        v.comments = Nano.ask(
            "Here are viewer comments on the YouTube video \"${info.name}\". Summarize what viewers say in three short parts, " +
                "one or two sentences each, with these labels:\nLiked:\nDisliked:\nAsked:\n\nComments:\n$text",
            maxTokens = 300,
        )
    }

    private const val RULE_FORM = """Read a request about which YouTube videos someone doesn't want to see, and fill in the form. Keep the labels. Write none where nothing applies.

Request: no reaction videos or anything over 30 minutes
Form:
hide words: reaction
shortest minutes: none
longest minutes: 30
hide live streams: no
hide premieres: no
hide watched: no

Request: """

    /** A feed rule from plain words ("no reaction videos or anything over 30 minutes"). */
    suspend fun rule(request: String): AiRule = parseRuleForm(Nano.ask("$RULE_FORM${request.trim()}\nForm:", maxTokens = 120))

    fun apply(r: AiRule) {
        val p = App.prefs
        r.words.forEach(Local::addWord)
        p.subsMinMinutes = r.minMinutes
        p.subsMaxMinutes = r.maxMinutes
        if (r.hideLive) p.hideLive = true
        if (r.hidePremieres) p.hidePremieres = true
        if (r.hideWatched) p.hideWatched = true
        if (p.feedFilter.needsDetails && !Session.signedIn) App.subs.refresh(force = true)
    }
}

// ---- Gemini API (cloud): it listens to the video itself --------------------------------------------

/** One line Gemini heard, with its translation. */
data class Heard(val ms: Long, val text: String, val translation: String)

/** Gemini's rows: "[m:ss] what was said ||| translation". Anything else is ignored. */
fun parseHeard(out: String): List<Heard> = out.lines().mapNotNull { l ->
    val m = Regex("""^\s*[-*•]?\s*\[?(\d{1,2}:\d{2}(?::\d{2})?)]?\s*[-–:]?\s*(.+?)\s*\|\|\|\s*(.+?)\s*$""").find(l) ?: return@mapNotNull null
    val ms = clockMs(m.groupValues[1]) ?: return@mapNotNull null
    Heard(ms, m.groupValues[2], m.groupValues[3])
}

/** Times inside a clip may come from the clip's start rather than the video's: then they get the clip's start added. */
fun placeHeard(h: List<Heard>, fromMs: Long): List<Heard> =
    if (fromMs > 0 && h.isNotEmpty() && h.all { it.ms < fromMs }) h.map { it.copy(ms = it.ms + fromMs) } else h

/** Ten-minute clips (a video up to 12 minutes is one), starting with the one playing now, then on, then before. */
fun clips(durationMs: Long, atMs: Long, sizeMs: Long = 600_000): List<LongRange> {
    if (durationMs <= sizeMs * 6 / 5) return listOf(0L..durationMs.coerceAtLeast(0))
    val all = (0 until durationMs step sizeMs).map { it..minOf(it + sizeMs, durationMs) }
    val i = all.indexOfFirst { atMs in it }.coerceAtLeast(0)
    return all.drop(i) + all.take(i)
}

/**
 * The stable Flash and Flash-Lite models the key may use, newest first, Flash before Flash-Lite of the same version
 * (names change every few months): when one is busy, the next one answers.
 */
fun flashModels(modelsJson: String): List<String> = ObjectMapper().readTree(modelsJson).path("models").mapNotNull { m ->
    val name = m.path("name").asText().removePrefix("models/")
    val g = Regex("""^gemini-(\d+(?:\.\d+)?)-flash(-lite)?$""").find(name)?.groupValues ?: return@mapNotNull null
    if (m.path("supportedGenerationMethods").none { it.asText() == "generateContent" }) return@mapNotNull null
    val v = g[1].split('.').map { it.toInt() }
    Triple(name, v[0] * 1000 + v.getOrElse(1) { 0 }, g[2].isNotEmpty())
}.sortedWith(compareByDescending<Triple<String, Int, Boolean>> { it.second }.thenBy { it.third }).map { it.first }

/**
 * What Ask Gemini's button offers: the numbered text models the key may use, newest first. ponytail: the words below are
 * guessed from names in Google's docs (no key here); a new kind of model that can't chat just fails over to the others.
 */
fun chatModels(modelsJson: String): List<String> = ObjectMapper().readTree(modelsJson).path("models").mapNotNull { m ->
    val name = m.path("name").asText().removePrefix("models/")
    val v = Regex("""^gemini-(\d+)(?:\.(\d+))?-""").find(name)?.groupValues ?: return@mapNotNull null
    if (m.path("supportedGenerationMethods").none { it.asText() == "generateContent" }) return@mapNotNull null
    if (Regex("image|tts|audio|live|embedding|robotics|computer|native|aqa").containsMatchIn(name)) return@mapNotNull null
    name to v[1].toInt() * 1000 + (v[2].toIntOrNull() ?: 0)
}.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }).map { it.first }

/** "gemini-3.8-flash-lite" as people say it: "Gemini 3.8 Flash Lite". */
fun modelName(id: String) = id.split('-').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

/** Models from Gemini 3 take a thinking level; 2.x and the -latest names don't promise one. */
fun hasThinkingLevels(model: String) = Regex("""^gemini-(\d+)""").find(model)?.groupValues?.get(1)?.toInt()?.let { it >= 3 } == true

const val TOO_LONG = "Gemini is taking too long"

/** An error answer from Gemini. A busy one (overloaded, or the free quota of that model used up) is worth another model. */
class GeminiException(message: String, val busy: Boolean = false) : Exception(message)

/**
 * `ask` each model in turn until one answers; only busy errors move on to the next, or any error of the `chosen` model
 * (Google may have removed it, or it isn't on the free tier). A bad key fails on the next one too, so it still shows.
 */
suspend fun <T> tryModels(models: List<String>, chosen: String? = null, ask: suspend (String) -> T): T {
    var busy: GeminiException? = null
    for (m in models) {
        try {
            return ask(m)
        } catch (e: GeminiException) {
            if (!e.busy && m != chosen) throw e
            busy = e
        }
    }
    throw busy ?: GeminiException("No Gemini model to use")
}

/** Gemini's own error message, from {"error": {"message": …}}. */
fun geminiError(json: String?, code: Int): String {
    val msg = runCatching { ObjectMapper().readTree(json).path("error").path("message").asText() }.getOrNull()?.ifBlank { null }
    return when {
        code == 429 -> "Gemini's free limit is used up for now"
        code == 503 -> "Gemini is busy right now, try again in a minute"
        msg?.contains("API key not valid", ignoreCase = true) == true -> "The Gemini API key isn't valid"
        msg != null -> msg
        else -> "Gemini answered HTTP $code"
    }
}

/** The Gemini API key, kept apart from the settings so it never goes into a backup. */
object Secrets {
    private val sp by lazy { App.instance.getSharedPreferences("secrets", android.content.Context.MODE_PRIVATE) }
    var geminiKey by mutableStateOf("")
        private set

    fun init() { geminiKey = sp.getString("gemini", "").orEmpty() }
    fun useGeminiKey(k: String) {
        geminiKey = k.trim()
        sp.edit().putString("gemini", geminiKey).apply()
    }
}

/**
 * The Gemini API with a YouTube link: Gemini watches and listens to the video (public videos; on the free tier up
 * to 8 hours of YouTube a day, 2026-10). The key goes in a header, never in a URL.
 */
object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
    private var models: List<String>? = null
    private val json = ObjectMapper()

    /** `patienceMs`: the whole call's limit, after which the model counts as busy. Without it, a read may wait 5 minutes (listening to a video). */
    internal suspend fun call(key: String, req: Request.Builder, patienceMs: Long? = null): String = io {
        val client = http.newBuilder().readTimeout(5, TimeUnit.MINUTES).apply { patienceMs?.let { callTimeout(it, TimeUnit.MILLISECONDS) } }.build()
        try {
            client.newCall(req.header("x-goog-api-key", key).build()).execute().use { r ->
                val body = r.body?.string()
                if (!r.isSuccessful) throw GeminiException(geminiError(body, r.code), busy = r.code == 429 || r.code >= 500)
                body.orEmpty()
            }
        } catch (e: InterruptedIOException) {
            if (patienceMs == null) throw e
            throw GeminiException(TOO_LONG, busy = true)
        }
    }

    /** The first 4 of `flashModels`, fetched once; the -latest names while the list can't be read. */
    private suspend fun models(key: String): List<String> = models
        ?: runCatching { flashModels(call(key, Request.Builder().url("$BASE/models?pageSize=200"), 8_000)).take(4).ifEmpty { null } }.getOrNull()?.also { models = it }
        ?: listOf("gemini-flash-latest", "gemini-flash-lite-latest")

    /** One generateContent call with the newest Flash model that isn't busy; the whole answer. */
    suspend fun generate(key: String, body: JsonNode): JsonNode {
        val req = json.writeValueAsString(body)
        return tryModels(models(key)) { m ->
            json.readTree(call(key, Request.Builder().url("$BASE/models/$m:generateContent").post(req.toRequestBody("application/json".toMediaType()))))
        }
    }

    /** The model that gave the last `quick` answer, or null if none did. */
    var lastUsed: String? = null
        private set

    /** What Ask Gemini's button lists. */
    suspend fun choices(key: String): List<String> = chatModels(call(key, Request.Builder().url("$BASE/models?pageSize=200"), 8_000))

    /**
     * A call someone is waiting on (the chat): less thinking, 12 s per model and 25 s in all, so a slow model never holds
     * the screen. A model the user `chosen` goes first with 30 s (Pro thinks longer), then the others. ponytail: "LOW" and
     * these limits have had no real answer yet (no key here); the retry covers a model that refuses the level.
     */
    suspend fun quick(key: String, body: ObjectNode, chosen: String? = null): JsonNode {
        lastUsed = null
        val until = System.currentTimeMillis() + if (chosen != null) 45_000 else 25_000
        return tryModels(listOfNotNull(chosen).plus(models(key)).distinct(), chosen) { m ->
            suspend fun post(b: JsonNode): JsonNode {
                val left = until - System.currentTimeMillis()
                if (left <= 0) throw GeminiException(TOO_LONG, busy = true)
                return json.readTree(call(key, Request.Builder().url("$BASE/models/$m:generateContent").post(json.writeValueAsString(b).toRequestBody("application/json".toMediaType())), minOf(left, if (m == chosen) 30_000 else 12_000)))
            }
            if (!hasThinkingLevels(m)) return@tryModels post(body).also { lastUsed = m }
            val less = body.deepCopy().apply { (path("generationConfig") as ObjectNode).putObject("thinkingConfig").put("thinkingLevel", "LOW") }
            try {
                post(less)
            } catch (e: GeminiException) {
                if (e.busy || e.message?.contains("thinking", ignoreCase = true) != true) throw e
                post(body)
            }.also { lastUsed = m }
        }
    }

    /** The answer's text, without the model's thoughts. */
    fun text(answer: JsonNode): String = answer.path("candidates").path(0).path("content").path("parts")
        .filter { !it.path("thought").asBoolean() }.joinToString("") { it.path("text").asText("") }

    /** What is said or sung in `clip` of the video, line by line with times, each translated into `language` (in English, e.g. "Armenian"). */
    suspend fun listen(key: String, videoUrl: String, clip: LongRange?, language: String): List<Heard> {
        val prompt = "Listen to this YouTube video" + (clip?.let { " from ${clock(it.first / 1000)} to ${clock(it.last / 1000)}" } ?: "") +
            ". Write down everything that is said or sung, as short lines (one sentence or one lyric line each), in the original language, " +
            "and translate each line into $language. Write one line per row in exactly this format, with the time it starts measured from the start of the video:\n" +
            "[m:ss] original text ||| translation\nLeave out music without words. Write nothing else."
        val part = json.createObjectNode()
        part.putObject("file_data").put("file_uri", videoUrl)
        if (clip != null) part.putObject("video_metadata").put("start_offset", "${clip.first / 1000}s").put("end_offset", "${clip.last / 1000}s")
        val body = json.createObjectNode()
        body.putArray("contents").addObject().put("role", "user").putArray("parts").apply {
            add(part)
            addObject().put("text", prompt)
        }
        body.putObject("generationConfig").put("temperature", 0.2).put("maxOutputTokens", 16384)
        return placeHeard(parseHeard(text(generate(key, body))), clip?.first ?: 0)
    }
}

// ---- translated captions (lyrics too) --------------------------------------------------------------

/** Languages Google Translate offers, by code; the menu shows their names in the phone's language. */
val TRANSLATE_LANGUAGES = listOf(
    "af", "sq", "am", "ar", "hy", "az", "eu", "be", "bn", "bs", "bg", "ca", "zh-CN", "zh-TW", "hr", "cs", "da", "nl", "en", "eo", "et",
    "fi", "fr", "gl", "ka", "de", "el", "gu", "ht", "he", "hi", "hu", "is", "id", "ga", "it", "ja", "kn", "kk", "km", "ko", "ku", "ky",
    "lo", "lv", "lt", "mk", "ms", "ml", "mt", "mr", "mn", "my", "ne", "no", "fa", "pl", "pt", "pa", "ro", "ru", "sr", "si", "sk", "sl",
    "so", "es", "sw", "sv", "tl", "tg", "ta", "tt", "te", "th", "tr", "tk", "uk", "ur", "uz", "vi", "cy", "yi", "zu",
)

fun languageName(code: String): String = Locale.forLanguageTag(code).getDisplayName(Locale.getDefault()).replaceFirstChar { it.uppercase() }

/**
 * Lines through Google Translate's web endpoint (no key): a batch of lines joined by newlines comes back segment by
 * segment, one per line. When the count doesn't match, each line of that batch goes alone.
 * ponytail: an unofficial endpoint; if Google closes it, move to the Cloud Translation API (needs a key).
 */
suspend fun translateLines(lines: List<String>, to: String, from: String = "auto"): List<String> {
    suspend fun one(text: String): String = io {
        val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
            .addQueryParameter("client", "gtx").addQueryParameter("sl", from).addQueryParameter("tl", to)
            .addQueryParameter("dt", "t").addQueryParameter("q", text).build()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Translate: HTTP ${r.code}")
            parseTranslation(r.body!!.string())
        }
    }
    val got = one(lines.joinToString("\n")).split('\n')
    return if (got.size == lines.size) got.map { it.trim() } else lines.map { one(it).trim() }
}

/**
 * Translations shown under what is said (subtitles menu › Translate), for lyrics and talks alike. With a Gemini API
 * key, Gemini listens to the video itself (works without captions); otherwise the captions go to Google Translate,
 * sentence by sentence (`sentences`). It follows the player: each new video is translated into the same language
 * until it's turned off.
 */
object Translate {
    var lang by mutableStateOf<String?>(null)
        private set
    var lines by mutableStateOf<List<Sentence>>(emptyList())
        private set
    /** Translations by the start time of their sentence. */
    val done = mutableStateMapOf<Long, String>()
    var status by mutableStateOf<String?>(null)
        private set
    /** Which way the open video is being translated: "Gemini" or "Google Translate". */
    var engine by mutableStateOf("")
        private set
    private var job: Job? = null
    private var video: String? = null

    fun start(info: StreamInfo, to: String) {
        App.prefs.translateTo = to
        lang = to
        video = null
        onVideo(info)
    }

    fun stop() {
        job?.cancel()
        lang = null
        video = null
        lines = emptyList()
        done.clear()
        status = null
    }

    fun onVideo(info: StreamInfo) {
        val to = lang ?: return
        if (video == info.id) return
        video = info.id
        job?.cancel()
        lines = emptyList()
        done.clear()
        if (Playback.subtitle != null) Playback.useSubtitle(null) // the original line shows above the translation
        job = App.scope.launch {
            try {
                val key = Secrets.geminiKey
                if (key.isNotBlank()) {
                    try {
                        listen(info, to, key)
                        status = null
                        return@launch
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (Playback.subtitles(info).isEmpty()) throw e
                        Snack.show("Gemini: ${e.message}. Using the captions and Google Translate instead.")
                    }
                }
                google(info, to)
                status = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = message(e)
            }
        }
    }

    /** Gemini, clip by clip (the one playing first); each answer adds its lines in time order. */
    private suspend fun listen(info: StreamInfo, to: String, key: String) {
        engine = "Gemini"
        val name = Locale.forLanguageTag(to).getDisplayName(Locale.ENGLISH)
        val long = info.duration * 1000 > 720_000
        for (clip in clips(info.duration * 1000, Playback.player.currentPosition)) {
            if (lines.isEmpty() || long) status = if (lines.isEmpty()) "Gemini is listening…" else null
            val heard = Gemini.listen(key, info.url, clip.takeIf { long }, name)
            val merged = (lines.map { it.startMs to it.text } + heard.map { it.ms to it.text }).distinctBy { it.first }.sortedBy { it.first }
            lines = merged.mapIndexed { i, (ms, text) -> Sentence(ms, (merged.getOrNull(i + 1)?.first ?: (ms + 6_000)).coerceAtMost(ms + 15_000), text) }
            heard.forEach { done[it.ms] = it.translation }
            if (lines.isNotEmpty()) status = null
        }
        if (lines.isEmpty()) throw GeminiException("Gemini heard nothing to translate")
    }

    /** The captions, sentence by sentence, through Google Translate in batches of about 1500 characters. */
    private suspend fun google(info: StreamInfo, to: String) {
        engine = "Google Translate"
        status = "Translating to ${languageName(to)}…"
        val (from, caps) = captionsOf(info)
        val ls = sentences(caps, fillers = if (from == "en") EN_FILLERS else emptySet())
        lines = ls
        var i = 0
        while (i < ls.size) {
            var n = 0
            var size = 0
            while (i + n < ls.size && (n == 0 || size + ls[i + n].text.length < 1500)) size += ls[i + n++].text.length + 1
            translateLines(ls.subList(i, i + n).map { it.text }, to, from).forEachIndexed { k, t -> done[ls[i + k].startMs] = t }
            i += n
        }
    }

    /** The original and translated sentence at `ms`, or null between sentences. */
    fun at(ms: Long): Pair<String, String?>? {
        val i = lines.indexOfLast { it.startMs <= ms }
        if (i < 0 || ms > lines[i].endMs + 500) return null
        return lines[i].text to done[lines[i].startMs]
    }
}

// ---- the AI sheet ---------------------------------------------------------------------------------

/** Text where times like [1:23] are links that seek the video there. */
@Composable
fun timeLinked(text: String): AnnotatedString {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium))
    return buildAnnotatedString {
        var last = 0
        for (m in Regex("""\[?(\d{1,2}:\d{2}(?::\d{2})?)]?""").findAll(text)) {
            append(text.substring(last, m.range.first))
            val ms = clockMs(m.groupValues[1])
            if (ms == null) append(m.value) else withLink(LinkAnnotation.Clickable("t$ms", link) { Playback.player.seekTo(ms) }) { append(m.groupValues[1]) }
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
}

@Composable
private fun Part(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

/**
 * Summary, Ask, Chapters and the comment digest of the open video, from Gemini Nano on the phone. Each reads the
 * captions (or comments) itself, so nothing about the video leaves the phone for these.
 */
@Composable
fun AiSheet(visible: Boolean, onDismiss: () -> Unit) {
    val info = Playback.current
    LaunchedEffect(visible) { if (visible) Nano.prepare() }
    GlassSheet(visible, onDismiss) {
        Text("AI", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
        Text(
            "Gemini Nano, on this phone. It reads the video's captions here; what it reads and writes isn't sent anywhere.",
            Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (info == null) return@GlassSheet
        val v = remember(info.id) { Ai.of(info.id) }
        var question by remember(info.id) { mutableStateOf("") }
        val ready = Nano.ready && v.busy == null
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (Nano.status.isNotEmpty()) Text(Nano.status, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            if (Nano.needsDownload) FilledTonalButton(Nano::download, Modifier.padding(horizontal = 20.dp)) { Text("Download Gemini Nano") }
            v.busy?.let { b ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(b, style = MaterialTheme.typography.bodyMedium)
                }
            }
            v.error?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error) }

            Part("Summary") {
                val s = v.summary
                if (s == null) FilledTonalButton({ v.run("Reading the captions…") { Ai.summarize(info, v) } }, enabled = ready) { Text("Summarize") }
                else s.forEach { pt ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = pt.ms != null) { pt.ms?.let(Playback.player::seekTo) },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(pt.ms?.let { clock(it / 1000) } ?: "•", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        Text(pt.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            Part("Ask this video") {
                v.answers.forEach { (q, a) ->
                    Text(q, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(timeLinked(a), style = MaterialTheme.typography.bodyMedium)
                }
                fun send() {
                    val q = question.trim()
                    if (q.isEmpty() || !ready) return
                    question = ""
                    v.run("Looking for the answer…") { Ai.answer(info, v, q) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        question, { question = it }, Modifier.weight(1f).typing(), placeholder = { Text("What did they say about…?") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                    )
                    IconButton(::send, enabled = ready && question.isNotBlank()) { Icon(painterResource(R.drawable.ic_send), "Ask") }
                }
            }

            Part("Chapters") {
                when {
                    v.chapters > 0 -> Text("Made ${v.chapters} chapters; they're on the seek bar.", style = MaterialTheme.typography.bodyMedium)
                    Playback.chapters.isNotEmpty() -> Text("This video already has chapters.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> FilledTonalButton({ v.run("Finding the topics…") { Ai.chapters(info, v) } }, enabled = ready) { Text("Make chapters") }
                }
            }

            Part("Comments") {
                val c = v.comments
                if (c == null) FilledTonalButton({ v.run("Reading the comments…") { Ai.comments(info, v) } }, enabled = ready) { Text("Summarize comments") }
                else Text(c, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
