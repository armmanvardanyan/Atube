package com.atube

import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import android.app.UiModeManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.fasterxml.jackson.databind.ObjectMapper
import com.materialkolor.ktx.themeColorOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.hct.Hct
import com.materialkolor.ktx.animateColorScheme
import java.util.Base64
import kotlin.math.abs
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.rememberHazeState

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark"), Black("Black") }

/** Everything drawn with `hazeSource(LocalHaze.current)` shows through the glass above it. */
val LocalHaze = staticCompositionLocalOf<HazeState> { error("AtubeTheme is missing") }

/** Atube's azure, the launcher icon's color: the first preset and the default seed. */
val AZURE = 0xFF2F6BFF.toInt()

/** The theme builder's ready-made colors (Settings › Appearance). */
val PRESETS = listOf(
    "Azure" to AZURE, "Indigo" to 0xFF3F51B5.toInt(), "Violet" to 0xFF7E57C2.toInt(), "Pink" to 0xFFD81B60.toInt(),
    "Red" to 0xFFE53935.toInt(), "Orange" to 0xFFF4511E.toInt(), "Amber" to 0xFFFFB300.toInt(), "Lime" to 0xFF7CB342.toInt(),
    "Green" to 0xFF2E7D32.toInt(), "Teal" to 0xFF00897B.toInt(), "Cyan" to 0xFF00ACC1.toInt(), "Slate" to 0xFF546E7A.toInt(),
)

/**
 * Everything the theme builder sets, and what a saved theme or a share code holds. `wallpaper` takes the colors from
 * the wallpaper (Android 12+) and then ignores the rest but the mode. Colors are ARGB; the three fine-tune ones are 0
 * for "from the seed". `contrast`: -1 follows the system (Android 14+), then 0, 1, 2 for Standard, Medium, High.
 */
data class Look(
    val mode: ThemeMode = ThemeMode.System, val wallpaper: Boolean = false, val seed: Int = AZURE, val style: String = "TonalSpot",
    val contrast: Int = -1, val secondary: Int = 0, val tertiary: Int = 0, val neutral: Int = 0, val name: String = "",
)

/** A whole Material scheme from a look's colors (MaterialKolor): every role filled, so nothing falls back to M3's purple. */
fun seededScheme(l: Look, dark: Boolean, systemContrast: Float = 0f): ColorScheme {
    fun Int.color() = if (this == 0) null else Color(this)
    return dynamicColorScheme(
        seedColor = Color(l.seed), isDark = dark, isAmoled = false,
        secondary = l.secondary.color(), tertiary = l.tertiary.color(), neutral = l.neutral.color(),
        style = PaletteStyle.entries.firstOrNull { it.name == l.style } ?: PaletteStyle.TonalSpot,
        contrastLevel = if (l.contrast < 0) systemContrast.toDouble() else l.contrast * .5,
    )
}

/** The app's colors for a look: the wallpaper's (Android 12+) or seeded ones; Black puts pure black behind them. */
fun schemeOf(ctx: Context, l: Look, dark: Boolean): ColorScheme {
    val base = when {
        l.wallpaper && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        else -> seededScheme(l, dark, if (Build.VERSION.SDK_INT >= 34) ctx.getSystemService(UiModeManager::class.java).contrast else 0f)
    }
    return if (l.mode == ThemeMode.Black) base.black() else base
}

/** AMOLED: pure black behind everything; containers keep the theme's tint, so cards stay visible. */
fun ColorScheme.black() = copy(background = Color.Black, surface = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black)

/** An accent that reads over video and on dark pills: the light tone of the primary in light and dark themes alike. */
val ColorScheme.overVideo: Color get() = if (background.luminance() < .5f) primary else inversePrimary

/** Whether the app is dark right now; Main also uses it for the status bar icons. */
@Composable
fun isDark(): Boolean = when (App.prefs.theme) {
    ThemeMode.Light -> false
    ThemeMode.Dark, ThemeMode.Black -> true
    ThemeMode.System -> isSystemInDarkTheme()
}

/**
 * Every Material style at `percent` % for size, line height and letter spacing (Settings › Text size; 90 by default,
 * a step smaller like YouTube's own app). The 15-style constructor, so the emphasized styles follow too.
 */
fun scaledType(percent: Int): Typography = Typography().run {
    val f = percent / 100f
    fun TextStyle.s() = copy(fontSize = fontSize * f, lineHeight = lineHeight * f, letterSpacing = letterSpacing * f)
    Typography(
        displayLarge.s(), displayMedium.s(), displaySmall.s(), headlineLarge.s(), headlineMedium.s(), headlineSmall.s(),
        titleLarge.s(), titleMedium.s(), titleSmall.s(), bodyLarge.s(), bodyMedium.s(), bodySmall.s(), labelLarge.s(), labelMedium.s(), labelSmall.s(),
    )
}

