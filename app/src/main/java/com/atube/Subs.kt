package com.atube

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.workDataOf
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.concurrent.TimeUnit

data class Sub(val id: String, val name: String, val avatar: String? = null) {
    val url get() = channelUrl(id)
}

private val UC_ID = Regex("""UC[\w-]{22}""")

fun channelUrl(id: String) = "https://www.youtube.com/channel/$id"

/** Google Takeout's subscriptions.csv: "Channel Id,Channel Url,Channel Title" rows under a header. Titles may be quoted. */
fun parseTakeoutCsv(text: String): List<Sub> = text.lineSequence().mapNotNull { line ->
    val cells = csvCells(line.trim().removePrefix("﻿"))
    val id = cells.firstOrNull()?.trim()?.takeIf { UC_ID.matches(it) } ?: return@mapNotNull null
    Sub(id, cells.getOrNull(2)?.trim().orEmpty().ifEmpty { id })
}.distinctBy { it.id }.toList()

private fun csvCells(line: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i]
        when {
            quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { cur.append('"'); i++ }
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> { out += cur.toString(); cur.clear() }
            else -> cur.append(c)
        }
        i++
    }
    return out + cur.toString()
}

/**
 * Subscriptions kept on the phone (subs.json) for use without an account, and the feed built from their RSS
 * (feed.bin, only a cache). Signed in, the account's own subscriptions are used instead (Session).
 */
class Subs(private val dir: File) {
    val list = mutableStateListOf<Sub>()
    /** When each channel was followed here (for sync: the newer change wins). */
    val addedAt = HashMap<String, Long>()
    var feed by mutableStateOf<List<StreamInfoItem>>(emptyList()); private set
    var refreshing by mutableStateOf(false); private set
    var progress by mutableStateOf(""); private set
    /** Why the last update failed for every channel (the feed kept its old videos); null after one that worked. */
    var error by mutableStateOf<String?>(null); private set
    private val subsFile = File(dir, "subs.json")
    private val feedFile = File(dir, "feed.bin")
    private var refreshedAt = 0L
    private var job: Job? = null

    init {
        runCatching {
            ObjectMapper().readTree(subsFile).forEach { n ->
                list += Sub(n.path("id").asText(), n.path("name").asText(), n.path("avatar").textValue())
                addedAt[n.path("id").asText()] = n.path("at").asLong()
            }
        }
        runCatching { // ponytail: Java serialization of the extractor's items; a changed class just drops the cache
            @Suppress("UNCHECKED_CAST")
            feed = ObjectInputStream(feedFile.inputStream()).use { it.readObject() as List<StreamInfoItem> }
            refreshedAt = feedFile.lastModified()
        }
    }

    fun isSubscribed(id: String?) = id != null && list.any { it.id == id }

    fun toggle(sub: Sub) {
        if (isSubscribed(sub.id)) {
            list.removeAll { it.id == sub.id }
            Local.bury("s:${sub.id}")
        } else {
            list += sub
            addedAt[sub.id] = System.currentTimeMillis()
            Local.unbury("s:${sub.id}")
        }
        save()
        refreshedAt = 0
    }

    /** Keeps a channel's avatar once a channel page has shown it, so the list can draw it. */
    fun rememberAvatar(id: String?, avatar: String?) {
        val i = list.indexOfFirst { it.id == id }
        if (i >= 0 && avatar != null && list[i].avatar != avatar) {
            list[i] = list[i].copy(avatar = avatar)
            save()
        }
    }

    /** Adds the channels not subscribed yet (a Takeout file, a backup); returns how many. */
    fun addAll(subs: List<Sub>): Int {
        val new = subs.distinctBy { it.id }.filter { !isSubscribed(it.id) }
        list += new
        new.forEach { addedAt[it.id] = System.currentTimeMillis(); Local.unbury("s:${it.id}") }
        save()
        refreshedAt = 0
        return new.size
    }

    fun import(csv: String): Int = addAll(parseTakeoutCsv(csv))

    /** The feed after a refresh (when due, or always with `force`) has finished. Cars ask once and don't come back. */
    suspend fun freshFeed(force: Boolean = false): List<StreamInfoItem> {
        refresh(force)
        job?.join()
        return feed
    }

    /** Sync's merged channels in place of these. */
    fun replaceAll(subs: List<Sub>, at: Map<String, Long>) {
        list.clear()
        list += subs.sortedBy { it.name.lowercase() }
        addedAt.clear()
        addedAt.putAll(at)
        save()
        refreshedAt = 0
    }

    private fun save() {
        val m = ObjectMapper()
        val arr = m.createArrayNode()
        list.forEach { arr.addObject().put("id", it.id).put("name", it.name).put("avatar", it.avatar).put("at", addedAt[it.id] ?: 0L) }
        writeAtomically(subsFile, m.writeValueAsString(arr))
        Sync.changed()
    }

