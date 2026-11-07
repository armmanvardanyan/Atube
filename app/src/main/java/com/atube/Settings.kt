package com.atube

import android.os.PowerManager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import android.text.format.DateUtils
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.materialkolor.PaletteStyle
import com.materialkolor.hct.Hct
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The pages of Settings, in the order the home page lists them. */
enum class Category(val title: String, val icon: Int) {
    Account("Account", R.drawable.ic_account_circle),
    Appearance("Appearance", R.drawable.ic_palette),
    Player("Player & sound", R.drawable.ic_play_circle),
    Gestures("Gestures & controls", R.drawable.ic_swipe),
    Feeds("Feeds & content", R.drawable.ic_filter_list),
    Privacy("History & privacy", R.drawable.ic_lock),
    Downloads("Downloads", R.drawable.ic_download),
    Ai("AI", R.drawable.ic_auto_awesome),
    Backup("Backup & import", R.drawable.ic_upload_file),
    Devices("Devices & sync", R.drawable.ic_devices),
    /** What few people need (Expert mode before 0.12): one place, at the end, and search finds it. */
    Advanced("Advanced", R.drawable.ic_tune),
}

/**
 * One row of Settings: its page, plus the title and extra words that search matches (headers and notes have no title,
 * so search skips them). `ui` is the real row, so search results are the same controls, not links to them.
 */
class Setting(val category: Category, val title: String = "", val words: String = "", val shown: () -> Boolean = { true }, val ui: @Composable () -> Unit)

/** Every word of the query starts some word of the title or keywords, in any case: "TEXT si" finds Text size. */
fun matches(q: String, title: String, words: String): Boolean {
    val have = "$title $words".lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    val want = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return want.isNotEmpty() && want.all { w -> have.any { it.startsWith(w) } }
}

@Composable
private fun Header(text: String) = SectionHeader(text, Modifier.padding(top = Space.s))

@Composable
fun SwitchRow(title: String, sub: String?, on: Boolean, set: (Boolean) -> Unit) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = sub?.let { { Text(it) } },
    trailingContent = { Switch(on, null) },
    modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = set), // the whole row flips it
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
)

/** A setting with a few fixed values, shown as chips. */
@Composable
fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, value: T, set: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, label) -> FilterChip(v == value, { set(v) }, { Text(label) }) }
        }
    }
}

@Composable
private fun Note(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun InfoRow(title: String, sub: String, action: Pair<String, () -> Unit>? = null) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = { Text(sub) },
    trailingContent = action?.let { (label, run) -> { TextButton(run) { Text(label) } } },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
)

@Composable
private fun ThemeRow() {
    val p = App.prefs
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Theme", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ThemeMode.entries.forEachIndexed { i, m ->
                SegmentedButton(p.theme == m, { p.theme = m }, SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) { Text(m.label) }
            }
        }
    }
}

private fun wallpaperOn() = App.prefs.dynamicColor && Build.VERSION.SDK_INT >= 31

/** A round color to pick; a check marks the chosen one, and `icon` stands in when there's no color yet. */
@Composable
private fun Swatch(color: Color?, label: String, selected: Boolean, icon: Int? = null, iconSize: Dp = 20.dp, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val fill = color ?: c.surfaceContainerHighest
    val mark = if (fill.luminance() > .5f) Color.Black else Color.White
    Box(
        Modifier.size(Touch).clip(CircleShape).background(fill)
            .border(if (selected) 3.dp else 1.dp, if (selected) c.onSurface else c.outlineVariant, CircleShape)
            .clickable(onClick = onClick).semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        when {
            selected -> Icon(painterResource(R.drawable.ic_check), null, tint = mark)
            icon != null -> Icon(painterResource(icon), null, Modifier.size(iconSize), tint = if (color == null) c.onSurfaceVariant else mark)
        }
    }
}

/** What the color sheet is picking: its title and the setting it writes; `auto` offers going back to 0 (from the seed). */
class ColorTarget(val title: String, val get: () -> Int, val set: (Int) -> Unit, val auto: Boolean = false)

private fun seedTarget() = ColorTarget("Your color", { App.prefs.seed }, { App.prefs.seed = it; App.prefs.dynamicColor = false })

