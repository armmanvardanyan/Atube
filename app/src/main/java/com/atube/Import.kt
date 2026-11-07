package com.atube

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.launch
import java.io.File
import java.util.zip.ZipInputStream

/** What another app's export holds that Atube keeps: channels, playlists, and watch history with how far. */
data class Imported(val subs: List<Sub>, val playlists: List<Playlist>, val watched: List<Watch>) {
    val isEmpty get() = subs.isEmpty() && playlists.isEmpty() && watched.isEmpty()
}

private val UC = Regex("""UC[\w-]{22}""")

/** An imported video: other apps keep no thumbnail, or a proxy's, so it's YouTube's own. */
private fun entry(id: String, title: String, channel: String?, durationSec: Long, positionMs: Long, at: Long) = Watch(
    id, "https://www.youtube.com/watch?v=$id", title.ifBlank { "YouTube video" }, channel?.ifBlank { null }, "https://i.ytimg.com/vi/$id/mqdefault.jpg",
    durationSec.coerceAtLeast(0) * 1000, positionMs.coerceAtLeast(0), at,
)

/**
 * Another app's export, told apart by what's inside rather than its name: NewPipe's (or Piped's) subscriptions JSON,
 * a LibreTube backup, FreeTube's .db files (NeDB: a JSON object per line) or Google Takeout's subscriptions.csv.
 * Null when it's none of them. Only YouTube is kept (NewPipe's other services are dropped).
 */
fun parseImport(text: String, now: Long): Imported? {
    val t = text.trim().removePrefix("﻿")
    if (t.startsWith("{")) {
        val json = ObjectMapper()
        runCatching { json.readTree(t) }.getOrNull()?.takeIf { it.isObject }?.let { root -> exportOf(root, now)?.let { return it } }
        nedbOf(t, now, json)?.let { return it }
    }
    return parseTakeoutCsv(t).takeIf { it.isNotEmpty() }?.let { Imported(it, emptyList(), emptyList()) }
}

private fun exportOf(root: JsonNode, now: Long): Imported? {
    val subs = root.path("subscriptions")
    // NewPipe and Piped: {"app_version", "subscriptions": [{"service_id", "url", "name"}]}
    if (subs.isArray && subs.size() > 0 && subs.all { it.has("url") }) {
        val list = subs.filter { it.path("service_id").asInt(0) == 0 }
            .mapNotNull { s -> UC.find(s.path("url").asText())?.let { Sub(it.value, s.path("name").asText().ifBlank { it.value }) } }
        return Imported(list.distinctBy { it.id }, emptyList(), emptyList())
    }
    // LibreTube: subscriptions (localSubscriptions before) with channelId, watchHistory, watchPositions (ms), localPlaylists
    val channels = (if (subs.isArray) subs else root.path("localSubscriptions")).filter { it.has("channelId") }
    if (channels.isEmpty() && !root.has("watchHistory") && !root.has("localPlaylists") && !root.has("watchPositions")) return null
    val positions = root.path("watchPositions").associate { it.path("videoId").asText() to it.path("position").asLong() }
    val history = root.path("watchHistory").toList()
    return Imported(
        channels.mapNotNull { s -> s.path("channelId").asText().takeIf { UC.matches(it) }?.let { Sub(it, s.path("name").asText().ifBlank { it }, s.path("avatar").textValue()) } },
        root.path("localPlaylists").map { p ->
            Playlist("", p.path("playlist").path("name").asText().ifBlank { "Imported" }, p.path("videos").mapNotNull { v ->
                v.path("videoId").asText().ifBlank { null }?.let { id -> entry(id, v.path("title").asText(), v.path("uploader").asText(), v.path("duration").asLong(), 0, now) }
            }.distinctBy { it.id })
        },
        // ponytail: LibreTube's history has no dates; its order is taken as oldest first
        history.mapIndexedNotNull { i, v ->
            v.path("videoId").asText().ifBlank { null }?.let { id ->
                entry(id, v.path("title").asText(), v.path("uploader").asText(), v.path("duration").asLong(), positions[id] ?: 0, now - (history.size - i) * 1000L)
            }
        },
    )
}

/**
 * FreeTube's .db files: a JSON object per line, where a later line with the same `_id` replaces an earlier one and
 * `$$deleted` removes it (NeDB). Profiles hold channels, history.db videos with progress (s) and when (ms),
 * playlists.db playlists.
 */
