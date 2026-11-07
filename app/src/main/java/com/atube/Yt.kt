package com.atube

import android.util.Log
import com.grack.nanojson.JsonBuilder
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import java.io.IOException
import java.net.URLDecoder
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.ListInfo
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.feed.FeedInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream

val YT = ServiceList.YouTube

suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

suspend fun stream(url: String): StreamInfo = io { StreamInfo.getInfo(YT, url) }
suspend fun channel(url: String): ChannelInfo = io { ChannelInfo.getInfo(YT, url) }
/**
 * A channel's newest videos: its RSS feed (one small request, exact dates), or its Videos tab when the feed fails.
 * YouTube's feeds have outages that last hours or days (every feed answered 404 on 2026-10-14).
 */
suspend fun feed(channelUrl: String): List<StreamInfoItem> = io {
    runCatching { FeedInfo.getInfo(YT, channelUrl).relatedItems }.getOrElse { videosTab(channelUrl) }
}

/** The first page of a channel's Videos tab (about 30, with approximate dates). Blocking. */
fun videosTab(channelUrl: String): List<StreamInfoItem> =
    ChannelTabInfo.getInfo(YT, YT.channelTabLHFactory.fromQuery(YT.channelLHFactory.getId(channelUrl), listOf(ChannelTabs.VIDEOS), ""))
        .relatedItems.filterIsInstance<StreamInfoItem>()

typealias Chunk<T> = Pair<List<T>, Page?>
/** First page, then each next page; Paged in Browse.kt drives it. */
typealias Pages<T> = Pair<suspend () -> Chunk<T>, suspend (Page) -> Chunk<T>>

private fun <T : InfoItem> ListExtractor.InfoItemsPage<T>.chunk(): Chunk<T> = items to nextPage.takeIf { hasNextPage() }
private fun <T : InfoItem> ListInfo<T>.chunk(): Chunk<T> = relatedItems to nextPage.takeIf { hasNextPage() }

/**
 * Search filters, in YouTube's own numbers. type: 1 videos, 2 channels, 3 playlists. date: 1 last hour, 2 today,
 * 3 this week, 4 this month, 5 this year. length: 4 under 3 min, 5 from 3 to 20, 2 over 20. sort: 3 popularity
 * (0 relevance). YouTube ignores sorting by date or rating since its January 2026 change, so those aren't offered.
 */
data class SearchFilter(val type: Int = 0, val date: Int = 0, val length: Int = 0, val sort: Int = 0) {
    val none get() = this == SearchFilter()
}

/**
 * A filter as YouTube's `sp`: protobuf with the sort in field 1, a message of date (1), type (2) and length (3) in
 * field 2, and field 30 = 1 (results even under a crisis-resources panel, as NewPipe sends), in URL-safe Base64
 * with `=` written %3D, the way NewPipe writes its own type filter.
 */
fun searchParams(f: SearchFilter): String {
    val inner = listOf(0x08 to f.date, 0x10 to f.type, 0x18 to f.length).filter { it.second > 0 }.flatMap { listOf(it.first, it.second) }
    val bytes = buildList {
        if (f.sort > 0) addAll(listOf(0x08, f.sort))
        if (inner.isNotEmpty()) { add(0x12); add(inner.size); addAll(inner) }
        addAll(listOf(0xF0, 0x01, 0x01))
    }
    return Base64.getUrlEncoder().encodeToString(ByteArray(bytes.size) { bytes[it].toByte() }).replace("=", "%3D")
}

/**
 * Search, page by page. With a filter it's YouTube's own search call with `sp` (NewPipe filters only by type), read
 * like the account's pages; a length filter also drops live streams, which YouTube lets through.
 */
fun searchPages(q: String, f: SearchFilter = SearchFilter()): Pages<InfoItem> {
    if (f.none) {
        val handler = YT.searchQHFactory.fromQuery(q)
        return Pair(
            { io { SearchInfo.getInfo(YT, handler).chunk() } },
            { p -> io { SearchInfo.getMoreItems(YT, handler, p).chunk() } },
        )
    }
    val sp = searchParams(f)
    // a length filter drops live streams (they have no length)
    return publicPages("search", { f.length == 0 || it !is StreamInfoItem || it.duration > 0 }) { value("query", q); value("params", sp) }
}

