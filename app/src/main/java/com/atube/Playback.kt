@file:OptIn(UnstableApi::class)

package com.atube

import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.DefaultRenderersFactory
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.accessibility.CaptioningManager
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Request
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import java.io.IOException
import java.util.Locale
import org.schabi.newpipe.extractor.stream.AudioTrackType
import kotlin.math.roundToInt
import java.io.File
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow

/** Whether a change of screens (Android Auto, car screen, phone screen) needs a reload; see Playback.refit. */
fun needsReload(soundOnly: Boolean, drop: Boolean, loadedSoundOnly: Boolean, audioMode: Boolean) =
    if (soundOnly) drop && !loadedSoundOnly && !audioMode else loadedSoundOnly

fun message(e: Throwable): String = when (e) {
    is AgeRestrictedContentException -> "Age-restricted video: YouTube only plays it to signed-in accounts."
    is ReCaptchaException -> "YouTube is rate-limiting this network. Try again later."
    is ContentNotAvailableException -> e.message ?: "This video isn't available."
    is IOException -> "Network error: ${e.message}"
    else -> e.message ?: e.javaClass.simpleName
}

/** What stats for nerds shows, fed by the player's analytics events. */
class Stats : AnalyticsListener {
    var video by mutableStateOf<Format?>(null)
    var audio by mutableStateOf<Format?>(null)
    var decoder by mutableStateOf("")
    var dropped by mutableIntStateOf(0)
    var bandwidth by mutableLongStateOf(0L)

    fun reset() { video = null; audio = null; decoder = ""; dropped = 0 }

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) { video = format }
    override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) { audio = format }
    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) { decoder = decoderName }
    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) { dropped += droppedFrames }
    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) { bandwidth = bitrateEstimate }
}

/** A file from Download/Atube, played in Atube's own player. */
data class LocalFile(val uri: Uri, val name: String, val audio: Boolean) {
    /** Its key for watch progress. */
    val key get() = "file:$uri"
}

/** When the sleep timer pauses: at a time, at the end of this video, or at the end of this chapter. */
sealed interface Sleep {
    data class At(val ms: Long) : Sleep
    data object EndOfVideo : Sleep
    data object EndOfChapter : Sleep
}

/** The sound fades out over a sleep timer's last 30 s (squared, so the fade sounds even). */
fun fadeVolume(leftMs: Long): Float = (leftMs / 30_000f).coerceIn(0f, 1f).let { it * it }

/**
 * The one player, shared by the player screen, the mini player, PiP, the media notification and cars.
 * Mutators are named useX, not setX: a Compose-state property with `private set` already owns the JVM name setX.
 */
object Playback {
    lateinit var player: ExoPlayer
        private set
    private lateinit var app: Context
    private lateinit var dsf: OkHttpDataSource.Factory
    private lateinit var hwMimes: Set<String>
    private lateinit var anyMimes: Set<String>
    private val subtitleParsers = DefaultSubtitleParserFactory()

    var current by mutableStateOf<StreamInfo?>(null); private set
    /** The list item that was tapped, shown while its StreamInfo loads. */
    var preview by mutableStateOf<StreamInfoItem?>(null); private set
    /** A saved file playing instead of a YouTube video. */
    var local by mutableStateOf<LocalFile?>(null); private set
    /** The player's controls on screen (PlayerScreen; the TV remote's keys ask, Main). */
    var controlsShown by mutableStateOf(true)
    /** Bumped to open the player's settings from a key (a TV remote's Menu). */
    var menuAsked by mutableIntStateOf(0)
    /** Playing through the backup player (Backup.kt): yt-dlp found the streams. */
    var backup by mutableStateOf(false); private set
    /** A downloaded copy playing in place of the stream (Saved, pickCopy): offline too, and quality can't change. */
    var copy by mutableStateOf<Copy?>(null); private set
    var chapters by mutableStateOf<List<Chapter>>(emptyList()); private set
    /** True when `chapters` came from Gemini Nano (Ai.chapters), not from the video. */
    var aiChapters by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var buffering by mutableStateOf(false); private set
    var speed by mutableFloatStateOf(1f); private set
    /** True while a long-press holds 2× speed. */
    var boosted by mutableStateOf(false); private set
    /** The YouTube client the stream URLs were issued to (their `c=` parameter), for stats for nerds. */
    var client by mutableStateOf(""); private set
    /** The last URL passed to open(), for Retry. */
    var lastUrl: String? = null; private set
    var videoSize by mutableStateOf(VideoSize.UNKNOWN); private set
    /** The height asked for in the quality picker; 0 follows the quality settings (Auto = up to 1080p). */
    var height by mutableIntStateOf(0); private set
    var playingHeight by mutableIntStateOf(0); private set
    var playingFps by mutableIntStateOf(0); private set
    /** The audio track playing (its name; null for a video with one track). */
    var playingAudio by mutableStateOf<String?>(null); private set
    /** True when the mobile-data quality applies to what plays now. */
    var dataSaver by mutableStateOf(false); private set
    var audioTrack by mutableStateOf<String?>(null); private set
    /** subtitleKey() of the shown subtitles; null = off. */
    var subtitle by mutableStateOf<String?>(null); private set
    var segments by mutableStateOf<List<Segment>>(emptyList()); private set
    /** The part set to Show that's playing now, for the player's Skip button. */
    var showing by mutableStateOf<Segment?>(null); private set
    /** SponsorBlock's highlight (the moment to jump to), when the video has one and it shows. */
    val highlight: Long? get() = segments.firstOrNull { actionFor(it, sbChoice(it.category)) == "highlight" }?.start

