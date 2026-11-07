package com.atube

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fasterxml.jackson.databind.ObjectMapper
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.UUID
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.TimeUnit

// ---- presets (pure, unit-tested) ------------------------------------------------------------

data class Preset(val label: String, val args: List<String>, val audio: Boolean = false, val note: String? = null)

/** Highest resolution first. At equal resolution prefer H.264 and mp4/m4a, so gallery apps can play the file. */
// ponytail: no --embed-thumbnail on video: ffmpeg adds the picture as a track of its own (attached_pic), and ExoPlayer
// then buffers such a file forever (measured 2026-10-26, Media3 1.11.1). Audio keeps its cover (a tag, not a track).
private val SORT = listOf("-S", "res,vcodec:h264,ext:mp4:m4a", "--merge-output-format", "mp4")

private fun quality(h: Int, fps: Int) = qualityLabel(h, fps)

val AUDIO_PRESETS = listOf(
    Preset("MP3", listOf("-f", "ba", "-x", "--audio-format", "mp3", "--audio-quality", "0", "--embed-thumbnail"), true, "Best variable bitrate, about 245 kbps"),
    Preset("MP3 320 kbps", listOf("-f", "ba", "-x", "--audio-format", "mp3", "--audio-quality", "320K", "--embed-thumbnail"), true, "Constant bitrate, for older players"),
    Preset("M4A", listOf("-f", "ba[ext=m4a]/ba", "-x", "--audio-format", "m4a", "--embed-thumbnail"), true, "Original AAC, not re-encoded"),
    Preset("Opus", listOf("-f", "ba[acodec=opus]/ba", "-x", "--audio-format", "opus", "--embed-thumbnail"), true, "Original and best quality, not re-encoded"),
)

/**
 * Download choices for a video whose (height, fps) pairs are known, highest first: Best (no cap), each lower
 * height, then audio. Heights come from every stream, not only what this phone decodes: files get copied elsewhere.
 */
fun presets(sizes: List<Pair<Int, Int>>): List<Preset> {
    val best = Preset(sizes.firstOrNull()?.let { (h, f) -> "Best ${quality(h, f)}" } ?: "Best", listOf("-f", "bv*+ba/b") + SORT)
    val lower = sizes.drop(1).map { (h, f) -> Preset(quality(h, f), listOf("-f", "bv*[height<=$h]+ba/b[height<=$h]") + SORT) }
    return listOf(best) + lower + AUDIO_PRESETS
}

/** Choices for several videos at once (Select), whose sizes aren't known: the best, at most 1080p, 720p or 480p, then audio. */
fun bulkPresets(): List<Preset> =
    listOf(Preset("Best", autoArgs("best"))) + listOf(1080, 720, 480).map { Preset("Up to ${it}p", autoArgs("$it")) } + AUDIO_PRESETS

fun presets(info: StreamInfo): List<Preset> = presets(
    info.videoOnlyStreams.filter { it.height > 0 }.groupBy { it.height }.map { (h, s) -> h to s.maxOf { it.fps } }.sortedByDescending { it.first }
)

private val URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

/** First link in shared text such as "Look at this https://youtu.be/… (via app)". */
fun extractUrl(text: String?): String? = text?.let { URL_RE.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';') }

/** The line worth showing from yt-dlp's stderr. */
fun errorLine(stderr: String?): String {
    val lines = stderr.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
    return lines.lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim() ?: lines.lastOrNull() ?: "Unknown error"
}

// ---- engine -----------------------------------------------------------------------------------

/**
 * yt-dlp, only for downloads, so it starts on first use. The first run extracts Python (a few seconds);
 * yt-dlp breaks as YouTube changes, so it refreshes itself at most once a day.
 */
object Engine {
    var status by mutableStateOf(""); private set

    val ready: Deferred<Unit> by lazy {
        App.scope.async(Dispatchers.IO) {
            status = "Preparing engine…"
            YoutubeDL.getInstance().init(App.instance)
            FFmpeg.getInstance().init(App.instance)
            val sp = App.instance.getSharedPreferences("engine", Context.MODE_PRIVATE)
            if (System.currentTimeMillis() - sp.getLong("updated", 0) > 86_400_000) {
                update()
                sp.edit().putLong("updated", System.currentTimeMillis()).apply()
            }
            status = version()
        }
    }