/** youtube.com's own API without the session's cookies: watch pages, channel pages, filtered search. Blocking. */
internal fun publicJson(endpoint: String, extra: JsonBuilder<JsonObject>.() -> Unit): JsonObject =
    http.newCall(Session.request(endpoint, extra).build()).execute().use { r ->
        if (!r.isSuccessful) throw IOException("YouTube answered HTTP ${r.code}")
        JsonParser.`object`().from(r.body!!.string())
    }

/** A public list page by page: the first request, then each "load more" token (Session's `walk` and parsers). */
fun publicPages(endpoint: String, keep: (InfoItem) -> Boolean = { true }, first: JsonBuilder<JsonObject>.() -> Unit): Pages<InfoItem> {
    suspend fun page(extra: JsonBuilder<JsonObject>.() -> Unit): Chunk<InfoItem> = io {
        val (found, next) = walk(publicJson(endpoint, extra))
        Session.items(found).filter(keep) to next?.let { Page(YT_ORIGIN, it) }
    }
    return Pair({ page(first) }, { p -> page { value("continuation", p.id) } })
}

/** The channel tabs Atube shows, in this order, with their labels. */
private val TABS = listOf(ChannelTabs.VIDEOS to "Videos", ChannelTabs.SHORTS to "Shorts", ChannelTabs.LIVESTREAMS to "Live", ChannelTabs.PLAYLISTS to "Playlists")

/** The tabs this channel has, of Videos, Shorts, Live and Playlists. */
fun channelTabs(info: ChannelInfo): List<Pair<String, ListLinkHandler>> =
    TABS.mapNotNull { (filter, label) -> info.tabs.firstOrNull { filter in it.contentFilters }?.let { label to it } }

fun tabPages(tab: ListLinkHandler): Pages<InfoItem> = Pair(
    { io { ChannelTabInfo.getInfo(YT, tab).chunk() } },
    { p -> io { ChannelTabInfo.getMoreItems(YT, tab, p).chunk() } },
)

/**
 * What a channel page has beyond NewPipe's tabs, from one public `browse` of its Videos tab: the sort chips (Latest,
 * Popular, Oldest, in YouTube's own words) with their tokens, each tab's `params` by the last part of its link
 * ("posts"), the in-channel search's `params`, and the About page's token.
 */
class ChannelExtras(val id: String, val sorts: List<Pair<String, String>>, val tabs: Map<String, String>, val search: String?, val about: String?)

fun parseChannelExtras(id: String, root: JsonObject): ChannelExtras {
    fun decoded(p: String?) = p?.let { URLDecoder.decode(it, "UTF-8") }
    val sorts = find(root, "chipBarViewModel")?.getArray("chips").orEmpty().mapNotNull { c ->
        val v = (c as? JsonObject)?.getObject("chipViewModel") ?: return@mapNotNull null
        val token = find(v, "continuationCommand")?.getString("token") ?: return@mapNotNull null
        v.getString("text", "") to token
    }
    val tabs = root.getObject("contents").getObject("twoColumnBrowseResultsRenderer").getArray("tabs").mapNotNull { t ->
        val e = (t as? JsonObject)?.getObject("tabRenderer")?.getObject("endpoint") ?: return@mapNotNull null
        val url = e.getObject("commandMetadata").getObject("webCommandMetadata").getString("url") ?: return@mapNotNull null
        url.substringAfterLast('/') to (decoded(e.getObject("browseEndpoint").getString("params")) ?: return@mapNotNull null)
    }.toMap()
    val search = find(root, "expandableTabRenderer")?.let { find(it, "browseEndpoint") }?.getString("params")
    val about = find(root, "descriptionPreviewViewModel")?.let { find(it, "continuationCommand") }?.getString("token")
    return ChannelExtras(id, sorts, tabs, decoded(search), about)
}

