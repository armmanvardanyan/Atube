package com.atube

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonBuilder
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelInfoItemsCollector
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItemsCollector
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeChannelInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeMixOrPlaylistLockupInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubePlaylistInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamInfoItemExtractor
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamInfoItemLockupExtractor
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector
import java.io.IOException
import java.security.MessageDigest

const val YT_ORIGIN = "https://www.youtube.com"
/** Google's own sign-in page, which sends the browser back to youtube.com once signed in. */
const val SIGN_IN_URL = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"

/** A Cookie header ("a=1; b=2") as a map. */
fun parseCookies(header: String?): Map<String, String> = header.orEmpty().split(';').mapNotNull { c ->
    val i = c.indexOf('=')
    if (i <= 0) null else c.substring(0, i).trim() to c.substring(i + 1).trim()
}.toMap()

/**
 * A Google session sent from a paired device (its youtube.com cookie header) as cookies to set here, or null unless
 * it is one: SAPISID present, at most 16 KB, no control characters. ponytail: they're kept 2 years; Google ends them first.
 */
fun handoffCookies(header: String): List<String>? {
    if (header.length > 16_384 || header.any { it < ' ' }) return null
    val c = parseCookies(header)
    if ("SAPISID" !in c) return null
    return c.map { (k, v) -> if (k.startsWith("__Host-")) "$k=$v; Path=/; Secure; Max-Age=63072000" else "$k=$v; Domain=.youtube.com; Path=/; Secure; Max-Age=63072000" }
}

