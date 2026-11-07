package com.atube

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Tab(val label: String, val icon: Int, val selectedIcon: Int) {
    Home("Home", R.drawable.ic_home, R.drawable.ic_home_fill),
    Subs("Subscriptions", R.drawable.ic_subscriptions, R.drawable.ic_subscriptions_fill),
    /** "You" since 0.12 (YouTube's name); the enum keeps its name, which settings and backups store. */
    Library("Library", R.drawable.ic_video_library, R.drawable.ic_video_library),
    Downloads("Downloads", R.drawable.ic_download, R.drawable.ic_download),
}

/** The player's optional buttons (Settings › Gestures & controls), in the order they show. */
enum class Btn(val label: String) {
    Seek("Back and forward"), Previous("Previous video"), Next("Next video"), Captions("Captions"), Speed("Speed"),
    Repeat("Repeat"), SoundOnly("Sound only"), Pip("Picture-in-picture"), Fullscreen("Fullscreen"), Lock("Lock (fullscreen)"),
}

/** The tabs shown, in order: Home and You can't be hidden, since every screen is reachable from them. */
fun visibleTabs(order: List<Tab>, hidden: Set<Tab>) = order.filter { it !in hidden || it == Tab.Home || it == Tab.Library }

/** The buttons shown until some are chosen (0.13 added Previous and Captions; a saved choice stays as it was). */
val BTN_DEFAULT = setOf(Btn.Seek, Btn.Previous, Btn.Next, Btn.Captions, Btn.Pip, Btn.Fullscreen, Btn.Lock).map { it.name }.toSet()

/**
 * A screen at least 2.4 times as long as it's high: 12.3-inch car monitors (1920×720), not phones (20:9 = 2.2).
 * ponytail: a 16:9 monitor isn't caught; Display size is set by hand there.
 */
fun longScreen(px: Pair<Int, Int>) = maxOf(px.first, px.second) >= 2.4f * minOf(px.first, px.second)