    /** Skip the shown part playing now (the player's Skip button). */
    fun skipShowing() {
        val s = showing ?: return
        player.seekTo(s.end)
        showing = null
        skipped = s to System.currentTimeMillis()
    }
    /** YouTube's "most replayed" graph for the open video, when it has one. */
    var heat by mutableStateOf<Heatmap?>(null); private set
    /** The part being looped (A-B; `a..a` while only its start is set). */
    var part by mutableStateOf<LongRange?>(null); private set
    /** The segment skipped last and when, for the "Skipped" pill. */
    var skipped by mutableStateOf<Pair<Segment, Long>?>(null); private set
    /** Subtitle lines on screen now; the Compose video surface doesn't draw cues itself. */
    var cues by mutableStateOf(""); private set
    private var subtitleBytes: ByteArray? = null
    var showStats by mutableStateOf(false)
    val stats = Stats()

    /** Videos to play next, in order: Play next, Add to queue, the rest of a playlist. */
    val queue = mutableStateListOf<StreamInfoItem>()
    /** Videos played before this one, newest last, for Previous. ponytail: the last 50. */
    private val history = ArrayDeque<StreamInfoItem>()
    /** What plays when the countdown at the end of a video runs out (at `upNextAt`). */
    var upNext by mutableStateOf<StreamInfoItem?>(null); private set
    var upNextAt by mutableLongStateOf(0L); private set
    /**
     * Repeat (`Player.REPEAT_MODE_*`): this video (ExoPlayer loops it; it ends with the video), or the queue, where each
     * video goes to the end of the queue when it ends or is skipped, until the player closes.
     */
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    /** The queue plays in a random order; `unshuffled` keeps the one it had. */
    var shuffle by mutableStateOf(false); private set
    private var unshuffled: List<StreamInfoItem> = emptyList()
    /** Sound only, chosen by the user (Play as audio, or remembered for a channel). */
    var audioMode by mutableStateOf(false); private set
    var skipSilence by mutableStateOf(false); private set
    var sleep by mutableStateOf<Sleep?>(null); private set
    /** The speed for channels without a remembered one: the last speed picked on such a channel (kept in Settings). */
    private var defaultSpeed: Float
        get() = App.prefs.speedPct / 100f
        set(v) { App.prefs.speedPct = (v * 100).roundToInt() }
    /** Whether the video being opened starts by itself (false: brought back after a restart; a tap on it turns this on). */
    private var autoPlay = true
    /** Frame by frame (the player's settings): the seek buttons step one frame, and Save frame shows. */
    var frames by mutableStateOf(false)
    /** Up next videos the user doesn't want next (✕ on "Plays next"), until the player closes. */
    val notNext = mutableStateListOf<String>()
    /** The video to bring back after a restart (queue.json), paused in the mini player (Main); taken by `unpark`. */
    var parked: Watch? = null; private set
    private lateinit var heldFile: File
    /** Segments the user went back into with Undo; they play this time. */
    private val unskipped = HashSet<Segment>()
    private var job: Job? = null
    private var countdown: Job? = null
    private var token = Any()
    private var retriedAt = 0L
    private var nextWarmed = false
    private var shake: SensorEventListener? = null

    /** Whether anything is open in the player. */
    val active get() = current != null || preview != null || local != null || copy != null || backup || loading || error != null

    fun decodes(mime: String) = mime in anyMimes

    /**
     * True while an Android Automotive car isn't parked (CarState). Video apps must not play then,
     * so playback pauses, and any attempt to play (screen, car media app, media keys) is undone in onPlayWhenReadyChanged.
     */
    var driving by mutableStateOf(false); private set

    fun onDriving(moving: Boolean) {
        if (moving != driving) Log.i("Atube", "driving=$moving")
        driving = moving
        if (moving && player.playWhenReady) {
            player.pause()
            Snack.show("Video paused: the car is moving")
        }
    }

    private var autoConnected by mutableStateOf(false)
    /** True while Android Auto (phone projection) is connected (PlayerService). State, so the car's buttons follow it. */
    var androidAuto: Boolean
        get() = autoConnected
        set(v) { autoConnected = v; refit(drop = true); Sound.apply() }

    /** True while the video shows on the car's screen (CarScreenActivity; Android Auto allows that only while parked). */
    var carScreen = false
        set(v) {
            field = v
            if (!v) surfaceEpoch++
            refit(drop = true)
        }

    /** True while Atube is on the phone's own screen (Main started): a passenger can watch there while Android Auto plays. */
    var phoneScreen = false
        set(v) { field = v; refit(drop = false) } // locking the phone keeps this video's picture, so the sound never breaks

    /** Android Auto with no screen showing Atube: sound only, so no video is downloaded. */
    private val audioOnly get() = androidAuto && !carScreen && !phoneScreen

    /** True when what plays has no picture because of `audioOnly` (not the user's Play as audio). */
    private var loadedSoundOnly = false

    /** Reloads at the same spot to add the picture when a screen shows Atube, or (`drop`) to leave it out when none does. */
    private fun refit(drop: Boolean) {
        val info = current ?: return
        if (needsReload(audioOnly, drop, loadedSoundOnly, audioMode)) load(info, player.currentPosition)
    }

    /** Counts the times the car's screen let go of the video, so the phone's video view takes it back (PlayerScreen). */
    var surfaceEpoch by mutableIntStateOf(0); private set

