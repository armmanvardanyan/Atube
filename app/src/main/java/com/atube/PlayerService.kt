package com.atube

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.core.net.toUri
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

const val EXTRA_PLAYER = "player"

private fun <T> future(block: suspend () -> T): ListenableFuture<T> = SettableFuture.create<T>().also { f ->
    App.scope.launch {
        try {
            f.set(block())
        } catch (e: CancellationException) {
            f.cancel(false)
        } catch (e: Exception) {
            f.setException(e)
        }
    }
}

private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
    MediaMetadata.Builder().setTitle(tr(title)).setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()
).build()

/** A playable video; its media id is the video URL. */
private fun video(i: StreamInfoItem) = MediaItem.Builder().setMediaId(i.url).setMediaMetadata(
    MediaMetadata.Builder().setTitle(i.name).setArtist(i.uploaderName).setArtworkUri(i.thumbnails.best()?.toUri())
        .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO).build()
).build()

/**
 * What cars browse (Android Auto, Android Automotive): Subscriptions, and with an account Recommended,
 * Watch later, Liked videos and Playlists. ponytail: one page per list, no browse artwork; cars show art for what plays.
 */
private object CarLibrary : MediaLibrarySession.Callback {
    /** The video lists the car showed, newest last: a video picked from one plays on through the rest of it. */
    private val shown = LinkedHashMap<String, List<StreamInfoItem>>()

    private fun remember(listId: String, videos: List<StreamInfoItem>) {
        shown.remove(listId)
        shown[listId] = videos
    }

    fun listWith(url: String) = shown.values.lastOrNull { l -> l.any { it.url == url } }

    // Answered at once: for older browsers (cars) Media3 waits for the root on the main thread, where future {} runs.
    override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: MediaLibraryService.LibraryParams?) =
        Futures.immediateFuture(LibraryResult.ofItem(folder("root", "Atube"), params))

    override fun onGetChildren(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int,
        params: MediaLibraryService.LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        try {
            val s = Session
            val items = when {
                parentId == "root" -> listOfNotNull(
                    folder("feed", "Subscriptions"),
                    folder("home", "Recommended").takeIf { s.signedIn },
                    folder("wl", "Watch later").takeIf { s.signedIn },
                    folder("liked", "Liked videos").takeIf { s.signedIn },
                    folder("playlists", "Playlists").takeIf { s.signedIn || Local.playlists.isNotEmpty() },
                )
                // The playlists on this phone first, then the account's (only signed in: a signed-out call would sign out)
                parentId == "playlists" -> Local.playlists.map { folder("lp:${it.id}", it.name) } + if (!s.signedIn) emptyList() else {
                    if (s.playlists == null) s.loadPlaylists()
                    s.playlists.orEmpty().mapNotNull { p -> playlistId(p.url)?.let { folder("pl:$it", p.name) } }
                }
                else -> when {
                    parentId == "feed" -> if (s.signedIn) firstPage(s.subscriptionsFeed()) else App.subs.freshFeed().take(100)
                    parentId == "home" -> firstPage(s.home())
                    parentId == "wl" -> firstPage(s.watchLater())
                    parentId == "liked" -> firstPage(s.liked())
                    parentId.startsWith("pl:") -> firstPage(s.playlist(parentId.removePrefix("pl:")))
                    parentId.startsWith("lp:") -> Local.playlists.firstOrNull { it.id == parentId.removePrefix("lp:") }?.items?.map { it.item() }.orEmpty()
                    else -> emptyList()
                }.also { remember(parentId, it) }.map(::video)
            }
            LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Atube", "car list $parentId failed", e)
            LibraryResult.ofError(SessionError.ERROR_IO)
        }
    }

    /** Browsed items carry the URL as id; a voice request ("play … on Atube") carries a query, answered by the top search hit. */
    override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
        future {
            mediaItems.mapNotNull { m ->
                val url = m.mediaId.ifEmpty { null }
                    ?: m.requestMetadata.searchQuery?.let { q -> firstPage(searchPages(q)).also { remember("search", it) }.firstOrNull()?.url }
                url?.let { m.buildUpon().setMediaId(it).setUri(it).build() }
            }.toMutableList()
        }

    // While Android Auto is connected only the sound is downloaded, unless the car's screen shows the video (CarScreenActivity,
    // parked only). Android Automotive shows video in Atube's own screen while parked; CarState stops it when the car moves.
    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
        if (session.isAutoCompanionController(controller)) Playback.androidAuto = true
        return super.onConnect(session, controller)
    }

    override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (session.isAutoCompanionController(controller)) Playback.androidAuto = false
    }

    /**
     * Android's media controls after a reboot, and a headset's play button while Atube isn't running: the last
     * video. Playing it goes through OpeningPlayer, and Playback.open resumes at its saved position.
     */
    override fun onPlaybackResumption(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val w = Watched.last() ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing played yet"))
        val meta = MediaMetadata.Builder().setTitle(w.title).setArtist(w.channel).setArtworkUri(w.thumb?.toUri())
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO).build()
        val item = MediaItem.Builder().setMediaId(w.url).setMediaMetadata(meta).build()
        return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(item), 0, w.positionMs))
    }
}

