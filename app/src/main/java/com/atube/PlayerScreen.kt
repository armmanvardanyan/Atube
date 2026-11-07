@file:OptIn(UnstableApi::class)
@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.atube

import android.graphics.Bitmap
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab as TabItem
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.font.FontWeight
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.CaptioningManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.lazy.rememberLazyListState
import java.io.IOException
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.children
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import android.util.Log
import org.schabi.newpipe.extractor.stream.StreamInfo
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.stream.Description
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.OutlinedTextField
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

fun html(d: Description): AnnotatedString = if (d.type == Description.HTML) AnnotatedString.fromHtml(d.content) else AnnotatedString(d.content)

/**
 * A description's HTML where links to the open video's time ("2:31", chapters) seek in place, and other
 * YouTube links open in Atube; the rest go to the browser.
 */
@Composable
fun linkedHtml(d: Description, open: (String) -> Unit): AnnotatedString {
    val uri = LocalUriHandler.current
    return remember(d) {
        if (d.type != Description.HTML) AnnotatedString(d.content)
        else AnnotatedString.fromHtml(d.content, linkInteractionListener = { link ->
            val url = (link as? LinkAnnotation.Url)?.url ?: return@fromHtml
            val sec = startSeconds(url)
            when {
                sec != null && videoId(url) == Playback.current?.id -> Playback.player.seekTo(sec * 1000)
                videoId(url) != null -> open(url)
                else -> runCatching { uri.openUri(url) }
            }
        })
    }
}

private fun Modifier.videoArea(full: Boolean) = if (full) fillMaxSize() else fillMaxWidth().aspectRatio(16f / 9f)

/**
 * A wide window too short for the details under a video 62 % of its width (12.3-inch car screens, phones
 * sideways): the video then takes the height on the left, and the details go beside it. `h` is the height below
 * the status bar.
 */
fun sideBySide(w: Float, h: Float): Boolean = w * .62f * 9f / 16f > h * .65f

/** The video's width in a wide window, in the unit of `w` and `h`. */
fun wideVideoWidth(w: Float, h: Float): Float = if (sideBySide(w, h)) minOf(w * .66f, h * 16f / 9f) else w * .62f

val Tabular = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")

// ---- ambient glow and readable controls --------------------------------------------------------

/** The video's colors right now (left, middle, right) and how bright it is, sampled every 1.5 s. */
class FrameColors {
    var colors by mutableStateOf(listOf(Color.Black, Color.Black, Color.Black))
    var luma by mutableFloatStateOf(.2f)

    fun update(b: Bitmap) {
        val w = b.width
        val h = b.height
        fun avg(x0: Int, x1: Int): Color {
            var r = 0; var g = 0; var bl = 0; var n = 0
            for (x in x0 until x1) for (y in 0 until h) {
                val c = b.getPixel(x, y)
                r += c shr 16 and 0xff; g += c shr 8 and 0xff; bl += c and 0xff; n++
            }
            return Color(r / n.coerceAtLeast(1), g / n.coerceAtLeast(1), bl / n.coerceAtLeast(1))
        }
        colors = listOf(avg(0, w / 3), avg(w / 3, w * 2 / 3), avg(w * 2 / 3, w))
        luma = colors.map { .2126f * it.red + .7152f * it.green + .0722f * it.blue }.average().toFloat()
    }
}

private fun findTexture(v: View): TextureView? = when (v) {
    is TextureView -> v
    is ViewGroup -> v.children.firstNotNullOfOrNull(::findTexture)
    else -> null
}

/**
 * Reads a 6×4 copy of the playing frame from the video's TextureView every 1.5 s: for the ambient glow, and to
 * darken the controls' scrim over bright video. Off in battery saver.
 */
@Composable
private fun rememberFrameColors(): FrameColors {
    val view = LocalView.current
    val f = remember { FrameColors() }
    LaunchedEffect(Power.saver) {
        if (Power.saver) return@LaunchedEffect
        while (true) {
            if (Playback.isPlaying) findTexture(view.rootView)?.takeIf { it.isAvailable }?.getBitmap(6, 4)?.let { b ->
                f.update(b)
                b.recycle()
            }
            delay(1500)
        }
    }
    return f
}

/** A soft glow in the video's colors behind the player, fading into the page (dark themes). */
@Composable
private fun Glow(f: FrameColors, height: Dp) {
    val fade = Motion.emphasized<Color>(1200)
    val c0 by animateColorAsState(f.colors[0], fade, label = "glow")
    val c1 by animateColorAsState(f.colors[1], fade, label = "glow")
    val c2 by animateColorAsState(f.colors[2], fade, label = "glow")
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(height).drawBehind {
        drawRect(Brush.horizontalGradient(listOf(c0, c1, c2)), alpha = .5f)
        drawRect(Brush.verticalGradient(0f to Color.Transparent, .6f to bg.copy(alpha = .4f), 1f to bg))
    })
}

// ---- the player ----------------------------------------------------------------------------------

/**
 * The full player: video and details are `hazeSource`, and the glass controls and sheets are siblings drawn
 * above them. TextureView, because Haze can't capture a SurfaceView. `drag` is the swipe that collapses the
 * player into the mini player (Main); it only applies outside fullscreen. `hinge` (px from the top) is a half-folded
 * phone's fold: the video above it; the controls, the actions and Up next below. `wide` adds a side pane in tabs (Up
 * next, chapters, comments, transcript; on a short screen the details too), where the sheets open as well.
 */
