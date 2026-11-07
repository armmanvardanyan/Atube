@file:OptIn(ExperimentalMaterial3Api::class)

package com.atube

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.text.DateFormat
import java.util.Date

/** What the watch page's parts can open (PlayerScreen decides: a sheet on phones, a tab of the side pane when wide). */
class WatchActions(
    val open: (InfoItem) -> Unit, val openUrl: (String) -> Unit, val onChannel: (String) -> Unit,
    val comments: () -> Unit, val chapters: () -> Unit, val ai: () -> Unit, val description: () -> Unit,
    val transcript: () -> Unit, val sleep: () -> Unit, val chat: () -> Unit, val lyrics: () -> Unit,
)

/** The wide player's side pane, in tabs. */
enum class Pane(val title: String) {
    Details("Details"), UpNext("Up next"), Chat("Live chat"), Lyrics("Lyrics"), Chapters("Chapters"), Comments("Comments"), Transcript("Transcript"),
}

/** Music videos (YouTube's category) get Lyrics. */
fun isMusic(info: StreamInfo?) = info?.category.equals("Music", ignoreCase = true)

/** Views, date, likes and (Return YouTube Dislike) dislikes, as words; signed in, Like and Dislike are in the actions. */
@Composable
private fun metaLine(info: StreamInfo): String {
    var dislikes by remember(info.id) { mutableStateOf<Long?>(null) }
    if (App.prefs.dislikes) LaunchedEffect(info.id) { dislikes = runCatching { dislikes(info.id) }.getOrNull() }
    return listOfNotNull(
        info.viewCount.takeIf { it >= 0 }?.let { "${count(it)} views" },
        info.uploadDate?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(it.instant)) } ?: info.textualUploadDate,
        info.likeCount.takeIf { it >= 0 }?.let { "👍 ${count(it)}" },
        dislikes?.let { "👎 ${count(it)}" },
    ).joinToString(" · ")
}

/**
 * Under the video, as on YouTube: the title (a tap opens the description), what it is, the channel with Subscribe,
 * the actions by name, the comments' first one, then Up next (`related`; the wide player shows it in its pane).
 */
