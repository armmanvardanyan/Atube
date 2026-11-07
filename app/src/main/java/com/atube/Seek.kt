package com.atube

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawBehind
import com.grack.nanojson.JsonObject
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import org.schabi.newpipe.extractor.stream.Frameset
import org.schabi.newpipe.extractor.stream.StreamInfo
import kotlin.math.abs

// ---- chapters (pure, unit-tested) ---------------------------------------------------------------

/** A chapter from the video's description. */
data class Chapter(val title: String, val startMs: Long, val thumb: String?)

fun chapters(info: StreamInfo?): List<Chapter> =
    info?.streamSegments.orEmpty().map { Chapter(it.title, it.startTimeSeconds * 1000L, it.previewUrl) }.sortedBy { it.startMs }

fun chapterAt(chs: List<Chapter>, ms: Long): Chapter? = chs.lastOrNull { it.startMs <= ms }

/** Where the chapter playing at `ms` ends: the next one's start, else the end of the video. */
fun chapterEnd(chs: List<Chapter>, ms: Long, durationMs: Long): Long = chs.firstOrNull { it.startMs > ms }?.startMs ?: durationMs

/**
 * A two-finger double-tap's chapter jump, like YouTube's: forward, the next chapter's start; back, the start of this
 * chapter when 3 s or more into it, else of the one before. Null when there's no chapter that way.
 */
fun chapterTarget(chs: List<Chapter>, ms: Long, forward: Boolean): Chapter? {
    if (forward) return chs.firstOrNull { it.startMs > ms }
    val i = chs.indexOfLast { it.startMs <= ms }
    if (i < 0) return null
    return if (ms - chs[i].startMs >= 3000) chs[i] else chs.getOrNull(i - 1)
}

/** Whether moving from `a` to `b` (either way) passes a chapter start: a haptic tick while scrubbing. */
fun crossesChapter(chs: List<Chapter>, a: Long, b: Long): Boolean = chs.any { it.startMs > 0 && it.startMs > minOf(a, b) && it.startMs <= maxOf(a, b) }

/** Fine scrubbing: the farther the finger moves up off the bar (dp), the slower the position follows it. */
fun scrubSpeed(awayDp: Float): Float = when {
    awayDp < 48f -> 1f
    awayDp < 120f -> .5f
    else -> .25f
}

// ---- storyboard (the seek preview) -------------------------------------------------------------

/** The smallest storyboard at least 160 px wide; YouTube offers a few sizes. */
fun storyboard(info: StreamInfo?): Frameset? {
    val all = info?.previewFrames.orEmpty().filter { it.urls.isNotEmpty() && it.durationPerFrame > 0 }
    return all.filter { it.frameWidth >= 160 }.minByOrNull { it.frameWidth } ?: all.maxByOrNull { it.frameWidth }
}

/**
 * Where the frame for `ms` is: [sheet index, left, top, width, height]. Each sheet is a grid of frames,
 * row by row. Computed here rather than with Frameset.getFrameBoundsAt, which assumes square grids.
 */
fun frameRect(perRow: Int, perColumn: Int, width: Int, height: Int, msPerFrame: Int, total: Int, ms: Long): IntArray {
    val perSheet = (perRow * perColumn).coerceAtLeast(1)
    val n = (ms / msPerFrame.coerceAtLeast(1)).toInt().coerceIn(0, (total - 1).coerceAtLeast(0))
    val r = n % perSheet
    return intArrayOf(n / perSheet, r % perRow.coerceAtLeast(1) * width, r / perRow.coerceAtLeast(1) * height, width, height)
}

private val sheets = object : LinkedHashMap<String, ImageBitmap>(8, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 8
}