@Composable
fun PlayerScreen(
    full: Boolean, drag: Modifier, onFullscreen: (Boolean) -> Unit, onMinimize: () -> Unit, onPip: () -> Unit,
    onChannel: (String) -> Unit, open: (InfoItem) -> Unit, openUrl: (String) -> Unit,
    hinge: Float?, wide: Boolean, onVideoBounds: (Rect) -> Unit,
) {
    val p = Playback
    val info = p.current
    val activity = LocalActivity.current!!
    var menu by remember { mutableStateOf<Page?>(null) }
    var comments by remember { mutableStateOf(false) }
    var chapterList by remember { mutableStateOf(false) }
    var ai by remember { mutableStateOf(false) }
    var queueSheet by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf(false) }
    var chatSheet by remember { mutableStateOf(false) }
    var lyricsSheet by remember { mutableStateOf(false) }
    var shown by Playback::controlsShown
    LaunchedEffect(Playback.menuAsked) { if (Playback.menuAsked > 0) menu = Page.Main }
    var locked by remember { mutableStateOf(false) }
    // The comments, shared by the teaser, the sheet and the pane
    val thread = remember(info?.url) { info?.url?.let { u -> Paged(commentPages(u)) { it.commentId ?: it.hashCode() } } }
    val frame = rememberFrameColors()
    val glow = App.prefs.ambient && isDark() && !Power.saver && !full && hinge == null
    // Back leaves fullscreen here (and does nothing while locked); otherwise Main's predictive back folds the player away
    BackHandler(locked || full) { if (!locked) onFullscreen(false) }
    LaunchedEffect(full) { // swipe brightness and the touch lock only last while in fullscreen
        if (!full) {
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            locked = false
        }
    }
    // The gestures as TalkBack actions, on the video itself: on the controls' full-size layer they would cover the
    // captions, and Compose leaves covered nodes out (TalkBack couldn't read them, nor uiautomator)
    val step = App.prefs.seekStep
    fun seek(ms: Long) = p.player.seekTo((p.player.currentPosition + ms).coerceIn(0, p.player.duration.coerceAtLeast(0)))
    val video: @Composable (Modifier) -> Unit = { m ->
        Box(m.semantics {
            customActions = listOf(
                CustomAccessibilityAction(if (p.isPlaying) "Pause" else "Play") { if (p.isPlaying) p.player.pause() else if (!p.driving) p.player.play(); true },
                CustomAccessibilityAction("Back $step seconds") { seek(-step * 1000L); true },
                CustomAccessibilityAction("Forward $step seconds") { seek(step * 1000L); true },
                CustomAccessibilityAction("Previous video") { p.previous(); true },
                CustomAccessibilityAction("Next video") { p.next(); true },
                CustomAccessibilityAction("Chapters") { chapterList = true; true },
                CustomAccessibilityAction("Up next") { queueSheet = true; true },
                CustomAccessibilityAction("Player settings") { menu = Page.Main; true },
                CustomAccessibilityAction(if (full) "Exit fullscreen" else "Fullscreen") { onFullscreen(!full); true },
                CustomAccessibilityAction("Minimize") { onMinimize(); true },
            )
        }, contentAlignment = Alignment.Center) {
            Video(App.prefs.zoom)
            val lifted = shown && !locked && hinge == null
            if (Translate.lang != null) TranslatedCaptions(full, lifted, Modifier.align(Alignment.BottomCenter))
            else if (p.cues.isNotEmpty()) Captions(AnnotatedString(p.cues), full, lifted, Modifier.align(Alignment.BottomCenter))
            else if (App.prefs.lyricsOnVideo && isMusic(info)) LyricsOverVideo(full, lifted, Modifier.align(Alignment.BottomCenter))
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val below = maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val side = wideVideoWidth(maxWidth.value, below.value).dp
        val short = wide && !full && hinge == null && sideBySide(maxWidth.value, below.value)
        val paned = wide && !full && hinge == null
        var pane by remember(short) { mutableStateOf(if (short) Pane.Details else Pane.UpNext) }
        // A link to a comment ("X replied to you") opens the comments once its video is the one here
        LaunchedEffect(Comments.highlight, info?.url) {
            val h = Comments.highlight
            if (h != null && h.first == info?.url?.let(::videoId)) { if (paned) pane = Pane.Comments else comments = true }
        }
        // On a wide screen what would be a sheet opens in the pane
        val a = WatchActions(
            open, openUrl, onChannel,
            comments = { if (paned) pane = Pane.Comments else comments = true },
            chapters = { if (paned) pane = Pane.Chapters else chapterList = true },
            ai = { ai = true },
            description = { if (short) pane = Pane.Details else description = true },
            transcript = { if (paned) pane = Pane.Transcript else transcript = true },
            sleep = { menu = Page.Sleep },
            chat = { if (paned) pane = Pane.Chat else chatSheet = true },
            lyrics = { if (paned) pane = Pane.Lyrics else lyricsSheet = true },
        )
        val controls: @Composable (Boolean) -> Unit = { pinned ->
            Controls(
                full, pinned, drag, shown, { shown = it }, locked, { locked = it }, frame.luma, onFullscreen, onMinimize, onPip, { menu = it },
                onChapters = a.chapters, onUpNext = { if (paned) pane = Pane.UpNext else queueSheet = true }, a = a,
            )
        }
        val tabs = listOfNotNull(
            Pane.Details.takeIf { short }, Pane.UpNext, Pane.Chat.takeIf { LiveChat.token != null }, Pane.Lyrics.takeIf { isMusic(info) },
            Pane.Chapters.takeIf { p.chapters.isNotEmpty() },
            Pane.Comments.takeIf { thread != null }, Pane.Transcript.takeIf { info?.let { p.subtitles(it).isNotEmpty() } == true },
        )
        val paneContent: @Composable (Pane) -> Unit = { t ->
            when (t) {
                Pane.Details -> WatchDetails(a, thread, related = false, description = true)
                Pane.UpNext -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl)) { upNext(open, a.sleep) }
                Pane.Chapters -> ChapterList(Modifier.fillMaxSize()) {}
                Pane.Comments -> if (thread != null && info != null) CommentList(thread, info.url, openUrl, Modifier.fillMaxSize())
                Pane.Transcript -> Transcript(Modifier.fillMaxSize())
                Pane.Chat -> LiveChatView(Modifier.fillMaxSize())
                Pane.Lyrics -> LyricsView(Modifier.fillMaxSize())
            }
        }
        if (hinge != null) {
            // Tabletop: the video stands above the fold; the controls, the actions and Up next lie below it.
            val h = with(LocalDensity.current) { hinge.toDp() }
            Column(Modifier.fillMaxSize()) {
                video(Modifier.fillMaxWidth().height(h).background(Color.Black).hazeSource(LocalHaze.current, zIndex = 1f))
                Box(Modifier.fillMaxWidth().height(216.dp).background(Color.Black)) { controls(true) }
                LazyColumn(Modifier.fillMaxWidth().weight(1f).hazeSource(LocalHaze.current, zIndex = 1f)) {
                    item { WatchActionsRow(a, Modifier.padding(vertical = Space.s)) }
                    upNext(open, a.sleep)
                }
            }
        } else if (short) {
            // A short wide screen (the 12.3-inch monitor, phones sideways): the video as tall as the screen allows, and
            // the pane beside it, details first.
            Row(Modifier.fillMaxSize()) {
                // The page's background above the video, so the status bar icons stay readable in the light theme
                Box(Modifier.width(side).fillMaxHeight()) {
                    Box(Modifier.statusBarsPadding().hazeSource(LocalHaze.current, zIndex = 1f)) { video(Modifier.videoArea(false).background(Color.Black)) }
                    Box(Modifier.statusBarsPadding()) {
                        Box(Modifier.videoArea(false).onGloballyPositioned { onVideoBounds(it.boundsInWindow()) }) { controls(false) }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().hazeSource(LocalHaze.current, zIndex = 1f).statusBarsPadding()) {
                    PaneTabs(tabs, pane, { pane = it }, paneContent)
                }
            }
        } else if (paned) {
            // Wide: the video and its details at 70 %, the pane at 30 % (Material's supporting pane)
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(.7f).fillMaxHeight()) {
                    if (glow) Glow(frame, 360.dp)
                    Column(Modifier.fillMaxSize().hazeSource(LocalHaze.current, zIndex = 1f)) {
                        Box(Modifier.statusBarsPadding()) { video(Modifier.videoArea(false).background(Color.Black)) }
                        WatchDetails(a, thread, related = false)
                    }
                    Box(Modifier.statusBarsPadding()) {
                        Box(Modifier.videoArea(false).onGloballyPositioned { onVideoBounds(it.boundsInWindow()) }) { controls(false) }
                    }
                }
                Box(Modifier.weight(.3f).fillMaxHeight().hazeSource(LocalHaze.current, zIndex = 1f).statusBarsPadding()) {
                    PaneTabs(tabs, pane, { pane = it }, paneContent)
                }
            }
        } else {
            if (glow) Glow(frame, 420.dp)
            Column(Modifier.fillMaxSize().hazeSource(LocalHaze.current, zIndex = 1f)) {
                Box(if (full) Modifier.fillMaxSize().background(Color.Black) else Modifier.background(if (glow) Color.Transparent else Color.Black).statusBarsPadding()) {
                    video(Modifier.videoArea(full).background(Color.Black))
                }
                if (!full) WatchDetails(a, thread, related = true)
            }
            Box(if (full) Modifier.fillMaxSize() else Modifier.statusBarsPadding()) {
                Box(Modifier.videoArea(full).onGloballyPositioned { onVideoBounds(it.boundsInWindow()) }) { controls(false) }
            }
        }
        // The sheets; on a wide screen over the pane, not across the video
        val slot = if (paned) SheetSlot(Alignment.BottomEnd, if (short) maxWidth - side else maxWidth * .3f) else LocalSheetSlot.current
        CompositionLocalProvider(LocalSheetSlot provides slot) {
            PlayerMenu(menu) { menu = it }
            // Up next over the video (fullscreen: a swipe up in the middle, or two fingers up)
            GlassSheet(queueSheet, { queueSheet = false }, title = "Up next") {
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) { upNext({ item -> queueSheet = false; open(item) }, a.sleep) }
            }
            ChapterSheet(chapterList) { chapterList = false }
            AiSheet(ai) { ai = false }
            if (thread != null && info != null) CommentsSheet(thread, info.url, comments, openUrl) { comments = false }
            DescriptionSheet(description, a) { description = false }
            TranscriptSheet(transcript) { transcript = false }
            LiveChatSheet(chatSheet) { chatSheet = false }
            LyricsSheet(lyricsSheet) { lyricsSheet = false }
        }
    }
}

/** The side pane's tabs (Material's scrollable tab row) over the open one's content. */
@Composable
private fun PaneTabs(tabs: List<Pane>, selected: Pane, onSelect: (Pane) -> Unit, content: @Composable (Pane) -> Unit) {
    val tab = selected.takeIf { it in tabs } ?: tabs.first()
    Column(Modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(tabs.indexOf(tab), containerColor = Color.Transparent, edgePadding = Space.s) {
            tabs.forEach { t -> TabItem(t == tab, { onSelect(t) }, text = { Text(t.title, maxLines = 1) }) }
        }
        Box(Modifier.weight(1f)) { content(tab) }
    }
}

/** The video: fit, fill (the edges cropped) or stretched (`zoom`, Settings and the pinch). */
@Composable
fun Video(zoom: String) {
    val p = Playback
    // Keyed so the view attaches again when the car's screen gives the video back (it can only show in one view).
    key(p.surfaceEpoch) { ContentFrame(
        p.player, Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
        contentScale = when (zoom) { "fill" -> ContentScale.Crop; "stretch" -> ContentScale.FillBounds; else -> ContentScale.Fit },
        shutter = {
            val thumb = p.current?.thumbnails?.best(640) ?: p.preview?.thumbnails?.best()
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                if (thumb != null) AsyncImage(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else if (p.local != null) Icon(painterResource(R.drawable.ic_music_note), null, Modifier.size(64.dp), tint = Color.White.copy(alpha = .6f))
            }
        },
    ) }
    if (p.loading || p.buffering) CircularProgressIndicator(color = Color.White)
}

/**
 * Subtitles as Android's caption settings ask (Accessibility › Caption preferences): size, colors, font and edge.
 * They move up while the controls show, so the seek bar never covers them.
 */
/** The lyric being sung, where captions go (Lyrics › Show on the video); fetched when the switch is on. */
@Composable
private fun LyricsOverVideo(full: Boolean, lifted: Boolean, modifier: Modifier) {
    val info = Playback.current ?: return
    LaunchedEffect(info.id) { runCatching { Lyrics.find(info) } }
    val rows = Lyrics.shown?.takeIf { it.first == info.id }?.second?.synced ?: return
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Playback.player.currentPosition
            delay(200)
        }
    }
    val i = rowAt(rows, now)
    if (i < 0 || now > rows[i].endMs) return
    Captions(AnnotatedString(rows[i].text), full, lifted, modifier)
}

/** The captions with their translation (Translate): the original line, smaller, above the translated one. */
@Composable
private fun TranslatedCaptions(full: Boolean, lifted: Boolean, modifier: Modifier) {
    var now by remember { mutableStateOf<Pair<String, String?>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Translate.at(Playback.player.currentPosition)
            delay(200)
        }
    }
    val line = now
    val text = when {
        line != null -> buildAnnotatedString {
            withStyle(SpanStyle(fontSize = (if (full) 15 else 11).sp * (App.prefs.textSize / 100f))) { append(line.first) }
            append("\n")
            append(line.second ?: "…")
        }
        Translate.status != null -> AnnotatedString(Translate.status!!)
        else -> return
    }
    Captions(text, full, lifted, modifier)
}

@Composable
private fun Captions(text: AnnotatedString, full: Boolean, lifted: Boolean, modifier: Modifier) {
    val bottom by animateDpAsState(if (lifted) (if (full) 104.dp else 60.dp) else (if (full) 32.dp else 12.dp), Motion.emphasized(), label = "captions")
    CaptionText(text, full, modifier.padding(bottom = bottom, start = 24.dp, end = 24.dp))
}

/**
 * A caption in the user's own style (Settings › Captions) or else the phone's caption style; the sample in Settings
 * uses it too. An outline is the same text drawn first as a stroke (the system's outline edge included).
 */