private fun nedbOf(text: String, now: Long, json: ObjectMapper): Imported? {
    val docs = LinkedHashMap<String, JsonNode>()
    for ((n, line) in text.lineSequence().withIndex()) {
        if (line.isBlank()) continue
        val o = runCatching { json.readTree(line) }.getOrNull()?.takeIf { it.isObject } ?: return null
        if (o.has("\$\$indexCreated")) continue
        val key = o.path("_id").asText().ifBlank { o.path("videoId").asText().ifBlank { "line $n" } } // a history entry marked by hand has no _id
        if (o.path("\$\$deleted").asBoolean(false)) docs.remove(key) else docs[key] = o
    }
    val subs = mutableListOf<Sub>()
    val playlists = mutableListOf<Playlist>()
    val watched = mutableListOf<Watch>()
    for (o in docs.values) when {
        o.has("subscriptions") -> o.path("subscriptions").forEach { s ->
            s.path("id").asText().takeIf { UC.matches(it) }?.let { subs += Sub(it, s.path("name").asText().ifBlank { it }, s.path("thumbnail").textValue()) }
        }
        o.has("playlistName") -> playlists += Playlist("", o.path("playlistName").asText(), o.path("videos").mapNotNull { v ->
            v.path("videoId").asText().ifBlank { null }?.let { id -> entry(id, v.path("title").asText(), v.path("author").asText(), v.path("lengthSeconds").asLong(), 0, v.path("timeAdded").asLong(now)) }
        }.distinctBy { it.id })
        o.has("videoId") && o.has("timeWatched") -> watched += entry(
            o.path("videoId").asText(), o.path("title").asText(), o.path("author").asText(), o.path("lengthSeconds").asLong(),
            (o.path("watchProgress").asDouble() * 1000).toLong(), o.path("timeWatched").asLong(now),
        )
    }
    return Imported(subs.distinctBy { it.id }, playlists, watched).takeIf { !it.isEmpty }
}

/**
 * NewPipe's full backup: a zip with its database (newpipe.db; NewPipe writes the WAL into it before zipping). It's
 * read from a copy in the cache, deleted afterwards. The same columns since NewPipe's schema 6.
 */
private fun newPipeZip(ctx: Context, bytes: ByteArray, now: Long): Imported? {
    val db = File(ctx.cacheDir, "import.db")
    try {
        ZipInputStream(bytes.inputStream()).use { z ->
            generateSequence { z.nextEntry }.firstOrNull { it.name == "newpipe.db" } ?: return null
            db.outputStream().use { z.copyTo(it) }
        }
        SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { d ->
            fun rows(sql: String, f: (Cursor) -> Unit) = d.rawQuery(sql, null).use { c -> while (c.moveToNext()) f(c) }
            val subs = mutableListOf<Sub>()
            rows("SELECT url, name, avatar_url FROM subscriptions WHERE service_id = 0") { c ->
                UC.find(c.getString(0).orEmpty())?.let { subs += Sub(it.value, c.getString(1) ?: it.value, c.getString(2)) }
            }
            val watched = mutableListOf<Watch>()
            rows(
                "SELECT s.url, s.title, s.uploader, s.duration, MAX(h.access_date), st.progress_time FROM stream_history h " +
                    "JOIN streams s ON s.uid = h.stream_id LEFT JOIN stream_state st ON st.stream_id = s.uid WHERE s.service_id = 0 GROUP BY s.uid",
            ) { c -> videoId(c.getString(0).orEmpty())?.let { watched += entry(it, c.getString(1).orEmpty(), c.getString(2), c.getLong(3), c.getLong(5), c.getLong(4)) } }
            val lists = LinkedHashMap<Long, Pair<String, MutableList<Watch>>>()
            rows(
                "SELECT p.uid, p.name, s.url, s.title, s.uploader, s.duration FROM playlists p JOIN playlist_stream_join j ON j.playlist_id = p.uid " +
                    "JOIN streams s ON s.uid = j.stream_id WHERE s.service_id = 0 ORDER BY p.uid, j.join_index",
            ) { c ->
                videoId(c.getString(2).orEmpty())?.let { id ->
                    lists.getOrPut(c.getLong(0)) { (c.getString(1) ?: "Imported") to mutableListOf() }.second += entry(id, c.getString(3).orEmpty(), c.getString(4), c.getLong(5), 0, now)
                }
            }
            return Imported(subs.distinctBy { it.id }, lists.values.map { (name, items) -> Playlist("", name, items.distinctBy { it.id }) }, watched)
        }
    } finally {
        listOf("", "-wal", "-shm", "-journal").forEach { File(db.path + it).delete() }
    }
}

/** A picked file: a zip is NewPipe's backup; anything else is read as text. */
fun readImport(ctx: Context, uri: Uri): Imported? {
    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    val now = System.currentTimeMillis()
    return if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) newPipeZip(ctx, bytes, now) else parseImport(bytes.decodeToString(), now)
}

/** Adds what's new (channels not followed yet, playlists joined by name, history not here yet) and says what came in. */
fun applyImport(i: Imported): String {
    val subs = App.subs.addAll(i.subs)
    Local.setPlaylists(mergePlaylists(Local.playlists.toList(), i.playlists, Local::newPlaylistId))
    val seen = Watched.addAll(i.watched)
    return listOfNotNull(
        "$subs channels".takeIf { subs > 0 }, "${i.playlists.size} playlists".takeIf { i.playlists.isNotEmpty() }, "$seen watched videos".takeIf { seen > 0 },
    ).joinToString(", ").ifEmpty { "nothing new" }
}

/** A file picker that imports what it's given (Settings › Backup & import, and Subscriptions). */
@Composable
fun rememberImport(): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val r = runCatching { io { readImport(ctx, uri) } }.onFailure { android.util.Log.w("Atube", "import failed", it) }.getOrNull()
            if (r == null) return@launch Snack.show("That file isn't an export Atube can read")
            Snack.show("Imported ${applyImport(r)}")
            if (r.subs.isNotEmpty()) App.subs.refresh(force = true)
        }
    }
    return { pick.launch(arrayOf("*/*")) }
}
