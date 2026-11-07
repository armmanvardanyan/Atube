package com.atube

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.File
import java.util.UUID

private val json = ObjectMapper()

/** One writer, so saves land on disk in the order they were made. */
internal val disk = Dispatchers.IO.limitedParallelism(1)

/** Written to a temp file first, so a crash mid-write can't lose what was there. */
fun writeAtomically(f: File, text: String) {
    val tmp = File(f.parentFile, f.name + ".tmp")
    tmp.writeText(text)
    tmp.renameTo(f)
}

// ---- watch progress ----------------------------------------------------------------------------

/** How far a video was watched. `id` is the YouTube id, or "file:<uri>" for a saved file. */
data class Watch(
    val id: String, val url: String, val title: String, val channel: String?, val thumb: String?,
    val durationMs: Long, val positionMs: Long, val at: Long,
) {
    val fraction get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** A list item's entry: its id, title, channel and thumbnail, at `positionMs` of its length. */
fun watchOf(i: StreamInfoItem, positionMs: Long, now: Long): Watch? =
    videoId(i.url)?.let { Watch(it, i.url, i.name, i.uploaderName, i.thumbnails.best(), i.duration.coerceAtLeast(0) * 1000, positionMs, now) }

/** Mark as watched: seen to the end (a video of unknown length counts as 1 ms, seen whole). */
fun markWatched(i: StreamInfoItem, now: Long): Watch? = watchOf(i, 0, now)?.let { w ->
    val d = w.durationMs.takeIf { it > 0 } ?: 1L
    w.copy(durationMs = d, positionMs = d)
}

/** The watch history, newest first: videos (not saved files) whose title or channel holds `q`. */
fun history(all: Collection<Watch>, q: String): List<Watch> {
    val t = q.trim()
    return all.filter { it.url.startsWith("http") && (t.isEmpty() || it.title.contains(t, true) || it.channel?.contains(t, true) == true) }.sortedByDescending { it.at }
}

/** Something on this phone that matches a search: a video (from the history, a playlist or a download), a playlist or a channel. */
sealed interface Hit
data class VideoHit(val w: Watch, val where: String?) : Hit
data class PlaylistHit(val p: Playlist) : Hit
data class ChannelHit(val s: Sub) : Hit

/**
 * Search everything on the phone: every word of `q` (any case) must be in a video's title or channel, or a playlist's
 * or channel's name. Channels and playlists first (few, and likely what was meant), then videos, newest first.
 */
fun localSearch(q: String, history: Collection<Watch>, playlists: List<Playlist>, saved: List<Copy>, subs: List<Sub>, limit: Int): List<Hit> {
    val words = q.lowercase().split(' ', '\t').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    fun ok(vararg s: String?) = s.joinToString(" ").lowercase().let { t -> words.all { it in t } }
    val videos = LinkedHashMap<String, VideoHit>()
    fun add(h: VideoHit) { if ((videos[h.w.id]?.w?.at ?: -1) < h.w.at) videos[h.w.id] = h }
    history.filter { it.url.startsWith("http") && ok(it.title, it.channel) }.forEach { add(VideoHit(it, null)) }
    playlists.forEach { p -> p.items.filter { ok(it.title, it.channel) }.forEach { add(VideoHit(it, p.name)) } }
    saved.forEach { c ->
        val t = copyTitle(c.name)
        if (ok(t)) add(VideoHit(Watch(c.id, "https://www.youtube.com/watch?v=${c.id}", t, null, "https://i.ytimg.com/vi/${c.id}/mqdefault.jpg", 0, 0, 0), "Downloaded"))
    }
    val lists = playlists.filter { ok(it.name) }.map(::PlaylistHit)
    val channels = subs.distinctBy { it.id }.filter { ok(it.name) }.sortedBy { it.name.lowercase() }.map(::ChannelHit)
    return (channels + lists + videos.values.sortedByDescending { it.w.at }).take(limit)
}

internal fun watchNode(w: JsonNode) = Watch(
    w.path("id").asText(), w.path("url").asText(), w.path("title").asText(), w.path("channel").textValue(),
    w.path("thumb").textValue(), w.path("duration").asLong(), w.path("position").asLong(), w.path("at").asLong(),
)

internal fun ObjectNode.putWatch(w: Watch): ObjectNode = put("id", w.id).put("url", w.url).put("title", w.title).put("channel", w.channel).put("thumb", w.thumb)
    .put("duration", w.durationMs).put("position", w.positionMs).put("at", w.at)

/** What the player holds, kept across restarts (queue.json): the open video, the queue, repeat and shuffle. */
data class Held(val now: Watch?, val queue: List<Watch>, val repeat: Int, val shuffle: Boolean)

fun heldJson(h: Held): String {
    val m = ObjectMapper()
    val o = m.createObjectNode()
    h.now?.let { o.putObject("now").putWatch(it) }
    val q = o.putArray("queue")
    h.queue.forEach { q.addObject().putWatch(it) }
    o.put("repeat", h.repeat).put("shuffle", h.shuffle)
    return m.writeValueAsString(o)
}

/** null for nothing to bring back, or a broken file. Saved files (`file:`) aren't brought back: they may be gone. */
fun heldOf(text: String): Held? = runCatching {
    val o = ObjectMapper().readTree(text)
    val now = o.path("now").takeIf { it.isObject }?.let(::watchNode)?.takeIf { it.url.startsWith("http") }
    val q = o.path("queue").map(::watchNode).filter { it.url.startsWith("http") }
    if (now == null && q.isEmpty()) null else Held(now, q, o.path("repeat").asInt(0), o.path("shuffle").asBoolean(false))
}.getOrNull()

/**
 * Incognito: while on, nothing new is kept: no watch history, searches or resume points (what was kept still
 * works). It lives only in memory, so it ends when Atube restarts, and after 90 minutes away (Main.cameBack), like
 * YouTube's.
 */
object Incognito {
    var on by mutableStateOf(false)
}

/** Seen to 90% counts as watched. */
const val WATCHED = .9f

/** Where a video seen before starts: where it stopped, unless that was in its first 10 s or its last 5%. */
fun resumeAt(w: Watch?): Long = w?.takeIf { it.positionMs > 10_000 && it.fraction < .95f }?.positionMs ?: 0L

/**
 * Watch progress per video, kept on the phone (watched.json, the newest 1000), signed in or not: resume,
 * the progress line on thumbnails, Continue watching, Hide watched, and Android's resume controls.
 */
object Watched {
    private val map = mutableStateMapOf<String, Watch>()
    private var file: File? = null
    private var savedAt = 0L

    fun init(dir: File) {
        file = File(dir, "watched.json")
        load(runCatching { json.readTree(file) }.getOrNull())
    }

    fun load(n: JsonNode?) {
        map.clear()
        n?.forEach { w -> watchNode(w).let { map[it.id] = it } }
    }

    fun node(): ArrayNode = json.createArrayNode().apply {
        map.values.sortedByDescending { it.at }.take(1000).forEach { addObject().putWatch(it) }
    }

    operator fun get(id: String?): Watch? = id?.let { map[it] }
    fun fraction(id: String?): Float = get(id)?.fraction ?: 0f

    /** Records progress; it reaches the disk at most every 15 s, and whenever playback pauses or stops. */
    fun put(w: Watch) {
        val crossed = fraction(w.id) < WATCHED && w.fraction >= WATCHED
        map[w.id] = w
        if (crossed) Local.useWatched(w.id)
        if (System.currentTimeMillis() - savedAt > 15_000) write()
    }

    /** Started but not finished, newest first: the Continue watching row. Saved files aren't in it. */
    fun unfinished(n: Int = 20): List<Watch> =
        map.values.filter { it.url.startsWith("http") && it.fraction > .02f && it.fraction < WATCHED }.sortedByDescending { it.at }.take(n)

    fun history(q: String = ""): List<Watch> = history(map.values, q)
    val size get() = map.size

    fun remove(id: String) { map.remove(id); Local.bury("w:$id"); save() }
    fun clear() { map.keys.toList().forEach { Local.bury("w:$it") }; map.clear(); save() }

    /** Everything, for sync. */
    fun all(): List<Watch> = map.values.toList()

    /** Sync's merged videos in place of the videos here (saved files stay: they're this device's own). */
    fun replaceVideos(list: Collection<Watch>) {
        map.keys.filter { !it.startsWith("file:") }.forEach(map::remove)
        list.forEach { map[it.id] = it }
        save()
    }

    /** Entries not here yet (an import, or Undo of Clear); the number added. */
    fun addAll(list: List<Watch>): Int {
        val new = list.filter { it.id !in map }
        new.forEach { Local.unbury("w:${it.id}") }
        new.forEach { map[it.id] = it }
        save()
        return new.size
    }

    /** Undo of a change to one entry: `before` back, or none if there was none. */
    fun restore(id: String, before: Watch?) {
        Local.unbury("w:$id")
        if (before != null) map[id] = before else map.remove(id)
        save()
    }

    /** The video played last. */
    fun last(): Watch? = map.values.filter { it.url.startsWith("http") }.maxByOrNull { it.at }

    /** Writes now and redraws the home-screen widget: pauses, stops, edits and imports (not the 15-second writes). */
    fun save() {
        if (file == null) return
        write()
        widgetChanged()
        Sync.changed()
    }

    private fun write() {
        val f = file ?: return
        savedAt = System.currentTimeMillis()
        val n = node()
        App.scope.launch(disk) { writeAtomically(f, json.writeValueAsString(n)) }
    }
}

// ---- feed rules -------------------------------------------------------------------------------

/**
 * Subscriptions filters. `length`: 0 any, 1 under 4 min, 2 from 4 to 20 min, 3 over 20 min. `minMinutes` and
 * `maxMinutes` (0 = no limit) come from a rule in plain words (Ai.rule).
 */
data class FeedFilter(
    val length: Int = 0, val hideLive: Boolean = false, val hidePremieres: Boolean = false, val hideWatched: Boolean = false,
    val minMinutes: Int = 0, val maxMinutes: Int = 0,
) {
    /** RSS has no durations and no live or premiere marks, so these need each channel's Videos tab. */
    val needsDetails get() = length != 0 || hideLive || hidePremieres || minMinutes > 0 || maxMinutes > 0
}

/**
 * Whether a feed shows a video: not swiped away, not from a muted channel, no muted word in its title, and with
 * a filter, the right length and kind. A video of unknown length passes the length filter.
 */
fun keep(
    i: StreamInfoItem, hidden: Set<String>, muted: Set<String>, words: List<String>, watched: (String?) -> Float, f: FeedFilter?, now: Long,
    hideShorts: Boolean = false,
): Boolean {
    val id = videoId(i.url)
    if (id != null && id in hidden) return false
    i.uploaderUrl?.let { u -> if ((channelId(u) ?: u) in muted) return false }
    if (words.any { i.name.contains(it, ignoreCase = true) }) return false
    if (hideShorts && isShort(i)) return false
    if (f == null) return true
    val d = i.duration
    val length = when {
        d <= 0 -> f.length
        d < 240 -> 1
        d <= 1200 -> 2
        else -> 3
    }
    if (f.length != 0 && length != f.length) return false
    if (d > 0 && f.minMinutes > 0 && d < f.minMinutes * 60L) return false
    if (d > 0 && f.maxMinutes > 0 && d > f.maxMinutes * 60L) return false
    if (f.hideLive && isLive(i)) return false
    if (f.hidePremieres && isUpcoming(i, now)) return false
    if (f.hideWatched && watched(id) >= WATCHED) return false
    return true
}

/** Live now (NewPipe's mark; RSS has none). */
fun isLive(i: StreamInfoItem) = i.streamType == StreamType.LIVE_STREAM || i.streamType == StreamType.AUDIO_LIVE_STREAM

/** A premiere or a scheduled stream that hasn't started: a date ahead, or YouTube's "Premieres …" text. */
fun isUpcoming(i: StreamInfoItem, now: Long) =
    (i.uploadDate?.instant?.toEpochMilli() ?: 0L) > now || i.textualUploadDate?.contains("premiere", ignoreCase = true) == true

/** When an upcoming video starts, if YouTube said (NewPipe reads the scheduled time into the upload date). */
fun startOf(i: StreamInfoItem, now: Long): Long? = i.uploadDate?.instant?.toEpochMilli()?.takeIf { isUpcoming(i, now) }

/** "live", "upcoming" or "video": what a channel's bell is asked about. */
fun kindOf(i: StreamInfoItem, now: Long) = when {
    isLive(i) -> "live"
    isUpcoming(i, now) -> "upcoming"
    else -> "video"
}

/** Whether a channel's bell (Local.bells) lets an alert through: all (none chosen), "live" for live streams and premieres only, or "none". */
fun bellAllows(bell: String?, kind: String) = when (bell) {
    "none" -> false
    "live" -> kind != "video"
    else -> true
}

/** How long until a premiere's reminder: at once if it has started; none when its start isn't known or is over 30 days away. */
fun reminderDelay(at: Long?, now: Long): Long? = at?.takeIf { it > 0 && it - now <= 30 * 86_400_000L }?.let { (it - now).coerceAtLeast(0) }

/** A Short: YouTube marks some; RSS and feeds only link them as /shorts/. */
fun isShort(i: StreamInfoItem) = i.isShortFormContent || "/shorts/" in i.url

/** A playlist kept on the phone (Library › On this phone). Its videos are Watch entries: position 0, `at` = when added. */
/** A playlist on this phone; `autoClear`: a video leaves it once watched. */
data class Playlist(val id: String, val name: String, val items: List<Watch>, val at: Long = 0, val autoClear: Boolean = false)

fun Playlist.plus(w: Watch) = if (items.any { it.id == w.id }) this else copy(items = items + w)

/** The self-cleaning playlists that hold `id`, each without it. */
fun autoClear(playlists: List<Playlist>, id: String): List<Playlist> =
    playlists.filter { p -> p.autoClear && p.items.any { it.id == id } }.map { p -> p.copy(items = p.items.filter { it.id != id }) }

internal fun playlistOf(p: JsonNode) =
    Playlist(p.path("id").asText(), p.path("name").asText(), p.path("items").map(::watchNode), p.path("at").asLong(), p.path("autoClear").asBoolean(false))

internal fun ObjectNode.putPlaylist(p: Playlist): ObjectNode = apply {
    put("id", p.id).put("name", p.name).put("at", p.at).put("autoClear", p.autoClear).putArray("items").apply { p.items.forEach { addObject().putWatch(it) } }
}

fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { val x = removeAt(from); add(to.coerceIn(0, size), x) }

/** Imported playlists join one of the same name (any case) without duplicates, or come in as new ones. */
fun mergePlaylists(old: List<Playlist>, new: List<Playlist>, newId: () -> String): List<Playlist> {
    val out = old.toMutableList()
    new.forEach { n ->
        val i = out.indexOfFirst { it.name.equals(n.name, ignoreCase = true) }
        if (i >= 0) out[i] = n.items.fold(out[i]) { p, w -> p.plus(w) } else out += n.copy(id = newId())
    }
    return out
}

/** Moves `x` to the front, keeping at most `cap` items. */
fun <T> recent(list: MutableList<T>, x: T, cap: Int) {
    list.remove(x)
    list.add(0, x)
    while (list.size > cap) list.removeAt(list.lastIndex)
}

/** Whether to ask "Always … for this channel?": the same choice made on a second video of the channel. */
fun shouldAsk(prev: List<String>?, value: String, video: String, remembered: String?): Boolean =
    prev != null && prev[0] == value && prev[1] != video && remembered != value

// ---- watch time -------------------------------------------------------------------------------

/** The day a moment falls on, in the phone's zone ("2026-10-26"). */
fun dayKey(ms: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()

/** The last `n` days, oldest first. */
fun lastDays(n: Int, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<String> {
    val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return (n - 1 downTo 0).map { today.minusDays(it.toLong()).toString() }
}

/** Over `days`: each day's total (every device's), and the 3 channels watched most. */
fun recap(time: Map<String, Map<String, Map<String, Long>>>, days: List<String>): Pair<List<Long>, List<Pair<String, Long>>> {
    val totals = days.map { d -> time.values.sumOf { it[d]?.get("") ?: 0L } }
    val channels = HashMap<String, Long>()
    time.values.forEach { dev -> days.forEach { d -> dev[d]?.forEach { (c, ms) -> if (c.isNotEmpty()) channels[c] = (channels[c] ?: 0L) + ms } } }
    return totals to channels.entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key }).take(3).map { it.key to it.value }
}

/** The nudges (Settings › History & privacy): a daily limit and a break after (minutes, 0 = off), bedtime from–to (minutes of the day, -1 = off). */
data class Limits(val dailyMin: Int = 0, val breakMin: Int = 0, val bedFrom: Int = -1, val bedTo: Int = -1)

/** Whether minute `m` of the day is between `from` and `to`, across midnight too. */
fun inWindow(m: Int, from: Int, to: Int) = if (from <= to) m in from until to else m >= from || m < to

/** Which nudge is due: "limit", "break" or "bedtime", each once (`shown`: today's and this session's). */
fun nudge(minuteOfDay: Int, todayMs: Long, sessionMs: Long, l: Limits, shown: Set<String>): String? = when {
    l.dailyMin > 0 && todayMs >= l.dailyMin * 60_000L && "limit" !in shown -> "limit"
    l.breakMin > 0 && sessionMs >= l.breakMin * 60_000L && "break" !in shown -> "break"
    l.bedFrom >= 0 && l.bedTo >= 0 && inWindow(minuteOfDay, l.bedFrom, l.bedTo) && "bedtime" !in shown -> "bedtime"
    else -> null
}

/** This phone's own id for watch time (and sync later): random, in its own prefs file, so never in a backup. */
object Device {
    val id: String by lazy {
        val p = App.instance.getSharedPreferences("device", Context.MODE_PRIVATE)
        p.getString("id", null) ?: UUID.randomUUID().toString().also { p.edit().putString("id", it).apply() }
    }
}

/** A named set of channels, shown as a chip above Subscriptions. */
data class Group(val name: String, val ids: Set<String>)

/**
 * The small things kept on the phone (local.json): feed rules (hidden videos, muted channels and words), channel
 * groups, per-channel settings, past searches, the last Subscriptions visit and what the new-videos check saw.
 * None of it leaves the phone, except in a backup the user saves.
 */
object Local {
    val hidden = mutableStateListOf<String>()
    /** Muted channels: the channel id (or its URL when no id is known) and the name, for Settings. */
    val muted = mutableStateListOf<Sub>()
    val words = mutableStateListOf<String>()
    val groups = mutableStateListOf<Group>()
    val searches = mutableStateListOf<String>()
    /** Channel id → setting (speed, captions, audio, silence) → value. */
    val memo = mutableStateMapOf<String, Map<String, String>>()
    /** "channel/setting" → [value, video id]: the last choice, until it is made a second time. */
    private val pending = HashMap<String, List<String>>()
    var subsVisit = 0L
        private set
    /** Video ids the new-videos check has already seen, newest first. */
    val notified = ArrayList<String>()
    /** Notifications already shown in Notifications, newest first; the bell counts the others. */
    val seenNotes = mutableStateListOf<String>()
    val playlists = mutableStateListOf<Playlist>()
    /** Channels whose new videos download by themselves (auto-downloads, NewVideosWorker). */
    val autoDl = mutableStateListOf<Sub>()
    /** A channel's bell: "live" (live streams and premieres only) or "none"; channels not here alert about everything. */
    val bells = mutableStateMapOf<String, String>()
    /** Premieres and scheduled streams with a reminder: video id → when they start. */
    val reminders = mutableStateMapOf<String, Long>()
    /** Deletions, for sync: "w:<video id>", "s:<channel id>", "p:<playlist id>" → when; the last 90 days. */
    val gone = HashMap<String, Long>()
    /** When each section sync keeps whole last changed: "rules" (hidden videos, muted channels and words), "groups", "bells". */
    private val sectionAt = HashMap<String, Long>()
    /** Watch time: device id → day → channel name ("" = the day's total) → ms, the last 90 days. */
    val time = HashMap<String, HashMap<String, HashMap<String, Long>>>()
    private var timeSavedAt = 0L
    private var file: File? = null
    private var saving: Job? = null

    fun init(dir: File) {
        file = File(dir, "local.json")
        load(runCatching { json.readTree(file) }.getOrNull())
    }

    fun load(n: JsonNode?) {
        hidden.clear(); muted.clear(); words.clear(); groups.clear(); searches.clear(); memo.clear(); pending.clear(); notified.clear(); seenNotes.clear()
        playlists.clear(); autoDl.clear(); bells.clear(); reminders.clear(); time.clear(); gone.clear(); sectionAt.clear()
        subsVisit = 0
        n ?: return
        n.path("hidden").forEach { hidden += it.asText() }
        n.path("muted").forEach { muted += Sub(it.path("id").asText(), it.path("name").asText()) }
        n.path("words").forEach { words += it.asText() }
        n.path("groups").forEach { g -> groups += Group(g.path("name").asText(), g.path("ids").map { it.asText() }.toSet()) }
        n.path("searches").forEach { searches += it.asText() }
        n.path("memo").fields().forEach { (ch, m) -> memo[ch] = m.fields().asSequence().associate { (k, v) -> k to v.asText() } }
        n.path("pending").fields().forEach { (k, v) -> pending[k] = v.map { it.asText() } }
        subsVisit = n.path("subsVisit").asLong()
        n.path("notified").forEach { notified += it.asText() }
        n.path("seenNotes").forEach { seenNotes += it.asText() }
        n.path("playlists").forEach { p -> playlists += playlistOf(p) }
        n.path("autoDl").forEach { autoDl += Sub(it.path("id").asText(), it.path("name").asText()) }
        n.path("bells").fields().forEach { (k, v) -> bells[k] = v.asText() }
        val old = System.currentTimeMillis() - 86_400_000L
        n.path("reminders").fields().forEach { (k, v) -> if (v.asLong() > old) reminders[k] = v.asLong() }
        n.path("gone").fields().forEach { (k, v) -> gone[k] = v.asLong() }
        n.path("sectionAt").fields().forEach { (k, v) -> sectionAt[k] = v.asLong() }
        n.path("time").fields().forEach { (dev, days) ->
            time[dev] = HashMap<String, HashMap<String, Long>>().apply { days.fields().forEach { (d, ch) -> this[d] = HashMap<String, Long>().apply { ch.fields().forEach { (c, ms) -> this[c] = ms.asLong() } } } }
        }
    }

    fun node(): ObjectNode = json.createObjectNode().apply {
        putArray("hidden").apply { hidden.forEach { add(it) } }
        putArray("muted").apply { muted.forEach { addObject().put("id", it.id).put("name", it.name) } }
        putArray("words").apply { words.forEach { add(it) } }
        putArray("groups").apply { groups.forEach { g -> addObject().put("name", g.name).putArray("ids").apply { g.ids.forEach { add(it) } } } }
        putArray("searches").apply { searches.forEach { add(it) } }
        putObject("memo").apply { memo.forEach { (ch, m) -> putObject(ch).apply { m.forEach { (k, v) -> put(k, v) } } } }
        putObject("pending").apply { pending.forEach { (k, v) -> putArray(k).apply { v.forEach { add(it) } } } }
        put("subsVisit", subsVisit)
        putArray("notified").apply { notified.forEach { add(it) } }
        putArray("seenNotes").apply { seenNotes.forEach { add(it) } }
        putArray("playlists").apply { playlists.forEach { addObject().putPlaylist(it) } }
        putArray("autoDl").apply { autoDl.forEach { addObject().put("id", it.id).put("name", it.name) } }
        putObject("bells").apply { bells.forEach { (k, v) -> put(k, v) } }
        putObject("reminders").apply { reminders.forEach { (k, v) -> put(k, v) } }
        putObject("gone").apply { gone.forEach { (k, v) -> put(k, v) } }
        putObject("sectionAt").apply { sectionAt.forEach { (k, v) -> put(k, v) } }
        putObject("time").apply { time.forEach { (dev, days) -> putObject(dev).apply { days.forEach { (d, ch) -> putObject(d).apply { ch.forEach { (c, ms) -> put(c, ms) } } } } } }
    }

    /** Saves a second after the last change, so a burst of changes (a speed slider) is one write. */
    fun save() {
        Sync.changed()
        if (saving?.isActive == true) return
        saving = App.scope.launch {
            delay(1000)
            saveNow()
        }
    }

    suspend fun saveNow() {
        val f = file ?: return
        val text = json.writeValueAsString(node())
        withContext(disk) { writeAtomically(f, text) }
    }

    fun hide(id: String) {
        if (id in hidden) return
        hidden += id
        touched("rules")
        while (hidden.size > 2000) hidden.removeAt(0)
        save()
    }
    fun unhide(id: String) { hidden.remove(id); touched("rules"); save() }
    fun mute(s: Sub) { if (muted.none { it.id == s.id }) { muted += s; touched("rules"); save() } }
    fun unmute(id: String) { muted.removeAll { it.id == id }; touched("rules"); save() }
    fun addWord(w: String) {
        val t = w.trim()
        if (t.isNotEmpty() && words.none { it.equals(t, ignoreCase = true) }) { words += t; touched("rules"); save() }
    }
    fun removeWord(w: String) { words.remove(w); touched("rules"); save() }
    fun putGroup(old: String?, g: Group) {
        touched("groups")
        val i = groups.indexOfFirst { it.name == (old ?: g.name) }
        if (i >= 0) groups[i] = g else groups += g
        save()
    }
    fun deleteGroup(name: String) { groups.removeAll { it.name == name }; touched("groups"); save() }
    fun addSearch(q: String) { if (!Incognito.on) { recent(searches, q, 20); save() } }

    fun newPlaylistId() = UUID.randomUUID().toString().take(12)
    fun putPlaylist(p: Playlist) {
        unbury("p:${p.id}")
        @Suppress("NAME_SHADOWING") val p = p.copy(at = System.currentTimeMillis())
        val i = playlists.indexOfFirst { it.id == p.id }
        if (i >= 0) playlists[i] = p else playlists += p
        save()
    }
    /** `id` was just watched: it leaves the self-cleaning playlists (Undo puts it back). */
    fun useWatched(id: String) {
        val before = playlists.filter { p -> p.autoClear && p.items.any { it.id == id } }
        if (before.isEmpty()) return
        autoClear(before, id).forEach(::putPlaylist)
        Snack.show("Removed from ${before.joinToString { it.name }}", "Undo", long = true) { before.forEach(::putPlaylist) } // not asked for: time to notice
    }
    fun deletePlaylist(id: String) { playlists.removeAll { it.id == id }; bury("p:$id"); save() }
    fun setPlaylists(list: List<Playlist>) { playlists.clear(); playlists.addAll(list); save() }
    fun useAutoDl(s: Sub, on: Boolean) {
        autoDl.removeAll { it.id == s.id }
        if (on) autoDl += s
        save()
    }
    /** Watch time on this phone: the day's total, and the channel's unless it's null (incognito). Written at most once a minute. */
    fun addTime(channel: String?, ms: Long, now: Long) {
        val days = time.getOrPut(Device.id) { HashMap() }
        val day = days.getOrPut(dayKey(now)) { HashMap() }
        day[""] = (day[""] ?: 0L) + ms
        if (!channel.isNullOrEmpty()) day[channel] = (day[channel] ?: 0L) + ms
        if (now - timeSavedAt < 60_000) return
        timeSavedAt = now
        val oldest = dayKey(now - 90 * 86_400_000L)
        time.values.forEach { d -> d.keys.removeAll { it < oldest } }
        save()
    }

    fun bury(key: String) { gone[key] = System.currentTimeMillis(); save() }
    fun unbury(key: String) { if (gone.remove(key) != null) save() }
    private fun touched(section: String) { sectionAt[section] = System.currentTimeMillis() }

    /** The sections sync keeps whole, as JSON with when each changed. */
    fun sections(): Map<String, Section> = mapOf(
        "rules" to Section(sectionAt["rules"] ?: 0, json.writeValueAsString(json.createObjectNode().apply {
            putArray("hidden").apply { hidden.forEach { add(it) } }
            putArray("muted").apply { muted.forEach { addObject().put("id", it.id).put("name", it.name) } }
            putArray("words").apply { words.forEach { add(it) } }
        })),
        "groups" to Section(sectionAt["groups"] ?: 0, json.writeValueAsString(json.createArrayNode().apply {
            groups.forEach { g -> addObject().put("name", g.name).putArray("ids").apply { g.ids.sorted().forEach { add(it) } } }
        })),
        "bells" to Section(sectionAt["bells"] ?: 0, json.writeValueAsString(json.createObjectNode().apply { bells.toSortedMap().forEach { (k, v) -> put(k, v) } })),
    )

    /** Sync's merged sections in place of these (the ones that differ). */
    fun useSections(s: Map<String, Section>) {
        val now = sections()
        for ((k, sec) in s) {
            if (sec == now[k]) continue
            val n = json.readTree(sec.data)
            when (k) {
                "rules" -> {
                    hidden.clear(); n.path("hidden").forEach { hidden += it.asText() }
                    muted.clear(); n.path("muted").forEach { muted += Sub(it.path("id").asText(), it.path("name").asText()) }
                    words.clear(); n.path("words").forEach { words += it.asText() }
                }
                "groups" -> { groups.clear(); n.forEach { g -> groups += Group(g.path("name").asText(), g.path("ids").map { it.asText() }.toSet()) } }
                "bells" -> { bells.clear(); n.fields().forEach { (c, b) -> bells[c] = b.asText() } }
            }
            sectionAt[k] = sec.at
        }
        save()
    }

    fun useTime(t: Map<String, Map<String, Map<String, Long>>>) {
        time.clear()
        t.forEach { (dev, days) -> time[dev] = HashMap(days.mapValues { HashMap(it.value) }) }
    }

    /** Sync's merged deletions (the last 90 days). */
    fun useGone(g: Map<String, Long>) {
        val old = System.currentTimeMillis() - 90 * 86_400_000L
        gone.clear()
        gone.putAll(g.filterValues { it > old })
        save()
    }

    fun useBell(channel: String, bell: String) {
        if (bell == "all") bells.remove(channel) else bells[channel] = bell
        touched("bells")
        save()
    }
    internal fun setPlaylistsForTest(list: List<Playlist>) { playlists.clear(); playlists.addAll(list) }
    fun removeSearch(q: String) { searches.remove(q); save() }
    fun clearSearches() { searches.clear(); save() }

    fun seeNotes(ids: List<String>) {
        val new = ids.filter { it !in seenNotes }
        if (new.isEmpty()) return
        seenNotes.addAll(0, new)
        while (seenNotes.size > 500) seenNotes.removeAt(seenNotes.lastIndex)
        save()
    }

    /** Marks a visit to Subscriptions; returns when the one before was (0 for the first). */
    fun visitSubs(): Long = subsVisit.also { subsVisit = System.currentTimeMillis(); save() }

    /** Records a choice; true when it is time to ask "Always … for this channel?". */
    fun noticed(channel: String, key: String, value: String, video: String): Boolean {
        val k = "$channel/$key"
        val ask = shouldAsk(pending[k], value, video, memo[channel]?.get(key))
        pending[k] = listOf(value, video)
        save()
        return ask
    }
    fun remember(channel: String, key: String, value: String) { memo[channel] = memo[channel].orEmpty() + (key to value); save() }
    fun forget(channel: String) {
        memo.remove(channel)
        pending.keys.removeAll { it.startsWith("$channel/") }
        save()
    }

    /**
     * What a feed shows (Home, Subscriptions, Up next, Notifications): the rules, plus Settings' "Hide in all feeds"
     * (live, upcoming, watched). Search, channels, playlists and history show everything: they were asked for.
     */
    fun <T : InfoItem> feed(items: List<T>): List<T> = filter(items, App.prefs.feedHide)

    /** What a feed shows of `items` (see keep()); Subscriptions' filter adds the length; without one, only the rules (Chat, alerts). */
    fun <T : InfoItem> filter(items: List<T>, f: FeedFilter? = null): List<T> {
        val h = hidden.toHashSet()
        val m = muted.mapTo(HashSet()) { it.id }
        val w = words.toList()
        val now = System.currentTimeMillis()
        val shorts = App.prefs.hideShorts
        return items.filter { it !is StreamInfoItem || keep(it, h, m, w, Watched::fraction, f, now, shorts) }
    }
}

// ---- backup -----------------------------------------------------------------------------------

/** Settings as JSON: Prefs only stores booleans, ints, strings and string sets, so each type reads back as itself. */
fun prefsNode(all: Map<String, *>): ObjectNode = json.createObjectNode().apply {
    all.forEach { (k, v) ->
        when (v) {
            is Boolean -> put(k, v)
            is Int -> put(k, v)
            is Long -> put(k, v)
            is String -> put(k, v)
            is Set<*> -> putArray(k).apply { v.forEach { add(it.toString()) } }
        }
    }
}

fun prefsValues(n: JsonNode): Map<String, Any> = n.fields().asSequence().mapNotNull { (k, v) ->
    when {
        v.isBoolean -> k to v.asBoolean()
        v.isInt -> k to v.asInt()
        v.isLong -> k to v.asLong()
        v.isTextual -> k to v.asText()
        v.isArray -> k to v.map { it.asText() }.toSet()
        else -> null
    }
}.toMap()

/** Settings, subscriptions, watch progress and the local rules in one file. The account session is never in it. */
fun exportBackup(ctx: Context): String {
    val root = json.createObjectNode().put("app", "atube").put("version", 1)
    root.set<JsonNode>("prefs", prefsNode(ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).all))
    root.set<JsonNode>("subs", json.createArrayNode().apply { App.subs.list.forEach { addObject().put("id", it.id).put("name", it.name).put("avatar", it.avatar) } })
    root.set<JsonNode>("watched", Watched.node())
    root.set<JsonNode>("local", Local.node())
    return json.writeValueAsString(root)
}

/**
 * Restores a backup: settings, watch progress and rules are replaced, and its subscriptions are added to the
 * ones here (nothing is unsubscribed). The caller recreates the activity, so every screen reads the new settings.
 */
suspend fun importBackup(ctx: Context, text: String) {
    val root = json.readTree(text)
    require(root.path("app").asText() == "atube") { "This isn't an Atube backup" }
    val e = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().clear()
    prefsValues(root.path("prefs")).forEach { (k, v) ->
        when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Long -> e.putLong(k, v)
            is String -> e.putString(k, v)
            is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
        }
    }
    e.commit()
    App.prefs = Prefs(ctx)
    Sound.apply() // the restored equalizer, boost and stable volume
    Local.load(root.path("local"))
    Local.saveNow()
    Watched.load(root.path("watched"))
    Watched.save()
    App.subs.addAll(root.path("subs").map { Sub(it.path("id").asText(), it.path("name").asText(), it.path("avatar").textValue()) })
}