@Composable
fun CaptionText(text: AnnotatedString, full: Boolean, modifier: Modifier = Modifier) {
    val p = App.prefs
    val ctx = LocalContext.current
    val cm = remember { ctx.getSystemService(CaptioningManager::class.java) }
    val style = cm?.userStyle?.takeIf { !p.capCustom }
    val base = if (full) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium
    val fg = if (p.capCustom) Color(p.capColor) else style?.takeIf { it.hasForegroundColor() }?.let { Color(it.foregroundColor) } ?: Color.White
    val bg = if (p.capCustom) Color(p.capBack).copy(alpha = p.capOpacity / 100f)
        else style?.takeIf { it.hasBackgroundColor() }?.let { Color(it.backgroundColor) } ?: Color.Black.copy(alpha = .6f)
    val edgeColor = style?.takeIf { it.hasEdgeColor() }?.let { Color(it.edgeColor) } ?: Color.Black
    val edge = if (p.capCustom) p.capEdge else when (style?.takeIf { it.hasEdgeType() }?.edgeType) {
        null, CaptioningManager.CaptionStyle.EDGE_TYPE_NONE -> "none"
        CaptioningManager.CaptionStyle.EDGE_TYPE_OUTLINE -> "outline"
        else -> "shadow"
    }
    val scale = if (p.capCustom) p.capSize / 100f else cm?.fontScale ?: 1f
    val type = base.copy(
        fontSize = base.fontSize * scale, fontFamily = style?.typeface?.let { FontFamily(it) } ?: base.fontFamily,
        shadow = if (edge == "shadow") Shadow(edgeColor, Offset(2f, 2f), 4f) else null,
    )
    val stroke = with(LocalDensity.current) { 3.dp.toPx() }
    Box(modifier.background(bg, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        if (edge == "outline") Text(text, color = edgeColor, textAlign = TextAlign.Center, style = type.copy(drawStyle = Stroke(stroke, join = StrokeJoin.Round)))
        Text(text, color = fg, textAlign = TextAlign.Center, style = type)
    }
}

/** Only the video, for the picture-in-picture window. */
@Composable
fun PipVideo() {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        key(Playback.surfaceEpoch) { ContentFrame(Playback.player, Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_SURFACE_VIEW) }
    }
}

/** A round glass button over the video: `size` to see, at least 48 dp to touch. */
@Composable
fun GlassButton(desc: String, size: Dp = 44.dp, enabled: Boolean = true, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(
        Modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(size).glass(CircleShape, Color.Black), contentAlignment = Alignment.Center, content = content) }

@Composable
fun GlassIcon(icon: Int, desc: String, size: Dp = 44.dp, enabled: Boolean = true, dim: Boolean = false, onClick: () -> Unit) =
    GlassButton(desc, size, enabled, onClick) {
        Icon(painterResource(icon), null, Modifier.size(size * .55f), tint = Color.White.copy(alpha = if (!enabled) .35f else if (dim) .55f else 1f))
    }

/** Back or forward by the seek step (Settings), which it shows; one frame in frame-by-frame. */
@Composable
private fun SeekButton(forward: Boolean, step: Int, frames: Boolean, onClick: () -> Unit) = GlassButton(
    when {
        frames -> if (forward) "Next frame" else "Previous frame"
        forward -> "Forward $step seconds"
        else -> "Back $step seconds"
    },
    48.dp, onClick = onClick,
) { SeekMark(forward, if (frames) "1" else "$step") }

/** The seek arrow with its number in it (mirrored for forward). */
@Composable
private fun SeekMark(forward: Boolean, label: String) = Box(contentAlignment = Alignment.Center) {
    Icon(painterResource(R.drawable.ic_replay), null, Modifier.size(30.dp).graphicsLayer { if (forward) scaleX = -1f }, tint = Color.White)
    Text(label, Modifier.padding(top = 3.dp), color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold))
}

/** The double-tap feedback: a curved glass band on that side with the total seek, like "+30 s". */
@Composable
private fun Ripple(side: Int, total: Int, modifier: Modifier) {
    val shape = if (side < 0) RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50) else RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
    Box(modifier.fillMaxHeight().fillMaxWidth(.38f).clip(shape).background(Color.White.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SeekMark(side > 0, "$total")
            Text(if (side < 0) "−$total s" else "+$total s", color = Color.White, style = MaterialTheme.typography.labelLarge.merge(Tabular))
        }
    }
}