    /**
     * Rebuilds the feed from every channel's RSS (its 15 newest videos; the Videos tab while RSS is down), 8 channels at a time.
     * With a Subscriptions filter that needs durations or live marks, each channel's Videos tab is read instead.
     * ponytail: a first refresh of ~300 channels takes 20–30 s.
     */
    fun refresh(force: Boolean) {
        if (refreshing || list.isEmpty() || !Connectivity.online || (!force && System.currentTimeMillis() - refreshedAt < 30 * 60_000)) return
        refreshing = true
        val detailed = App.prefs.feedFilter.needsDetails
        job = App.scope.launch {
            val subs = list.toList()
            var done = 0
            val gate = Semaphore(8)
            val results = subs.map { s ->
                async {
                    gate.withPermit {
                        s.id to runCatching { if (detailed) io { videosTab(s.url) } else feed(s.url) }.also { progress = "${++done}/${subs.size}" }
                    }
                }
            }.awaitAll()
            val next = refreshed(feed, results.map { (id, r) -> id to r.getOrNull() })
            if (next == null) {
                // Every channel failed (offline): the feed and its cache stay as they were
                error = results.firstNotNullOfOrNull { it.second.exceptionOrNull() }?.let(::message) ?: "Couldn't update"
            } else {
                feed = next
                error = null
                refreshedAt = System.currentTimeMillis()
                io { runCatching { ObjectOutputStream(feedFile.outputStream()).use { it.writeObject(ArrayList(feed)) } } }
            }
            refreshing = false
            progress = ""
        }
    }
}

/**
 * The feed after an update: each channel's new videos, or its old ones when its update failed (a dead feed, a lost
 * connection). Null when every channel failed, so the old feed and its cache stay.
 */
fun refreshed(old: List<StreamInfoItem>, results: List<Pair<String, List<StreamInfoItem>?>>): List<StreamInfoItem>? {
    if (results.isNotEmpty() && results.all { it.second == null }) return null
    return results.flatMap { (id, items) -> items ?: old.filter { channelOf(it) == id } }.sortedByDescending { it.uploadDate?.instant }
}

// ---- new-video notifications ----------------------------------------------------------------

const val CHANNEL_NEW = "new_videos"
private const val WORK_NEW = "new-videos"

/** Turns the check on or off to match the settings (alerts, or auto-downloads); scheduled work stays as it is. */
fun scheduleNewVideos(ctx: Context) {
    val wm = WorkManager.getInstance(ctx)
    if (!App.prefs.notifyNew && Local.autoDl.isEmpty()) {
        wm.cancelUniqueWork(WORK_NEW)
        return
    }
    val req = PeriodicWorkRequestBuilder<NewVideosWorker>(1, TimeUnit.HOURS)
        .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED, requiresBatteryNotLow = true))
        .build()
    wm.enqueueUniquePeriodicWork(WORK_NEW, ExistingPeriodicWorkPolicy.UPDATE, req)
}

/**
 * What auto-downloads takes from a check: new videos (none on the first check) of the chosen channels, without live
 * streams, premieres and Shorts; at most 10 at a time.
 */
fun autoPicks(items: List<StreamInfoItem>, channels: Set<String>, seen: List<String>, now: Long): List<StreamInfoItem> {
    if (seen.isEmpty() || channels.isEmpty()) return emptyList()
    val s = seen.toHashSet()
    return items.filter { i ->
        val id = videoId(i.url)
        id != null && id !in s && channelOf(i) in channels && !isLive(i) && !isUpcoming(i, now) && !isShort(i)
    }.take(10)
}

/**
 * Which of the inbox's `ids` (newest first) to announce: those not in `seen`, at most 5; none while `seen` has none
 * of them (the first check, or more new ones than a page holds).
 */
fun newNotes(ids: List<String>, seen: List<String>): List<String> {
    val s = seen.toHashSet()
    return if (ids.none { it in s }) emptyList() else ids.filter { it !in s }.take(5)
}

/** Which of `ids` (newest first) to announce: those not seen before, none on the first run, at most 5. */
fun newIds(ids: List<String>, seen: List<String>): List<String> {
    if (seen.isEmpty()) return emptyList()
    val s = seen.toHashSet()
    return ids.filter { it !in s }.take(5)
}

/**
 * Every hour while new-video alerts or auto-downloads are on: reads the Subscriptions feed (the account's, or the
 * one built from the channels on this phone), notifies about each video that wasn't in it last time, and downloads
 * the new ones of the auto-download channels. The feed rules apply. Signed in, the alerts are YouTube's own
 * notifications instead (uploads by its bells, replies, mentions), as in YouTube's app.
 */
class NewVideosWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val notify = App.prefs.notifyNew
        if (!notify && Local.autoDl.isEmpty()) return Result.success()
        val items = try {
            if (Session.signedIn) Session.subscriptionsFeed().first().first.filterIsInstance<StreamInfoItem>()
            else App.subs.freshFeed(force = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.retry()
        }
        val now = System.currentTimeMillis()
        val shown = Local.filter(items).associateBy { videoId(it.url) }
        val ids = shown.keys.filterNotNull()
        // each channel's bell: all, live streams and premieres only, or none
        val allowed = ids.filter { id -> shown[id]?.let { bellAllows(Local.bells[channelOf(it)], kindOf(it, now)) } == true }
        val new = if (notify && !Session.signedIn) newIds(allowed, Local.notified) else emptyList()
        val notes = if (notify && Session.signedIn) runCatching { Session.notifications().first().first }.getOrDefault(emptyList()) else emptyList()
        val newNotes = newNotes(notes.map { it.id }, Local.notified).mapNotNull { id -> notes.find { it.id == id } }
        // a premiere among them also tells when it starts
        new.forEach { id -> shown[id]?.takeIf { isUpcoming(it, now) && id !in Local.reminders }?.let { useReminder(applicationContext, it, true) } }
        val picks = autoPicks(shown.values.toList(), Local.autoDl.mapTo(HashSet()) { it.id }, Local.notified, System.currentTimeMillis())
        Local.notified.apply { val all = (notes.map { it.id } + ids + this).distinct().take(1000); clear(); addAll(all) }
        picks.forEach { enqueueDownload(applicationContext, listOf(it.url), it.name, autoArgs(App.prefs.autoDlPreset), auto = true) }
        Local.saveNow()
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        new.forEach { id ->
            val i = shown[id] ?: return@forEach
            val open = Intent(Intent.ACTION_VIEW, i.url.toUri(), applicationContext, Main::class.java)
            val n = Notification.Builder(applicationContext, CHANNEL_NEW)
                .setSmallIcon(R.drawable.ic_subscriptions)
                .setContentTitle(i.uploaderName)
                .setContentText(i.name)
                .setContentIntent(PendingIntent.getActivity(applicationContext, id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .setGroup(CHANNEL_NEW)
                .build()
            nm.notify(id.hashCode(), n)
        }
        newNotes.forEach { note ->
            val open = note.url?.let { Intent(Intent.ACTION_VIEW, it.toUri(), applicationContext, Main::class.java) } ?: Intent(applicationContext, Main::class.java)
            val n = Notification.Builder(applicationContext, CHANNEL_NEW)
                .setSmallIcon(R.drawable.ic_subscriptions)
                .setContentTitle("YouTube")
                .setContentText(note.text)
                .setStyle(Notification.BigTextStyle().bigText(note.text))
                .setContentIntent(PendingIntent.getActivity(applicationContext, note.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .setGroup(CHANNEL_NEW)
                .build()
            nm.notify(note.id.hashCode(), n)
        }
        return Result.success()
    }
}

/**
 * A reminder for a premiere or a scheduled stream: posted by ReminderWorker when it starts (Local.reminders keeps
 * which ones, for the menus). False when YouTube didn't say when it starts.
 */
fun useReminder(ctx: Context, i: StreamInfoItem, on: Boolean): Boolean {
    val id = videoId(i.url) ?: return false
    val wm = WorkManager.getInstance(ctx)
    if (!on) {
        wm.cancelUniqueWork("remind-$id")
        Local.reminders.remove(id)
        Local.save()
        return true
    }
    val now = System.currentTimeMillis()
    val at = startOf(i, now) ?: return false
    val delay = reminderDelay(at, now) ?: return false
    wm.enqueueUniqueWork(
        "remind-$id", ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("url" to i.url, "title" to i.name, "channel" to i.uploaderName)).build(),
    )
    Local.reminders[id] = at
    Local.save()
    return true
}

/** A premiere or scheduled stream starting (useReminder): one notification that opens it. ponytail: Doze can make WorkManager minutes late. */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val url = inputData.getString("url") ?: return Result.success()
        val id = videoId(url) ?: return Result.success()
        Local.reminders.remove(id)
        Local.saveNow()
        val open = Intent(Intent.ACTION_VIEW, url.toUri(), applicationContext, Main::class.java)
        val n = Notification.Builder(applicationContext, CHANNEL_NEW)
            .setSmallIcon(R.drawable.ic_notifications_active)
            .setContentTitle(inputData.getString("channel") ?: tr("Starting now"))
            .setContentText(tr("Starting now: ${inputData.getString("title").orEmpty()}"))
            .setContentIntent(PendingIntent.getActivity(applicationContext, id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build()
        applicationContext.getSystemService(NotificationManager::class.java).notify("remind-$id".hashCode(), n)
        return Result.success()
    }
}
