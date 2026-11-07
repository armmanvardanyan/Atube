package com.atube

import androidx.compose.foundation.gestures.snapTo
import androidx.compose.material3.TextButton
import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Button
import androidx.compose.foundation.gestures.detectTapGestures
import android.os.CancellationSignal
import android.hardware.biometrics.BiometricPrompt
import android.hardware.biometrics.BiometricManager
import android.app.KeyguardManager
import android.speech.RecognizerIntent
import android.provider.Settings
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.OrientationEventListener
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.produceState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.luminance
import com.materialkolor.ktx.animateColorScheme
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import coil3.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import kotlin.math.roundToInt

/** Screens pushed on top of a tab (Nav). Each owns its list, so back keeps scroll. */
sealed interface Screen {
    /** The top bar's title; null for Search, which shows its field instead. */
    val title: String? get() = null

    class Search(val q: String) : Screen {
        var filter by mutableStateOf(SearchFilter()); private set
        var list by mutableStateOf(Paged(searchPages(q)) { it.url }); private set

        /** A new filter is a new search, from the top. */
        fun use(f: SearchFilter) {
            filter = f
            list = Paged(searchPages(q, f)) { it.url }
        }
    }

    /** A list of videos; in a `playlist`, the videos after the one tapped play next. */
    class Listing(override val title: String, pages: Pages<InfoItem>, val playlist: Boolean = false) : Screen {
        val list = Paged(pages) { it.url }
    }

    class Channel(val url: String) : Screen {
        var info by mutableStateOf<ChannelInfo?>(null); private set
        override val title get() = info?.name ?: "Channel"
        /** Its Videos, Shorts, Live and Playlists tabs, each a list of its own; Posts and About follow (`pages`). */
        var tabs by mutableStateOf<List<Pair<String, Paged<InfoItem>>>>(emptyList()); private set
        var tab by mutableIntStateOf(0)
        /** The tab chips' scroll, kept when another tab's list replaces the page. */
        val chips = LazyListState()
        var error by mutableStateOf<String?>(null); private set
        /** Sorting, search, Posts and About: one more public call, made with the page (Yt.kt). */
        var extras by mutableStateOf<ChannelExtras?>(null); private set
        var sort by mutableIntStateOf(0); private set
        /** The Videos tab in another order than Latest. */
        var sorted by mutableStateOf<Paged<InfoItem>?>(null); private set
        var query by mutableStateOf(""); private set
        var found by mutableStateOf<Paged<InfoItem>?>(null); private set
        private var postList: Paged<Post>? = null
        val posts: Paged<Post>? get() = postList ?: extras?.let { e -> (e.tabs["posts"] ?: e.tabs["community"])?.let { Paged(postPages(e.id, it)) { p -> p.id } } }?.also { postList = it }
        var about by mutableStateOf<About?>(null); private set
        var aboutError by mutableStateOf<String?>(null); private set
        private var loading = false

        /** The tabs after NewPipe's: Posts and About, when the channel has them. */
        val pages get() = listOfNotNull("Posts".takeIf { extras?.tabs?.let { "posts" in it || "community" in it } == true }, "About".takeIf { extras?.about != null })

        fun load(retry: Boolean = false) {
            if (info != null || loading || (error != null && !retry)) return
            loading = true
            error = null
            App.scope.launch {
                try {
                    val i = channel(url)
                    tabs = channelTabs(i).map { (label, handler) -> label to Paged(tabPages(handler)) { it.url } }
                    info = i
                    extras = runCatching { channelExtras(i.id) }.onFailure { Log.d("Atube", "channel extras", it) }.getOrNull()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = message(e)
                } finally {
                    loading = false
                }
            }
        }

        /** A sort chip: 0 is the Videos tab as NewPipe reads it (Latest). */
        fun useSort(k: Int) {
            sort = k
            sorted = extras?.sorts?.getOrNull(k)?.takeIf { k > 0 }?.let { (_, token) -> Paged(sortedPages(token)) { it.url } }
        }

        fun useQuery(q: String) {
            query = q.trim()
            found = extras?.takeIf { query.isNotEmpty() && it.search != null }?.let { e -> Paged(channelSearch(e, query)) { it.url } }
        }

        fun loadAbout() {
            val token = extras?.about ?: return
            if (about != null) return
            aboutError = null
            App.scope.launch { runCatching { channelAbout(token) }.onSuccess { about = it ?: About("", emptyList(), emptyList()) }.onFailure { aboutError = message(it) } }
        }
    }

    /** The bell: YouTube's notifications signed in, else the new uploads of the channels on this phone (Browse.kt). */
    class Notifications : Screen {
        val list = Paged(notePages()) { it.id }
        override val title get() = "Notifications"
    }

    /** The watch history on this phone (Library.kt). */
    class History : Screen {
        val list = LazyListState()
        var query by mutableStateOf("")
        /** Signed in: the account's history instead of this phone's. */
        var youtube by mutableStateOf(false)
        override val title get() = "History"
    }

    /** A playlist on this phone (Library.kt). */
    class LocalPlaylist(val id: String) : Screen {
        val list = LazyListState()
        override val title get() = Local.playlists.firstOrNull { it.id == id }?.name ?: "Playlist"
    }

    /** Settings: its home page, or one page of it (Settings.kt). Each keeps its scroll and search. */
    class Settings(val category: Category? = null) : Screen {
        val list = LazyListState()
        var query by mutableStateOf("")
        /** Wide screens: the page shown beside the list of pages. */
        var pane by mutableStateOf(Category.Appearance)
        override val title get() = category?.title ?: "Settings"
    }

    data object SignIn : Screen { override val title get() = "Sign in" }
    /** Ask Gemini to find videos (Chat.kt). */
    data object Chat : Screen { override val title get() = "Ask Gemini" }

    /** Shorts, one screen each (`start`: the one tapped). */
    class Shorts(val items: List<StreamInfoItem>, val start: Int) : Screen { override val title get() = "Shorts" }
    /** All the channels you follow (Browse.kt). */
    data object Channels : Screen { override val title get() = "Subscriptions" }
    /** Downloads, when its tab is hidden (opened from You). */
    data object Downloads : Screen { override val title get() = "Downloads" }
}

/**
 * Where you are: the open tab and the screens pushed on each tab, kept apart like YouTube's: switching tabs finds
 * each as it was left, Back pops its screens, and Back on another tab's first screen goes Home rather than out of the
 * app. App-wide, like Sheets, so menus and cards can open screens.
 */