/** A small label over the video that does something: a pill to see, 48 dp to touch. */
@Composable
private fun OverPill(text: String, label: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(
            text, Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 10.dp, vertical = 4.dp),
            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** How far a live stream plays behind live: past the delay the stream itself asks for (YouTube's is about 20 s). */
fun Player.behindLive(): Long {
    val offset = currentLiveOffset.takeIf { it != C.TIME_UNSET } ?: return 0
    val target = currentTimeline.takeUnless { it.isEmpty }?.getWindow(currentMediaItemIndex, Timeline.Window())?.liveConfiguration?.targetOffsetMs
    return (offset - (target?.takeIf { it != C.TIME_UNSET } ?: 0)).coerceAtLeast(0)
}

/** 1.25 as "1.25", 1.0 as "1". */
fun speedText(v: Float) = "%.2f".format(Locale.US, v).trimEnd('0').trimEnd('.')

/** A quarter faster or slower, between 0.25× and 4×. */
fun speedStep(v: Float, dir: Int) = (((v + dir * .25f) * 4).roundToInt() / 4f).coerceIn(.25f, 4f)

/** What's on that changes playing, as chips at the top: a tap opens it or turns it off. */
@Composable
private fun StateChips(onMenu: (Page) -> Unit) {
    val p = Playback
    if (p.speed != 1f) OverPill("${speedText(p.speed)}×", "Change the speed") { onMenu(Page.Speed) }
    p.sleepLeft()?.let { left -> OverPill("☾ ${left.coerceAtLeast(0) / 60_000 + 1} min", "Sleep timer") { onMenu(Page.Sleep) } }
    p.part?.let { r ->
        if (r.first == r.last) OverPill("Set loop end", "End the looped part here") { p.markPart() }
        else OverPill("Loop ${clock(r.first / 1000)}–${clock(r.last / 1000)}  ✕", "Stop looping") { p.markPart() }
    }
    if (p.skipSilence) OverPill("Skips silence  ✕", "Stop skipping silence") {
        p.useSkipSilence(false)
        Snack.show("Silences play again", "Undo") { p.useSkipSilence(true) }
    }
    if (p.frames) OverPill("Frame by frame  ✕", "Stop going frame by frame") { p.frames = false }
    if (p.backup) OverPill("Backup player", "About the backup player") { Snack.show("yt-dlp found this video's streams; quality, captions and chapters aren't available") }
}

/** The picture on screen now, as a PNG in Pictures/Atube (the player's settings, frame by frame). */
fun saveFrame(view: View) {
    val p = Playback
    val t = findTexture(view.rootView)?.takeIf { it.isAvailable } ?: return Snack.show("There's no picture to save")
    val vs = p.videoSize
    // The video's own size, at most 1920 wide
    val scale = if (vs.width > 1920) 1920f / vs.width else 1f
    val w = ((vs.width.takeIf { it > 0 } ?: t.width) * scale).roundToInt()
    val h = ((vs.height.takeIf { it > 0 } ?: t.height) * scale).roundToInt()
    val bmp = t.getBitmap(w, h) ?: return Snack.show("There's no picture to save")
    val title = (p.current?.name ?: p.local?.name ?: "Atube").replace(Regex("""[\\/:*?"<>|]"""), " ").take(80).trim()
    val name = "$title ${clock(p.player.currentPosition / 1000).replace(':', '.')}.png"
    val ctx = view.context.applicationContext
    App.scope.launch {
        runCatching { io { saveMedia(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name, "image/png", "Pictures/Atube") { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
            .onSuccess { uri ->
                Snack.show("Frame saved to Pictures/Atube", "View") {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/png").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            .onFailure { Snack.show("Couldn't save the frame") }
        bmp.recycle()
    }
}

/** The countdown at the end of a video: what plays next, with Cancel and Play now. */
@Composable
private fun UpNextCard(n: StreamInfoItem, modifier: Modifier) {
    val p = Playback
    var left by remember(n) { mutableIntStateOf(5) }
    LaunchedEffect(n) {
        while (true) {
            left = ((p.upNextAt - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)
            delay(200)
        }
    }
    Column(modifier.width(300.dp).glass(RoundedCornerShape(16.dp), Color.Black).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Up next in $left", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.labelLarge)
        Text(titleOf(n), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(p::cancelUpNext) { Text("Cancel", color = Color.White) }
            Button(p::playUpNext) { Text("Play now") }
        }
    }
}

/**
 * The controls over the video. Top: minimize, what's on (speed, timer, loop…), the chosen buttons and the settings.
 * Middle: previous, back, play, forward, next. Bottom: one prompt at a time, the time and chapter, PiP and
 * fullscreen, the seek bar; in fullscreen the actions too. They hide after a few seconds of playing, counted again
 * from every touch, and never while paused, scrubbing or going frame by frame. Every gesture has a button or a
 * TalkBack action too.
 */
@Composable
private fun Controls(
    full: Boolean, pinned: Boolean, sheetDrag: Modifier, shown: Boolean, onShown: (Boolean) -> Unit, locked: Boolean, onLock: (Boolean) -> Unit,
    luma: Float, onFullscreen: (Boolean) -> Unit, onMinimize: () -> Unit, onPip: () -> Unit, onMenu: (Page) -> Unit,
    onChapters: () -> Unit, onUpNext: () -> Unit, a: WatchActions,
) {
    val p = Playback
    val player = p.player
    val activity = LocalActivity.current!!
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val ctx = LocalContext.current
    val visible = shown || pinned
    var hint by remember { mutableStateOf<String?>(null) }
    var pos by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Long?>(null) }
    var scrubRate by remember { mutableFloatStateOf(1f) }
    var ripple by remember { mutableStateOf<Pair<Int, Int>?>(null) } // side, total seconds
    var shownBeforeTap by remember { mutableStateOf(true) }
    var unlockShown by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    val step = App.prefs.seekStep
    val board = remember(p.current) { storyboard(p.current) }
    // TalkBack users can ask for longer (Accessibility › Time to take action)
    val a11y = LocalAccessibilityManager.current
    val hideAfter = remember(a11y) { a11y?.calculateRecommendedTimeoutMillis(3500, containsIcons = true, containsText = true, containsControls = true) ?: 3500 }
    // With TalkBack exploring by touch, controls that vanish can't be found: they stay
    val exploring = remember { ctx.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    LaunchedEffect(Unit) {
        while (true) {
            pos = player.currentPosition
            buffered = player.bufferedPosition
            dur = player.duration.coerceAtLeast(0)
            delay(250)
        }
    }
    LaunchedEffect(shown, p.isPlaying, scrub, pinned, touches, p.frames) {
        if (shown && !pinned && p.isPlaying && scrub == null && !p.frames && !exploring) { delay(hideAfter); onShown(false) }
    }
    LaunchedEffect(hint) { if (hint != null) { delay(900); hint = null } }
    LaunchedEffect(ripple) { if (ripple != null) { delay(700); ripple = null } }
    LaunchedEffect(unlockShown) { if (unlockShown) { delay(3000); unlockShown = false } }
    var skippedLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(p.skipped) {
        val skipped = p.skipped
        if (skipped == null) { // Undo, or a new video
            skippedLabel = null
            return@LaunchedEffect
        }
        val (s, at) = skipped
        if (System.currentTimeMillis() - at > 3000) return@LaunchedEffect
        skippedLabel = "Skipped: ${SB_CATEGORIES[s.category]?.label ?: s.category}"
        delay(4000)
        skippedLabel = null
    }
    fun seekBy(sec: Int, pill: Boolean = true) {
        player.seekTo((player.currentPosition + sec * 1000L).coerceIn(0, dur.coerceAtLeast(0)))
        if (pill) hint = if (sec > 0) "+$sec s" else "−${-sec} s"
    }
    // Pausing always works; playing is off while the car moves (CarState). After the end, it plays from the start.
    fun togglePlay() {
        if (player.isPlaying) player.pause()
        else if (!p.driving) {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }
    fun playHint() { hint = if (player.playWhenReady) "Playing" else "Paused" }
    fun upNext() { if (p.queue.isNotEmpty() || p.current?.relatedItems?.isNotEmpty() == true) onUpNext() else hint = "Nothing up next" }
    var playingBeforeTap by remember { mutableStateOf(false) }
    fun chapterJump(forward: Boolean) {
        val c = chapterTarget(p.chapters, player.currentPosition, forward)
        if (c != null) player.seekTo(c.startMs)
        hint = c?.title ?: if (p.chapters.isEmpty()) "No chapters" else if (forward) "Last chapter" else "First chapter"
    }
    // What a gesture does (Settings › Gestures & controls). dir: 1 up or a swipe left (forward), -1 down or right, 0 a tap.
    fun run(act: Act, dir: Int) {
        when (act) {
            Act.Play -> { playingBeforeTap = player.isPlaying; togglePlay(); playHint() }
            Act.Skip -> hint = if (dir >= 0) (if (p.next()) "Next video" else "Nothing up next") else (if (p.previous()) "Previous video" else "From the start")
            Act.Chapter -> chapterJump(dir >= 0)
            Act.Fullscreen -> when {
                dir < 0 -> onMinimize()
                dir > 0 && full -> upNext()
                else -> onFullscreen(!full)
            }
            Act.UpNext -> upNext()
            Act.Speed -> if (dir == 0) {
                p.boost(!p.boosted)
                hint = if (p.boosted) "2× speed" else "${speedText(p.speed)}×"
            } else {
                p.useSpeed(speedStep(p.speed, dir))
                hint = "${speedText(p.speed)}×"
            }
            Act.Close -> p.stop()
            Act.Levels, Act.None -> Unit
        }
    }
    val twoFinger: (Two) -> Unit = { g ->
        val prefs = App.prefs
        when (g) {
            Two.Apart, Two.Together -> { // the zoom is kept (Settings › the player's Zoom)
                prefs.zoom = if (g == Two.Apart) "fill" else "fit"
                hint = if (g == Two.Apart) "Zoomed to fill" else "Whole picture"
            }
            Two.Down -> run(prefs.act(Slot.TwoUpDown), -1)
            Two.Up -> run(prefs.act(Slot.TwoUpDown), 1)
            Two.Left -> run(prefs.act(Slot.TwoSide), 1)
            Two.Right -> run(prefs.act(Slot.TwoSide), -1)
            Two.Tap -> run(prefs.act(Slot.TwoTap), 0)
        }
    }
    // Two fingers double-tapped on a side: with the tap set to pause or play, the chapter before or after, like YouTube
    // (the first tap's pause is undone); otherwise just the tap's action again.
    val chapterSkip: (Int) -> Unit = { side ->
        val tap = App.prefs.act(Slot.TwoTap)
        if (tap == Act.Play) {
            if (playingBeforeTap) player.play() else player.pause()
            chapterJump(side > 0)
        } else run(tap, 0)
    }
    val chapters = p.chapters

    if (locked) {
        // Touch lock (fullscreen): taps only bring up the unlock button.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { unlockShown = true } }) {
            AnimatedVisibility(unlockShown, Modifier.align(Alignment.Center), enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassIcon(R.drawable.ic_lock_open, "Unlock", 64.dp) { onLock(false); onShown(true) }
                    Pill("Tap to unlock")
                }
            }
        }
        return
    }

    val hasNext = p.queue.isNotEmpty() || p.current?.relatedItems?.isNotEmpty() == true
    Box(
        Modifier.fillMaxSize()
            // Every touch counts the hiding again (Initial pass, nothing consumed)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) touches++ } } }
            .twoFingers(twoFinger, chapterSkip)
            .then(if (full) Modifier.swipeLevels(activity, { hint = it }, onExit = { onFullscreen(false) }, onUp = { run(App.prefs.act(Slot.SwipeUp), 1) }) else sheetDrag)
            .pointerInput(Unit) {
                // A sideways drag anywhere on the video scrubs (3 minutes across its width at most), with the preview.
                var span = 0f
                detectHorizontalDragGestures(
                    onDragStart = { span = minOf(dur, 180_000L).toFloat(); if (dur > 0) scrub = player.currentPosition },
                    onDragEnd = { scrub?.let { player.seekTo(it) }; scrub = null },
                    onDragCancel = { scrub = null },
                ) { change, dx ->
                    change.consume()
                    val from = scrub ?: return@detectHorizontalDragGestures
                    val to = (from + dx / size.width * span).toLong().coerceIn(0, dur)
                    if (crossesChapter(Playback.chapters, from, to)) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    scrub = to
                }
            }
            .videoTaps(
                onTap = { shownBeforeTap = shown; onShown(!shown) },
                onSeek = { side, run ->
                    if (run == 2) onShown(shownBeforeTap) // the first tap of a double-tap toggled the controls; undo that
                    seekBy(side * step, pill = false)
                    ripple = side to (if (run == 2 || ripple?.first != side) step else ripple!!.second + step)
                },
                onCenter = {
                    onShown(shownBeforeTap) // the first tap toggled the controls; undo that
                    run(App.prefs.act(Slot.DoubleTap), 0)
                },
                onHold = {
                    if (player.playWhenReady) { // also while it rebuffers for a moment
                        p.boost(true)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                },
                onRelease = { if (p.boosted) p.boost(false) },
            )
    ) {
        if (p.showStats && App.prefs.expert) StatsPanel(Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 64.dp))
        ripple?.let { (side, total) -> Ripple(side, total, Modifier.align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd)) }
        if (p.boosted) Row(
            Modifier.align(Alignment.TopCenter).padding(top = 16.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("2×", color = Color.White, style = MaterialTheme.typography.labelLarge)
            Icon(painterResource(R.drawable.ic_fast_forward_fill), null, Modifier.size(16.dp), tint = Color.White)
        } else hint?.let { Pill(it, Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) }
        if (p.driving) Pill("Video is off while the car is moving", Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
        AnimatedVisibility(skippedLabel != null && !visible, Modifier.align(Alignment.BottomStart).padding(12.dp), enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
            SkipPill(skippedLabel.orEmpty())
        }
        p.upNext?.let { UpNextCard(it, Modifier.align(Alignment.Center)) }
        AnimatedVisibility(visible && p.upNext == null, Modifier.fillMaxSize(), enter = fadeIn(Motion.enter(200)), exit = fadeOut(Motion.exit())) {
            // The scrim darkens over bright video (FrameColors), so the white controls stay readable.
            BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (pinned) 0f else .22f + .3f * luma))) {
                // A short video area (a phone upright) has no room for the prompt's own row: it joins the time row
                val inline = maxHeight < 320.dp
                val btn = App.prefs.buttons
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    if (!pinned) GlassIcon(R.drawable.ic_keyboard_arrow_down, if (full) "Exit fullscreen" else "Minimize") { if (full) onFullscreen(false) else onMinimize() }
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = Space.xs),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        if (full) Text(
                            p.current?.let { brandedTitle(it.id, it.name) } ?: p.local?.name.orEmpty(), Modifier.widthIn(max = 360.dp).padding(horizontal = Space.s),
                            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                        )
                        StateChips(onMenu)
                    }
                    // The buttons chosen in Settings › Gestures & controls; on and off show in their icons
                    if (Btn.Captions.name in btn && p.current?.let { p.subtitles(it).isNotEmpty() } == true) GlassIcon(
                        if (p.subtitle == null) R.drawable.ic_closed_caption_disabled else R.drawable.ic_closed_caption,
                        if (p.subtitle == null) "Captions are off. Turn them on" else "Captions are on. Turn them off",
                    ) { p.toggleCaptions() }
                    if (Btn.Speed.name in btn) GlassIcon(R.drawable.ic_speed, "Speed, ${speedText(p.speed)}×") { onMenu(Page.Speed) }
                    if (Btn.Repeat.name in btn) GlassIcon(repeatIcon(p.repeat), "Repeat: ${repeatLabel(p.repeat)}") {
                        p.useRepeat(nextRepeat(p.repeat))
                        hint = "Repeat: ${repeatLabel(p.repeat)}"
                    }
                    if (Btn.SoundOnly.name in btn && p.current != null) GlassIcon(R.drawable.ic_headphones, if (p.audioMode) "Sound only is on" else "Sound only", dim = !p.audioMode) { p.useAudioMode(!p.audioMode) }
                    if (full && Btn.Lock.name in btn) GlassIcon(R.drawable.ic_lock, "Lock the screen") { onLock(true); onShown(false) }
                    GlassIcon(R.drawable.ic_tune, "Player settings") { onMenu(Page.Main) }
                }
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(Space.l), verticalAlignment = Alignment.CenterVertically) {
                    if (Btn.Previous.name in btn) GlassIcon(R.drawable.ic_skip_previous, "Previous video") { hint = if (p.previous()) "Previous video" else "From the start" }
                    if (Btn.Seek.name in btn || p.frames) SeekButton(false, step, p.frames) { if (p.frames) p.stepFrame(-1) else seekBy(-step) }
                    GlassIcon(if (p.isPlaying) R.drawable.ic_pause_fill else R.drawable.ic_play_arrow_fill, if (p.isPlaying) "Pause" else "Play", 64.dp, enabled = p.isPlaying || !p.driving, onClick = ::togglePlay)
                    if (Btn.Seek.name in btn || p.frames) SeekButton(true, step, p.frames) { if (p.frames) p.stepFrame(1) else seekBy(step) }
                    if (Btn.Next.name in btn && hasNext) GlassIcon(R.drawable.ic_skip_next, "Next video") { p.next() }
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = Space.m)) {
                    val at = scrub ?: pos
                    // One prompt at a time, always in the same place, so a tap meant for one never lands on another
                    val peak = remember(p.heat) { p.heat?.let(::mostReplayed) }
                    val highlight = p.highlight
                    val prompt: @Composable () -> Unit = {
                        val showing = p.showing
                        when {
                            skippedLabel != null -> SkipPill(skippedLabel!!)
                            showing != null -> OverPill("Skip ${SB_CATEGORIES[showing.category]?.label ?: "this part"} ›", "Skip this part") { p.skipShowing() }
                            p.frames -> OverPill("Save frame", "Save this frame") { saveFrame(view) }
                            highlight != null && abs(highlight - at) > 5_000 -> OverPill("Jump to highlight", "Jump to the video's highlight") {
                                player.seekTo(highlight)
                                hint = "Highlight, ${clock(highlight / 1000)}"
                            }
                            peak != null && abs(peak - at) > 10_000 -> OverPill("Most replayed", "Jump to the most replayed part") {
                                player.seekTo(peak)
                                hint = "Most replayed, ${clock(peak / 1000)}"
                            }
                        }
                    }
                    if (!inline) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { prompt() }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        if (player.isCurrentMediaItemLive) {
                            // A live stream: how far behind live it is, and a tap back to live
                            val behind = player.behindLive()
                            OverPill(if (behind < 10_000) "● LIVE" else "LIVE · −${clock(behind / 1000)}", "Go to live") { player.seekToDefaultPosition() }
                        } else Pill("${clock(at / 1000)} / ${clock(dur / 1000)}", style = MaterialTheme.typography.labelLarge.merge(Tabular))
                        chapterAt(chapters, at)?.let { c -> OverPill("${c.title} ›", "Chapters", Modifier.weight(1f, fill = false), onChapters) }
                        Spacer(Modifier.weight(1f))
                        if (inline) prompt()
                        if (!pinned && Btn.Pip.name in btn) GlassIcon(R.drawable.ic_picture_in_picture_alt, "Picture in picture", onClick = onPip)
                        if (!pinned && Btn.Fullscreen.name in btn) GlassIcon(if (full) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen, if (full) "Exit fullscreen" else "Fullscreen") { onFullscreen(!full) }
                    }
                    SeekBar(
                        pos, dur, buffered, p.segments, chapters, onScrub = { at, rate -> scrub = at; scrubRate = rate }, onSeek = { player.seekTo(it) },
                        accent = MaterialTheme.colorScheme.overVideo, heat = p.heat, part = p.part, highlight = highlight,
                    )
                    // Fullscreen: the actions without leaving it
                    val info = p.current
                    if (full && info != null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        OverPill("Comments", "Open the comments", onClick = a.comments)
                        OverPill("Up next", "Open Up next", onClick = onUpNext)
                        OverPill("Save", "Save to a playlist") { Sheets.saveTo = listOfNotNull(p.playing()) }
                        OverPill("Share", "Share") { Sheets.menu = shareMenu(info, player.currentPosition / 1000, ctx) }
                        OverPill("Download", "Download") { Sheets.download = info.url }
                    }
                }
            }
        }
        // The preview above the finger: storyboard frame, chapter and time; and the scrubbing speed.
        scrub?.let { at ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 64.dp)) {
                val w = 160.dp
                val x = (maxWidth - w) * (if (dur > 0) at.toFloat() / dur else 0f)
                Column(Modifier.align(Alignment.BottomStart).offset(x = x).width(w), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (scrubRate < 1f) Pill(if (scrubRate < .5f) "Quarter-speed scrubbing" else "Half-speed scrubbing", style = MaterialTheme.typography.labelSmall)
                    if (board != null) PreviewFrame(board, at, Modifier.padding(top = 4.dp).width(w).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black))
                    chapterAt(chapters, at)?.let { Text(it.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium) }
                    if (!visible) Pill(clock(at / 1000), style = MaterialTheme.typography.labelLarge.merge(Tabular))
                }
            }
        }
    }
}