/** Wallpaper colors, the presets and your own color: the theme's seed. */
@Composable
private fun ColorsRow() {
    val p = App.prefs
    val ctx = LocalContext.current
    val wallpaper = wallpaperOn()
    val custom = !wallpaper && PRESETS.none { it.second == p.seed }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Colors", style = MaterialTheme.typography.bodyLarge)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (Build.VERSION.SDK_INT >= 31) {
                Swatch(remember { dynamicLightColorScheme(ctx).primary }, "Wallpaper colors", wallpaper, R.drawable.ic_palette) { p.dynamicColor = true }
            }
            PRESETS.forEach { (name, c) -> Swatch(Color(c), name, !wallpaper && p.seed == c) { p.seed = c; p.dynamicColor = false } }
            Swatch(if (custom) Color(p.seed) else null, "Pick any color", custom, R.drawable.ic_add) { Sheets.pick = seedTarget() }
        }
        Text(
            when {
                wallpaper -> "From your wallpaper"
                custom -> "Your color, ${hex(p.seed)}. Tap it to change."
                else -> PRESETS.first { it.second == p.seed }.first
            },
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val STYLE_NAMES = mapOf(
    PaletteStyle.TonalSpot to "Tonal", PaletteStyle.Neutral to "Neutral", PaletteStyle.Vibrant to "Vibrant", PaletteStyle.Expressive to "Expressive",
    PaletteStyle.Rainbow to "Rainbow", PaletteStyle.FruitSalad to "Fruit salad", PaletteStyle.Monochrome to "Monochrome",
    PaletteStyle.Fidelity to "True to the color", PaletteStyle.Content to "Content",
)

@Composable
private fun ContrastRow() {
    val p = App.prefs
    val system = Build.VERSION.SDK_INT >= 34
    val options = (if (system) listOf(-1 to "System") else emptyList()) + listOf(0 to "Standard", 1 to "Medium", 2 to "High")
    ChoiceRow("Contrast", options, if (!system && p.contrast < 0) 0 else p.contrast) { p.contrast = it }
}

/** Expert: the other colors Material mixes in, each from the seed (Auto) unless picked. */
@Composable
private fun FineTune() {
    val p = App.prefs
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Fine-tune", style = MaterialTheme.typography.bodyLarge)
        Text("Material mixes these into buttons, chips and backgrounds; Auto takes them from your color.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            listOf(
                ColorTarget("Secondary", { p.seed2 }, { p.seed2 = it }, auto = true),
                ColorTarget("Tertiary", { p.seed3 }, { p.seed3 = it }, auto = true),
                ColorTarget("Neutral", { p.seedNeutral }, { p.seedNeutral = it }, auto = true),
            ).forEach { t ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val v = t.get()
                    Swatch(if (v == 0) null else Color(v), "${t.title}: ${if (v == 0) "Auto" else hex(v)}", false, R.drawable.ic_add) { Sheets.pick = t }
                    Text(t.title, style = MaterialTheme.typography.labelMedium)
                    Text(if (v == 0) "Auto" else hex(v), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Saved looks: tap one to use it, share it as a code, or paste someone's code to import it. */
@Composable
private fun SavedThemes() {
    val p = App.prefs
    val ctx = LocalContext.current
    val codes = p.savedThemes.lines().filter { it.isNotBlank() }
    var text by remember { mutableStateOf("") }
    val pasted = lookOf(text)
    fun use(l: Look, said: String) {
        val before = p.look
        p.look = l
        Snack.show(said, "Undo") { p.look = before }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Saved themes", style = MaterialTheme.typography.bodyLarge)
        Text("Keep these colors to come back to them, or share them as a code.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        codes.forEachIndexed { i, code ->
            val l = lookOf(code) ?: return@forEachIndexed
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Swatch(if (l.wallpaper) null else Color(l.seed), "Use ${l.name}", l.copy(name = "") == p.look, if (l.wallpaper) R.drawable.ic_palette else null) {
                    use(l.copy(name = ""), "${l.name} is on")
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(l.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${l.mode.label} · ${STYLE_NAMES[PaletteStyle.valueOf(l.style)]}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ share(ctx, "My Atube colors, “${l.name}”: $code") }) { Icon(painterResource(R.drawable.ic_share), "Share ${l.name}") }
                IconButton({
                    p.savedThemes = codes.filterIndexed { j, _ -> j != i }.joinToString("\n")
                    Snack.show("${l.name} deleted", "Undo") { p.savedThemes = codes.joinToString("\n") }
                }) { Icon(painterResource(R.drawable.ic_delete), "Delete ${l.name}") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f).typing(), placeholder = { Text("Name, or paste a code") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
            TextButton({
                val l = pasted?.let { it.copy(name = it.name.ifBlank { "Imported" }) } ?: p.look.copy(name = text.trim().take(40))
                p.savedThemes = (codes + codeOf(l)).joinToString("\n")
                if (pasted != null) use(l.copy(name = ""), "${l.name} imported and on") else Snack.show("${l.name} saved")
                text = ""
            }, enabled = pasted != null || text.isNotBlank()) { Text(if (pasted != null) "Import" else "Save") }
        }
    }
}

/** The launcher icon's color; "Match" picks the one nearest the theme's color. */
@Composable
private fun AppIconRow() {
    val p = App.prefs
    val ctx = LocalContext.current
    var current by remember { mutableStateOf(AppIcon.current(ctx)) }
    fun use(i: AppIcon) {
        if (i == current) return
        AppIcon.use(ctx, i)
        current = i
        Snack.show("${i.label} icon. The launcher can take a minute to show it.")
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("App icon", style = MaterialTheme.typography.bodyLarge)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon.entries.forEach { i -> Swatch(Color(i.color), "${i.label} icon", i == current, R.drawable.ic_fg, 40.dp) { use(i) } }
        }
        val match = nearestIcon(if (wallpaperOn()) remember { dynamicLightColorScheme(ctx).primary.toArgb() } else p.seed)
        if (match != current) TextButton({ use(match) }) { Text("Match my colors: ${match.label}") }
    }
}

/**
 * Any color, by hue, colorfulness and lightness (HCT, the color space Material builds its themes in) or as a hex code.
 * Every change applies at once, so the app behind the glass is the preview.
 */
@Composable
fun ColorSheet() {
    val target = Sheets.pick
    var last by remember { mutableStateOf(target) }
    if (target != null) last = target
    GlassSheet(target != null, { Sheets.pick = null }) {
        val t = last ?: return@GlassSheet
        val start = remember(t) { Hct.fromInt(t.get().takeIf { it != 0 } ?: App.prefs.seed) }
        var hue by remember(t) { mutableFloatStateOf(start.hue.toFloat()) }
        var chroma by remember(t) { mutableFloatStateOf(start.chroma.toFloat().coerceAtMost(150f)) }
        var tone by remember(t) { mutableFloatStateOf(start.tone.toFloat()) }
        var text by remember(t) { mutableStateOf(hex(start.toInt())) }
        fun hct(h: Float = hue, c: Float = chroma, l: Float = tone) = Hct.from(h.toDouble(), c.toDouble(), l.toDouble()).toInt()
        fun apply() = hct().let { t.set(it); text = hex(it) }
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color(hct())))
            Text(t.title, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.titleLarge)
            if (t.auto) TextButton({ t.set(0); Sheets.pick = null }) { Text("Auto") }
        }
        OutlinedTextField(
            text, { v ->
                text = v
                parseHex(v)?.let { argb -> t.set(argb); Hct.fromInt(argb).let { hue = it.hue.toFloat(); chroma = it.chroma.toFloat().coerceAtMost(150f); tone = it.tone.toFloat() } }
            },
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).typing(), label = { Text("Hex code") }, singleLine = true,
            isError = parseHex(text) == null, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )
        @Composable
        fun Track(title: String, value: Float, range: ClosedFloatingPointRange<Float>, stops: List<Int>, set: (Float) -> Unit) {
            Text(title, Modifier.padding(start = 24.dp, top = 12.dp), style = MaterialTheme.typography.labelLarge)
            Box(Modifier.padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                // The track shows where each value leads
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(12.dp).clip(CircleShape).background(Brush.horizontalGradient(stops.map { Color(it) })))
                Slider(
                    value, { set(it); apply() }, valueRange = range,
                    colors = SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                )
            }
        }
        Track("Hue", hue, 0f..360f, (0..6).map { hct(h = it * 60f, c = maxOf(chroma, 48f), l = 60f) }) { hue = it }
        Track("Colorfulness", chroma, 0f..150f, (0..3).map { hct(c = it * 50f) }) { chroma = it }
        Track("Lightness", tone, 0f..100f, (0..4).map { hct(l = it * 25f) }) { tone = it }
        TextButton({ Sheets.pick = null }, Modifier.align(Alignment.End).padding(horizontal = 16.dp)) { Text("Done") }
    }
}