fun sha1Hex(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/** What youtube.com itself sends: one hash per API cookie present. Null when there is no session. */
fun authHeader(cookies: Map<String, String>, origin: String, ts: Long): String? =
    listOf("SAPISID" to "SAPISIDHASH", "__Secure-1PAPISID" to "SAPISID1PHASH", "__Secure-3PAPISID" to "SAPISID3PHASH")
        .mapNotNull { (c, scheme) -> cookies[c]?.let { "$scheme ${ts}_${sha1Hex("$ts $it $origin")}" } }
        .joinToString(" ").ifEmpty { null }

/** The blocks that become list items. Everything else is only searched through. */
private val RENDERERS = setOf(
    "videoRenderer", "gridVideoRenderer", "compactVideoRenderer", "playlistVideoRenderer", "lockupViewModel",
    "gridPlaylistRenderer", "playlistRenderer", "channelRenderer", "gridChannelRenderer",
)

/** Ads, Shorts and filter chips are never searched, so nothing inside them can become an item. */
private val SKIP = setOf(
    "adSlotRenderer", "promotedSparklesWebRenderer", "promotedVideoRenderer", "compactPromotedVideoRenderer", "searchPyvRenderer",
    "statementBannerRenderer", "brandVideoSingletonRenderer", "brandVideoShelfRenderer", "bannerPromoRenderer", "mealbarPromoRenderer",
    "reelShelfRenderer", "reelItemRenderer", "shortsLockupViewModel", "feedFilterChipBarRenderer", "chipCloudChipRenderer",
    "gridShelfViewModel", // the Shorts grid in search results: only shortsLockupViewModel inside
    "engagementPanels", "showEngagementPanelEndpoint", // a channel header's About panel: its "load more" isn't the list's
)

/**
 * Whitelist walk over any browse response: known renderers become items (in page order), and the token of the
 * last "load more" block is the next page. Ads, Shorts and promos are dropped because they are never matched.
 */
fun walk(root: JsonObject): Pair<List<Pair<String, JsonObject>>, String?> {
    val found = mutableListOf<Pair<String, JsonObject>>()
    var next: String? = null
    fun token(v: Any?): String? = when (v) {
        is JsonObject -> (v["continuationCommand"] as? JsonObject)?.getString("token") ?: v.values.firstNotNullOfOrNull { token(it) }
        is JsonArray -> v.firstNotNullOfOrNull { token(it) }
        else -> null
    }
    fun visit(v: Any?) {
        when (v) {
            is JsonObject -> for ((k, x) in v) when {
                k in SKIP -> Unit
                k in RENDERERS && x is JsonObject -> found += k to x
                k == "continuationItemRenderer" || k == "continuationItemViewModel" -> token(x)?.let { next = it } // playlists use the view model (2026-10)
                else -> visit(x)
            }
            is JsonArray -> v.forEach { visit(it) }
        }
    }
    visit(root)
    return found to next
}

/** "simpleText" or the joined "runs" of a YouTube text object. */
internal fun text(o: JsonObject?): String? = o?.getString("simpleText") ?: o?.getArray("runs")?.joinToString("") { (it as JsonObject).getString("text", "") }?.ifEmpty { null }

/** The first object, anywhere in `v` (depth first), that `ok` accepts. */
internal fun findWhere(v: Any?, ok: (JsonObject) -> Boolean): JsonObject? = when (v) {
    is JsonObject -> if (ok(v)) v else v.values.firstNotNullOfOrNull { findWhere(it, ok) }
    is JsonArray -> v.firstNotNullOfOrNull { findWhere(it, ok) }
    else -> null
}

/** The first object under `key`, anywhere in `v` (depth first). */
internal fun find(v: Any?, key: String): JsonObject? = when (v) {
    is JsonObject -> v[key] as? JsonObject ?: v.values.firstNotNullOfOrNull { find(it, key) }
    is JsonArray -> v.firstNotNullOfOrNull { find(it, key) }
    else -> null
}

/** A row of Notifications: what it says, when, the channel's picture, the video's, where it leads, and its section. */
/**
 * What comment/create_comment(_reply) takes: a protobuf of the video (field 2), the comment answered (4), {1: 0} (5)
 * and 7 (10), base64 then URL-encoded, as YouTube.js builds it. YouTube's own pages carry it only when signed in.
 */
fun commentParams(videoId: String, parent: String? = null): String {
    val o = java.io.ByteArrayOutputStream()
    fun varint(v: Int) { var x = v; while (x >= 0x80) { o.write(x and 0x7F or 0x80); x = x ushr 7 }; o.write(x) }
    fun str(field: Int, s: String) { val b = s.toByteArray(); varint(field shl 3 or 2); varint(b.size); o.write(b) }
    str(2, videoId)
    parent?.let { str(4, it) }
    varint(5 shl 3 or 2); varint(2); varint(1 shl 3); varint(0)
    varint(10 shl 3); varint(7)
    return java.net.URLEncoder.encode(java.util.Base64.getEncoder().encodeToString(o.toByteArray()), "UTF-8")
}

/**
 * What the account may do with one comment, from YouTube's own pages read signed in: reply (its createReplyParams),
 * edit (endpoint, params field, params) and delete (an action for comment/perform_comment_action) on the account's
 * own comments, and like/unlike. Found by searching each comment's parts, since YouTube moves them around.
 */
class CommentTokens(
    val reply: String? = null, val edit: Triple<String, String, String>? = null, val delete: String? = null,
    val like: String? = null, val unlike: String? = null, val liked: Boolean = false,
)

/** Every string under `key`, anywhere in `v`, the first one. */
internal fun findString(v: Any?, key: String): String? = when (v) {
    is JsonObject -> v[key] as? String ?: v.values.firstNotNullOfOrNull { findString(it, key) }
    is JsonArray -> v.firstNotNullOfOrNull { findString(it, key) }
    else -> null
}

/** The deepest object in `v` that `ok` accepts (a menu item rather than the whole menu). */
internal fun deepest(v: Any?, ok: (JsonObject) -> Boolean): JsonObject? = when (v) {
    is JsonObject -> v.values.firstNotNullOfOrNull { deepest(it, ok) } ?: v.takeIf(ok)
    is JsonArray -> v.firstNotNullOfOrNull { deepest(it, ok) }
    else -> null
}

private fun allUnder(v: Any?, key: String, out: MutableList<JsonObject> = mutableListOf()): List<JsonObject> {
    when (v) {
        is JsonObject -> v.forEach { (k, x) -> if (k == key && x is JsonObject) out += x; allUnder(x, key, out) }
        is JsonArray -> v.forEach { allUnder(it, key, out) }
    }
    return out
}

/** A comments page (or create_comment's answer), read signed in: each comment's id → what the account may do with it. */
fun parseCommentTokens(root: JsonObject): Map<String, CommentTokens> {
    val entities = root.getObject("frameworkUpdates").getObject("entityBatchUpdate").getArray("mutations")
        .mapNotNull { m -> (m as? JsonObject)?.let { it.getString("entityKey") to it.getObject("payload").values.firstOrNull() } }.toMap()
    fun read(parts: List<Any?>, toolbar: Any?, state: Any?): CommentTokens {
        val edit = parts.firstNotNullOfOrNull { p ->
            findString(p, "updateCommentParams")?.let { Triple("comment/update_comment", "updateCommentParams", it) }
                ?: findString(p, "updateReplyParams")?.let { Triple("comment/update_comment_reply", "updateReplyParams", it) }
        }
        // the menu item with the delete icon (like and unlike are the same kind of action, without it)
        val delete = parts.firstNotNullOfOrNull { p ->
            deepest(p) { o -> o.toString().let { "performCommentActionEndpoint" in it && "DELETE" in it } }?.let { findString(find(it, "performCommentActionEndpoint"), "action") }
        }
        return CommentTokens(
            reply = parts.firstNotNullOfOrNull { findString(it, "createReplyParams") }, edit = edit, delete = delete,
            like = findString((toolbar as? JsonObject)?.getObject("likeCommand"), "action"),
            unlike = findString((toolbar as? JsonObject)?.getObject("unlikeCommand"), "action"),
            liked = findString(state, "likeState") == "TOOLBAR_LIKE_STATE_LIKED",
        )
    }
    val out = mutableMapOf<String, CommentTokens>()
    allUnder(root, "commentViewModel").forEach { vm ->
        val id = vm.getString("commentId") ?: return@forEach
        val toolbar = entities[vm.getString("toolbarSurfaceKey")]
        val parts = listOf(vm, entities[vm.getString("commentKey")], entities[vm.getString("commentSurfaceKey")], toolbar)
        out[id] = read(parts, toolbar, entities[vm.getString("toolbarStateKey")])
    }
    allUnder(root, "commentRenderer").forEach { c -> c.getString("commentId")?.let { if (it !in out) out[it] = read(listOf(c), null, null) } }
    return out
}

/** Comments as the account sees them: what it may do with each, and the one a notification pointed at. */
object Comments {
    val tokens = mutableStateMapOf<String, CommentTokens>()
    /**
     * A comment to show first: the video and the comment from a link's `lc=` (e.g. "X replied to you"); a reply's id is
     * its parent's, a dot, its own.
     */
    var highlight by mutableStateOf<Pair<String, String>?>(null)

    /** NewPipe's comment requests in `block` go as the account when signed in, and their answers fill `tokens`. */
    fun <T> asAccount(block: () -> T): T {
        if (!Session.signedIn) return block()
        asAccount.set { body -> runCatching { tokens.putAll(parseCommentTokens(JsonParser.`object`().from(body))) } }
        try {
            return block()
        } finally {
            asAccount.remove()
        }
    }
}

/**
 * A feed item's "Not interested" and "Don't recommend channel" tokens, from its ⋮ menu on the account's own pages
 * (public pages carry none). Found by the menu item's icon, since its text is in the account's language: the
 * deepest block with a feedbackEndpoint next to NOT_INTERESTED, or REMOVE for the channel. ponytail: the icon names
 * come from YouTube.js, unseen live (no session here).
 */
fun feedbackTokens(o: JsonObject): Pair<String?, String?> {
    fun near(icon: String) = Regex("""\b$icon\b""").let { re -> deepest(o) { b -> b.toString().let { "feedbackEndpoint" in it && re.containsMatchIn(it) } } }
        ?.let { findString(it, "feedbackToken") }
    return near("NOT_INTERESTED") to near("REMOVE") // \b: not REMOVE_FROM_HISTORY and the like
}

/** The tokens seen on the account's pages: video id → ("Not interested", "Don't recommend channel"). */
object Feedback {
    val tokens = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, String?>>()

    fun keep(found: List<Pair<String, JsonObject>>) = found.forEach { (_, o) ->
        val id = o.getString("videoId") ?: o.getString("contentId") ?: return@forEach
        val t = feedbackTokens(o)
        if (t.first != null || t.second != null) tokens[id] = t
    }
}

class Note(val id: String, val text: String, val time: String?, val avatar: String?, val thumb: String?, val url: String?, val section: String? = null)

/**
 * YouTube's notification inbox (notification/get_notification_menu): the notifications in order, each with the title
 * of its section ("Important", …), and the request for the next page (the "load more" block's endpoint).
 */
fun parseNotes(root: JsonObject): Pair<List<Note>, JsonObject?> {
    val out = mutableListOf<Note>()
    var next: JsonObject? = null
    fun visit(v: Any?, section: String?) {
        when (v) {
            is JsonObject -> for ((k, x) in v) when {
                k == "multiPageMenuNotificationSectionRenderer" && x is JsonObject -> visit(x["items"], text(x.getObject("notificationSectionTitle")))
                k == "notificationRenderer" && x is JsonObject -> note(x, section)?.let { out += it }
                k == "continuationItemRenderer" -> find(x, "getNotificationMenuEndpoint")?.let { next = it }
                else -> visit(x, section)
            }
            is JsonArray -> v.forEach { visit(it, section) }
        }
    }
    visit(root, null)
    return out to next
}

private fun note(o: JsonObject, section: String?): Note? {
    val id = o.getString("notificationId") ?: return null
    val msg = text(o.getObject("shortMessage")) ?: return null
    fun image(key: String) = (o.getObject(key).getArray("thumbnails").lastOrNull() as? JsonObject)?.getString("url")
        ?.let { if (it.startsWith("//")) "https:$it" else it }
    val nav = o.getObject("navigationEndpoint")
    val path = nav.getObject("commandMetadata").getObject("webCommandMetadata").getString("url")
        ?: nav.getObject("watchEndpoint").getString("videoId")?.let { "/watch?v=$it" }
    return Note(id, msg, text(o.getObject("sentTimeText")), image("thumbnail"), image("videoThumbnail"), path?.let { if (it.startsWith("/")) YT_ORIGIN + it else it }, section)
}

/**
 * The signed-in account: Google's sign-in page runs in a WebView (SignIn.kt), and these calls reuse that
 * session's cookies. The cookies stay in the WebView's own app-private store; they are sent only here, to
 * youtube.com's API, never to video servers, SponsorBlock or feeds. Playback stays anonymous.
 */
object Session {
    var signedIn by mutableStateOf(false); private set
    var name by mutableStateOf<String?>(null); private set
    var avatar by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null)
    /** The channels the account subscribes to, once loaded (null before). */
    var channels by mutableStateOf<List<Sub>?>(null); private set
    var playlists by mutableStateOf<List<PlaylistInfoItem>?>(null); private set
    private lateinit var sp: SharedPreferences
    private val JSON = "application/json".toMediaType()

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("session", Context.MODE_PRIVATE) // only the flag and the profile, never cookies
        signedIn = sp.getBoolean("signedIn", false)
        name = sp.getString("name", null)
        avatar = sp.getString("avatar", null)
    }

    /** The WebView's cookies for youtube.com, or null without a session. CookieManager is created on the main thread. */
    suspend fun cookieHeader(): String? {
        val cm = withContext(Dispatchers.Main) { CookieManager.getInstance() }
        return cm.getCookie(YT_ORIGIN)?.takeIf { "SAPISID=" in it }
    }

    /** Called by the sign-in screen once youtube.com has its session cookies. */
    suspend fun onSignedIn() {
        withContext(Dispatchers.Main) { CookieManager.getInstance().flush() }
        signedIn = true
        error = null
        channels = null
        playlists = null
        resetTabLists()
        sp.edit().putBoolean("signedIn", true).apply()
        runCatching { loadProfile() }.onFailure { Log.w("Atube", "profile failed", it) }
    }

    /** Signs in with a session another of this person's devices sent (Settings › Devices & sync): its cookies, then the usual sign-in. */
    suspend fun adopt(lines: List<String>) {
        withContext(Dispatchers.Main) {
            signOut()
            val cm = CookieManager.getInstance()
            kotlin.coroutines.suspendCoroutine { c -> cm.removeAllCookies { c.resumeWith(Result.success(Unit)) } } // signOut's removal is async
            lines.forEach { cm.setCookie(YT_ORIGIN, it) }
        }
        onSignedIn()
    }

    fun signOut(reason: String? = null) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        sp.edit().clear().apply()
        signedIn = false
        name = null; avatar = null; channels = null; playlists = null
        resetTabLists()
        error = reason
    }

    private fun body(extra: JsonBuilder<JsonObject>.() -> Unit): ByteArray {
        val b = YoutubeParsingHelper.prepareDesktopJsonBuilder(NewPipe.getPreferredLocalization(), NewPipe.getPreferredContentCountry())
        b.extra()
        return JsonWriter.string(b.done()).toByteArray()
    }

    /** A call to youtube.com's own API as the WEB client, like the website. Blocking; post() adds the session. */
    internal fun request(endpoint: String, extra: JsonBuilder<JsonObject>.() -> Unit): Request.Builder {
        val rb = Request.Builder().url("$YT_ORIGIN/youtubei/v1/$endpoint?prettyPrint=false").post(body(extra).toRequestBody(JSON))
        YoutubeParsingHelper.getClientInfoHeaders().forEach { (k, vs) -> vs.forEach { rb.header(k, it) } }
        return rb.header("User-Agent", BROWSER_UA)
    }

    /** One signed-in call. */
    /** The session's headers for one call to youtube.com's API; null when signed out. */
    suspend fun accountHeaders(): Map<String, String>? {
        val jar = cookieHeader() ?: return null
        val auth = authHeader(parseCookies(jar), YT_ORIGIN, System.currentTimeMillis() / 1000) ?: return null
        return mapOf("Cookie" to jar, "Authorization" to auth, "X-Origin" to YT_ORIGIN, "X-Goog-AuthUser" to "0")
    }

    private suspend fun post(endpoint: String, extra: JsonBuilder<JsonObject>.() -> Unit = {}): JsonObject {
        val headers = accountHeaders() ?: run {
            signOut("YouTube signed you out. Sign in again.")
            throw IOException("Not signed in")
        }
        return io {
            val rb = request(endpoint, extra).apply { headers.forEach { (k, v) -> header(k, v) } }
            http.newCall(rb.build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("YouTube answered HTTP ${r.code}")
                val json = JsonParser.`object`().from(r.body!!.string())
                if (json.getObject("responseContext").getObject("mainAppWebResponseContext").getBoolean("loggedOut", false)) {
                    withContext(Dispatchers.Main) { signOut("YouTube signed you out. Sign in again.") }
                    throw IOException("Signed out")
                }
                json
            }
        }
    }

    /** A comment action's answer: done, or YouTube's reason. */
    private fun done(r: JsonObject) {
        if (r.getObject("actionResult").getString("status") != "STATUS_SUCCEEDED" && r.getArray("actions").isEmpty())
            throw IOException(text(find(r, "feedbackText") ?: find(r, "errorMessage")) ?: "YouTube didn't take it")
    }

    /**
     * Posts a comment on a video, or (with [parent], a top-level comment's id) a reply to it, as the account; the reply
     * uses YouTube's own params when its page gave them. The new comment's id, with what may be done with it (edit,
     * delete), comes back when YouTube says.
     */
    suspend fun comment(videoId: String, text: String, parent: String? = null): Pair<String, CommentTokens>? {
        val r = if (parent == null) post("comment/create_comment") { value("commentText", text); value("createCommentParams", commentParams(videoId)) }
        else post("comment/create_comment_reply") { value("commentText", text); value("createReplyParams", Comments.tokens[parent]?.reply ?: commentParams(videoId, parent)) }
        done(r)
        return parseCommentTokens(r).entries.firstOrNull()?.toPair()?.also { (id, t) -> Comments.tokens[id] = t }
    }

    suspend fun editComment(t: CommentTokens, text: String) {
        val (endpoint, field, params) = t.edit ?: throw IOException("YouTube didn't offer editing this comment here")
        done(post(endpoint) { value("commentText", text); value(field, params) })
    }

    /** Delete, like and unlike: one of a comment's actions (CommentTokens). */
    suspend fun commentAction(action: String) = done(post("comment/perform_comment_action") { array("actions").value(action).end() })

    /** The account's rating of a video: "LIKE", "DISLIKE" or "INDIFFERENT" (YouTube's own word on its watch page). */
    suspend fun rating(videoId: String): String = findString(post("next") { value("videoId", videoId) }, "likeStatus") ?: "INDIFFERENT"

    /** Tells YouTube "Not interested" (or "Don't recommend channel"): one of a feed item's feedback tokens. */
    suspend fun feedback(token: String) {
        post("feedback") { array("feedbackTokens").value(token).end(); value("isFeedbackTokenUnencrypted", false); value("shouldMerge", false) }
    }

    /** Likes, dislikes or clears ("INDIFFERENT") the account's rating of a video. */
    suspend fun rate(videoId: String, status: String) {
        post(when (status) { "LIKE" -> "like/like"; "DISLIKE" -> "like/dislike"; else -> "like/removelike" }) { `object`("target").value("videoId", videoId).end() }
    }

    /** The account's playlists (Watch later first, as YouTube lists them): id, name, and whether this video is in it. */
    suspend fun playlistsFor(videoId: String): List<Triple<String, String, Boolean>> =
        allUnder(post("playlist/get_add_to_playlist") { array("videoIds").value(videoId).end() }, "playlistAddToOptionRenderer").mapNotNull { o ->
            val id = o.getString("playlistId") ?: return@mapNotNull null
            Triple(id, text(o.getObject("title")) ?: id, o.getString("containsSelectedVideos") == "ALL")
        }

    /** Adds a video to one of the account's playlists ("WL" = Watch later), or takes it out. */
    suspend fun editPlaylist(playlistId: String, videoId: String, add: Boolean) {
        val r = post("browse/edit_playlist") {
            value("playlistId", playlistId)
            array("actions").`object`()
                .value("action", if (add) "ACTION_ADD_VIDEO" else "ACTION_REMOVE_VIDEO_BY_VIDEO_ID").value(if (add) "addedVideoId" else "removedVideoId", videoId)
                .end().end()
        }
        if (r.getString("status") != "STATUS_SUCCEEDED") throw IOException("YouTube didn't take it")
    }

    internal fun items(found: List<Pair<String, JsonObject>>): List<InfoItem> {
        val ago = YT.getTimeAgoParser(NewPipe.getPreferredLocalization())
        val streams = StreamInfoItemsCollector(YT.serviceId)
        val lists = PlaylistInfoItemsCollector(YT.serviceId)
        val chans = ChannelInfoItemsCollector(YT.serviceId)
        return found.mapNotNull { (k, o) ->
            runCatching<InfoItem?> {
                when (k) {
                    "lockupViewModel" -> when (o.getString("contentType")) {
                        "LOCKUP_CONTENT_TYPE_VIDEO" -> streams.extract(YoutubeStreamInfoItemLockupExtractor(o, ago))
                        "LOCKUP_CONTENT_TYPE_PLAYLIST", "LOCKUP_CONTENT_TYPE_PODCAST", "LOCKUP_CONTENT_TYPE_COURSE" -> lists.extract(YoutubeMixOrPlaylistLockupInfoItemExtractor(o))
                        else -> null
                    }
                    "gridPlaylistRenderer", "playlistRenderer" -> lists.extract(YoutubePlaylistInfoItemExtractor(o))
                    "channelRenderer", "gridChannelRenderer" -> chans.extract(YoutubeChannelInfoItemExtractor(o))
                    else -> streams.extract(YoutubeStreamInfoItemExtractor(o, ago))
                }
            }.onFailure { Log.d("Atube", "skipped a $k", it) }.getOrNull()
        }.distinctBy { it.url }
    }

    private suspend fun browse(extra: JsonBuilder<JsonObject>.() -> Unit): Chunk<InfoItem> {
        val (found, next) = walk(post("browse", extra))
        Feedback.keep(found)
        return items(found) to next?.let { Page(YT_ORIGIN, it) }
    }

    /** Any browse page of the account, page by page (the continuation token rides in Page.id). */
    fun pages(browseId: String): Pages<InfoItem> = Pair(
        { browse { value("browseId", browseId) } },
        { p -> browse { value("continuation", p.id) } },
    )

    private suspend fun notes(extra: JsonBuilder<JsonObject>.() -> Unit): Chunk<Note> {
        val (list, next) = parseNotes(post("notification/get_notification_menu", extra))
        return list to next?.let { Page(YT_ORIGIN, JsonWriter.string(it)) }
    }

    /** The account's notifications, like the bell on youtube.com; the next page's request rides in Page.id as JSON. */
    fun notifications(): Pages<Note> = Pair(
        { notes { value("notificationsMenuRequestType", "NOTIFICATIONS_MENU_REQUEST_TYPE_INBOX") } },
        { p -> notes { JsonParser.`object`().from(p.id).forEach { (k, v) -> value(k, v) } } },
    )

    fun home() = pages("FEwhat_to_watch")
    fun subscriptionsFeed() = pages("FEsubscriptions")
    fun history() = pages("FEhistory")
    fun watchLater() = pages("VLWL")
    fun liked() = pages("VLLL")
    fun playlist(id: String) = pages("VL$id")

    /** All pages of a list, for the short ones (channels, playlists). ponytail: capped at 20 pages. */
    private suspend fun all(browseId: String): List<InfoItem> {
        val (first, more) = pages(browseId)
        var (items, next) = first()
        val out = items.toMutableList()
        repeat(20) {
            val p = next ?: return out
            more(p).let { (i, n) -> out += i; next = n }
        }
        return out
    }

    suspend fun loadProfile() {
        val h = find(post("account/account_menu"), "activeAccountHeaderRenderer")
        name = text(h?.getObject("accountName")) ?: "Signed in"
        avatar = h?.getObject("accountPhoto")?.getArray("thumbnails")?.lastOrNull()?.let { (it as JsonObject).getString("url") }
        sp.edit().putString("name", name).putString("avatar", avatar).apply()
    }

    suspend fun loadChannels() {
        channels = all("FEchannels").filterIsInstance<ChannelInfoItem>().mapNotNull { c ->
            channelId(c.url)?.let { Sub(it, c.name, c.thumbnails.best(88)) }
        }
    }

    suspend fun loadPlaylists() {
        playlists = all("FEplaylist_aggregation").filterIsInstance<PlaylistInfoItem>()
    }

    fun isSubscribed(id: String?) = id != null && channels.orEmpty().any { it.id == id }

    /** Subscribes or unsubscribes the account; the list follows without reloading. */
    suspend fun subscribe(sub: Sub, on: Boolean) {
        post(if (on) "subscription/subscribe" else "subscription/unsubscribe") { array("channelIds").value(sub.id).end() }
        channels = if (on) channels.orEmpty() + sub else channels.orEmpty().filter { it.id != sub.id }
    }
}
