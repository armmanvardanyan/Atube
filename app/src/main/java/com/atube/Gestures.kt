package com.atube

import android.app.Activity
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Vertical swipes in fullscreen: brightness on the left third, volume on the right third (unless Settings turns
 * them off; the sides then act like the middle), and in the middle a swipe down leaves fullscreen and a swipe up
 * shows Up next.
 */
/** What a gesture can do (Settings › Gestures & controls). With a direction, forward is up or a swipe to the left. */
enum class Act(val label: String) {
    Play("Pause or play"), Skip("Next or previous video"), Chapter("Chapter after or before"), Fullscreen("Fullscreen or mini player"),
    UpNext("Up next"), Speed("Speed"), Close("Close it"), Levels("Brightness and volume"), None("Nothing"),
}

/** The gestures that can be set, each with what it does by default (Atube 0.7's behavior) and what it can do. */
enum class Slot(val title: String, val def: Act, val choices: List<Act>) {
    TwoTap("Two-finger tap", Act.Play, listOf(Act.Play, Act.Fullscreen, Act.UpNext, Act.Speed, Act.None)),
    TwoSide("Two fingers left or right", Act.Skip, listOf(Act.Skip, Act.Chapter, Act.None)),
    TwoUpDown("Two fingers up or down", Act.Fullscreen, listOf(Act.Fullscreen, Act.Speed, Act.None)),
    DoubleTap("Double-tap the middle", Act.Play, listOf(Act.Play, Act.Fullscreen, Act.UpNext, Act.None)),
    SwipeUp("Swipe up in fullscreen", Act.UpNext, listOf(Act.UpNext, Act.None)),
    Sides("Swipe the sides in fullscreen", Act.Levels, listOf(Act.Levels, Act.None)),
    MiniSide("Swipe the mini player sideways", Act.Skip, listOf(Act.Skip, Act.Close, Act.None)),
}

/** A gesture's setting before it was ever set: 0.7's switches carry over (two fingers off, no level swipes, mini player skips). */
fun slotDefault(s: Slot, twoFingers: Boolean, levelSwipes: Boolean, miniSwipe: String?): Act = when (s) {
    Slot.TwoTap, Slot.TwoSide, Slot.TwoUpDown -> if (twoFingers) s.def else Act.None
    Slot.Sides -> if (levelSwipes) s.def else Act.None
    // Skips since 0.13 (like music players); a "close" chosen in 0.7 stays
    Slot.MiniSide -> if (miniSwipe == "close") Act.Close else s.def
    else -> s.def
}

fun Modifier.swipeLevels(activity: Activity, show: (String) -> Unit, onExit: () -> Unit, onUp: () -> Unit): Modifier = pointerInput(Unit) {
    val audio = activity.getSystemService(AudioManager::class.java)
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    var zone = 0 // -1 brightness, 0 the middle, 1 volume
    var start = 0f
    var moved = 0f
    detectVerticalDragGestures(
        onDragStart = { o ->
            zone = when {
                App.prefs.act(Slot.Sides) != Act.Levels -> 0
                o.x < size.width / 3f -> -1
                o.x > size.width * 2 / 3f -> 1
                else -> 0
            }
            moved = 0f
            start = if (zone == 1) audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
            else activity.window.attributes.screenBrightness.takeIf { it >= 0 }
                ?: (Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)
        },
        onDragEnd = {
            if (zone == 0 && -moved * size.height > 64.dp.toPx()) onExit()
            else if (zone == 0 && moved * size.height > 64.dp.toPx()) onUp()
        },
    ) { change, dy ->
        change.consume()
        moved -= dy / size.height
        val v = (start + moved * 1.5f).coerceIn(0f, 1f)
        when (zone) {
            1 -> {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0)
                show("Volume ${(v * 100).roundToInt()}%")
            }
            -1 -> {
                activity.window.attributes = activity.window.attributes.apply { screenBrightness = v.coerceAtLeast(.01f) }
                show("Brightness ${(v * 100).roundToInt()}%")
            }
        }
    }
}

/**
 * Taps on the video. A tap calls `onTap` at once: unlike a double-tap detector, it doesn't wait 300 ms to rule out
 * a second tap. A quick second tap on the left or right side is a seek (`onSeek(side, run)`, run 2 for the first
 * seek), and each further quick tap on that side adds another; in the middle it's `onCenter` (pause or play).
 * Held: `onHold`, then `onRelease` when lifted.
 */
