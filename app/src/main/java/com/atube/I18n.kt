package com.atube

import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import java.util.Locale

/** The app's languages: code to its own name. */
val languages = listOf("ru" to "Русский", "hy" to "Հայերեն", "en" to "English")

/**
 * gettext-style: the English text is the key, `assets/i18n/<lang>.tsv` holds `English<TAB>translation` lines, and
 * `{}` stands for a value ("Size {} %"). Every Text in the app goes through [tr] (the `Text` below shadows Material's),
 * so the code keeps writing English.
 */
class Catalog(tsv: String) {
    private val words = HashMap<String, String>()
    private val patterns = mutableListOf<Triple<String, Regex, String>>() // longest literal part, matcher, translation

    init {
        tsv.lineSequence().forEach { line ->
            val (en, to) = line.split('\t').takeIf { it.size == 2 }?.map(::unescape) ?: return@forEach
            if ("{}" !in en) words[en] = to
            else if (en.split("{}").size == to.split("{}").size) {
                val parts = en.split("{}")
                patterns += Triple(parts.maxBy { it.length }, Regex(parts.joinToString("(.+?)") { Regex.escape(it) }), to)
            }
        }
        patterns.sortByDescending { it.first.length }
    }

    // ponytail: a value can itself match ("I watched {} videos" in a video's title); keys are app phrases, so rare
    fun tr(s: String, deep: Boolean = true): String = words[s] ?: patterns.firstNotNullOfOrNull { (lit, re, to) ->
        if (lit !in s) return@firstNotNullOfOrNull null
        val m = re.matchEntire(s) ?: return@firstNotNullOfOrNull null
        val values = m.groupValues.drop(1).iterator()
        to.split("{}").reduce { acc, part -> acc + values.next().let { if (deep) tr(it, false) else it } + part }
    } ?: if (deep && " · " in s) s.split(" · ").joinToString(" · ") { tr(it, false) } else s

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\")
}

object I18n {
    var catalog by mutableStateOf<Catalog?>(null) // null: English
        private set
    private val cache = android.util.LruCache<String, String>(4000)

    /** Also the default Locale (dates, language names, YouTube's own texts), keeping the phone's country. */
    fun use(ctx: Context, lang: String) {
        val country = Resources.getSystem().configuration.locales[0].country
        Locale.setDefault(Locale.Builder().setLanguage(lang).setRegion(country).build())
        cache.evictAll()
        catalog = if (lang == "en") null else runCatching { Catalog(ctx.assets.open("i18n/$lang.tsv").bufferedReader().readText()) }.getOrNull()
    }

    fun tr(s: String): String {
        val c = catalog ?: return s
        return cache[s] ?: c.tr(s).also { cache.put(s, it) }
    }
}

fun tr(s: String) = I18n.tr(s)

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    autoSize: TextAutoSize? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) = androidx.compose.material3.Text(
    tr(text), modifier, color, autoSize, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration,
    textAlign, lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style,
)

/** Rich text (comments, descriptions) is content, not the app's words: as is. */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    autoSize: TextAutoSize? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current,
) = androidx.compose.material3.Text(
    text, modifier, color, autoSize, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration,
    textAlign, lineHeight, overflow, softWrap, maxLines, minLines, inlineContent, onTextLayout, style,
)