/** [car]: the parked car screen keeps Material's full sizes, since it's read from further away. */
@Composable
fun AtubeTheme(car: Boolean = false, content: @Composable () -> Unit) {
    val p = App.prefs
    val dark = isDark()
    val ctx = LocalContext.current
    val look = p.look
    // A new configuration also brings new wallpaper colors
    val target = remember(look, dark, LocalConfiguration.current) { schemeOf(ctx, look, dark) }
    // Changes fade over; while a color is being picked they follow the sliders at once.
    val scheme = animateColorScheme(target, animationSpec = { if (Sheets.pick != null) snap() else Motion.emphasized() })
    val type = remember(car, p.textSize) { if (car) Typography() else scaledType(p.textSize) }
    // Display size: every dp and sp scaled at once; the screen's size in dp follows, so wide-screen rules still agree.
    val f = if (car) 1f else p.uiSize / 100f
    val d = LocalDensity.current
    val conf = LocalConfiguration.current
    val density = remember(f, d) { Density(d.density * f, d.fontScale) }
    val scaled = remember(f, conf) {
        Configuration(conf).apply { screenWidthDp = (screenWidthDp / f).toInt(); screenHeightDp = (screenHeightDp / f).toInt(); densityDpi = (densityDpi * f).toInt() }
    }
    MaterialTheme(colorScheme = scheme, typography = type) {
        // No Surface/Scaffold at the root (content must scroll under the glass), so text and icons get their color here.
        CompositionLocalProvider(
            LocalDensity provides density, LocalConfiguration provides scaled,
            LocalHaze provides rememberHazeState(), LocalContentColor provides scheme.onSurface, content = content,
        )
    }
}

/** The same text and shapes in other colors: the player in the colors of its video. */
@Composable
fun Recolor(scheme: ColorScheme, content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme) {
    CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
}

/** The color a thumbnail is built around (Colors from the video): a tiny copy, quantized off the main thread. */
suspend fun thumbSeed(ctx: Context, url: String): Int? {
    val req = ImageRequest.Builder(ctx).data(url).size(112, 63).allowHardware(false).build()
    val bmp = (SingletonImageLoader.get(ctx).execute(req) as? SuccessResult)?.image?.toBitmap() ?: return null
    return withContext(Dispatchers.Default) { bmp.asImageBitmap().themeColorOrNull()?.toArgb() }
}

/** `#2F6BFF` or ` 2f6bff ` → an opaque ARGB color; null for anything else. */
fun parseHex(s: String): Int? = s.trim().removePrefix("#")
    .takeIf { it.length == 6 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }?.toInt(16)?.or(0xFF000000.toInt())

fun hex(argb: Int) = "#%06X".format(argb and 0xFFFFFF)

private const val CODE = "atube-theme:"

/** A look as a short code to share: `atube-theme:` and Base64 of compact JSON, with only what's set. */
fun codeOf(l: Look): String {
    val o = ObjectMapper().createObjectNode()
    if (l.name.isNotBlank()) o.put("n", l.name)
    o.put("m", l.mode.name)
    if (l.wallpaper) o.put("w", 1)
    o.put("s", hex(l.seed).drop(1))
    o.put("p", l.style)
    o.put("c", l.contrast)
    listOf("s2" to l.secondary, "s3" to l.tertiary, "sn" to l.neutral).forEach { (k, c) -> if (c != 0) o.put(k, hex(c).drop(1)) }
    return CODE + Base64.getUrlEncoder().withoutPadding().encodeToString(o.toString().toByteArray())
}

/**
 * The look in a pasted code, found anywhere in the text (a whole shared message works); null when there's none or it's
 * broken. Whatever is unknown falls back to a default, so a code from a newer Atube still applies.
 */
fun lookOf(text: String): Look? = runCatching {
    val at = text.indexOf(CODE).takeIf { it >= 0 } ?: return null
    val b64 = text.substring(at + CODE.length).take(600).takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' }
    val o = ObjectMapper().readTree(Base64.getUrlDecoder().decode(b64))
    fun color(k: String) = parseHex(o.path(k).asText("")) ?: 0
    val wallpaper = o.path("w").asInt(0) == 1
    val seed = color("s")
    if (seed == 0 && !wallpaper) return null
    Look(
        mode = ThemeMode.entries.firstOrNull { it.name == o.path("m").asText() } ?: ThemeMode.System,
        wallpaper = wallpaper, seed = if (seed == 0) AZURE else seed,
        style = PaletteStyle.entries.firstOrNull { it.name == o.path("p").asText() }?.name ?: "TonalSpot",
        contrast = o.path("c").asInt(-1).coerceIn(-1, 2),
        secondary = color("s2"), tertiary = color("s3"), neutral = color("sn"),
        name = o.path("n").asText("").filter { !it.isISOControl() }.trim().take(40),
    )
}.getOrNull()