/** One public call per channel page, when it first needs sorting, search, posts or About. */
suspend fun channelExtras(id: String): ChannelExtras = io { parseChannelExtras(id, publicJson("browse") { value("browseId", id); value("params", "EgZ2aWRlb3PyBgQKAjoA") }) }

/** A list's items page by page, up to `limit` (Download all, Download newest…). */
suspend fun <T> collect(pages: Pages<T>, limit: Int): List<T> {
    var (items, next) = pages.first()
    val out = items.toMutableList()
    while (out.size < limit) {
        val p = next ?: break
        pages.second(p).let { (i, n) -> out += i; next = n }
    }
    return out.take(limit)
}

/** A video's related videos from its watch page (public `next`): For you's seeds that have none kept. */
suspend fun related(id: String): List<StreamInfoItem> = io { Session.items(walk(publicJson("next") { value("videoId", id) }).first).filterIsInstance<StreamInfoItem>() }

/** A sort chip's videos (Popular, Oldest…). */
fun sortedPages(token: String): Pages<InfoItem> = publicPages("browse") { value("continuation", token) }

/** A search inside one channel. */
fun channelSearch(e: ChannelExtras, q: String): Pages<InfoItem> = publicPages("browse") { value("browseId", e.id); value("params", e.search.orEmpty()); value("query", q) }

/** A channel's uploads as a playlist (UC… → UU…), for Play all and Shuffle. */
fun uploadsUrl(channelId: String): String? = channelId.takeIf { it.startsWith("UC") }?.let { "https://www.youtube.com/playlist?list=UU${it.drop(2)}" }

/** A channel's About page: description, links, and the facts YouTube lists (subscribers, videos, views, joined, country). */
data class About(val description: String, val links: List<Pair<String, String>>, val facts: List<String>)

fun parseAbout(root: JsonObject): About? {
    val m = find(root, "aboutChannelViewModel") ?: return null
    fun s(k: String) = when (val v = m[k]) { is String -> v; is JsonObject -> v.getString("content") ?: text(v); else -> null }
    val links = m.getArray("links").mapNotNull { l ->
        val v = (l as? JsonObject)?.getObject("channelExternalLinkViewModel")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val shown = v.getObject("link").getString("content") ?: return@mapNotNull null
        (v.getObject("title").getString("content") ?: shown) to (find(v, "urlEndpoint")?.getString("url")?.let(::unwrapRedirect) ?: "https://$shown")
    }
    val facts = listOf("subscriberCountText", "videoCountText", "viewCountText", "joinedDateText", "country", "displayCanonicalChannelUrl").mapNotNull(::s)
    return About(s("description").orEmpty(), links, facts)
}

/** YouTube's /redirect?q=<link> wrapper, taken off. */
fun unwrapRedirect(url: String): String = url.toHttpUrlOrNull()?.takeIf { it.encodedPath == "/redirect" }?.queryParameter("q") ?: url

suspend fun channelAbout(token: String): About? = io { parseAbout(publicJson("browse") { value("continuation", token) }) }

/** A channel's post: its text, when, likes, and what's attached (a picture, a video, or a poll's choices and votes). */
data class Post(val id: String, val text: String, val time: String?, val likes: String?, val image: String?, val video: StreamInfoItem?, val poll: List<String>, val votes: String?)

/** A Posts page: the posts, and the next page's token (the header's About panel has tokens of its own, so it's left out). */
fun parsePosts(root: JsonObject): Pair<List<Post>, String?> {
    val posts = mutableListOf<Post>()
    var next: String? = null
    fun visit(v: Any?) {
        when (v) {
            is JsonObject -> for ((k, x) in v) when {
                k == "header" || k == "engagementPanels" -> Unit
                k == "backstagePostThreadRenderer" && x is JsonObject -> postOf(x.getObject("post"))?.let(posts::add)
                k == "continuationItemRenderer" && x is JsonObject -> find(x, "continuationCommand")?.getString("token")?.let { next = it }
                else -> visit(x)
            }
            is com.grack.nanojson.JsonArray -> v.forEach(::visit)
        }
    }
    visit(root)
    return posts to next
}