    private fun update() {
        status = "Updating yt-dlp…"
        try {
            YoutubeDL.getInstance().updateYoutubeDL(App.instance, YoutubeDL.UpdateChannel.STABLE)
        } catch (e: Exception) {
            Log.w("Atube", "yt-dlp update failed", e) // offline or rate-limited: keep the bundled one
        }
    }

    // The library only records a version after an update, so the bundled one is asked directly.
    private fun version() = "yt-dlp " + (YoutubeDL.getInstance().version(App.instance) ?: runCatching {
        YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList<String>()).addOption("--version")).out.trim()
    }.getOrNull() ?: "?")

    /** Settings › Update engine. ponytail: not blocked while a download runs; add a guard if that ever breaks a job. */
    fun updateNow() = App.scope.launch(Dispatchers.IO) {
        ready.await()
        update()
        status = version()
    }
}

// ---- jobs: one folder each, the folder is the record ------------------------------------------

const val TAG_DL = "download"
const val K_JOB = "job"
const val K_P = "p"
const val K_LINE = "line"
private const val PAUSED = "paused"
private const val CANCELLED = "cancelled"
private const val ERROR = "error"
private const val ACTION_PAUSE = "com.atube.PAUSE"
private const val ACTION_CANCEL = "com.atube.CANCEL"

/** `auto`: started by auto-downloads, so it waits for Wi-Fi (and charging, when asked). */
/** `mix`: the offline mix's nightly job (its files say "mix" and go once watched). */
data class Job(
    val id: String, val urls: List<String>, val title: String, val args: List<String>, val at: Long, val auto: Boolean = false, val lyrics: String? = null,
    val wifi: Boolean = false, val mix: Boolean = false,
)

/** Auto-downloads' choice (Settings › Downloads): up to 720p or 1080p, or the original audio (M4A). */
fun autoArgs(preset: String): List<String> = when (preset) {
    "audio" -> AUDIO_PRESETS.first { it.label == "M4A" }.args
    else -> preset.toIntOrNull()?.let { h -> listOf("-f", "bv*[height<=$h]+ba/b[height<=$h]") + SORT } ?: listOf("-f", "bv*+ba/b") + SORT
}

/** Captions in the file (Settings › Downloads): the phone's language and English, made by people or automatic; no live chat. */
fun subArgs(lang: String): List<String> = listOf("--embed-subs", "--write-subs", "--write-auto-subs", "--sub-langs", "$lang.*,en.*,-live_chat")

/**
 * Only the part from `a` to `b` ms: yt-dlp downloads that section, without the whole video's chapters (wrong times in a
 * part, and a data track of their own). ponytail: cuts land on keyframes, up to ~2 s early; --force-keyframes-at-cuts
 * would re-encode on the phone.
 */
fun clipArgs(a: Long, b: Long): List<String> = listOf("--no-embed-chapters", "--download-sections", "*%.3f-%.3f".format(Locale.US, a / 1000.0, b / 1000.0))

/**
 * A preset's arguments for only the part from `a` to `b` ms. WebM audio seeks only to its cues (10 s of Opus came out
 * as 20 s, of M4A as 10.01 s; measured 2026-11-07), so a part's sound comes from the M4A. ponytail: a video with no M4A
 * falls back to the WebM and its part can run long.
 */
fun partArgs(preset: Preset, a: Long, b: Long): List<String> =
    (if (preset.audio) preset.args.map { if (it == "ba") "ba[ext=m4a]/ba" else it } else preset.args) + clipArgs(a, b)

/** Download choices for a part: Opus is only offered untouched, and its WebM can't be cut exactly (see `partArgs`). */
fun partPresets(all: List<Preset>): List<Preset> = all.filter { it.label != "Opus" }

/** The part to keep, inside the video and at least a second long. `total` is at least a second too. */
fun cutRange(a: Long, b: Long, total: Long): LongRange {
    val start = a.coerceIn(0, total - 1000)
    return start..b.coerceIn(start + 1000, total)
}