/** Captions in your own style: colors open the color sheet, the opacity is a few steps. */
@Composable
private fun CaptionColors() {
    val p = App.prefs
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            listOf(ColorTarget("Caption text", { p.capColor }, { p.capColor = it }), ColorTarget("Caption background", { p.capBack }, { p.capBack = it })).forEach { t ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Swatch(Color(t.get()), "${t.title}: ${hex(t.get())}", false) { Sheets.pick = t }
                    Text(t.title.removePrefix("Caption ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    ChoiceRow("Background opacity", listOf(0, 25, 50, 75, 100).map { it to "$it %" }, p.capOpacity) { p.capOpacity = it }
}

/** How captions look right now, over black like a video. */
@Composable
private fun CaptionSample() = Box(
    Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black),
    contentAlignment = Alignment.BottomCenter,
) {
    CaptionText(AnnotatedString("This is how captions look"), full = false, Modifier.padding(bottom = 16.dp))
}

/** Which tabs show (Home and You always do), their order, and where the app starts. */
@Composable
private fun TabEditor() {
    val p = App.prefs
    Column {
        Text("Tabs", Modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.bodyLarge)
        Text("Checkbox shows a tab; the circle picks where the app starts.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        p.tabOrder.forEachIndexed { i, t ->
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val fixed = t == Tab.Home || t == Tab.Library
                Checkbox(fixed || t !in p.hidden, { on -> p.hidden = if (on) p.hidden - t else p.hidden + t }, enabled = !fixed)
                RadioButton(p.startTab == t.name, { p.startTab = t.name }, enabled = t !in p.hidden)
                Icon(painterResource(t.icon), null, Modifier.padding(horizontal = 8.dp))
                Text(t.label, Modifier.weight(1f))
                IconButton({ p.tabOrder = p.tabOrder.toMutableList().apply { add(i - 1, removeAt(i)) } }, enabled = i > 0) {
                    Icon(painterResource(R.drawable.ic_arrow_upward), "Move ${t.label} up")
                }
                IconButton({ p.tabOrder = p.tabOrder.toMutableList().apply { add(i + 1, removeAt(i)) } }, enabled = i < p.tabOrder.lastIndex) {
                    Icon(painterResource(R.drawable.ic_arrow_downward), "Move ${t.label} down")
                }
            }
        }
    }
}

/** Muted words and channels: what Home, Subscriptions and Up next leave out. */
@Composable
private fun FeedRules() {
    var word by remember { mutableStateOf("") }
    fun add() { Local.addWord(word); word = "" }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Muted words", style = MaterialTheme.typography.bodyLarge)
        Text("Videos with one of these in the title don't show in Home, Subscriptions or Up next.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                word, { word = it }, Modifier.weight(1f).typing(), placeholder = { Text("Add a word") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
            )
            TextButton(::add, enabled = word.isNotBlank()) { Text("Add") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Local.words.forEach { w ->
                InputChip(false, {
                    Local.removeWord(w)
                    Snack.show("“$w” isn't muted any more", "Undo") { Local.addWord(w) }
                }, { Text(w) }, trailingIcon = { Icon(painterResource(R.drawable.ic_close), "Remove $w", Modifier.size(16.dp)) })
            }
        }
        if (Local.muted.isNotEmpty()) {
            Text("Muted channels", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Local.muted.forEach { c ->
                    InputChip(false, {
                        Local.unmute(c.id)
                        Snack.show("${c.name} shows in your feeds again", "Undo") { Local.mute(c) }
                    }, { Text(c.name) }, trailingIcon = { Icon(painterResource(R.drawable.ic_close), "Unmute ${c.name}", Modifier.size(16.dp)) })
                }
            }
        }
    }
}

/**
 * The Gemini API key (free from Google AI Studio): Ask Gemini and translations that listen to the video. It's kept
 * apart from the settings (Secrets), so a backup never holds it.
 */
@Composable
private fun GeminiKey() {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf(Secrets.geminiKey) }
    var shown by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Gemini API key", style = MaterialTheme.typography.bodyLarge)
        Text(
            "For Ask Gemini (finding videos) and for translations where Gemini listens to the video. Free from Google AI Studio. " +
                "The key stays on this phone and isn't in backups; Gemini gets your messages and the links of the videos it listens to.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            key, { key = it }, Modifier.fillMaxWidth().typing(), singleLine = true, placeholder = { Text("Paste the key") },
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton({ shown = !shown }) { Text(if (shown) "Hide" else "Show") } },
        )
        Row {
            TextButton({
                Secrets.useGeminiKey(key)
                Snack.show(if (key.isBlank()) "Gemini key removed" else "Gemini key saved")
            }, enabled = key.trim() != Secrets.geminiKey) { Text("Save") }
            TextButton({ openKeyPage(ctx) }) { Text("Get a free key") }
        }
    }
}

/** Turning the lock on asks for the fingerprint or PIN once, so nobody locks themselves out by mistake. */
@Composable
private fun AppLockRow() {
    val p = App.prefs
    val activity = LocalActivity.current as? Main
    SwitchRow("App lock", "Atube opens with your fingerprint, face or screen lock. Playing in the background, PiP and the car stay unlocked.", p.appLock) { on ->
        when {
            !on -> p.appLock = false
            activity == null -> Unit
            !AppLock.canLock(activity) -> Snack.show("Set a screen lock in the phone's settings first")
            else -> activity.authenticate("Turn on the app lock") {
                p.appLock = true
                if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(false)
            }
        }
    }
}

/** The channels that auto-download, each with a way to stop; they're added on a channel's page. */
@Composable
private fun AutoDownloads() {
    val ctx = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("New videos download by themselves on Wi-Fi", style = MaterialTheme.typography.bodyLarge)
        Text(
            if (Local.autoDl.isEmpty()) "Turn on Auto-download on the page of a channel you follow. Checked every 3 hours, at most 10 videos at a time."
            else "Checked every 3 hours, at most 10 videos at a time. On some phones (Xiaomi) Atube's battery setting needs No restrictions.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Local.autoDl.forEach { c ->
                InputChip(false, {
                    Local.useAutoDl(c, false)
                    scheduleNewVideos(ctx)
                    Snack.show("No more auto-downloads from ${c.name}", "Undo") { Local.useAutoDl(c, true); scheduleNewVideos(ctx) }
                }, { Text(c.name) }, trailingIcon = { Icon(painterResource(R.drawable.ic_close), "Stop auto-downloads from ${c.name}", Modifier.size(16.dp)) })
            }
        }
    }
}

