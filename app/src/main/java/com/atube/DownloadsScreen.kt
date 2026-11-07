package com.atube

import android.content.ActivityNotFoundException
import android.app.Activity
import android.app.RecoverableSecurityException
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager

/** Jobs whose Cancel can still be undone: hidden here, deleted when the Undo bar goes. */
private val cancelling = mutableStateListOf<String>()
/** Saved files whose Delete can still be undone: hidden here, deleted when the Undo bar goes. */
private val deleting = mutableStateListOf<Uri>()

/** A saved file's title: its name without the video id, the numbering and the extension. */
private fun titleOf(f: SavedFile) = copyTitle(f.name)

private fun isAudio(f: SavedFile) = f.mime?.startsWith("audio") == true
private fun isVideo(f: SavedFile) = f.mime?.startsWith("video") == true

private fun sizeText(bytes: Long) = if (bytes >= 1e9) "%.1f GB".format(bytes / 1e9) else "%.0f MB".format(bytes / 1e6)

/**
 * Downloads: how much Atube keeps and where new files go, the jobs still running (live progress from WorkManager),
 * then what's saved, by kind, with thumbnails (offline too). A saved YouTube video plays as itself (resume, details
 * when online); other files and clips play as files. ⋮, a long-press or Select act on them (Delete has Undo).
 */
@Composable
fun DownloadsScreen(padding: PaddingValues, onPlay: () -> Unit) {
    val ctx = LocalContext.current
    val wm = remember { WorkManager.getInstance(ctx) }
    val infos by wm.getWorkInfosByTagFlow(TAG_DL).collectAsState(emptyList())
    val byJob = infos.associateBy { w -> w.tags.firstOrNull { it.startsWith("job:") }?.removePrefix("job:") }
    var tick by remember { mutableStateOf(0) } // bumped by the buttons, which change folders without a WorkInfo change
    val jobs = remember(infos, tick) { listJobs(ctx) }.filter { it.id !in cancelling }
    var saved by remember { mutableStateOf<List<SavedFile>>(emptyList()) }
    LaunchedEffect(infos.map { it.state }, Saved.byId) { saved = savedFiles(ctx) }
    var kind by remember { mutableStateOf("All") }
    val picked = remember { mutableStateListOf<Uri>() }
    var selecting by remember { mutableStateOf(false) }
    BackHandler(selecting) { selecting = false; picked.clear() }
    val kinds = listOf(
        "All" to { _: SavedFile -> true },
        "Videos" to { f: SavedFile -> isVideo(f) && copyKind(f.name) != "clip" },
        "Music" to ::isAudio,
        "Clips" to { f: SavedFile -> copyKind(f.name) == "clip" },
        "Mix" to { f: SavedFile -> copyKind(f.name) == "mix" },
    )
    val all = saved.filter { it.uri !in deleting }
    val present = kinds.filter { (k, ok) -> k == "All" || all.any(ok) }
    val shown = all.filter((present.firstOrNull { it.first == kind } ?: present.first()).second)
    fun play(f: SavedFile, audio: Boolean) {
        val id = savedId(f.name)
        if (id != null && copyKind(f.name) != "clip") {
            val item = StreamInfoItem(YT.serviceId, "https://www.youtube.com/watch?v=$id", titleOf(f), StreamType.VIDEO_STREAM)
            Playback.open(item.url, item, audio = audio || isAudio(f))
        } else Playback.openFile(LocalFile(f.uri, f.name, isAudio(f)))
        onPlay()
    }
    val state = rememberLazyListState()
    BarsFollow(state) { state.animateScrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = padding) {
        item { PageIntro("READY WHEN YOU ARE", "Downloads", "Your videos and music, even without a connection.", Modifier.padding(horizontal = Space.l)) }
        item { StorageRow(all) }
        if (jobs.isNotEmpty()) item { SectionHeader("Downloading") }
        items(jobs, key = { it.id }) { job -> JobCard(job, byJob[job.id], Modifier.animateItem()) { tick++ } }
        item {
            if (selecting) Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ selecting = false; picked.clear() }) { Icon(painterResource(R.drawable.ic_close), "Stop selecting") }
                Text("${picked.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                val files = all.filter { it.uri in picked }
                TextButton({ shareFiles(ctx, files) }, enabled = files.isNotEmpty()) { Text("Share") }
                TextButton({ deleteFiles(ctx, files); selecting = false; picked.clear() }, enabled = files.isNotEmpty()) { Text("Delete") }
            } else SectionHeader("Saved", action = ("Select" to { selecting = true }).takeIf { shown.isNotEmpty() })
        }
        if (present.size > 1) item {
            LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                items(present.map { it.first }) { k -> FilterChip(k == kind, { kind = k }, { Text(k) }) }
            }
        }
        if (shown.isEmpty()) item { EmptyState(R.drawable.ic_download, "Nothing saved yet", "Tap ⋮ on any video and choose Download.") }
        items(shown, key = { it.uri.toString() }) { f ->
            SavedRow(f, if (selecting) f.uri in picked else null, Modifier.animateItem(), ::play) { if (f.uri in picked) picked.remove(f.uri) else picked += f.uri }
        }
    }
}