/** Captions go in whole videos only: in a part they keep the whole video's times, so they'd show at the wrong moments (measured 2026-11-07). */
fun wantsSubs(args: List<String>) = "-x" !in args && "--download-sections" !in args

/** Cut sponsor segments out of downloads: yt-dlp removes the SponsorBlock categories that playback skips (its ffmpeg). */
fun sponsorArgs(on: Boolean, categories: Set<String>): List<String> =
    if (on && categories.isNotEmpty()) listOf("--sponsorblock-remove", categories.sorted().joinToString(",")) else emptyList()

private val mapper = ObjectMapper()

fun jobDir(ctx: Context, id: String) = File(ctx.filesDir, "dl/$id")
fun writeJob(dir: File, job: Job) {
    val n = mapper.createObjectNode().put("id", job.id).put("title", job.title).put("at", job.at).put("auto", job.auto).put("wifi", job.wifi).put("mix", job.mix)
    job.lyrics?.let { n.put("lyrics", it) }
    n.putArray("urls").apply { job.urls.forEach { add(it) } }
    n.putArray("args").apply { job.args.forEach { add(it) } }
    File(dir, "job.json").writeText(mapper.writeValueAsString(n))
}

fun readJob(dir: File): Job? = runCatching {
    val n = mapper.readTree(File(dir, "job.json"))
    Job(
        n.path("id").asText(), n.path("urls").map { it.asText() }, n.path("title").asText(), n.path("args").map { it.asText() }, n.path("at").asLong(),
        n.path("auto").asBoolean(false), n.path("lyrics").textValue(), n.path("wifi").asBoolean(false), n.path("mix").asBoolean(false),
    )
}.getOrNull()
fun isPaused(ctx: Context, id: String) = File(jobDir(ctx, id), PAUSED).exists()
fun jobError(ctx: Context, id: String): String? = File(jobDir(ctx, id), ERROR).takeIf { it.exists() }?.readText()

/** Every job not finished yet (queued, running, paused or failed), newest first. */
fun listJobs(ctx: Context): List<Job> =
    File(ctx.filesDir, "dl").listFiles().orEmpty().mapNotNull(::readJob).sortedByDescending { it.at }

/**
 * The sponsor cut goes into the job's own arguments, so Resume and Retry keep it. `lyrics` (LRC) are saved beside
 * the audio file with the same name, where music players look for them.
 */
fun enqueueDownload(ctx: Context, urls: List<String>, title: String, args: List<String>, auto: Boolean = false, lyrics: String? = null, cut: Boolean = true, mix: Boolean = false) {
    val p = App.prefs
    val extra = sponsorArgs(p.dlCutSponsors && cut, sbSkipped()) + if (p.dlSubs && wantsSubs(args)) subArgs(Locale.getDefault().language) else emptyList()
    val job = Job(UUID.randomUUID().toString(), urls, title, args + extra, System.currentTimeMillis(), auto, lyrics, wifi = p.dlWifiOnly, mix = mix)
    writeJob(jobDir(ctx, job.id).apply { mkdirs() }, job)
    enqueue(ctx, job)
}

/** The job id is also the unique work name, so a resumed job replaces its cancelled run instead of piling up. */
private fun enqueue(ctx: Context, job: Job) {
    val req = OneTimeWorkRequestBuilder<DownloadWorker>()
        .setInputData(workDataOf(K_JOB to job.id))
        .setConstraints(
            if (job.auto) Constraints(requiredNetworkType = NetworkType.UNMETERED, requiresCharging = App.prefs.autoDlCharging)
            else if (job.wifi) Constraints(requiredNetworkType = NetworkType.UNMETERED) // a phone's hotspot counts as metered
            else Constraints(requiredNetworkType = NetworkType.CONNECTED),
        )
        .addTag(TAG_DL).addTag("job:${job.id}")
        .build()
    WorkManager.getInstance(ctx).enqueueUniqueWork(job.id, ExistingWorkPolicy.REPLACE, req)
}