class Nav(start: Tab = Tab.Home) {
    var tab by mutableStateOf(start)
    private val stacks = Tab.entries.associateWith { mutableStateListOf<Screen>() }
    val stack: MutableList<Screen> get() = stacks.getValue(tab)
    val top: Screen? get() = stack.lastOrNull()
    /** Bumped to open the player (links, list taps, menus) and to fold it away (a screen opened from inside it). */
    var expand by mutableIntStateOf(0)
    var collapse by mutableIntStateOf(0)

    /** A screen on the current tab; an open player folds away to show it. */
    fun push(s: Screen) {
        if (top != s) stack += s
        collapse++
    }

    fun replaceTop(s: Screen) = if (stack.isEmpty()) stack += s else stack[stack.lastIndex] = s
    fun canBack(home: Tab) = stack.isNotEmpty() || tab != home

    /** One step back; false at Home's first screen, where Back leaves the app. */
    fun back(home: Tab): Boolean = when {
        stack.isNotEmpty() -> { stack.removeAt(stack.lastIndex); true }
        tab != home -> { tab = home; true }
        else -> false
    }

    /** A tab tapped: another one opens as it was left; the open one goes back to its first screen, then (true) to the top. */
    fun select(t: Tab): Boolean {
        if (t != tab) { tab = t; return false }
        if (stack.isNotEmpty()) { stack.clear(); return false }
        return true
    }

    fun reset(t: Tab) {
        stacks.values.forEach { it.clear() }
        tab = t
    }
}

val nav = Nav()

/** The window's theme before Compose draws (and the next splash screen): the app's mode, not only the system's. */
private fun windowTheme() = when (App.prefs.theme) {
    ThemeMode.Light -> R.style.Theme_Atube_Light
    ThemeMode.Dark, ThemeMode.Black -> R.style.Theme_Atube_Dark
    ThemeMode.System -> R.style.Theme_Atube
}

/** A public playlist; signed in, also the account's private ones. Mixes play their seed video instead (`openPlaylist`). */
fun playlistScreen(url: String, title: String): Screen {
    val id = playlistId(url)
    return Screen.Listing(title, if (Session.signedIn && id != null && !id.startsWith("RD")) Session.playlist(id) else playlistPages(url), playlist = true)
}

/** Text fields mark themselves, so keyboard shortcuts never take their typing (Main.dispatchKeyEvent). */
object Keys {
    var typing = false
}

fun Modifier.typing(): Modifier = onFocusChanged { Keys.typing = it.isFocused }

/** The launcher's dynamic "Continue" shortcut: the video played last. */
/**
 * App lock (Settings › Library & privacy): Atube opens with the fingerprint, face or screen lock, at every start and
 * after `lockAfter` minutes away. Background play, its controls, Android Auto, the car screen and PiP stay unlocked.
 * Without a secure screen lock it never locks, so a backup restored on another phone can't lock anyone out.
 */
object AppLock {
    var locked by mutableStateOf(false)
    fun canLock(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    fun start(ctx: Context) { locked = App.prefs.appLock && canLock(ctx) }
}

object Shortcuts {
    /** History cleared: "Continue" goes too. */
    fun clear(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 30) runCatching { ctx.getSystemService(ShortcutManager::class.java).removeAllDynamicShortcuts() }
    }

    fun continueWith(ctx: Context, info: StreamInfo) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val open = Intent(Intent.ACTION_VIEW, info.url.toUri(), ctx, Main::class.java)
            // With the app lock on, the launcher mustn't show what was watched
            val s = ShortcutInfo.Builder(ctx, "continue").setShortLabel("Continue").setLongLabel(if (App.prefs.appLock) "Continue watching" else info.name)
                .setIcon(Icon.createWithResource(ctx, R.drawable.sc_play)).setIntent(open).build()
            ctx.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(s)
        }.onFailure { Log.d("Atube", "shortcut failed", it) }
    }
}

const val ACTION_SEARCH = "com.atube.SEARCH"
private const val ACTION_DOWNLOADS = "com.atube.DOWNLOADS"
private const val ACTION_PIP = "com.atube.PIP"

private enum class Sheet { Expanded, Collapsed }

/**
 * Drags the player sheet: it follows the finger, and on release a flick (faster than 1500 px/s) or moving it a fifth
 * of the way picks the other side. Written out because AnchoredDraggable's own fling settled flicks back when a busy
 * device delivered few touch events. The velocity follows the finger's own path, since the sheet moves under it.
 * A swipe up on the open player (it can't go higher) is `onPullUp`: fullscreen; a swipe down on the mini player
 * (it can't go lower) is `onPullDown`: close.
 */
private fun Modifier.sheetDrag(sheet: AnchoredDraggableState<Sheet>, height: Float, scope: CoroutineScope, onPullUp: () -> Unit, onPullDown: () -> Unit): Modifier = pointerInput(sheet, height) {
    val tracker = VelocityTracker()
    var total = 0f
    var from = 0f
    fun settle(v: Float) {
        if (from == 0f && total < -64.dp.toPx() && sheet.offset <= 0f) return onPullUp()
        if (from >= height - 1f && total > 64.dp.toPx() && sheet.offset >= height - 1f) return onPullDown()
        val moved = sheet.offset - from
        val target = when {
            v > 1500f || moved > height / 5 -> Sheet.Collapsed
            v < -1500f || moved < -height / 5 -> Sheet.Expanded
            from < height / 2 -> Sheet.Expanded
            else -> Sheet.Collapsed
        }
        scope.launch { sheet.animateTo(target, Motion.gesture) } // a finger let go: spring, not a timed curve
    }
    detectVerticalDragGestures(
        onDragStart = { tracker.resetTracking(); total = 0f; from = sheet.offset },
        onDragEnd = { settle(tracker.calculateVelocity().y) },
        onDragCancel = { settle(0f) },
    ) { change, dy ->
        change.consume()
        total += dy
        tracker.addPosition(change.uptimeMillis, Offset(0f, total))
        sheet.dispatchRawDelta(dy)
    }
}

/** Tablets, 12.3-inch screens and phones sideways: the tabs in a rail, and the player beside its Up next. */
@Composable
private fun isWide(): Boolean = LocalConfiguration.current.let { it.screenWidthDp >= 840 || (it.screenWidthDp >= 600 && it.screenWidthDp > it.screenHeightDp) }

/** The part of `box` a video of aspect `ratio` fills (letterboxed), for the PiP animation's start. */
private fun fitted(box: Rect, ratio: Float): android.graphics.Rect {
    val w = if (box.width / box.height > ratio) box.height * ratio else box.width
    val h = w / ratio
    val l = box.left + (box.width - w) / 2
    val t = box.top + (box.height - h) / 2
    return android.graphics.Rect(l.roundToInt(), t.roundToInt(), (l + w).roundToInt(), (t + h).roundToInt())
}