/** "Skipped: Sponsor" with Undo, which goes back into the segment and plays it this time. */
@Composable
private fun SkipPill(text: String) {
    Row(
        Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .55f)).clickable(onClickLabel = "Undo the skip") { Playback.undoSkip() }
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
        Text("Undo", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.overVideo, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun StatsPanel(modifier: Modifier) {
    val p = Playback
    val s = p.stats
    var buffer by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            buffer = p.player.totalBufferedDuration
            delay(500)
        }
    }
    val v = s.video
    val a = s.audio
    val lines = listOf(
        "Video id" to "${p.current?.id ?: "–"} · client ${p.client.ifEmpty { "–" }}",
        "Resolution" to (v?.let { "${it.width}x${it.height}@${it.frameRate.roundToInt()}" } ?: "–"),
        "Codecs" to "${v?.codecs ?: "–"} / ${a?.codecs ?: "–"}",
        "Bitrate" to "${(v?.bitrate ?: 0) / 1000} / ${(a?.bitrate ?: 0) / 1000} kbps",
        "Decoder" to s.decoder.ifEmpty { "–" },
        "Dropped frames" to "${s.dropped}",
        "Bandwidth" to "${s.bandwidth / 1000} kbps",
        "Buffer" to "%.1f s".format(buffer / 1000f),
        "SponsorBlock" to "${p.segments.size} segments",
    )
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .7f)).padding(10.dp)) {
        lines.forEach { (k, value) ->
            Text("$k  $value", color = Color.White, style = MaterialTheme.typography.labelSmall.merge(Tabular))
        }
    }
}

@Composable
private fun MenuRow(icon: Int, title: String, value: String?, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = value?.let { { Text(it) } },
    leadingContent = { Icon(painterResource(icon), null) },
    modifier = Modifier.clickable(onClick = onClick),
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
)

@Composable
private fun SwitchMenuRow(icon: Int, title: String, value: String?, on: Boolean, set: (Boolean) -> Unit) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = value?.let { { Text(it) } },
    leadingContent = { Icon(painterResource(icon), null) },
    trailingContent = { Switch(on, null) },
    modifier = Modifier.clickable { set(!on) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
)

@Composable
private fun Choice(title: String, selected: Boolean, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(title) },
    trailingContent = if (selected) { { Icon(painterResource(R.drawable.ic_check), "Selected", tint = MaterialTheme.colorScheme.primary) } } else null,
    modifier = Modifier.clickable(onClick = onClick),
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
)

private fun sleepLabel(s: Sleep?): String = when (s) {
    null -> "Off"
    is Sleep.At -> "Pauses in ${(s.ms - System.currentTimeMillis()) / 60_000 + 1} min · shake for 10 more"
    Sleep.EndOfVideo -> "At the end of this video"
    Sleep.EndOfChapter -> "At the end of this chapter"
}

/** What a channel has remembered, in words: "1.5×, English captions". */
private fun memoLabel(m: Map<String, String>): String = m.mapNotNull { (k, v) ->
    when (k) {
        "speed" -> "$v×"
        "captions" -> if (v == "off") "no captions" else "${Locale.forLanguageTag(v).displayLanguage} captions"
        "audio" -> if (v == "true") "sound only" else "video"
        "silence" -> if (v == "true") "skips silence" else null
        else -> null
    }
}.joinToString(", ")

/** The player settings' pages; Back goes up to the first one, then closes. */
enum class Page(val title: String) {
    Main("Player settings"), Quality("Quality"), Speed("Speed"), Captions("Captions"), Translate("Translate what's said"),
    Audio("Audio track"), Sound("Sound"), Repeat("Repeat"), Sleep("Sleep timer"), Zoom("Zoom"),
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, Modifier.padding(start = Space.l, top = Space.m, bottom = Space.xs), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)

/** Speed with − and + at once (the sheet stays open); the row opens the choices. */
@Composable
private fun SpeedRow(go: (Page?) -> Unit) {
    val p = Playback
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = "More speeds") { go(Page.Speed) }.padding(start = Space.l, end = Space.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Icon(painterResource(R.drawable.ic_speed), null)
        Text("Speed", Modifier.weight(1f).padding(start = Space.s), style = MaterialTheme.typography.bodyLarge)
        IconButton({ p.useSpeed(speedStep(p.speed, -1)) }, enabled = p.speed > .25f) { Icon(painterResource(R.drawable.ic_remove), "Slower") }
        Text("${speedText(p.speed)}×", style = MaterialTheme.typography.labelLarge.merge(Tabular))
        IconButton({ p.useSpeed(speedStep(p.speed, 1)) }, enabled = p.speed < 4f) { Icon(painterResource(R.drawable.ic_add), "Faster") }
    }
}

private fun zoomLabel(z: String) = when (z) { "fill" -> "Fill"; "stretch" -> "Stretch"; else -> "Fit" }

/**
 * The player's settings. Each row shows its value. Picking a value or doing something closes the sheet, so the
 * video shows the result; switches and the speed's − and + keep it open.
 */