/** Stops yt-dlp but keeps its .part files, so Resume continues where it stopped. */
fun pauseDownload(ctx: Context, id: String) {
    File(jobDir(ctx, id), PAUSED).createNewFile()
    WorkManager.getInstance(ctx).cancelUniqueWork(id)
}

/** Resume after a pause, or Retry after a failure: the same job again, and yt-dlp continues its .part files. */
fun resumeDownload(ctx: Context, id: String) {
    val dir = jobDir(ctx, id)
    File(dir, PAUSED).delete()
    File(dir, ERROR).delete()
    readJob(dir)?.let { enqueue(ctx, it) }
}

/**
 * A running job deletes its own folder when it stops (the marker tells it this was the user, not the system);
 * any other job's folder goes at once.
 */
fun cancelDownload(ctx: Context, id: String, running: Boolean) {
    val dir = jobDir(ctx, id)
    File(dir, PAUSED).delete()
    if (running) File(dir, CANCELLED).createNewFile()
    WorkManager.getInstance(ctx).cancelUniqueWork(id)
    if (!running) dir.deleteRecursively()
}

/** Pause and Cancel on the download notification. */
class DownloadActions : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(K_JOB) ?: return
        when (intent.action) {
            ACTION_PAUSE -> pauseDownload(ctx, id)
            ACTION_CANCEL -> cancelDownload(ctx, id, running = true)
        }
    }
}

/**
 * One yt-dlp process per job, even for a playlist (`-i` keeps going past failed items), and at most two jobs at
 * once. yt-dlp writes into the job's folder; finished files are copied into Download/Atube, then the folder goes.
 * ponytail: the dataSync foreground service is capped at 6 h a day on Android 15+; move to user-initiated
 * data-transfer jobs if that is ever hit.
 */
