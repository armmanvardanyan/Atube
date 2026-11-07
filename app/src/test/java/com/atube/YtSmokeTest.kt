package com.atube

import com.grack.nanojson.JsonBuilder
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.BeforeClass
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import java.util.Locale

/** Talks to YouTube, so it needs the network. When YouTube breaks the extractor, this fails first. */
class YtSmokeTest {
    companion object {
        @BeforeClass @JvmStatic fun init() = initExtractor(Locale.US)
    }

    @Test fun streamsArePlayableThroughDash() = runBlocking {
        val t = System.currentTimeMillis()
        val info = stream("https://www.youtube.com/watch?v=aqz-KE-bpKQ")
        println("extract ${System.currentTimeMillis() - t} ms, ${info.videoOnlyStreams.size} video-only, ${info.audioStreams.size} audio, ${info.audioStreams.count { it.itagItem?.isDrc == true }} DRC")
        val v = pickVideo(info.videoOnlyStreams, 1080, { true }, { true })!!
        val a = pickAudio(info.audioStreams, null)!!
        println("video ${v.height}p${v.fps} ${v.codec} c=${Regex("[?&]c=([^&]+)").find(v.content)?.groupValues?.get(1)}; audio ${a.codec} ${a.averageBitrate}k")
        assertTrue(v.height >= 720)
        for (s in listOf(v, a)) {
            val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(s.content, s.itagItem!!, info.duration)
            assertTrue("no DASH manifest for itag ${s.itagItem?.id}", "<MPD" in xml)
            http.newCall(Request.Builder().url(s.content).header("Range", "bytes=0-99999").build()).execute().use {
                assertTrue("HTTP ${it.code} for a stream byte range", it.code == 206 || it.code == 200)
            }
        }
        assertTrue("download presets reach 1080p", presets(info).first().label.startsWith("Best "))
    }

    @Test fun searchFindsVideos() = runBlocking {
        val (items, next) = searchPages("big buck bunny").first()
        println("search: ${items.size} items, next page ${next != null}")
        assertTrue(items.isNotEmpty())
    }

    @Test fun commentsLoad() = runBlocking {
        val (items, _) = commentPages("https://www.youtube.com/watch?v=jNQXAC9IVRw").first()
        println("comments: ${items.size}, first by ${items.firstOrNull()?.uploaderName}")
        assertTrue(items.isNotEmpty())
    }

    @Test fun channelFeedHasItems() = runBlocking {
        val url = "https://www.youtube.com/channel/UCBR8-60-B28hp2BmDPdntcQ" // YouTube's own channel
        val items = feed(url)
        val tab = videosTab(url) // the fallback while RSS is down
        println("feed: ${items.size} items, newest ${items.firstOrNull()?.name}; videos tab: ${tab.size}, newest ${tab.firstOrNull()?.textualUploadDate}")
        assertTrue(items.isNotEmpty() && tab.isNotEmpty())
    }

    @Test fun publicPlaylistLoads() = runBlocking {
        val (first, more) = playlistPages("https://www.youtube.com/playlist?list=UUBR8-60-B28hp2BmDPdntcQ") // YouTube's own uploads
        val (items, next) = first()
        val (page2, _) = more(next!!)
        println("playlist: ${items.size} items, page 2 ${page2.size}, first \"${items.firstOrNull()?.name}\"")
        assertTrue(items.isNotEmpty() && page2.isNotEmpty())
    }

    @Test fun chaptersAndStoryboards() = runBlocking {
        val info = stream("https://www.youtube.com/watch?v=rfscVS0vtbw") // freeCodeCamp's Python course: chapters in the description
        val c = chapters(info)
        val board = storyboard(info)!!
        println("chapters: ${c.size}, first \"${c.firstOrNull()?.title}\"; storyboard ${board.frameWidth}x${board.frameHeight}, ${board.framesPerPageX}x${board.framesPerPageY} per sheet, ${board.urls.size} sheets")
        assertTrue(c.size > 5 && board.urls.isNotEmpty())
        http.newCall(Request.Builder().url(board.urls[0]).build()).execute().use { assertTrue("storyboard HTTP ${it.code}", it.isSuccessful) }
    }