@Composable
fun WatchDetails(a: WatchActions, thread: Paged<CommentsInfoItem>?, related: Boolean, description: Boolean = false) {
    val p = Playback
    val info = p.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl)) {
        item {
            Column(Modifier.fillMaxWidth().clickable(enabled = info != null, onClickLabel = "Show the description", onClick = a.description).padding(Space.l)) {
                val title = info?.let { brandedTitle(it.id, it.name) } ?: p.preview?.let { titleOf(it) } ?: p.local?.name.orEmpty()
                Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
                if (info != null) Text(metaLine(info) + "  ·  …more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (p.local != null) Text("Saved file", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        p.error?.let { e ->
            item {
                ErrorState(
                    e, {
                        when {
                            p.local != null -> p.openFile(p.local!!)
                            info != null -> p.reload()
                            else -> p.lastUrl?.let { p.open(it) }
                        }
                    },
                    second = p.lastUrl?.takeIf { p.local == null && !p.backup && Connectivity.online }?.let { u -> "Try the backup player" to { p.tryBackup(u) } },
                )
            }
        }
        if (info == null) {
            if (related) upNext(a.open, a.sleep)
            return@LazyColumn
        }
        item {
            val avatar = info.uploaderAvatars.best(88)
            Row(Modifier.fillMaxWidth().padding(horizontal = Space.l).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(Space.m), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                Row(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.extraLarge).clickable(onClickLabel = "Open the channel") { a.onChannel(info.uploaderUrl) }.heightIn(min = Touch),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
                ) {
                    Avatar(avatar, info.uploaderName, 40.dp)
                    Column {
                        Text(info.uploaderName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (info.uploaderSubscriberCount >= 0) Text("${count(info.uploaderSubscriberCount)} subscribers", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                SubscribeButton(channelId(info.uploaderUrl)?.let { Sub(it, info.uploaderName, avatar) })
            }
        }
        item { WatchActionsRow(a, Modifier.padding(vertical = Space.s)) }
        if (LiveChat.token != null) item { ChatTeaser(a.chat) }
        if (thread != null) item { CommentsTeaser(thread, a.comments) }
        // The wide player's Details tab has the description itself
        if (description) item { DescriptionBody(info, a) }
        if (related) upNext(a.open, a.sleep)
    }
}

/** An action under the video: its icon and its name (names stay: icon-only rows tested badly). */
@Composable
fun ActionPill(icon: Int, label: String, on: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(onClick = onClick).semantics { if (on) stateDescription = "On" }, contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(CircleShape).background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh).heightIn(min = 36.dp).padding(horizontal = Space.m),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            Icon(painterResource(icon), null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Share, Save, Download, Ask AI and Transcript, in a row that scrolls. */
@Composable
fun WatchActionsRow(a: WatchActions, modifier: Modifier = Modifier) {
    val p = Playback
    val info = p.current ?: return
    val ctx = LocalContext.current
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        if (isMusic(info)) ActionPill(R.drawable.ic_music_note, "Lyrics", onClick = a.lyrics)
        if (Session.signedIn) Rating(info.id)
        ActionPill(R.drawable.ic_share, "Share") { Sheets.menu = shareMenu(info, p.player.currentPosition / 1000, ctx) }
        ActionPill(R.drawable.ic_playlist_add, "Save") { Sheets.saveTo = listOfNotNull(p.playing()) }
        ActionPill(R.drawable.ic_download, "Download") { Sheets.download = info.url }
        ActionPill(R.drawable.ic_auto_awesome, "Ask AI", onClick = a.ai)
        if (p.subtitles(info).isNotEmpty()) ActionPill(R.drawable.ic_notes, "Transcript", onClick = a.transcript)
    }
}

/**
 * Like and Dislike as the account: YouTube's own state for the video, read from its watch page signed in; a tap sends
 * it (again to clear). Liked videos land in the account's Liked list.
 */
@Composable
private fun Rating(id: String) {
    var rating by remember(id) { mutableStateOf("INDIFFERENT") }
    LaunchedEffect(id) { runCatching { Session.rating(id) }.onSuccess { rating = it } }
    val scope = rememberCoroutineScope()
    fun rate(to: String) {
        val was = rating
        val next = if (was == to) "INDIFFERENT" else to
        rating = next
        scope.launch { runCatching { Session.rate(id, next) }.onFailure { rating = was; Snack.show("Couldn't rate it: ${it.message}") } }
    }
    ActionPill(R.drawable.ic_thumb_up, if (rating == "LIKE") "Liked" else "Like", rating == "LIKE") { rate("LIKE") }
    ActionPill(R.drawable.ic_thumb_down, "Dislike", rating == "DISLIKE") { rate("DISLIKE") }
}

/** Share's choices: the link, the link at this moment, or a copy of it. */
fun shareMenu(info: StreamInfo, sec: Long, ctx: Context) = Menu("Share", info.name, info.thumbnails.best(), round = false, groups = listOf(
    listOfNotNull(
        ItemAction(R.drawable.ic_share, "Share link") { share(ctx, info.url) },
        ItemAction(R.drawable.ic_share, "Share at ${clock(sec)}") { share(ctx, withTime(info.url, sec)) }.takeIf { sec > 0 },
        ItemAction(R.drawable.ic_upload_file, "Copy link") {
            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("YouTube link", info.url))
            Snack.show("Link copied")
        },
    ),
))

/** The comments' first one under "Comments": a tap opens them all. */
@Composable
private fun CommentsTeaser(thread: Paged<CommentsInfoItem>, onOpen: () -> Unit) {
    LaunchedEffect(thread) { thread.more() }
    val first = thread.items.firstOrNull()
    if (first == null && (thread.done || thread.error != null)) return
    Column(
        Modifier.padding(horizontal = Space.l, vertical = Space.s).fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = "Open the comments", onClick = onOpen).padding(Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Text("Comments", style = MaterialTheme.typography.titleSmall)
        if (first != null) Row(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
            Avatar(first.uploaderAvatars.best(64), first.uploaderName, 24.dp)
            Text(AnnotatedString.fromHtmlOrPlain(first), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        } else Text("Loading…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun AnnotatedString.Companion.fromHtmlOrPlain(c: CommentsInfoItem): AnnotatedString = html(c.commentText)

/** A live stream's chat (or a past one's replay): a tap opens it. Nothing is asked until it's open. */
@Composable
private fun ChatTeaser(onOpen: () -> Unit) {
    val replay = LiveChat.token?.second == true
    Row(
        Modifier.padding(horizontal = Space.l, vertical = Space.s).fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = "Open the live chat", onClick = onOpen).padding(Space.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Icon(painterResource(R.drawable.ic_comment), null)
        Column(Modifier.weight(1f)) {
            Text(if (replay) "Live chat replay" else "Live chat", style = MaterialTheme.typography.titleSmall)
            Text(if (replay) "What was said, as the video plays" else "What's being said now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The chat, newest at the bottom and followed while you're at the bottom; it's asked for only while shown. */
@Composable
fun LiveChatView(modifier: Modifier = Modifier) {
    LaunchedEffect(LiveChat.token) { LiveChat.follow() }
    val state = rememberLazyListState()
    val msgs = LiveChat.msgs
    LaunchedEffect(msgs.size) {
        val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (msgs.isNotEmpty() && last >= msgs.size - 4) state.animateScrollToItem(msgs.lastIndex)
    }
    Column(modifier) {
        LiveChat.status?.let { Text(it, Modifier.padding(horizontal = Space.l, vertical = Space.s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (msgs.isEmpty() && LiveChat.status == null) Loading()
        LazyColumn(Modifier.weight(1f, fill = false), state) {
            items(msgs, key = { it.id.ifEmpty { it.hashCode().toString() } }) { m ->
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs)
                        .then(if (m.paid != null) Modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.tertiaryContainer).padding(Space.s) else Modifier),
                ) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = if (m.owner) MaterialTheme.colorScheme.primary else if (m.member) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)) {
                                append(m.author)
                            }
                            m.paid?.let { append("  $it") }
                            append("  ")
                            append(m.text)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
fun LiveChatSheet(visible: Boolean, onDismiss: () -> Unit) = GlassSheet(visible, onDismiss, title = if (LiveChat.token?.second == true) "Live chat replay" else "Live chat") {
    if (visible) LiveChatView(Modifier.fillMaxWidth().weight(1f, fill = false))
}

/** The song's words: synced lines that follow the music (tap one to jump), else the plain text; from LRCLIB. */
@Composable
fun LyricsView(modifier: Modifier = Modifier) {
    val info = Playback.current ?: return
    var found by remember(info.id) { mutableStateOf<Lyrics.Found?>(null) }
    var done by remember(info.id) { mutableStateOf(false) }
    var error by remember(info.id) { mutableStateOf<String?>(null) }
    var attempt by remember(info.id) { mutableIntStateOf(0) }
    LaunchedEffect(info.id, attempt) {
        error = null
        runCatching { Lyrics.find(info) }.onSuccess { found = it; done = true }.onFailure { error = message(it) }
    }
    Column(modifier) {
        SwitchRow("Show on the video", "The line being sung, where captions go", App.prefs.lyricsOnVideo) { App.prefs.lyricsOnVideo = it }
        val f = found
        when {
            error != null -> ErrorState(error!!, { attempt++ })
            !done -> Loading()
            f == null -> EmptyState(R.drawable.ic_music_note, "No lyrics found", "LRCLIB doesn't have this song, or its title doesn't say the artist.")
            f.synced.isNotEmpty() -> TimedLines(f.synced, "Search the lyrics", Modifier.weight(1f, fill = false))
            else -> Text(f.plain.orEmpty(), Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(Space.l), style = MaterialTheme.typography.bodyLarge)
        }
        Text("Lyrics from LRCLIB", Modifier.padding(horizontal = Space.l, vertical = Space.xs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun LyricsSheet(visible: Boolean, onDismiss: () -> Unit) = GlassSheet(visible, onDismiss, title = "Lyrics") {
    if (visible) LyricsView(Modifier.fillMaxWidth().weight(1f, fill = false))
}

/** The description: what the video is, with links that seek in place, and its chapters and transcript. */
@Composable
fun DescriptionSheet(visible: Boolean, a: WatchActions, onDismiss: () -> Unit) {
    val info = Playback.current
    GlassSheet(visible, onDismiss, title = "Description") {
        if (info == null) return@GlassSheet
        Column(Modifier.verticalScroll(rememberScrollState())) {
            DescriptionBody(info, a)
            if (Playback.chapters.isNotEmpty()) ActionRow(R.drawable.ic_toc, "Chapters", sub = "${Playback.chapters.size} chapters") { onDismiss(); a.chapters() }
            if (Playback.subtitles(info).isNotEmpty()) ActionRow(R.drawable.ic_notes, "Transcript", sub = "The video's words, to read and search") { onDismiss(); a.transcript() }
        }
    }
}

/** The title, the numbers and the description's text (the sheet, and the wide player's Details tab). */
@Composable
fun DescriptionBody(info: StreamInfo, a: WatchActions) {
    Column(Modifier.padding(horizontal = Space.l, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Text(brandedTitle(info.id, info.name), style = MaterialTheme.typography.titleMedium)
        Text(metaLine(info), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(linkedHtml(info.description, a.openUrl), style = MaterialTheme.typography.bodyMedium)
    }
}

// ---- Up next and the queue ---------------------------------------------------------------------

/**
 * The queue (shuffle, repeat, sleep and its menu above it; drag ≡ to reorder; ✕ to remove, with Undo), then what
 * autoplay would play next (✕ skips it), then Up next: the related videos the feed rules let through.
 */
fun LazyListScope.upNext(open: (InfoItem) -> Unit, onSleep: () -> Unit) {
    val p = Playback
    if (p.queue.isNotEmpty()) {
        item(key = "queue-head") { QueueHeader(onSleep) }
        itemsIndexed(p.queue, key = { _, it -> "q" + it.url }) { _, item -> QueueRow(item, open) }
    }
    val next = if (p.queue.isEmpty() && (App.prefs.autoplay || p.androidAuto) && p.current != null) p.nextRelated() else null
    val related = Local.feed(p.current?.relatedItems.orEmpty().filterIsInstance<StreamInfoItem>()).distinctBy { it.url }.filter { it.url != next?.url }
    if (related.isEmpty() && next == null) return
    item(key = "up-next-head") {
        Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.s, top = Space.s), verticalAlignment = Alignment.CenterVertically) {
            Text("Up next", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text("Autoplay", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Switch(App.prefs.autoplay, { App.prefs.autoplay = it }, Modifier.padding(start = Space.s).semantics { contentDescription = "Autoplay" })
        }
    }
    next?.let { n ->
        item(key = "plays-next") {
            Column {
                Text("Plays next", Modifier.padding(horizontal = Space.l), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                VideoRow(n, Modifier.padding(horizontal = Space.m), trailing = {
                    IconButton({
                        p.notNext += n.url
                        Snack.show("It won't play next", "Undo") { p.notNext.remove(n.url) }
                    }) { Icon(painterResource(R.drawable.ic_close), "Don't play this next") }
                }) { open(n) }
            }
        }
    }
    items(related, key = { it.url }) { item -> VideoRow(item, Modifier.padding(horizontal = Space.m).animateItem()) { open(item) } }
}

@Composable
private fun QueueHeader(onSleep: () -> Unit) {
    val p = Playback
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.xs, top = Space.s), verticalAlignment = Alignment.CenterVertically) {
        Text("Queue · ${p.queue.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        IconButton({ p.useShuffle(!p.shuffle) }) {
            Icon(painterResource(R.drawable.ic_shuffle), if (p.shuffle) "Shuffle is on" else "Shuffle", tint = if (p.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton({ p.useRepeat(nextRepeat(p.repeat)); Snack.show("Repeat: ${repeatLabel(p.repeat)}") }) {
            Icon(painterResource(repeatIcon(p.repeat)), "Repeat: ${repeatLabel(p.repeat)}", tint = if (p.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onSleep) {
            Icon(painterResource(R.drawable.ic_bedtime), if (p.sleep != null) "Sleep timer is on" else "Sleep timer", tint = if (p.sleep != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MoreButton {
            Menu("Queue", videos(p.queue.size), null, round = false, groups = listOf(listOf(
                ItemAction(R.drawable.ic_playlist_add, "Save as a playlist") { Sheets.saveTo = p.queue.toList() },
                ItemAction(R.drawable.ic_delete, "Clear the queue") {
                    val was = p.queue.toList()
                    p.queue.clear()
                    Snack.show("Queue cleared", "Undo") { p.queue.addAll(0, was) }
                },
            )))
        }
    }
}

/** The repeat icon for a mode: off, the queue, one video. */
fun repeatIcon(mode: Int) = when (mode) {
    androidx.media3.common.Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one_on
    androidx.media3.common.Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat_on
    else -> R.drawable.ic_repeat
}

/**
 * A queued video: drag ≡ to move it (it swaps with its neighbour past half a row), ✕ removes it; its menu (⋮,
 * long-press, TalkBack) moves it up or down too.
 */
@Composable
private fun LazyItemScope.QueueRow(item: StreamInfoItem, open: (InfoItem) -> Unit) {
    val p = Playback
    var dy by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var h by remember { mutableIntStateOf(1) }
    fun index() = p.queue.indexOfFirst { it.url == item.url }
    fun move(to: Int) {
        val i = index()
        if (i < 0 || to !in p.queue.indices) return
        p.queue.add(to, p.queue.removeAt(i))
    }
    val i = index()
    val extra = listOfNotNull(
        ItemAction(R.drawable.ic_arrow_upward, "Move up") { move(index() - 1) }.takeIf { i > 0 },
        ItemAction(R.drawable.ic_arrow_downward, "Move down") { move(index() + 1) }.takeIf { i < p.queue.lastIndex },
    )
    Box(
        Modifier.zIndex(if (dragging) 1f else 0f).graphicsLayer { translationY = dy }.onSizeChanged { h = it.height.coerceAtLeast(1) }
            .then(if (dragging) Modifier else Modifier.animateItem()),
    ) {
        VideoRow(item, Modifier.padding(horizontal = Space.m).background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent), extra = extra, trailing = {
            Icon(
                painterResource(R.drawable.ic_drag_handle), "Drag to move",
                Modifier.size(Touch).padding(Space.m).pointerInput(item.url) {
                    detectVerticalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = { dragging = false; dy = 0f },
                        onDragCancel = { dragging = false; dy = 0f },
                    ) { change, amount ->
                        change.consume()
                        dy += amount
                        val k = index()
                        if (dy > h / 2f && k < p.queue.lastIndex) { move(k + 1); dy -= h }
                        else if (dy < -h / 2f && k > 0) { move(k - 1); dy += h }
                    }
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton({
                val k = index()
                p.queue.remove(item)
                Snack.show("Removed from the queue", "Undo") { p.queue.add(k.coerceIn(0, p.queue.size), item) }
            }) { Icon(painterResource(R.drawable.ic_close), "Remove from the queue") }
        }) {
            p.queue.remove(item)
            open(item)
        }
    }
}

// ---- the transcript ------------------------------------------------------------------------------

/** The rows holding every word of `q` (any case); all of them for a blank one. */
fun transcriptHits(rows: List<Sentence>, q: String): List<Sentence> {
    val words = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return if (words.isEmpty()) rows else rows.filter { r -> words.all { r.text.lowercase().contains(it) } }
}

/** Which row is being said at `ms`: the last one started by then; -1 before the first. */
fun rowAt(rows: List<Sentence>, ms: Long): Int = rows.indexOfLast { it.startMs <= ms }

/** The transcript: the video's captions as sentences (with their translation while Translate is on). */
@Composable
fun Transcript(modifier: Modifier = Modifier) {
    val p = Playback
    val info = p.current
    var attempt by remember(info?.id) { mutableIntStateOf(0) }
    var rows by remember(info?.id) { mutableStateOf<List<Sentence>?>(null) }
    var error by remember(info?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(info?.id, attempt) {
        if (info == null || rows != null) return@LaunchedEffect
        error = null
        runCatching { sentences(Ai.of(info.id).lines(info)) }.onSuccess { rows = it }.onFailure { error = message(it) }
    }
    // With Translate on, its sentences (and their translations) are the rows
    val all = if (Translate.lang != null && Translate.lines.isNotEmpty()) Translate.lines else rows
    when {
        info == null -> Unit
        error != null && all == null -> ErrorState(error!!, { attempt++ }, modifier)
        all == null -> Loading(modifier)
        all.isEmpty() -> EmptyState(R.drawable.ic_notes, "No transcript", "This video's captions are empty.", modifier = modifier)
        else -> TimedLines(all, "Search the transcript", modifier)
    }
}

/**
 * Timed lines (a transcript, lyrics): a search field, then the lines with their times (and a translation while
 * Translate is on); a tap jumps there. The one being said is marked and kept in view, unless you scrolled in the
 * last 5 seconds.
 */
@Composable
fun TimedLines(all: List<Sentence>, searchHint: String, modifier: Modifier = Modifier) {
    val p = Playback
    var q by remember { mutableStateOf("") }
    val shown = remember(all, q) { transcriptHits(all, q) }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            now = p.player.currentPosition
            delay(250)
        }
    }
    val state = rememberLazyListState()
    var touchedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state) { snapshotFlow { state.isScrollInProgress }.filter { it }.collect { touchedAt = System.currentTimeMillis() } }
    val current = rowAt(shown, now)
    LaunchedEffect(current) {
        if (current >= 0 && System.currentTimeMillis() - touchedAt > 5000) state.animateScrollToItem((current - 2).coerceAtLeast(0))
    }
    Column(modifier) {
        SearchField(q, { q = it }, searchHint)
        if (shown.isEmpty()) EmptyState(R.drawable.ic_search, "Not found", "Nothing matches “${q.trim()}”.")
        LazyColumn(Modifier.weight(1f, fill = false), state) {
            itemsIndexed(shown, key = { k, r -> "${r.startMs}-$k" }) { k, r ->
                val on = k == current
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Play from here") { p.player.seekTo(r.startMs) }
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                        .padding(horizontal = Space.l, vertical = Space.s),
                    horizontalArrangement = Arrangement.spacedBy(Space.m),
                ) {
                    Text(clock(r.startMs / 1000), Modifier.width(52.dp), style = MaterialTheme.typography.labelMedium.merge(Tabular), color = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(highlighted(r.text, q), style = MaterialTheme.typography.bodyMedium)
                        Translate.done[r.startMs]?.takeIf { Translate.lang != null }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** `text` with the words of `q` in bold. */
private fun highlighted(text: String, q: String): AnnotatedString = buildAnnotatedString {
    val words = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return@buildAnnotatedString append(text)
    val lower = text.lowercase()
    var i = 0
    while (i < text.length) {
        val hit = words.mapNotNull { w -> lower.indexOf(w, i).takeIf { it >= 0 }?.let { it to w } }.minByOrNull { it.first }
        if (hit == null) { append(text.substring(i)); break }
        append(text.substring(i, hit.first))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(hit.first, hit.first + hit.second.length)) }
        i = hit.first + hit.second.length
    }
}

@Composable
fun TranscriptSheet(visible: Boolean, onDismiss: () -> Unit) {
    GlassSheet(visible, onDismiss, title = "Transcript") {
        if (visible) Transcript(Modifier.fillMaxWidth().weight(1f, fill = false))
    }
}
