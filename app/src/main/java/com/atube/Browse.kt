@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.atube

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * A list loaded page by page. It lives with its screen (or tab), so going back returns to the same items
 * and scroll position. Items already shown are never added twice (YouTube's pages sometimes overlap).
 */
class Paged<T : Any>(private val pages: Pages<T>, private val key: (T) -> Any = { it }) {
    val items = mutableStateListOf<T>()
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var done by mutableStateOf(false); private set
    val grid = LazyGridState()
    private var next: Page? = null
    private var started = false
    /** A refresh: the old items stay until its first page arrives (offline, they just stay). */
    private var replacing = false

    fun more() {
        if (loading || done) return
        loading = true
        error = null
        App.scope.launch {
            try {
                val (list, n) = if (!started) pages.first() else pages.second(next!!)
                started = true
                if (replacing) { items.clear(); replacing = false }
                val seen = items.mapTo(HashSet(), key)
                items += list.filter { seen.add(key(it)) }
                next = n
                done = n == null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = message(e)
            } finally {
                loading = false
            }
        }
    }

    fun refresh() {
        if (loading) return
        next = null; started = false; done = false; replacing = items.isNotEmpty()
        more()
    }
}

/** Tab lists live as long as the app, so switching tabs keeps their pages and scroll position. */
private val tabLists = mutableMapOf<String, Paged<InfoItem>>()
fun tabList(key: String, pages: () -> Pages<InfoItem>) = tabLists.getOrPut(key) { Paged(pages()) { it.url } }
fun resetTabLists() = tabLists.clear()

fun count(n: Long): String = when {
    n >= 1_000_000_000 -> "%.1fB".format(n / 1e9)
    n >= 1_000_000 -> "%.1fM".format(n / 1e6)
    n >= 1_000 -> "%.1fK".format(n / 1e3)
    else -> n.toString()
}.replace(".0", "")

fun clock(sec: Long): String = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)

/** "3 days ago": exact dates (RSS gives ISO timestamps) become relative; YouTube's own wording stays as it is. */
private fun ago(i: StreamInfoItem): String? = i.uploadDate?.takeUnless { it.isApproximation }
    ?.let { DateUtils.getRelativeTimeSpanString(it.instant.toEpochMilli(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() }
    ?: i.textualUploadDate

private fun meta(i: StreamInfoItem) = listOfNotNull(
    i.uploaderName,
    i.viewCount.takeIf { it >= 0 }?.let { "${count(it)} views" },
    ago(i),
).joinToString(" · ")

/** The id feeds and groups know a video's channel by: its UC… id, or its URL when that has none. */
fun channelOf(i: StreamInfoItem): String? = i.uploaderUrl?.let { channelId(it) ?: it }

// ---- DeArrow ------------------------------------------------------------------------------------

/** The title to show: DeArrow's community title when it has one (and it's on), else YouTube's. */
/** The Shorts of a list, once each, and where the tapped one is among them. */
fun shortsPages(items: List<InfoItem>, tapped: StreamInfoItem): Pair<List<StreamInfoItem>, Int> {
    val shorts = items.filterIsInstance<StreamInfoItem>().filter(::isShort).distinctBy { videoId(it.url) }
    val at = shorts.indexOfFirst { videoId(it.url) == videoId(tapped.url) }
    return if (at >= 0) shorts to at else (listOf(tapped) + shorts) to 0
}

@Composable
fun titleOf(i: StreamInfoItem): String = brandedTitle(remember(i.url) { videoId(i.url) }, i.name)

@Composable
fun brandedTitle(id: String?, title: String): String {
    if (!App.prefs.dearrow || id == null) return title
    LaunchedEffect(id) { Dearrow.want(id) }
    return Dearrow.brands[id]?.title ?: title
}

/** The thumbnail to show: DeArrow's community one only when its thumbnails are turned on. */
@Composable
private fun thumbOf(i: StreamInfoItem): String? {
    val yt = i.thumbnails.best()
    val id = remember(i.url) { videoId(i.url) }
    if (!App.prefs.dearrow || !App.prefs.dearrowThumbs || id == null) return yt
    LaunchedEffect(id) { Dearrow.want(id) }
    return Dearrow.brands[id]?.thumbAt?.let { dearrowThumb(id, it) } ?: yt
}

// ---- sheets any screen can open ------------------------------------------------------------------

/** Sheets opened from any screen. Main draws them above everything: glass can't sit inside what it blurs. */
object Sheets {
    /** The item menu (⋮, long-press). */
    var menu by mutableStateOf<Menu?>(null)
    /** The account sheet (the avatar in the top bar). */
    var account by mutableStateOf(false)
    // Settings › Devices & sync: drawn here at the root, so they cover the screen even from inside a list (wide Settings)
    var pairing by mutableStateOf(false)
    var remote by mutableStateOf<Peer?>(null)
    var signInTo by mutableStateOf<Peer?>(null)
    /** The URL of the video to download. */
    var download by mutableStateOf<String?>(null)
    var filters by mutableStateOf(false)
    /** The channel group being edited; a blank name is a new one. */
    var group by mutableStateOf<Group?>(null)
    /** What the color sheet is picking for (the theme builder, captions). */
    var pick by mutableStateOf<ColorTarget?>(null)
    /** The videos to save to a playlist on this phone (one, or a whole queue). */
    var saveTo by mutableStateOf<List<StreamInfoItem>?>(null)
    /** Several videos to download as one job (Select, a playlist's Download all, a channel's newest), and the job's name. */
    var bulk by mutableStateOf<List<StreamInfoItem>?>(null)
    var bulkTitle: String? = null
}

/**
 * Picking several videos: ⋮ › Select, or Select on History and playlists. While on, a tap picks or unpicks a video,
 * and SelectionBar acts on all of them in the order picked. Back, ✕, or another screen ends it.
 */
object Select {
    val picked = mutableStateListOf<StreamInfoItem>()
    var on by mutableStateOf(false); private set
    /** The open screen's videos (Select all) and its own actions (SelectScope). */
    var loaded: List<StreamInfoItem> = emptyList()
    var extra: List<ItemAction> = emptyList()
    var extraRun: List<(List<StreamInfoItem>) -> Unit> = emptyList()

    fun start(first: StreamInfoItem? = null) {
        picked.clear()
        first?.let { picked += it }
        on = true
    }
    fun has(i: StreamInfoItem) = picked.any { it.url == i.url }
    fun useToggle(i: StreamInfoItem) { if (has(i)) picked.removeAll { it.url == i.url } else picked += i }
    fun useAll() { picked += loaded.filter { !has(it) } }
    fun clear() { on = false; picked.clear() }
}

/** What Select all takes on this screen, and the screen's own actions for what's picked (label → action). */
@Composable
fun SelectScope(loaded: List<StreamInfoItem>, extra: List<Pair<String, (List<StreamInfoItem>) -> Unit>> = emptyList()) {
    SideEffect {
        Select.loaded = loaded
        Select.extra = extra.map { (label, _) -> ItemAction(R.drawable.ic_close, label) {} }
        Select.extraRun = extra.map { it.second }
    }
}

/** In place of the tabs while picking: how many, Select all, and what to do with them all (each with Undo). */
@Composable
fun SelectionBar(modifier: Modifier = Modifier) {
    val n = Select.picked.size
    fun act(run: (List<StreamInfoItem>) -> Unit) {
        val xs = Select.picked.toList()
        if (xs.isEmpty()) return
        Select.clear()
        run(xs)
    }
    Column(modifier.fillMaxWidth().glass(strong = true).navigationBarsPadding().padding(vertical = Space.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ Select.clear() }) { Icon(painterResource(R.drawable.ic_close), "Stop selecting") }
            Text(if (n == 0) "Tap videos to pick them" else "$n selected", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
            if (Select.loaded.any { !Select.has(it) }) TextButton({ Select.useAll() }) { Text("Select all") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.xs)) {
            @Composable
            fun Action(icon: Int, label: String, run: (List<StreamInfoItem>) -> Unit) = Column(
                Modifier.widthIn(min = 72.dp).heightIn(min = Touch).clip(MaterialTheme.shapes.medium)
                    .clickable(enabled = n > 0, role = Role.Button) { act(run) }.padding(Space.xs)
                    .alpha(if (n > 0) 1f else .4f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(icon), null)
                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Action(R.drawable.ic_queue_play_next, "Add to queue") { xs ->
                val before = Playback.queue.toList()
                val playing = Playback.active
                xs.forEach(Playback::addToQueue)
                if (playing) Snack.show("${xs.size} added to the queue", "Undo") { Playback.queue.clear(); Playback.queue.addAll(before) }
            }
            Action(R.drawable.ic_playlist_add, "Save") { Sheets.saveTo = it }
            Action(R.drawable.ic_download, "Download") { Sheets.bulk = it }
            Action(R.drawable.ic_check, "Watched") { xs ->
                val now = System.currentTimeMillis()
                val before = xs.mapNotNull { i -> videoId(i.url)?.let { it to Watched[it] } }
                xs.forEach { i -> markWatched(i, now)?.let(Watched::put) }
                Watched.save()
                Snack.show("${xs.size} marked as watched", "Undo") { before.forEach { (id, w) -> Watched.restore(id, w) } }
            }
            Action(R.drawable.ic_visibility_off, "Hide") { xs ->
                val ids = xs.mapNotNull { videoId(it.url) }
                ids.forEach(Local::hide)
                Snack.show("${ids.size} hidden", "Undo") { ids.forEach(Local::unhide) }
            }
            Select.extra.forEachIndexed { k, a -> Action(R.drawable.ic_close, a.label, Select.extraRun[k]) }
        }
    }
}

/** Several videos downloaded as one job (its progress counts them: 3/12). */
@Composable
private fun BulkDownloadSheet() {
    val ctx = LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val xs = Sheets.bulk
    GlassSheet(xs != null, { Sheets.bulk = null; Sheets.bulkTitle = null }, title = "Download ${videos(xs?.size ?: 0)}") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            bulkPresets().forEach { preset ->
                ActionRow(if (preset.audio) R.drawable.ic_music_note else R.drawable.ic_movie, preset.label, sub = preset.note) {
                    val list = xs ?: return@ActionRow
                    if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    enqueueDownload(ctx, list.map { it.url }, Sheets.bulkTitle ?: if (list.size == 1) list[0].name else "${list[0].name} and ${list.size - 1} more", preset.args)
                    Snack.show("Added to Downloads")
                    Sheets.bulk = null
                    Sheets.bulkTitle = null
                }
            }
        }
    }
}