@Composable
private fun PlayerMenu(page: Page?, go: (Page?) -> Unit) {
    val p = Playback
    val info = p.current
    val view = LocalView.current
    GlassSheet(page != null, { go(null) }, title = page?.title, onBack = if (page != null && page != Page.Main) { { go(Page.Main) } } else null) {
        if (info == null && p.local == null) return@GlassSheet
        val subs = info?.let { p.captionChoices(it) }.orEmpty()
        val tracks = info?.let { audioTracks(it.audioStreams) }.orEmpty()
        val canTranslate = info != null && (subs.isNotEmpty() || Secrets.geminiKey.isNotBlank())
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            when (page) {
                Page.Main, null -> {
                    if (p.copy != null) MenuRow(
                        R.drawable.ic_download, "Playing your downloaded copy",
                        (if (p.copy!!.kind == "cut") "Without the sponsored parts. " else "") + if (Connectivity.online) "Tap to stream it instead" else "Offline",
                    ) { if (Connectivity.online) { go(null); p.streamInstead() } }
                    else if (info != null) MenuRow(
                        R.drawable.ic_hd, "Quality",
                        (if (p.height == 0) "Auto · " else "") + qualityLabel(p.playingHeight, p.playingFps) + if (p.dataSaver) " · mobile data" else "",
                    ) { go(Page.Quality) }
                    SpeedRow(go)
                    if (subs.isNotEmpty() || canTranslate) MenuRow(
                        R.drawable.ic_closed_caption, "Captions",
                        Translate.lang?.let { "Translated · ${languageName(it)}" } ?: subs.firstOrNull { p.subtitleKey(it) == p.subtitle }?.displayLanguageName ?: "Off",
                    ) { go(Page.Captions) }
                    if (tracks.size > 1 && p.copy == null) MenuRow(R.drawable.ic_music_note, "Audio track", p.playingAudio ?: "Original") { go(Page.Audio) }
                    SectionLabel("Repeat and timer")
                    MenuRow(repeatIcon(p.repeat), "Repeat", repeatLabel(p.repeat)) { go(Page.Repeat) }
                    if (p.queue.size >= 2 || p.shuffle) SwitchMenuRow(R.drawable.ic_shuffle, "Shuffle the queue", "${p.queue.size} videos queued", p.shuffle) { p.useShuffle(it) }
                    val part = p.part
                    MenuRow(
                        R.drawable.ic_laps, "Loop a part",
                        when {
                            part == null -> "Starts here; then tap “Set loop end” on the video"
                            part.first == part.last -> "From ${clock(part.first / 1000)}: tap to end it here"
                            else -> "${clock(part.first / 1000)}–${clock(part.last / 1000)}: tap to stop"
                        },
                    ) { p.markPart(); go(null) }
                    MenuRow(R.drawable.ic_bedtime, "Sleep timer", sleepLabel(p.sleep)) { go(Page.Sleep) }
                    info?.let { i -> Sync.nearby().forEach { peer -> MenuRow(R.drawable.ic_cast, "Play on ${peer.name}", "From ${clock(p.player.currentPosition / 1000)}") { go(null); Sync.playOn(peer, i.id, p.player.currentPosition, i.name) } } }
                    SectionLabel("Sound")
                    if (info != null && p.copy == null) SwitchMenuRow(R.drawable.ic_headphones, "Sound only", "Saves data; the picture stops", p.audioMode) { p.useAudioMode(it) }
                    SwitchMenuRow(R.drawable.ic_graphic_eq, "Skip silence", "Talks and podcasts go faster", p.skipSilence) { p.useSkipSilence(it) }
                    MenuRow(R.drawable.ic_volume_up, "Sound", soundLabel()) { go(Page.Sound) }
                    if (!p.audioMode) {
                        SectionLabel("Picture")
                        MenuRow(R.drawable.ic_aspect_ratio, "Zoom", zoomLabel(App.prefs.zoom)) { go(Page.Zoom) }
                        MenuRow(R.drawable.ic_slow_motion_video, "Frame by frame", "The seek buttons step one frame") { p.frames = true; p.player.pause(); go(null) }
                        MenuRow(R.drawable.ic_photo_camera, "Save frame", "This picture, in your gallery") { go(null); saveFrame(view) }
                    }
                    if (App.prefs.expert) SwitchMenuRow(R.drawable.ic_query_stats, "Stats for nerds", null, p.showStats) { p.showStats = it; go(null) }
                    p.remembered?.let { m ->
                        ListItem(
                            headlineContent = { Text("Remembered for ${info?.uploaderName}") },
                            supportingContent = { Text(memoLabel(m)) },
                            trailingContent = { TextButton({ p.forgetChannel() }) { Text("Forget") } },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
                Page.Quality -> if (info != null) {
                    Choice("Auto", p.height == 0) { p.useQuality(0); go(null) }
                    sizes(info.videoOnlyStreams, p::decodes).forEach { (h, fps) -> Choice(qualityLabel(h, fps), p.height == h) { p.useQuality(h); go(null) } }
                }
                Page.Speed -> {
                    FlowRow(Modifier.padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { v -> FilterChip(p.speed == v, onClick = { p.useSpeed(v) }, label = { Text("${speedText(v)}×") }) }
                    }
                    if (App.prefs.expert) {
                        Text("%.2f×".format(p.speed), Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                        Slider(p.speed, { p.useSpeed((it * 20).roundToInt() / 20f) }, Modifier.padding(horizontal = 20.dp), valueRange = .25f..4f)
                    }
                }
                Page.Captions -> {
                    Choice("Off", p.subtitle == null && Translate.lang == null) { p.pickSubtitle(null); go(null) }
                    subs.forEach { s ->
                        val key = p.subtitleKey(s)
                        Choice(s.displayLanguageName + if (s.isAutoGenerated) " (auto)" else "", p.subtitle == key) { p.pickSubtitle(key); go(null) }
                    }
                    if (canTranslate) MenuRow(R.drawable.ic_translate, "Translate what's said and sung", Translate.lang?.let { "${languageName(it)} · ${Translate.engine}" } ?: "Into your language") { go(Page.Translate) }
                }
                Page.Translate -> if (info != null) {
                    Text(
                        if (Secrets.geminiKey.isNotBlank()) "Gemini listens to the video and translates what's said or sung, even without captions. Gemini gets the video's link. " +
                            "Each line shows under the original, and the next videos follow in the same language."
                        else "Each line shows under the original, and the next videos follow in the same language. Uses the captions and Google Translate, so the captions are sent to Google. " +
                            "With a free Gemini API key (Settings › AI), Gemini listens to the video instead.",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Choice("Off", Translate.lang == null) { Translate.stop(); go(null) }
                    val last = App.prefs.translateTo.takeIf { it in TRANSLATE_LANGUAGES }
                    (listOfNotNull(last) + TRANSLATE_LANGUAGES.filter { it != last }.sortedBy(::languageName)).forEach { code ->
                        Choice(languageName(code), Translate.lang == code) { Translate.start(info, code); go(null) }
                    }
                }
                Page.Audio -> {
                    tracks.forEach { t -> Choice(t.name, p.playingAudio == t.name) { p.useAudio(t.id); go(null) } }
                    Text(
                        "The language you pick plays on other videos too when they have it; the original otherwise.",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Page.Sound -> SoundRows()
                Page.Repeat -> {
                    listOf(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE).forEach { m -> Choice(repeatLabel(m), p.repeat == m) { p.useRepeat(m); go(null) } }
                    if (p.queue.size >= 2 || p.shuffle) SwitchMenuRow(R.drawable.ic_shuffle, "Shuffle the queue", "${p.queue.size} videos queued", p.shuffle) { p.useShuffle(it) }
                }
                Page.Sleep -> {
                    p.sleepLeft()?.let { Text("${it.coerceAtLeast(0) / 60_000 + 1} min left", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleSmall) }
                    Choice("Off", p.sleep == null) { p.useSleep(null); go(null) }
                    listOf(15, 30, 45, 60).forEach { m -> Choice("$m minutes", false) { p.useSleep(Sleep.At(System.currentTimeMillis() + m * 60_000L)); go(null) } }
                    Choice("End of this video", p.sleep == Sleep.EndOfVideo) { p.useSleep(Sleep.EndOfVideo); go(null) }
                    if (p.chapters.isNotEmpty()) Choice("End of this chapter", p.sleep == Sleep.EndOfChapter) { p.useSleep(Sleep.EndOfChapter); go(null) }
                    Text(
                        "The sound fades out over the last 30 seconds. Shake the phone to add 10 minutes.",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Page.Zoom -> listOf("fit" to "Fit: the whole picture", "fill" to "Fill: the edges cropped", "stretch" to "Stretch").forEach { (k, label) ->
                    Choice(label, App.prefs.zoom == k) { App.prefs.zoom = k; go(null) }
                }
            }
        }
    }
}

/** The video's chapters, the one playing marked; a tap jumps there. */
@Composable
private fun ChapterList(modifier: Modifier = Modifier, onPick: () -> Unit) {
    val p = Playback
    val now = chapterAt(p.chapters, p.player.currentPosition)
    LazyColumn(modifier) {
        items(p.chapters) { c ->
            Row(
                Modifier.fillMaxWidth().clickable { p.player.seekTo(c.startMs); onPick() }
                    .background(if (c == now) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .5f) else Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    if (c.thumb != null) AsyncImage(c.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f)) {
                    Text(c.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(clock(c.startMs / 1000), style = MaterialTheme.typography.bodySmall.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ChapterSheet(visible: Boolean, onDismiss: () -> Unit) = GlassSheet(visible, onDismiss, title = "Chapters") {
    ChapterList(Modifier.fillMaxWidth().weight(1f, fill = false), onDismiss)
}

/**
 * A comment: pinned and the creator's marks (♥, a reply, their own name in a pill), then its text and likes. Signed
 * in, the thumb likes it and the account's own comments get ⋮ (Edit, Delete), from what YouTube's page offered
 * (`Comments.tokens`); `lit` marks the one a notification pointed at.
 */
@Composable
private fun Comment(
    c: CommentsInfoItem, openUrl: (String) -> Unit, reply: Boolean = false, lit: Boolean = false, text: String? = null,
    onReply: (() -> Unit)? = null, onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null,
) {
    val t = c.commentId?.let { Comments.tokens[it] }
    val scope = rememberCoroutineScope()
    var liked by remember(c.commentId, t) { mutableStateOf(t?.liked == true) }
    Row(
        Modifier.fillMaxWidth().background(if (lit) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent)
            .padding(start = if (reply) 60.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(c.uploaderAvatars.best(64), c.uploaderName, if (reply) 28.dp else 36.dp)
        Column(Modifier.weight(1f)) {
            if (c.isPinned) Text("📌 Pinned", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                val name = c.uploaderName + if (c.isUploaderVerified) " ✓" else ""
                if (c.isChannelOwner) Text(
                    name, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = Space.s),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
                ) else Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // NewPipe's date says "(edited)" itself; an edit made here adds it
                Text(listOfNotNull(c.textualUploadDate, "edited".takeIf { (c.isEdited || text != null) && c.textualUploadDate?.contains("edited") != true }).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Times like 2:31 seek in place, as in the description
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium)
            else Text(linkedHtml(c.commentText, openUrl), style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val likes = c.likeCount.coerceAtLeast(0) + (if (liked && t?.liked == false) 1 else if (!liked && t?.liked == true) -1 else 0)
                val tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                if (t?.like != null && t.unlike != null) IconButton({
                    val was = liked
                    liked = !was
                    scope.launch { runCatching { Session.commentAction(if (was) t.unlike else t.like) }.onFailure { liked = was; Snack.show("Couldn't like it: ${it.message}") } }
                }, Modifier.size(32.dp)) { Icon(painterResource(R.drawable.ic_thumb_up), if (liked) "Unlike" else "Like", Modifier.size(16.dp), tint = tint) }
                else if (likes > 0) Icon(painterResource(R.drawable.ic_thumb_up), null, Modifier.size(14.dp), tint = tint)
                if (likes > 0) Text(count(likes.toLong()), style = MaterialTheme.typography.labelSmall, color = tint)
                if (c.isHeartedByUploader) Text("  ♥ by the creator", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                if (c.hasCreatorReply()) Text("  · Creator replied", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (onReply != null) TextButton(onReply, contentPadding = PaddingValues(horizontal = Space.s)) { Text("Reply", style = MaterialTheme.typography.labelMedium) }
            }
        }
        if (t?.edit != null || t?.delete != null) MoreButton {
            Menu("Your comment", (text ?: c.commentText.content).let { android.text.Html.fromHtml(it, 0).toString() }.take(80), null, round = false, groups = listOf(listOfNotNull(
                onEdit?.takeIf { t.edit != null }?.let { ItemAction(R.drawable.ic_edit, "Edit", it) },
                onDelete?.takeIf { t.delete != null }?.let { ItemAction(R.drawable.ic_delete, "Delete", it) },
            )))
        }
    }
}

/**
 * The comments: Top or Newest first (YouTube's own sort), a search through the ones loaded (scrolling loads more),
 * and each with its replies on request (the sheet, and the wide player's pane). Signed in: posting, replying, and
 * editing or deleting the account's own. A notification's comment (`Comments.highlight`) comes first (YouTube's own
 * "highlighted comment"), with its replies open, scrolled to and marked; up to 15 pages are searched if it doesn't.
 */
@Composable
private fun CommentList(paged: Paged<CommentsInfoItem>, url: String, openUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    val replies = remember(url) { mutableStateMapOf<String, Paged<CommentsInfoItem>>() }
    val id = remember(url) { videoId(url) }
    var newest by remember(url) { mutableStateOf(false) }
    val newestPaged = remember(url) { id?.let { v -> Paged(newestCommentPages(url, v)) { it.commentId ?: it.hashCode() } } }
    val target = Comments.highlight?.takeIf { it.first == id }?.second
    val parent = target?.substringBefore('.')
    val litPaged = remember(url, parent) { if (id != null && parent != null) Paged(highlightedCommentPages(url, id, parent)) { it.commentId ?: it.hashCode() } else null }
    val list = if (newest && newestPaged != null) newestPaged else litPaged ?: paged
    var searching by remember(url) { mutableStateOf(false) }
    var q by remember(url) { mutableStateOf("") }
    // Posting: the comment answered (null = on the video) or edited, and what changed here, shown at once
    var to by remember(url) { mutableStateOf<CommentsInfoItem?>(null) }
    var editing by remember(url) { mutableStateOf<CommentsInfoItem?>(null) }
    var draftFor by remember(url) { mutableStateOf("") }
    val mine = remember(url) { mutableStateMapOf<String?, List<CommentsInfoItem>>() }
    val edited = remember(url) { mutableStateMapOf<String, String>() }
    val gone = remember(url) { mutableStateListOf<String>() }
    val shown = list.items.filter { it.commentId !in gone }
        .let { all -> if (q.isBlank()) all else all.filter { it.commentText.content.contains(q.trim(), true) || it.uploaderName.contains(q.trim(), true) } }
    val reply = { c: CommentsInfoItem, top: CommentsInfoItem -> editing = null; to = top; draftFor = if (c !== top) "@${c.uploaderName.removePrefix("@")} " else "" }
    val edit = { c: CommentsInfoItem -> to = null; editing = c; draftFor = edited[c.commentId] ?: android.text.Html.fromHtml(c.commentText.content, 0).toString().trim() }
    val delete = { c: CommentsInfoItem ->
        Sheets.menu = Menu("Delete your comment?", "It's gone from YouTube for good", null, round = false, groups = listOf(listOf(
            ItemAction(R.drawable.ic_delete, "Delete") {
                val action = Comments.tokens[c.commentId]?.delete
                if (action != null) App.scope.launch {
                    runCatching { Session.commentAction(action) }
                        .onSuccess { c.commentId?.let { gone += it }; mine.keys.toList().forEach { k -> mine[k] = mine[k].orEmpty().filter { it !== c } }; Snack.show("Comment deleted") }
                        .onFailure { Snack.show("Couldn't delete it: ${it.message}") }
                }
            },
        )))
    }
    @Composable
    fun One(c: CommentsInfoItem, isReply: Boolean, top: CommentsInfoItem?) = Comment(
        c, openUrl, reply = isReply, lit = target != null && target == c.commentId, text = c.commentId?.let { edited[it] },
        onReply = top?.let { { reply(c, it) } }, onEdit = { edit(c) }, onDelete = { delete(c) },
    )
    // A notification's comment: find its thread, open the replies, scroll there
    val state = rememberLazyListState()
    var pages by remember(url, target) { mutableIntStateOf(0) }
    var reached by remember(url, target) { mutableStateOf(false) }
    LaunchedEffect(target, list.items.size, list.loading) {
        if (target == null || reached || list.loading) return@LaunchedEffect
        val at = shown.indexOfFirst { it.commentId == parent }
        if (at < 0) {
            if (!list.done && pages++ < 15) list.more() else { Snack.show("Couldn't find that comment"); Comments.highlight = null }
            return@LaunchedEffect
        }
        val c = shown[at]
        if (target != parent && c.replies != null && replies[parent] == null) replies[parent!!] = Paged(commentPages(url, c.replies)) { it.commentId ?: it.hashCode() }.also { it.more() }
        reached = true
        state.animateScrollToItem(1 + (if (searching) 1 else 0) + mine[null].orEmpty().size + at)
    }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f, fill = false), state) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.l), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    FilterChip(!newest, { newest = false }, { Text("Top") })
                    if (newestPaged != null) FilterChip(newest, { newest = true }, { Text("Newest") })
                    Spacer(Modifier.weight(1f))
                    IconButton({ searching = !searching; if (!searching) q = "" }) { Icon(painterResource(R.drawable.ic_search), if (searching) "Stop searching" else "Search the comments") }
                }
            }
            if (searching) item {
                SearchField(q, { q = it }, "Search the comments")
                if (q.isNotBlank()) Text(
                    "In the ${list.items.size} loaded so far; scroll for more", Modifier.padding(horizontal = Space.l),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(mine[null].orEmpty(), key = { "mine" + it.hashCode() }) { One(it, false, null) }
            items(shown, key = { it.commentId ?: it.hashCode() }) { c ->
                Column {
                    One(c, false, c)
                    val r = replies[c.commentId]
                    r?.items?.filter { it.commentId !in gone }?.forEach { One(it, true, c) }
                    mine[c.commentId]?.forEach { One(it, true, null) }
                    if (c.replies != null && (r == null || (!r.done && !r.loading))) TextButton(
                        onClick = { (r ?: Paged(commentPages(url, c.replies)) { it.commentId ?: it.hashCode() }.also { replies[c.commentId] = it }).more() },
                        modifier = Modifier.padding(start = 52.dp),
                    ) { Text(if (r == null) (if (c.replyCount > 0) "${c.replyCount} replies" else "Replies") else "More replies") }
                }
            }
            item { Footer(list, "No comments") }
        }
        if (id != null) CommentBox(id, to, editing, draftFor, { to = null; editing = null }) { text, made ->
            val e = editing
            if (e != null) e.commentId?.let { edited[it] = text }
            else {
                val key = to?.commentId
                mine[key] = mine[key].orEmpty() + myComment(url, text, made)
            }
            to = null
            editing = null
        }
    }
}

/** What the account just posted (`id`: YouTube's id for it, when it said), shown until the comments load again. */
private fun myComment(url: String, text: String, id: String?) = CommentsInfoItem(YT.serviceId, url, Session.name ?: "You").apply {
    commentId = id
    uploaderName = Session.name ?: "You"
    uploaderAvatars = listOfNotNull(Session.avatar?.let { Image(it, 64, 64, Image.ResolutionLevel.LOW) })
    commentText = Description(android.text.Html.escapeHtml(text).replace("\n", "<br>"), Description.HTML)
    textualUploadDate = "just now"
}

/**
 * "Add a comment…" under the comments, "Reply to <name>" once a comment's Reply is tapped (`to`), or the account's
 * own comment being edited (`editing`), posted as the signed-in account; signed out it leads to Sign in.
 */
@Composable
private fun CommentBox(
    videoId: String, to: CommentsInfoItem?, editing: CommentsInfoItem?, start: String, onCancel: () -> Unit, onDone: (String, String?) -> Unit,
) {
    if (!Session.signedIn) {
        TextButton({ nav.push(Screen.SignIn) }, Modifier.fillMaxWidth().padding(horizontal = Space.l)) { Text("Sign in to comment") }
        return
    }
    val scope = rememberCoroutineScope()
    var text by remember(to, editing, start) { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    var sending by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(to, editing) { if (to != null || editing != null) focus.requestFocus() }
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
        if (to != null || editing != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (editing != null) "Editing your comment" else "Replying to ${to?.uploaderName}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onCancel) { Icon(painterResource(R.drawable.ic_close), if (editing != null) "Cancel editing" else "Cancel reply") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Avatar(Session.avatar, Session.name ?: "You", 32.dp)
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f).focusRequester(focus), enabled = !sending, maxLines = 5,
                placeholder = { Text(if (to != null) "Add a reply…" else "Add a comment…") }, shape = MaterialTheme.shapes.extraLarge,
            )
            IconButton(
                {
                    val t = text.text.trim()
                    sending = true
                    scope.launch {
                        runCatching {
                            val tokens = editing?.commentId?.let { Comments.tokens[it] }
                            if (editing != null) { Session.editComment(tokens ?: throw IOException("YouTube didn't offer editing this comment here"), t); null }
                            else Session.comment(videoId, t, to?.commentId)?.first
                        }
                            .onSuccess { made -> onDone(t, made); text = TextFieldValue(); Snack.show(if (editing != null) "Comment edited" else if (to != null) "Reply posted" else "Comment posted") }
                            .onFailure { Snack.show("Couldn't ${if (editing != null) "save" else "post"}: ${it.message}") }
                        sending = false
                    }
                },
                enabled = text.text.isNotBlank() && !sending,
            ) { Icon(painterResource(R.drawable.ic_send), if (editing != null) "Save comment" else if (to != null) "Post reply" else "Post comment") }
        }
    }
}

@Composable
private fun CommentsSheet(paged: Paged<CommentsInfoItem>, url: String, visible: Boolean, openUrl: (String) -> Unit, onDismiss: () -> Unit) =
    GlassSheet(visible, onDismiss, title = "Comments") {
        if (visible) CommentList(paged, url, openUrl, Modifier.fillMaxWidth().weight(1f, fill = false))
    }
/**
 * The glass bar above the tabs while the player is collapsed, with the video playing in it (`live`). Swipe it up or
 * tap it to open, down to close (Undo brings it back); sideways skips or closes (Settings › Gestures).
 */
@Composable
fun MiniPlayer(modifier: Modifier, live: Boolean, onOpen: () -> Unit) {
    val p = Playback
    val title = p.current?.let { brandedTitle(it.id, it.name) } ?: p.preview?.let { titleOf(it) } ?: p.local?.name ?: return
    val thumb = p.current?.thumbnails?.best() ?: p.preview?.thumbnails?.best()
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val d = p.player.duration
            progress = if (d > 0) p.player.currentPosition.toFloat() / d else 0f
            delay(500)
        }
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 8.dp)
            .onGloballyPositioned { width = it.size.width.toFloat().coerceAtLeast(1f) }
            .offset { IntOffset(dx.value.roundToInt(), 0) }
            .graphicsLayer { alpha = 1f - (abs(dx.value) / width).coerceIn(0f, 1f) }
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { tracker.resetTracking(); total = 0f },
                    onDragEnd = {
                        val v = tracker.calculateVelocity().x
                        scope.launch {
                            val act = App.prefs.act(Slot.MiniSide)
                            if (act != Act.None && (abs(dx.value) > width * .35f || abs(v) > 1500f)) {
                                val right = (if (abs(v) > 1500f) v else dx.value) > 0
                                dx.animateTo(if (right) width else -width, tween(180))
                                if (act == Act.Close) p.stop()
                                else {
                                    // Like YouTube Music: left plays the next video, right the one before; it slides back in from the other side.
                                    if (right) p.previous() else if (!p.next()) Snack.show("Nothing up next")
                                    dx.snapTo(if (right) -width else width)
                                }
                            }
                            dx.animateTo(0f, Motion.gesture)
                        }
                    },
                    onDragCancel = { scope.launch { dx.animateTo(0f, Motion.gesture) } },
                ) { change, d ->
                    change.consume()
                    total += d
                    tracker.addPosition(change.uptimeMillis, Offset(total, 0f))
                    scope.launch { dx.snapTo(dx.value + d) }
                }
            }
            .clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClickLabel = "Open player", onClick = onOpen),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                // The video itself, while the big player is away (one view at a time can show it), else its picture
                if (live && !p.audioMode && p.videoSize.width > 0) Video("fill")
                else if (thumb != null) AsyncImage(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(painterResource(R.drawable.ic_music_note), null, tint = Color.White.copy(alpha = .7f))
            }
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(
                    p.current?.uploaderName ?: p.preview?.uploaderName ?: if (p.local != null) "Saved file" else "",
                    maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton({ if (p.isPlaying) p.player.pause() else p.player.play() }, enabled = p.isPlaying || !p.driving) {
                Icon(painterResource(if (p.isPlaying) R.drawable.ic_pause_fill else R.drawable.ic_play_arrow_fill), if (p.isPlaying) "Pause" else "Play")
            }
            IconButton({ p.stop() }) { Icon(painterResource(R.drawable.ic_close), "Close player") }
        }
        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().height(2.dp), drawStopIndicator = {}, gapSize = 0.dp)
    }
}

fun repeatLabel(mode: Int) = when (mode) {
    Player.REPEAT_MODE_ALL -> "The queue"
    Player.REPEAT_MODE_ONE -> "This video"
    else -> "Off"
}

private fun soundLabel(): String {
    val p = App.prefs
    return listOfNotNull(p.eqPreset.ifEmpty { null }, "+${p.boostDb} dB".takeIf { p.boostDb > 0 }, "stable".takeIf { p.stableVolume }).joinToString(" · ").ifEmpty { "Equalizer, boost, stable volume" }
}

/**
 * Shorts, one screen each: swipe up for the next. The one on screen plays on repeat, a tap pauses it; Back leaves it
 * playing in the mini player. Only the settled page shows the video (one video view at a time); the others their picture.
 */
@Composable
fun ShortsScreen(s: Screen.Shorts, padding: PaddingValues) {
    val p = Playback
    val ctx = LocalContext.current
    val pager = rememberPagerState(s.start) { s.items.size }
    val before = remember { p.repeat }
    DisposableEffect(Unit) { onDispose { if (p.repeat == Player.REPEAT_MODE_ONE) p.useRepeat(before) } }
    LaunchedEffect(pager.settledPage) {
        val i = s.items[pager.settledPage]
        p.open(i.url, i)
        p.useRepeat(Player.REPEAT_MODE_ONE) // after open, which ends "repeat this one" for the one before
        s.items.getOrNull(pager.settledPage + 1)?.let { Prefetch.warm(it.url) }
    }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val d = p.player.duration
            progress = if (d > 0) p.player.currentPosition.toFloat() / d else 0f
            delay(250)
        }
    }
    VerticalPager(pager, Modifier.fillMaxSize().background(Color.Black).padding(padding), beyondViewportPageCount = 0, key = { s.items[it].url }) { page ->
        val i = s.items[page]
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxHeight().aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                    .clickable(onClickLabel = "Play or pause") { if (p.isPlaying) p.player.pause() else p.player.play() },
            ) {
                if (page == pager.settledPage) Video("fill")
                else AsyncImage(i.thumbnails.best(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f))))
                        .padding(start = Space.m, end = Space.xs, top = Space.xl, bottom = Space.s),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                            ChannelAvatar(i)
                            Text(i.uploaderName.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            SubscribeButton(channelOf(i)?.let { Sub(it, i.uploaderName.orEmpty(), i.uploaderAvatars.best(88)) })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(titleOf(i), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            IconButton({ Sheets.menu = videoMenu(i, ctx) }) { Icon(painterResource(R.drawable.ic_more_vert), "More actions") }
                        }
                    }
                    if (page == pager.settledPage) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().height(2.dp), color = Color.White, trackColor = Color.White.copy(alpha = .3f), drawStopIndicator = {}, gapSize = 0.dp)
                }
            }
        }
    }
}