    fun init(ctx: Context) {
        app = ctx
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        anyMimes = codecs.flatMap { c -> c.supportedTypes.map { it.lowercase() } }.toSet()
        hwMimes = codecs.filter { it.isHardwareAccelerated }.flatMap { c -> c.supportedTypes.map { it.lowercase() } }.toSet()
        dsf = OkHttpDataSource.Factory(http)
        // The emulator's own H.264 decoder (c2.goldfish) shows nothing after a seek inside a downloaded MP4 (measured
        // 2026-10-26: the software decoder plays it): there, the software decoders go first. Phones keep theirs.
        val emulator = Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"
        val renderers = DefaultRenderersFactory(ctx).setMediaCodecSelector { mime, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).let { all -> if (emulator) all.sortedBy { it.name.startsWith("c2.goldfish") } else all }
        }
        player = ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsf))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // A cover picture inside a video file (yt-dlp's --embed-thumbnail, an attached_pic stream) is an image track to
        // ExoPlayer, and waiting for it left playback buffering for good: the picture is never shown anyway
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setTrackTypeDisabled(C.TRACK_TYPE_IMAGE, true).build()
        player.addAnalyticsListener(stats)
        // Equalizer, boost and stable volume sit on the player's audio session, which ExoPlayer creates a moment later
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioSessionIdChanged(t: AnalyticsListener.EventTime, id: Int) = Sound.attach(id)
        })
        Sound.attach(player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing && !player.playWhenReady) { saveProgress(); Watched.save() } // paused, not rebuffering
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) onEnded()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (playWhenReady && driving) player.playWhenReady = false }
            override fun onCues(cueGroup: CueGroup) { cues = cueGroup.cues.mapNotNull { it.text?.toString()?.trim() }.joinToString("\n") }
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onPlayerError(e: PlaybackException) {
                // Stream URLs expire after a few hours: fetch fresh ones once a minute at most, then report.
                val forbidden = (e.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode == 403
                when {
                    // the downloaded copy is gone or broken (deleted in another app): stream it
                    copy != null && Connectivity.online -> lastUrl?.let { u -> App.scope.launch { Saved.refresh(app) }; open(u, preview, copies = false) }
                    forbidden && System.currentTimeMillis() - retriedAt > 60_000 -> { retriedAt = System.currentTimeMillis(); reload() }
                    // fresh URLs were refused too: yt-dlp's clients may still get in
                    forbidden && !backup && App.prefs.backupPlayer && copy == null -> lastUrl?.let { tryBackup(it, preview) }
                    else -> error = e.cause?.message ?: e.errorCodeName
                }
            }
        })
        App.scope.launch { tick() }
        heldFile = File(ctx.filesDir, "queue.json")
        runCatching { heldOf(heldFile.readText()) }.getOrNull()?.let { h ->
            parked = h.now
            queue.addAll(h.queue.map { it.item() })
            useRepeat(h.repeat)
            shuffle = h.shuffle
        }
        // Kept a second after any change, whatever made it (menus, the queue's buttons, the car); nothing in incognito
        App.scope.launch {
            snapshotFlow { held() }.drop(1).collectLatest { h ->
                delay(1000)
                if (!Incognito.on) io { runCatching { writeAtomically(heldFile, heldJson(h)) } }
            }
        }
    }

    private fun held() = Held(playing()?.let { watchOf(it, 0, 0) }, queue.mapNotNull { watchOf(it, 0, 0) }, repeat, shuffle)

    /** The parked video, once (Main shows it paused); `drop` forgets it and its queue (a restore that crashed). */
    fun unpark(drop: Boolean = false): Watch? {
        val w = parked
        parked = null
        if (drop) {
            queue.clear()
            runCatching { heldFile.delete() }
        }
        return w
    }

    /**
     * Opens a video by URL; the same video again just keeps playing (or jumps to the link's time). It starts where
     * it was left (or at the link's t=), with the channel's remembered speed, captions, sound-only and silence skipping.
     * The video it replaces goes to the history, unless Previous is going [back].
     */
    /** `copies`: a downloaded copy may play (offline-first); false streams it (Stream instead, a copy that failed). */
    fun open(url: String, item: StreamInfoItem? = null, audio: Boolean? = null, back: Boolean = false, play: Boolean = true, copies: Boolean = true) {
        val id = videoId(url)
        val at = startSeconds(url)?.times(1000)
        if (copies && id != null && error == null && local == null && id == (current?.id ?: preview?.let { videoId(it.url) })) {
            at?.let { player.seekTo(it) }
            if (audio != null && audio != audioMode) useAudioMode(audio)
            if (play) { autoPlay = true; player.playWhenReady = true } // e.g. the paused video brought back after a restart
            return
        }
        autoPlay = play
        if (!back) playing()?.let {
            history.addLast(it)
            if (history.size > 50) history.removeFirst()
        }
        saveProgress()
        job?.cancel()
        cancelUpNext()
        player.stop()
        player.clearMediaItems()
        current = null; preview = item; local = null; error = null; loading = true; chapters = emptyList(); aiChapters = false
        height = 0; audioTrack = null; subtitle = null; subtitleBytes = null; segments = emptyList(); skipped = null; unskipped.clear()
        heat = null; part = null; frames = false; LiveChat.token = null; showing = null; backup = false
        if (repeat == Player.REPEAT_MODE_ONE) useRepeat(Player.REPEAT_MODE_OFF) // "this video" was for that one
        nextWarmed = false
        stats.reset()
        lastUrl = url
        // A downloaded copy plays at once, offline too; with a network the video's details still load (not its streams)
        copy = id?.takeIf { copies }?.let { pickCopy(Saved.byId[it], audio == true, Connectivity.online) }
        copy?.let { c ->
            // opened from a link (no list item): the player shows the file's title until the details load
            if (preview == null) preview = StreamInfoItem(YT.serviceId, url, copyTitle(c.name), StreamType.VIDEO_STREAM)
            val meta = MediaMetadata.Builder().setTitle(preview?.name).setArtist(preview?.uploaderName).build()
            val mi = MediaItem.Builder().setUri(c.uri).setMediaId(c.id).setMediaMetadata(meta).build()
            player.setMediaSource(ProgressiveMediaSource.Factory(DefaultDataSource.Factory(app)).createMediaSource(mi), at ?: resumeAt(Watched[c.id]))
            player.prepare()
            player.playWhenReady = play
            loading = false
            Log.i("Atube", "playing the downloaded copy ${c.name}") // e2e offline checks this
            if (!Connectivity.online) return
        }
        val t = Any().also { token = it }
        job = App.scope.launch {
            try {
                if (BuildConfig.DEBUG && App.prefs.forceBackup && copy == null) throw IOException("Forced to the backup player (debug)")
                val info = Prefetch.take(url)
                current = info
                ForYou.learn(info)
                chapters = chapters(info)
                val memo = channelId(info.uploaderUrl)?.let { Local.memo[it] }.orEmpty()
                speed = memo["speed"]?.toFloatOrNull() ?: defaultSpeed
                if (!boosted) player.setPlaybackSpeed(speed)
                audioMode = audio ?: (memo["audio"] == "true")
                skipSilence = memo["silence"] == "true"
                player.skipSilenceEnabled = skipSilence
                val resume = resumeAt(Watched[info.id])
                load(info, at ?: resume)
                if (copy == null) player.playWhenReady = autoPlay // a copy already plays: a pause made meanwhile stays
                if (at == null && resume > 0) Snack.show("Resumed at ${clock(resume / 1000)}", "Start over") { player.seekTo(0) }
                if (Translate.lang != null) Translate.onVideo(info)
                else (memo["captions"] ?: systemCaptions())?.let { lang -> captionsIn(info, lang)?.let(::useSubtitle) }
                if (!Incognito.on) Shortcuts.continueWith(app, info)
                if (App.prefs.sponsorBlock && copy?.kind != "cut") segments = runCatching { sponsorSegments(info.id, SB_CATEGORIES.keys.filter { sbChoice(it) != "off" }.toSet()) }
                    .onFailure { Log.w("Atube", "SponsorBlock failed", it) }.getOrDefault(emptyList())
                // Viewers' chapters, when the video has none of its own
                if (chapters.isEmpty()) segments.filter { actionFor(it, sbChoice(it.category)) == "chapter" }.sortedBy { it.start }
                    .takeIf { it.isNotEmpty() }?.let { chs -> chapters = chs.map { Chapter(it.title ?: "Chapter", it.start, null) } }
                runCatching { watchNext(info.id) }.onSuccess { n -> heat = n.heat; LiveChat.token = n.chat }
                    .onFailure { Log.w("Atube", "watch page failed", it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Atube", "open $url failed", e)
                when {
                    copy != null -> Unit // a downloaded copy plays on without the details
                    App.prefs.backupPlayer && Connectivity.online && backupWorth(message(e)) -> { if (token === t) tryBackup(url, item) }
                    else -> error = message(e)
                }
            } finally {
                if (token === t) loading = false
            }
        }
    }

    /** A saved file, in the same player; it resumes where it was left too. */
    fun openFile(f: LocalFile) {
        saveProgress()
        job?.cancel()
        cancelUpNext()
        player.stop()
        player.clearMediaItems()
        current = null; preview = null; local = f; copy = null; error = null; loading = false; chapters = emptyList()
        height = 0; audioTrack = null; subtitle = null; subtitleBytes = null; segments = emptyList(); skipped = null
        heat = null; part = null
        if (repeat == Player.REPEAT_MODE_ONE) useRepeat(Player.REPEAT_MODE_OFF)
        stats.reset()
        val item = MediaItem.Builder().setUri(f.uri).setMediaId(f.key).setMediaMetadata(MediaMetadata.Builder().setTitle(f.name).build()).build()
        player.setMediaSource(ProgressiveMediaSource.Factory(DefaultDataSource.Factory(app)).createMediaSource(item), resumeAt(Watched[f.key]))
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * The backup player (Backup.kt): yt-dlp finds the streams NewPipe couldn't get. Its first run can take 5–20 s
     * (its JavaScript runtime); later ones use its cache. The same quality choice as downloads.
     */
    fun tryBackup(url: String, item: StreamInfoItem? = preview) {
        val id = videoId(url) ?: return
        val pos = if (backup || current != null) player.currentPosition else null
        job?.cancel()
        error = null
        loading = true
        backup = true
        preview = item ?: preview
        Snack.show("Trying the backup player…")
        val t = Any().also { token = it }
        job = App.scope.launch {
            try {
                Engine.ready.await()
                val h = height.takeIf { it > 0 } ?: if (metered()) (App.prefs.qualityMobile.takeIf { it > 0 } ?: 480) else (App.prefs.quality.takeIf { it > 0 } ?: 1080)
                val info = io {
                    YoutubeDL.getInstance().getInfo(
                        YoutubeDLRequest(url).addCommands(autoArgs("$h")).addOption("--cache-dir", File(app.cacheDir, "yt-dlp").path),
                    )
                }
                val streams = pickBackup(info.requestedFormats.orEmpty().map { Fmt(it.url, it.manifestUrl, it.httpHeaders) }, Fmt(info.url, info.manifestUrl, info.httpHeaders))
                if (streams.isEmpty()) throw IOException("The backup player found no streams either")
                // opened from a link (no list item): yt-dlp's title and channel for the player
                if (preview == null) preview = StreamInfoItem(YT.serviceId, url, info.title ?: "Video", StreamType.VIDEO_STREAM).apply { uploaderName = info.uploader }
                val meta = MediaMetadata.Builder().setTitle(info.title ?: preview?.name).setArtist(preview?.uploaderName).build()
                player.setMediaSource(backupSource(streams, meta, id), pos ?: (startSeconds(url)?.times(1000) ?: resumeAt(Watched[id])))
                player.prepare()
                player.playWhenReady = autoPlay
                Log.i("Atube", "backup player: ${streams.size} stream(s)") // e2e backup checks this
                if (App.prefs.sponsorBlock) segments = runCatching { sponsorSegments(id, SB_CATEGORIES.keys.filter { sbChoice(it) != "off" }.toSet()) }.getOrDefault(emptyList())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Atube", "backup player failed", e)
                error = message(e)
            } finally {
                if (token === t) loading = false
            }
        }
    }

    /** The downloaded copy plays; stream the video instead (another quality, audio track or captions). */
    fun streamInstead() { lastUrl?.let { open(it, preview, copies = false) } }

    /** Fresh stream URLs for the current video at the same position. */
    fun reload() {
        if (backup) return lastUrl?.let { tryBackup(it) } ?: Unit
        val info = current ?: return
        val pos = player.currentPosition
        job?.cancel()
        job = App.scope.launch {
            try {
                current = stream(info.url).also { load(it, pos) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = message(e)
            }
        }
    }

    /** Closes the player; the queue, the history and the timer go too, until Undo brings them back. */
    fun stop() {
        val item = playing()
        val file = local
        val q = queue.toList()
        val h = history.toList()
        val r = repeat
        val sh = shuffle
        val sl = sleep
        saveProgress()
        Watched.save()
        job?.cancel()
        cancelUpNext()
        player.stop()
        player.clearMediaItems()
        current = null; preview = null; local = null; loading = false; error = null; segments = emptyList(); skipped = null; chapters = emptyList()
        heat = null; part = null; frames = false; LiveChat.token = null; showing = null
        queue.clear()
        history.clear()
        notNext.clear()
        useRepeat(Player.REPEAT_MODE_OFF)
        shuffle = false
        useSleep(null)
        if (item != null || file != null) Snack.show("Player closed", "Undo") {
            if (file != null) openFile(file) else item?.let { open(it.url, it) }
            queue.addAll(q)
            history.addAll(h)
            useRepeat(r)
            shuffle = sh
            useSleep(sl)
        }
    }

    // ---- queue and autoplay ----

    /** First in the queue; with nothing open, it plays now. */
    fun playNext(i: StreamInfoItem) {
        if (!active) return open(i.url, i)
        queue.removeAll { it.url == i.url }
        queue.add(0, i)
    }

    fun addToQueue(i: StreamInfoItem) {
        if (!active) return open(i.url, i)
        if (queue.none { it.url == i.url }) queue.add(i)
    }

    /** A playlist plays through: the videos after the tapped one become the queue. */
    fun queueAfter(list: List<StreamInfoItem>, tapped: StreamInfoItem) {
        val rest = list.dropWhile { it.url != tapped.url }.drop(1)
        unshuffled = rest
        queue.clear()
        queue.addAll(if (shuffle) rest.shuffled() else rest)
    }

    /** The first Up next video not watched yet and not hidden by the feed rules. */
    fun nextRelated(): StreamInfoItem? =
        Local.feed(current?.relatedItems.orEmpty().filterIsInstance<StreamInfoItem>()).firstOrNull { Watched.fraction(videoId(it.url)) < WATCHED && it.url !in notNext }

    /** Next: the queue's first video, else the first Up next one (notification, headset, car, keyboard). */
    fun next(): Boolean {
        cancelUpNext()
        if (repeat == Player.REPEAT_MODE_ALL && queue.isNotEmpty()) cycle()
        val n = queue.removeFirstOrNull() ?: nextRelated() ?: return false
        open(n.url, n)
        return true
    }

    /**
     * Previous, like music players: 3 s or more in, this video from the start; else the video played before it,
     * and this one waits first in the queue, so Next comes back to it. True when it went to the video before.
     */
    fun previous(): Boolean {
        val p = history.lastOrNull()
        if (p == null || player.currentPosition >= 3000) {
            player.seekTo(0)
            return false
        }
        history.removeLast()
        playing()?.let(::playNext)
        open(p.url, p, back = true)
        return true
    }

    /** The open video as a list item (null for a saved file or an empty player). */
    fun playing(): StreamInfoItem? = preview ?: current?.let { i ->
        StreamInfoItem(i.serviceId, i.url, i.name, i.streamType).also {
            it.uploaderName = i.uploaderName
            it.thumbnails = i.thumbnails
            it.duration = i.duration
        }
    }

    /**
     * At the end: a 5-second countdown to the queue's next video (or a recommended one, if autoplay is on). With
     * Android Auto connected the next one always comes, at once: the car shows no countdown, and music shouldn't stop.
     */
    private fun onEnded() {
        if (current == null && local == null) return
        saveProgress()
        Watched.save()
        if (sleep == Sleep.EndOfVideo || sleep == Sleep.EndOfChapter) return useSleep(null)
        loopBack(part, Long.MAX_VALUE)?.let { player.seekTo(it); return } // a looped part that ends with the video
        if (repeat == Player.REPEAT_MODE_ALL) {
            if (queue.isEmpty()) { player.seekTo(0); return } // a queue of one: this video again
            cycle()
        }
        val n = queue.firstOrNull() ?: nextRelated()?.takeIf { (App.prefs.autoplay || androidAuto) && local == null } ?: return
        upNext = n
        if (androidAuto) return playUpNext() // here, not later: a session that saw "ended" would send the car back to its list
        upNextAt = System.currentTimeMillis() + 5000
        countdown = App.scope.launch {
            delay(5000)
            playUpNext()
        }
    }

    fun playUpNext() {
        val n = upNext ?: return
        cancelUpNext()
        queue.remove(n)
        open(n.url, n)
    }

    fun cancelUpNext() {
        countdown?.cancel()
        countdown = null
        upNext = null
    }

    // ---- choices (the ones the user makes are remembered per channel when made twice) ----

    fun useSpeed(v: Float) {
        speed = v
        if (!boosted) player.setPlaybackSpeed(v)
        if (memoOf()?.get("speed") == null) defaultSpeed = v
        noticed("speed", v.toString(), "${v}×")
    }

    /** Long-press: 2× while held, then back to the chosen speed. */
    fun boost(on: Boolean) {
        boosted = on
        player.setPlaybackSpeed(if (on) 2f else speed)
        Log.i("Atube", "boost ${if (on) "on" else "off"}") // e2e gestures checks this
    }

    fun useQuality(h: Int) { height = h; current?.let { load(it, player.currentPosition) } }
    /** A track picked in the menu; its language is kept for the next videos (the original's is ""). */
    fun useAudio(id: String?) {
        audioTrack = id
        val s = current?.audioStreams?.firstOrNull { it.audioTrackId == id }
        App.prefs.audioLang = if (s == null || s.audioTrackType == null || s.audioTrackType == AudioTrackType.ORIGINAL) "" else s.audioLocale?.language.orEmpty()
        current?.let { load(it, player.currentPosition) }
    }

    /** One frame back or forward, paused (frame by frame, and the , and . keys). */
    fun stepFrame(dir: Int) {
        player.pause()
        val fps = stats.video?.frameRate?.takeIf { it > 0 } ?: 30f
        player.seekTo((player.currentPosition + dir * (1000 / fps)).toLong().coerceIn(0, player.duration.coerceAtLeast(0)))
    }

    fun useAudioMode(on: Boolean) {
        audioMode = on
        current?.let { load(it, player.currentPosition) }
        noticed("audio", on.toString(), if (on) "sound only" else "video")
    }

    fun useSkipSilence(on: Boolean) {
        skipSilence = on
        player.skipSilenceEnabled = on
        noticed("silence", on.toString(), if (on) "silence skipping" else "no silence skipping")
    }

    fun useRepeat(mode: Int) {
        repeat = mode
        player.repeatMode = if (mode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF // the queue is Atube's own
    }

    /** Repeat the queue: the video that's ending (or skipped) goes to the end of the queue, so it comes round again. */
    private fun cycle() {
        val now = playing() ?: return
        queue.removeAll { it.url == now.url }
        queue.add(now)
    }

    fun useShuffle(on: Boolean) {
        if (on == shuffle) return
        shuffle = on
        val now = queue.toList()
        if (on) unshuffled = now
        queue.clear()
        queue.addAll(if (on) now.shuffled() else unshuffle(unshuffled, now))
    }

    /** Loop a part: sets its start, then its end, then stops (nextPart). */
    fun markPart() { part = nextPart(part, player.currentPosition) }

    /** Captions on (the first of `captionChoices`) or off: the C key and the player's Captions button. */
    fun toggleCaptions() {
        val info = current ?: return
        if (subtitle != null) pickSubtitle(null) else captionChoices(info).firstOrNull()?.let { pickSubtitle(subtitleKey(it)) }
    }

    /** The captions offered, in order: your language first, a person's before automatic ones. */
    fun captionChoices(info: StreamInfo) = captionOrder(subtitles(info), { it.locale?.language }, { it.isAutoGenerated }, Locale.getDefault().language)

    fun useAiChapters(chs: List<Chapter>) {
        chapters = chs
        aiChapters = true
    }

    /** Subtitles picked in the menu (remembered per channel by language); they replace a translation. */
    fun pickSubtitle(key: String?) {
        Translate.stop()
        useSubtitle(key)
        val s = current?.let { i -> subtitles(i).firstOrNull { subtitleKey(it) == key } }
        val lang = s?.languageTag?.substringBefore('-') ?: "off"
        noticed("captions", lang, if (s == null) "no captions" else "${s.displayLanguageName.substringBefore(" (")} captions")
    }

    private fun memoOf(): Map<String, String>? = current?.let { channelId(it.uploaderUrl) }?.let { Local.memo[it] }

    /** What is remembered for the playing video's channel, for the player menu. */
    val remembered: Map<String, String>? get() = memoOf()

    fun forgetChannel() {
        current?.let { channelId(it.uploaderUrl) }?.let(Local::forget)
    }

    private fun noticed(key: String, value: String, label: String) {
        if (Incognito.on) return // it keeps the video's id
        val info = current ?: return
        val ch = channelId(info.uploaderUrl) ?: return
        if (Local.noticed(ch, key, value, info.id)) Snack.show("Always $label for ${info.uploaderName}?", "Always") { Local.remember(ch, key, value) }
    }

    /** Captions turned on in Android's accessibility settings: their language. */
    private fun systemCaptions(): String? =
        app.getSystemService(CaptioningManager::class.java)?.takeIf { it.isEnabled }?.let { (it.locale ?: Locale.getDefault()).language }

    /** The subtitles in `lang` ("off" for none): a person's rather than the automatic ones. */
    private fun captionsIn(info: StreamInfo, lang: String): String? =
        if (lang == "off") null else subtitles(info).filter { it.languageTag.substringBefore('-').equals(lang, true) }.minByOrNull { it.isAutoGenerated }?.let(::subtitleKey)

    fun subtitleKey(s: SubtitlesStream) = s.languageTag + if (s.isAutoGenerated) "-auto" else ""
    private fun subtitleMime(s: SubtitlesStream) = when (s.format) {
        MediaFormat.VTT -> MimeTypes.TEXT_VTT
        MediaFormat.TTML -> MimeTypes.APPLICATION_TTML // what YouTube serves now
        else -> null
    }
    fun subtitles(info: StreamInfo) = info.subtitles.filter { subtitleMime(it) != null }.distinctBy { subtitleKey(it) }

    /**
     * Only the chosen track is used (a talk can have 65), so a change rebuilds the source like a quality change.
     * The file is fetched here first: YouTube's caption endpoint answers 429 when busy, and a failing text
     * source inside the player would stop the video too.
     */
    fun useSubtitle(key: String?) {
        val info = current ?: return
        subtitle = key
        subtitleBytes = null
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, key == null).build()
        val s = subtitles(info).firstOrNull { subtitleKey(it) == key } ?: return load(info, player.currentPosition)
        App.scope.launch {
            try {
                val bytes = io {
                    http.newCall(Request.Builder().url(s.content).build()).execute().use { r ->
                        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                        r.body!!.bytes()
                    }
                }
                if (subtitle == key && current === info) {
                    subtitleBytes = bytes
                    load(info, player.currentPosition)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (subtitle == key) subtitle = null
                Snack.show("Subtitles unavailable: ${e.message}")
            }
        }
    }

    /** Undo on the "Skipped" pill: back to the segment's start, and this time it plays. */
    fun undoSkip() {
        val (s, _) = skipped ?: return
        unskipped += s
        skipped = null
        player.seekTo(s.start)
    }

    // ---- sleep timer ----

    /** null turns the timer off. While it runs, a shake adds 10 minutes. */
    fun useSleep(s: Sleep?) {
        sleep = s
        fade = 1f
        applyVolume()
        listenShake(s != null)
    }

    // ---- volume: the sleep timer's fade, SponsorBlock's mute and the M key, together ----

    private var fade = 1f
    private var sbMuted = false
    /** Muted with the M key. */
    var muted by mutableStateOf(false); private set

    fun useMuted(on: Boolean) { muted = on; applyVolume() }

    private fun applyVolume() { player.volume = if (muted || sbMuted) 0f else fade }

    /** Playing time left until the timer pauses, or null without a timer. */
    fun sleepLeft(): Long? {
        val d = player.duration
        val pos = player.currentPosition
        val sp = player.playbackParameters.speed
        return when (val s = sleep) {
            null -> null
            is Sleep.At -> s.ms - System.currentTimeMillis()
            Sleep.EndOfVideo -> if (d > 0) ((d - pos) / sp).toLong() else null
            Sleep.EndOfChapter -> if (d > 0) ((chapterEnd(chapters, pos, d) - pos) / sp).toLong() else null
        }
    }

    private fun sleepTick() {
        val left = sleepLeft() ?: return
        fade = fadeVolume(left)
        applyVolume()
        if (left <= 0) {
            player.pause()
            useSleep(null)
        }
    }

    private fun listenShake(on: Boolean) {
        val sm = app.getSystemService(SensorManager::class.java) ?: return
        shake?.let { sm.unregisterListener(it) }
        shake = null
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!on || acc == null) return
        val d = ShakeDetector()
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { if (d.sample(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000)) onShake() }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(l, acc, SensorManager.SENSOR_DELAY_UI)
        shake = l
    }

    private fun onShake() {
        val left = sleepLeft() ?: return
        useSleep(Sleep.At(System.currentTimeMillis() + left.coerceAtLeast(0) + 10 * 60_000L))
        runCatching {
            @Suppress("DEPRECATION")
            val v = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java).defaultVibrator else app.getSystemService(Vibrator::class.java)
            v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        Snack.show("Sleep timer: 10 more minutes")
    }

    // ---- progress ----

    /** Records how far the open video or file is; at the end, as fully watched. */
    private fun saveProgress() {
        if (Incognito.on) return
        val d = player.duration
        if (d <= 0 || player.isCurrentMediaItemLive) return
        val pos = if (player.playbackState == Player.STATE_ENDED) d else player.currentPosition
        val now = System.currentTimeMillis()
        current?.let { i -> Watched.put(Watch(i.id, i.url, i.name, i.uploaderName, i.thumbnails.best(), d, pos, now)) }
        local?.let { f -> Watched.put(Watch(f.key, f.uri.toString(), f.name, null, null, d, pos, now)) }
        // a downloaded copy offline (no details loaded): under its YouTube id, so resume and history are the same
        if (current == null) copy?.let { c ->
            val i = preview
            Watched.put(Watch(c.id, "https://www.youtube.com/watch?v=${c.id}", i?.name ?: copyTitle(c.name), i?.uploaderName, i?.thumbnails?.best(), d, pos, now))
        }
    }

    /** Every 250 ms: the sleep timer, SponsorBlock skips, progress every 5 s, and what plays next fetched ahead after 10 s. */
    private suspend fun tick() {
        var n = 0
        while (true) {
            delay(250)
            sleepTick()
            if (!player.isPlaying) continue
            if (++n % 20 == 0) {
                saveProgress()
                countTime()
            }
            if (!nextWarmed && player.currentPosition > 10_000) {
                nextWarmed = true
                listOfNotNull(queue.firstOrNull(), nextRelated()).forEach { Prefetch.warm(it.url) }
            }
            val pos = player.currentPosition
            // ponytail: checked every 250 ms, so a looped part can run that much past its end; a PlayerMessage at B if it matters
            loopBack(part, pos)?.let { player.seekTo(it); continue }
            // SponsorBlock, by each category's choice: inside a "skip" part, jump to its end (also after seeks and reloads);
            // a "mute" part plays silent; a "show" part offers Skip (the player's prompt)
            val here = segments.filter { pos >= it.start && pos < it.end - 300 && it !in unskipped }
            val m = here.any { actionFor(it, sbChoice(it.category)) == "mute" }
            if (m != sbMuted) { sbMuted = m; applyVolume() }
            showing = here.firstOrNull { actionFor(it, sbChoice(it.category)) == "show" }
            val s = here.firstOrNull { actionFor(it, sbChoice(it.category)) == "skip" } ?: continue
            player.seekTo(s.end)
            skipped = s to System.currentTimeMillis()
            Log.i("Atube", "skipped ${s.category} ${s.start}-${s.end}")
        }
    }

    // ---- watch time ----

    /** What the nudges said already: "limit" and "bedtime" today, "break" this session. */
    private val nudged = HashSet<String>()
    private var nudgeDay = ""
    private var limitExtra = 0L
    private var sessionMs = 0L
    private var countedAt = 0L

    /** Every 5 s of playing: watch time, then the nudges (Settings): soft, and only on the phone, never in the car. */
    private fun countTime() {
        val now = System.currentTimeMillis()
        if (now - countedAt > 10 * 60_000) { sessionMs = 0; nudged -= "break" } // 10 minutes away: a new session
        countedAt = now
        sessionMs += 5000
        Local.addTime(current?.uploaderName?.takeUnless { Incognito.on }, 5000, now)
        val today = dayKey(now)
        if (today != nudgeDay) { nudgeDay = today; nudged -= setOf("limit", "bedtime"); limitExtra = 0 }
        if (!phoneScreen || androidAuto || carScreen || driving) return
        val l = App.prefs.limits
        val todayMs = Local.time[Device.id]?.get(today)?.get("") ?: 0L
        val t = java.time.LocalTime.now()
        when (nudge(t.hour * 60 + t.minute, todayMs - limitExtra, sessionMs, l, nudged)) {
            "limit" -> {
                nudged += "limit"
                player.pause()
                Snack.show("Daily limit reached (${if (l.dailyMin % 60 == 0) "${l.dailyMin / 60} h" else "${l.dailyMin} min"})", "15 more minutes", long = true) {
                    limitExtra += 15 * 60_000L
                    nudged -= "limit"
                    player.play()
                }
            }
            "break" -> {
                nudged += "break"
                player.pause()
                Snack.show("Time for a break?", "Keep watching", long = true) { player.play() }
            }
            "bedtime" -> {
                nudged += "bedtime"
                Snack.show("It's past bedtime", "Sleep in 15 min", long = true) { useSleep(Sleep.At(System.currentTimeMillis() + 15 * 60_000L)) }
            }
        }
    }

    // ---- sources ----

    private fun load(info: StreamInfo, positionMs: Long) {
        if (copy != null || backup) return // the downloaded copy, or the backup player's streams, play
        error = null
        player.setMediaSource(source(info), positionMs)
        player.prepare()
    }

    private fun metered() = app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    private fun source(info: StreamInfo): MediaSource {
        val meta = MediaMetadata.Builder().setTitle(info.name).setArtist(info.uploaderName).setArtworkUri(info.thumbnails.best(640)?.toUri()).build()
        val item = MediaItem.Builder().setMediaId(info.id).setMediaMetadata(meta)
        val live = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        if (live && info.hlsUrl.isNotEmpty()) {
            playingHeight = 0
            loadedSoundOnly = false
            return HlsMediaSource.Factory(dsf).createMediaSource(item.setUri(info.hlsUrl).build())
        }
        val wifi = App.prefs.quality.takeIf { it > 0 } ?: 1080
        val mobile = App.prefs.qualityMobile.takeIf { it > 0 && it < wifi }
        dataSaver = height == 0 && mobile != null && metered()
        val target = height.takeIf { it > 0 } ?: if (dataSaver) mobile!! else wifi
        val v = pickVideo(info.videoOnlyStreams, target, { it in hwMimes }, { it in anyMimes })
        val a = pickAudio(info.audioStreams, audioTrack, App.prefs.audioLang)
        playingAudio = a?.audioTrackName
        playingFps = v?.fps ?: 0
        val parts = mutableListOf<MediaSource>()
        loadedSoundOnly = audioOnly && !audioMode && a != null
        if ((audioOnly || audioMode) && a != null) {
            playingHeight = 0
            parts += dash(a, info.duration, item.setUri(a.content).build())
        } else if (v != null && a != null) {
            playingHeight = v.lines
            client = Regex("[?&]c=([^&]+)").find(v.content)?.groupValues?.get(1).orEmpty()
            parts += dash(v, info.duration, item.setUri(v.content).build())
            parts += dash(a, info.duration, MediaItem.fromUri(a.content))
        } else {
            // A few videos have only a muxed stream (360p); its low bitrate stays under the throttle.
            val muxed = info.videoStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.maxByOrNull { it.height }
            val only = muxed ?: a ?: throw IOException("No playable stream")
            playingHeight = muxed?.height ?: 0
            parts += ProgressiveMediaSource.Factory(dsf).createMediaSource(item.setUri(only.content).build())
        }
        val bytes = subtitleBytes
        if (bytes != null) subtitles(info).firstOrNull { subtitleKey(it) == subtitle }?.let { s ->
            val f = Format.Builder().setId(subtitleKey(s)).setSampleMimeType(subtitleMime(s)).setLanguage(s.languageTag)
                .setLabel(s.displayLanguageName).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            parts += ProgressiveMediaSource.Factory({ ByteArrayDataSource(bytes) }, ExtractorsFactory { arrayOf(SubtitleExtractor(subtitleParsers.create(f), f)) })
                .createMediaSource(MediaItem.fromUri("atube://subtitles/${subtitleKey(s)}"))
        }
        return if (parts.size == 1) parts[0] else MergingMediaSource(*parts.toTypedArray())
    }

    /** The video for another player (the cut's window): at most 480p, with sound. What's playing here stays as it is. */
    fun previewSource(info: StreamInfo): MediaSource? {
        val v = pickVideo(info.videoOnlyStreams, 480, { it in hwMimes }, { it in anyMimes })
        val a = pickAudio(info.audioStreams, null, App.prefs.audioLang)
        if (v != null && a != null) return MergingMediaSource(dash(v, info.duration, MediaItem.fromUri(v.content)), dash(a, info.duration, MediaItem.fromUri(a.content)))
        val muxed = info.videoStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.maxByOrNull { it.height } ?: return null
        return ProgressiveMediaSource.Factory(dsf).createMediaSource(MediaItem.fromUri(muxed.content))
    }

    /**
     * One DASH manifest per stream, so ExoPlayer fetches bounded byte ranges. googlevideo throttles
     * open-ended ranges to about 4 Mbit/s, below a 1080p60 stream (measured 2026-09-29: 4 vs 172 Mbit/s).
     */
    private fun dash(s: Stream, durationSec: Long, item: MediaItem): MediaSource = try {
        val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(s.content, s.itagItem!!, durationSec)
        DashMediaSource.Factory(dsf).createMediaSource(DashManifestParser().parse(s.content.toUri(), xml.byteInputStream()), item)
    } catch (e: Exception) {
        Log.w("Atube", "no DASH manifest for itag ${s.itagItem?.id}, playing it throttled", e)
        ProgressiveMediaSource.Factory(dsf).createMediaSource(item)
    }
}

/** Caption tracks in the order offered: the ones in `mine` (the phone's language) first, then a person's before automatic. */
fun <T> captionOrder(tracks: List<T>, lang: (T) -> String?, auto: (T) -> Boolean, mine: String): List<T> =
    tracks.sortedWith(compareByDescending<T> { lang(it) == mine }.thenBy { auto(it) })

/** Shuffle off: what's still queued goes back to the order it had (`before`); videos added since stay at the end. */
fun <T> unshuffle(before: List<T>, now: List<T>): List<T> = before.filter { it in now } + now.filter { it !in before }

/** The repeat button's next state, as music apps cycle it: off, the queue, this video. */
fun nextRepeat(mode: Int) = when (mode) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
    else -> Player.REPEAT_MODE_OFF
}