    /**
     * Captions as text (what Gemini Nano reads) and their Armenian translation (lyrics). YouTube's own caption
     * translation (tlang=) answers 429 without an anti-bot token (2026-10-14), so Google Translate's web endpoint does it.
     */
    @Test fun captionsReadAndTranslate() = runBlocking {
        val info = stream("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        val track = captionTrack(info.subtitles.filter { it.format == MediaFormat.TTML || it.format == MediaFormat.VTT })!!
        val lines = parseCaptions(http.newCall(Request.Builder().url(track.content).build()).execute().use { it.body!!.string() })
        val hy = translateLines(sentences(lines).take(6).map { it.text }, "hy", "en")
        println("captions ${track.languageTag} auto=${track.isAutoGenerated}: ${lines.size} lines, ${parts(paragraphs(lines)).size} part(s); " +
            sentences(lines).take(3).zip(hy).joinToString(" | ") { (l, t) -> "${clock(l.startMs / 1000)} ${l.text} → $t" })
        assertTrue(lines.size > 20 && hy.size == 6 && hy.all { t -> t.any { it in '\u0530'..'\u058F' } || t.none { it.isLetter() } })
    }

    /** The Gemini endpoint and key header as Atube calls them: a wrong key gets Gemini's own "not valid" answer. */
    @Test fun geminiRefusesAWrongKey() = runBlocking {
        val e = runCatching { Gemini.listen("AIzaSyWRONG-KEY-FOR-A-TEST-0000000000000", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", null, "Armenian") }.exceptionOrNull()
        println("Gemini with a wrong key: ${e?.message}")
        assertTrue(e?.message == "The Gemini API key isn't valid")
    }

    @Test fun suggestionsArrive() = runBlocking {
        val s = suggestions("big buck")
        println("suggestions: ${s.take(5)}")
        assertTrue(s.isNotEmpty())
    }

    @Test fun channelTabsLoad() = runBlocking {
        val info = channel("https://www.youtube.com/channel/UCBR8-60-B28hp2BmDPdntcQ")
        val tabs = channelTabs(info)
        println("tabs: ${tabs.map { it.first }}")
        assertTrue(tabs.first().first == "Videos" && tabs.any { it.first == "Playlists" })
        for ((label, h) in tabs) {
            val (items, _) = tabPages(h).first()
            println("  $label: ${items.size} items, first \"${items.firstOrNull()?.name}\"")
            assertTrue(label, items.isNotEmpty())
        }
    }

    /** Filtered search through YouTube's own call: channels only, short videos, the last hour, and a second page. */
    @Test fun searchFilters() = runBlocking {
        val (first, more) = searchPages("lofi", SearchFilter(type = 2))
        val (channels, next) = first()
        println("channels: ${channels.take(3).map { it.name }}")
        assertTrue(channels.isNotEmpty() && channels.all { it is ChannelInfoItem })
        assertTrue("page 2", more(next!!).first.isNotEmpty())
        val (short, _) = searchPages("cat", SearchFilter(type = 1, length = 4)).first()
        println("under 3 min: ${short.take(8).map { (it as StreamInfoItem).duration }}")
        assertTrue(short.isNotEmpty() && short.all { it is StreamInfoItem && it.duration in 1..240 })
        val (recent, _) = searchPages("news", SearchFilter(type = 1, date = 1)).first()
        val ages = recent.mapNotNull { (it as? StreamInfoItem)?.textualUploadDate }
        println("last hour: ${ages.take(8)}")
        assertTrue(ages.count { "minute" in it || "hour" in it || "second" in it } * 2 >= ages.size && ages.isNotEmpty())
    }

    /** YouTube's "most replayed" graph from the website's `next` call, signed out. */
    @Test fun heatmapLoads() = runBlocking {
        val h = heatmap("dQw4w9WgXcQ")!!
        println("most replayed: ${h.markers.size} parts, peaks ${h.peaks}, jump to ${mostReplayed(h)}")
        assertTrue(h.markers.size >= 50 && h.markers.all { it.value in 0f..1f } && h.peaks.isNotEmpty())
    }

    /** Comments newest first: the first page's sort menu, then its "Newest first" (YouTube's own two steps). */
    @Test fun commentsNewestFirst() = runBlocking {
        val (items, next) = newestCommentPages("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "dQw4w9WgXcQ").first()
        val ages = items.map { it.textualUploadDate.orEmpty() }
        println("newest comments: ${items.size}, ages ${ages.take(5)}, next page ${next != null}")
        assertTrue(ages.isNotEmpty() && listOf("second", "minute", "hour").any { it in ages.first() })
    }

    /** A comment from page 2 asked for by its id comes first, as a notification's link would show it. */
    @Test fun highlightedCommentFirst() = runBlocking {
        val url = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"
        val (load, more) = commentPages(url)
        val (page1, next) = load()
        val wanted = more(next!!).first.first().commentId
        val first = highlightedCommentPages(url, "aqz-KE-bpKQ", wanted).first().first.first().commentId
        println("asked $wanted (page 2 of ${page1.size}), got $first first")
        org.junit.Assert.assertEquals(wanted, first)
    }

    /** A live stream's chat: the token from its watch page, then one get_live_chat. Skipped when nothing is live. */
    @Test fun liveChatReads() = runBlocking {
        val (items, _) = searchPages("news live").first()
        val live = items.filterIsInstance<StreamInfoItem>().filter { it.streamType == StreamType.LIVE_STREAM }.sortedByDescending { it.viewCount }
        Assume.assumeTrue("nothing live in the search", live.isNotEmpty())
        val (token, replay) = live.firstNotNullOfOrNull { watchNext(videoId(it.url)!!).chat } ?: error("no chat in ${live.size} live streams")
        val page = LiveChat.fetch(token, replay, 0)
        println("live chat: ${page.msgs.size} messages, first ${page.msgs.firstOrNull()}, wait ${page.waitMs} ms")
        assertTrue(!replay && page.msgs.isNotEmpty() && page.next != null)
    }

    /** LRCLIB knows the song by artist, title and length, with synced lines. */
    @Test fun lrclibFinds() = runBlocking {
        val hit = Lyrics.lookup("Rick Astley", "Never Gonna Give You Up", 213)
        val lines = parseLrc(hit?.path("syncedLyrics")?.textValue().orEmpty())
        println("LRCLIB: ${lines.size} synced lines, first ${lines.firstOrNull()}")
        assertTrue(lines.size >= 20)
    }

    /** SponsorBlock sends every action type asked for (a whole-video label, a highlight) and the labels list. */
    @Test fun sponsorBlockActionTypes() = runBlocking {
        val all = SB_CATEGORIES.keys
        val a = sponsorSegments("AIOyRabFiIA", all) // seen 2026-10-26: sponsor (full and skip), self-promotion, interaction
        val b = sponsorSegments("KyTgvancEok", all) // a highlight
        Labels.want("AIOyRabFiIA")
        println("SponsorBlock: ${a.map { "${it.category}/${it.action}" }}, ${b.map { "${it.category}/${it.action}" }}, label ${Labels.of["AIOyRabFiIA"]}")
        assertTrue(a.any { it.action == "full" } && a.any { it.action == "skip" } && b.any { it.action == "poi" } && Labels.of["AIOyRabFiIA"] == "sponsor")
    }

    /** A channel page signed out: sort chips that change the order, Posts, About, search inside it, and its uploads as a playlist. */
    @Test fun channelExtrasLoad() = runBlocking {
        val e = channelExtras("UCBR8-60-B28hp2BmDPdntcQ")
        val latest = sortedPages(e.sorts[0].second).first().first
        val popular = sortedPages(e.sorts[1].second).first().first
        val posts = postPages(e.id, e.tabs.getValue("posts")).first().first
        val about = channelAbout(e.about!!)!!
        val found = channelSearch(e, "music").first().first
        val uploads = playlistPages(uploadsUrl(e.id)!!).first().first
        println("channel: sorts ${e.sorts.map { it.first }}, latest ${latest.firstOrNull()?.name}, popular ${popular.firstOrNull()?.name}; ${posts.size} posts; about ${about.facts}; search ${found.size}; uploads ${uploads.size}")
        assertTrue(e.sorts.size >= 2 && latest.isNotEmpty() && popular.isNotEmpty() && popular[0].url != latest[0].url)
        assertTrue(posts.isNotEmpty() && about.facts.isNotEmpty() && found.isNotEmpty() && uploads.isNotEmpty())
    }

    /** For you's related videos for a watched video with none kept (the watch page's own list). */
    @Test fun relatedLoads() = runBlocking {
        val r = related("dQw4w9WgXcQ")
        println("related: ${r.size}, first ${r.firstOrNull()?.name}")
        assertTrue(r.size >= 5)
    }

    @Test fun dearrowAndDislikes() = runBlocking {
        val id = "dQw4w9WgXcQ"
        val b = http.newCall(Request.Builder().url("https://sponsor.ajay.app/api/branding/${sbPrefix(id)}").build()).execute().use { dearrowBranding(it.body!!.string(), id) }
        val d = dislikes(id)
        println("DeArrow: $b; dislikes: $d")
        assertTrue(b?.title != null && (d ?: -1) > 0)
    }

    /** Session's request, walk and parsers on public pages (no cookies): the renderers of Watch later, Liked and Playlists. */
    @Test fun sessionParsesPublicPages() {
        fun browse(extra: JsonBuilder<JsonObject>.() -> Unit) = http.newCall(Session.request("browse", extra).build()).execute().use {
            assertTrue("HTTP ${it.code}", it.isSuccessful)
            walk(JsonParser.`object`().from(it.body!!.string()))
        }
        val (videos, next) = browse { value("browseId", "VLUUBR8-60-B28hp2BmDPdntcQ") } // YouTube's own uploads
        val (more, _) = browse { value("continuation", next!!) }
        val (lists, _) = browse { value("browseId", "UCBR8-60-B28hp2BmDPdntcQ"); value("params", "EglwbGF5bGlzdHPyBgQKAkIA") } // its Playlists tab
        for ((what, found) in listOf("uploads" to videos, "uploads page 2" to more, "playlists" to lists)) {
            val items = Session.items(found)
            println("$what: ${found.groupingBy { it.first }.eachCount()} → ${items.size} items, first \"${items.firstOrNull()?.name}\" ${items.firstOrNull()?.url}")
            assertTrue(what, items.isNotEmpty() && items.size == found.size)
        }
        assertTrue("playlists tab gives playlists", Session.items(lists).all { it is PlaylistInfoItem })
    }
}