/**
 * The cut's window: the real video on a player of its own, so it works for any video, and the app's player keeps its
 * place (paused here, back on when the window goes). It loops the chosen part; moving an end jumps there, or to the last
 * 3 s before the end. While a seek loads, the storyboard shows the frame at once.
 */
@Composable
fun CutPreview(info: StreamInfo, range: LongRange, onStart: (Long) -> Unit, onEnd: (Long) -> Unit) {
    val ctx = LocalContext.current
    val board = remember(info.id) { storyboard(info) }
    val source = remember(info.id) { runCatching { Playback.previewSource(info) }.onFailure { Log.w("Atube", "no preview", it) }.getOrNull() }
    val preview = remember(info.id) {
        ExoPlayer.Builder(ctx)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply { trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setTrackTypeDisabled(C.TRACK_TYPE_IMAGE, true).build() }
    }
    var pos by remember(info.id) { mutableLongStateOf(range.first) }
    var target by remember(info.id) { mutableLongStateOf(range.first) }
    var moving by remember(info.id) { mutableStateOf(false) }
    var loading by remember(info.id) { mutableStateOf(source != null) }
    var playing by remember(info.id) { mutableStateOf(false) }
    var failed by remember(info.id) { mutableStateOf(source == null) }
    var seen by remember(info.id) { mutableStateOf(range) }
    val part by rememberUpdatedState(range)
    DisposableEffect(preview) {
        val main = Playback.player
        val resume = main.playWhenReady
        // Watching this video already: the window starts where you are
        val here = main.currentPosition.takeIf { Playback.current?.id == info.id && it in range } ?: range.first
        main.pause()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { loading = state == Player.STATE_BUFFERING }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(error: PlaybackException) { Log.w("Atube", "preview failed", error); failed = true; loading = false }
        }
        preview.addListener(listener)
        pos = here
        target = here
        source?.let { preview.setMediaSource(it, here); preview.prepare(); preview.play() }
        onDispose {
            preview.removeListener(listener)
            preview.release()
            if (resume && !Playback.driving) main.play()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.pause() } // no sound from a window nobody sees
    LaunchedEffect(preview) {
        while (true) {
            pos = preview.currentPosition
            if (preview.playWhenReady) loopBack(part, pos)?.let { preview.seekTo(it) }
            delay(200)
        }
    }
    LaunchedEffect(range) {
        if (range == seen) return@LaunchedEffect
        val to = if (range.first != seen.first) range.first else maxOf(range.first, range.last - 3000)
        seen = range
        target = to
        moving = true
        delay(150) // a finger still sliding starts this again
        if (abs(to - preview.currentPosition) > 500) preview.seekTo(to) // "Set start" at this very moment needs no jump
        pos = to
        moving = false
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(Color.Black).focusRing()
                .clickable(enabled = !failed, onClickLabel = "Play or pause") { if (preview.playWhenReady) preview.pause() else preview.play() },
            contentAlignment = Alignment.Center,
        ) {
            if (source != null) ContentFrame(preview, Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit, shutter = { Box(Modifier.fillMaxSize().background(Color.Black)) })
            if (board != null && (moving || loading || failed)) PreviewFrame(board, target, Modifier.fillMaxSize())
            when {
                failed -> Text("Preview isn't available", Modifier.background(Color.Black.copy(alpha = .6f), MaterialTheme.shapes.small).padding(horizontal = Space.s, vertical = Space.xs), color = Color.White, style = MaterialTheme.typography.bodySmall)
                loading -> CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 3.dp)
                !playing -> Icon(painterResource(R.drawable.ic_play_arrow_fill), "Play", Modifier.size(48.dp).background(Color.Black.copy(alpha = .5f), CircleShape).padding(Space.s), tint = Color.White)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ onStart(pos) }, Modifier.weight(1f), enabled = !failed) { Text("Set start", maxLines = 1) }
            Text(clock(pos / 1000), Modifier.widthIn(min = 64.dp), textAlign = TextAlign.Center, maxLines = 1, style = MaterialTheme.typography.titleSmall)
            TextButton({ onEnd(pos) }, Modifier.weight(1f), enabled = !failed) { Text("Set end", maxLines = 1) }
        }
    }
}