@Composable
fun Modifier.videoTaps(onTap: () -> Unit, onSeek: (side: Int, run: Int) -> Unit, onCenter: () -> Unit, onHold: () -> Unit, onRelease: () -> Unit): Modifier {
    // The detector lives across recompositions (pointerInput(Unit)), so it calls the latest callbacks through these.
    val tap by rememberUpdatedState(onTap)
    val seek by rememberUpdatedState(onSeek)
    val center by rememberUpdatedState(onCenter)
    val hold by rememberUpdatedState(onHold)
    val release by rememberUpdatedState(onRelease)
    return pointerInput(Unit) { taps(tap = { tap() }, seek = { a, b -> seek(a, b) }, center = { center() }, hold = { hold() }, release = { release() }) }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.taps(tap: () -> Unit, seek: (Int, Int) -> Unit, center: () -> Unit, hold: () -> Unit, release: () -> Unit) {
    var lastUp = 0L
    var lastSide = 0
    var run = 0
    awaitEachGesture {
        val down = awaitFirstDown()
        val side = when {
            down.position.x < size.width * .4f -> -1
            down.position.x > size.width * .6f -> 1
            else -> 0
        }
        var cancelled = false
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            waitForUpOrCancellation().also { if (it == null) cancelled = true }
        }
        if (cancelled) return@awaitEachGesture // a drag or a pinch took the gesture
        if (up == null) {
            hold()
            waitForUpOrCancellation()
            release()
            return@awaitEachGesture
        }
        up.consume()
        val t = up.uptimeMillis
        val window = if (run >= 2) 700 else viewConfiguration.doubleTapTimeoutMillis
        val quick = side == lastSide && t - lastUp < window
        run = if (quick && (side != 0 || run == 1)) run + 1 else 1
        lastUp = t
        lastSide = side
        when {
            run == 1 -> tap()
            side == 0 -> { center(); run = 0 } // a third quick tap in the middle starts over as a tap
            else -> seek(side, run)
        }
    }
}

/**
 * A shake: at least 4 readings above about 2.3 g within 0.6 s, then nothing for 1.5 s. Walking or a bump in bed
 * stays under it. ponytail: thresholds picked by hand; tune `threshold` if real shakes go unnoticed.
 */
class ShakeDetector(private val threshold: Float = 23f) {
    private val hits = ArrayDeque<Long>()
    private var last = Long.MIN_VALUE / 2

    /** Acceleration in m/s² (gravity included), time in ms; true when this reading completes a shake. */
    fun sample(x: Float, y: Float, z: Float, t: Long): Boolean {
        if (sqrt(x * x + y * y + z * z) > threshold) hits.addLast(t)
        while (hits.isNotEmpty() && t - hits.first() > 600) hits.removeFirst()
        if (hits.size < 4 || t - last < 1500) return false
        last = t
        hits.clear()
        return true
    }
}

/** The phone's tilt from OrientationEventListener: true sideways, false upright, null in between or flat. */
fun sideways(degrees: Int): Boolean? = when {
    degrees < 0 -> null
    degrees <= 30 || degrees >= 330 -> false
    degrees in 60..120 || degrees in 240..300 -> true
    else -> null
}

/**
 * Turning the phone sideways opens fullscreen and turning it upright again closes it, like YouTube. Leaving
 * fullscreen with the button while the phone is sideways keeps the screen upright until the phone is.
 */
class RotationRule {
    var portraitLock = false
        private set
    private var sideways = false
    private var seenSideways = false

    /** A new reading; returns true to enter fullscreen, false to leave it, null for nothing. */
    fun reading(side: Boolean?, fullscreen: Boolean): Boolean? {
        side ?: return null
        sideways = side
        if (!side) {
            portraitLock = false
            return if (fullscreen && seenSideways) false else null
        }
        if (fullscreen) {
            seenSideways = true
            return null
        }
        if (portraitLock) return null
        seenSideways = true
        return true
    }

    /** The user pressed fullscreen or its exit. */
    fun manual(fullscreen: Boolean) {
        if (fullscreen) seenSideways = sideways else portraitLock = sideways
    }
}

/** What two fingers did on the video. */
enum class Two { Apart, Together, Down, Up, Left, Right, Tap }

