package com.atube

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/** A chat message: who, what (emoji as their shortcut), a Super Chat's amount, and in a replay when in the video. */
data class LiveMsg(val id: String, val author: String, val text: String, val paid: String? = null, val owner: Boolean = false, val member: Boolean = false, val atMs: Long? = null)

/** A page of chat: its messages, the next page's token (none: the chat ended), and how long YouTube asks to wait. */
data class ChatPage(val msgs: List<LiveMsg>, val next: String?, val waitMs: Long)

/** The live chat in a watch page (`next`): its first token, and whether it's a replay (the stream has ended). */
fun chatToken(next: JsonObject): Pair<String, Boolean>? {
    val r = find(next, "liveChatRenderer") ?: return null
    val token = r.getArray("continuations").firstNotNullOfOrNull { (it as? JsonObject)?.let { c -> find(c, "reloadContinuationData")?.getString("continuation") } } ?: return null
    return token to r.getBoolean("isReplay", false)
}

/** A message's runs as text: emoji as their shortcut (":heart:"), the way YouTube's own fallback shows them. */
private fun runsText(o: JsonObject): String = o.getArray("runs").joinToString("") { r ->
    val run = r as? JsonObject ?: return@joinToString ""
    run.getString("text") ?: run.getObject("emoji").let { e -> e.getArray("shortcuts").firstOrNull() as? String ?: e.getString("emojiId", "") }
}

private fun msgOf(item: JsonObject, atMs: Long?): LiveMsg? {
    fun badges(m: JsonObject) = m.getArray("authorBadges").mapNotNull { (it as? JsonObject)?.getObject("liveChatAuthorBadgeRenderer") }
    fun owner(m: JsonObject) = badges(m).any { it.getObject("icon").getString("iconType") == "OWNER" }
    fun member(m: JsonObject) = badges(m).any { it.getObject("customThumbnail").isNotEmpty() }
    fun author(m: JsonObject) = text(m.getObject("authorName")).orEmpty()
    item.getObject("liveChatTextMessageRenderer").takeIf { it.isNotEmpty() }?.let { m ->
        return LiveMsg(m.getString("id", ""), author(m), runsText(m.getObject("message")), owner = owner(m), member = member(m), atMs = atMs)
    }
    item.getObject("liveChatPaidMessageRenderer").takeIf { it.isNotEmpty() }?.let { m ->
        return LiveMsg(m.getString("id", ""), author(m), runsText(m.getObject("message")), paid = text(m.getObject("purchaseAmountText")), owner = owner(m), atMs = atMs)
    }
    item.getObject("liveChatMembershipItemRenderer").takeIf { it.isNotEmpty() }?.let { m ->
        return LiveMsg(m.getString("id", ""), author(m), runsText(m.getObject("headerSubtext")).ifEmpty { "New member" }, member = true, atMs = atMs)
    }
    return null
}

/** One get_live_chat (or get_live_chat_replay) answer. */
fun parseChat(root: JsonObject): ChatPage {
    val c = root.getObject("continuationContents").getObject("liveChatContinuation")
    val msgs = mutableListOf<LiveMsg>()
    for (a in c.getArray("actions")) {
        val o = a as? JsonObject ?: continue
        val replay = o.getObject("replayChatItemAction")
        if (replay.isNotEmpty()) {
            val at = replay.get("videoOffsetTimeMsec")?.toString()?.toLongOrNull()
            for (inner in replay.getArray("actions")) (inner as? JsonObject)?.getObject("addChatItemAction")?.getObject("item")?.let { msgOf(it, at) }?.let(msgs::add)
        } else o.getObject("addChatItemAction").getObject("item").takeIf { it.isNotEmpty() }?.let { msgOf(it, null) }?.let(msgs::add)
    }
    // invalidationContinuationData, timedContinuationData, liveChatReplayContinuationData…: whichever it is
    val data = (c.getArray("continuations").firstOrNull() as? JsonObject)?.values?.firstOrNull { it is JsonObject } as? JsonObject
    return ChatPage(msgs, data?.getString("continuation"), (data?.get("timeoutMs")?.toString()?.toLongOrNull() ?: 1000L).coerceAtLeast(1000L))
}

/**
 * The open video's chat, read only: a live stream's as it comes (asked again when YouTube says), or a replay's, which
 * follows the video's time (a jump of more than 10 s starts it again there). Asked only while it's on screen.
 */
object LiveChat {
    val msgs = mutableStateListOf<LiveMsg>()
    var status by mutableStateOf<String?>(null); private set
    /** The open video's chat (token, replay), set from its watch page. */
    var token by mutableStateOf<Pair<String, Boolean>?>(null)

    internal fun fetch(t: String, replay: Boolean, posMs: Long): ChatPage = http.newCall(
        Session.request(if (replay) "live_chat/get_live_chat_replay" else "live_chat/get_live_chat") {
            value("continuation", t)
            if (replay) `object`("currentPlayerState").value("playerOffsetMs", posMs.toString()).end()
        }.build(),
    ).execute().use { r ->
        if (!r.isSuccessful) throw IOException("Chat: HTTP ${r.code}")
        parseChat(JsonParser.`object`().from(r.body!!.string()))
    }

    /** Follows the chat while the caller runs (a LaunchedEffect of the chat's view). */
    suspend fun follow() {
        val (first, replay) = token ?: return
        msgs.clear()
        status = null
        var next: String? = first
        var from = Playback.player.currentPosition
        while (true) {
            val t = next ?: return run { status = "Chat ended" }
            val pos = Playback.player.currentPosition
            if (replay && kotlin.math.abs(pos - from) > 10_000) { msgs.clear(); next = first; from = pos; continue } // a jump: from there
            val page = try {
                io { fetch(t, replay, pos) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = message(e)
                delay(5000)
                continue
            }
            status = null
            val known = msgs.mapTo(HashSet()) { it.id }
            msgs += page.msgs.filter { it.id !in known && (!replay || (it.atMs ?: 0) <= pos + 5000) }
            if (msgs.size > 300) msgs.removeRange(0, msgs.size - 300)
            next = page.next
            from = pos
            delay(if (replay) 5000 else page.waitMs)
        }
    }
}