class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    /**
     * Android 12+ lets work started in the background (auto-downloads) show no foreground service; it runs as plain
     * work then, which the system stops after about 10 minutes and WorkManager runs again, continuing the .part files.
     */
    private suspend fun foregroundIfAllowed(job: Job, line: String) {
        try {
            setForeground(foreground(job, -1f, line))
        } catch (e: IllegalStateException) {
            Log.i("Atube", "dl $jobId: no foreground service from the background (${e.javaClass.simpleName})")
        }
    }

    private val jobId = inputData.getString(K_JOB).orEmpty()
    private val notifId = jobId.hashCode()
    private var lastUi = 0L
    private var lastP = -1f

    companion object {
        private val slots = Semaphore(2)
    }

    override suspend fun doWork(): Result {
        val dir = jobDir(applicationContext, jobId)
        val job = readJob(dir) ?: return Result.failure()
        val finished = Collections.synchronizedList(mutableListOf<String>())
        val saved = Collections.synchronizedList(mutableListOf<Pair<File, Uri>>())
        /** Into Download/Atube at once, and the job's copy goes, so a long playlist never needs twice the space. */
        fun keep(f: File) {
            saved += f to save(f)
            f.delete()
        }
        var error: String? = null
        var keep = true // the folder stays for Resume/Retry unless the job finished or was cancelled
        try {
            foregroundIfAllowed(job, "Queued")
            setProgress(workDataOf(K_P to -1f, K_LINE to "Queued"))
            slots.withPermit {
                foregroundIfAllowed(job, "Starting…")
                setProgress(workDataOf(K_P to -1f, K_LINE to "Starting…"))
                Engine.ready.await()
                val req = YoutubeDLRequest(job.urls).addCommands(job.args).addCommands(
                    listOf(
                        "-i", "--no-mtime", "--embed-metadata", "--newline", "--progress",
                        "--cache-dir", File(applicationContext.cacheDir, "yt-dlp").path,
                        "-o", "${dir.path}/${outName(job.args, job.mix)}",
                        "--download-archive", File(dir, "archive.txt").path, // Resume skips what this job saved already
                        "--print", "after_move:filepath", // final paths, so leftovers of failed items are never saved
                    )
                )
                // execute() blocks, so it runs apart; a cancel (Pause, Cancel) kills the process to end it. Its outcome is
                // wrapped, so the exception the killed process causes can't replace the cancel (and look like a failure).
                val outcome = coroutineScope {
                    val run = async(Dispatchers.IO) {
                        runCatching {
                            YoutubeDL.getInstance().execute(req, jobId) { p, eta, line ->
                                if (!line.startsWith(dir.path)) report(job, p, eta, finished.size)
                                else {
                                    finished += line.trim()
                                    File(line.trim()).takeIf { it.isFile }?.let { f -> runCatching { keep(f) }.onFailure { Log.w("Atube", "dl $jobId: saving later", it) } }
                                }
                            }
                        }
                    }
                    try {
                        run.await()
                    } catch (e: CancellationException) {
                        YoutubeDL.getInstance().destroyProcessById(jobId) // kills ffmpeg children too
                        throw e
                    }
                }
                outcome.onFailure { e ->
                    if (e !is YoutubeDLException) throw e
                    error = errorLine(e.message) // with -i, one failed item still leaves the others finished
                }
            }
            finished.distinct().map(::File).filter { it.isFile }.forEach(::keep) // any that couldn't be saved at once
            // ponytail: lyrics as a sidecar .lrc rather than a tag (no escaping of LRC's colons through yt-dlp)
            job.lyrics?.let { lrc ->
                saved.firstOrNull { (f, _) -> f.extension.lowercase() in setOf("mp3", "m4a", "opus", "ogg", "flac") }?.let { (_, audio) ->
                    runCatching {
                        // named like the audio as saved: a song saved before comes back as "… (1).m4a". The extension's own
                        // type (Android knows .lrc), or MediaStore numbers the copy "….lrc (1)" and players miss it.
                        val base = shownName(audio)!!.substringBeforeLast('.')
                        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension("lrc") ?: "application/octet-stream"
                        saveMedia(applicationContext, MediaStore.Downloads.EXTERNAL_CONTENT_URI, "$base.lrc", mime, "Download/Atube") { it.write(lrc.toByteArray()) }
                    }.onFailure { Log.w("Atube", "lyrics file failed", it) }
                }
            }
            if (saved.isNotEmpty()) Saved.refresh(applicationContext)
            notifyDone(job, saved.size, error, saved.firstOrNull())
            if (saved.isEmpty()) {
                File(dir, ERROR).writeText(error ?: "Nothing was downloaded")
                return Result.failure()
            }
            keep = false
            return Result.success()
        } catch (e: CancellationException) {
            // Only the user's Cancel drops the folder. Pause keeps it, and so does a stop by the system (lost network,
            // quota), after which WorkManager runs the job again and yt-dlp continues its .part files.
            when {
                File(dir, CANCELLED).exists() -> keep = false
                File(dir, PAUSED).exists() -> Log.i("Atube", "dl $jobId: paused at ${lastP.toInt()}%") // e2e dlpause compares this with the next run's start
                else -> Log.i("Atube", "dl $jobId: stopped by the system (reason $stopReason), will continue")
            }
            throw e
        } finally {
            if (!keep) dir.deleteRecursively()
        }
    }

    private fun report(job: Job, p: Float, eta: Long, done: Int) {
        if (p >= 0 && lastP < 0) Log.i("Atube", "dl $jobId: starts at ${p.toInt()}%") // yt-dlp is quiet under --print, so it doesn't say "Resuming"
        if (p >= 0) lastP = p
        val now = System.currentTimeMillis()
        if (now - lastUi < 1000) return
        lastUi = now
        val total = job.urls.size
        val line = buildString {
            if (total > 1) append("${minOf(done + 1, total)}/$total · ")
            if (p >= 0) append("${p.toInt()}%")
            if (eta > 0) append(" · ${clock(eta)} left")
            if (p < 0 && "--download-sections" in job.args) append("Cutting…") // ffmpeg fetches a part and reports no percent
        }
        setProgressAsync(workDataOf(K_P to p, K_LINE to line))
        setForegroundAsync(foreground(job, p, line))
    }

    private fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"

    private fun shownName(uri: Uri): String? =
        applicationContext.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** Into shared storage where Settings say (a removed SD card: the phone); a half-written entry is deleted, never left behind. */
    private fun save(f: File): Uri {
        val mime = mime(f)
        fun to(volume: String) = saveTarget(mime, volume, App.prefs.dlPlace).let { (c, dir) -> saveMedia(applicationContext, c, f.name, mime, dir) { out -> f.inputStream().use { it.copyTo(out) } } }
        val vol = App.prefs.dlVolume.ifEmpty { MediaStore.VOLUME_EXTERNAL_PRIMARY }
        return runCatching { to(vol) }.getOrElse { if (vol == MediaStore.VOLUME_EXTERNAL_PRIMARY) throw it else to(MediaStore.VOLUME_EXTERNAL_PRIMARY) }
    }

    private fun action(action: String, label: String, code: Int): Notification.Action {
        val i = Intent(applicationContext, DownloadActions::class.java).setAction(action).putExtra(K_JOB, jobId)
        val pi = PendingIntent.getBroadcast(applicationContext, notifId + code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null, label, pi).build()
    }

    private fun foreground(job: Job, p: Float, text: String): ForegroundInfo {
        val n = Notification.Builder(applicationContext, App.CHANNEL)
            .setSmallIcon(R.drawable.ic_download_stat)
            .setContentTitle(job.title)
            .setContentText(tr(text))
            .setProgress(100, p.toInt().coerceAtLeast(0), p < 0)
            .setOngoing(true)
            .addAction(action(ACTION_PAUSE, "Pause", 1))
            .addAction(action(ACTION_CANCEL, "Cancel", 2))
            .build()
        return ForegroundInfo(notifId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun notifyDone(job: Job, saved: Int, error: String?, first: Pair<File, Uri>?) {
        val total = job.urls.size
        val text = when {
            saved == 0 -> error ?: "Failed"
            total > 1 -> "Saved $saved of $total to Download/Atube"
            else -> "Saved to Download/Atube"
        }
        val tap = first?.let { (f, uri) ->
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            PendingIntent.getActivity(applicationContext, notifId, view, PendingIntent.FLAG_IMMUTABLE)
        }
        val n = Notification.Builder(applicationContext, App.CHANNEL)
            .setSmallIcon(R.drawable.ic_download_stat).setContentTitle(job.title).setContentText(tr(text))
            .setContentIntent(tap).setAutoCancel(true).build()
        // A different id from the foreground one, which WorkManager removes when the job ends.
        applicationContext.getSystemService(NotificationManager::class.java).notify(notifId + 3, n)
    }
}

// ---- saved files ------------------------------------------------------------------------------

data class SavedFile(val uri: Uri, val name: String, val mime: String?, val size: Long, val at: Long = 0)

/** The storage volumes MediaStore saves to, the phone's own first: (MediaStore name, label). */
fun volumes(ctx: Context): List<Pair<String, String>> =
    MediaStore.getExternalVolumeNames(ctx).sortedBy { it != MediaStore.VOLUME_EXTERNAL_PRIMARY }.map { it to if (it == MediaStore.VOLUME_EXTERNAL_PRIMARY) "Phone" else "SD card" }

/** Where a new file goes (Settings › Downloads): Download/Atube, or Movies/Atube and Music/Atube by kind, on `volume`. */
fun saveTarget(mime: String, volume: String, place: String): Pair<Uri, String> = when {
    place == "media" && mime.startsWith("audio") -> MediaStore.Audio.Media.getContentUri(volume) to "Music/Atube"
    place == "media" && mime.startsWith("video") -> MediaStore.Video.Media.getContentUri(volume) to "Movies/Atube"
    else -> MediaStore.Downloads.getContentUri(volume) to "Download/Atube"
}

/** A saved copy of a YouTube video, for offline-first playback: sound or video; the whole video, a "cut" (sponsors removed) or a "clip". */
data class Copy(val id: String, val uri: String, val name: String, val audio: Boolean, val kind: String)

/** A saved file's title: its name without the video id, the numbering and the extension. */
fun copyTitle(name: String): String = name.substringBeforeLast('.').replace(Regex("""\s*\[[A-Za-z0-9_-]{11}].*$"""), "").ifBlank { name }

/** The YouTube id in a saved file's name: "Title [dQw4w9WgXcQ].m4a", "… [id] (1).mp4" (saved twice), "… [id] clip.mp4". */
fun savedId(name: String): String? = Regex("""\[([A-Za-z0-9_-]{11})]""").findAll(name).lastOrNull()?.groupValues?.get(1)

/** "clip", "cut", "mix" or "full": what `outName` put after the id. */
fun copyKind(name: String): String = Regex("""] (clip|cut|mix)(?: \(\d+\))?\.\w+$""").find(name)?.groupValues?.get(1) ?: "full"

/** yt-dlp's file name: the title and the id, then "clip" for a part (--download-sections), "cut" without the sponsors, or "mix" (the offline mix). */
fun outName(args: List<String>, mix: Boolean = false): String =
    "%(title).150B [%(id)s]" + when {
        "--download-sections" in args -> " clip"
        "--sponsorblock-remove" in args -> " cut"
        mix -> " mix"
        else -> ""
    } + ".%(ext)s"

/** ponytail: the offline mix keeps at most 2 GB; a setting if anyone asks. */
const val MIX_CAP = 2L shl 30

/**
 * Tonight's offline mix: up to `n` videos from `candidates` not watched, not saved already, not live, upcoming or Shorts,
 * and not over an hour (ponytail: compilations and streams' recordings would fill the 2 GB alone).
 */
fun pickMix(candidates: List<StreamInfoItem>, watched: (String) -> Float, saved: Set<String>, n: Int, now: Long): List<StreamInfoItem> =
    candidates.filter { i ->
        val id = videoId(i.url)
        id != null && watched(id) < WATCHED && id !in saved && !isLive(i) && !isUpcoming(i, now) && !isShort(i) && i.duration <= 3600
    }.distinctBy { videoId(it.url) }.take(n)

/** The offline mix's files to delete: watched ones a day after they came, then the oldest while the mix is over `cap`. Other files never. */
fun mixCleanup(files: List<SavedFile>, watched: (String) -> Float, now: Long, cap: Long): List<SavedFile> =
    mixCleanup(files, { it.name }, { it.size }, { it.at }, watched, now, cap)

/** The same for any kind of file entry (tests can't make a Uri). */
fun <F> mixCleanup(files: List<F>, name: (F) -> String, size: (F) -> Long, at: (F) -> Long, watched: (String) -> Float, now: Long, cap: Long): List<F> {
    val mix = files.filter { copyKind(name(it)) == "mix" }
    val done = mix.filter { f -> savedId(name(f))?.let { watched(it) >= WATCHED } == true && now - at(f) > 24 * 3_600_000L }
    val rest = mix - done.toSet()
    var total = rest.sumOf(size)
    val old = rest.sortedBy(at).takeWhile { f -> (total > cap).also { if (it) total -= size(f) } }
    return done + old
}

/**
 * The offline mix (Settings › Downloads): each night on Wi-Fi, a few videos you'd likely watch (For you, else your
 * channels' newest), and last night's watched ones gone. Its job waits for Wi-Fi (and the charger, with that switch).
 */
class OfflineMixWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val p = App.prefs
        if (!p.offlineMix) return Result.success()
        val ctx = applicationContext
        val now = System.currentTimeMillis()
        mixCleanup(savedFiles(ctx), Watched::fraction, now, MIX_CAP).forEach { f -> runCatching { ctx.contentResolver.delete(f.uri, null, null) } }
        Saved.refresh(ctx)
        if (listJobs(ctx).any { it.mix }) return Result.success() // last night's is still on its way
        val candidates = try {
            // what you'd likely watch (made from anything watched), else your channels' newest
            (if (Watched.history().isNotEmpty()) { ForYou.refresh(force = true); ForYou.list } else emptyList())
                .ifEmpty { Local.feed(App.subs.freshFeed(force = true)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.retry()
        }
        val picks = pickMix(candidates, Watched::fraction, Saved.byId.keys, p.mixCount, now)
        Log.i("Atube", "offline mix: ${picks.size} video(s)")
        if (picks.isNotEmpty()) enqueueDownload(ctx, picks.map { it.url }, "Offline mix", autoArgs(p.mixQuality.toString()), auto = true, cut = false, mix = true)
        return Result.success()
    }
}

/** The mix's nightly run (about 3 AM), or none when it's off. */
fun scheduleOfflineMix(ctx: Context) {
    val wm = WorkManager.getInstance(ctx)
    if (!App.prefs.offlineMix) return run { wm.cancelUniqueWork("offline-mix") }
    val night = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 3); set(java.util.Calendar.MINUTE, 0)
        if (timeInMillis < System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis - System.currentTimeMillis()
    val req = PeriodicWorkRequestBuilder<OfflineMixWorker>(1, TimeUnit.DAYS)
        .setInitialDelay(night, TimeUnit.MILLISECONDS)
        .setConstraints(Constraints(requiredNetworkType = NetworkType.UNMETERED, requiresBatteryNotLow = true))
        .build()
    wm.enqueueUniquePeriodicWork("offline-mix", ExistingPeriodicWorkPolicy.KEEP, req)
}

/** "Build now": tonight's run at once (its download still waits for Wi-Fi). */
fun buildMixNow(ctx: Context) =
    WorkManager.getInstance(ctx).enqueueUniqueWork("offline-mix-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<OfflineMixWorker>().build())

/** Which saved copy plays: a whole video whenever there is one (unless sound only was asked), audio offline or when asked; never a clip. */
fun pickCopy(copies: List<Copy>?, audio: Boolean, online: Boolean): Copy? {
    val c = copies.orEmpty().filter { it.kind != "clip" }
    return if (audio) c.firstOrNull { it.audio } ?: c.firstOrNull() else c.firstOrNull { !it.audio } ?: c.firstOrNull { !online }
}

/** Saved copies by YouTube id, from MediaStore: read at start, after each download and after a delete. */
object Saved {
    var byId by mutableStateOf<Map<String, List<Copy>>>(emptyMap()); private set

    suspend fun refresh(ctx: Context) {
        byId = savedFiles(ctx).mapNotNull { f ->
            val media = f.mime?.let { it.startsWith("audio") || it.startsWith("video") } == true
            savedId(f.name)?.takeIf { media }?.let { Copy(it, f.uri.toString(), f.name, f.mime?.startsWith("audio") == true, copyKind(f.name)) }
        }.groupBy { it.id }
    }
}

/** What Atube saved (Download/Atube, Movies/Atube, Music/Atube, on any volume), newest first. MediaStore is the record: no database. */
suspend fun savedFiles(ctx: Context): List<SavedFile> = io {
    val m = MediaStore.MediaColumns.RELATIVE_PATH
    val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.VOLUME_NAME, MediaStore.MediaColumns.DATE_ADDED)
    ctx.contentResolver.query(
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), cols, "$m LIKE ? OR $m LIKE ? OR $m LIKE ?", arrayOf("Download/Atube%", "Movies/Atube%", "Music/Atube%"),
        "${MediaStore.MediaColumns.DATE_ADDED} DESC",
    )?.use { c ->
        buildList {
            while (c.moveToNext()) add(SavedFile(MediaStore.Files.getContentUri(c.getString(4), c.getLong(0)), c.getString(1), c.getString(2), c.getLong(3), c.getLong(5) * 1000))
        }
    }.orEmpty()
}

/**
 * A new file in the phone's shared storage (MediaStore `collection`, under `dir`), where Files and the gallery see it.
 * It stays hidden (pending) until `write` is done; a failure leaves nothing behind.
 */
fun saveMedia(ctx: Context, collection: Uri, name: String, mime: String, dir: String, write: (java.io.OutputStream) -> Unit): Uri {
    val r = ctx.contentResolver
    val uri = r.insert(collection, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }) ?: error("MediaStore insert failed")
    try {
        r.openOutputStream(uri)!!.use(write)
        r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        r.delete(uri, null, null)
        throw e
    }
    return uri
}