/** The storyboard frame at `ms`, cut out of YouTube's sprite sheet. */
@Composable
fun PreviewFrame(fs: Frameset, ms: Long, modifier: Modifier) {
    val r = frameRect(fs.framesPerPageX, fs.framesPerPageY, fs.frameWidth, fs.frameHeight, fs.durationPerFrame, fs.totalCount, ms)
    val url = fs.urls.getOrNull(r[0]) ?: fs.urls.last()
    val ctx = LocalContext.current
    var sheet by remember(url) { mutableStateOf(sheets[url]) }
    LaunchedEffect(url) {
        if (sheet != null) return@LaunchedEffect
        val req = ImageRequest.Builder(ctx).data(url).allowHardware(false).build()
        sheet = (SingletonImageLoader.get(ctx).execute(req) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()?.also { sheets[url] = it }
    }
    Canvas(modifier) {
        val img = sheet ?: return@Canvas
        val w = r[3].coerceAtMost(img.width - r[1])
        val h = r[4].coerceAtMost(img.height - r[2])
        if (w > 0 && h > 0) drawImage(img, IntOffset(r[1], r[2]), IntSize(w, h), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
    }
}

// ---- most replayed and A-B loop ------------------------------------------------------------------

/** One part of YouTube's "most replayed" graph: how much it's watched, 0..1. */
class Heat(val startMs: Long, val durMs: Long, val value: Float)

/** The graph (about 100 parts) and the moments YouTube marks as most replayed. */
class Heatmap(val markers: List<Heat>, val peaks: List<Long>)

/**
 * The heat graph in a `next` response: frameworkUpdates…macroMarkersListEntity.markersList of type
 * MARKER_TYPE_HEATMAP, the place yt-dlp reads it from. Its millis come as strings. Null when the video has none.
 */
fun parseHeatmap(root: JsonObject): Heatmap? {
    fun num(o: JsonObject, k: String) = o.get(k)?.toString()?.toDoubleOrNull()
    for (m in root.getObject("frameworkUpdates").getObject("entityBatchUpdate").getArray("mutations")) {
        val list = (m as? JsonObject)?.getObject("payload")?.getObject("macroMarkersListEntity")?.getObject("markersList") ?: continue
        if (list.getString("markerType") != "MARKER_TYPE_HEATMAP") continue
        val markers = list.getArray("markers").mapNotNull { o ->
            if (o !is JsonObject) return@mapNotNull null
            val start = num(o, "startMillis") ?: return@mapNotNull null
            val dur = num(o, "durationMillis") ?: return@mapNotNull null
            Heat(start.toLong(), dur.toLong(), (num(o, "intensityScoreNormalized") ?: return@mapNotNull null).toFloat())
        }
        if (markers.isEmpty()) continue
        val peaks = list.getObject("markersDecoration").getArray("timedMarkerDecorations").mapNotNull { (it as? JsonObject)?.let { o -> num(o, "decorationTimeMillis")?.toLong() } }
        return Heatmap(markers, peaks)
    }
    return null
}

/**
 * Where "Most replayed" jumps: the marked moment watched most. ponytail: the first 5 % is left out by hand, since
 * people restarting a video mark its start (seen on Rick Astley).
 */
fun mostReplayed(h: Heatmap): Long? {
    val end = h.markers.maxOf { it.startMs + it.durMs }
    fun at(ms: Long) = h.markers.firstOrNull { ms >= it.startMs && ms < it.startMs + it.durMs }?.value ?: 0f
    return h.peaks.filter { it > end / 20 }.maxByOrNull(::at)
}

/** Loop a part (A-B): the first tap sets its start, the next its end (a second apart at least, either way), the third ends it. */
fun nextPart(part: LongRange?, pos: Long): LongRange? = when {
    part == null -> pos..pos
    part.first == part.last -> if (abs(pos - part.first) >= 1000) minOf(pos, part.first)..maxOf(pos, part.first) else part
    else -> null
}

/** Where looping a part goes back to: its start, once the position has reached its end. */
fun loopBack(part: LongRange?, pos: Long): Long? = part?.takeIf { it.first < it.last && pos >= it.last }?.first

// ---- the seek bar ------------------------------------------------------------------------------

/**
 * A touch jumps to that spot; then the position follows the finger, at half or a quarter of the speed as the
 * finger moves up off the bar (fine scrubbing). A tick marks each chapter start passed, and the position snaps to
 * where it was when the drag began, so it is easy to go back there. `onScrub` reports the position and speed
 * while a finger is down (null when lifted). Chapters show as gaps in the track; SponsorBlock segments in color.
 * `accent` colors the played part and the thumb (the theme's, over video; the car keeps white). While scrubbing, the
 * most-replayed graph (`heat`) rises above the bar, like YouTube's. A loop's part shows as a band (a tick while it
 * has only its start).
 */
@Composable
fun SeekBar(
    posMs: Long, durMs: Long, bufferedMs: Long, segments: List<Segment>, chapters: List<Chapter>,
    onScrub: (Long?, Float) -> Unit, onSeek: (Long) -> Unit, modifier: Modifier = Modifier, accent: Color = Color.White,
    heat: Heatmap? = null, part: LongRange? = null, highlight: Long? = null,
) {
    val haptic = LocalHapticFeedback.current
    // The detector outlives recompositions (a live stream's duration changes every few seconds), so it reads these.
    val pos by rememberUpdatedState(posMs)
    val dur by rememberUpdatedState(durMs)
    val chs by rememberUpdatedState(chapters)
    var scrub by remember { mutableStateOf<Long?>(null) }
    val shown = scrub ?: posMs
    Box(
        modifier.fillMaxWidth().height(48.dp)
            .drawBehind {
                // Above the bar, outside its bounds: the bar's own canvas is an offscreen layer, which would clip this
                if (scrub == null || heat == null || durMs <= 0) return@drawBehind
                val base = size.height / 2 - 6.dp.toPx()
                val tall = 28.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, base)
                    heat.markers.forEach { m -> lineTo(size.width * (m.startMs + m.durMs / 2f) / durMs, base - m.value * tall) }
                    lineTo(size.width, base)
                    close()
                }
                drawPath(path, Color.White.copy(alpha = .3f))
            }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..durMs.coerceAtLeast(1).toFloat())
                stateDescription = "${clock(shown / 1000)} of ${clock(durMs / 1000)}"
                setProgress { v -> onSeek(v.toLong()); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val durMs = dur
                    if (durMs <= 0) return@awaitEachGesture
                    down.consume()
                    val w = size.width.toFloat()
                    val from = pos
                    var value = (down.position.x / w * durMs).toLong().coerceIn(0, durMs)
                    var anchorX = down.position.x
                    var anchorValue = value
                    var speed = 1f
                    var snapped = false
                    scrub = value
                    onScrub(value, speed)
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        val s = scrubSpeed(((size.height / 2f - c.position.y).coerceAtLeast(0f)).toDp().value)
                        if (s != speed) { anchorX = c.position.x; anchorValue = value; speed = s }
                        var v = (anchorValue + (c.position.x - anchorX) / w * durMs * speed).toLong().coerceIn(0, durMs)
                        val snap = abs(v - from) < durMs / 100
                        if (snap) v = from
                        when {
                            snap && !snapped -> haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            crossesChapter(chs, value, v) -> haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                        snapped = snap
                        value = v
                        scrub = v
                        onScrub(v, speed)
                    }
                    scrub = null
                    onScrub(null, 1f)
                    onSeek(value)
                }
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(48.dp).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            val y = size.height / 2
            val thick = (if (scrub != null) 6.dp else 4.dp).toPx()
            val w = size.width
            fun line(from: Float, to: Float, c: Color, cap: StrokeCap = StrokeCap.Round) =
                drawLine(c, Offset(w * from.coerceIn(0f, 1f), y), Offset(w * to.coerceIn(0f, 1f), y), thick, cap)
            val d = durMs.coerceAtLeast(1).toFloat()
            val f = shown / d
            line(0f, 1f, Color.White.copy(alpha = .25f))
            line(0f, bufferedMs / d, Color.White.copy(alpha = .45f))
            line(0f, f, accent)
            segments.forEach { s -> line(s.start / d, s.end / d, SB_CATEGORIES[s.category]?.color ?: Color.Green, StrokeCap.Butt) }
            part?.let { r ->
                if (r.first == r.last) drawRect(accent, Offset(w * r.first / d - 1.dp.toPx(), y - thick * 1.5f), Size(2.dp.toPx(), thick * 3))
                else drawRect(accent.copy(alpha = .4f), Offset(w * r.first / d, y - thick * 1.5f), Size(w * (r.last - r.first) / d, thick * 3))
            }
            // SponsorBlock's highlight: a small mark above the line
            highlight?.let { h -> drawCircle(SB_CATEGORIES["poi_highlight"]!!.color, 3.dp.toPx(), Offset(w * h / d, y - thick * 2)) }
            val gap = 2.dp.toPx()
            chapters.forEach { c ->
                if (c.startMs > 0) drawRect(Color.Black, Offset(w * c.startMs / d - gap / 2, y - thick), Size(gap, thick * 2), blendMode = BlendMode.Clear)
            }
            drawCircle(accent, (if (scrub != null) 9.dp else 7.dp).toPx(), Offset(w * f.coerceIn(0f, 1f), y))
        }
    }
}