/**
 * Two fingers' gesture from each finger's travel while both were down (`a`, `b`), how much they spread (`zoom`) and
 * for how long (`ms`): a pinch first (apart or together); else a swipe, when both fingers went at least `far` the
 * same way along the main direction (a thumb resting on the screen while the other finger scrubs is no swipe);
 * else a tap, when both barely moved. Null for anything else, such as two fingers held still.
 */
fun twoFingerGesture(a: Offset, b: Offset, zoom: Float, ms: Long, far: Float, slop: Float): Two? {
    val sum = a + b
    val across = abs(sum.x) > abs(sum.y)
    fun along(o: Offset) = if (across) o.x else o.y
    return when {
        zoom > 1.15f -> Two.Apart
        zoom < .87f -> Two.Together
        abs(along(a)) >= far && abs(along(b)) >= far && along(a).sign == along(b).sign ->
            if (across) (if (sum.x < 0) Two.Left else Two.Right) else if (sum.y > 0) Two.Down else Two.Up
        a.getDistance() < slop && b.getDistance() < slop && ms < 300 -> Two.Tap
        else -> null
    }
}

/**
 * Two fingers on the video: a pinch, a swipe or a tap (`twoFingerGesture`). A second quick two-finger tap on the
 * same side is `onDoubleTap(side)` (-1 left, 1 right; YouTube's chapter skip) instead of another tap. It reads
 * events in the Initial pass and consumes them once a second finger is down, so two fingers never also tap, seek
 * or drag. A touch the system takes over (the back swipe, a three-finger screenshot) counts as nothing.
 */
@Composable
fun Modifier.twoFingers(onGesture: (Two) -> Unit, onDoubleTap: (side: Int) -> Unit): Modifier {
    val gesture by rememberUpdatedState(onGesture)
    val double by rememberUpdatedState(onDoubleTap)
    return pointerInput(Unit) {
        var lastTap = 0L
        var lastSide = 0
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoom = 1f
            // Each finger where it was when both were first down, and where it got to
            val from = mutableMapOf<PointerId, Offset>()
            val to = mutableMapOf<PointerId, Offset>()
            var since = -1L
            var end = 0L
            var taken = false
            do {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                // This detector is first to see events, so an "up" that comes consumed is the system's cancel
                if (e.changes.any { !it.pressed && it.isConsumed }) taken = true
                val down = e.changes.filter { it.pressed }
                if (down.size >= 2) {
                    if (since < 0) since = e.changes[0].uptimeMillis
                    zoom *= e.calculateZoom()
                    down.forEach { c -> from.getOrPut(c.id) { c.position }; to[c.id] = c.position }
                }
                if (since >= 0) e.changes.forEach { it.consume() }
                end = e.changes[0].uptimeMillis
            } while (e.changes.any { it.pressed })
            if (since < 0 || taken) return@awaitEachGesture
            val ids = from.keys.take(2)
            if (ids.size < 2) return@awaitEachGesture
            val (a, b) = ids.map { to.getValue(it) - from.getValue(it) }
            val g = twoFingerGesture(a, b, zoom, end - since, 72.dp.toPx(), viewConfiguration.touchSlop) ?: return@awaitEachGesture
            if (g != Two.Tap) {
                gesture(g)
                return@awaitEachGesture
            }
            val x = ids.map { to.getValue(it).x }.average()
            val side = when {
                x < size.width * .4f -> -1
                x > size.width * .6f -> 1
                else -> 0
            }
            if (side != 0 && side == lastSide && end - lastTap < viewConfiguration.doubleTapTimeoutMillis + 100) {
                lastTap = 0L
                double(side)
            } else {
                lastTap = end
                lastSide = side
                gesture(Two.Tap)
            }
        }
    }
}

/**
 * Two fingers on a feed: `onZoom` with each step of the pinch, then `onEnd`. It consumes them once a second finger
 * is down, so the list doesn't scroll, swipe or open a card meanwhile.
 */
@Composable
fun Modifier.pinchSteps(onZoom: (Float) -> Unit, onEnd: () -> Unit): Modifier {
    val zoom by rememberUpdatedState(onZoom)
    val end by rememberUpdatedState(onEnd)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var two = false
            do {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.changes.count { it.pressed } >= 2) {
                    two = true
                    zoom(e.calculateZoom())
                }
                if (two) e.changes.forEach { it.consume() }
            } while (e.changes.any { it.pressed })
            if (two) end()
        }
    }
}