class Main : ComponentActivity() {
    private var fullscreen by mutableStateOf(false)
    private var inPip by mutableStateOf(false)
    private val sheet = AnchoredDraggableState(Sheet.Collapsed)
    private var searching by mutableStateOf(false)
    private var controller: ListenableFuture<MediaController>? = null
    /** Where the video is on screen, for PiP's enter animation. */
    private var videoBounds: Rect? = null
    private val rotation = RotationRule()
    private var tilt: OrientationEventListener? = null

    private val pipActions = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val pl = Playback.player
            when (i.getStringExtra("do")) {
                "back" -> pl.seekTo((pl.currentPosition - 10_000).coerceAtLeast(0))
                "pause" -> pl.pause()
                "play" -> pl.play()
                "next" -> Playback.next()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(windowTheme())
        super.onCreate(savedInstanceState)
        // A new window starts at the first tab. After the process was killed in the background (e.g. while the file
        // picker was open), the same tab comes back, so a pending result (an import) reaches the screen that asked for it.
        if (savedInstanceState == null) nav.reset(App.prefs.firstTab)
        else savedInstanceState.getString("tab")?.let { n -> Tab.entries.firstOrNull { it.name == n } }?.let { nav.tab = it }
        if (savedInstanceState == null) handle(intent)
        ContextCompat.registerReceiver(this, pipActions, IntentFilter(ACTION_PIP), ContextCompat.RECEIVER_NOT_EXPORTED)
        tilt = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) = onTilt(degrees)
        }
        setContent {
            AtubeTheme {
                // From the colors themselves: a seeded theme's background decides, not only the mode
                val dark = MaterialTheme.colorScheme.background.luminance() < .5f
                val playerUp = sheet.currentValue == Sheet.Expanded
                val wide = isWide()
                // The app's theme can differ from the system's, and the expanded player is black at the top (on a wide
                // screen, only beside the page's own background).
                DisposableEffect(dark, playerUp, wide) {
                    val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark || playerUp && !wide }
                    enableEdgeToEdge(style, SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark })
                    onDispose {}
                }
                // A TV's edges may be cut off (overscan): 48/27 dp in, like Android TV's own apps
                val tv = if (Tv.on) Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 48.dp, vertical = 27.dp) else Modifier
                Box(tv.then(if (AppLock.locked) Modifier.clearAndSetSemantics {} else Modifier)) { Root() }
                if (AppLock.locked) LockScreen()
            }
        }
    }

    /** Over everything while locked; the app keeps running beneath (a pending import, the scroll) but can't be read or touched. */
    @Composable
    private fun LockScreen() {
        BackHandler { moveTaskToBack(true) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) { detectTapGestures {} }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Atube is locked", style = MaterialTheme.typography.titleLarge)
                Button(::unlock) { Text("Unlock") }
            }
        }
    }

    private var prompting = false
    /** Whether this lock has already shown its prompt by itself: after a Cancel, the Unlock button asks again. */
    private var asked = false
    /** What arrived while locked (a link, a share, a shortcut), handled once unlocked. */
    private var pending: Intent? = null

    /** The system's prompt: fingerprint or face, or the phone's PIN, pattern or password. */
    fun authenticate(title: String, ok: () -> Unit) {
        if (prompting) return
        prompting = true
        val b = BiometricPrompt.Builder(this).setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        b.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                ok()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { prompting = false }
        })
    }

    private fun unlock() = authenticate("Unlock Atube") {
        AppLock.locked = false
        leftAt = 0
        pending?.let { pending = null; handle(it) }
    }

    override fun onDestroy() {
        unregisterReceiver(pipActions)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        tilt?.enable()
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!App.prefs.appLock) // Recents shows no picture of a locked app
        if (AppLock.locked && !asked) { asked = true; unlock() }
    }

    override fun onPause() {
        tilt?.disable()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", nav.tab.name)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun expand() { nav.expand++ }

    /** Phones with auto-rotate on follow the rotation rule; tablets and locked phones rotate as before. */
    private fun autoRotates() = resources.configuration.smallestScreenWidthDp < 600 &&
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

    /** Fullscreen from a button, a swipe or a key: the rotation rule learns it was the user's choice. */
    private fun goFullscreen(on: Boolean) {
        if (autoRotates()) rotation.manual(on)
        fullscreen = on
    }

    /** Turning a phone sideways while the player is open goes fullscreen, and upright leaves it (when auto-rotate is on). */
    private fun onTilt(degrees: Int) {
        val want = rotation.reading(sideways(degrees), fullscreen)
        if (!autoRotates()) return
        if (want != null && !inPip && sheet.currentValue == Sheet.Expanded && Playback.active) fullscreen = want
        if (!fullscreen) {
            val o = if (rotation.portraitLock) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (requestedOrientation != o) requestedOrientation = o
        }
    }

    /** A playlist screen, but a Mix plays the video it was made from: its list never loads signed out. */
    private fun openPlaylist(url: String, title: String) {
        val seed = mixSeed(url)
        if (seed == null) nav.push(playlistScreen(url, title)) else { Playback.open("https://www.youtube.com/watch?v=$seed"); expand() }
    }

    /** Links opened or shared into the app (t= starts there), taps on the media notification, and the launcher shortcuts. */
    private fun handle(i: Intent?) {
        i ?: return
        if (AppLock.locked) { pending = i; return }
        if (i.getBooleanExtra(EXTRA_PLAYER, false)) {
            if (Playback.active) expand()
            return
        }
        when (i.action) {
            ACTION_SEARCH -> { nav.push(Screen.Search(i.getStringExtra("q").orEmpty())); return } // q: a search sent from a paired phone
            ACTION_DOWNLOADS -> { if (Tab.Downloads in App.prefs.tabs) nav.tab = Tab.Downloads else nav.push(Screen.Downloads); return }
        }
        val url = when (i.action) {
            Intent.ACTION_VIEW -> i.dataString
            Intent.ACTION_SEND -> extractUrl(i.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        } ?: return
        openUrl(url)
    }

    private fun openUrl(url: String) {
        fun accepts(f: org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory) = runCatching { f.acceptUrl(url) }.getOrDefault(false)
        when {
            accepts(YT.streamLHFactory) -> {
                Comments.highlight = runCatching { url.toUri().getQueryParameter("lc") }.getOrNull()?.let { lc -> videoId(url)?.let { it to lc } }
                Playback.open(url)
                expand()
            }
            accepts(YT.playlistLHFactory) -> openPlaylist(url, "Playlist") // a pushed screen folds the player away
            accepts(YT.channelLHFactory) -> nav.push(Screen.Channel(url))
            else -> Snack.show("Not a YouTube video, playlist or channel link")
        }
    }

    /** When Atube last went to the background (elapsed time), for incognito's 90 minutes. */
    private var leftAt = 0L

    /** Back in front: the app lock after `lockAfter` minutes away, and 90 minutes away end incognito, like YouTube's. */
    private fun cameBack() {
        val away = SystemClock.elapsedRealtime() - leftAt
        if (!AppLock.locked && App.prefs.appLock && leftAt > 0 && away >= App.prefs.lockAfter * 60_000L && AppLock.canLock(this)) {
            AppLock.locked = true
            asked = false
        }
        if (Incognito.on && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 90 * 60_000L) {
            Incognito.on = false
            Snack.show("Incognito ended after 90 minutes away")
        }
    }

    // Connecting a controller starts PlayerService, which then keeps playback and its notification alive in the background.
    override fun onStart() {
        super.onStart()
        cameBack()
        Motion.reduced = !android.animation.ValueAnimator.areAnimatorsEnabled() // no broadcast for it: read again on every return
        Playback.phoneScreen = true
        Notes.check()
        Sync.syncAll()
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
    }

    override fun onStop() {
        // Not while locked or asking: on Android 10 the PIN screen is an activity of its own
        if (!isChangingConfigurations && !AppLock.locked && !prompting) leftAt = SystemClock.elapsedRealtime()
        if (Build.VERSION.SDK_INT >= 33) splashScreen.setSplashScreenTheme(windowTheme()) // the next cold start's splash
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        if (App.prefs.onLeave == "pause" && !isInPictureInPictureMode && !isChangingConfigurations) Playback.player.pause()
        Playback.phoneScreen = false
        super.onStop()
    }

    /**
     * Keyboards (tablets, Chromebooks, DeX, the monitor): Esc leaves fullscreen or goes back (never out of the app), /
     * searches; while something plays, Space or K play/pause, J and L ±10 s, ←/→ ±5 s (player open), F fullscreen,
     * M mute, C captions, Shift+N next, Shift+, and Shift+. speed. Never while a text field has focus.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && !Keys.typing && !AppLock.locked && (navKey(event) || Playback.active && shortcut(event))) return true
        return super.dispatchKeyEvent(event)
    }

    private fun navKey(e: KeyEvent): Boolean {
        when (e.keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> when {
                fullscreen -> goFullscreen(false)
                onBackPressedDispatcher.hasEnabledCallbacks() -> onBackPressedDispatcher.onBackPressed()
            }
            KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_SEARCH -> nav.push(Screen.Search(""))
            else -> return false
        }
        return true
    }

    private fun shortcut(e: KeyEvent): Boolean {
        val p = Playback
        val pl = p.player
        val open = sheet.currentValue == Sheet.Expanded
        fun seek(ms: Long) = pl.seekTo((pl.currentPosition + ms).coerceIn(0, pl.duration.coerceAtLeast(0)))
        // A TV remote: the D-pad moves focus, except over the playing video with its controls hidden
        if (Tv.on) {
            val action = tvKey(e.keyCode, open, p.controlsShown)
            if (BuildConfig.DEBUG) Log.d("Atube", "tv key ${e.keyCode}: $action (open $open, controls ${p.controlsShown})")
            when (action) {
                "playPause" -> if (pl.isPlaying) pl.pause() else pl.play()
                "play" -> pl.play()
                "pause" -> pl.pause()
                "forward" -> seek(10_000)
                "back" -> seek(-10_000)
                "next" -> p.next()
                "previous" -> p.previous()
                "captions" -> p.toggleCaptions()
                "search" -> nav.push(Screen.Search(""))
                "controls" -> p.controlsShown = true
                "menu" -> p.menuAsked++
                else -> return false
            }
            return true
        }
        when (e.keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K -> if (pl.isPlaying) pl.pause() else pl.play()
            KeyEvent.KEYCODE_J -> seek(-10_000)
            KeyEvent.KEYCODE_L -> seek(10_000)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (open) seek(-5_000) else return false
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (open) seek(5_000) else return false
            KeyEvent.KEYCODE_F -> { if (!open) expand(); goFullscreen(!fullscreen) }
            KeyEvent.KEYCODE_M -> p.useMuted(!p.muted)
            KeyEvent.KEYCODE_C -> if (p.current != null) p.toggleCaptions() else return false
            KeyEvent.KEYCODE_N -> if (e.isShiftPressed) p.next() else return false
            // Shift+, and Shift+. change the speed; , and . step a frame while paused
            KeyEvent.KEYCODE_COMMA -> if (e.isShiftPressed) p.useSpeed(speedStep(p.speed, -1)) else if (!pl.isPlaying) p.stepFrame(-1) else return false
            KeyEvent.KEYCODE_PERIOD -> if (e.isShiftPressed) p.useSpeed(speedStep(p.speed, 1)) else if (!pl.isPlaying) p.stepFrame(1) else return false
            else -> return false
        }
        return true
    }

    private fun wantsPip() = App.prefs.onLeave == "pip" && Playback.isPlaying && Playback.videoSize.width > 0 && !AppLock.locked

    private fun pipAction(icon: Int, title: String, what: String): RemoteAction {
        val i = Intent(ACTION_PIP).setPackage(packageName).putExtra("do", what)
        return RemoteAction(Icon.createWithResource(this, icon), title, title, PendingIntent.getBroadcast(this, what.hashCode(), i, PendingIntent.FLAG_IMMUTABLE))
    }

    /** PiP: the video's shape, its spot on screen (so it zooms out of the player), and back 10 s, play/pause and next. */
    private fun pipParams(): PictureInPictureParams {
        val s = Playback.videoSize
        val r = if (s.width > 0 && s.height > 0) s.width.toFloat() / s.height else 16f / 9
        val ratio = r.coerceIn(1 / 2.39f, 2.39f) // Android's allowed range
        val actions = listOf(
            pipAction(R.drawable.ic_replay_10, "Back 10 seconds", "back"),
            if (Playback.isPlaying) pipAction(R.drawable.ic_pause_fill, "Pause", "pause") else pipAction(R.drawable.ic_play_arrow_fill, "Play", "play"),
            pipAction(R.drawable.ic_skip_next, "Next video", "next"),
        )
        return PictureInPictureParams.Builder().setAspectRatio(Rational((ratio * 1000).toInt(), 1000)).setActions(actions).apply {
            videoBounds?.takeIf { sheet.currentValue == Sheet.Expanded && it.width > 0 && it.height > 0 }?.let { setSourceRectHint(fitted(it, ratio)) }
            if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(wantsPip()).setSeamlessResizeEnabled(true)
        }.build()
    }

    private fun enterPip() {
        if (Playback.active) enterPictureInPictureMode(pipParams())
    }

    // Android 12+ enters PiP by itself (setAutoEnterEnabled); older versions need this hint.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && wantsPip()) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) Playback.player.pause() // PiP window closed
    }

    private fun applyFullscreen(on: Boolean) {
        requestedOrientation = when {
            on -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            rotation.portraitLock && autoRotates() -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else c.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun search(q: String) {
        Local.addSearch(q)
        if (nav.top is Screen.Search) nav.replaceTop(Screen.Search(q)) else nav.push(Screen.Search(q))
    }

    /** A tab tapped (bar or rail): its screens as left, or back to its first screen and the top. */
    private fun pick(t: Tab) { if (nav.select(t)) Bars.toTop++ }

    @Composable
    private fun Root() {
        val p = Playback
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(p.isPlaying, p.videoSize, App.prefs.onLeave, sheet.currentValue, p.active) { setPictureInPictureParams(pipParams()) }
        LaunchedEffect(fullscreen) { applyFullscreen(fullscreen) }
        LaunchedEffect(p.active) { // the media notification and the alerts need this on Android 13+
            if ((p.active || App.prefs.notifyNew) && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notify.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        LaunchedEffect(Session.signedIn) { Notes.check() }
        LaunchedEffect(App.prefs.tabs) { if (nav.tab !in App.prefs.tabs) nav.tab = App.prefs.tabs.first() }
        // A half-folded phone (tabletop): where its fold runs across the screen.
        var hinge by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(Unit) {
            WindowInfoTracker.getOrCreate(this@Main).windowLayoutInfo(this@Main).collect { info ->
                hinge = info.displayFeatures.filterIsInstance<FoldingFeature>()
                    .firstOrNull { it.state == FoldingFeature.State.HALF_OPENED && it.orientation == FoldingFeature.Orientation.HORIZONTAL }?.bounds?.top?.toFloat()
            }
        }
        if (inPip) {
            PipVideo()
            return
        }
        val wide = isWide()
        // The tabs go in a rail from 600 dp wide, short screens too (the 12.3-inch monitor, phones sideways): Material's
        // own rule would give a short screen the bottom bar, which takes height a feed needs.
        val rail = LocalConfiguration.current.screenWidthDp >= 600
        val home = App.prefs.firstTab
        val d = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val h = constraints.maxHeight.toFloat()
            val w = constraints.maxWidth.toFloat()
            LaunchedEffect(h) { sheet.updateAnchors(DraggableAnchors { Sheet.Expanded at 0f; Sheet.Collapsed at h }, sheet.targetValue) }
            // The thumbnail just tapped grows into the player while the sheet opens (Hero, set by the card).
            val hero = remember { Animatable(1f) }
            var heroFrom by remember { mutableStateOf<Pair<Rect, String?>?>(null) }
            LaunchedEffect(nav.expand) {
                if (nav.expand == 0) return@LaunchedEffect
                nav.stack.removeAll { it is Screen.Shorts } // one video view at a time: the big player takes over from Shorts
                val from = Hero.from
                if (from != null && SystemClock.uptimeMillis() - Hero.at < 600 && sheet.currentValue != Sheet.Expanded && !Power.saver && !Motion.reduced) {
                    heroFrom = from to Hero.image
                    hero.snapTo(0f)
                    launch { hero.animateTo(1f, Motion.sheet) }
                }
                sheet.animateTo(Sheet.Expanded, Motion.sheet)
                heroFrom = null
            }
            // goFullscreen: the rotation rule learns it, so a phone held sideways doesn't go fullscreen again mid-collapse
            val collapse: () -> Unit = { goFullscreen(false); scope.launch { sheet.animateTo(Sheet.Collapsed, Motion.sheet) } }
            // A screen opened from the player (a channel, a playlist) folds it away
            LaunchedEffect(nav.collapse) { if (nav.collapse > 0 && sheet.currentValue == Sheet.Expanded) collapse() }
            // The open player takes the screen: a field left focused behind it (a search) lets go, and the keyboard goes
            LaunchedEffect(sheet.currentValue) { if (sheet.currentValue == Sheet.Expanded) focus.clearFocus() }
            val sheetY = sheet.offset.takeUnless { it.isNaN() } ?: h
            val up = (1f - sheetY / h).coerceIn(0f, 1f) // 0 = mini player, 1 = full player
            val hasVideo = p.active
            // Nothing left to show (closed, or a state the player can't draw): never an open, empty player without the bars
            LaunchedEffect(hasVideo) { if (!hasVideo && sheet.currentValue == Sheet.Expanded) sheet.snapTo(Sheet.Collapsed) }
            val drag = Modifier.sheetDrag(sheet, h, scope, onPullUp = { goFullscreen(true) }, onPullDown = { p.stop() })

            val top = nav.top
            val bars = WindowInsets.systemBars.asPaddingValues()
            val mini = hasVideo && up < 1f && top !is Screen.Shorts // Shorts shows the video itself
            // The bars as measured, so a bigger text size never hides content under them
            var topH by remember { mutableStateOf(0.dp) }
            var bottomH by remember { mutableStateOf(0.dp) }
            val padding = PaddingValues(
                top = if (topH > 0.dp) topH else bars.calculateTopPadding() + 64.dp,
                bottom = maxOf(bottomH, bars.calculateBottomPadding()),
            )
            val open: (InfoItem) -> Unit = { item ->
                when (item) {
                    is StreamInfoItem -> { p.open(item.url, item); expand() }
                    is ChannelInfoItem -> nav.push(Screen.Channel(item.url))
                    is PlaylistInfoItem -> openPlaylist(item.url, item.name)
                }
            }

            // Back on the open player folds it into the mini player, following the gesture (Android 14+); the player
            // keeps Back for itself in fullscreen and while locked, and its sheets take it first.
            var fold by remember { mutableFloatStateOf(0f) }
            PredictiveBackHandler(up >= 1f && !fullscreen) { progress ->
                try {
                    progress.collect { fold = it.progress }
                    collapse()
                } finally {
                    fold = 0f
                }
            }
            // A restart brings back what was playing (paused) and its queue; a restore that crashed the app isn't tried
            // twice (the mark outlives it).
            LaunchedEffect(Unit) {
                val mark = java.io.File(filesDir, "restoring")
                if (mark.exists()) { mark.delete(); p.unpark(drop = true); return@LaunchedEffect }
                val w = p.unpark() ?: return@LaunchedEffect
                if (p.active) return@LaunchedEffect
                mark.createNewFile()
                p.open(w.url, w.item(), play = false)
                delay(20_000)
                mark.delete()
            }
            var back by remember { mutableFloatStateOf(0f) }
            // Android 14+ shows the back gesture's progress: the screen shrinks and fades with the finger.
            PredictiveBackHandler(nav.canBack(home) && up == 0f && !searching) { progress ->
                try {
                    progress.collect { back = it.progress }
                    nav.back(home)
                } finally {
                    back = 0f
                }
            }
            // Picking (Select): Back ends it first; so does another screen or tab
            BackHandler(Select.on && up == 0f) { Select.clear() }
            LaunchedEffect(nav.top, nav.tab) { Select.clear() }

            // Under the open player the tabs are hidden from accessibility too, so TalkBack can't wander behind the video.
            val hidden = if (up >= 1f) Modifier.clearAndSetSemantics {} else Modifier
            // Each tab's first screen keeps its scroll and state while another tab is open
            val saver = rememberSaveableStateHolder()
            Row(Modifier.fillMaxSize().then(hidden)) {
                if (rail) Rail()
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).hazeSource(LocalHaze.current)) {
                        AnimatedContent(
                            top ?: nav.tab,
                            Modifier.fillMaxSize().graphicsLayer { val s = 1f - back * .1f; scaleX = s; scaleY = s; alpha = 1f - back * .5f },
                            transitionSpec = { Motion.fadeThrough },
                            label = "screen",
                        ) { s ->
                            when (s) {
                                is Tab -> saver.SaveableStateProvider(s.name) { TabRoot(s, padding, open) }
                                is Screen.History -> Narrow { HistoryScreen(s, padding, open) }
                                is Screen.Shorts -> ShortsScreen(s, padding)
                                is Screen.LocalPlaylist -> Narrow { LocalPlaylistScreen(s, padding, open) }
                                is Screen.Search -> SearchScreen(s, padding, open)
                                is Screen.Listing -> ListingScreen(s, padding, open)
                                is Screen.Channel -> ChannelScreen(s, padding, open)
                                is Screen.Notifications -> Narrow { NotificationsScreen(s, padding, ::openUrl) }
                                is Screen.Settings -> Narrow(1200.dp) { SettingsScreen(s, padding) }
                                Screen.Chat -> Narrow { ChatScreen(padding, open) { nav.push(Screen.Settings(Category.Ai)) } }
                                Screen.Channels -> Narrow { ChannelsScreen(padding) }
                                Screen.Downloads -> Narrow { DownloadsScreen(padding) { expand() } }
                                Screen.SignIn -> Narrow(600.dp) {
                                    SignInScreen(padding) { ok ->
                                        nav.stack.remove(Screen.SignIn)
                                        if (ok) {
                                            nav.reset(home)
                                            Snack.show(Session.name?.let { "Signed in as $it" } ?: "Signed in")
                                        } else Snack.show("Sign-in cancelled")
                                    }
                                }
                            }
                        }
                    }
                    if (up < 1f) {
                        // Tapping outside the search suggestions closes them.
                        if (searching) Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { focus.clearFocus() }.semantics { contentDescription = "Close suggestions" })
                        TopBar(top, Modifier.align(Alignment.TopCenter)) { topH = with(d) { it.toDp() } }
                    }
                }
            }
            if (up < 1f) Column(
                Modifier.align(if (rail) Alignment.BottomEnd else Alignment.BottomCenter).onSizeChanged { bottomH = with(d) { it.height.toDp() } },
            ) {
                // With the rail, the mini player sits in the corner instead of across the screen.
                if (mini) MiniPlayer(
                    (if (rail) Modifier.widthIn(max = 420.dp).navigationBarsPadding() else Modifier).padding(bottom = Space.s)
                        .graphicsLayer { alpha = (1f - up * 3f).coerceIn(0f, 1f) }.then(drag),
                    live = up == 0f,
                ) { expand() }
                if (Select.on) SelectionBar(if (rail) Modifier.widthIn(max = 600.dp) else Modifier)
                else if (!rail) BottomBar()
            }
            // Colors from the video (Settings): one seed per thumbnail, kept until the next one is ready, so nothing flashes
            val videoColors = App.prefs.videoColors
            val thumb = if (videoColors) p.current?.thumbnails?.best() ?: p.preview?.thumbnails?.best() else null
            val videoSeed by produceState<Int?>(null, thumb) { if (thumb != null) thumbSeed(this@Main, thumb)?.let { value = it } }
            if (hasVideo && up > 0f) Box(
                Modifier.fillMaxSize().offset { IntOffset(0, sheetY.roundToInt()) }
                    .graphicsLayer { val s = 1f - fold * .1f; scaleX = s; scaleY = s; translationY = fold * size.height * .1f },
            ) {
                val player = @Composable {
                    PlayerScreen(
                        fullscreen, drag, ::goFullscreen, onMinimize = collapse, onPip = ::enterPip,
                        onChannel = { url -> nav.push(Screen.Channel(url)) },
                        open = { item -> if (item is StreamInfoItem) p.open(item.url, item) else open(item) },
                        openUrl = ::openUrl,
                        hinge = hinge.takeIf { up >= 1f }, wide = wide, onVideoBounds = { videoBounds = it },
                    )
                }
                if (videoColors) {
                    val look = App.prefs.look
                    val dark = isDark()
                    val target = videoSeed?.let { seed ->
                        remember(seed, look, dark) { schemeOf(this@Main, look.copy(wallpaper = false, seed = seed, secondary = 0, tertiary = 0, neutral = 0), dark) }
                    } ?: MaterialTheme.colorScheme
                    Recolor(animateColorScheme(target, animationSpec = { Motion.emphasized() }), player)
                } else player()
            }
            heroFrom?.let { (from, image) ->
                val statusPx = with(d) { bars.calculateTopPadding().toPx() }
                val vw = if (wide) wideVideoWidth(w, h - statusPx) else w
                val topPx = statusPx + sheetY
                val r = lerp(from, Rect(0f, topPx, vw, topPx + vw * 9f / 16f), hero.value)
                AsyncImage(
                    image, null,
                    Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() })
                        .clip(RoundedCornerShape(lerp(16.dp, 0.dp, hero.value))),
                    contentScale = ContentScale.Crop,
                )
            }
            SnackHost(Modifier.align(Alignment.BottomCenter).padding(bottom = if (up >= 1f) bars.calculateBottomPadding() + Space.l else padding.calculateBottomPadding() + Space.s))
            RootSheets()
        }
    }

    /** A tab's first screen. */
    @Composable
    private fun TabRoot(t: Tab, padding: PaddingValues, open: (InfoItem) -> Unit) = when (t) {
        Tab.Home -> HomeScreen(padding, open)
        Tab.Subs -> SubsScreen(padding, open)
        Tab.Library -> Narrow { YouScreen(padding, open) }
        Tab.Downloads -> Narrow { DownloadsScreen(padding) { expand() } }
    }

    /** The tabs at the bottom of a phone: the shorter Material 3 bar, in glass. The open tab stays marked under its screens. */
    @Composable
    private fun BottomBar() = ShortNavigationBar(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow), containerColor = Color.Transparent) {
        App.prefs.tabs.forEach { t ->
            val selected = nav.tab == t
            ShortNavigationBarItem(
                selected, { pick(t) },
                icon = { Icon(painterResource(if (selected) t.selectedIcon else t.icon), null) },
                label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }

    /** The tabs on wide screens, down the left side; nothing scrolls under it, so it's tinted rather than glass. */
    @Composable
    private fun Rail() = WideNavigationRail(Modifier.fillMaxHeight(), colors = WideNavigationRailDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        App.prefs.tabs.forEach { t ->
            val selected = nav.tab == t
            WideNavigationRailItem(
                selected, { pick(t) },
                icon = { Icon(painterResource(if (selected) t.selectedIcon else t.icon), null) },
                label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                railExpanded = false,
            )
        }
    }

    /**
     * YouTube's top bar: on a tab, the name and Search, the bell and the account; on a pushed screen, Back and its title.
     * The Search screen is its field: typing fills the suggestions under it, and Enter (or one of them) searches.
     */
    @Composable
    private fun TopBar(top: Screen?, modifier: Modifier, onHeight: (Int) -> Unit) {
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val field = remember { FocusRequester() }
        val search = top as? Screen.Search
        var q by remember(top) { mutableStateOf(TextFieldValue(search?.q.orEmpty(), TextRange(search?.q.orEmpty().length))) }
        var hints by remember { mutableStateOf<List<String>>(emptyList()) }
        // The suggestions show while the field has focus, except right after a search: with a keyboard (or adb) Android
        // gives the field its focus back, and the suggestions would cover the results. Typing or a tap brings them back.
        var focused by remember { mutableStateOf(false) }
        var fresh by remember { mutableStateOf(true) }
        val taps = remember { MutableInteractionSource() }
        LaunchedEffect(taps) { taps.interactions.collect { if (it is PressInteraction.Press) fresh = true } }
        LaunchedEffect(focused, fresh) { searching = focused && fresh }
        // A new search, nothing typed yet: straight to the keyboard
        LaunchedEffect(search) {
            if (search == null || search.q.isNotBlank()) return@LaunchedEffect
            fresh = true
            delay(100)
            runCatching { field.requestFocus() }
            keyboard?.show()
        }
        LaunchedEffect(q.text, searching) {
            hints = emptyList()
            if (!searching || q.text.isBlank()) return@LaunchedEffect
            delay(200)
            hints = runCatching { suggestions(q.text.trim()) }.getOrDefault(emptyList())
        }
        BackHandler(searching) {
            focus.clearFocus()
            if (search != null && search.q.isBlank()) nav.back(App.prefs.firstTab) // nothing searched yet: leave in one step
        }
        fun go(s: String) {
            if (s.isBlank()) return
            fresh = false
            focus.clearFocus()
            keyboard?.hide()
            q = TextFieldValue(s.trim(), TextRange(s.trim().length))
            search(s.trim())
        }
        // Voice search: the phone's speech recognizer (the Google app on most phones), when it has one
        val ctx = LocalContext.current
        val canListen = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(ctx.packageManager) != null }
        val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { said -> go(said) }
        }
        // imePadding: on a short screen the suggestions end above the keyboard instead of under it
        Column(modifier.fillMaxWidth().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            // At least 64 dp: it grows taller with a large text size, and Root pads the screens by what it measures
            Column(Modifier.fillMaxWidth().onSizeChanged { onHeight(it.height) }.glass(strong = Bars.scrolled || searching || !Connectivity.online)) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp).padding(horizontal = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (top != null) IconButton({ nav.back(App.prefs.firstTab) }) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") }
                when {
                    search != null -> TextField(
                        // At most 720 dp, in the middle of its space, like YouTube's on big screens. While typing it wraps
                        // onto up to 3 lines, so a long search shows in full; Enter there types a line break, so that searches.
                        q, { v -> if ('\n' in v.text) go(v.text.replace('\n', ' ')) else { if (v.text != q.text) fresh = true; q = v } },
                        Modifier.weight(1f).padding(horizontal = Space.xs).wrapContentWidth().widthIn(max = 720.dp).fillMaxWidth().focusRequester(field)
                            .onFocusChanged { focused = it.isFocused; Keys.typing = it.isFocused },
                        placeholder = { Text(if (Incognito.on) "Search (incognito)" else "Search YouTube") }, singleLine = !searching, maxLines = 3,
                        shape = MaterialTheme.shapes.extraLarge,
                        trailingIcon = when {
                            searching && q.text.isNotEmpty() -> { { IconButton({ q = TextFieldValue() }) { Icon(painterResource(R.drawable.ic_close), "Clear") } } }
                            canListen -> { { IconButton({ listen.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)) }) { Icon(painterResource(R.drawable.ic_mic), "Search by voice") } } }
                            else -> null
                        },
                        // on a TV the remote focuses the field on its way past: the keyboard comes with Center, not before
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = !Tv.on),
                        keyboardActions = KeyboardActions(onSearch = { go(q.text) }),
                        colors = searchFieldColors(),
                        interactionSource = taps,
                    )
                    top == null -> Row(Modifier.weight(1f).padding(start = Space.m), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_play_arrow_fill), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        }
                        Text("Atube", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    }
                    else -> Text(top.title.orEmpty(), Modifier.weight(1f).padding(start = Space.xs), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                }
                if (top == Screen.Chat && Chat.messages.isNotEmpty()) IconButton(Chat::clear) { Icon(painterResource(R.drawable.ic_add), "New chat") }
                if (search == null && top != Screen.SignIn) TopActions()
            }
            if (!Connectivity.online) Offline()
            }
            if (searching) SearchHints(q.text, hints, ::go) { s -> q = TextFieldValue("$s ", TextRange(s.length + 1)) }
        }
    }

    /** Under the top bar while there's no network: what still works, and the way to it. */
    @Composable
    private fun Offline() = Row(
        Modifier.fillMaxWidth().padding(start = Space.l, end = Space.xs).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_cloud_off), null, Modifier.size(18.dp))
        Text("Offline · what's saved still plays", Modifier.weight(1f).padding(start = Space.s), style = MaterialTheme.typography.bodyMedium)
        TextButton({ if (Tab.Downloads in App.prefs.tabs) nav.tab = Tab.Downloads else nav.push(Screen.Downloads) }) { Text("Downloads") }
    }

    /** Incognito (when on), Search, the bell and the account, as on YouTube. */
    @Composable
    private fun TopActions() = Row(verticalAlignment = Alignment.CenterVertically) {
        if (Incognito.on) IconButton({ Incognito.on = false; Snack.show("Incognito is off", "Undo") { Incognito.on = true } }) {
            Icon(painterResource(R.drawable.ic_domino_mask), "Incognito is on. Turn it off", tint = MaterialTheme.colorScheme.primary)
        }
        IconButton({ nav.push(Screen.Search("")) }) { Icon(painterResource(R.drawable.ic_search), "Search") }
        val unseen = Notes.unseen
        IconButton({ nav.push(Screen.Notifications()) }) {
            BadgedBox(badge = { if (unseen > 0) Badge { Text(if (unseen > 9) "9+" else "$unseen") } }) {
                Icon(painterResource(R.drawable.ic_notifications), if (unseen > 0) "Notifications, $unseen new" else "Notifications")
            }
        }
        val who = if (Session.signedIn) "Account, ${Session.name ?: "signed in"}" else "Account"
        IconButton({ Sheets.account = true }, Modifier.semantics { contentDescription = who }) {
            if (Session.signedIn) Avatar(Session.avatar, Session.name ?: "?", 32.dp) else Icon(painterResource(R.drawable.ic_account_circle), null)
        }
    }

    /**
     * Ask Gemini (with a key saved), past searches (matching what's typed) and YouTube's suggestions, in rows as tight as
     * YouTube's (48 dp); the arrow puts one in the field to keep typing.
     */
    @Composable
    private fun SearchHints(q: String, hints: List<String>, go: (String) -> Unit, fill: (String) -> Unit) {
        val focus = LocalFocusManager.current
        val past = Local.searches.filter { it.startsWith(q.trim(), ignoreCase = true) }.take(if (q.isBlank()) 8 else 3)
        val rows = past.map { it to true } + hints.filter { h -> past.none { it.equals(h, ignoreCase = true) } }.take(8).map { it to false }
        val gemini = Secrets.geminiKey.isNotBlank() && q.isNotBlank()
        val local = remember(q) { localHits(q, 4) }
        val screens = if (q.isBlank()) emptyList() else Sync.nearby() // a search to run on a paired TV or monitor
        if (rows.isEmpty() && !gemini && local.isEmpty() && screens.isEmpty()) return
        LazyColumn(Modifier.widthIn(max = 736.dp).fillMaxWidth().heightIn(max = 560.dp).glass(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp), strong = true)) {
            if (gemini) item(key = "gemini") {
                HintRow(R.drawable.ic_auto_awesome, "Ask Gemini: “${q.trim()}”", onClick = {
                    focus.clearFocus()
                    Chat.send(q)
                    nav.push(Screen.Chat)
                })
            }
            items(screens, key = { "on" + it.fp }) { p ->
                HintRow(R.drawable.ic_devices, "Search on ${p.name}", { focus.clearFocus(); Sync.remote(p, Remote("search", q = q.trim())) })
            }
            // On this phone first: it's instant, and often what was meant
            items(local.size, key = { "local$it" }) { n ->
                when (val h = local[n]) {
                    is VideoHit -> HintRow(
                        when (h.where) { null -> R.drawable.ic_video_library; "Downloaded" -> R.drawable.ic_download; else -> R.drawable.ic_playlist_play },
                        h.w.title + (h.where?.let { " · $it" } ?: ""),
                        { focus.clearFocus(); Playback.open(h.w.url, h.w.item()); nav.expand++ },
                    )
                    is PlaylistHit -> HintRow(R.drawable.ic_playlist_play, "${h.p.name} · playlist", { focus.clearFocus(); nav.push(Screen.LocalPlaylist(h.p.id)) })
                    is ChannelHit -> HintRow(R.drawable.ic_account_circle, h.s.name, { focus.clearFocus(); nav.push(Screen.Channel(h.s.url)) })
                }
            }
            items(rows, key = { (s, mine) -> "$mine$s" }) { (s, mine) ->
                HintRow(if (mine) R.drawable.ic_history else R.drawable.ic_search, s, { go(s) }) {
                    if (mine) IconButton({ Local.removeSearch(s) }) { Icon(painterResource(R.drawable.ic_close), "Remove from history", Modifier.size(18.dp)) }
                    IconButton({ fill(s) }) { Icon(painterResource(R.drawable.ic_north_west), "Use “$s”", Modifier.size(18.dp)) }
                }
            }
        }
    }

    @Composable
    private fun HintRow(icon: Int, text: String, onClick: () -> Unit, actions: @Composable () -> Unit = {}) =
        Row(Modifier.fillMaxWidth().heightIn(min = Touch).clickable(onClick = onClick).padding(start = Space.l), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, Modifier.weight(1f).padding(start = Space.l), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            actions()
        }
}

/**
 * What a TV remote's key does: media keys always; the D-pad seeks only over the open player with its controls
 * hidden (else it moves focus, so it can't get stuck), and Center, up or down bring the controls back.
 */
fun tvKey(code: Int, playerOpen: Boolean, controlsShown: Boolean): String? = when (code) {
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "playPause"
    KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
    KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "forward"
    KeyEvent.KEYCODE_MEDIA_REWIND -> "back"
    KeyEvent.KEYCODE_MEDIA_NEXT -> "next"
    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"
    KeyEvent.KEYCODE_CAPTIONS -> "captions"
    KeyEvent.KEYCODE_SEARCH -> "search"
    KeyEvent.KEYCODE_DPAD_LEFT -> "back".takeIf { playerOpen && !controlsShown }
    KeyEvent.KEYCODE_DPAD_RIGHT -> "forward".takeIf { playerOpen && !controlsShown }
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> "controls".takeIf { playerOpen && !controlsShown }
    KeyEvent.KEYCODE_MENU -> "menu".takeIf { playerOpen }
    else -> null
}