/**
 * Atube builds its own sources, so a request to play an item (a car, Android's resume controls) opens that video,
 * Next (notification, lock screen, headset, car) plays the queue's next video or the first Up next one, and
 * Previous goes back (Playback.previous). Both are always offered: the player itself holds one video, so it has
 * no Next and only a restart for Previous, and that only once the video has loaded.
 */
private class OpeningPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    init {
        // Loading and failing change nothing in the player, so the session hears of them here.
        App.scope.launch { snapshotFlow { listOf(Playback.loading, Playback.error, Playback.repeat, Playback.shuffle) }.collect { invalidateState() } }
    }

    override fun getState(): State {
        val s = super.getState()
        val b = s.buildUpon().setAvailableCommands(s.availableCommands.buildUpon().addAll(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SET_REPEAT_MODE, Player.COMMAND_SET_SHUFFLE_MODE,
        ).build())
            // Repeat and shuffle are Atube's own (the player holds one video), so the session shows those
            .setRepeatMode(Playback.repeat).setShuffleModeEnabled(Playback.shuffle)
        // While the next video loads the player is empty, which cars read as stopped: Android Auto then leaves the
        // now-playing screen for the list. So the session shows the coming video as loading (or why it failed).
        if (s.timeline.isEmpty && (Playback.loading || Playback.error != null)) {
            val item = Playback.preview?.let(::video)
                ?: MediaItem.Builder().setMediaId(Playback.lastUrl.orEmpty()).setMediaMetadata(MediaMetadata.Builder().setTitle(tr("Loading…")).build()).build()
            b.setPlaylist(listOf(MediaItemData.Builder(item.mediaId).setMediaItem(item).build())).setCurrentMediaItemIndex(0)
            val e = Playback.error
            if (e != null) b.setPlaybackState(Player.STATE_IDLE).setIsLoading(false).setPlayerError(PlaybackException(e, null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
            else b.setPlaybackState(Player.STATE_BUFFERING)
        }
        return b.build()
    }

    /** One video; picked from a car list, the rest of that list plays after it. */
    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        val url = mediaItems.getOrNull(startIndex.coerceAtLeast(0))?.mediaId?.takeIf { it.isNotEmpty() } ?: return Futures.immediateVoidFuture()
        val list = CarLibrary.listWith(url)
        val item = list?.first { it.url == url }
        Playback.open(url, item)
        if (item != null) Playback.queueAfter(list, item)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        Playback.useRepeat(repeatMode)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        Playback.useShuffle(shuffleModeEnabled)
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> Playback.next()
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> Playback.previous()
            else -> return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
        return Futures.immediateVoidFuture()
    }
}

/** One for the app, like the player it wraps: a new service gets the same one. */
private val sessionPlayer by lazy { OpeningPlayer(Playback.player) }

/** Background play (notification, lock screen, headset buttons) and the library cars browse. */
class PlayerService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private var buttons: Job? = null

    override fun onCreate() {
        super.onCreate()
        val open = Intent(this, Main::class.java).putExtra(EXTRA_PLAYER, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        session = MediaLibrarySession.Builder(this, sessionPlayer, CarLibrary)
            .setSessionActivity(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        // Android Auto's now-playing screen shows only the session's own buttons beside play and skip: shuffle and
        // repeat go there while it's connected. The phone's media controls stay as they were.
        buttons = App.scope.launch {
            snapshotFlow { Triple(Playback.androidAuto, Playback.repeat, Playback.shuffle to (Playback.queue.size >= 2 || Playback.shuffle)) }.collect { (car, repeat, sh) ->
                val (shuffle, canShuffle) = sh
                session?.setMediaButtonPreferences(if (!car) emptyList() else listOfNotNull(
                    CommandButton.Builder(if (shuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF).setDisplayName(tr("Shuffle"))
                        .setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE, !shuffle).build().takeIf { canShuffle },
                    CommandButton.Builder(
                        when (repeat) { Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE; Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL; else -> CommandButton.ICON_REPEAT_OFF },
                    ).setDisplayName(tr("Repeat: ${repeatLabel(repeat)}")).setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE, nextRepeat(repeat)).build(),
                ))
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        buttons?.cancel()
        session?.release() // the player is app-wide and outlives the service
        session = null
        super.onDestroy()
    }
}