/** The thumbnail last tapped and where it was on screen, so the player can grow out of it (Main). */
object Hero {
    var from: Rect? = null; private set
    var image: String? = null; private set
    var at = 0L; private set

    fun set(r: Rect, img: String?) {
        from = r; image = img; at = SystemClock.uptimeMillis()
    }
}

fun share(ctx: Context, url: String) =
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))

fun hideVideo(id: String) {
    Local.hide(id)
    Snack.show("Video hidden", "Undo") { Local.unhide(id) }
}

/**
 * Not interested, like YouTube's: the video leaves every feed here (Home, Subscriptions, Up next, For you), and when
 * the account's page gave its token, YouTube hears it too, so its recommendations change. ponytail: Undo brings it
 * back here only; YouTube's own undo token isn't read.
 */
fun notInterested(id: String) {
    Local.hide(id)
    tellYoutube(Feedback.tokens[id]?.first)
    Snack.show("Got it. You won't see this video in your feeds", "Undo") { Local.unhide(id) }
}

private fun tellYoutube(token: String?) {
    if (token == null || !Session.signedIn) return
    App.scope.launch { runCatching { Session.feedback(token) }.onFailure { Log.w("Atube", "feedback failed", it) } }
}

/** Play next, as from a menu; nothing playing, it plays now. */
private fun playNextVideo(i: StreamInfoItem) {
    val queued = Playback.active
    Playback.playNext(i)
    if (queued) Snack.show("Plays next", "Undo") { Playback.queue.removeAll { it.url == i.url } }
}

/** A list played from its first video on, or shuffled; the player opens. */
fun playAll(items: List<StreamInfoItem>, shuffle: Boolean = false) {
    val list = if (shuffle) items.shuffled() else items
    val first = list.firstOrNull() ?: return
    Playback.queueAfter(list, first)
    Playback.open(first.url, first)
    nav.expand++
}

/**
 * A video's menu, the same from ⋮, a long-press, a right-click and TalkBack: play, save and share, the channel,
 * and the feed's rules. `extra` is the screen's own (Remove from history, Move up…).
 */
fun videoMenu(i: StreamInfoItem, ctx: Context, extra: List<ItemAction> = emptyList(), select: Boolean = false): Menu {
    val id = videoId(i.url)
    val ch = channelOf(i)
    val title = id?.let { Dearrow.brands[it]?.title }.takeIf { App.prefs.dearrow } ?: i.name
    return Menu(title, i.uploaderName, i.thumbnails.best(), round = false, groups = listOf(
        listOf(
            ItemAction(R.drawable.ic_queue_play_next, "Play next") { playNextVideo(i) },
            ItemAction(R.drawable.ic_playlist_add, "Add to queue") { queueVideo(i) },
            ItemAction(R.drawable.ic_headphones, "Play as audio") { Playback.open(i.url, i, audio = true); nav.expand++ },
        ) + Sync.nearby().mapNotNull { p -> // a paired device on this network: there, from where it was left here
            id?.let { ItemAction(R.drawable.ic_cast, "Play on ${p.name}") { Sync.playOn(p, it, resumeAt(Watched[it]), i.name) } }
        },
        listOfNotNull(
            id?.let { ItemAction(R.drawable.ic_playlist_add, "Save to playlist") { Sheets.saveTo = listOf(i) } },
            ItemAction(R.drawable.ic_download, "Download") { Sheets.download = i.url },
            ItemAction(R.drawable.ic_share, "Share") { share(ctx, i.url) },
        ),
        listOfNotNull(
            i.uploaderUrl?.let { url -> ItemAction(R.drawable.ic_account_circle, "Go to channel") { nav.push(Screen.Channel(url)) } },
            id?.takeIf { isUpcoming(i, System.currentTimeMillis()) }?.let {
                if (it in Local.reminders) ItemAction(R.drawable.ic_notifications_off, "Cancel reminder") { useReminder(ctx, i, false); Snack.show("Reminder cancelled") }
                else ItemAction(R.drawable.ic_notifications_active, "Remind me") {
                    if (!useReminder(ctx, i, true)) return@ItemAction Snack.show("YouTube didn't say when it starts")
                    if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        (ctx as? Activity)?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
                    }
                    Snack.show("You'll get a notification when it starts", "Undo") { useReminder(ctx, i, false) }
                }
            },
            id?.let {
                val seen = Watched.fraction(it) >= WATCHED
                ItemAction(if (seen) R.drawable.ic_history else R.drawable.ic_check, if (seen) "Mark as unwatched" else "Mark as watched") {
                    val before = Watched[it]
                    // self-cleaning playlists let it go: one message, one Undo for both
                    val left = if (seen) emptyList() else Local.playlists.filter { p -> p.autoClear && p.items.any { w -> w.id == it } }
                    if (seen) Watched.remove(it) else markWatched(i, System.currentTimeMillis())?.let { w -> Watched.put(w); Watched.save() }
                    val text = if (seen) "Marked as unwatched" else if (left.isEmpty()) "Marked as watched" else "Removed from ${left.joinToString { p -> p.name }}"
                    Snack.show(text, "Undo", long = left.isNotEmpty()) { Watched.restore(it, before); left.forEach(Local::putPlaylist) }
                }
            },
        ),
        listOfNotNull(
            id?.let { ItemAction(R.drawable.ic_visibility_off, "Not interested") { notInterested(it) } },
            ch?.let {
                ItemAction(R.drawable.ic_block, "Don't recommend channel") {
                    Local.mute(Sub(ch, i.uploaderName ?: ch))
                    id?.let { v -> tellYoutube(Feedback.tokens[v]?.second) }
                    Snack.show("${i.uploaderName ?: "This channel"} won't show in your feeds", "Undo") { Local.unmute(ch) }
                }
            },
        ),
        extra + listOfNotNull(ItemAction(R.drawable.ic_checklist, "Select") { Select.start(i) }.takeIf { select }),
    ))
}

/**
 * Subscribe or unsubscribe: the account's list when signed in, the phone's otherwise. Unsubscribing can be undone;
 * a failure says why, with Retry.
 */
fun toggleSubscription(sub: Sub, done: () -> Unit = {}) {
    val on = if (Session.signedIn) Session.isSubscribed(sub.id) else App.subs.isSubscribed(sub.id)
    if (!Session.signedIn) {
        App.subs.toggle(sub)
        if (on) Snack.show("Unsubscribed from ${sub.name}", "Undo") { if (!App.subs.isSubscribed(sub.id)) App.subs.toggle(sub) }
        return done()
    }
    App.scope.launch {
        runCatching { Session.subscribe(sub, !on) }
            .onSuccess { if (on) Snack.show("Unsubscribed from ${sub.name}", "Undo") { App.scope.launch { runCatching { Session.subscribe(sub, true) } } } }
            .onFailure { Snack.show(message(it), "Retry") { toggleSubscription(sub) } }
        done()
    }
}

/** A channel's menu: open it, (un)subscribe, share, and whether its videos show in the feeds. */
fun channelMenu(name: String, url: String, avatar: String?, ctx: Context): Menu {
    val id = channelId(url) ?: url
    val sub = Sub(id, name, avatar)
    val subscribed = if (Session.signedIn) Session.isSubscribed(id) else App.subs.isSubscribed(id)
    val muted = Local.muted.any { it.id == id }
    return Menu(name, null, avatar, round = true, groups = listOf(
        listOf(ItemAction(R.drawable.ic_account_circle, "Go to channel") { nav.push(Screen.Channel(url)) }),
        listOf(
            if (subscribed) ItemAction(R.drawable.ic_close, "Unsubscribe") { toggleSubscription(sub) }
            else ItemAction(R.drawable.ic_subscriptions, "Subscribe") { toggleSubscription(sub) },
            ItemAction(R.drawable.ic_share, "Share") { share(ctx, url) },
        ),
        listOf(
            if (muted) ItemAction(R.drawable.ic_check, "Show this channel again") { Local.unmute(id); Snack.show("$name shows in your feeds again") }
            else ItemAction(R.drawable.ic_block, "Don't show this channel") {
                Local.mute(sub)
                Snack.show("$name won't show in your feeds", "Undo") { Local.unmute(id) }
            },
        ),
    ))
}

/**
 * A playlist's menu. `load` gives its videos (ponytail: a YouTube playlist's first page, about 100); a playlist on
 * this phone (`local`) can also be deleted.
 */
/** Videos to download as one job, named `title` (the bulk sheet picks the quality). ponytail: 500 at most. */
fun downloadAll(title: String, load: suspend () -> List<StreamInfoItem>) {
    Snack.show("Getting the list…")
    App.scope.launch {
        runCatching { load() }
            .onSuccess { if (it.isEmpty()) Snack.show("Nothing to download") else { Sheets.bulkTitle = title; Sheets.bulk = it } }
            .onFailure { Snack.show(message(it)) }
    }
}

fun playlistMenu(
    title: String, sub: String?, image: String?, url: String?, ctx: Context, local: Playlist? = null,
    all: (suspend () -> List<StreamInfoItem>)? = null, load: suspend () -> List<StreamInfoItem>,
): Menu {
    fun with(run: (List<StreamInfoItem>) -> Unit): () -> Unit = {
        App.scope.launch { runCatching { load() }.onSuccess { if (it.isEmpty()) Snack.show("This playlist is empty") else run(it) }.onFailure { Snack.show(message(it)) } }
    }
    return Menu(title, sub, image, round = false, groups = listOf(
        listOf(
            ItemAction(R.drawable.ic_play_arrow_fill, "Play all") { with { playAll(it) }() },
            ItemAction(R.drawable.ic_shuffle, "Shuffle") { with { playAll(it, shuffle = true) }() },
            ItemAction(R.drawable.ic_queue_play_next, "Play next") {
                with { list ->
                    val queued = Playback.active
                    list.asReversed().forEach(Playback::playNext)
                    if (queued) Snack.show("${list.size} videos play next")
                }()
            },
        ),
        listOfNotNull(
            ItemAction(R.drawable.ic_download, "Download all") { downloadAll(title, all ?: load) },
            url?.let { ItemAction(R.drawable.ic_share, "Share") { share(ctx, it) } },
        ),
        listOfNotNull(local?.let { p ->
            ItemAction(R.drawable.ic_check, if (p.autoClear) "✓ Remove videos once watched" else "Remove videos once watched") {
                Local.putPlaylist(p.copy(autoClear = !p.autoClear))
                Snack.show(if (p.autoClear) "${p.name} keeps watched videos" else "Watched videos leave ${p.name}")
            }
        }, local?.let { p ->
            ItemAction(R.drawable.ic_delete, "Delete playlist") {
                Local.deletePlaylist(p.id)
                nav.stack.removeAll { it is Screen.LocalPlaylist && it.id == p.id }
                Snack.show("${p.name} deleted", "Undo") { Local.putPlaylist(p) }
            }
        }),
    ))
}