private fun postOf(post: JsonObject): Post? {
    val b = post.getObject("backstagePostRenderer").takeIf { it.isNotEmpty() } ?: return null
    val att = b.getObject("backstageAttachment")
    val img = att.getObject("backstageImageRenderer").takeIf { it.isNotEmpty() }
        ?: (att.getObject("postMultiImageRenderer").getArray("images").firstOrNull() as? JsonObject)?.getObject("backstageImageRenderer")
    val image = (img?.getObject("image")?.getArray("thumbnails")?.lastOrNull() as? JsonObject)?.getString("url")?.let { if (it.startsWith("//")) "https:$it" else it }
    val video = att.getObject("videoRenderer").takeIf { it.isNotEmpty() }?.let { v -> runCatching { Session.items(listOf("videoRenderer" to v)).firstOrNull() as? StreamInfoItem }.getOrNull() }
    val poll = att.getObject("pollRenderer")
    return Post(
        b.getString("postId", ""), text(b.getObject("contentText")).orEmpty(), text(b.getObject("publishedTimeText")), text(b.getObject("voteCount")),
        image, video, poll.getArray("choices").mapNotNull { (it as? JsonObject)?.let { c -> text(c.getObject("text")) } }, text(poll.getObject("totalVotes")),
    )
}

fun postPages(id: String, params: String): Pages<Post> {
    suspend fun page(extra: JsonBuilder<JsonObject>.() -> Unit): Chunk<Post> = io { parsePosts(publicJson("browse", extra)).let { (p, n) -> p to n?.let { Page(YT_ORIGIN, it) } } }
    return Pair({ page { value("browseId", id); value("params", params) } }, { p -> page { value("continuation", p.id) } })
}

/** A public playlist by URL. */
fun playlistPages(url: String): Pages<InfoItem> = Pair(
    { io { PlaylistInfo.getInfo(YT, url).chunk() } },
    { p -> io { PlaylistInfo.getMoreItems(YT, url, p).chunk() } },
)

/** Comments of a video; with `replies`, the replies to one comment instead. */
fun commentPages(url: String, replies: Page? = null): Pages<CommentsInfoItem> = Pair(
    { io { Comments.asAccount { if (replies != null) CommentsInfo.getMoreItems(YT, url, replies).chunk() else CommentsInfo.getInfo(YT, url).chunk() } } },
    { p -> io { Comments.asAccount { CommentsInfo.getMoreItems(YT, url, p).chunk() } } },
)

/** The smallest image at least `min` px wide, else the largest. */
fun List<Image>.best(min: Int = 320): String? =
    (filter { it.width >= min }.minByOrNull { it.width } ?: maxByOrNull { it.width })?.url

/** What YouTube suggests for a half-typed search. */
suspend fun suggestions(q: String): List<String> = io { YT.suggestionExtractor.suggestionList(q) }

/** The start time in a link (t=90, t=90s, t=1m30s, start=90), in seconds. */
fun startSeconds(url: String): Long? {
    val v = Regex("""[?&#](?:t|start)=([0-9hms]+)""").find(url)?.groupValues?.get(1) ?: return null
    v.toLongOrNull()?.let { return it }
    val m = Regex("""^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?$""").find(v) ?: return null
    val (h, min, sec) = m.destructured
    return (h.toLongOrNull() ?: 0) * 3600 + (min.toLongOrNull() ?: 0) * 60 + (sec.toLongOrNull() ?: 0)
}

/** YouTube's "most replayed" graph for a video, from the website's own `next` call, without the session's cookies. */
suspend fun heatmap(id: String): Heatmap? = watchNext(id).heat

/** What a watch page (`next`, without cookies) has beyond NewPipe's info: most replayed, the comments' and the chat's tokens. */
class WatchNext(val heat: Heatmap?, val comments: String?, val chat: Pair<String, Boolean>?)

/** One `next` call per video (Playback), for most replayed, sorting the comments and the live chat. */
suspend fun watchNext(id: String): WatchNext = io {
    val root = publicJson("next") { value("videoId", id) }
    WatchNext(parseHeatmap(root), commentsToken(root), chatToken(root))
}