@Composable
private fun NanoRow() {
    val scope = rememberCoroutineScope()
    ListItem(
        headlineContent = { Text("Gemini Nano") },
        supportingContent = { Text(Nano.status.ifEmpty { if (Nano.ready) "Ready, on this phone" else "Checked when you first use AI" }) },
        trailingContent = when {
            Nano.needsDownload -> { { TextButton(Nano::download) { Text("Download") } } }
            !Nano.ready -> { { TextButton({ scope.launch { Nano.prepare() } }) { Text("Check") } } }
            else -> null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SyncRow() {
    val p = App.prefs
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) { p.sync = true; Sync.start() } }
    val ctx = LocalContext.current
    SwitchRow("Sync with your other devices", "This phone and your monitor, or a TV: on the same Wi-Fi or the phone's hotspot", p.sync) { on ->
        if (on && Sync.needsPermission(ctx)) return@SwitchRow ask.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        p.sync = on
        if (on) Sync.start() else Sync.stop()
    }
}

/** Each paired device: its sync state, Sync now and Forget (with Undo); then Pair a new device. */
@Composable
private fun PairedDevices() {
    LaunchedEffect(Unit) { Sync.discover() }
    Column {
        Sync.peers.forEach { peer ->
            ListItem(
                headlineContent = { Text(peer.name) },
                supportingContent = { Text(Sync.status[peer.fp] ?: if (peer.synced > 0) "Last synced " + DateUtils.getRelativeTimeSpanString(peer.synced) else "Not synced yet") },
                leadingContent = { Icon(painterResource(R.drawable.ic_devices), null) },
                trailingContent = {
                    Row {
                        TextButton({ Sync.syncAll() }) { Text("Sync now") }
                        TextButton({ Sync.forget(peer); Snack.show("${peer.name} forgotten", "Undo") { Sync.peers += peer } }) { Text("Forget") }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            if (peer in Sync.nearby()) ActionRow(R.drawable.ic_cast, "Remote for ${peer.name}") { Sheets.remote = peer }
            if (Sync.canUpdate(peer)) ActionRow(R.drawable.ic_download, "Install Atube ${BuildConfig.VERSION_NAME} on ${peer.name}", sub = "It has ${peer.verName.ifBlank { "an older one" }}") { Sync.installOn(peer) }
            if (Session.signedIn) ActionRow(R.drawable.ic_account_circle, "Send sign-in to ${peer.name}") { Sheets.signInTo = peer }
        }
        ActionRow(R.drawable.ic_add, "Pair a new device") { Sheets.pairing = true }
    }
}

/** The phone as a paired device's remote: its player, and a search that opens there. ponytail: no D-pad or cursor. */
@Composable
fun RemoteSheet(peer: Peer? = Sheets.remote, onDismiss: () -> Unit = { Sheets.remote = null }) {
    var q by remember { mutableStateOf("") }
    GlassSheet(peer != null, onDismiss, title = peer?.let { "Remote for ${it.name}" }) {
        val p = peer ?: return@GlassSheet
        Row(Modifier.fillMaxWidth().padding(vertical = Space.s), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(
                Triple(R.drawable.ic_skip_previous, "Previous video", Remote("prev")),
                Triple(R.drawable.ic_replay_10, "Back 10 seconds", Remote("seek", -10_000)),
                Triple(R.drawable.ic_play_arrow_fill, "Play or pause", Remote("playPause")),
                Triple(R.drawable.ic_forward_10, "Forward 10 seconds", Remote("seek", 10_000)),
                Triple(R.drawable.ic_skip_next, "Next video", Remote("next")),
            ).forEach { (icon, label, r) -> IconButton({ Sync.remote(p, r) }) { Icon(painterResource(icon), label) } }
        }
        SearchField(q, { q = it }, "Search on ${p.name}", onSearch = { if (q.isNotBlank()) { Sync.remote(p, Remote("search", q = q.trim())); q = "" } })
    }
}

/** Asks first: the Google sign-in goes to another device, which may get both signed out. */
@Composable
fun SendSignInSheet(peer: Peer? = Sheets.signInTo, onDismiss: () -> Unit = { Sheets.signInTo = null }) = GlassSheet(peer != null, onDismiss, title = "Send sign-in") {
    val p = peer ?: return@GlassSheet
    Text(
        "This copies your Google sign-in to ${p.name}, and it's used there once someone there accepts. Google may sign both devices out if it notices.",
        Modifier.padding(horizontal = Space.l), style = MaterialTheme.typography.bodyMedium,
    )
    Row(Modifier.padding(Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Button({ Sync.sendSession(p); onDismiss() }) { Text("Send") }
        OutlinedButton(onDismiss) { Text("Cancel") }
    }
}

/**
 * Pairing, on both devices at once: each opens this; one taps the other in the list (or the gateway, on a phone's
 * hotspot); both screens then show a code, and "Codes match" on each pairs them.
 */
@Composable
fun PairSheet(visible: Boolean = Sheets.pairing, onDismiss: () -> Unit = { Sheets.pairing = false }) {
    LaunchedEffect(visible) { if (visible) Sync.startPairing() else Sync.stopPairing() }
    var left by remember { mutableIntStateOf(120) }
    LaunchedEffect(visible, Sync.pairingUntil) {
        while (visible) { left = ((Sync.pairingUntil - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0); delay(1000) }
    }
    GlassSheet(visible, { Sync.stopPairing(); onDismiss() }, title = "Pair a new device") {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = Space.l)) {
            val pending = Sync.pending
            if (pending != null) {
                Text("Does ${pending.name} show this code?", Modifier.padding(horizontal = Space.l), style = MaterialTheme.typography.titleMedium)
                Text(pending.code.chunked(3).joinToString(" "), Modifier.padding(Space.l).semantics { contentDescription = "Code " + pending.code.toList().joinToString(" ") }, style = MaterialTheme.typography.displayMedium)
                Row(Modifier.padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Button({ Sync.confirm(); Snack.show("Paired with ${pending.name}"); onDismiss() }) { Text("Codes match") }
                    OutlinedButton({ Sync.reject() }) { Text("They differ") }
                }
                return@Column
            }
            Text(
                if (left > 0) "On the other device, open Settings › Devices & sync › Pair a new device too (open for ${left / 60}:${"%02d".format(left % 60)})." else "Pairing ended. Close this and try again.",
                Modifier.padding(horizontal = Space.l, vertical = Space.s), style = MaterialTheme.typography.bodyMedium,
            )
            Sync.pairError?.let { Text(it, Modifier.padding(horizontal = Space.l), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Sync.found.filter { it.pairing }.forEach { f -> ActionRow(R.drawable.ic_devices, f.name, sub = "Tap to pair") { Sync.pairWith(f.host, f.port, f.name) } }
            ActionRow(R.drawable.ic_devices, "Through the network's gateway", sub = "When this device is on the other one's hotspot") { Sync.pairWithGateway() }
        }
    }
}

@Composable
private fun NewVideosRow() {
    val p = App.prefs
    val ctx = LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    SwitchRow("New videos", "Checks every hour and tells you about new videos; signed in, YouTube's own notifications, replies too", p.notifyNew) { on ->
        p.notifyNew = on
        scheduleNewVideos(ctx)
        if (on && Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Battery savers (Xiaomi's above all) hold the hourly check back for days; asking to be left out lets it run.
    val pm = ctx.getSystemService(PowerManager::class.java)
    var exempt by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { exempt = pm.isIgnoringBatteryOptimizations(ctx.packageName) }
    if (p.notifyNew && !exempt) InfoRow(
        "Alerts may come late", "The battery saver holds back Atube's checks. On Xiaomi phones also turn on Autostart in the app's info.",
        "Allow" to { runCatching { ask.launch(android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:${ctx.packageName}"))) } },
    )
}

@Composable
private fun BackupRow() {
    val ctx = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(exportBackup(ctx).toByteArray()) } }
            .onSuccess { Snack.show("Backup saved") }.onFailure { Snack.show("Couldn't save the backup: ${it.message}") }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                importBackup(ctx, io { ctx.contentResolver.openInputStream(uri)!!.use { it.reader().readText() } })
                Snack.show("Backup restored")
                activity?.recreate() // every screen reads the restored settings
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Snack.show("Couldn't restore: ${e.message}")
            }
        }
    }
    Column {
        InfoRow("Settings and data", "Settings, the subscriptions on this phone, watch progress, groups and feed rules, in one file. Your account's sign-in is never in it.")
        Row(Modifier.padding(horizontal = 8.dp)) {
            TextButton({ save.launch("atube-backup-${LocalDate.now()}.json") }) { Text("Save a backup") }
            TextButton({ restore.launch(arrayOf("application/json", "application/octet-stream", "text/*")) }) { Text("Restore") }
        }
        Note("Watch progress stays on this phone. Restoring a backup replaces it, and its subscriptions are added to yours.")
    }
}

/** Every row of Settings, page by page (the home page lists the pages). */
private fun settingsList(): List<Setting> {
    val p = App.prefs
    val account = Category.Account
    val look = Category.Appearance
    val player = Category.Player
    val gestures = Category.Gestures
    val feeds = Category.Feeds
    val privacy = Category.Privacy
    return listOf(
        Setting(account, "Google account", "sign in out youtube profile") { AccountCard() },

        Setting(look, "Language", "language русский հայերեն english язык լեզու") {
            val ctx = LocalContext.current
            ChoiceRow("Language", languages, p.lang) { p.lang = it; I18n.use(ctx, it); initExtractor() }
        },
        Setting(look) { Header("Colors") },
        Setting(look, "Theme", "mode dark light black night system amoled") { ThemeRow() },
        Setting(look, "Colors", "color accent wallpaper dynamic material you seed custom pick hex") { ColorsRow() },
        Setting(look, "Style", "palette tonal vibrant expressive neutral rainbow fruit salad monochrome fidelity", { !wallpaperOn() }) {
            ChoiceRow("Style", PaletteStyle.entries.map { it.name to STYLE_NAMES.getValue(it) }, p.paletteStyle) { p.paletteStyle = it }
        },
        Setting(look, "Contrast", "accessibility high medium readable", { !wallpaperOn() }) { ContrastRow() },
        Setting(look, "Saved themes", "save share code import export") { SavedThemes() },
        Setting(look, "Colors from the video", "player thumbnail dynamic") {
            SwitchRow("Colors from the video", "The player takes its colors from the video's thumbnail", p.videoColors) { p.videoColors = it }
        },
        Setting(look, "Ambient glow", "light video colors behind player") {
            SwitchRow("Ambient glow", "A soft light in the video's colors behind the player (dark themes)", p.ambient) { p.ambient = it }
        },
        Setting(look, "Reduce transparency", "glass blur solid battery") {
            SwitchRow("Reduce transparency", "Solid bars and sheets instead of frosted glass. Battery saver turns this on by itself.", p.reduceTransparency) { p.reduceTransparency = it }
        },
        Setting(look) { Header("Layout") },
        Setting(look, "Display size", "ui zoom bigger larger buttons search screen car monitor") {
            ChoiceRow("Display size", listOf(85, 100, 115, 130, 150).map { it to "$it %" }, p.uiSize) { p.uiSize = it }
        },
        Setting(look) { Note("Everything bigger or smaller: search, buttons, cards and text. Long car screens start at 115 %.") },
        Setting(look, "Text size", "font bigger smaller larger") {
            ChoiceRow("Text size", listOf(80, 90, 100, 115, 130, 150).map { it to "$it %" }, p.textSize) { p.textSize = it }
        },
        Setting(look) { Note("90 % is the default, a step smaller like YouTube's app. Captions follow it.") },
        Setting(look, "Card size", "pinch thumbnails bigger smaller reset") {
            InfoRow(
                "Card size", if (p.cardSize > 0) "Your size, set by pinching a feed" else "Automatic. Pinch a feed with two fingers for bigger or smaller cards.",
                ("Reset" to { p.cardSize = 0 }).takeIf { p.cardSize > 0 },
            )
        },
        Setting(look, "Grid", "columns list rows cards") { SwitchRow("Grid", "Cards in columns. Off shows a list of rows.", p.grid) { p.grid = it } },
        Setting(look, "Compact", "density smaller") { SwitchRow("Compact", "Smaller cards and thumbnails", p.compact) { p.compact = it } },
        Setting(look, "Tabs", "tab bar order start hide") { TabEditor() },
        Setting(look) { Header("Home screen") },
        Setting(look, "App icon", "launcher icon color") { AppIconRow() },

        Setting(player, "Default quality", "resolution 1080p 720p hd 4k") {
            ChoiceRow("Default quality", listOf(0 to "Auto (up to 1080p)") + listOf(2160, 1440, 1080, 720, 480, 360).map { it to "${it}p" }, p.quality) { p.quality = it }
        },
        Setting(player, "On mobile data", "data saver quality metered") {
            ChoiceRow("On mobile data", listOf(0 to "Same as Wi-Fi") + listOf(720, 480, 360, 240).map { it to "Up to ${it}p" }, p.qualityMobile) { p.qualityMobile = it }
        },
        Setting(player, "Autoplay recommendations", "next up autoplay") {
            SwitchRow("Autoplay recommendations", "When a video ends and nothing is queued, play a recommended one. The queue and playlists always continue.", p.autoplay) { p.autoplay = it }
        },
        Setting(player, "When you leave the app", "background picture in picture pip audio pause home") {
            ChoiceRow("When you leave the app", listOf("pip" to "Picture-in-picture", "audio" to "Keep playing audio", "pause" to "Pause"), p.onLeave) { p.onLeave = it }
        },
        Setting(player) { Header("Sound") },
        Setting(player, "Sound tools", "equalizer eq bass boost louder volume stable normalize loudness") { SoundRows() },
        Setting(player) { Header("Captions") },
        Setting(player, "Your own caption style", "captions subtitles style custom") {
            SwitchRow("Your own caption style", "Off follows the phone's caption settings", p.capCustom) { p.capCustom = it }
        },
        Setting(player, "Caption size", "captions subtitles bigger smaller", { p.capCustom }) {
            ChoiceRow("Size", listOf(75, 100, 125, 150, 200).map { it to "$it %" }, p.capSize) { p.capSize = it }
        },
        Setting(player, "Caption colors", "captions subtitles text background opacity", { p.capCustom }) { CaptionColors() },
        Setting(player, "Caption edge", "captions subtitles outline shadow", { p.capCustom }) {
            ChoiceRow("Edge", listOf("none" to "None", "outline" to "Outline", "shadow" to "Shadow"), p.capEdge) { p.capEdge = it }
        },
        Setting(player) { CaptionSample() },

        Setting(gestures) { Header("Gestures") },
        *Slot.entries.map { slot ->
            Setting(gestures, slot.title, "gesture swipe tap " + slot.choices.joinToString(" ") { it.label }) {
                ChoiceRow(slot.title, slot.choices.map { it to it.label }, p.act(slot)) { p.useAct(slot, it) }
            }
        }.toTypedArray(),
        Setting(gestures, "Double-tap seeks", "seek seconds skip forward back") {
            ChoiceRow("Double-tap seeks", listOf(5, 10, 15, 30).map { it to "$it seconds" }, p.seekStep) { p.seekStep = it }
        },
        Setting(gestures) {
            Note(
                "Two fingers: left is forward and right is back; with the tap on pause or play, a two-finger double-tap on a side jumps a chapter. " +
                    "Always on the video: double-tap a side to seek, hold for 2× speed, slide sideways to scrub, pinch to fill the screen; in fullscreen, swipe down in the middle to leave. " +
                    "Swipe the mini player down to close it. In feeds: swipe a video left to hide it or right to add it to the queue, pinch for bigger or smaller cards, and tap the tab again to go back to the top.",
            )
        },

        Setting(gestures) { Header("Player buttons") },
        Setting(gestures, "Player buttons", "buttons controls previous next captions speed repeat sound only picture in picture fullscreen lock") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("The buttons on the video; minimize, play or pause and the player settings always show.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn.entries.forEach { b -> FilterChip(b.name in p.buttons, { p.buttons = if (b.name in p.buttons) p.buttons - b.name else p.buttons + b.name }, { Text(b.label) }) }
                }
            }
        },

        Setting(feeds) { Header("SponsorBlock") },
        Setting(feeds, "Skip sponsored segments", "sponsorblock sponsor skip ads") {
            SwitchRow("Skip sponsored segments", "Only a 4-character hash prefix of the video id is sent to sponsor.ajay.app", p.sponsorBlock) { p.sponsorBlock = it }
        },
        Setting(feeds, "SponsorBlock categories", "self promotion interaction reminder", { p.sponsorBlock }) { SponsorChips(SB_DEFAULT) },
        Setting(feeds) { Header("Feeds") },
        Setting(feeds, "Better titles (DeArrow)", "clickbait titles dearrow") {
            SwitchRow("Better titles (DeArrow)", "Titles the community wrote instead of clickbait. Asked with the same 4-character hash prefix as SponsorBlock.", p.dearrow) { p.dearrow = it }
        },
        Setting(feeds, "DeArrow thumbnails", "clickbait thumbnails", { p.dearrow }) {
            SwitchRow("DeArrow thumbnails", "Community-picked frames instead of clickbait thumbnails. Loading them sends each video's id to dearrow-thumb.ajay.app.", p.dearrowThumbs) { p.dearrowThumbs = it }
        },
        Setting(feeds) { Header("Hide in all feeds") },
        Setting(feeds, "Hide live streams", "hide live streams feeds home subscriptions up next notifications") {
            SwitchRow("Hide live streams", "In Home, Subscriptions, Up next and Notifications; search and channels still show them", p.hideLive) { v -> changeFeedFilter { p.hideLive = v } }
        },
        Setting(feeds, "Hide upcoming", "hide premieres upcoming scheduled streams feeds") {
            SwitchRow("Hide upcoming", "Premieres and streams that haven't started", p.hidePremieres) { v -> changeFeedFilter { p.hidePremieres = v } }
        },
        Setting(feeds, "Hide watched", "hide watched seen videos feeds") {
            SwitchRow("Hide watched", "Videos you've seen 90% of", p.hideWatched) { p.hideWatched = it }
        },
        Setting(feeds, "Dim watched", "dim fade watched seen videos") {
            SwitchRow("Dim watched", "Watched videos look faded wherever they show", p.dimWatched) { p.dimWatched = it }
        },
        Setting(feeds, "Show dislikes", "return youtube dislike count") {
            SwitchRow("Show dislikes", "Estimated counts from Return YouTube Dislike. Sends each video's id to returnyoutubedislikeapi.com.", p.dislikes) { p.dislikes = it }
        },
        Setting(feeds, "Hide Shorts", "shorts vertical feeds") {
            SwitchRow("Hide Shorts", "In Home, Subscriptions, Up next and notifications. Search still shows them.", p.hideShorts) { p.hideShorts = it }
        },
        Setting(feeds, "Muted words and channels", "mute block filter hide words channels") { FeedRules() },
        Setting(feeds, "Subscriptions filters", "length live premieres watched minutes") {
            InfoRow("Subscriptions filters", "Length, live streams, premieres and watched videos in Subscriptions", "Open" to { Sheets.filters = true })
        },
        Setting(feeds) { Header("New videos") },
        Setting(feeds, "New videos", "notifications alerts subscriptions bell") { NewVideosRow() },

        Setting(privacy, "Incognito", "private history searches resume") {
            SwitchRow("Incognito", "Nothing new is kept: no history, searches or resume points. It ends when Atube restarts, or after 90 minutes away.", Incognito.on) { Incognito.on = it }
        },
        Setting(privacy, "Watch history", "history watched clear") {
            val ctx = LocalContext.current
            InfoRow(
                "Watch history", if (Watched.size == 0) "Empty" else "${Watched.history().size} videos, kept on this phone (Library › History)",
                ("Clear" to fun() {
                    val all = Watched.history()
                    Watched.clear()
                    Shortcuts.clear(ctx)
                    Snack.show("History cleared", "Undo") { Watched.addAll(all) }
                }).takeIf { Watched.size > 0 },
            )
        },
        Setting(privacy) { Header("Watch time") },
        Setting(privacy, "Daily limit", "watch time limit hours screen time wellbeing") {
            ChoiceRow("Daily limit", listOf(0 to "Off", 60 to "1 hour", 120 to "2 hours", 180 to "3 hours"), p.dailyLimit) { p.dailyLimit = it }
        },
        Setting(privacy, "Take a break", "break reminder pause watch time wellbeing") {
            ChoiceRow("Remind me to take a break", listOf(0 to "Off", 30 to "Every 30 minutes", 60 to "Every hour", 90 to "Every 90 minutes"), p.breakAfter) { p.breakAfter = it }
        },
        Setting(privacy, "Bedtime", "bedtime sleep night reminder wellbeing") {
            ChoiceRow("Bedtime reminder", listOf("" to "Off", "1320-360" to "10 PM to 6 AM", "1380-420" to "11 PM to 7 AM", "0-420" to "Midnight to 7 AM"), p.bedtime) { p.bedtime = it }
        },
        Setting(privacy) { Note("Gentle: the limit and the break pause the video once, with a button to go on; bedtime only asks. Never while Android Auto or the car's screen is in use. Your time shows on the You tab.") },
        Setting(privacy, "App lock", "lock fingerprint face pin password biometric security") { AppLockRow() },
        Setting(privacy, "Lock after", "lock delay minutes away", { p.appLock }) {
            ChoiceRow("Lock again after", listOf(0 to "At once", 1 to "1 minute", 5 to "5 minutes", 15 to "15 minutes", 60 to "1 hour"), p.lockAfter) { p.lockAfter = it }
        },
        Setting(privacy, "Hidden videos", "swiped away show again") {
            InfoRow(
                "Hidden videos", if (Local.hidden.isEmpty()) "None. Swipe a video left in a feed to hide it." else "${Local.hidden.size} swiped away",
                ("Show again" to fun() {
                    val all = Local.hidden.toList()
                    Local.hidden.clear(); Local.save()
                    Snack.show("Hidden videos show again", "Undo") { Local.hidden.addAll(all); Local.save() }
                }).takeIf { Local.hidden.isNotEmpty() },
            )
        },
        Setting(privacy, "Search history", "searches clear") {
            InfoRow(
                "Search history", if (Local.searches.isEmpty()) "None yet, kept on this phone" else "${Local.searches.size} searches, kept on this phone",
                ("Clear" to fun() {
                    val all = Local.searches.toList()
                    Local.clearSearches()
                    Snack.show("Search history cleared", "Undo") { Local.searches.addAll(all); Local.save() }
                }).takeIf { Local.searches.isNotEmpty() },
            )
        },

        Setting(Category.Downloads, "Cut sponsor segments", "sponsorblock remove cut sponsor downloads") {
            SwitchRow("Cut sponsor segments", "Downloads leave out the SponsorBlock parts that playback skips (Feeds & content). The video id's hash prefix goes to SponsorBlock.", p.dlCutSponsors) { p.dlCutSponsors = it }
        },
        Setting(Category.Downloads, "Wi-Fi only", "wifi mobile data metered downloads wait") {
            SwitchRow("Wi-Fi only", "Downloads wait for Wi-Fi. A phone's hotspot counts as mobile data.", p.dlWifiOnly) { p.dlWifiOnly = it }
        },
        Setting(Category.Downloads, "Captions in videos", "subtitles captions embed downloads") {
            SwitchRow("Captions in videos", "Your language and English, inside the video file (made by people, else automatic)", p.dlSubs) { p.dlSubs = it }
        },
        Setting(Category.Downloads) { Header("Auto-downloads") },
        Setting(Category.Downloads, "Auto-downloads", "auto download new videos channels wifi offline") { AutoDownloads() },
        Setting(Category.Downloads, "Auto-download quality", "auto download quality 720p 1080p audio", { Local.autoDl.isNotEmpty() }) {
            ChoiceRow("Quality", listOf("720" to "Up to 720p", "1080" to "Up to 1080p", "audio" to "Audio only (M4A)"), p.autoDlPreset) { p.autoDlPreset = it }
        },
        Setting(Category.Downloads, "Only while charging", "auto download charging battery offline mix", { Local.autoDl.isNotEmpty() || p.offlineMix }) {
            SwitchRow("Only while charging", "Auto-downloads and the offline mix, besides Wi-Fi", p.autoDlCharging) { p.autoDlCharging = it }
        },
        Setting(Category.Downloads) { Header("Offline mix") },
        Setting(Category.Downloads, "Offline mix", "offline mix night wifi download for you travel flight") {
            val ctx = LocalContext.current
            SwitchRow("Offline mix", "Each night on Wi-Fi: a few videos you'd likely watch, ready offline, gone once watched. Up to 2 GB.", p.offlineMix) {
                p.offlineMix = it
                scheduleOfflineMix(ctx)
            }
        },
        Setting(Category.Downloads, "Offline mix size", "offline mix how many videos quality", { p.offlineMix }) {
            Column {
                ChoiceRow("How many", listOf(5 to "5 videos", 10 to "10 videos", 20 to "20 videos"), p.mixCount) { p.mixCount = it }
                ChoiceRow("Quality", listOf(480 to "Up to 480p", 720 to "Up to 720p"), p.mixQuality) { p.mixQuality = it }
            }
        },
        Setting(Category.Downloads, "Build now", "offline mix build now", { p.offlineMix }) {
            val ctx = LocalContext.current
            InfoRow("Build the mix now", "Instead of tonight. It downloads on Wi-Fi.", "Build now" to { buildMixNow(ctx); Snack.show("Building the offline mix") })
        },
        Setting(Category.Downloads, "Save to", "folder where files sd card storage movies music download") {
            val ctx = LocalContext.current
            val vols = remember { volumes(ctx) }
            InfoRow("Save to: ${placeLabel(p.dlPlace, p.dlVolume, vols)}", "Also in the phone's Files, Gallery and music apps. Change it on the Downloads tab (Save to).")
        },

        Setting(Category.Ai, "Gemini Nano", "on-device ai aicore summary") { NanoRow() },
        Setting(Category.Ai) { Note("Summaries, questions, chapters, comment digests and plain-words feed rules run on the phone (Android AICore), from the video's captions.") },
        Setting(Category.Ai, "Gemini API key", "key google ai studio translate ask") { GeminiKey() },
        Setting(Category.Ai, "Order For you with Gemini Nano", "for you recommendations home nano order") {
            SwitchRow("Order For you with Gemini Nano", "Signed out, Home's For you is put in order on the phone from your recent videos. The Gemini API is never asked: your history stays here.", p.forYouNano) { p.forYouNano = it }
        },

        Setting(Category.Devices, "Sync with your other devices", "sync devices monitor phone pair watch history playlists") { SyncRow() },
        Setting(Category.Devices, "This device's name", "device name rename sync", { p.sync }) {
            OutlinedTextField(
                p.deviceName, { p.deviceName = it.take(40) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).typing(),
                label = { Text("This device's name") }, placeholder = { Text(android.os.Build.MODEL) }, singleLine = true,
            )
        },
        Setting(Category.Devices, "Paired devices", "paired devices forget sync now", { p.sync }) { PairedDevices() },
        Setting(Category.Devices) {
            Note("Paired devices share watch history and resume points, the subscriptions and playlists kept on this phone, groups, feed rules, bells and watch time, on the same Wi-Fi or the phone's hotspot, with no server in between. Each device has its own key; pairing compares a code on both screens.")
        },
        Setting(Category.Backup, "Back up and restore", "backup restore export import file settings") { BackupRow() },
        Setting(Category.Backup, "Import from another app", "import newpipe libretube freetube takeout subscriptions playlists history") {
            val import = rememberImport()
            Column {
                InfoRow(
                    "Import from another app",
                    "Subscriptions, playlists and watch history from NewPipe (its backup .zip or subscriptions .json), LibreTube (its backup .json), " +
                        "FreeTube (its .db files) or Google Takeout (subscriptions.csv). Only what's new is added.",
                )
                TextButton(import, Modifier.padding(horizontal = 8.dp)) { Text("Choose a file") }
            }
        },

        Setting(Category.Advanced, "Stats for nerds and fine speed", "expert advanced stats nerds codec bitrate speed slider") {
            SwitchRow("Stats for nerds and fine speed", "In the player's settings: the stream's details, and a speed slider from 0.25× to 4×", p.expert) { p.expert = it }
        },
        Setting(Category.Advanced, "Fine-tune colors", "expert advanced secondary tertiary neutral colors", { !wallpaperOn() }) { FineTune() },
        Setting(Category.Advanced, "Backup player", "backup player yt-dlp fallback playback error 403") {
            SwitchRow("Backup player", "When a video won't load, yt-dlp (the downloads' engine) tries to find its streams. No quality menu, captions or chapters then.", p.backupPlayer) { p.backupPlayer = it }
        },
        Setting(Category.Advanced, "More SponsorBlock categories", "expert advanced sponsorblock intro outro preview filler music hook", { p.sponsorBlock }) {
            SponsorChips(SB_CATEGORIES.keys - SB_DEFAULT)
        },
        Setting(Category.Advanced, "Download engine", "expert advanced engine yt-dlp update") {
            InfoRow("Download engine", Engine.status.ifEmpty { "yt-dlp starts with the first download and updates itself daily" }, "Update now" to fun() { Engine.updateNow() })
        },
        Setting(Category.Advanced, "Show tips again", "expert advanced tips hints help") {
            InfoRow(
                "Show tips again", if (p.tipsSeen.isEmpty()) "No tips dismissed" else "${p.tipsSeen.size} dismissed",
                ("Show again" to { p.tipsSeen = emptySet() }).takeIf { p.tipsSeen.isNotEmpty() },
            )
        },
    )
}

/**
 * SponsorBlock's categories, each with its choice: skip, mute or show (a colored part with a Skip button), or off; a
 * highlight, a whole-video label and viewers' chapters show or not.
 */
@Composable
private fun SponsorChips(cats: Collection<String>) {
    val p = App.prefs
    cats.forEach { c ->
        val options = if (c in SB_MARKS) listOf("show" to "Show", "off" to "Off") else listOf("skip" to "Skip", "mute" to "Mute", "show" to "Show", "off" to "Off")
        ChoiceRow(SB_CATEGORIES.getValue(c).label, options, sbChoice(c)) { v -> p.sbActions = p.sbActions.filterNot { it.startsWith("$c=") }.toSet() + "$c=$v" }
    }
}

/** A page's state of mind in a few words, under its name on the home page. */
@Composable
private fun Category.summary(): String {
    val p = App.prefs
    return when (this) {
        Category.Account -> Session.name?.let { "Signed in as $it" } ?: "Not signed in"
        Category.Appearance -> listOf(
            p.theme.label,
            if (wallpaperOn()) "Wallpaper colors" else PRESETS.firstOrNull { it.second == p.seed }?.first ?: "Your color",
            "Size ${p.uiSize} %", "Text ${p.textSize} %",
        ).joinToString(" · ")
        Category.Player -> listOfNotNull(
            if (p.quality == 0) "Auto quality" else "${p.quality}p", "${p.qualityMobile}p on mobile data".takeIf { p.qualityMobile > 0 },
            p.eqPreset.ifEmpty { null }, "boost".takeIf { p.boostDb > 0 }, "stable volume".takeIf { p.stableVolume },
        ).joinToString(" · ")
        Category.Gestures -> "What each swipe and tap does, and the player's buttons"
        Category.Feeds -> listOfNotNull("SponsorBlock".takeIf { p.sponsorBlock }, "DeArrow".takeIf { p.dearrow }, "New-video alerts".takeIf { p.notifyNew })
            .joinToString(" · ").ifEmpty { "SponsorBlock, DeArrow and muted words" }
        Category.Privacy -> if (Incognito.on) "Incognito is on" else "History, incognito, hidden videos and searches"
        Category.Downloads -> listOfNotNull("Saved to " + placeLabel(p.dlPlace, p.dlVolume, emptyList()), "${Local.autoDl.size} auto-download channels".takeIf { Local.autoDl.isNotEmpty() }, "sponsors cut".takeIf { p.dlCutSponsors }).joinToString(" · ")
        Category.Ai -> (if (Nano.ready) "Gemini Nano ready" else "Gemini Nano") + " · " + (if (Secrets.geminiKey.isNotBlank()) "API key saved" else "No API key")
        Category.Backup -> "Save or restore your data, or import it from NewPipe, LibreTube or FreeTube"
        Category.Devices -> if (!p.sync) "Off" else Sync.peers.joinToString(", ") { it.name }.ifEmpty { "On · no devices paired yet" }
        Category.Advanced -> "Stats for nerds, fine-tune colors, the download engine, tips"
    }
}

/**
 * Settings: a home page (search, the pages, About) or one page. `s` keeps the scroll and the search, so coming back
 * finds them as they were. Wide (840 dp and more): the pages on the left and the open one beside them.
 */
@Composable
fun SettingsScreen(s: Screen.Settings, padding: PaddingValues) {
    val all = remember { settingsList() }
    BarsFollow(s.list)
    @Composable
    fun Rows(page: Category) = LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = padding) {
        items(all.filter { it.category == page && it.shown() }, key = { all.indexOf(it) }) { it.ui() }
    }
    val page = s.category
    if (page != null) return Rows(page)
    BoxWithConstraints {
        val wide = maxWidth >= 840.dp
        val open: (Category) -> Unit = { c -> if (wide) { s.pane = c; s.query = "" } else nav.push(Screen.Settings(c)) }
        Row {
            LazyColumn(Modifier.then(if (wide) Modifier.width(360.dp) else Modifier.weight(1f)).fillMaxHeight().imePadding(), s.list, contentPadding = padding) {
                item(key = "intro") { PageIntro("MAKE IT YOURS", "Settings", "Tune your viewing experience.", Modifier.padding(horizontal = Space.l)) }
                item(key = "search") { SearchField(s.query, { s.query = it }, "Search settings") }
                if (s.query.isBlank() || wide) {
                    items(Category.entries, key = { it.name }) { c ->
                        ListItem(
                            headlineContent = { Text(c.title) },
                            supportingContent = { Text(c.summary(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(painterResource(c.icon), null) },
                            modifier = Modifier.padding(horizontal = Space.l, vertical = 4.dp).clip(MaterialTheme.shapes.large).clickable { open(c) },
                            colors = ListItemDefaults.colors(containerColor = if (wide && s.query.isBlank() && c == s.pane) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                        )
                    }
                    item(key = "about") {
                        InfoRow(
                            "Atube ${BuildConfig.VERSION_NAME}",
                            "Free software (GPL-3.0). Built on NewPipeExtractor, yt-dlp, SponsorBlock, DeArrow and Return YouTube Dislike. Not affiliated with YouTube.",
                        )
                    }
                } else hits(all, s.query, open)
            }
            if (wide) Box(Modifier.weight(1f).fillMaxHeight()) {
                if (s.query.isBlank()) Rows(s.pane) else LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = padding) { hits(all, s.query, open) }
            }
        }
    }
}

/** Search results: the matching rows themselves, under their page's name. */
private fun LazyListScope.hits(all: List<Setting>, q: String, open: (Category) -> Unit) {
    val hits = all.filter { it.title.isNotEmpty() && it.shown() && matches(q, "${it.title} ${tr(it.title)}", it.words) }
    if (hits.isEmpty()) item(key = "none") { Note("No setting matches “${q.trim()}”.") }
    hits.groupBy { it.category }.forEach { (c, rows) ->
        item(key = "in ${c.name}") {
            Text(
                "${c.title} ›", Modifier.fillMaxWidth().clickable { open(c) }.padding(start = Space.l, top = Space.xl, bottom = Space.xs),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
            )
        }
        items(rows, key = { all.indexOf(it) }) { it.ui() }
    }
}