/**
 * The launcher icon in a few colors, each an `<activity-alias>` of [Main]. Azure's alias is named `.MainActivity`, the
 * activity's name before 0.8, so icons and pinned shortcuts placed before keep working.
 */
enum class AppIcon(val label: String, val color: Int, val alias: String) {
    Azure("Azure", AZURE, "MainActivity"), Violet("Violet", 0xFF7E57C2.toInt(), "IconViolet"), Red("Red", 0xFFE53935.toInt(), "IconRed"),
    Orange("Orange", 0xFFF4511E.toInt(), "IconOrange"), Green("Green", 0xFF2E7D32.toInt(), "IconGreen"), Graphite("Graphite", 0xFF424242.toInt(), "IconGraphite");

    companion object {
        private fun component(ctx: Context, i: AppIcon) = ComponentName(ctx, "com.atube.${i.alias}")

        fun current(ctx: Context): AppIcon = entries.firstOrNull {
            val state = ctx.packageManager.getComponentEnabledSetting(component(ctx, it))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || it == Azure && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        } ?: Azure

        /** The new icon first, so there's never a moment without one; DONT_KILL_APP keeps Atube running. */
        fun use(ctx: Context, icon: AppIcon) {
            val pm = ctx.packageManager
            pm.setComponentEnabledSetting(component(ctx, icon), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            entries.filter { it != icon }.forEach {
                pm.setComponentEnabledSetting(component(ctx, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

/** The icon closest to a color: by hue, and Graphite for greys. */
fun nearestIcon(argb: Int): AppIcon {
    val h = Hct.fromInt(argb)
    if (h.chroma < 16) return AppIcon.Graphite
    return AppIcon.entries.filter { it != AppIcon.Graphite }.minBy { i ->
        val d = abs(Hct.fromInt(i.color).hue - h.hue)
        minOf(d, 360 - d)
    }
}

/** Material 3 motion tokens, so every animation in the app moves the same way. */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    /** Android's "Remove animations" is on: timed animations jump to the end (finger-driven ones still follow the finger). Set at start and on every return to the app. */
    var reduced by mutableStateOf(false)
    fun <T> emphasized(ms: Int = 450): FiniteAnimationSpec<T> = if (reduced) snap() else tween(ms, easing = Emphasized)
    fun <T> enter(ms: Int = 400) = tween<T>(ms, easing = EmphasizedDecelerate)
    fun <T> exit(ms: Int = 200) = tween<T>(ms, easing = EmphasizedAccelerate)
    /** One shared spec: a new spec object on every recomposition would rebuild the drag's fling behavior each time. */
    val gesture: AnimationSpec<Float> = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
    private val sheetTween: AnimationSpec<Float> = tween(450, easing = Emphasized)
    val sheet: AnimationSpec<Float> get() = if (reduced) snap() else sheetTween

    /** M3 fade-through between tabs and screens: 90 ms out, then 210 ms in. */
    val fadeThrough: ContentTransform
        get() = if (reduced) fadeIn(snap()) togetherWith fadeOut(snap())
        else fadeIn(tween(210, delayMillis = 90, easing = EmphasizedDecelerate)) togetherWith fadeOut(tween(90, easing = EmphasizedAccelerate))
}

/** Set by the lists: true while content is scrolled under the glass bars, which then use thicker glass. */
object Bars {
    var scrolled by mutableStateOf(false)
    /** Bumped by tapping the open tab again: its feed goes back to the top. */
    var toTop by mutableIntStateOf(0)
}

/** Battery saver, kept current by App: blur and the ambient glow cost battery, so both stop while it is on. */
object Power {
    var saver by mutableStateOf(false)
}

/**
 * Frosted glass: blurs the `hazeSource` content behind it, tinted with the theme surface (or `tint`). `strong`
 * is thicker, for bars with busy content under them. With Reduce transparency, battery saver or a higher contrast
 * (text on blur can drop under 4.5:1) it is solid. Glass must never sit inside a `hazeSource` subtree, only above
 * one as a sibling.
 */
@Composable
fun Modifier.glass(shape: Shape = RectangleShape, tint: Color = MaterialTheme.colorScheme.surface, strong: Boolean = false): Modifier =
    if (App.prefs.reduceTransparency || Power.saver || App.prefs.contrast > 0) clip(shape).background(tint.copy(alpha = .96f))
    else clip(shape).hazeBlur(HazeInput.Sources(LocalHaze.current), if (strong) HazeMaterials.regular(tint) else HazeMaterials.thin(tint))

/** A small round glass label, e.g. a duration over a thumbnail or a hint over the video. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelLarge) =
    Text(
        text, modifier.clip(CircleShape).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 10.dp, vertical = 4.dp),
        color = Color.White, style = style,
    )

/** Where sheets open: at the bottom, in the middle; the wide player puts them over its side pane instead. */
class SheetSlot(val align: Alignment, val maxWidth: Dp)

val LocalSheetSlot = staticCompositionLocalOf { SheetSlot(Alignment.BottomCenter, 640.dp) }

/**
 * A glass bottom sheet in the same window, so it can blur what is behind it (a dialog window could not). A `title`
 * heads it; with `onBack` it's a page of a bigger sheet, with a back arrow that Back follows too.
 */
@Composable
fun GlassSheet(visible: Boolean, onDismiss: () -> Unit, title: String? = null, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(visible) { (onBack ?: onDismiss)() }
    // A field typed in before (Settings' search) lets go, so its keyboard never covers the sheet
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(visible) { if (visible) { focus.clearFocus(); keyboard?.hide() } }
    AnimatedVisibility(visible, enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .3f)).clickable(interactionSource = null, indication = null, onClick = onDismiss).semantics { contentDescription = "Close sheet" })
    }
    val slot = LocalSheetSlot.current
    Box(Modifier.fillMaxSize(), contentAlignment = slot.align) {
        AnimatedVisibility(visible, enter = slideInVertically(Motion.enter()) { it }, exit = slideOutVertically(Motion.exit()) { it }) {
            Column(
                Modifier.widthIn(max = slot.maxWidth).fillMaxWidth() // big screens: a sheet, not a band across the screen
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * .8f).dp)
                    .glass(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), strong = true)
                    .clickable(interactionSource = null, indication = null) {} // taps on the sheet must not reach the scrim
                    .navigationBarsPadding()
                    .imePadding() // edge-to-edge: the window doesn't shrink for the keyboard, so the sheet moves above it
                    .padding(vertical = 12.dp),
            ) {
                if (title != null || onBack != null) Row(Modifier.fillMaxWidth().heightIn(min = Touch).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") } else Spacer(Modifier.width(Space.m))
                    title?.let { Text(it, Modifier.weight(1f).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) }
                }
                content()
            }
        }
    }
}

