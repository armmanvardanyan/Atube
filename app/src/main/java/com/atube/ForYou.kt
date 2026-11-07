package com.atube

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import kotlin.math.pow

/**
 * The For you ranking: each seed (the newest watched first) lends its related videos 0.85^rank × (0.5 + how much of
 * it was watched); a followed channel adds 0.5; its uploads of the last 7 days join in at 1.0, less as they age.
 * Seeds and watched videos stay out (`exclude`), and every 10 has at most 2 of one channel. The top 60.
 */
fun forYou(
    seeds: List<Pair<String, Float>>, related: Map<String, List<StreamInfoItem>>, subsFeed: List<StreamInfoItem>,
    subscribed: Set<String>, exclude: Set<String>, now: Long,
): List<StreamInfoItem> {
    val score = HashMap<String, Double>()
    val items = LinkedHashMap<String, StreamInfoItem>()
    fun add(i: StreamInfoItem, s: Double) {
        val id = videoId(i.url)?.takeIf { it !in exclude } ?: return
        items.putIfAbsent(id, i)
        score[id] = (score[id] ?: 0.0) + s
    }
    seeds.forEachIndexed { rank, (id, watched) -> related[id].orEmpty().forEach { add(it, 0.85.pow(rank) * (0.5 + watched)) } }
    val week = 7 * 86_400_000L
    subsFeed.forEach { i -> i.uploadDate?.instant?.toEpochMilli()?.let { now - it }?.takeIf { it in 0..week }?.let { age -> add(i, 1.0 - age.toDouble() / week) } }
    fun total(id: String) = score.getValue(id) + if (channelOf(items.getValue(id)) in subscribed) 0.5 else 0.0
    val left = items.keys.sortedWith(compareByDescending<String> { total(it) }.thenBy { it }).map { items.getValue(it) }.toMutableList()
    val out = mutableListOf<StreamInfoItem>()
    while (left.isNotEmpty() && out.size < 60) {
        val ten = out.takeLast(out.size % 10) // this 10 so far
        val k = left.indexOfFirst { c -> ten.count { channelOf(it) == channelOf(c) } < 2 }.coerceAtLeast(0)
        out += left.removeAt(k)
    }
    return out
}

/** Gemini Nano's answer ("3, 1, 2…", counting from 1) as an order of indices; what it skipped keeps its place after. */
fun parseOrder(out: String, n: Int): List<Int> {
    val picked = Regex("""\d+""").findAll(out).mapNotNull { it.value.toIntOrNull()?.minus(1) }.filter { it in 0 until n }.distinct().toList()
    return picked + (0 until n).filter { it !in picked }
}

/**
 * For you without an account (signed-out Home), made on this phone from what you watched: each video opened leaves
 * its first 12 related videos here (`learn`; the last 30 seeds, none in incognito), and `refresh` ranks them with
 * your subscriptions (`forYou`). Kept in foryou.bin, so it shows offline too.
 */
object ForYou {
    private val related = LinkedHashMap<String, List<StreamInfoItem>>()
    var list by mutableStateOf<List<StreamInfoItem>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    private var builtAt = 0L
    private var file: File? = null

    fun init(dir: File) {
        file = File(dir, "foryou.bin")
        runCatching { // ponytail: Java serialization like feed.bin; a changed class just drops the cache
            ObjectInputStream(file!!.inputStream()).use { s ->
                @Suppress("UNCHECKED_CAST")
                related.putAll(s.readObject() as Map<String, List<StreamInfoItem>>)
                @Suppress("UNCHECKED_CAST")
                list = s.readObject() as List<StreamInfoItem>
                builtAt = s.readLong()
            }
        }
    }

    /** A video that opened (Playback): its related videos, for later. */
    fun learn(info: StreamInfo) {
        if (Incognito.on) return
        val items = info.relatedItems.filterIsInstance<StreamInfoItem>().take(12)
        if (items.isEmpty()) return
        related.remove(info.id)
        related[info.id] = items
        while (related.size > 30) related.remove(related.keys.first())
        save()
    }

    /** Ranks again (Home asks; at most every 10 minutes unless pulled). */
    suspend fun refresh(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (loading || (!force && now - builtAt < 600_000 && list.isNotEmpty())) return
        loading = true
        try {
            val history = Watched.history()
            val seeds = history.take(10).map { it.id to it.fraction }
            // watched before 0.15, or imported: YouTube's related videos (a public call per video, 5 at most each time)
            seeds.filter { it.first !in related }.take(5).forEach { (id, _) -> runCatching { related(id) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { related[id] = it.take(12) } }
            val exclude = history.filter { it.fraction >= WATCHED }.mapTo(HashSet()) { it.id } + seeds.map { it.first }
            var ranked = Local.feed(forYou(seeds, related, App.subs.feed, App.subs.list.mapTo(HashSet()) { it.id }, exclude, now))
            if (App.prefs.forYouNano) ranked = rerank(ranked, history.take(10).map { it.title })
            list = ranked
            builtAt = now
            save()
        } finally {
            loading = false
        }
    }

    /** Gemini Nano, on the phone, orders the top 30 by the recent titles. Never the Gemini API: the history would leave the phone. */
    private suspend fun rerank(items: List<StreamInfoItem>, recent: List<String>): List<StreamInfoItem> {
        val top = items.take(30)
        if (top.size < 2 || !runCatching { Nano.prepare() }.getOrDefault(false)) return items
        val prompt = "Someone recently watched these videos:\n" + recent.joinToString("\n") { "- $it" } +
            "\n\nOrder the videos below by how likely they want to watch each one next. Answer with their numbers only, best first, separated by commas.\n" +
            top.mapIndexed { k, v -> "${k + 1}. ${v.name}" }.joinToString("\n")
        val order = runCatching { parseOrder(Nano.ask(prompt, 200), top.size) }.getOrNull() ?: return items
        return order.map(top::get) + items.drop(30)
    }

    private fun save() {
        val f = file ?: return
        val seeds = LinkedHashMap(related.mapValues { ArrayList(it.value) })
        val shown = ArrayList(list)
        val at = builtAt
        App.scope.launch(disk) {
            runCatching {
                val tmp = File(f.path + ".tmp")
                ObjectOutputStream(tmp.outputStream()).use { it.writeObject(seeds); it.writeObject(shown); it.writeLong(at) }
                tmp.renameTo(f)
            }
        }
    }
}