/** How much Atube's files take, the space left, and where new downloads go (also in Settings › Downloads). */
@Composable
private fun StorageRow(saved: List<SavedFile>) {
    val ctx = LocalContext.current
    val p = App.prefs
    val free = remember { runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(-1L) }
    val vols = remember { volumes(ctx) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Column(Modifier.weight(1f)) {
            Text("${sizeText(saved.sumOf { it.size })} saved", style = MaterialTheme.typography.titleSmall)
            if (free >= 0) Text("${sizeText(free)} free on the phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AssistChip({ Sheets.menu = saveToMenu(vols) }, { Text("Save to: " + placeLabel(p.dlPlace, p.dlVolume, vols)) }, leadingIcon = { Icon(painterResource(R.drawable.ic_folder_open), null, Modifier.size(18.dp)) })
    }
}

/** "Download/Atube", or "Movies & Music/Atube", and the SD card when it's one. */
fun placeLabel(place: String, volume: String, vols: List<Pair<String, String>>) =
    (if (place == "media") "Movies & Music" else "Download") + "/Atube" + (vols.firstOrNull { it.first == volume && volume.isNotEmpty() }?.let { " · ${it.second}" } ?: "")

/** Where new downloads go: Download/Atube or Movies/Atube + Music/Atube, on the phone or an SD card. */
fun saveToMenu(vols: List<Pair<String, String>>): Menu {
    val p = App.prefs
    fun mark(on: Boolean, label: String) = if (on) "✓ $label" else label
    return Menu("Save downloads to", "Files already saved stay where they are", null, round = false, groups = listOf(
        listOf(
            ItemAction(R.drawable.ic_download, mark(p.dlPlace != "media", "Download/Atube")) { p.dlPlace = "download" },
            ItemAction(R.drawable.ic_movie, mark(p.dlPlace == "media", "Movies/Atube and Music/Atube")) { p.dlPlace = "media" },
        ),
        if (vols.size < 2) emptyList() else vols.map { (v, label) ->
            ItemAction(R.drawable.ic_folder_open, mark(p.dlVolume == v || (p.dlVolume.isEmpty() && v == MediaStore.VOLUME_EXTERNAL_PRIMARY), label)) {
                p.dlVolume = if (v == MediaStore.VOLUME_EXTERNAL_PRIMARY) "" else v
            }
        },
    ))
}

/** A saved file: its thumbnail (from the phone, so offline too), title, size and date; a tap plays it, or picks it. */
@Composable
private fun SavedRow(f: SavedFile, picked: Boolean?, modifier: Modifier, play: (SavedFile, Boolean) -> Unit, toggle: () -> Unit) {
    val ctx = LocalContext.current
    val audio = isAudio(f)
    val thumb by produceState<ImageBitmap?>(null, f.uri) {
        value = runCatching { io { ctx.contentResolver.loadThumbnail(f.uri, android.util.Size(320, 180), null).asImageBitmap() } }.getOrNull()
    }
    val meta = listOfNotNull(
        sizeText(f.size),
        f.at.takeIf { it > 0 }?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString() },
        when (copyKind(f.name)) { "clip" -> "a part"; "cut" -> "without sponsors"; "mix" -> "Offline mix"; else -> null },
    ).joinToString(" · ")
    val menu = {
        Menu(titleOf(f), meta, null, round = false, groups = listOf(
            listOfNotNull(
                ItemAction(R.drawable.ic_play_arrow_fill, "Play") { play(f, false) },
                ItemAction(R.drawable.ic_headphones, "Play as audio") { play(f, true) }.takeIf { !audio },
            ),
            listOf(
                ItemAction(R.drawable.ic_folder_open, "Open with…") { open(ctx, f.uri, f.mime) },
                ItemAction(R.drawable.ic_share, "Share") { shareFiles(ctx, listOf(f)) },
            ),
            listOf(ItemAction(R.drawable.ic_delete, "Delete") { deleteFiles(ctx, listOf(f)) }),
        ))
    }
    Row(
        modifier.fillMaxWidth().itemGestures(menu) { if (picked != null) toggle() else play(f, false) }
            .then(if (picked != null) Modifier.semantics { stateDescription = if (picked) "Selected" else "Not selected" } else Modifier)
            .padding(horizontal = Space.l, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Box(Modifier.width(128.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: Icon(painterResource(if (audio) R.drawable.ic_music_note else R.drawable.ic_movie), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (picked != null) Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                    .background(if (picked) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = .4f)).border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (picked) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        }
        Column(Modifier.weight(1f)) {
            Text(titleOf(f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(meta, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (picked == null) MoreButton(menu)
    }
}

private fun shareFiles(ctx: Context, files: List<SavedFile>) {
    if (files.isEmpty()) return
    val i = if (files.size == 1) Intent(Intent.ACTION_SEND).setType(files[0].mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, files[0].uri)
    else Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { it.uri }))
    runCatching { ctx.startActivity(Intent.createChooser(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }.onFailure { Snack.show("No app can share these") }
}

/**
 * Delete with Undo: hidden at once, deleted when the Undo bar goes. A file Atube no longer owns (saved before a
 * reinstall) needs the phone's own confirmation (Android 11+), or its recoverable prompt on Android 10.
 */
private fun deleteFiles(ctx: Context, files: List<SavedFile>) {
    val uris = files.map { it.uri }
    deleting += uris
    Snack.show(if (files.size == 1) "Deleted" else "${files.size} deleted", "Undo", expire = {
        val left = files.filter { f -> runCatching { ctx.contentResolver.delete(f.uri, null, null) > 0 }.getOrDefault(false).not() }
        files.forEach { Watched.remove("file:${it.uri}") }
        if (left.isNotEmpty()) (ctx as? Activity)?.let { a ->
            runCatching {
                val sender = if (Build.VERSION.SDK_INT >= 30) MediaStore.createDeleteRequest(ctx.contentResolver, left.map { it.uri }).intentSender
                else try { ctx.contentResolver.delete(left[0].uri, null, null); null } catch (e: RecoverableSecurityException) { e.userAction.actionIntent.intentSender }
                sender?.let { a.startIntentSenderForResult(it, 0, null, 0, 0, 0) }
            }
        }
        deleting.removeAll(uris)
        App.scope.launch { Saved.refresh(ctx) }
    }) { deleting.removeAll(uris) }
}

@Composable
private fun JobCard(job: Job, w: WorkInfo?, modifier: Modifier, changed: () -> Unit) {
    val ctx = LocalContext.current
    val paused = remember(w?.state, job.id) { isPaused(ctx, job.id) }
    val error = remember(w?.state, job.id) { jobError(ctx, job.id) }
    val running = w?.state == WorkInfo.State.RUNNING
    Card(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(job.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            when {
                paused -> Text("Paused")
                running -> {
                    val p = w?.progress?.getFloat(K_P, -1f) ?: -1f
                    if (p >= 0) LinearProgressIndicator({ p / 100 }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(w?.progress?.getString(K_LINE)?.ifBlank { null } ?: "Starting…")
                }
                error != null -> Text(error, color = MaterialTheme.colorScheme.error)
                w?.state == WorkInfo.State.ENQUEUED || w?.state == WorkInfo.State.BLOCKED -> Text("Waiting for a network connection…")
                else -> Text("Waiting…")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    paused -> TextButton({ resumeDownload(ctx, job.id); changed() }) { Text("Resume") }
                    running -> TextButton({ pauseDownload(ctx, job.id); changed() }) { Text("Pause") }
                    error != null || w == null || w.state.isFinished -> TextButton({ resumeDownload(ctx, job.id); changed() }) { Text("Retry") }
                }
                TextButton({
                    // Undo instead of a confirmation: the job pauses (its .part files stay), and its folder goes only
                    // once the Undo bar does.
                    val resume = !paused && error == null
                    if (resume) pauseDownload(ctx, job.id) // a paused or failed job has already stopped
                    cancelling += job.id
                    changed()
                    Snack.show(
                        if (error != null) "Download removed" else "Download cancelled", "Undo",
                        expire = { cancelDownload(ctx, job.id, running = false); cancelling.remove(job.id) },
                    ) {
                        cancelling.remove(job.id)
                        if (resume) resumeDownload(ctx, job.id)
                        changed()
                    }
                }) { Text(if (error != null) "Remove" else "Cancel") }
            }
        }
    }
}

private fun open(ctx: Context, uri: Uri, mime: String?) = try {
    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
} catch (e: ActivityNotFoundException) {
    Snack.show("No app can open this file")
}