/** Settings, saved in SharedPreferences and read as Compose state so the UI follows every change. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    /** A TV gets bigger text and cards, and pauses on leaving (no picture-in-picture there). */
    private val tv = isTv(ctx)

    private fun <T> pref(key: String, def: T, get: SharedPreferences.(String, T) -> T, put: SharedPreferences.Editor.(String, T) -> Any?) =
        object : ReadWriteProperty<Any?, T> {
            private val state = mutableStateOf(sp.get(key, def))
            override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
            override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
                state.value = value
                sp.edit().apply { put(key, value) }.apply()
            }
        }

    private fun bool(key: String, def: Boolean) = pref(key, def, SharedPreferences::getBoolean, SharedPreferences.Editor::putBoolean)
    private fun int(key: String, def: Int) = pref(key, def, SharedPreferences::getInt, SharedPreferences.Editor::putInt)
    private fun str(key: String, def: String) = pref(key, def, { k, d -> getString(k, d)!! }, SharedPreferences.Editor::putString)

    /** The model Ask Gemini tries first; empty = Auto (`flashModels`). */
    var geminiModel by str("geminiModel", "")

    /** The app's language ([languages]); Russian unless chosen. */
    var lang by str("lang", "ru")

    private var themeRaw by str("theme", ThemeMode.System.name)
    var theme: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.name == themeRaw } ?: ThemeMode.System
        set(v) { themeRaw = v.name }
    /** The Wallpaper colors source (Android 12+) of the theme builder. */
    var dynamicColor by bool("dynamicColor", true)
    // The rest of the theme builder (Settings › Appearance; see Look)
    var seed by int("seed", AZURE)
    var paletteStyle by str("paletteStyle", "TonalSpot")
    /** -1 follows the system (Android 14+); 0, 1, 2 are Standard, Medium and High. */
    var contrast by int("contrast", -1)
    var seed2 by int("seed2", 0)
    var seed3 by int("seed3", 0)
    var seedNeutral by int("seedNeutral", 0)
    var look: Look
        get() = Look(theme, dynamicColor, seed, paletteStyle, contrast, seed2, seed3, seedNeutral)
        set(l) {
            theme = l.mode; dynamicColor = l.wallpaper; seed = l.seed; paletteStyle = l.style; contrast = l.contrast
            seed2 = l.secondary; seed3 = l.tertiary; seedNeutral = l.neutral
        }
    /** Saved looks, one share code per line (`codeOf`). */
    var savedThemes by str("savedThemes", "")
    /** The player takes its colors from the video's thumbnail. */
    var videoColors by bool("videoColors", false)
    /** Stats for nerds and the fine speed slider (Settings › Advanced; "Expert mode" before 0.12, same key). */
    var expert by bool("expert", false)
    /** The one-time tips (`Tip`) already dismissed. */
    var tipsSeen by pref("tipsSeen", emptySet<String>(), { k, d -> getStringSet(k, d)!!.toSet() }, SharedPreferences.Editor::putStringSet)
    var grid by bool("grid", true)
    var compact by bool("compact", false)
    /** Preferred height; 0 is Auto (up to 1080p). */
    var quality by int("quality", 0)
    var seekStep by int("seekStep", 10)
    /** The speed for channels without one of their own, in percent (kept across restarts since 0.13). */
    var speedPct by int("speedPct", 100)
    /** The audio language picked last ("" = each video's original), so AI-dubbed tracks never start by themselves. */
    var audioLang by str("audioLang", "")
    /** How the picture fills the player: fit, fill (crops the edges) or stretch. */
    var zoom by str("zoom", "fit")
    /** What happens when the app goes to the background while a video plays: pip, audio or pause. */
    var onLeave by str("onLeave", if (tv) "pause" else "pip")
    var sponsorBlock by bool("sponsorBlock", true)
    var sbCategories by pref("sbCategories", SB_DEFAULT, { k, d -> getStringSet(k, d)!!.toSet() }, SharedPreferences.Editor::putStringSet)
    /** SponsorBlock's choice per category, "category=skip|mute|show|off" (0.14); categories not in it follow `sbCategories` (sbChoice). */
    var sbActions by pref("sbActions", emptySet<String>(), { k, d -> getStringSet(k, d)!!.toSet() }, SharedPreferences.Editor::putStringSet)
    /** Lyrics' current line over a music video, where captions go. */
    var lyricsOnVideo by bool("lyricsOnVideo", false)

    /** Height cap on mobile data (metered networks); 0 = the same as on Wi-Fi. */
    var qualityMobile by int("qualityMobile", 480)
    /** At the end of a video with nothing queued, play a recommended one. */
    var autoplay by bool("autoplay", true)
    /** Dislike counts from Return YouTube Dislike (sends the video id there). */
    var dislikes by bool("dislikes", false)
    /** DeArrow: community titles instead of clickbait ones; thumbnails only when asked (they send the video id). */
    var dearrow by bool("dearrow", true)
    var dearrowThumbs by bool("dearrowThumbs", false)
    var notifyNew by bool("notifyNew", true)
    // Downloads: auto-downloads (Local.autoDl) and their quality ("720", "1080" or "audio"), and the sponsor cut
    var autoDlPreset by str("autoDlPreset", "720")
    var autoDlCharging by bool("autoDlCharging", false)
    var offlineMix by bool("offlineMix", false)
    var mixCount by int("mixCount", 10)
    var mixQuality by int("mixQuality", 720) // the highest height
    var dlCutSponsors by bool("dlCutSponsors", false)
    /** Downloads wait for Wi-Fi (a phone's hotspot counts as mobile data). */
    var dlWifiOnly by bool("dlWifiOnly", false)
    /** Where downloads go: a MediaStore volume ("" = the phone), and "download" (Download/Atube) or "media" (Movies/Atube, Music/Atube). */
    var dlVolume by str("dlVolume", "")
    var dlPlace by str("dlPlace", "download")
    /** yt-dlp finds the streams when NewPipe can't (Backup.kt). */
    var backupPlayer by bool("backupPlayer", true)
    /** Sync with paired devices (Settings › Devices & sync), and this device's name there. */
    var sync by bool("sync", false)
    var deviceName by str("deviceName", "")
    /** Debug builds only (e2e on a phone): act as a TV (keys, focus rings, overscan). */
    var forceTv by bool("forceTv", false)
    /** Debug builds only (e2e): every video goes through the backup player. */
    var forceBackup by bool("forceBackup", false)
    var oldVersion by bool("oldVersion", false) // debug builds only (e2e): this Atube says it is version 1, so a paired device offers its update
    /** Captions inside downloaded videos. */
    var dlSubs by bool("dlSubs", false)
    /** App lock (Main's AppLock); `lockAfter` minutes away lock it again (0 = at once). */
    var appLock by bool("appLock", false)
    var lockAfter by int("lockAfter", 1)
    /** Feeds and Up next leave out Shorts (search still shows them). */
    var hideShorts by bool("hideShorts", false)
    /** A glow behind the player in the colors of the video (dark themes). */
    var ambient by bool("ambient", true)
    var reduceTransparency by bool("reduceTransparency", false)
    /** Text size in percent of Material's; 90 is a step smaller, like YouTube's app. */
    var textSize by int("textSize", if (tv) 115 else 90)
    /** Everything (search, buttons, cards, text) in percent, like Android's Display size; long car screens start a step bigger. */
    var uiSize by int("uiSize", if (!tv && longScreen(ctx.resources.displayMetrics.run { widthPixels to heightPixels })) 115 else 100)
    /** Card width in dp, set by pinching a feed; 0 = automatic (by the screen's height). */
    var cardSize by int("cardSize", if (tv) 240 else 0)

    // Caption style (Settings › Player & sound); off follows the system's caption style
    var capCustom by bool("capCustom", false)
    /** Percent, on top of Text size. */
    var capSize by int("capSize", 100)
    var capColor by int("capColor", 0xFFFFFFFF.toInt())
    var capBack by int("capBack", 0xFF000000.toInt())
    /** The background's opacity in percent. */
    var capOpacity by int("capOpacity", 60)
    /** none, outline or shadow. */
    var capEdge by str("capEdge", "none")

    // Gestures: what each one does (the pinch on the video always works). 0.7's switches (twoFingers, levelSwipes,
    // miniSwipe) are the defaults until a gesture is set, so their choices carry over, from backups too.
    private val acts = mutableStateMapOf<Slot, Act>().apply {
        val twoFingers = sp.getBoolean("twoFingers", true)
        val levelSwipes = sp.getBoolean("levelSwipes", true)
        val miniSwipe = sp.getString("miniSwipe", null)
        Slot.entries.forEach { s -> put(s, sp.getString("g${s.name}", null)?.let { n -> s.choices.firstOrNull { it.name == n } } ?: slotDefault(s, twoFingers, levelSwipes, miniSwipe)) }
    }
    fun act(s: Slot): Act = acts[s] ?: s.def
    fun useAct(s: Slot, a: Act) {
        acts[s] = a
        sp.edit().putString("g${s.name}", a.name).apply()
    }
    /** The player's optional buttons (Btn names); minimize, play/pause and the menu always show. */
    var buttons by pref("buttons", BTN_DEFAULT, { k, d -> getStringSet(k, d)!!.toSet() }, SharedPreferences.Editor::putStringSet)

    // Sound tools (Sound.kt)
    /** An equalizer preset by its name on this phone; "" is off. */
    var eqPreset by str("eqPreset", "")
    var boostDb by int("boostDb", 0)
    var stableVolume by bool("stableVolume", false)

    // Subscriptions filters (FeedFilter) and the selected channel group ("" = all)
    var subsLength by int("subsLength", 0)
    var hideLive by bool("hideLive", false)
    var hidePremieres by bool("hidePremieres", false)
    var hideWatched by bool("hideWatched", false)
    var dimWatched by bool("dimWatched", true)
    var unwatchedOnly by bool("unwatchedOnly", false) // playlists: only what's left to watch
    /** Watch time nudges (minutes, 0 = off), and bedtime as "from-to" minutes of the day ("1380-420"), "" = off. */
    var dailyLimit by int("dailyLimit", 0)
    var breakAfter by int("breakAfter", 0)
    var bedtime by str("bedtime", "")
    val limits get() = bedtime.split('-').mapNotNull { it.toIntOrNull() }.let { b -> Limits(dailyLimit, breakAfter, b.getOrElse(0) { -1 }, b.getOrElse(1) { -1 }) }
    /** For you ordered again by Gemini Nano on the phone (Settings › AI). */
    var forYouNano by bool("forYouNano", false)
    var subsGroup by str("subsGroup", "")
    var subsMinMinutes by int("subsMinMinutes", 0)
    var subsMaxMinutes by int("subsMaxMinutes", 0)
    val feedFilter get() = FeedFilter(subsLength, hideLive, hidePremieres, hideWatched, subsMinMinutes, subsMaxMinutes)
    /** "Hide in all feeds" (Settings › Feeds): Subscriptions' filter without its length. */
    val feedHide get() = FeedFilter(hideLive = hideLive, hidePremieres = hidePremieres, hideWatched = hideWatched)
    /** The language captions were last translated into (Translate). */
    var translateTo by str("translateTo", "")

    private var tabOrderRaw by str("tabOrder", "Home,Subs,Downloads,Library")
    private var hiddenRaw by str("hiddenTabs", "")
    var startTab by str("startTab", Tab.Home.name)

    /** Saved order, with tabs added in later versions appended. */
    var tabOrder: List<Tab>
        get() = tabOrderRaw.split(",").mapNotNull { n -> Tab.entries.firstOrNull { it.name == n } }.let { it + (Tab.entries - it.toSet()) }
        set(v) { tabOrderRaw = v.joinToString(",") { it.name } }
    var hidden: Set<Tab>
        get() = hiddenRaw.split(",").mapNotNull { n -> Tab.entries.firstOrNull { it.name == n } }.toSet()
        set(v) { hiddenRaw = v.joinToString(",") { it.name } }
    val tabs get() = visibleTabs(tabOrder, hidden)
    val firstTab get() = tabs.firstOrNull { it.name == startTab } ?: tabs.first()
}