/** The comments' first page in a watch page: the section YouTube calls "comment-item-section". */
fun commentsToken(next: JsonObject): String? =
    findWhere(next) { it.getString("sectionIdentifier") == "comment-item-section" }?.let { find(it, "continuationCommand")?.getString("token") }

/** "Newest first" in the comments' sort menu (its second item), from their first page. */
fun newestToken(page: JsonObject): String? =
    (find(page, "sortFilterSubMenuRenderer")?.getArray("subMenuItems")?.getOrNull(1) as? JsonObject)?.let { find(it, "continuationCommand")?.getString("token") }

/**
 * `next`'s params that put one comment first ("Highlighted comment"), as in each comment's own link (`lc=`): a
 * protobuf of the comment's id (field 15) and {24: 0} (36), byte for byte YouTube's (checked 2026-10-30).
 */
fun highlightParams(commentId: String): String {
    val b = commentId.toByteArray()
    return java.util.Base64.getEncoder().encodeToString(byteArrayOf(0x7a, b.size.toByte()) + b + byteArrayOf(0xa2.toByte(), 0x02, 0x03, 0xc0.toByte(), 0x01, 0x00))
}

/** The comments with one of them first (a notification's), then the rest in YouTube's order. */
fun highlightedCommentPages(url: String, id: String, commentId: String): Pages<CommentsInfoItem> = Pair(
    {
        io {
            val first = commentsToken(publicJson("next") { value("videoId", id); value("params", highlightParams(commentId)) })
                ?: throw IOException("This video's comments are turned off")
            Comments.asAccount { CommentsInfo.getMoreItems(YT, url, Page(url, first)).chunk() }
        }
    },
    { p -> io { Comments.asAccount { CommentsInfo.getMoreItems(YT, url, p).chunk() } } },
)

/**
 * The comments newest first: YouTube's own two steps (the first page, which carries the sort menu, then its
 * "Newest first"); NewPipe reads the pages from there.
 */
fun newestCommentPages(url: String, id: String): Pages<CommentsInfoItem> = Pair(
    {
        io {
            val first = commentsToken(publicJson("next") { value("videoId", id) }) ?: throw IOException("This video's comments are turned off")
            val newest = newestToken(publicJson("next") { value("continuation", first) }) ?: throw IOException("These comments can't be sorted")
            Comments.asAccount { CommentsInfo.getMoreItems(YT, url, Page(url, newest)).chunk() }
        }
    },
    { p -> io { Comments.asAccount { CommentsInfo.getMoreItems(YT, url, p).chunk() } } },
)

/** A link that starts at `sec` (Share at the current time). */
fun withTime(url: String, sec: Long): String = url + (if ('?' in url) "&" else "?") + "t=${sec}s"

/**
 * Stream info fetched ahead of a tap: when a finger rests on a card, and for what plays next. An entry is used
 * once, and only while fresh, because stream URLs expire after a few hours.
 * ponytail: only the extraction is done ahead (the slow part); the first media bytes still load on play.
 */
object Prefetch {
    private class Entry(val at: Long, val info: Deferred<StreamInfo>)
    private val cache = LinkedHashMap<String, Entry>()

    private fun Entry.fresh() = System.currentTimeMillis() - at < 30 * 60_000

    fun warm(url: String) {
        val id = videoId(url) ?: return
        if (cache[id]?.fresh() == true) return
        cache[id] = Entry(System.currentTimeMillis(), App.scope.async { stream(url) })
        while (cache.size > 6) cache.remove(cache.keys.first())
    }

    suspend fun take(url: String): StreamInfo {
        val e = videoId(url)?.let { cache.remove(it) }
        if (e != null && e.fresh()) {
            try {
                return e.info.await()
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                Log.d("Atube", "prefetch of $url failed, fetching again", x)
            }
        }
        return stream(url)
    }
}

fun videoId(url: String): String? = runCatching { YT.streamLHFactory.getId(url) }.getOrNull()
fun channelId(url: String): String? = runCatching { YT.channelLHFactory.getId(url) }.getOrNull()?.removePrefix("channel/")