/**
 * One short message at a time above the tabs, with an optional action: Undo, Always…, Start over.
 * Undo of a delete works by delaying it: `expire` runs when the message goes without its action being used,
 * also when a newer message replaces it.
 */
object Snack {
    class Msg(val text: String, val action: String?, val expire: (() -> Unit)?, val long: Boolean, val run: () -> Unit)

    var msg by mutableStateOf<Msg?>(null)
        private set

    /** `long`: 10 s instead of 5 (a nudge that paused the video, where the action is the point). */
    fun show(text: String, action: String? = null, expire: (() -> Unit)? = null, long: Boolean = false, run: () -> Unit = {}) {
        msg?.expire?.invoke()
        msg = Msg(text, action, expire, long, run)
    }

    fun act(m: Msg) {
        if (msg !== m) return
        msg = null
        m.run()
    }

    fun timeout(m: Msg) {
        if (msg !== m) return
        msg = null
        m.expire?.invoke()
    }
}

@Composable
fun SnackHost(modifier: Modifier) {
    val m = Snack.msg
    var last by remember { mutableStateOf(m) }
    if (m != null) last = m
    val a11y = LocalAccessibilityManager.current
    LaunchedEffect(m) {
        if (m == null) return@LaunchedEffect
        val base = if (m.long) 10_000L else if (m.action != null) 5000L else 3000L
        // TalkBack and other services ask for longer (Settings › Accessibility › Time to take action)
        delay(a11y?.calculateRecommendedTimeoutMillis(base, containsIcons = false, containsText = true, containsControls = m.action != null) ?: base)
        Snack.timeout(m)
    }
    AnimatedVisibility(m != null, modifier, enter = fadeIn(Motion.enter()) + slideInVertically(Motion.enter()) { it / 2 }, exit = fadeOut(Motion.exit())) {
        val shown = last ?: return@AnimatedVisibility
        val c = MaterialTheme.colorScheme
        Row(
            Modifier.padding(horizontal = 12.dp).widthIn(max = 600.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp), c.inverseSurface, strong = true)
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, end = 4.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(shown.text, Modifier.weight(1f).padding(vertical = 12.dp), color = c.inverseOnSurface, style = MaterialTheme.typography.bodyMedium)
            shown.action?.let { a -> TextButton({ Snack.act(shown) }) { Text(a, color = c.inversePrimary) } }
        }
    }
}