/** The videos on a YouTube playlist's first page. */
suspend fun firstPage(pages: Pages<InfoItem>): List<StreamInfoItem> = pages.first().first.filterIsInstance<StreamInfoItem>()

/** Download choices for any video: its info comes from the player when it's the one open, else it is fetched. */
@Composable
private fun DownloadSheet() {
    val ctx = LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val url = Sheets.download
    var info by remember(url) { mutableStateOf(Playback.current?.takeIf { url != null && it.id == videoId(url) }) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var attempt by remember(url) { mutableStateOf(0) }
    var cutting by remember(url) { mutableStateOf(false) }
    var picked by remember(url) { mutableStateOf<LongRange?>(null) } // until moved: the looped part, else the whole video
    LaunchedEffect(url, attempt) {
        if (url == null || info != null) return@LaunchedEffect
        try {
            info = Prefetch.take(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = message(e)
        }
    }
    GlassSheet(url != null, { Sheets.download = null }, title = "Download") {
        val i = info
        when {
            error != null -> ErrorState(error!!, { error = null; attempt++ })
            i == null -> Loading()
            else -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                // The looped part of the video that's open: only that section (without cutting sponsors: its times are the video's)
                Playback.part?.takeIf { it.first != it.last && Playback.current?.id == i.id }?.let { part ->
                    ActionRow(R.drawable.ic_laps, "Save the looped part", sub = "${clock(part.first / 1000)}–${clock(part.last / 1000)}, best quality") {
                        enqueueDownload(ctx, listOf(i.url), "${i.name} (${clock(part.first / 1000)}–${clock(part.last / 1000)})", presets(i).first().args + clipArgs(part.first, part.last), cut = false)
                        Snack.show("Added to Downloads")
                        Sheets.download = null
                    }
                }
                val total = i.duration * 1000
                val range = (picked ?: Playback.part?.takeIf { it.first != it.last && Playback.current?.id == i.id } ?: 0L..total)
                if (total >= 2000) {
                    ActionRow(R.drawable.ic_content_cut, "Cut a part", sub = "Download only the piece you choose", trailing = { Switch(cutting, null) }) { cutting = !cutting }
                    if (cutting) CutPicker(i, total, range) { picked = it }
                }
                // Nothing cut off means the whole video, with what that gets: lyrics, the sponsor cut
                val part = range.takeIf { cutting && total >= 2000 && (it.first > 0 || it.last < total) }
                (if (part != null) partPresets(presets(i)) else presets(i)).forEach { preset ->
                    ListItem(
                        headlineContent = { Text(preset.label) },
                        supportingContent = preset.note?.let { { Text(it) } },
                        leadingContent = { Icon(painterResource(if (preset.audio) R.drawable.ic_music_note else R.drawable.ic_movie), null) },
                        modifier = Modifier.clickable {
                            if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                notify.launch(Manifest.permission.POST_NOTIFICATIONS) // downloads still run if refused
                            }
                            // Audio of a song whose lyrics were shown: an .lrc beside it, for music players
                            val lrc = if (preset.audio) Lyrics.shown?.takeIf { it.first == i.id }?.second?.lrc else null
                            if (part != null) enqueueDownload(ctx, listOf(i.url), "${i.name} (${clock(part.first / 1000)}–${clock(part.last / 1000)})", partArgs(preset, part.first, part.last), cut = false)
                            else enqueueDownload(ctx, listOf(i.url), i.name, preset.args, lyrics = lrc)
                            Snack.show("Added to Downloads")
                            Sheets.download = null
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

/** The part to download: the video playing it, a slider, and steppers (a long video's slider is too coarse for an exact cut). */
@Composable
private fun CutPicker(info: StreamInfo, total: Long, range: LongRange, onChange: (LongRange) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.l), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        // Never moving pictures on a car's screen while driving (the car rule)
        if (!Playback.driving) CutPreview(info, range, { onChange(cutRange(it, range.last, total)) }, { onChange(cutRange(range.first, it, total)) })
        RangeSlider(
            range.first / 1000f..range.last / 1000f,
            { onChange(cutRange(it.start.toLong() * 1000, it.endInclusive.toLong() * 1000, total)) },
            valueRange = 0f..total / 1000f,
        )
        CutStepper("Start", range.first) { onChange(cutRange(range.first + it, range.last, total)) }
        CutStepper("End", range.last) { onChange(cutRange(range.first, range.last + it, total)) }
        Text(
            "Length {}, may start a moment early. Choose a quality:".replace("{}", clock((range.last - range.first) / 1000)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CutStepper(label: String, ms: Long, move: (Long) -> Unit) {
    @Composable
    fun step(sec: Int) = Box(
        Modifier.size(48.dp).focusRing(CircleShape).clip(CircleShape).clickable { move(sec * 1000L) }.semantics { contentDescription = "$label ${if (sec > 0) "+" else ""}$sec s" },
        contentAlignment = Alignment.Center,
    ) { Text(if (sec > 0) "+$sec" else "−${-sec}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.bodyMedium)
        step(-10)
        step(-1)
        Text(clock(ms / 1000), Modifier.widthIn(min = 64.dp), textAlign = TextAlign.Center, maxLines = 1, style = MaterialTheme.typography.titleSmall)
        step(1)
        step(10)
    }
}

/** A feed filter change; signed out, one that needs the channels' Videos tabs (lengths, live marks) reloads the feed. */
fun changeFeedFilter(change: () -> Unit) {
    val before = App.prefs.feedFilter.needsDetails
    change()
    if (App.prefs.feedFilter.needsDetails != before && !Session.signedIn) App.subs.refresh(force = true)
}

@Composable
private fun FilterSheet() {
    val p = App.prefs
    GlassSheet(Sheets.filters, { Sheets.filters = false }, title = "Subscriptions filters") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PlainWordsRule()
            ChoiceRow("Length", listOf(0 to "Any", 1 to "Under 4 min", 2 to "4–20 min", 3 to "Over 20 min"), p.subsLength) { v -> changeFeedFilter { p.subsLength = v } }
            if (p.subsMinMinutes > 0 || p.subsMaxMinutes > 0) ListItem(
                headlineContent = { Text(describe(AiRule(emptyList(), p.subsMinMinutes, p.subsMaxMinutes, false, false, false)).replaceFirstChar { it.uppercase() }) },
                trailingContent = { TextButton({ changeFeedFilter { p.subsMinMinutes = 0; p.subsMaxMinutes = 0 } }) { Text("Clear") } },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            ListItem(
                headlineContent = { Text("Live, upcoming and watched videos") },
                supportingContent = { Text("Hidden from every feed or not: Settings › Feeds & content") },
                modifier = Modifier.clickable { Sheets.filters = false; nav.push(Screen.Settings(Category.Feeds)) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            if (!Session.signedIn) Text(
                "A length filter reads each channel's Videos tab instead of its feed, so updating takes longer.",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Feed rules from plain words ("no reaction videos or anything over 30 minutes"): Gemini Nano fills in a form,
 * the user sees what it understood, and only Apply changes anything.
 */
@Composable
private fun PlainWordsRule() {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var rule by remember { mutableStateOf<AiRule?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun understand() {
        if (text.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            try {
                if (!Nano.prepare()) throw java.io.IOException(Nano.status)
                rule = Ai.rule(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Nano.why(e)
            } finally {
                busy = false
            }
        }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f).typing(), label = { Text("Describe what to hide (AI)") },
                placeholder = { Text("no reaction videos or anything over 30 minutes") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { understand() }),
            )
            if (busy) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(24.dp), strokeWidth = 2.dp)
            else IconButton(::understand, enabled = text.isNotBlank()) { Icon(painterResource(R.drawable.ic_auto_awesome), "Turn into rules") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        rule?.let { r ->
            Text(describe(r), style = MaterialTheme.typography.bodyMedium)
            Row {
                TextButton({ Ai.apply(r); rule = null; text = "" }) { Text("Apply") }
                TextButton({ rule = null }) { Text("Cancel") }
            }
        }
    }
}

/** Create or edit a channel group: a name and the subscribed channels in it. */
@Composable
private fun GroupSheet() {
    val g = Sheets.group
    var last by remember { mutableStateOf(g) }
    if (g != null) last = g
    GlassSheet(g != null, { Sheets.group = null }, title = if (last?.name.isNullOrEmpty()) "New group" else "Edit group") {
        val start = last ?: return@GlassSheet
        var name by remember(start) { mutableStateOf(start.name) }
        val ids = remember(start) { mutableStateListOf(*start.ids.toTypedArray()) }
        val channels = (if (Session.signedIn) Session.channels.orEmpty() else App.subs.list).sortedBy { it.name.lowercase() }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).typing(), label = { Text("Name") }, singleLine = true)
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(channels, key = { it.id }) { c ->
                Row(Modifier.fillMaxWidth().clickable { if (c.id in ids) ids.remove(c.id) else ids += c.id }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(c.id in ids, null)
                    Avatar(c.avatar, c.name, 32.dp)
                    Text(c.name, Modifier.padding(start = 12.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (channels.isEmpty()) item { Text("Subscribe to some channels first.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
            if (start.name.isNotEmpty()) TextButton({
                val was = App.prefs.subsGroup
                Local.deleteGroup(start.name)
                if (was == start.name) App.prefs.subsGroup = ""
                Sheets.group = null
                Snack.show("${start.name} deleted", "Undo") { Local.putGroup(null, start); App.prefs.subsGroup = was }
            }) { Text("Delete") }
            Spacer(Modifier.weight(1f))
            val taken = name.trim() != start.name && Local.groups.any { it.name == name.trim() }
            Button({
                Local.putGroup(start.name.ifEmpty { null }, Group(name.trim(), ids.toSet()))
                if (App.prefs.subsGroup == start.name && start.name.isNotEmpty()) App.prefs.subsGroup = name.trim()
                Sheets.group = null
            }, enabled = name.isNotBlank() && !taken) { Text("Save") }
        }
    }
}

/** The sheets of Sheets, drawn by Main above everything else. */
@Composable
fun RootSheets() {
    ActionSheet()
    AccountSheet()
    SessionOfferSheet()
    PairSheet()
    RemoteSheet()
    SendSignInSheet()
    DownloadSheet()
    FilterSheet()
    GroupSheet()
    ColorSheet()
    SaveToSheet()
    BulkDownloadSheet()
}

/**
 * Save to playlist: a check per playlist on this phone (checked when it has them all; a tap adds them all or takes
 * them all out), and a field for a new one. For one video, or a whole queue. Signed in, one video also lists the
 * account's own (Watch later first), as YouTube does. ponytail: one video at a time to the account, like YouTube's sheet.
 */
@Composable
private fun SaveToSheet() {
    val list = Sheets.saveTo
    var last by remember { mutableStateOf(list) }
    if (list != null) last = list
    val items = last.orEmpty()
    GlassSheet(list != null, { Sheets.saveTo = null }, title = if (items.size > 1) "Save ${videos(items.size)}" else "Save to a playlist") {
        val ws = remember(items) { items.mapNotNull { watchOf(it, 0, System.currentTimeMillis()) } }
        if (ws.isEmpty()) return@GlassSheet
        var name by remember { mutableStateOf("") }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (Session.signedIn) SectionHeader("On this phone")
            Local.playlists.forEach { p ->
                val saved = ws.all { w -> p.items.any { it.id == w.id } }
                ListItem(
                    headlineContent = { Text(p.name) },
                    supportingContent = { Text(videos(p.items.size)) },
                    leadingContent = { Checkbox(saved, null) },
                    modifier = Modifier.toggleable(saved, role = Role.Checkbox) { on ->
                        Local.putPlaylist(if (on) ws.fold(p) { acc, w -> acc.plus(w) } else p.copy(items = p.items.filter { it.id !in ws.map { w -> w.id } }))
                        Snack.show(if (on) "Saved to ${p.name}" else "Removed from ${p.name}")
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    name, { name = it }, Modifier.weight(1f).typing(), placeholder = { Text("New playlist") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                )
                TextButton({
                    Local.putPlaylist(Playlist(Local.newPlaylistId(), name.trim(), ws.distinctBy { it.id }))
                    Snack.show("Saved to ${name.trim()}")
                    name = ""
                    Sheets.saveTo = null
                }, enabled = name.isNotBlank()) { Text("Create") }
            }
            if (Session.signedIn && ws.size == 1) AccountPlaylists(ws[0].id)
        }
    }
}

/** The account's playlists with a check for one video; a tap saves it there on YouTube, or takes it out. */
@Composable
private fun AccountPlaylists(id: String) {
    var lists by remember(id) { mutableStateOf<List<Triple<String, String, Boolean>>?>(null) }
    var failed by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { runCatching { Session.playlistsFor(id) }.onSuccess { lists = it }.onFailure { failed = it.message } }
    val scope = rememberCoroutineScope()
    SectionHeader("Your YouTube account")
    when {
        failed != null -> Text("Couldn't load them: $failed", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        lists == null -> Loading()
        else -> lists!!.forEachIndexed { i, (pid, title, has) ->
            ListItem(
                headlineContent = { Text(title) },
                leadingContent = { Checkbox(has, null) },
                modifier = Modifier.toggleable(has, role = Role.Checkbox) { on ->
                    lists = lists!!.toMutableList().also { it[i] = Triple(pid, title, on) }
                    scope.launch {
                        runCatching { Session.editPlaylist(pid, id, on) }
                            .onSuccess { Snack.show(if (on) "Saved to $title" else "Removed from $title") }
                            .onFailure { e -> lists = lists!!.toMutableList().also { it[i] = Triple(pid, title, has) }; Snack.show("Couldn't change $title: ${e.message}") }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
    }
}

// ---- items -------------------------------------------------------------------------------------

@Composable
fun Avatar(url: String?, name: String, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = MaterialTheme.colorScheme.onSecondaryContainer)
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** How far a video was watched, as a line along the bottom of its thumbnail. */
@Composable
fun BoxScope.ProgressLine(fraction: Float) {
    if (fraction <= .02f) return
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = .35f))) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
    }
}

/** 16:9 thumbnail with the duration (or LIVE / Shorts) in a pill and the watch progress. `at` gets its position. */
@Composable
private fun Thumb(i: StreamInfoItem, modifier: Modifier, radius: Dp = 16.dp, at: Array<LayoutCoordinates?>? = null, picked: Boolean? = null) {
    val id = remember(i.url) { videoId(i.url) }
    Box(
        modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(if (at != null) Modifier.onPlaced { at[0] = it } else Modifier),
    ) {
        val img = thumbOf(i)
        val yt = i.thumbnails.best()
        AsyncImage(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, error = if (img != yt) rememberAsyncImagePainter(yt) else null)
        val now = System.currentTimeMillis()
        val label = when {
            i.streamType == StreamType.LIVE_STREAM -> "LIVE"
            isUpcoming(i, now) -> startOf(i, now)?.let { at ->
                "Starts " + DateUtils.formatDateTime(LocalContext.current, at, DateUtils.FORMAT_SHOW_TIME or (if (DateUtils.isToday(at)) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH))
            } ?: "Upcoming"
            isShort(i) -> "Shorts"
            i.duration > 0 -> clock(i.duration)
            else -> null
        }
        label?.let { Pill(it, Modifier.align(Alignment.BottomEnd).padding(6.dp), MaterialTheme.typography.labelMedium) }
        // SponsorBlock's whole-video label (sponsored, exclusive access…), when its category shows
        if (App.prefs.sponsorBlock && id != null) {
            LaunchedEffect(id) { Labels.want(id) }
            Labels.of[id]?.takeIf { sbChoice(it) != "off" }?.let { c -> Pill(SB_CATEGORIES[c]?.label ?: c, Modifier.align(Alignment.BottomStart).padding(6.dp), MaterialTheme.typography.labelMedium) }
        }
        ProgressLine(Watched.fraction(id))
        if (id != null && Saved.byId[id] != null) Icon(
            painterResource(R.drawable.ic_download), "Downloaded",
            Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).padding(5.dp), tint = Color.White,
        )
        // while picking (Select): a check, or an empty ring
        picked?.let { on ->
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(28.dp).clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = .4f)).border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (on) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        }
    }
}

/**
 * A video's taps: a touch that rests 60 ms without scrolling starts fetching it (Prefetch); a tap plays it, and the
 * player grows out of its thumbnail; a long-press, a right-click and TalkBack show its menu.
 */
@Composable
private fun Modifier.videoGestures(i: StreamInfoItem, thumb: Array<LayoutCoordinates?>, menu: () -> Menu, onClick: () -> Unit): Modifier {
    val image = thumbOf(i)
    return pointerInput(i.url) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            var cancelled = false
            withTimeoutOrNull(60) { if (waitForUpOrCancellation(PointerEventPass.Final) == null) cancelled = true }
            if (!cancelled) Prefetch.warm(i.url)
        }
    }.itemGestures(menu) {
        thumb[0]?.takeIf { it.isAttached }?.let { Hero.set(it.boundsInWindow(), image) }
        onClick()
    }
}

/** A watched video looks faded (Settings › Feeds & content); TalkBack hears it, or while picking, whether it's picked. */
@Composable
private fun Modifier.cardState(i: StreamInfoItem, picked: Boolean?): Modifier {
    val watched = Watched.fraction(remember(i.url) { videoId(i.url) }) >= WATCHED
    val said = picked?.let { if (it) "Selected" else "Not selected" } ?: "Watched".takeIf { watched }
    return (if (said != null) semantics { stateDescription = said } else this).then(if (watched && App.prefs.dimWatched) Modifier.alpha(.55f) else Modifier)
}

/** The channel's picture on a card: it opens the channel (initials when a feed doesn't say what it looks like). */
@Composable
fun ChannelAvatar(i: StreamInfoItem) {
    val name = i.uploaderName ?: return
    val url = i.uploaderUrl
    val ch = channelOf(i)
    val pic = i.uploaderAvatars.best(88) ?: App.subs.list.firstOrNull { it.id == ch }?.avatar
    Box(
        Modifier.size(Touch).clip(CircleShape).then(if (url != null) Modifier.clickable(onClickLabel = "Open $name") { nav.push(Screen.Channel(url)) } else Modifier),
        contentAlignment = Alignment.Center,
    ) { Avatar(pic, name, 36.dp) }
}

/** YouTube's card: the thumbnail, then the channel's picture, the title, who and when, and ⋮. */
@Composable
fun VideoCard(i: StreamInfoItem, modifier: Modifier = Modifier, extra: List<ItemAction> = emptyList(), selectable: Boolean = false, onClick: () -> Unit) {
    val compact = App.prefs.compact
    val ctx = LocalContext.current
    val thumb = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val menu = { videoMenu(i, ctx, extra, select = selectable) }
    val picked = if (selectable && Select.on) Select.has(i) else null
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).videoGestures(i, thumb, menu, if (picked != null) { { Select.useToggle(i) } } else onClick).cardState(i, picked).padding(bottom = Space.xs)) {
        Thumb(i, Modifier.fillMaxWidth(), radius = 20.dp, at = thumb, picked = picked)
        Row(Modifier.padding(start = Space.xs, end = Space.xs, top = Space.s, bottom = Space.s)) {
            if (!compact) ChannelAvatar(i) else Spacer(Modifier.width(Space.xs))
            Column(Modifier.weight(1f).padding(top = Space.s, start = Space.xs)) {
                Text(titleOf(i), maxLines = 2, overflow = TextOverflow.Ellipsis, style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
                Text(meta(i), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MoreButton(menu)
        }
    }
}

/** A video as a row: the thumbnail beside the title and who and when; ⋮ unless the screen puts its own button there. */
@Composable
fun VideoRow(
    i: StreamInfoItem, modifier: Modifier = Modifier, extra: List<ItemAction> = emptyList(), trailing: (@Composable () -> Unit)? = null,
    selectable: Boolean = false, onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val thumb = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val menu = { videoMenu(i, ctx, extra, select = selectable) }
    val picked = if (selectable && Select.on) Select.has(i) else null
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).videoGestures(i, thumb, menu, if (picked != null) { { Select.useToggle(i) } } else onClick).cardState(i, picked).padding(vertical = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Thumb(i, Modifier.width(if (App.prefs.compact) 128.dp else 168.dp), 12.dp, thumb, picked)
        Column(Modifier.weight(1f).padding(top = Space.xs)) {
            Text(titleOf(i), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(meta(i), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) trailing() else MoreButton(menu)
    }
}

@Composable
private fun ChannelRow(c: ChannelInfoItem, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val avatar = c.thumbnails.best(88)
    val menu = { channelMenu(c.name, c.url, avatar, ctx) }
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).itemGestures(menu, onClick).padding(start = Space.s, top = Space.s, bottom = Space.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        Avatar(avatar, c.name, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            c.subscriberCount.takeIf { it >= 0 }?.let { Text("${count(it)} subscribers", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        MoreButton(menu)
    }
}

@Composable
private fun PlaylistRow(p: PlaylistInfoItem, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val menu = {
        playlistMenu(p.name, p.uploaderName, p.thumbnails.best(), p.url, ctx, all = { collect(playlistPages(p.url), 500).filterIsInstance<StreamInfoItem>() }) { firstPage(playlistPages(p.url)) }
    }
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).itemGestures(menu, onClick).padding(vertical = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Box(Modifier.width(168.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            AsyncImage(p.thumbnails.best(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Pill(if (p.streamCount >= 0) videos(p.streamCount) else "Playlist", Modifier.align(Alignment.BottomEnd).padding(6.dp), MaterialTheme.typography.labelMedium)
        }
        Column(Modifier.weight(1f).padding(top = Space.xs)) {
            Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            p.uploaderName?.let { Text(it, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        MoreButton(menu)
    }
}

/**
 * A small card in a sideways shelf (Continue watching, You's History and Playlists): a 16:9 picture (or an icon),
 * a pill, the progress, two lines of title and one of detail.
 */
@Composable
fun ShelfCard(title: String, sub: String?, image: String?, icon: Int? = null, pill: String? = null, progress: Float = 0f, menu: (() -> Menu)? = null, onClick: () -> Unit) {
    Column(Modifier.width(176.dp).clip(MaterialTheme.shapes.medium).then(if (menu != null) Modifier.itemGestures(menu, onClick) else Modifier.clickable(onClick = onClick))) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            if (image != null) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else icon?.let { Icon(painterResource(it), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            pill?.let { Pill(it, Modifier.align(Alignment.BottomEnd).padding(6.dp), MaterialTheme.typography.labelSmall) }
            ProgressLine(progress)
        }
        Row {
            Column(Modifier.weight(1f).padding(top = Space.s, start = Space.xs)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                sub?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            menu?.let { MoreButton(it) }
        }
    }
}

@Composable
fun Item(i: InfoItem, modifier: Modifier = Modifier, open: (InfoItem) -> Unit) = when (i) {
    is StreamInfoItem -> if (App.prefs.grid) VideoCard(i, modifier, selectable = true) { open(i) } else VideoRow(i, modifier, selectable = true) { open(i) }
    is ChannelInfoItem -> ChannelRow(i, modifier) { open(i) }
    is PlaylistInfoItem -> PlaylistRow(i, modifier) { open(i) }
    else -> Unit
}

/** Add to queue, as from the long-press menu; nothing playing, it plays now. */
private fun queueVideo(i: StreamInfoItem) {
    val queued = Playback.active
    Playback.addToQueue(i)
    if (queued) Snack.show("Added to the queue", "Undo") { Playback.queue.removeAll { it.url == i.url } }
}

/** A video in a feed: swipe it left to hide it, right to add it to the queue (both with Undo). */
@Composable
private fun SwipeAway(i: InfoItem, modifier: Modifier, content: @Composable () -> Unit) {
    val item = i as? StreamInfoItem
    val id = item?.let { remember(it.url) { videoId(it.url) } }
    if (item == null || id == null) return Box(modifier) { content() }
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.EndToStart -> hideVideo(id)
            SwipeToDismissBoxValue.StartToEnd -> { queueVideo(item); state.reset() } // the card springs back
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    SwipeToDismissBox(
        state, modifier = modifier,
        backgroundContent = {
            // Only while a finger swipes: at rest the card has no background (it used to show through, grey)
            if (state.dismissDirection == SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
            val queue = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val c = MaterialTheme.colorScheme
            Row(
                Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(if (queue) c.secondaryContainer else c.surfaceContainerHigh).padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (queue) {
                    Icon(painterResource(R.drawable.ic_playlist_add), null)
                    Text("Add to queue", style = MaterialTheme.typography.labelLarge)
                } else {
                    Spacer(Modifier.weight(1f))
                    Text("Hide", style = MaterialTheme.typography.labelLarge)
                    Icon(painterResource(R.drawable.ic_visibility_off), null)
                }
            }
        },
    ) { content() }
}

/**
 * The last grid item: it loads the next page as soon as it scrolls into view, and says when loading failed (Retry)
 * or there's nothing (`empty`, with an optional action).
 */
@Composable
fun <T : Any> Footer(list: Paged<T>, empty: String = "Nothing here", emptyAction: Pair<String, () -> Unit>? = null, spinner: Boolean = true) {
    LaunchedEffect(list, list.items.size) { list.more() }
    LaunchedEffect(list, Connectivity.online) { if (Connectivity.online && list.error != null) list.more() } // back online: again
    val e = list.error
    when {
        e != null && list.items.isEmpty() -> ErrorState(e, list::more)
        e != null -> Row(Modifier.fillMaxWidth().padding(Space.s), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(e, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            TextButton(list::more) { Text("Retry") }
        }
        list.loading -> if (spinner) Loading()
        list.done && list.items.isEmpty() -> EmptyState(R.drawable.ic_video_library, empty, action = emptyAction)
    }
}

fun LazyGridScope.full(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

/**
 * Keeps Bars.scrolled current: the glass bars thicken while this list is scrolled under them. With `toTop`, tapping
 * the open tab again scrolls the list back up (Bars.toTop).
 */
@Composable
fun BarsFollow(state: ScrollableState, toTop: (suspend () -> Unit)? = null) {
    LaunchedEffect(state) { snapshotFlow { state.canScrollBackward }.collect { Bars.scrolled = it } }
    if (toTop != null) LaunchedEffect(state) { snapshotFlow { Bars.toTop }.drop(1).collect { toTop() } }
}

/**
 * Where "You're all caught up" goes: before the first video from before the last visit, with "New since your last
 * visit" above the ones before it. Null on a first visit, or when every video is new.
 */
fun caughtUpAt(uploaded: List<Long?>, lastVisit: Long): Int? {
    if (lastVisit <= 0) return null
    return uploaded.indexOfFirst { it != null && it <= lastVisit }.takeIf { it >= 0 }
}

@Composable
private fun CaughtUp() {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(painterResource(R.drawable.ic_check), null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text("You're all caught up", style = MaterialTheme.typography.titleSmall)
            Text("Older videos below", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Items as cards (Grid setting) or rows, with an optional header, swipe-to-hide, the caught-up marker before
 * item `caughtUp`, and a footer.
 */
@Composable
private fun Grid(
    items: List<InfoItem>, state: LazyGridState, padding: PaddingValues, open: (InfoItem) -> Unit,
    swipe: Boolean = false, caughtUp: Int? = null,
    header: LazyGridScope.() -> Unit = {}, footer: LazyGridScope.() -> Unit = {},
) {
    val p = App.prefs
    BarsFollow(state)
    LaunchedEffect(state) { snapshotFlow { Bars.toTop }.drop(1).collect { state.animateScrollToItem(0) } }
    // Cards at most 320 dp wide, and on a short screen (12.3-inch car screens, phones sideways) narrow enough that
    // about 1.5 rows show; pinching the feed picks the size instead (cardSize), live while the fingers move.
    val auto = minOf(if (p.compact) 240f else 320f, maxOf(220f, LocalConfiguration.current.screenHeightDp * .55f))
    var pinched by remember { mutableStateOf<Float?>(null) }
    val cell = pinched ?: p.cardSize.takeIf { it > 0 }?.toFloat() ?: auto
    SelectScope(items.filterIsInstance<StreamInfoItem>().distinctBy { it.url })
    // A Short opens in Shorts, with the list's other Shorts to swipe to. ponytail: TV keeps the normal player
    val go: (InfoItem) -> Unit = { i ->
        if (i is StreamInfoItem && isShort(i) && !Tv.on) shortsPages(items, i).let { (xs, at) -> nav.push(Screen.Shorts(xs, at)) } else open(i)
    }
    LazyVerticalGrid(
        // Rows (Grid off) go 2 or 3 abreast on wide screens rather than stretching across them.
        columns = GridCells.Adaptive(if (p.grid) cell.dp else 560.dp),
        modifier = Modifier.fillMaxSize().pinchSteps(
            onZoom = { z -> if (p.grid) pinched = ((pinched ?: cell) * z).coerceIn(160f, 640f) },
            onEnd = { pinched?.let { p.cardSize = it.roundToInt() }; pinched = null },
        ),
        state = state,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (p.grid) 20.dp else 8.dp),
    ) {
        header()
        val list = items.distinctBy { it.url }
        val split = caughtUp?.coerceIn(0, list.size) ?: list.size
        fun part(xs: List<InfoItem>) = items(xs, key = { it.url }, contentType = { it.infoType }) {
            if (swipe && !Select.on) SwipeAway(it, Modifier.animateItem()) { Item(it, Modifier, go) } else Item(it, Modifier.animateItem(), go)
        }
        if (caughtUp != null && split > 0) full {
            Text("New since your last visit", Modifier.padding(horizontal = 4.dp, vertical = 4.dp), style = MaterialTheme.typography.titleMedium)
        }
        part(list.take(split))
        if (caughtUp != null) full { CaughtUp() }
        part(list.drop(split))
        footer()
    }
}

/** A paged list in the same layout; `shown` filters what it has loaded. */
@Composable
fun Items(
    list: Paged<InfoItem>, padding: PaddingValues, open: (InfoItem) -> Unit, empty: String = "Nothing here",
    shown: (List<InfoItem>) -> List<InfoItem> = { it }, swipe: Boolean = false, caughtUp: ((List<InfoItem>) -> Int?)? = null,
    emptyAction: Pair<String, () -> Unit>? = null, header: LazyGridScope.() -> Unit = {},
) {
    val items = shown(list.items)
    Grid(items, list.grid, padding, open, swipe, caughtUp?.invoke(items), header) {
        if (list.loading && list.items.isEmpty()) skeleton()
        full { Footer(list, empty, emptyAction, spinner = list.items.isNotEmpty()) }
    }
}

/** Pull to refresh, with the spinner below the glass top bar. */
@Composable
private fun Refreshable(refreshing: Boolean, onRefresh: () -> Unit, padding: PaddingValues, content: @Composable BoxScope.() -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        // Pulling down is a gesture: TalkBack offers it as an action
        refreshing, onRefresh, Modifier.fillMaxSize().semantics { customActions = listOf(CustomAccessibilityAction("Refresh") { onRefresh(); true }) }, state,
        indicator = { PullToRefreshDefaults.Indicator(state = state, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding())) },
        content = content,
    )
}

/** A feed whose update failed: what it shows is from before. */
@Composable
private fun UpdateFailed(message: String, retry: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(c.errorContainer).padding(start = Space.l), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Icon(painterResource(R.drawable.ic_cloud_off), null, Modifier.size(20.dp), tint = c.onErrorContainer)
        Text("Couldn't update: $message", Modifier.weight(1f).padding(vertical = Space.m), style = MaterialTheme.typography.bodyMedium, color = c.onErrorContainer)
        TextButton(retry) { Text("Retry", color = c.onErrorContainer) }
    }
}

/** Subscribe follows the account when signed in, and the list on this phone otherwise. Unsubscribing can be undone. */
@Composable
fun SubscribeButton(sub: Sub?) {
    if (sub == null) return
    var busy by remember { mutableStateOf(false) }
    if (Session.signedIn) LaunchedEffect(Unit) { if (Session.channels == null) runCatching { Session.loadChannels() } }
    val on = if (Session.signedIn) Session.isSubscribed(sub.id) else App.subs.isSubscribed(sub.id)
    val toggle: () -> Unit = { if (!busy) { busy = Session.signedIn; toggleSubscription(sub) { busy = false } } }
    if (on) OutlinedButton(toggle, enabled = !busy) { Text("Subscribed") } else Button(toggle, enabled = !busy) { Text("Subscribe") }
}

/** The channels you follow, as round pictures; the last one, All, lists them all (Screen.Channels). */
@Composable
private fun ChannelStrip(subs: List<Sub>) {
    val ctx = LocalContext.current
    LazyRow(contentPadding = PaddingValues(horizontal = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        items(subs, key = { it.id }) { s ->
            Column(
                Modifier.width(64.dp).clip(MaterialTheme.shapes.medium).itemGestures({ channelMenu(s.name, s.url, s.avatar, ctx) }) { nav.push(Screen.Channel(s.url)) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(s.avatar, s.name, 56.dp)
                Text(s.name, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            }
        }
        item(key = "all") {
            Column(Modifier.width(64.dp).clip(MaterialTheme.shapes.medium).clickable { nav.push(Screen.Channels) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_subscriptions), null)
                }
                Text("All", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** All the channels you follow, A to Z, each with its menu; Import when they're the ones on this phone. */
@Composable
fun ChannelsScreen(padding: PaddingValues) {
    val ctx = LocalContext.current
    val import = rememberImport()
    val list = (if (Session.signedIn) Session.channels.orEmpty() else App.subs.list).sortedBy { it.name.lowercase() }
    val state = rememberLazyListState()
    BarsFollow(state)
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = padding) {
        if (!Session.signedIn) item { ActionRow(R.drawable.ic_upload_file, "Import subscriptions", sub = "From Google Takeout, NewPipe, LibreTube or FreeTube", onClick = import) }
        if (list.isEmpty()) item { EmptyState(R.drawable.ic_subscriptions, "No subscriptions yet", "Subscribe on a channel's page.") }
        items(list, key = { it.id }) { c ->
            val menu = { channelMenu(c.name, c.url, c.avatar, ctx) }
            Row(
                Modifier.fillMaxWidth().itemGestures(menu) { nav.push(Screen.Channel(c.url)) }.padding(start = Space.l, top = Space.xs, bottom = Space.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l),
            ) {
                Avatar(c.avatar, c.name, 40.dp)
                Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                MoreButton(menu)
            }
        }
    }
}

/** A watched (or saved) entry as a list item, to open it like any other video. */
fun Watch.item() = StreamInfoItem(YT.serviceId, url, title, StreamType.VIDEO_STREAM).also { i ->
    i.uploaderName = channel
    i.duration = durationMs / 1000
    thumb?.let { i.thumbnails = listOf(Image(it, Image.HEIGHT_UNKNOWN, Image.WIDTH_UNKNOWN, Image.ResolutionLevel.UNKNOWN)) }
}

/** Videos started and not finished, newest first, on Home. */
@Composable
private fun ContinueRow(open: (InfoItem) -> Unit) {
    val ctx = LocalContext.current
    val list = Watched.unfinished()
    if (list.isEmpty()) return
    Column {
        SectionHeader("Continue watching", Modifier.padding(start = 0.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            items(list, key = { it.id }) { w ->
                val item = w.item()
                val remove = ItemAction(R.drawable.ic_close, "Remove from Continue watching") {
                    Watched.remove(w.id)
                    Snack.show("Removed", "Undo") { Watched.restore(w.id, w) }
                }
                ShelfCard(
                    brandedTitle(w.id, w.title), w.channel, w.thumb, pill = "${clock((w.durationMs - w.positionMs) / 1000)} left", progress = w.fraction,
                    menu = { videoMenu(item, ctx, listOf(remove)) },
                ) { open(item) }
            }
        }
    }
}

/** The one optional first step on a new phone: bring subscriptions, sign in, or just look around. */
@Composable
private fun Welcome() {
    val import = rememberImport()
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(Space.l),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Text("Welcome to Atube", style = MaterialTheme.typography.titleLarge)
        Text(
            "No ads, no account needed. Bring your subscriptions and Home fills with their new videos.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Button(import) { Text("Import subscriptions") }
            OutlinedButton({ nav.push(Screen.SignIn) }) { Text("Sign in") }
            TextButton({ App.prefs.tipsSeen = App.prefs.tipsSeen + "welcome" }) { Text("Not now") }
        }
    }
}

@Composable
fun HomeScreen(padding: PaddingValues, open: (InfoItem) -> Unit) {
    val cont: LazyGridScope.() -> Unit = {
        full { DiscoverHeader() }
        if (Watched.unfinished(1).isNotEmpty()) full { ContinueRow(open) }
    }
    if (Session.signedIn) {
        val list = tabList("home") { Session.home() }
        Refreshable(list.loading && list.items.isNotEmpty(), list::refresh, padding) {
            Items(list, padding, open, "No recommendations yet", shown = { Local.feed(it) }, swipe = true) {
                cont()
                full { SectionHeader("Picked for you") }
            }
        }
        return
    }
    val subs = App.subs
    LaunchedEffect(Unit) { subs.refresh(force = false) }
    // For you, made on this phone, once there are a few videos to go on; until then the followed channels' videos
    val forYou = Watched.history().size >= 3
    LaunchedEffect(forYou) { if (forYou) ForYou.refresh() }
    val ranked = forYou && ForYou.list.isNotEmpty()
    Refreshable(subs.refreshing || ForYou.loading, { subs.refresh(force = true); if (forYou) App.scope.launch { ForYou.refresh(force = true) } }, padding) {
        Grid(if (ranked) ForYou.list else Local.feed(subs.feed), rememberLazyGridState(), padding, open, swipe = true, header = {
            cont()
            if (!ranked && subs.list.isNotEmpty()) full { SectionHeader("Latest from your channels") }
            if (ranked) {
                full { SectionHeader("For you") }
                full { Tip("foryou", "For you is made on this phone from what you watch, without an account.") }
            }
            when {
                ranked -> subs.error?.let { e -> full { UpdateFailed(e) { subs.refresh(force = true) } } }
                subs.list.isNotEmpty() -> {
                    full { Tip("home", "Sign in for your own recommendations. Until then, Home shows the newest videos of the channels you follow on this phone.") }
                    subs.error?.let { e -> full { UpdateFailed(e) { subs.refresh(force = true) } } }
                }
                "welcome" !in App.prefs.tipsSeen -> full { Welcome() }
                else -> full {
                    EmptyState(
                        R.drawable.ic_search, "Nothing on Home yet", "Search for something to watch, or follow channels and their new videos show here.",
                        "Search" to { nav.push(Screen.Search("")) },
                    )
                }
            }
        }) { if ((subs.refreshing || ForYou.loading) && subs.feed.isEmpty() && subs.list.isNotEmpty()) skeleton() }
    }
}

/** Channel groups as chips, with the filters button. */
@Composable
private fun GroupChips() {
    val p = App.prefs
    val selected = Local.groups.firstOrNull { it.name == p.subsGroup }
    Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(selected == null, { p.subsGroup = "" }, { Text("All") }) }
            items(Local.groups, key = { it.name }) { g -> FilterChip(selected?.name == g.name, { p.subsGroup = g.name }, { Text(g.name) }) }
            if (selected != null) item { AssistChip({ Sheets.group = selected }, { Text("Edit") }) }
            item { AssistChip({ Sheets.group = Group("", emptySet()) }, { Text("New group") }, leadingIcon = { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp)) }) }
        }
        val active = p.subsLength != 0 || p.subsMinMinutes > 0 || p.subsMaxMinutes > 0
        IconButton({ Sheets.filters = true }) {
            BadgedBox(badge = { if (active) Badge() }) { Icon(painterResource(R.drawable.ic_filter_list), if (active) "Filters (on)" else "Filters") }
        }
    }
}

@Composable
fun SubsScreen(padding: PaddingValues, open: (InfoItem) -> Unit) {
    val lastVisit = remember { Local.visitSubs() }
    val p = App.prefs
    val group = Local.groups.firstOrNull { it.name == p.subsGroup }
    val f = p.feedFilter
    fun shown(items: List<InfoItem>) = Local.filter(items, f).filter { group == null || it !is StreamInfoItem || channelOf(it) in group.ids }
    fun caughtUp(items: List<InfoItem>) = caughtUpAt(items.map { (it as? StreamInfoItem)?.uploadDate?.instant?.toEpochMilli() }, lastVisit)
    if (Session.signedIn) {
        LaunchedEffect(Unit) { if (Session.channels == null) runCatching { Session.loadChannels() } }
        val list = tabList("subs") { Session.subscriptionsFeed() }
        Refreshable(list.loading && list.items.isNotEmpty(), list::refresh, padding) {
            Items(list, padding, open, "No new videos", shown = ::shown, swipe = true, caughtUp = ::caughtUp) {
                full { PageIntro("FOLLOWING", "Your channels, together.", "The latest uploads from the creators you follow.") }
                Session.channels?.takeIf { it.isNotEmpty() }?.let { c -> full { ChannelStrip(c) } }
                full { GroupChips() }
                full { Tip("swipe", "Swipe a video right to add it to the queue, or left to hide it.") }
            }
        }
        return
    }
    val subs = App.subs
    val import = rememberImport()
    LaunchedEffect(Unit) { subs.refresh(force = false) }
    val items = shown(subs.feed)
    Refreshable(subs.refreshing, { subs.refresh(force = true) }, padding) {
        Grid(items, rememberLazyGridState(), padding, open, swipe = true, caughtUp = caughtUp(items), header = {
            full { PageIntro("FOLLOWING", "Your channels, together.", "The latest uploads from the creators you follow.") }
            if (subs.list.isEmpty()) {
                full {
                    EmptyState(
                        R.drawable.ic_subscriptions, "No subscriptions yet", "Subscribe on a channel's page, or bring them from Google Takeout, NewPipe, LibreTube or FreeTube.",
                        "Import subscriptions" to import, "Sign in" to { nav.push(Screen.SignIn) },
                    )
                }
                return@Grid
            }
            full { ChannelStrip(subs.list) }
            full { GroupChips() }
            full { Tip("swipe", "Swipe a video right to add it to the queue, or left to hide it.") }
            subs.error?.let { e -> full { UpdateFailed(e) { subs.refresh(force = true) } } }
            if (subs.refreshing && subs.progress.isNotEmpty()) full { Text("Updating ${subs.progress}", Modifier.padding(Space.s), style = MaterialTheme.typography.bodySmall) }
        }) { if (subs.refreshing && items.isEmpty()) skeleton() }
    }
}

@Composable
fun SearchScreen(s: Screen.Search, padding: PaddingValues, open: (InfoItem) -> Unit) {
    // A blank search is the moment of typing: the top bar's field and its suggestions
    if (s.q.isBlank()) return Box(Modifier.fillMaxSize().padding(padding)) { EmptyState(R.drawable.ic_search, "Search YouTube", "Videos, channels and playlists") }
    Items(s.list, padding, open, "No results for “${s.q}”", emptyAction = ("Clear filters" to { s.use(SearchFilter()) }).takeIf { !s.filter.none }) {
        full { SearchFilters(s) }
        full { LocalHits(s.q, open) }
    }
}

/** What on this phone matches `q`: watched, saved and downloaded videos, local playlists, followed channels. */
fun localHits(q: String, limit: Int) =
    localSearch(q, Watched.history(), Local.playlists, Saved.byId.values.flatten(), App.subs.list + Session.channels.orEmpty(), limit)

/** "On this phone" above YouTube's results: 8, then More. */
@Composable
private fun LocalHits(q: String, open: (InfoItem) -> Unit) {
    var more by remember(q) { mutableStateOf(false) }
    val hits = remember(q, more) { localHits(q, if (more) 50 else 8) }
    if (hits.isEmpty()) return
    Column {
        SectionHeader("On this phone", action = ("More" to { more = true }).takeIf { hits.size == 8 && !more })
        hits.forEach { h ->
            when (h) {
                is VideoHit -> VideoRow(h.w.item()) { open(h.w.item()) }
                is PlaylistHit -> ActionRow(R.drawable.ic_playlist_play, h.p.name, sub = "${videos(h.p.items.size)} · on this phone") { nav.push(Screen.LocalPlaylist(h.p.id)) }
                is ChannelHit -> ActionRow(R.drawable.ic_account_circle, h.s.name, sub = "A channel you follow") { nav.push(Screen.Channel(h.s.url)) }
            }
        }
        SectionHeader("On YouTube")
    }
}

/** Type, upload date, length and order, each a chip with a menu; Clear when any is set. */
@Composable
private fun SearchFilters(s: Screen.Search) {
    val f = s.filter
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterMenu("Type", listOf(0 to "All", 1 to "Videos", 2 to "Channels", 3 to "Playlists"), f.type) { s.use(f.copy(type = it)) }
        FilterMenu("Upload date", listOf(0 to "Any time", 1 to "Last hour", 2 to "Today", 3 to "This week", 4 to "This month", 5 to "This year"), f.date) { s.use(f.copy(date = it)) }
        FilterMenu("Length", listOf(0 to "Any length", 4 to "Under 3 minutes", 5 to "3 to 20 minutes", 2 to "Over 20 minutes"), f.length) { s.use(f.copy(length = it)) }
        FilterMenu("Order", listOf(0 to "Relevance", 3 to "Popularity"), f.sort) { s.use(f.copy(sort = it)) }
        if (!f.none) TextButton({ s.use(SearchFilter()) }) { Text("Clear") }
    }
}

@Composable
private fun FilterMenu(title: String, options: List<Pair<Int, String>>, value: Int, set: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            value != 0, { open = true }, { Text(if (value == 0) title else options.first { it.first == value }.second) },
            trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), null, Modifier.size(18.dp)) },
        )
        DropdownMenu(open, { open = false }) {
            options.forEach { (v, label) ->
                DropdownMenuItem(
                    { Text(label) }, { set(v); open = false },
                    leadingIcon = { if (v == value) Icon(painterResource(R.drawable.ic_check), null) },
                )
            }
        }
    }
}

// ---- notifications --------------------------------------------------------------------------------

/** Signed out, Notifications lists the newest uploads of the channels on this phone, worded like YouTube's. ponytail: the newest 50. */
private fun localNotes(feed: List<StreamInfoItem>): List<Note> = Local.feed(feed).take(50).map { i ->
    val verb = if (i.streamType == StreamType.LIVE_STREAM) "is live" else "uploaded"
    val ch = channelOf(i)
    val avatar = App.subs.list.firstOrNull { it.id == ch }?.avatar ?: i.uploaderAvatars.best(88)
    Note(i.url, "${i.uploaderName ?: "A channel"} $verb: ${i.name}", ago(i), avatar, i.thumbnails.best(), i.url)
}

/** Signed in, the account's inbox; signed out, the uploads of the channels on this phone (one page). */
fun notePages(): Pages<Note> =
    if (Session.signedIn) Session.notifications() else Pair({ localNotes(App.subs.freshFeed()) to null }, { _ -> emptyList<Note>() to null })

/** The count on the bell. */
object Notes {
    /** Signed in: the ids on the inbox's first page at the last check. */
    private var latest by mutableStateOf<List<String>>(emptyList())
    private var checkedAt = 0L

    /** The newest notifications Notifications hasn't shown yet. */
    val unseen by derivedStateOf {
        val ids = if (Session.signedIn) latest else localNotes(App.subs.feed).map { it.id }
        ids.count { it !in Local.seenNotes }
    }

    /** Signed in, reads the inbox's first page; at most every 15 minutes (Atube opening or coming back). */
    fun check() {
        val now = SystemClock.elapsedRealtime()
        if (!Session.signedIn || (checkedAt > 0 && now - checkedAt < 15 * 60_000)) return
        checkedAt = now
        App.scope.launch {
            runCatching { Session.notifications().first() }
                .onSuccess { (list, _) -> latest = list.map { it.id } }
                .onFailure { Log.d("Atube", "notifications check failed", it) }
        }
    }
}

/** Like YouTube's: a dot while new, the channel's picture, the message and when, and the video's thumbnail. */
@Composable
private fun NoteRow(n: Note, new: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = n.url != null, onClick = onClick).semantics { if (new) stateDescription = "New" }
            .padding(end = 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Box(Modifier.padding(horizontal = 6.dp, vertical = 22.dp).size(4.dp).clip(CircleShape).background(if (new) MaterialTheme.colorScheme.primary else Color.Transparent))
        Avatar(n.avatar, n.text, 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(n.text, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            n.time?.let { Text(it, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        n.thumb?.let {
            AsyncImage(it, null, Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentScale = ContentScale.Crop)
        }
    }
}

/** The bell's screen, in YouTube's sections ("Important", …). What was new on opening keeps its dot for this visit. */
@Composable
fun NotificationsScreen(s: Screen.Notifications, padding: PaddingValues, openUrl: (String) -> Unit) {
    val list = s.list
    val before = remember(s) { Local.seenNotes.toSet() }
    LaunchedEffect(list.items.size) { Local.seeNotes(list.items.map { it.id }) }
    BarsFollow(list.grid)
    Refreshable(list.loading && list.items.isNotEmpty(), list::refresh, padding) {
        LazyVerticalGrid(
            GridCells.Fixed(1), Modifier.fillMaxSize(), list.grid,
            PaddingValues(top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 8.dp),
        ) {
            if (!Session.signedIn) full {
                Text(
                    "New videos from the channels you subscribe to on this phone. Sign in for your account's notifications.",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            var section: String? = null
            list.items.forEach { n ->
                val title = n.section
                if (title != null && title != section) {
                    item(key = "section ${n.id}") { Text(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium) }
                    section = title
                }
                item(key = n.id) { NoteRow(n, n.id !in before) { n.url?.let(openUrl) } }
            }
            full { Footer(list, if (Session.signedIn) "No notifications yet" else "Subscribe to channels to see their new videos here") }
        }
    }
}

/** A list screen; in a playlist, the videos after the tapped one play next (the queue). */
@Composable
fun ListingScreen(s: Screen.Listing, padding: PaddingValues, open: (InfoItem) -> Unit) {
    val play: (InfoItem) -> Unit = { item ->
        if (s.playlist && item is StreamInfoItem) Playback.queueAfter(s.list.items.filterIsInstance<StreamInfoItem>(), item)
        open(item)
    }
    Items(s.list, padding, play, "Nothing here yet") {
        full {
            Column(Modifier.padding(horizontal = Space.xs, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Text(s.title, style = MaterialTheme.typography.headlineSmall)
                val videos = s.list.items.filterIsInstance<StreamInfoItem>()
                if (s.playlist && videos.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Button({ playAll(videos) }) { Text("Play all") }
                    FilledTonalButton({ playAll(videos, shuffle = true) }, enabled = videos.size > 1) { Text("Shuffle") }
                }
            }
        }
    }
}

@Composable
fun ChannelScreen(s: Screen.Channel, padding: PaddingValues, open: (InfoItem) -> Unit) {
    LaunchedEffect(s) { s.load() }
    val info = s.info
    val tab = s.tabs.getOrNull(s.tab)
    if (info == null) {
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            s.error?.let { e -> ErrorState(e, { s.load(retry = true) }) } ?: Loading()
        }
        return
    }
    var searching by remember(s) { mutableStateOf(s.query.isNotEmpty()) }
    val labels = s.tabs.map { it.first } + s.pages
    val label = labels.getOrNull(s.tab)
    val header: LazyGridScope.() -> Unit = {
        full { ChannelHeader(info, s.extras?.search != null) { searching = true } }
        if (searching) full { ChannelSearch(s) { searching = false; s.useQuery("") } }
        else {
            if (labels.size > 1) full {
                LazyRow(state = s.chips, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(labels.size) { k -> FilterChip(k == s.tab, { s.tab = k }, { Text(labels[k]) }) }
                }
            }
            if (label == "Videos") full { VideoTools(s, info) }
        }
    }
    when {
        searching -> s.found?.let { Items(it, padding, open, "No videos match", header = header) } ?: Grid(emptyList(), remember { LazyGridState() }, padding, open, header = header)
        label == "Posts" -> s.posts?.let { posts ->
            Grid(emptyList(), posts.grid, padding, open, header = header) {
                items(posts.items, key = { "post:" + it.id }, span = { GridItemSpan(maxLineSpan) }) { PostCard(it, open) }
                full { Footer(posts, "No posts") }
            }
        }
        label == "About" -> {
            LaunchedEffect(s) { s.loadAbout() }
            Grid(emptyList(), remember { LazyGridState() }, padding, open, header = header) { full { AboutPage(s) } }
        }
        s.tab < s.tabs.size -> Items((if (label == "Videos") s.sorted else null) ?: s.tabs[s.tab].second, padding, open, "Nothing here", header = header)
        else -> Grid(emptyList(), remember { LazyGridState() }, padding, open, header = header) { full { Text("No videos", Modifier.padding(16.dp)) } }
    }
}

/** Plays a channel's uploads (its UU… playlist), newest first or shuffled. ponytail: the first page (about 100). */
private fun playChannel(info: ChannelInfo, shuffle: Boolean) {
    val url = uploadsUrl(info.id) ?: return Snack.show("This channel's videos can't be played as a list")
    App.scope.launch {
        runCatching { Local.filter(firstPage(playlistPages(url))) }
            .onSuccess { if (it.isEmpty()) Snack.show("No videos to play") else playAll(it, shuffle) }
            .onFailure { Snack.show(message(it)) }
    }
}

@Composable
private fun ChannelHeader(info: ChannelInfo, searchable: Boolean, onSearch: () -> Unit) {
    val ctx = LocalContext.current
    val avatar = info.avatars.best(88)
    val sub = Sub(info.id, info.name, avatar)
    LaunchedEffect(info.id) { App.subs.rememberAvatar(info.id, avatar) }
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        info.banners.best(1080)?.let { AsyncImage(it, null, Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(avatar, info.name, 64.dp)
            Column(Modifier.weight(1f)) {
                Text(info.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (info.subscriberCount >= 0) Text("${count(info.subscriberCount)} subscribers", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (searchable) IconButton(onSearch) { Icon(painterResource(R.drawable.ic_search), "Search ${info.name}") }
            MoreButton {
                Menu(info.name, null, avatar, round = true, groups = listOf(
                    listOf(
                        ItemAction(R.drawable.ic_play_arrow_fill, "Play all") { playChannel(info, shuffle = false) },
                        ItemAction(R.drawable.ic_shuffle, "Shuffle") { playChannel(info, shuffle = true) },
                    ),
                    listOfNotNull(
                        uploadsUrl(info.id)?.let { uploads ->
                            ItemAction(R.drawable.ic_download, "Download the newest…") {
                                Sheets.menu = Menu("Download the newest from ${info.name}", null, avatar, round = true, groups = listOf(listOf(10, 25, 50, 100).map { n ->
                                    ItemAction(R.drawable.ic_download, "$n videos") { downloadAll("${info.name}: newest $n") { Local.filter(collect(playlistPages(uploads), n).filterIsInstance<StreamInfoItem>()) } }
                                }))
                            }
                        },
                        ItemAction(R.drawable.ic_share, "Share") { share(ctx, info.url) },
                    ),
                ))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SubscribeButton(sub)
            BellButton(sub)
            AutoDownloadChip(Sub(info.id, info.name))
        }
    }
}

/** The Videos tab's order (YouTube's chips: Latest, Popular, Oldest), and the uploads as a list to play. */
@Composable
private fun VideoTools(s: Screen.Channel, info: ChannelInfo) {
    val sorts = s.extras?.sorts.orEmpty()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
        if (sorts.size > 1) items(sorts.size) { k -> FilterChip(k == s.sort, { s.useSort(k) }, { Text(sorts[k].first) }) }
        item { AssistChip({ playChannel(info, shuffle = false) }, { Text("Play all") }, leadingIcon = { Icon(painterResource(R.drawable.ic_play_arrow_fill), null, Modifier.size(18.dp)) }) }
        item { AssistChip({ playChannel(info, shuffle = true) }, { Text("Shuffle") }, leadingIcon = { Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp)) }) }
    }
}

@Composable
private fun ChannelSearch(s: Screen.Channel, onClose: () -> Unit) {
    var q by remember(s) { mutableStateOf(s.query) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (s.query.isEmpty()) focus.requestFocus() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SearchField(q, { q = it }, "Search ${s.info?.name.orEmpty()}", Modifier.weight(1f).focusRequester(focus)) { s.useQuery(q) }
        IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), "Stop searching") }
    }
}

/**
 * The bell of a channel you follow: what new-video alerts say about it (all of its videos, only live streams and
 * premieres, or nothing). With alerts off, choosing turns them on.
 */
@Composable
private fun BellButton(sub: Sub) {
    val ctx = LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val followed = if (Session.signedIn) Session.isSubscribed(sub.id) else App.subs.isSubscribed(sub.id)
    if (!followed) return
    val bell = Local.bells[sub.id] ?: "all"
    fun use(b: String) {
        Local.useBell(sub.id, b)
        if (b != "none" && !App.prefs.notifyNew) {
            App.prefs.notifyNew = true
            scheduleNewVideos(ctx)
            if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
            Snack.show("New-video alerts are on (every 3 hours)")
        }
    }
    val (icon, said) = when (bell) {
        "none" -> R.drawable.ic_notifications_off to "none"
        "live" -> R.drawable.ic_notifications to "live streams and premieres"
        else -> R.drawable.ic_notifications_active to "all"
    }
    IconButton({
        Sheets.menu = Menu("Notifications from ${sub.name}", if (App.prefs.notifyNew) null else "New-video alerts are off", sub.avatar, round = true, groups = listOf(listOf(
            ItemAction(R.drawable.ic_notifications_active, "All") { use("all") },
            ItemAction(R.drawable.ic_notifications, "Live streams and premieres") { use("live") },
            ItemAction(R.drawable.ic_notifications_off, "None") { use("none") },
        )))
    }) { Icon(painterResource(if (App.prefs.notifyNew) icon else R.drawable.ic_notifications_off), "Notifications from ${sub.name}: ${if (App.prefs.notifyNew) said else "off"}") }
}

/** A channel's post: its text (links work), a picture, an attached video, a poll's choices; likes and when. */
@Composable
private fun PostCard(p: Post, open: (InfoItem) -> Unit) {
    Column(
        // one item for TalkBack: the text, then when and likes (an attached video stays its own)
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).semantics(mergeDescendants = true) {}.padding(Space.l),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        if (p.text.isNotBlank()) Text(p.text, style = MaterialTheme.typography.bodyMedium)
        p.image?.let { AsyncImage(it, null, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium), contentScale = ContentScale.FillWidth) }
        p.video?.let { v -> VideoRow(v) { open(v) } }
        if (p.poll.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            p.poll.forEach { c -> Text(c, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(Space.m), style = MaterialTheme.typography.bodyMedium) }
            p.votes?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(listOfNotNull(p.time, p.likes?.let { "$it likes" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A channel's About: its description, links, and YouTube's facts (subscribers, videos, views, joined, country). */
@Composable
private fun AboutPage(s: Screen.Channel) {
    val ctx = LocalContext.current
    val a = s.about
    when {
        s.aboutError != null -> ErrorState(s.aboutError!!, { s.loadAbout() })
        a == null -> Loading()
        else -> Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
            if (a.description.isNotBlank()) Text(a.description, Modifier.padding(horizontal = Space.xs), style = MaterialTheme.typography.bodyMedium)
            if (a.links.isNotEmpty()) SectionHeader("Links")
            a.links.forEach { (title, url) -> ActionRow(R.drawable.ic_link, title, sub = url.removePrefix("https://").removePrefix("http://")) { openWeb(ctx, url) } }
            if (a.facts.isNotEmpty()) SectionHeader("More info")
            a.facts.forEach { Text(it, Modifier.padding(horizontal = Space.l, vertical = Space.xs), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** Auto-download, for a channel you follow: its new videos download by themselves on Wi-Fi (Settings › Downloads). */
@Composable
private fun AutoDownloadChip(sub: Sub) {
    val ctx = LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val followed = if (Session.signedIn) Session.isSubscribed(sub.id) else App.subs.isSubscribed(sub.id)
    val on = Local.autoDl.any { it.id == sub.id }
    if (!followed && !on) return
    FilterChip(on, {
        Local.useAutoDl(sub, !on)
        scheduleNewVideos(ctx)
        if (!on && Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Snack.show(if (on) "No more auto-downloads from ${sub.name}" else "New videos from ${sub.name} will download on Wi-Fi")
    }, { Text("Auto-download") }, leadingIcon = { Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp)) })
}
