package com.atube

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

// ---- the answers' shapes (pure, unit-tested) -------------------------------------------------------

/** What to search for, or a question back when the request is too unclear to search. */
data class Plan(val queries: List<String>, val question: String?)

/** Gemini's plan: up to 3 "search: …" lines, else an "ask: …" line (or whatever it wrote, as the question). */
fun parsePlan(out: String): Plan {
    val ls = out.lines().map { it.trim().trimStart('-', '*', '•', ' ').replace("**", "") }
    val qs = ls.filter { it.startsWith("search:", ignoreCase = true) }.map { it.substringAfter(':').trim().trim('"', '“', '”') }
        .filter { it.isNotEmpty() }.distinct().take(3)
    if (qs.isNotEmpty()) return Plan(qs, null)
    val ask = ls.firstOrNull { it.startsWith("ask:", ignoreCase = true) }?.substringAfter(':')?.trim()
    return Plan(emptyList(), ask?.ifEmpty { null } ?: out.trim().ifEmpty { "Could you say a little more about what you'd like to watch?" })
}

/** Gemini's picks in order: "[[VIDEO_ID]] why it fits" lines give (id, why); other lines are words (null, text). */
fun parsePicks(out: String): List<Pair<String?, String>> = out.lines().map { it.replace("**", "").trim() }.filter { it.isNotEmpty() }.map { l ->
    val m = Regex("""\[\[([\w-]{11})]]\s*[-–:]?\s*(.*)""").find(l)
    if (m != null) m.groupValues[1] to m.groupValues[2].trim() else null to l
}

// ---- the chat ---------------------------------------------------------------------------------------

/** A piece of a message: words, or a video Gemini picked and why. */
sealed interface Block {
    data class Words(val text: String) : Block
    data class Pick(val item: StreamInfoItem, val why: String) : Block
}

/** What the search's own order shows when Gemini can't choose: they're real results either way. */
fun searchOrder(results: List<StreamInfoItem>): List<Block> =
    listOf<Block>(Block.Words("Gemini didn't choose in time, so here's what YouTube found:")) + results.take(5).map { Block.Pick(it, "") }

/** Gemini's picks from `results`, or the search's own order if it fails, stalls or answers nothing usable. */
suspend fun picksOrResults(results: List<StreamInfoItem>, ask: suspend () -> String): List<Block> {
    val out = try {
        ask()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ""
    }
    val byId = results.associateBy { videoId(it.url) }
    return parsePicks(out).mapNotNull { (id, text) -> if (id == null) Block.Words(text) else byId[id]?.let { Block.Pick(it, text) } }.ifEmpty { searchOrder(results) }
}

class ChatMsg(val mine: Boolean, val blocks: List<Block>)

/**
 * Ask Gemini to find videos: each message is two Gemini calls around Atube's own search. First Gemini turns the
 * conversation into YouTube searches (or asks back); Atube runs them (NewPipe, no quota); then Gemini picks the
 * videos that fit from what came back, so every card is a real, playable result. Hidden videos and muted channels
 * stay out. The chat lasts while the app runs; New chat clears it.
 */
object Chat {
    val messages = mutableStateListOf<ChatMsg>()
    /** What it's doing now ("Searching: …"), or null. */
    var busy by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    private val transcript = mutableListOf<String>()
    private val json = ObjectMapper()

    private const val PLAN = """You help someone find videos on YouTube. The conversation so far:
{talk}

Decide what to search YouTube for to answer the user's last message. Reply with 1 to 3 search queries, one per line, each starting with "search:". Write them the way people type into YouTube's search box, in the language of the videos wanted. If the request is too unclear to search for, reply instead with one line starting with "ask:" and a short question."""

    private const val PICK = """You help someone find videos on YouTube. The conversation so far:
{talk}

A YouTube search found these videos (id | title | channel | length | views | uploaded):
{results}

Choose up to 5 that best fit what the user wants, best first. Write each on its own line: its id in double square brackets, then one short sentence on why it fits, like:
[[dQw4w9WgXcQ]] Why it fits.
Leave out videos that don't fit. If none fit, say so and suggest what to ask instead. Write in the language of the user's last message."""

