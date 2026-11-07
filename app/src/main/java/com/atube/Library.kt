@file:OptIn(ExperimentalMaterial3Api::class)

package com.atube

import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Who's signed in, in a row: the picture and name, or Sign in. In You, the account sheet and Settings › Account. */
@Composable
fun AccountCard() {
    val s = Session
    Row(Modifier.fillMaxWidth().padding(Space.l), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        if (s.signedIn) Avatar(s.avatar, s.name ?: "?", 56.dp)
        else Icon(painterResource(R.drawable.ic_account_circle), null, Modifier.padding(Space.xs), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(if (s.signedIn) s.name ?: "Signed in" else "Not signed in", style = MaterialTheme.typography.titleLarge)
            Text(
                if (s.signedIn) "Your recommendations, subscriptions, history and playlists" else "Videos play without an account. Sign in on Google's own page for yours.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!s.signedIn) Button({ Sheets.account = false; nav.push(Screen.SignIn) }) { Text("Sign in") }
    }
}

/**
 * The account button's sheet: who's signed in, Sign in or out (out asks once: the sign-in can't come back without
 * Google's page), incognito, Ask Gemini and Settings.
 */
/** A Google sign-in sent from a paired device: used only after "Use it". */
@Composable
fun SessionOfferSheet() {
    val o = Sync.offered
    GlassSheet(o != null, { Sync.offered = null }, title = "Sign in from ${o?.from.orEmpty()}") {
        val offer = o ?: return@GlassSheet
        Text(
            "Use ${offer.from}'s Google sign-in here? It replaces any account signed in here. Google may sign both devices out if it notices.",
            Modifier.padding(horizontal = Space.l), style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.padding(Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Button({
                Sync.offered = null
                App.scope.launch {
                    runCatching { Session.adopt(offer.cookies) }
                        .onSuccess { Snack.show(Session.name?.let { "Signed in as $it" } ?: "Signed in") }
                        .onFailure { Snack.show("Couldn't sign in: ${message(it)}") }
                }
            }) { Text("Use it") }
            OutlinedButton({ Sync.offered = null }) { Text("No") }
        }
    }
}

@Composable
fun AccountSheet() {
    val s = Session
    var confirm by remember { mutableStateOf(false) }
    fun go(screen: Screen) { Sheets.account = false; nav.push(screen) }
    GlassSheet(Sheets.account, { Sheets.account = false; confirm = false }) {
        AccountCard()
        if (s.signedIn) {
            if (!confirm) ActionRow(R.drawable.ic_logout, "Sign out") { confirm = true }
            else Column(Modifier.padding(horizontal = Space.l, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Text("Sign out? Signing in again goes through Google's page.", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Button({ s.signOut(); confirm = false; Sheets.account = false; Snack.show("Signed out") }) { Text("Sign out") }
                    OutlinedButton({ confirm = false }) { Text("Cancel") }
                }
            }
        }
        ActionRow(
            R.drawable.ic_domino_mask, "Incognito", sub = "No history, searches or resume points while it's on",
            trailing = { Switch(Incognito.on, null) },
        ) { Incognito.on = !Incognito.on }
        ActionRow(R.drawable.ic_auto_awesome, "Ask Gemini", sub = "Describe what you'd like to watch") { go(Screen.Chat) }
        ActionRow(R.drawable.ic_settings, "Settings") { go(Screen.Settings()) }
    }
}

/** The id of an account playlist from its URL (…/playlist?list=<id>). */
fun playlistId(url: String): String? = runCatching { YT.playlistLHFactory.getId(url) }.getOrNull()

/** The video a Mix ("RD…") was made from. YouTube serves Mix lists to no signed-out client (NewPipe included, 2026-10-14). */
fun mixSeed(url: String): String? {
    val id = playlistId(url)?.takeIf { it.startsWith("RD") } ?: return null
    // NewPipe takes "watch?v=…&list=RD…" for a Mix link rather than a video one, so `videoId` refuses it: read v= here
    return Regex("""[?&]v=([\w-]{11})""").find(url)?.groupValues?.get(1) ?: id.removePrefix("RD").takeIf { it.length == 11 }
}

/**
 * You (YouTube's name for the library): the account, the history and the playlists as shelves (this phone's first,
 * then the account's Watch later, Liked and playlists), and Settings.
 */
@Composable
fun YouScreen(padding: PaddingValues, open: (InfoItem) -> Unit) {
    val ctx = LocalContext.current
    val s = Session
    val state = rememberLazyListState()
    BarsFollow(state) { state.animateScrollToItem(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(s.signedIn, attempt) {
        if (s.signedIn && s.playlists == null) runCatching { s.loadPlaylists() }.onFailure { error = message(it) }
    }
    val history = Watched.history().take(20)
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = padding) {
        item { PageIntro("YOUR COLLECTION", "Library", "Everything you have watched and saved, in one place.", Modifier.padding(horizontal = Space.l)) }
        item { LibraryShortcuts() }
        item { AccountCard() }
        item { SectionHeader(if (Incognito.on) "History (incognito)" else "History", action = "View all" to { nav.push(Screen.History()) }) }
        item {
            if (history.isEmpty()) Text("Videos you watch show up here.", Modifier.padding(horizontal = Space.l), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                items(history, key = { it.id }) { w ->
                    val item = w.item()
                    val remove = ItemAction(R.drawable.ic_close, "Remove from history") {
                        Watched.remove(w.id)
                        Snack.show("Removed from history", "Undo") { Watched.restore(w.id, w) }
                    }
                    ShelfCard(brandedTitle(w.id, w.title), w.channel, w.thumb, progress = w.fraction, menu = { videoMenu(item, ctx, listOf(remove)) }) { open(item) }
                }
            }
        }
        item { SectionHeader("Playlists") }
        item {
            val lists = s.playlists
            LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                items(Local.playlists, key = { "local ${it.id}" }) { p ->
                    ShelfCard(
                        p.name, "${videos(p.items.size)} · on this phone", p.items.firstOrNull()?.thumb, R.drawable.ic_playlist_play,
                        menu = { playlistMenu(p.name, "On this phone", p.items.firstOrNull()?.thumb, null, ctx, local = p) { p.items.map { it.item() } } },
                    ) { nav.push(Screen.LocalPlaylist(p.id)) }
                }
                if (s.signedIn) {
                    item(key = "wl") {
                        ShelfCard("Watch later", "Your account", null, R.drawable.ic_watch_later, menu = { playlistMenu("Watch later", null, null, null, ctx, all = { collect(s.watchLater(), 500).filterIsInstance<StreamInfoItem>() }) { firstPage(s.watchLater()) } }) {
                            nav.push(Screen.Listing("Watch later", s.watchLater(), playlist = true))
                        }
                    }
                    item(key = "ll") {
                        ShelfCard("Liked videos", "Your account", null, R.drawable.ic_thumb_up, menu = { playlistMenu("Liked videos", null, null, null, ctx, all = { collect(s.liked(), 500).filterIsInstance<StreamInfoItem>() }) { firstPage(s.liked()) } }) {
                            nav.push(Screen.Listing("Liked videos", s.liked(), playlist = true))
                        }
                    }
                    items(lists.orEmpty(), key = { it.url }) { p ->
                        val id = playlistId(p.url)
                        ShelfCard(
                            p.name, if (p.streamCount >= 0) videos(p.streamCount) else null, p.thumbnails.best(), R.drawable.ic_playlist_play,
                            menu = {
                                playlistMenu(p.name, null, p.thumbnails.best(), p.url, ctx, all = { id?.let { collect(s.playlist(it), 500).filterIsInstance<StreamInfoItem>() }.orEmpty() }) {
                                    id?.let { firstPage(s.playlist(it)) }.orEmpty()
                                }
                            },
                        ) { id?.let { nav.push(Screen.Listing(p.name, s.playlist(it), playlist = true)) } }
                    }
                }
            }
        }
        item {
            when {
                s.signedIn && s.playlists == null && error != null -> ErrorState(error!!, { error = null; attempt++ })
                s.signedIn && s.playlists == null -> Loading()
                Local.playlists.isEmpty() && !s.signedIn -> Text(
                    "Playlists on this phone, no account needed: tap ⋮ on a video, then Save to playlist.",
                    Modifier.padding(horizontal = Space.l), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { RecapCard() }
        if (Tab.Downloads !in App.prefs.tabs) item { ActionRow(R.drawable.ic_download, "Downloads", Modifier.padding(top = Space.s)) { nav.push(Screen.Downloads) } }
        item { ActionRow(R.drawable.ic_settings, "Settings", Modifier.padding(top = Space.s)) { nav.push(Screen.Settings()) } }
    }
}

/**
 * The watch history: this phone's (search it, remove one or all with Undo, incognito) or, signed in, the account's
 * on YouTube.
 */
@Composable
fun HistoryScreen(s: Screen.History, padding: PaddingValues, open: (InfoItem) -> Unit) {
    val ctx = LocalContext.current
    val list = Watched.history(s.query)
    val youtube = s.youtube && Session.signedIn
    BarsFollow(s.list)
    if (!youtube) SelectScope(list.map { it.item() }, listOf("Remove from history" to { xs ->
        val gone = xs.mapNotNull { i -> videoId(i.url)?.let { id -> Watched[id]?.let { id to it } } }
        gone.forEach { (id, _) -> Watched.remove(id) }
        Snack.show("${gone.size} removed from history", "Undo") { gone.forEach { (id, w) -> Watched.restore(id, w) } }
    }))
    LazyColumn(Modifier.fillMaxSize().imePadding(), s.list, contentPadding = padding) {
        if (Session.signedIn) item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
                listOf("On this phone", "YouTube").forEachIndexed { k, label ->
                    SegmentedButton((k == 1) == youtube, { s.youtube = k == 1 }, SegmentedButtonDefaults.itemShape(k, 2)) { Text(label) }
                }
            }
        }
        if (youtube) {
            val yt = tabList("ythistory") { Session.history() }
            items(yt.items.filterIsInstance<StreamInfoItem>(), key = { it.url }) { i -> VideoRow(i, Modifier.padding(horizontal = Space.m)) { open(i) } }
            item { Footer(yt, "Nothing here yet") }
            return@LazyColumn
        }
        item { SearchField(s.query, { s.query = it }, "Search your history") }
        item {
            SwitchRow(
                "Incognito", "Nothing new is kept: no history, searches or resume points. It ends when Atube restarts, or after 90 minutes away.",
                Incognito.on,
            ) { Incognito.on = it }
        }
        if (Watched.history().isNotEmpty() && s.query.isBlank()) item {
            Row(Modifier.padding(horizontal = Space.s)) {
                TextButton({ Select.start() }) { Text("Select") }
                TextButton({
                    val all = Watched.history()
                    Watched.clear()
                    Shortcuts.clear(ctx)
                    Snack.show("History cleared", "Undo") { Watched.addAll(all) }
                }) { Text("Clear all history") }
            }
        }
        if (list.isEmpty()) item {
            if (s.query.isBlank()) EmptyState(R.drawable.ic_history, "No history yet", "Videos you watch show up here.")
            else EmptyState(R.drawable.ic_search, "Nothing matches “${s.query.trim()}”")
        }
        items(list, key = { it.id }) { w ->
            val remove: @Composable () -> Unit = {
                androidx.compose.material3.IconButton({
                    Watched.remove(w.id)
                    Snack.show("Removed from history", "Undo") { Watched.restore(w.id, w) }
                }) { Icon(painterResource(R.drawable.ic_close), "Remove from history") }
            }
            VideoRow(w.item(), Modifier.padding(horizontal = Space.m), selectable = true, trailing = remove.takeUnless { Select.on }) { open(w.item()) }
        }
    }
}

/** A playlist on this phone: play it in order or shuffled, rename or delete it; each video's ⋮ moves or removes it. */
@Composable
fun LocalPlaylistScreen(s: Screen.LocalPlaylist, padding: PaddingValues, open: (InfoItem) -> Unit) {
    val p = Local.playlists.firstOrNull { it.id == s.id } ?: return
    val prefs = App.prefs
    val items = p.items.map { it.item() }
    val shown = if (prefs.unwatchedOnly) p.items.filter { Watched.fraction(it.id) < WATCHED } else p.items
    var renaming by remember { mutableStateOf<String?>(null) }
    fun play(first: StreamInfoItem) {
        Playback.queueAfter(items, first)
        open(first)
    }
    BarsFollow(s.list)
    SelectScope(items, listOf("Remove from ${p.name}" to { xs ->
        val urls = xs.mapTo(HashSet()) { it.url }
        Local.putPlaylist(p.copy(items = p.items.filter { it.item().url !in urls }))
        Snack.show("${xs.size} removed from ${p.name}", "Undo") { Local.putPlaylist(p) }
    }))
    LazyColumn(Modifier.fillMaxSize().imePadding(), s.list, contentPadding = padding) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
                Button({ playAll(items) }, enabled = items.isNotEmpty()) { Text("Play all") }
                FilledTonalButton({ playAll(items, shuffle = true) }, enabled = items.size > 1) { Text("Shuffle") }
                TextButton({ renaming = p.name }) { Text("Rename") }
                FilterChip(p.autoClear, { Local.putPlaylist(p.copy(autoClear = !p.autoClear)) }, { Text("Remove when watched") })
                FilterChip(prefs.unwatchedOnly, { prefs.unwatchedOnly = !prefs.unwatchedOnly }, { Text("Unwatched only") })
                TextButton({ Select.start() }, enabled = items.isNotEmpty()) { Text("Select") }
                TextButton({
                    Local.deletePlaylist(p.id)
                    nav.stack.remove(s)
                    Snack.show("${p.name} deleted", "Undo") { Local.putPlaylist(p) }
                }) { Text("Delete") }
            }
        }
        renaming?.let { name ->
            item {
                Row(Modifier.padding(horizontal = Space.l), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(name, { renaming = it }, Modifier.weight(1f).typing(), singleLine = true, label = { Text("Name") })
                    TextButton({ Local.putPlaylist(p.copy(name = name.trim())); renaming = null }, enabled = name.isNotBlank()) { Text("Save") }
                }
            }
        }
        if (items.isEmpty()) item { EmptyState(R.drawable.ic_playlist_play, "No videos yet", "Tap ⋮ on a video, then Save to playlist.") }
        else if (shown.isEmpty()) item { EmptyState(R.drawable.ic_check_circle_fill, "All watched", "Turn off Unwatched only to see them.") }
        items(shown, key = { it.id }) { w ->
            val i = p.items.indexOf(w)
            val extra = listOfNotNull(
                ItemAction(R.drawable.ic_arrow_upward, "Move up") { Local.putPlaylist(p.copy(items = p.items.moved(i, i - 1))) }.takeIf { i > 0 },
                ItemAction(R.drawable.ic_arrow_downward, "Move down") { Local.putPlaylist(p.copy(items = p.items.moved(i, i + 1))) }.takeIf { i < p.items.lastIndex },
                ItemAction(R.drawable.ic_close, "Remove from ${p.name}") {
                    Local.putPlaylist(p.copy(items = p.items - w))
                    Snack.show("Removed from ${p.name}", "Undo") { Local.putPlaylist(p) }
                },
            )
            VideoRow(items[i], Modifier.padding(horizontal = Space.m), extra = extra, selectable = true) { play(items[i]) }
        }
    }
}

/** "2 h 5 min", "15 min". */
fun spent(ms: Long): String {
    val m = ms / 60_000
    return if (m >= 60) "${m / 60} h${if (m % 60 > 0) " ${m % 60} min" else ""}" else "$m min"
}

/** Days as bars, tallest = most; TalkBack reads the days and their times. */
@Composable
private fun DayBars(days: List<String>, totals: List<Long>, modifier: Modifier = Modifier, labels: Boolean = true) {
    val max = totals.maxOrNull()?.coerceAtLeast(1) ?: 1
    val names = days.map { java.time.LocalDate.parse(it).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) }
    Row(
        modifier.fillMaxWidth().height(if (labels) 96.dp else 72.dp).clearAndSetSemantics { contentDescription = names.zip(totals).joinToString(", ") { (d, ms) -> "$d ${spent(ms)}" } },
        horizontalArrangement = Arrangement.spacedBy(if (labels) Space.s else 2.dp), verticalAlignment = Alignment.Bottom,
    ) {
        totals.forEachIndexed { k, ms ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height((56f * ms / max).dp.coerceAtLeast(2.dp)).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.primary))
                if (labels) Text(names[k].take(2), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** This week's watch time against last week's, a bar a day and the channels watched most; a tap shows 30 days. */
@Composable
private fun RecapCard() {
    val now = System.currentTimeMillis()
    val week = lastDays(7, now)
    val (days, top) = recap(Local.time, week)
    val before = recap(Local.time, lastDays(14, now).take(7)).first.sum()
    val total = days.sum()
    if (total == 0L && before == 0L) return
    var month by remember { mutableStateOf(false) }
    Column(
        Modifier.padding(horizontal = Space.l, vertical = Space.s).fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = "Show the last 30 days") { month = true }.padding(Space.l),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Text("Watched this week: ${spent(total)}", style = MaterialTheme.typography.titleMedium)
        if (before > 0) Text(
            "${spent(kotlin.math.abs(total - before))} ${if (total >= before) "more" else "less"} than last week",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DayBars(week, days)
        top.forEach { (ch, ms) -> Text("$ch · ${spent(ms)}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    GlassSheet(month, { month = false }, title = "Watch time, 30 days") {
        val days30 = lastDays(30, now)
        val (totals, top30) = recap(Local.time, days30)
        Column(Modifier.padding(horizontal = Space.l, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text("${spent(totals.sum())} in all, ${spent(totals.sum() / 30)} a day", style = MaterialTheme.typography.titleMedium)
            DayBars(days30, totals, labels = false)
            if (top30.isNotEmpty()) Text("Watched most", style = MaterialTheme.typography.labelLarge)
            top30.forEach { (ch, ms) -> Text("$ch · ${spent(ms)}", style = MaterialTheme.typography.bodyMedium) }
            Text("Counted on this phone (and your other devices, once synced). Settings › History & privacy sets a limit, breaks and bedtime.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