// ---- stream choice (pure, unit-tested) ---------------------------------------------------------

/** Decoder MIME for a YouTube codec string; null for codecs Atube doesn't play (HDR, unknown). */
fun codecMime(codec: String?): String? = when {
    codec == null -> null
    // ponytail: HDR is skipped because TextureView can't show it. VP9 profile 2 and 10-bit AV1 are the HDR itags.
    codec.startsWith("vp09.02") || Regex("""^av01\.\d\.\d+[MH]\.10""").containsMatchIn(codec) -> null
    codec.startsWith("av01") -> "video/av01"
    codec.startsWith("vp9") || codec.startsWith("vp09") -> "video/x-vnd.on2.vp9"
    codec.startsWith("avc1") -> "video/avc"
    else -> null
}

/** Most efficient first: at the same height, a smaller file for the same picture. */
private val CODEC_RANK = listOf("video/av01", "video/x-vnd.on2.vp9", "video/avc")

private fun VideoStream.playable() = isUrl && deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && codecMime(codec) != null

/** Heights the quality picker offers, highest first: only what this phone can decode. */
fun heights(streams: List<VideoStream>, decodes: (String) -> Boolean): List<Int> = sizes(streams, decodes).map { it.first }

/** The same, each with its best frame rate, for labels like "1080p60". */
/** A stream's "p": its short side, so a portrait Short's 1080×1920 is 1080p like YouTube says (and the quality cap means the same). */
val VideoStream.lines get() = if (width > 0) minOf(width, height) else height

fun sizes(streams: List<VideoStream>, decodes: (String) -> Boolean): List<Pair<Int, Int>> =
    streams.filter { it.playable() && decodes(codecMime(it.codec)!!) }.groupBy { it.lines }.map { (h, s) -> h to s.maxOf { it.fps } }.sortedByDescending { it.first }

/** A quality's name: "1080p60", "720p". */
fun qualityLabel(h: Int, fps: Int) = "${h}p" + if (fps > 30) "$fps" else ""

/**
 * The highest stream at or below `max` px that the phone decodes, trying hardware decoders first.
 * At equal height: higher frame rate, then the more efficient codec.
 */
fun pickVideo(streams: List<VideoStream>, max: Int, hw: (String) -> Boolean, any: (String) -> Boolean): VideoStream? {
    val ok = streams.filter { it.playable() }
    fun best(decodes: (String) -> Boolean) = ok.filter { it.lines <= max && decodes(codecMime(it.codec)!!) }
        .maxWithOrNull(compareBy<VideoStream> { it.lines }.thenBy { it.fps }.thenByDescending { CODEC_RANK.indexOf(codecMime(it.codec)) })
    return best(hw) ?: best(any) ?: ok.filter { any(codecMime(it.codec)!!) }.minByOrNull { it.lines }
}

data class AudioTrack(val id: String?, val name: String)

fun audioTracks(streams: List<AudioStream>): List<AudioTrack> =
    streams.filter { it.audioTrackId != null }.distinctBy { it.audioTrackId }.map { AudioTrack(it.audioTrackId, it.audioTrackName ?: it.audioTrackId!!) }

/**
 * The chosen track; else one in `lang` (the language picked last: the video's own in it before a dub, never the
 * described one); else the original, so YouTube's AI dubs never start by themselves. At the highest bitrate.
 */
fun pickAudio(streams: List<AudioStream>, trackId: String?, lang: String = ""): AudioStream? {
    val ok = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
    val inLang = ok.filter { lang.isNotEmpty() && it.audioLocale?.language == lang && it.audioTrackType != AudioTrackType.DESCRIPTIVE }
    val track = ok.filter { trackId != null && it.audioTrackId == trackId }
        .ifEmpty { inLang.filter { it.audioTrackType == AudioTrackType.ORIGINAL }.ifEmpty { inLang } }
        .ifEmpty { ok.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL } }
        .ifEmpty { ok }
    return track.maxByOrNull { it.averageBitrate }
}