    fun clear() {
        messages.clear()
        transcript.clear()
        error = null
    }

    fun send(text: String) {
        val t = text.trim()
        if (busy != null || t.isEmpty()) return
        messages += ChatMsg(true, listOf(Block.Words(t)))
        transcript += "User: $t"
        run()
    }

    /** After an error: answer the last message again. */
    fun retry() {
        if (busy == null) run()
    }

    private fun run() {
        val key = Secrets.geminiKey
        error = null
        busy = "Thinking…"
        App.scope.launch {
            try {
                reply(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = message(e)
            } finally {
                busy = null
            }
        }
    }

    private suspend fun ask(key: String, prompt: String): String {
        val body = json.createObjectNode()
        body.putArray("contents").addObject().put("role", "user").putArray("parts").addObject().put("text", prompt)
        body.putObject("generationConfig").put("temperature", 0.3).put("maxOutputTokens", 4096) // a thinking model's thoughts count too: at 1024 an answer can come out empty
        return Gemini.text(Gemini.quick(key, body, App.prefs.geminiModel.ifEmpty { null }))
    }

    private fun answer(blocks: List<Block>) {
        // You chose a model, so you're told when another one answered instead (not in the transcript: Gemini needn't read it)
        val chosen = App.prefs.geminiModel
        val used = Gemini.lastUsed
        messages += ChatMsg(false, if (chosen.isNotEmpty() && used != null && used != chosen) blocks + Block.Words("${modelName(chosen)} didn't answer, so ${modelName(used)} did.") else blocks)
        transcript += "You: " + blocks.joinToString(" ") { b ->
            when (b) {
                is Block.Words -> b.text
                is Block.Pick -> "[${b.item.name} by ${b.item.uploaderName}: ${b.why}]"
            }
        }
    }

    private suspend fun reply(key: String) {
        val talk = transcript.takeLast(12).joinToString("\n")
        // Gemini stalled before it could plan: the message itself is the search, and it isn't asked again
        var stalled = false
        val plan = try {
            parsePlan(ask(key, PLAN.replace("{talk}", talk)))
        } catch (e: GeminiException) {
            if (!e.busy) throw e
            stalled = true
            Plan(listOf(transcript.last().removePrefix("User: ")), null)
        }
        plan.question?.let { return answer(listOf(Block.Words(it))) }
        busy = "Searching: ${plan.queries.joinToString(" · ")}"
        val found = LinkedHashMap<String, StreamInfoItem>()
        for (q in plan.queries) {
            searchPages(q).first().first.filterIsInstance<StreamInfoItem>().take(10).forEach { i -> videoId(i.url)?.let { found.putIfAbsent(it, i) } }
        }
        val results = Local.filter(found.values.toList()).take(25)
        if (results.isEmpty()) return answer(listOf(Block.Words("Nothing came up for ${plan.queries.joinToString(" or ") { "“$it”" }}. Try describing it differently.")))
        if (stalled) return answer(searchOrder(results))
        busy = "Choosing the best ones…"
        val list = results.joinToString("\n") { i ->
            listOf(
                videoId(i.url), i.name, i.uploaderName.orEmpty(), if (i.duration > 0) clock(i.duration) else "live or unknown",
                i.viewCount.takeIf { it >= 0 }?.let { count(it) } ?: "?", i.textualUploadDate.orEmpty(),
            ).joinToString(" | ")
        }
        answer(picksOrResults(results) { ask(key, PICK.replace("{talk}", talk).replace("{results}", list)) })
    }
}

private const val KEY_PAGE = "https://aistudio.google.com/apikey"

fun openKeyPage(ctx: Context) = openWeb(ctx, KEY_PAGE)

private val EXAMPLES = listOf(
    "A 10-minute explainer on black holes, not too technical",
    "Relaxing piano music for studying, at least an hour",
    "Honest reviews of the Xiaomi 15 camera",
    "Easy Armenian dinner recipes",
)

@Composable
private fun Message(m: ChatMsg, open: (InfoItem) -> Unit) {
    if (m.mine) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                (m.blocks.firstOrNull() as? Block.Words)?.text.orEmpty(),
                Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 14.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        m.blocks.forEach { b ->
            when (b) {
                is Block.Words -> Text(b.text, style = MaterialTheme.typography.bodyMedium)
                is Block.Pick -> Column {
                    VideoRow(b.item) { open(b.item) }
                    if (b.why.isNotEmpty()) Text(b.why, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Which model Ask Gemini tries first; the choice stays until changed. */
private fun modelMenu(ids: List<String>): Menu {
    val p = App.prefs
    fun mark(on: Boolean, label: String) = if (on) "✓ $label" else label
    return Menu(
        "Gemini model", if (ids.isEmpty()) "Couldn't read Google's list of models" else "If it's busy or too slow, another one answers", null, round = false,
        groups = listOf(
            listOf(ItemAction(R.drawable.ic_auto_awesome, mark(p.geminiModel.isEmpty(), "Auto")) { p.geminiModel = "" }),
            ids.map { id -> ItemAction(R.drawable.ic_auto_awesome, mark(p.geminiModel == id, modelName(id))) { p.geminiModel = id } },
        ),
    )
}

/** Ask Gemini: describe a video in your own words; Gemini searches YouTube and picks what fits. */
@Composable
fun ChatScreen(padding: PaddingValues, open: (InfoItem) -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    if (Secrets.geminiKey.isBlank()) {
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Ask Gemini", style = MaterialTheme.typography.titleLarge)
            Text(
                "Describe a video in your own words, and Gemini searches YouTube and picks what fits. It needs a free Gemini API key " +
                    "from Google AI Studio: get one, then paste it in Settings › AI.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ openKeyPage(ctx) }) { Text("Get a free key") }
                TextButton(onSettings) { Text("Settings") }
            }
        }
        return
    }
    val state = rememberLazyListState()
    BarsFollow(state)
    var input by remember { mutableStateOf("") }
    LaunchedEffect(Chat.messages.size, Chat.busy) { state.animateScrollToItem(Chat.messages.size + 1) }
    fun send() {
        Chat.send(input)
        input = ""
    }
    val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val key = Secrets.geminiKey
    val scope = rememberCoroutineScope()
    var models by remember(key) { mutableStateOf(emptyList<String>()) }
    suspend fun loadModels() { models = runCatching { Gemini.choices(key) }.getOrDefault(emptyList()) }
    LaunchedEffect(key) { loadModels() }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f), state,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                if (Chat.messages.isEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Describe what you'd like to watch. Gemini turns it into YouTube searches and picks the videos that fit.", style = MaterialTheme.typography.bodyMedium)
                    Text("Your messages go to Google's Gemini; the searches run in Atube.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { EXAMPLES.forEach { e -> AssistChip({ Chat.send(e) }, { Text(e) }) } }
                }
            }
            items(Chat.messages) { Message(it, open) }
            item {
                Chat.busy?.let { b ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(b, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Chat.error?.let {
                    Column {
                        Text(it, color = MaterialTheme.colorScheme.error)
                        TextButton(Chat::retry) { Text("Try again") }
                    }
                }
            }
        }
        AssistChip(
            {
                scope.launch {
                    if (models.isEmpty()) loadModels()
                    Sheets.menu = modelMenu(models)
                }
            },
            { Text(App.prefs.geminiModel.ifEmpty { null }?.let(::modelName) ?: "Auto", maxLines = 1) },
            Modifier.padding(horizontal = 12.dp),
            leadingIcon = { Icon(painterResource(R.drawable.ic_auto_awesome), null, Modifier.size(18.dp)) },
            trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), "Gemini model", Modifier.size(18.dp)) },
        )
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = (if (ime > 0.dp) ime else padding.calculateBottomPadding()) + 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                input, { input = it }, Modifier.weight(1f).typing(), placeholder = { Text("Describe the video you want") }, maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            )
            IconButton(::send, enabled = Chat.busy == null && input.isNotBlank()) { Icon(painterResource(R.drawable.ic_send), "Send") }
        }
    }
}
