package com.atube

import android.view.KeyEvent
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.Player
import com.materialkolor.hct.Hct
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import java.util.Base64
import com.fasterxml.jackson.databind.ObjectMapper
import kotlin.math.abs
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.grack.nanojson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertFalse
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.localization.DateWrapper
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.nio.file.Files
import java.time.Instant

/** Offline checks of the pure logic: stream choice, parsers, presets, the session's auth header and walk. */
class LogicTest {
    private fun v(h: Int, codec: String, fps: Int = 30, w: Int = 0) = VideoStream.Builder()
        .setId("$h-$codec-$fps").setContent("https://v/$h/$codec/$fps", true).setMediaFormat(MediaFormat.WEBM)
        .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP).setIsVideoOnly(true).setResolution("${h}p")
        .setItagItem(ItagItem.getItag(248).apply { height = h; width = w; this.fps = fps; this.codec = codec })
        .build()

    private fun a(id: String?, type: AudioTrackType?, kbps: Int, lang: String? = null) = AudioStream.Builder()
        .setId("$id-$kbps").setContent("https://a/$id/$kbps", true).setMediaFormat(MediaFormat.WEBMA)
        .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP).setAverageBitrate(kbps)
        .setAudioTrackId(id).setAudioTrackType(type).setAudioLocale(lang?.let { java.util.Locale.forLanguageTag(it) }).build()

    private val all = { _: String -> true }

    @Test fun picksHighestAtOrBelowTarget() {
        val s = listOf(v(2160, "vp09.00.51.08"), v(1080, "vp09.00.40.08"), v(720, "avc1.4d401f"))
        assertEquals(1080, pickVideo(s, 1080, all, all)!!.height)
        assertEquals(720, pickVideo(s, 900, all, all)!!.height)
        assertEquals(720, pickVideo(s, 100, all, all)!!.height) // nothing that low: the smallest there is
    }

    @Test fun prefersHardwareThenFpsThenEfficientCodec() {
        val s = listOf(v(1080, "av01.0.08M.08"), v(1080, "vp09.00.40.08"), v(1080, "avc1.640028"), v(1080, "avc1.64002a", 60))
        assertEquals("avc1.64002a", pickVideo(s, 1080, { it == "video/avc" }, all)!!.codec) // only H.264 in hardware: its 60 fps one
        assertEquals("av01.0.08M.08", pickVideo(s.dropLast(1), 1080, all, all)!!.codec)
    }

    @Test fun skipsHdr() {
        assertNull(codecMime("vp09.02.51.10.01.09.16.09.00"))
        assertNull(codecMime("av01.0.12M.10.0.110.09.16.09.0"))
        assertEquals("video/av01", codecMime("av01.0.08M.08"))
        assertEquals(listOf(1080), heights(listOf(v(2160, "vp09.02.51.10.01.09.16.09.00"), v(1080, "vp09.00.40.08")), all))
    }

    @Test fun picksOriginalAudioAtBestBitrate() {
        val s = listOf(a("en.4", AudioTrackType.DUBBED, 160), a("de.3", AudioTrackType.ORIGINAL, 128), a("de.3", AudioTrackType.ORIGINAL, 64))
        assertEquals(128, pickAudio(s, null)!!.averageBitrate)
        assertEquals("en.4", pickAudio(s, "en.4")!!.audioTrackId)
        assertEquals(listOf("en.4", "de.3"), audioTracks(s).map { it.id })
    }

    @Test fun audioLanguage() {
        val s = listOf(a("en.4", AudioTrackType.ORIGINAL, 128, "en"), a("es.3", AudioTrackType.DUBBED, 128, "es"), a("es.5", AudioTrackType.DESCRIPTIVE, 160, "es"), a("fr.2", AudioTrackType.DUBBED, 128, "fr"))
        assertEquals("en.4", pickAudio(s, null, "")!!.audioTrackId) // nothing picked: the original, never an AI dub
        assertEquals("es.3", pickAudio(s, null, "es")!!.audioTrackId) // Spanish picked before: its dub, never the described one
        assertEquals("en.4", pickAudio(s, null, "de")!!.audioTrackId) // no German here: the original
        assertEquals("fr.2", pickAudio(s, "fr.2", "es")!!.audioTrackId) // the one chosen on this video wins
        val spanish = listOf(a("es.1", AudioTrackType.ORIGINAL, 128, "es"), a("en.2", AudioTrackType.DUBBED, 160, "en"))
        assertEquals("es.1", pickAudio(spanish, null, "es")!!.audioTrackId) // the language's own track before a dub into it
    }

    @Test fun qualityShowsFps() {
        val s = listOf(v(1080, "vp09.00.40.08", 60), v(1080, "avc1.640028"), v(720, "avc1.4d401f"), v(2160, "vp09.02.51.10.01.09.16.09.00", 60))
        assertEquals(listOf(1080 to 60, 720 to 30), sizes(s, all))
        assertEquals("1080p60", qualityLabel(1080, 60))
        assertEquals("720p", qualityLabel(720, 30))
        // a portrait Short: "p" is the short side, in the menu and under the cap
        val short = listOf(v(1920, "avc1.640028", w = 1080), v(1280, "avc1.4d401f", w = 720), v(854, "avc1.4d401e", w = 480))
        assertEquals(listOf(1080 to 30, 720 to 30, 480 to 30), sizes(short, all))
        assertEquals(1280, pickVideo(short, 720, all, all)?.height)
        assertEquals("1", speedText(1f))
        assertEquals("1.25", speedText(1.25f))
        assertEquals(1.25f, speedStep(1f, 1))
        assertEquals(.25f, speedStep(.25f, -1)) // not below a quarter
        assertEquals(4f, speedStep(3.9f, 1))
    }

    @Test fun captionOrder() {
        data class T(val lang: String, val auto: Boolean)
        val t = listOf(T("de", false), T("en", true), T("en", false), T("hy", true))
        assertEquals(listOf(T("en", false), T("en", true), T("de", false), T("hy", true)), captionOrder(t, { it.lang }, { it.auto }, "en"))
        assertEquals(listOf(T("hy", true), T("de", false), T("en", false), T("en", true)), captionOrder(t, { it.lang }, { it.auto }, "hy"))
    }

    @Test fun queueSurvivesRestart() {
        fun w(id: String) = Watch(id, "https://www.youtube.com/watch?v=$id", "Video $id", "Channel", "https://i.ytimg.com/vi/$id/mqdefault.jpg", 60_000, 0, 1)
        val h = Held(w("aaaaaaaaaaa"), listOf(w("bbbbbbbbbbb"), w("ccccccccccc")), androidx.media3.common.Player.REPEAT_MODE_ALL, true)
        assertEquals(h, heldOf(heldJson(h)))
        assertNull(heldOf("not json"))
        assertNull(heldOf(heldJson(Held(null, emptyList(), 0, false)))) // nothing to bring back
        val file = Watch("file:x", "file:///x.mp4", "A file", null, null, 1000, 0, 1)
        assertEquals(listOf("bbbbbbbbbbb"), heldOf(heldJson(Held(file, listOf(w("bbbbbbbbbbb"), file), 0, false)))!!.let { listOfNotNull(it.now?.id) + it.queue.map { q -> q.id } })
    }

    @Test fun transcriptSearch() {
        val rows = listOf(Sentence(0, 2000, "The quick brown fox"), Sentence(5000, 7000, "jumps over the lazy dog"), Sentence(9000, 9500, "The end"))
        assertEquals(rows, transcriptHits(rows, "  "))
        assertEquals(listOf(rows[1]), transcriptHits(rows, "LAZY jumps"))
        assertEquals(listOf(rows[2]), transcriptHits(rows, "THE end")) // every word, in any case
        assertEquals(emptyList<Sentence>(), transcriptHits(rows, "cat"))
        assertEquals(-1, rowAt(rows, -1))
        assertEquals(0, rowAt(rows, 3000)) // between sentences: the one before
        assertEquals(1, rowAt(rows, 5000))
        assertEquals(2, rowAt(rows, 60_000))
    }

    @Test fun parsesTakeoutCsv() {
        val csv = "﻿Channel Id,Channel Url,Channel Title\n" +
            "UCBR8-60-B28hp2BmDPdntcQ,http://www.youtube.com/channel/UCBR8-60-B28hp2BmDPdntcQ,YouTube\n" +
            "UC_x5XG1OV2P6uZZ5FSM9Ttw,http://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw,\"Google for Developers, \"\"Official\"\"\"\n" +
            "UCBR8-60-B28hp2BmDPdntcQ,http://www.youtube.com/channel/UCBR8-60-B28hp2BmDPdntcQ,YouTube\n\n"
        val subs = parseTakeoutCsv(csv)
        assertEquals(listOf("YouTube", "Google for Developers, \"Official\""), subs.map { it.name })
        assertEquals("https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw", subs[1].url)
    }

    @Test fun sponsorBlockPrefixAndSegments() {
        assertEquals("2d71", sbPrefix("x")) // sha256("x") = 2d711642…
        val json = """[{"videoID":"other","segments":[{"segment":[1,2],"category":"sponsor","actionType":"skip"}]},
            {"videoID":"abc","segments":[{"segment":[30.5,45],"category":"sponsor","actionType":"skip"},
            {"segment":[5,10],"category":"selfpromo","actionType":"skip"},
            {"segment":[50,60],"category":"sponsor","actionType":"mute"},
            {"segment":[70,80],"category":"intro","actionType":"skip"}]}]"""
        // 0.14: every action type is kept (a mute part plays silent; skipping isn't decided here)
        assertEquals(
            listOf(Segment(5000, 10000, "selfpromo"), Segment(30500, 45000, "sponsor"), Segment(50000, 60000, "sponsor", "mute")),
            sbSegments(json, "abc", setOf("sponsor", "selfpromo")),
        )
        assertTrue(SB_DEFAULT.all { it in SB_CATEGORIES })
    }

    @Test fun sponsorActions() {
        val skipped = setOf("sponsor", "selfpromo")
        assertEquals("skip", sbChoice("sponsor", skipped, emptySet())) // skipped before 0.14: still skipped
        assertEquals("show", sbChoice("intro", skipped, emptySet())) // the rest show, with a Skip button
        assertEquals("show", sbChoice("poi_highlight", skipped + "poi_highlight", emptySet())) // a moment never "skips"
        assertEquals("mute", sbChoice("sponsor", skipped, setOf("sponsor=mute", "intro=off")))
        assertEquals("off", sbChoice("intro", skipped, setOf("intro=off")))
        fun seg(action: String) = Segment(0, 1000, "sponsor", action)
        assertEquals("skip", actionFor(seg("skip"), "skip"))
        assertEquals("mute", actionFor(seg("skip"), "mute"))
        assertEquals("mute", actionFor(seg("mute"), "skip")) // SponsorBlock's mute parts are never skipped
        assertEquals("show", actionFor(seg("mute"), "show"))
        assertEquals("highlight", actionFor(seg("poi"), "show"))
        assertEquals("chapter", actionFor(seg("chapter"), "show"))
        assertEquals("label", actionFor(seg("full"), "skip"))
        assertNull(actionFor(seg("skip"), "off"))
        assertEquals(mapOf("abc" to "sponsor"), sbLabels("""[{"videoID":"abc","segments":[{"category":"sponsor"}]},{"videoID":"none","segments":[]}]"""))
    }

    @Test fun lrcParses() {
        val lrc = "[ar: Rick Astley]\n[offset:+500]\n[00:18.50]We're no strangers to love\n[00:22]\n[00:23.1][01:05.45]You know the rules\nno time here"
        val rows = parseLrc(lrc)
        assertEquals(listOf(18_000L, 22_600L, 64_950L), rows.map { it.startMs }) // shifted 0.5 s sooner; one line twice
        assertEquals("We're no strangers to love", rows[0].text)
        assertEquals(21_500L, rows[0].endMs) // until the pause line
        assertEquals(listOf("You know the rules", "You know the rules"), rows.drop(1).map { it.text })
        assertEquals(emptyList<Sentence>(), parseLrc("no lyrics here"))
        assertFalse(realLyrics("[00:00.00]probe")) // LRCLIB junk
        assertTrue(realLyrics(lrc))
    }

    @Test fun songFromTitle() {
        assertEquals("Rick Astley" to "Never Gonna Give You Up", songOf("Rick Astley - Never Gonna Give You Up (Official Music Video)", "Rick Astley"))
        assertEquals("Queen" to "Bohemian Rhapsody", songOf("Queen – Bohemian Rhapsody [Official Video Remastered]", "Queen Official"))
        assertEquals("Daft Punk" to "Get Lucky", songOf("Daft Punk - Get Lucky ft. Pharrell Williams", null))
        assertEquals("Adele" to "Hello", songOf("Hello", "Adele - Topic")) // no dash: the channel is the artist
        assertEquals("Taylor Swift" to "Shake It Off", songOf("Shake It Off (Lyric Video)", "TaylorSwiftVEVO".replace("VEVO", " VEVO").replace("TaylorSwift", "Taylor Swift")))
        assertNull(songOf("Untitled", null))
    }

    @Test fun commentSortToken() {
        val next = JsonParser.`object`().from(
            """{"contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[{"videoPrimaryInfoRenderer":{}},
            {"itemSectionRenderer":{"sectionIdentifier":"comment-item-section","contents":[{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"FIRST"}}}}]}}]}}}}}""",
        )
        assertEquals("FIRST", commentsToken(next))
        val page = JsonParser.`object`().from(
            """{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[{"commentsHeaderRenderer":{"sortMenu":{"sortFilterSubMenuRenderer":{"subMenuItems":[
            {"title":"Top","serviceEndpoint":{"continuationCommand":{"token":"TOP"}}},{"title":"Newest","serviceEndpoint":{"continuationCommand":{"token":"NEW"}}}]}}}}]}}]}""",
        )
        assertEquals("NEW", newestToken(page))
        assertNull(commentsToken(JsonParser.`object`().from("""{"contents":{}}""")))
    }

    @Test fun liveChatParses() {
        val next = JsonParser.`object`().from(
            """{"contents":{"twoColumnWatchNextResults":{"conversationBar":{"liveChatRenderer":{"continuations":[{"reloadContinuationData":{"continuation":"CHAT"}}],"isReplay":true}}}}}""",
        )
        assertEquals("CHAT" to true, chatToken(next))
        val live = JsonParser.`object`().from(
            """{"continuationContents":{"liveChatContinuation":{"continuations":[{"invalidationContinuationData":{"continuation":"NEXT","timeoutMs":5000}}],"actions":[
            {"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"1","message":{"runs":[{"text":"hi "},{"emoji":{"shortcuts":[":wave:"],"emojiId":"x"}}]},
              "authorName":{"simpleText":"Ann"},"authorBadges":[{"liveChatAuthorBadgeRenderer":{"icon":{"iconType":"OWNER"}}}]}}}},
            {"addChatItemAction":{"item":{"liveChatPaidMessageRenderer":{"id":"2","message":{"runs":[{"text":"thanks"}]},"authorName":{"simpleText":"Bo"},"purchaseAmountText":{"simpleText":"${'$'}5.00"}}}}},
            {"addChatItemAction":{"item":{"liveChatMembershipItemRenderer":{"id":"3","authorName":{"simpleText":"Cy"},"headerSubtext":{"runs":[{"text":"Welcome!"}]}}}}},
            {"addChatItemAction":{"item":{"liveChatViewerEngagementMessageRenderer":{"id":"4"}}}}]}}}""",
        )
        val page = parseChat(live)
        assertEquals(listOf("hi :wave:", "thanks", "Welcome!"), page.msgs.map { it.text })
        assertTrue(page.msgs[0].owner)
        assertEquals("${'$'}5.00", page.msgs[1].paid)
        assertTrue(page.msgs[2].member)
        assertEquals("NEXT", page.next)
        assertEquals(5000L, page.waitMs)
        val replay = JsonParser.`object`().from(
            """{"continuationContents":{"liveChatContinuation":{"continuations":[{"liveChatReplayContinuationData":{"continuation":"R2"}}],"actions":[
            {"replayChatItemAction":{"videoOffsetTimeMsec":"12500","actions":[{"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"9","message":{"runs":[{"text":"late"}]},"authorName":{"simpleText":"Di"}}}}}]}}]}}}""",
        )
        val r = parseChat(replay)
        assertEquals(12_500L, r.msgs.single().atMs)
        assertEquals("R2", r.next)
        assertEquals(1000L, r.waitMs) // at least a second between asks
        assertNull(parseChat(JsonParser.`object`().from("""{"continuationContents":{"liveChatContinuation":{"actions":[]}}}""")).next) // the chat ended
    }

    @Test fun downloadPresets() {
        val labels = presets(listOf(2160 to 60, 1080 to 60, 720 to 30)).map { it.label }
        assertEquals(listOf("Best 2160p60", "1080p60", "720p", "MP3", "MP3 320 kbps", "M4A", "Opus"), labels)
        assertEquals("Best", presets(emptyList()).first().label)
        assertEquals(listOf("-f", "bv*[height<=720]+ba/b[height<=720]"), presets(listOf(1080 to 30, 720 to 30))[1].args.take(2))
        assertTrue(AUDIO_PRESETS.all { it.audio && "-x" in it.args })
    }

    @Test fun sharedTextAndErrors() {
        assertEquals("https://youtu.be/abc", extractUrl("Look at this https://youtu.be/abc."))
        assertEquals("Video unavailable", errorLine("WARNING: x\nERROR: Video unavailable\n"))
    }

    @Test fun jobStoreRoundTrip() {
        val dir = Files.createTempDirectory("job").toFile()
        val job = Job("id1", listOf("https://youtu.be/a"), "Title \"quoted\"", listOf("-f", "ba"), 42)
        writeJob(dir, job)
        assertEquals(job, readJob(dir))
        val auto = job.copy(auto = true) // auto-downloads wait for Wi-Fi, also after a restart
        writeJob(dir, auto)
        assertEquals(auto, readJob(dir))
        val wifi = job.copy(wifi = true, lyrics = "[00:01.00]la") // Settings › Downloads › Wi-Fi only; a song's lyrics
        writeJob(dir, wifi)
        assertEquals(wifi, readJob(dir))
        val mix = job.copy(auto = true, mix = true) // the offline mix's files say so
        writeJob(dir, mix)
        assertEquals(mix, readJob(dir))
        dir.deleteRecursively()
    }

    @Test fun authHeaderLikeYoutubeCom() {
        // sha1("1700000000 abc https://www.youtube.com") and sha1("1700000000 xyz https://www.youtube.com"), from shasum
        assertEquals(
            "SAPISIDHASH 1700000000_27b236f59d4ec583d7530f2c7055d2f9c6aecf92 SAPISID3PHASH 1700000000_4104cc6f95720ce2f621ba4619cd60068570557c",
            authHeader(parseCookies("PREF=f6=4; SAPISID=abc; __Secure-3PAPISID=xyz"), YT_ORIGIN, 1_700_000_000),
        )
        assertNull(authHeader(parseCookies("PREF=x"), YT_ORIGIN, 1))
    }

    @Test fun walkKeepsVideosAndDropsAdsAndShorts() {
        val json = JsonParser.`object`().from(
            """{"contents":{"richGridRenderer":{
                "header":{"feedFilterChipBarRenderer":{"contents":[{"chipCloudChipRenderer":{"navigationEndpoint":{"continuationCommand":{"token":"CHIP"}}}}]}},
                "contents":[
                  {"richItemRenderer":{"content":{"videoRenderer":{"videoId":"a"}}}},
                  {"richItemRenderer":{"content":{"adSlotRenderer":{"x":{"videoRenderer":{"videoId":"ad"}}}}}},
                  {"richSectionRenderer":{"content":{"richShelfRenderer":{"contents":[{"richItemRenderer":{"content":{"shortsLockupViewModel":{"entityId":"s"}}}}]}}}},
                  {"richItemRenderer":{"content":{"lockupViewModel":{"contentType":"LOCKUP_CONTENT_TYPE_VIDEO","contentId":"b"}}}},
                  {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"NEXT"}}}}
                ]}}}"""
        )
        val (found, next) = walk(json)
        assertEquals(listOf("videoRenderer", "lockupViewModel"), found.map { it.first })
        assertEquals("a", found[0].second.getString("videoId"))
        assertEquals("NEXT", next)
        // Playlist pages: the "load more" block is a view model, with the token one level deeper
        val vm = JsonParser.`object`().from("""{"contents":[{"lockupViewModel":{}},{"continuationItemViewModel":{"continuationCommand":{"innertubeCommand":{"continuationCommand":{"token":"VM"}}}}}]}""")
        assertEquals("VM", walk(vm).second)
    }

    @Test fun notificationInboxParses() {
        val json = JsonParser.`object`().from(
            """{"actions":[{"openPopupAction":{"popup":{"multiPageMenuRenderer":{
                "header":{"simpleMenuHeaderRenderer":{"title":{"simpleText":"Notifications"}}},
                "sections":[
                  {"multiPageMenuNotificationSectionRenderer":{"notificationSectionTitle":{"simpleText":"Important"},"items":[
                    {"notificationRenderer":{"notificationId":"1","shortMessage":{"simpleText":"A replied: hi"},"sentTimeText":{"simpleText":"2 hours ago"},
                      "thumbnail":{"thumbnails":[{"url":"//yt3.ggpht.com/a=s48"},{"url":"//yt3.ggpht.com/a=s88"}]},
                      "videoThumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/abc/default.jpg"}]},
                      "navigationEndpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/watch?v=abc&lc=x"}},"watchEndpoint":{"videoId":"abc"}},"read":false}}]}},
                  {"multiPageMenuNotificationSectionRenderer":{"items":[
                    {"notificationRenderer":{"notificationId":"2","shortMessage":{"runs":[{"text":"B uploaded: "},{"text":"A video"}]},
                      "navigationEndpoint":{"watchEndpoint":{"videoId":"def"}}}},
                    {"notificationRenderer":{"notificationId":"3"}},
                    {"continuationItemRenderer":{"continuationEndpoint":{"getNotificationMenuEndpoint":{"ctoken":"MORE"}}}}
                  ]}}
                ]}}}}]}"""
        )
        val (notes, next) = parseNotes(json)
        assertEquals(listOf("1", "2"), notes.map { it.id }) // one without a message is skipped
        val a = notes[0]
        assertEquals("Important", a.section)
        assertEquals("A replied: hi", a.text)
        assertEquals("2 hours ago", a.time)
        assertEquals("https://yt3.ggpht.com/a=s88", a.avatar)
        assertEquals("https://i.ytimg.com/vi/abc/default.jpg", a.thumb)
        assertEquals("https://www.youtube.com/watch?v=abc&lc=x", a.url)
        val b = notes[1]
        assertEquals("B uploaded: A video", b.text)
        assertEquals("https://www.youtube.com/watch?v=def", b.url)
        assertNull(b.section)
        assertNull(b.avatar)
        assertEquals("MORE", next?.getString("ctoken"))
        // A later page: the items come in an append action, without sections
        val more = JsonParser.`object`().from("""{"actions":[{"appendContinuationItemsAction":{"continuationItems":[{"notificationRenderer":{"notificationId":"4","shortMessage":{"simpleText":"C"}}}]}}]}""")
        assertEquals(listOf("4"), parseNotes(more).first.map { it.id })
        assertNull(parseNotes(more).second)
    }

    @Test fun mixesPlayTheirSeedVideo() {
        assertEquals("aqz-KE-bpKQ", mixSeed("https://www.youtube.com/playlist?list=RDaqz-KE-bpKQ"))
        assertEquals("jNQXAC9IVRw", mixSeed("https://www.youtube.com/watch?v=jNQXAC9IVRw&list=RDaqz-KE-bpKQ"))
        assertNull(mixSeed("https://www.youtube.com/playlist?list=PLMOZDTW7ZvXM"))
    }

    @Test fun linkTimes() {
        assertEquals(90L, startSeconds("https://youtu.be/abc?t=90"))
        assertEquals(90L, startSeconds("https://www.youtube.com/watch?v=abc&t=90s"))
        assertEquals(3723L, startSeconds("https://www.youtube.com/watch?v=abc&t=1h2m3s"))
        assertEquals(15L, startSeconds("https://www.youtube.com/embed/abc?start=15"))
        assertNull(startSeconds("https://www.youtube.com/watch?v=abc"))
        assertEquals(123L, startSeconds("https://www.youtube.com/watch?v=abc&t=123")) // NewPipe's links in comments
        assertEquals("https://www.youtube.com/watch?v=abc&t=151s", withTime("https://www.youtube.com/watch?v=abc", 151))
    }

    @Test fun dearrowFollowsItsOwnRules() {
        val json = """{"vid":{"titles":[{"title":"Why >iPhone 17 is >NOT what you think","original":false,"votes":1,"locked":false}],
            "thumbnails":[{"timestamp":12.5,"original":false,"votes":0,"locked":false}]},
            "down":{"titles":[{"title":"Bad","original":false,"votes":-1,"locked":false}],"thumbnails":[{"timestamp":null,"original":true,"votes":3,"locked":false}]},
            "lock":{"titles":[{"title":"Locked","original":false,"votes":-2,"locked":true}],"thumbnails":[]}}"""
        assertEquals(Branding("Why iPhone 17 is NOT what you think", 12.5), dearrowBranding(json, "vid"))
        assertEquals(Branding(null, null), dearrowBranding(json, "down")) // voted down; an original thumbnail keeps YouTube's
        assertEquals("Locked", dearrowBranding(json, "lock")!!.title)
        assertNull(dearrowBranding(json, "missing"))
        assertEquals(521406L, rydDislikes("""{"id":"x","likes":19486242,"dislikes":521406,"rating":4.89}"""))
    }

    @Test fun chaptersAndScrubbing() {
        val c = listOf(Chapter("Intro", 0, null), Chapter("Part 1", 60_000, null), Chapter("Part 2", 300_000, null))
        assertEquals("Part 1", chapterAt(c, 61_000)!!.title)
        assertEquals(300_000L, chapterEnd(c, 61_000, 900_000))
        assertEquals(900_000L, chapterEnd(c, 400_000, 900_000))
        assertTrue(crossesChapter(c, 59_000, 61_000) && crossesChapter(c, 61_000, 59_000))
        assertFalse(crossesChapter(c, 61_000, 62_000))
        assertEquals(listOf(1f, .5f, .25f), listOf(10f, 60f, 200f).map(::scrubSpeed))
        // 5×5 frames of 160×90, 2 s each: frame 27 is on sheet 1, row 0, column 2
        assertEquals(listOf(1, 320, 0, 160, 90), frameRect(5, 5, 160, 90, 2000, 100, 54_000).toList())
        assertEquals(listOf(3, 640, 360, 160, 90), frameRect(5, 5, 160, 90, 2000, 100, 10_000_000).toList()) // past the end: the last frame
    }

    private fun item(id: String, title: String = "A video", channel: String = "UCBR8-60-B28hp2BmDPdntcQ", seconds: Long = 600, type: StreamType = StreamType.VIDEO_STREAM) =
        StreamInfoItem(0, "https://www.youtube.com/watch?v=$id", title, type).apply {
            uploaderUrl = "https://www.youtube.com/channel/$channel"
            duration = seconds
        }

    @Test fun feedRules() {
        val now = 1_800_000_000_000L
        val none = { _: String? -> 0f }
        fun k(i: StreamInfoItem, f: FeedFilter? = null, hidden: Set<String> = emptySet(), muted: Set<String> = emptySet(), words: List<String> = emptyList(), watched: (String?) -> Float = none) =
            keep(i, hidden, muted, words, watched, f, now)
        assertTrue(k(item("aqz-KE-bpKQ")))
        assertFalse(k(item("aqz-KE-bpKQ"), hidden = setOf("aqz-KE-bpKQ")))
        assertFalse(k(item("aqz-KE-bpKQ"), muted = setOf("UCBR8-60-B28hp2BmDPdntcQ")))
        assertFalse(k(item("aqz-KE-bpKQ", "My REACTION to it"), words = listOf("reaction")))
        assertFalse(k(item("aqz-KE-bpKQ", seconds = 600), FeedFilter(length = 1)))
        assertTrue(k(item("aqz-KE-bpKQ", seconds = 600), FeedFilter(length = 2)))
        assertTrue(k(item("aqz-KE-bpKQ", seconds = -1), FeedFilter(length = 3))) // RSS has no durations
        assertFalse(k(item("aqz-KE-bpKQ", type = StreamType.LIVE_STREAM), FeedFilter(hideLive = true)))
        val premiere = item("aqz-KE-bpKQ").apply { uploadDate = DateWrapper(Instant.ofEpochMilli(now + 3_600_000)) }
        assertFalse(k(premiere, FeedFilter(hidePremieres = true)))
        assertFalse(k(item("aqz-KE-bpKQ"), FeedFilter(hideWatched = true), watched = { .95f }))
        assertTrue(k(item("aqz-KE-bpKQ"), FeedFilter(hideWatched = true), watched = { .5f }))
        assertTrue(FeedFilter(length = 1).needsDetails && !FeedFilter(hideWatched = true).needsDetails)
    }

    @Test fun smallLocalRules() {
        val l = mutableListOf("a", "b", "c")
        recent(l, "c", 2)
        assertEquals(listOf("c", "a"), l)
        assertFalse(shouldAsk(null, "1.5", "v1", null)) // the first time is only noted
        assertTrue(shouldAsk(listOf("1.5", "v1"), "1.5", "v2", null)) // the same choice on another video: ask
        assertFalse(shouldAsk(listOf("1.5", "v1"), "1.5", "v1", null)) // the same video doesn't count
        assertFalse(shouldAsk(listOf("1.5", "v1"), "1.5", "v2", "1.5")) // already remembered
        assertEquals(emptyList<String>(), newIds(listOf("a", "b"), emptyList())) // the first check only learns
        assertEquals(listOf("c"), newIds(listOf("c", "a", "b"), listOf("a", "b")))
        assertNull(caughtUpAt(listOf(3L, 2L, 1L), 0)) // first visit
        assertEquals(2, caughtUpAt(listOf(30L, null, 20L, 10L), 25))
        assertEquals(0, caughtUpAt(listOf(10L), 25))
        assertNull(caughtUpAt(listOf(30L, 40L), 25)) // everything is new
    }

    @Test fun progressAndSleep() {
        fun w(pos: Long, dur: Long = 600_000) = Watch("id", "https://youtu.be/id", "t", null, null, dur, pos, 0)
        assertEquals(0L, resumeAt(w(5_000))) // the first 10 s: from the start
        assertEquals(120_000L, resumeAt(w(120_000)))
        assertEquals(0L, resumeAt(w(590_000))) // the last 5%: it's done
        assertEquals(.5f, w(300_000).fraction)
        assertEquals(1f, fadeVolume(60_000))
        assertEquals(.25f, fadeVolume(15_000))
        assertEquals(0f, fadeVolume(-1))
    }

    @Test fun shakeAndRotation() {
        val d = ShakeDetector()
        assertFalse((0..20).any { d.sample(0f, 0f, 9.8f, it * 20L) }) // resting on a table
        val shakes = (0..10).map { d.sample(25f, 5f, 9.8f, 1000L + it * 50) }
        assertTrue(shakes.count { it } == 1) // one shake, then a pause
        assertEquals(listOf(false, true, null, true, false), listOf(0, 90, 45, 270, 350).map(::sideways))
        val r = RotationRule()
        assertNull(r.reading(false, fullscreen = false))
        assertEquals(true, r.reading(true, fullscreen = false)) // turned sideways: fullscreen
        assertNull(r.reading(true, fullscreen = true))
        assertEquals(false, r.reading(false, fullscreen = true)) // upright again: leave it
        r.reading(true, fullscreen = false)
        r.manual(false) // left fullscreen by the button while sideways: stay upright
        assertTrue(r.portraitLock)
        assertNull(r.reading(true, fullscreen = false))
        assertNull(r.reading(false, fullscreen = false))
        assertFalse(r.portraitLock)
        r.manual(true) // fullscreen by the button while upright: holding it upright doesn't undo it
        assertNull(r.reading(false, fullscreen = true))
    }

    @Test fun backupKeepsSettingTypes() {
        val prefs = mapOf("expert" to true, "quality" to 720, "theme" to "Black", "sbCategories" to setOf("sponsor", "intro"))
        assertEquals(prefs, prefsValues(prefsNode(prefs)))
    }

    @Test fun captionsBecomeText() {
        val ttml = """<?xml version="1.0" encoding="utf-8" ?><tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="00:00:18.800" end="00:00:21.680" style="s2">&#9834; We&#39;re no strangers<br />to love &#9834;</p>
            <p begin="22.1s" dur="3s"><span>You know the rules</span> &amp; so do I</p>
            <p begin="00:00:40.000" end="00:00:41.000"></p></div></body></tt>"""
        assertEquals(
            listOf(Line(18_800, 21_680, "♪ We're no strangers to love ♪"), Line(22_100, 25_100, "You know the rules & so do I")),
            parseCaptions(ttml),
        )
        val vtt = "WEBVTT\n\n00:01.000 --> 00:03.500\nHello <b>there</b>\n\n00:00:04.000 --> 00:00:05.000\nSecond line\n"
        assertEquals(listOf(Line(1000, 3500, "Hello there"), Line(4000, 5000, "Second line")), parseCaptions(vtt))
        assertEquals(62_300L, captionTime("00:01:02.300"))
        assertEquals(62_300L, captionTime("62300ms"))
    }

    @Test fun captionPiecesBecomeSentences() {
        // automatic captions: overlapping pieces that cut sentences
        val auto = listOf(
            Line(18_800, 25_960, "We're no strangers to"), Line(21_800, 29_119, "love. You know the rules and so do"),
            Line(25_960, 30_279, "I. I feel commitments from what I'm"),
        )
        val s = sentences(auto)
        assertEquals(listOf("We're no strangers to love.", "You know the rules and so do I.", "I feel commitments from what I'm"), s.map { it.text })
        assertTrue(s[0].startMs == 18_800L && s[0].endMs in 21_800L..22_500L && s[1].startMs < s[1].endMs && s[2].endMs == 30_279L)
        // lyrics and sound notes stay as they are
        assertEquals(
            listOf("[Music]", "♪ We're no strangers to love ♪", "♪ You know the rules and so do I ♪"),
            sentences(listOf(Line(0, 14_000, "[Music]"), Line(18_640, 21_880, "♪ We're no strangers to love ♪"), Line(22_640, 26_960, "♪ You know the rules and so do I ♪"))).map { it.text },
        )
        // no punctuation: about 16 words, at a piece boundary; fillers dropped, and one after 8 words ends a sentence
        val run = (0 until 5).map { Line(it * 2_000L, it * 2_000L + 2_500, "one two three four five") }
        assertEquals(listOf(20, 5), sentences(run).map { it.text.split(' ').size })
        val um = listOf(Line(0, 2_000, "so i think that we should all"), Line(1_500, 3_500, "go there uh and then we eat"))
        assertEquals(listOf("so i think that we should all go there", "and then we eat"), sentences(um, fillers = EN_FILLERS).map { it.text })
    }

    @Test fun captionsInParts() {
        val lines = (0 until 120).map { Line(it * 5_000L, it * 5_000L + 4_000, "word ".repeat(20).trim()) } // 10 minutes
        val paras = paragraphs(lines)
        assertEquals(20, paras.size) // 30 s each
        assertEquals("[0:30] ", paras[1].toString().take(7))
        val ps = parts(paras, maxChars = 2000)
        assertTrue(ps.size > 1 && ps.all { it.length <= 2000 })
        assertEquals(paras.joinToString("\n"), ps.joinToString("\n"))
        val qs = listOf(Para(0, "intro and hello"), Para(30_000, "the battery lasts two days"), Para(60_000, "camera talk"))
        assertEquals(listOf(30_000L), relevant(qs, "How long does the battery last?").map { it.startMs })
        assertEquals(3, relevant(qs, "what is it?").size) // nothing in common: from the start
    }

    @Test fun modelAnswersParse() {
        val out = "Here are the points:\n- [0:42] The phone is thinner.\n* **[12:05]** Battery lasts two days\n3:10 – Camera is better\n1:02:03 Ending"
        assertEquals(
            listOf(Point(null, "Here are the points:"), Point(42_000, "The phone is thinner."), Point(725_000, "Battery lasts two days"), Point(190_000, "Camera is better"), Point(3_723_000, "Ending")),
            parsePoints(out),
        )
        val chs = tidyChapters(listOf(Point(30_000, "Intro"), Point(50_000, "Too close"), Point(200_000, "Battery"), Point(9_999_000, "Past the end"), Point(null, "No time")), 600_000)
        assertEquals(listOf(Chapter("Intro", 0, null), Chapter("Battery", 200_000, null)), chs)
        val form = "hide words: reaction, \"prank\"\nshortest minutes: none\nlongest minutes: 30 minutes\nhide live streams: yes\nhide premieres: no\nhide watched: no"
        val r = parseRuleForm(form)
        assertEquals(AiRule(listOf("reaction", "prank"), 0, 30, true, false, false), r)
        assertEquals("Hide titles with “reaction”, “prank” · only under 30 min · hide live streams", describe(r))
        assertEquals(AiRule(emptyList(), 0, 0, false, false, false), parseRuleForm("hide words: none"))
        val gt = """[[["Երբեք չեմ հրաժարվի քեզնից\n","Never gonna give you up\n",null],["Երբեք քեզ հուսախաբ չի անի","Never gonna let you down",null]],null,"en"]"""
        assertEquals("Երբեք չեմ հրաժարվի քեզնից\nԵրբեք քեզ հուսախաբ չի անի", parseTranslation(gt))
        assertFalse(keep(item("aqz-KE-bpKQ", seconds = 2400), emptySet(), emptySet(), emptyList(), { 0f }, FeedFilter(maxMinutes = 30), 0))
        assertTrue(keep(item("aqz-KE-bpKQ", seconds = 600), emptySet(), emptySet(), emptyList(), { 0f }, FeedFilter(minMinutes = 5, maxMinutes = 30), 0))
    }

    @Test fun screensReloadOnlyWhenThePictureMustChange() {
        assertTrue(needsReload(soundOnly = true, drop = true, loadedSoundOnly = false, audioMode = false)) // Android Auto connects: drop the picture
        assertFalse(needsReload(soundOnly = true, drop = false, loadedSoundOnly = false, audioMode = false)) // phone locked: keep it, no gap
        assertTrue(needsReload(soundOnly = false, drop = false, loadedSoundOnly = true, audioMode = false)) // phone or car screen opens: add it
        assertFalse(needsReload(soundOnly = false, drop = false, loadedSoundOnly = false, audioMode = false)) // phone back on, picture kept
        assertFalse(needsReload(soundOnly = true, drop = true, loadedSoundOnly = false, audioMode = true)) // Play as audio stays as it is
    }

    @Test fun geminiAnswersParse() {
        val heard = parseHeard("Here you go:\n[0:18] We're no strangers to love ||| Մենք սիրո մեջ օտար չենք\n- [1:02:03] Bye ||| Ցտեսություն\nno time ||| x")
        assertEquals(listOf(Heard(18_000, "We're no strangers to love", "Մենք սիրո մեջ օտար չենք"), Heard(3_723_000, "Bye", "Ցտեսություն")), heard)
        assertEquals(listOf(615_000L), placeHeard(listOf(Heard(15_000, "a", "b")), 600_000).map { it.ms }) // clip-relative time
        assertEquals(listOf(615_000L), placeHeard(listOf(Heard(615_000, "a", "b")), 600_000).map { it.ms }) // already absolute
        assertEquals(listOf(0L..600_000L), clips(600_000, 0))
        assertEquals(listOf(600_000L..1_200_000L, 1_200_000L..1_500_000L, 0L..600_000L), clips(1_500_000, 700_000))
        val models = """{"models":[{"name":"models/gemini-3.8-flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-3.10-flash","supportedGenerationMethods":["generateContent"]},{"name":"models/gemini-3.8-flash-lite","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-4-flash","supportedGenerationMethods":["embedContent"]}]}"""
        assertEquals(listOf("gemini-3.10-flash", "gemini-3.8-flash", "gemini-3.8-flash-lite"), flashModels(models))
        assertEquals("Gemini is busy right now, try again in a minute", geminiError("""{"error":{"code":503,"message":"This model is currently experiencing high demand."}}""", 503))
        runBlocking {
            val tried = mutableListOf<String>()
            val busy = GeminiException("busy", busy = true)
            assertEquals("b", tryModels(listOf("a", "b", "c")) { tried += it; if (it == "a") throw busy else it })
            assertEquals(listOf("a", "b"), tried)
            assertEquals("busy", runCatching { tryModels(listOf("a", "b")) { throw busy } }.exceptionOrNull()?.message)
            tried.clear()
            assertEquals("bad key", runCatching { tryModels(listOf("a", "b")) { tried += it; throw GeminiException("bad key") } }.exceptionOrNull()?.message)
            assertEquals(listOf("a"), tried) // only busy errors try the next model
        }
        assertEquals("The Gemini API key isn't valid", geminiError("""{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}""", 400))
        assertEquals("Gemini's free limit is used up for now", geminiError("{}", 429))
        assertEquals(Plan(listOf("black holes explained", "black hole for beginners"), null), parsePlan("search: black holes explained\n- search: \"black hole for beginners\"\n"))
        assertEquals(Plan(emptyList(), "Which language?"), parsePlan("ask: Which language?"))
        assertEquals(
            listOf("dQw4w9WgXcQ" to "A classic.", null to "Want shorter ones?"),
            parsePicks("1. **[[dQw4w9WgXcQ]]** – A classic.\n\nWant shorter ones?"),
        )
    }

    @Test fun blackThemeIsPureBlack() {
        val d = darkColorScheme()
        val s = d.black()
        assertEquals(Color.Black, s.background)
        assertEquals(Color.Black, s.surface)
        assertTrue(s.surfaceContainer != Color.Black) // cards stay visible
        assertEquals(d.surfaceContainer, s.surfaceContainer) // and keep the theme's tint
    }

    @Test fun seededThemes() {
        fun hue(c: Color) = Hct.fromInt(c.toArgb()).hue
        fun apart(a: Double, b: Double) = abs(a - b).let { minOf(it, 360 - it) }
        val light = seededScheme(Look(), dark = false)
        // Every role comes from the seed: Undo (inversePrimary) is azure, not Material's default purple
        assertTrue(apart(hue(light.inversePrimary), Hct.fromInt(AZURE).hue) < 20)
        assertTrue(light.inversePrimary != lightColorScheme().inversePrimary)
        val dark = seededScheme(Look(), dark = true)
        assertEquals(Color.Black, dark.black().background)
        assertEquals(dark.surfaceContainer, dark.black().surfaceContainer)
        assertTrue(seededScheme(Look(contrast = 2), false).outline != seededScheme(Look(contrast = 0), false).outline)
        // A red seed makes a red theme
        assertTrue(apart(hue(seededScheme(Look(seed = 0xFFE53935.toInt()), false).primary), Hct.fromInt(0xFFE53935.toInt()).hue) < 20)
    }

    @Test fun themeCodes() {
        fun b64(json: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        val l = Look(
            ThemeMode.Black, wallpaper = true, seed = 0xFF112233.toInt(), style = "Vibrant", contrast = 1,
            secondary = 0xFF445566.toInt(), tertiary = 0xFF778899.toInt(), neutral = 0xFFAABBCC.toInt(), name = "Deep sea",
        )
        assertEquals(l, lookOf(codeOf(l)))
        assertEquals(l, lookOf("Try mine: ${codeOf(l)} !")) // found inside a whole message
        assertEquals(Look(name = "Plain"), lookOf(codeOf(Look(name = "Plain"))))
        assertNull(lookOf("hello"))
        assertNull(lookOf("atube-theme:%%%"))
        assertNull(lookOf("atube-theme:" + b64("""{"m":"Dark"}"""))) // no color and no wallpaper
        val odd = lookOf("atube-theme:" + b64("""{"m":"Neon","p":"Plaid","c":9,"s":"112233"}"""))!!
        assertEquals(ThemeMode.System, odd.mode)
        assertEquals("TonalSpot", odd.style)
        assertEquals(2, odd.contrast)
        assertEquals(0xFF112233.toInt(), odd.seed)
        assertEquals(40, lookOf(codeOf(Look(name = "x".repeat(50))))!!.name.length)
    }

    @Test fun hexColors() {
        assertEquals(0xFF2F6BFF.toInt(), parseHex("#2F6BFF"))
        assertEquals(0xFF2F6BFF.toInt(), parseHex(" 2f6bff "))
        assertNull(parseHex("#2F6BF"))
        assertNull(parseHex("#GG0000"))
        assertNull(parseHex(""))
        assertEquals("#2F6BFF", hex(0xFF2F6BFF.toInt()))
        assertEquals("#00000A", hex(0xFF00000A.toInt()))
    }

    @Test fun iconColors() {
        assertEquals(AppIcon.Azure, nearestIcon(AZURE))
        assertEquals(AppIcon.Red, nearestIcon(0xFFE53935.toInt()))
        assertEquals(AppIcon.Green, nearestIcon(0xFF43A047.toInt()))
        assertEquals(AppIcon.Violet, nearestIcon(0xFF7E57C2.toInt()))
        assertEquals(AppIcon.Graphite, nearestIcon(0xFF808080.toInt()))
        // The hue wraps around: a red just under 360° is nearest Red, not Violet
        assertTrue(Hct.fromInt(0xFFF0145A.toInt()).hue > 340 || Hct.fromInt(0xFFF0145A.toInt()).hue < 20)
        assertEquals(AppIcon.Red, nearestIcon(0xFFF0145A.toInt()))
    }

    @Test fun heatmapParses() {
        // Trimmed from a live `next` answer (2026-10-26): millis come as strings, the score as a number
        val json = """{"frameworkUpdates":{"entityBatchUpdate":{"mutations":[{"payload":{"engagementToolbarStateEntityPayload":{}}},
            {"payload":{"macroMarkersListEntity":{"markersList":{"markerType":"MARKER_TYPE_HEATMAP",
            "markers":[{"startMillis":"0","durationMillis":"100000","intensityScoreNormalized":1},
              {"startMillis":"100000","durationMillis":"100000","intensityScoreNormalized":0.2},
              {"startMillis":"200000","durationMillis":"100000","intensityScoreNormalized":0.6}],
            "markersDecoration":{"timedMarkerDecorations":[{"decorationTimeMillis":2140},{"decorationTimeMillis":250000}]}}}}}]}}}"""
        val h = parseHeatmap(JsonParser.`object`().from(json))!!
        assertEquals(3, h.markers.size)
        assertEquals(100_000L, h.markers[1].startMs)
        assertEquals(.6f, h.markers[2].value, 1e-6f)
        assertEquals(listOf(2140L, 250_000L), h.peaks)
        assertEquals(250_000L, mostReplayed(h)) // the peak at 0:02 is people restarting
        assertNull(mostReplayed(Heatmap(h.markers, listOf(2140L))))
        assertNull(parseHeatmap(JsonParser.`object`().from("""{"responseContext":{}}""")))
    }

    @Test fun partLoop() {
        assertEquals(5000L..5000L, nextPart(null, 5000))
        assertEquals(5000L..5000L, nextPart(5000L..5000L, 5500)) // under a second: still only the start
        assertEquals(2000L..5000L, nextPart(5000L..5000L, 2000)) // the end before the start: swapped
        assertNull(nextPart(2000L..5000L, 9000))
        assertEquals(2000L, loopBack(2000L..5000L, 5000))
        assertNull(loopBack(2000L..5000L, 4999))
        assertNull(loopBack(5000L..5000L, 9000))
    }

    @Test fun shuffleAndRepeat() {
        assertEquals(listOf("a", "c", "e"), unshuffle(listOf("a", "b", "c", "d"), listOf("c", "e", "a")))
        assertEquals(Player.REPEAT_MODE_ALL, nextRepeat(Player.REPEAT_MODE_OFF))
        assertEquals(Player.REPEAT_MODE_ONE, nextRepeat(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, nextRepeat(Player.REPEAT_MODE_ONE))
    }

    @Test fun gesturesKeep07Choices() {
        for (s in listOf(Slot.TwoTap, Slot.TwoSide, Slot.TwoUpDown)) assertEquals(Act.None, slotDefault(s, false, true, "close"))
        assertEquals(Act.Play, slotDefault(Slot.DoubleTap, false, true, "close"))
        assertEquals(Act.Skip, slotDefault(Slot.MiniSide, true, true, "skip"))
        assertEquals(Act.Close, slotDefault(Slot.MiniSide, true, true, "close")) // chosen in 0.7: kept
        assertEquals(Act.Skip, slotDefault(Slot.MiniSide, true, true, null)) // never chosen: skips since 0.13
        assertEquals(Act.None, slotDefault(Slot.Sides, true, false, "close"))
        Slot.entries.forEach { s ->
            assertTrue(s.name, s.def in s.choices)
            assertTrue(s.name, slotDefault(s, false, false, "skip") in s.choices)
        }
    }

    @Test fun boostIsCapped() {
        assertEquals(1000, boostMb(30, car = false))
        assertEquals(600, boostMb(6, car = false))
        assertEquals(0, boostMb(6, car = true))
        assertEquals(0, boostMb(-3, car = false))
    }

    @Test fun hidesShorts() {
        fun keeps(i: StreamInfoItem, hide: Boolean) = keep(i, emptySet(), emptySet(), emptyList(), { 0f }, null, 0, hideShorts = hide)
        val short = StreamInfoItem(0, "https://www.youtube.com/shorts/dQw4w9WgXcQ", "A short", StreamType.VIDEO_STREAM)
        val marked = item("aqz-KE-bpKQ").apply { isShortFormContent = true }
        assertFalse(keeps(short, true))
        assertFalse(keeps(marked, true))
        assertTrue(keeps(short, false))
        assertTrue(keeps(item("aqz-KE-bpKQ"), true))
    }

    @Test fun historyAndMarks() {
        val w = markWatched(item("aqz-KE-bpKQ", seconds = 600), 5)!!
        assertEquals(1f, w.fraction)
        assertEquals(0L, resumeAt(w))
        val unknown = markWatched(item("dQw4w9WgXcQ", seconds = 0), 5)!!
        assertEquals(1f, unknown.fraction) // no length known: counted as 1 ms, seen whole
        val all = listOf(
            Watch("a", "https://www.youtube.com/watch?v=a", "Cooking pasta", "Chef", null, 1, 1, 10),
            Watch("b", "https://www.youtube.com/watch?v=b", "Guitar", "Pasta Band", null, 1, 1, 30),
            Watch("file:x", "content://x", "Pasta on my phone", null, null, 1, 1, 20),
        )
        assertEquals(listOf("b", "a"), history(all, " PASTA ").map { it.id }) // title or channel, newest first, no saved files
        assertEquals(listOf("b", "a"), history(all, "").map { it.id })
    }

    @Test fun localSearch() {
        fun w(id: String, title: String, ch: String?, at: Long) = Watch(id, "https://www.youtube.com/watch?v=$id", title, ch, null, 1, 0, at)
        val history = listOf(w("aaaaaaaaaaa", "Big Buck Bunny", "Blender", 30), w("bbbbbbbbbbb", "Cooking pasta", "Chef", 20), Watch("file:x", "content://x", "Bunny file", null, null, 1, 0, 40))
        val lists = listOf(Playlist("1", "Road trip", listOf(w("ccccccccccc", "Bunny song", "Band", 5))), Playlist("2", "Bunny stuff", emptyList()))
        val saved = listOf(Copy("ddddddddddd", "content://d", "Sleepy bunny [ddddddddddd].mp4", false, "full"))
        val subs = listOf(Sub("UC1", "Bunny Channel"), Sub("UC1", "Bunny Channel"), Sub("UC2", "Cats"))
        val hits = localSearch(" BUNNY ", history, lists, saved, subs, 50)
        // channels, then playlists, then videos newest first; saved files of the history aren't videos; a saved copy has no time
        assertEquals(listOf<Any>("UC1", "2", "aaaaaaaaaaa", "ccccccccccc", "ddddddddddd"), hits.map { h ->
            when (h) { is ChannelHit -> h.s.id; is PlaylistHit -> h.p.id; is VideoHit -> h.w.id }
        })
        assertEquals("Road trip", (hits[3] as VideoHit).where)
        assertEquals("Downloaded", (hits[4] as VideoHit).where)
        assertEquals(listOf("aaaaaaaaaaa"), localSearch("bunny blender", history, lists, saved, subs, 50).map { (it as VideoHit).w.id }) // every word
        assertEquals(2, localSearch("bunny", history, lists, saved, subs, 2).size)
        assertTrue(localSearch("  ", history, lists, saved, subs, 50).isEmpty())
    }

    @Test fun autoClearPlaylists() {
        fun w(id: String) = Watch(id, "https://www.youtube.com/watch?v=$id", id, null, null, 0, 0, 0)
        val keep = Playlist("1", "Keep", listOf(w("a"), w("b")))
        val clean = Playlist("2", "Later", listOf(w("a"), w("c")), autoClear = true)
        assertEquals(listOf(Playlist("2", "Later", listOf(w("c")), autoClear = true)), autoClear(listOf(keep, clean), "a"))
        assertTrue(autoClear(listOf(keep, clean), "b").isEmpty()) // only self-cleaning ones
        assertTrue(autoClear(listOf(clean), "zz").isEmpty())
        // the switch is kept in local.json (backups) and survives the first sync's merge by name
        Local.setPlaylistsForTest(listOf(clean))
        val n = Local.node()
        Local.load(null)
        Local.load(n)
        assertEquals(listOf(clean), Local.playlists.toList())
        Local.load(null)
        val (ma, _) = matchByName(listOf(clean.copy(id = "zz")), listOf(Playlist("aa", "later", emptyList())))
        assertTrue(ma[0].autoClear)
    }

    @Test fun localPlaylists() {
        fun w(id: String) = Watch(id, "https://www.youtube.com/watch?v=$id", id, null, null, 0, 0, 0)
        val p = Playlist("1", "Mix", listOf(w("a")))
        assertEquals(p, p.plus(w("a")))
        assertEquals(listOf("a", "b"), p.plus(w("b")).items.map { it.id })
        assertEquals(listOf("b", "c", "a"), listOf("a", "b", "c").moved(0, 2))
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").moved(2, 0))
        val merged = mergePlaylists(listOf(p), listOf(Playlist("", "MIX", listOf(w("a"), w("c"))), Playlist("", "New", listOf(w("d")))), { "x" })
        assertEquals(listOf("a", "c"), merged[0].items.map { it.id })
        assertEquals(Playlist("x", "New", listOf(w("d"))), merged[1])
        // kept in local.json, so backups carry them
        Local.setPlaylistsForTest(listOf(p))
        val n = Local.node()
        Local.load(null)
        Local.load(n)
        assertEquals(listOf(p), Local.playlists.toList())
        Local.load(null)
    }

    @Test fun importsFromOtherApps() {
        val yt = "UCBR8-60-B28hp2BmDPdntcQ"
        val newPipe = parseImport("""{"app_version":"0.27.6","app_version_int":1006,"subscriptions":[
            {"service_id":0,"url":"https://www.youtube.com/channel/$yt","name":"YouTube"},{"service_id":1,"url":"https://soundcloud.com/x","name":"SC"}]}""", 0)!!
        assertEquals(listOf(Sub(yt, "YouTube")), newPipe.subs)

        val libre = parseImport("""{"watchHistory":[{"videoId":"dQw4w9WgXcQ","title":"Never","uploader":"Rick","duration":213}],
            "watchPositions":[{"videoId":"dQw4w9WgXcQ","position":42000}],"localSubscriptions":[{"channelId":"$yt","name":"YouTube"}],
            "localPlaylists":[{"playlist":{"name":"Mix"},"videos":[{"videoId":"aqz-KE-bpKQ","title":"Big Buck","uploader":"Blender","duration":635}]}]}""", 100_000)!!
        assertEquals(yt, libre.subs.single().id)
        assertEquals(42_000L, libre.watched.single().positionMs)
        assertEquals(213_000L, libre.watched.single().durationMs)
        assertEquals("Mix", libre.playlists.single().name)
        assertEquals("aqz-KE-bpKQ", libre.playlists.single().items.single().id)

        val free = parseImport(
            listOf(
                """{"name":"All Channels","subscriptions":[{"id":"$yt","name":"YouTube","thumbnail":"x"}],"_id":"allChannels"}""",
                """{"videoId":"dQw4w9WgXcQ","title":"Never","author":"Rick","lengthSeconds":213,"watchProgress":42.5,"timeWatched":1700000000000,"_id":"h1"}""",
                """{"videoId":"aqz-KE-bpKQ","title":"Old","author":"B","lengthSeconds":635,"watchProgress":1,"timeWatched":1600000000000,"_id":"h2"}""",
                """{"${'$'}${'$'}deleted":true,"_id":"h2"}""",
                """{"videoId":"dQw4w9WgXcQ","title":"Never again","author":"Rick","lengthSeconds":213,"watchProgress":50,"timeWatched":1700000001000,"_id":"h1"}""",
                """{"${'$'}${'$'}indexCreated":{"fieldName":"videoId","unique":true}}""",
                """{"playlistName":"Favorites","videos":[{"videoId":"aqz-KE-bpKQ","title":"Big","author":"B","lengthSeconds":"635","timeAdded":1650000000000}],"_id":"favorites"}""",
            ).joinToString("\n"), 0,
        )!!
        assertEquals(yt, free.subs.single().id)
        val h = free.watched.single() // h2 deleted; the later h1 line wins
        assertEquals("Never again", h.title)
        assertEquals(50_000L, h.positionMs)
        assertEquals(1700000001000L, h.at)
        assertEquals(635_000L, free.playlists.single().items.single().durationMs)

        val takeout = parseImport("Channel Id,Channel Url,Channel Title\n$yt,http://www.youtube.com/channel/$yt,YouTube\n", 0)!!
        assertEquals(yt, takeout.subs.single().id)
        assertNull(parseImport("hello", 0))
        assertNull(parseImport("{\"something\":1}", 0))
    }

    @Test fun searchParams() {
        // The same bytes NewPipe sends for its own filters
        assertEquals(YoutubeSearchQueryHandlerFactory.getSearchParameter(""), searchParams(SearchFilter()))
        assertEquals(YoutubeSearchQueryHandlerFactory.getSearchParameter("videos"), searchParams(SearchFilter(type = 1)))
        assertEquals(YoutubeSearchQueryHandlerFactory.getSearchParameter("playlists"), searchParams(SearchFilter(type = 3)))
        assertEquals("EgIIAvABAQ%3D%3D", searchParams(SearchFilter(date = 2)))
        assertEquals("CAMSBggDEAEYAvABAQ%3D%3D", searchParams(SearchFilter(type = 1, date = 3, length = 2, sort = 3)))
        assertTrue(SearchFilter().none)
    }

    @Test fun autoDownloads() {
        val yt = "UCBR8-60-B28hp2BmDPdntcQ"
        val fresh = item("aqz-KE-bpKQ", channel = yt)
        val other = item("jNQXAC9IVRw", channel = "UC4QobU6STFB0P71PMvOGN5A")
        val live = item("dQw4w9WgXcQ", channel = yt, type = StreamType.LIVE_STREAM)
        val short = StreamInfoItem(0, "https://www.youtube.com/shorts/9bZkp7q19f0", "A short", StreamType.VIDEO_STREAM).apply { uploaderUrl = "https://www.youtube.com/channel/$yt" }
        val soon = item("kJQP7kiw5Fk", channel = yt).apply { uploadDate = DateWrapper(Instant.ofEpochMilli(2_000).atOffset(java.time.ZoneOffset.UTC)) }
        val seenBefore = item("L_jWHffIx5E", channel = yt)
        val items = listOf(fresh, other, live, short, soon, seenBefore)
        assertTrue(autoPicks(items, setOf(yt), emptyList(), 1_000).isEmpty()) // the first check only remembers
        assertEquals(listOf(fresh), autoPicks(items, setOf(yt), listOf("L_jWHffIx5E"), 1_000))
        assertEquals(10, autoPicks(List(15) { item("aqz-KE-bpK" + ('A' + it), channel = yt) }, setOf(yt), listOf("x"), 0).size)
        assertEquals(listOf("--sponsorblock-remove", "selfpromo,sponsor"), sponsorArgs(true, setOf("sponsor", "selfpromo")))
        assertTrue(sponsorArgs(false, setOf("sponsor")).isEmpty())
        assertTrue(sponsorArgs(true, emptySet()).isEmpty())
        assertTrue("bv*[height<=720]+ba/b[height<=720]" in autoArgs("720"))
        assertTrue("m4a" in autoArgs("audio"))
    }

    @Test fun feedRulesEverywhere() {
        val now = 10_000L
        val live = item("dQw4w9WgXcQ", type = StreamType.LIVE_STREAM)
        val soon = item("kJQP7kiw5Fk").apply { uploadDate = DateWrapper(Instant.ofEpochMilli(20_000).atOffset(java.time.ZoneOffset.UTC)) }
        val premiere = item("L_jWHffIx5E").apply { textualUploadDate = "Premieres 10/27/26, 9:00 PM" }
        val seen = item("jNQXAC9IVRw")
        val short = item("aqz-KE-bpKQ", seconds = 60)
        val watched: (String?) -> Float = { if (it == "jNQXAC9IVRw") 1f else 0f }
        fun shown(f: FeedFilter?) = listOf(live, soon, premiere, seen, short).filter { keep(it, emptySet(), emptySet(), emptyList(), watched, f, now) }
        assertEquals(5, shown(null).size) // the rules only (alerts, Chat)
        assertEquals(listOf(short), shown(FeedFilter(hideLive = true, hidePremieres = true, hideWatched = true))) // "Hide in all feeds": no length
        assertEquals(listOf(live, soon, premiere, seen), shown(FeedFilter(length = 2))) // Subscriptions' 4–20 min
        assertTrue(isLive(live) && !isLive(seen))
        assertTrue(isUpcoming(soon, now) && isUpcoming(premiere, now) && !isUpcoming(seen, now))
        assertEquals(20_000L, startOf(soon, now))
        assertNull(startOf(premiere, now)) // YouTube's words only, no time
    }

    @Test fun bellsAndReminders() {
        val now = 10_000L
        for (kind in listOf("video", "live", "upcoming")) {
            assertTrue(bellAllows(null, kind)) // no choice: all
            assertFalse(bellAllows("none", kind))
        }
        assertFalse(bellAllows("live", "video"))
        assertTrue(bellAllows("live", "live") && bellAllows("live", "upcoming"))
        assertEquals("live", kindOf(item("dQw4w9WgXcQ", type = StreamType.LIVE_STREAM), now))
        assertEquals("video", kindOf(item("jNQXAC9IVRw"), now))
        assertEquals(0L, reminderDelay(5_000, now)) // already started: at once
        assertEquals(50_000L, reminderDelay(60_000, now))
        assertNull(reminderDelay(null, now))
        assertNull(reminderDelay(now + 31 * 86_400_000L, now)) // too far ahead to trust
    }

    @Test fun channelParsers() {
        // trimmed from youtube.com's answers for @YouTube (2026-10-26)
        val videos = JsonParser.`object`().from(
            """{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[
            {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@YouTube/videos"}},"browseEndpoint":{"browseId":"UCBR8-60-B28hp2BmDPdntcQ","params":"EgZ2aWRlb3PyBgQKAjoA"}},"content":{"richGridRenderer":{"header":{"chipBarViewModel":{"chips":[
              {"chipViewModel":{"text":"Latest","tapCommand":{"innertubeCommand":{"continuationCommand":{"token":"T1"}}}}},
              {"chipViewModel":{"text":"Popular","tapCommand":{"innertubeCommand":{"continuationCommand":{"token":"T2"}}}}}]}}}}}},
            {"tabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@YouTube/posts"}},"browseEndpoint":{"browseId":"UCBR8-60-B28hp2BmDPdntcQ","params":"EgVwb3N0c_IGBAoCSgA%3D"}}}},
            {"expandableTabRenderer":{"endpoint":{"commandMetadata":{"webCommandMetadata":{"url":"/@YouTube/search"}},"browseEndpoint":{"browseId":"UCBR8-60-B28hp2BmDPdntcQ","params":"EgZzZWFyY2jyBgQKAloA"}}}}]}},
            "header":{"pageHeaderRenderer":{"content":{"pageHeaderViewModel":{"description":{"descriptionPreviewViewModel":{"rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{
              "showEngagementPanelEndpoint":{"engagementPanel":{"x":{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"ABOUT"}}}}}}}}}}}}}}}}}""",
        )
        val e = parseChannelExtras("UCBR8-60-B28hp2BmDPdntcQ", videos)
        assertEquals(listOf("Latest" to "T1", "Popular" to "T2"), e.sorts)
        assertEquals("EgVwb3N0c_IGBAoCSgA=", e.tabs["posts"])
        assertEquals("EgZzZWFyY2jyBgQKAloA", e.search)
        assertEquals("ABOUT", e.about)
        assertEquals("https://www.youtube.com/playlist?list=UUBR8-60-B28hp2BmDPdntcQ", uploadsUrl(e.id))
        val about = parseAbout(
            JsonParser.`object`().from(
                """{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[{"aboutChannelRenderer":{"metadata":{"aboutChannelViewModel":{
                "description":"YouTube's official YouTube channel","country":"United States","subscriberCountText":"46.6M subscribers","videoCountText":"1,668 videos",
                "joinedDateText":{"content":"Joined Nov 13, 2005"},
                "links":[{"channelExternalLinkViewModel":{"title":{"content":"Instagram"},"link":{"content":"instagram.com/youtube","commandRuns":[{"onTap":{"innertubeCommand":{"urlEndpoint":{
                  "url":"https://www.youtube.com/redirect?event=channel_description&q=https%3A%2F%2Finstagram.com%2Fyoutube"}}}}]}}}]}}}}]}}]}""",
            ),
        )!!
        assertEquals("YouTube's official YouTube channel", about.description)
        assertEquals(listOf("Instagram" to "https://instagram.com/youtube"), about.links)
        assertEquals(listOf("46.6M subscribers", "1,668 videos", "Joined Nov 13, 2005", "United States"), about.facts)
        // posts: text, the largest picture, a poll; the header's About token isn't the next page
        val (posts, next) = parsePosts(
            JsonParser.`object`().from(
                """{"header":{"x":{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"ABOUT"}}}}},
                "contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[{"itemSectionRenderer":{"contents":[
                {"backstagePostThreadRenderer":{"post":{"backstagePostRenderer":{"postId":"P1","contentText":{"runs":[{"text":"hello "},{"text":"#tag"}]},
                  "publishedTimeText":{"runs":[{"text":"16 hours ago"}]},"voteCount":{"simpleText":"1.5K"},
                  "backstageAttachment":{"backstageImageRenderer":{"image":{"thumbnails":[{"url":"//yt3.ggpht.com/a=s278"},{"url":"//yt3.ggpht.com/a=s1080"}]}}}}}}},
                {"backstagePostThreadRenderer":{"post":{"backstagePostRenderer":{"postId":"P2","contentText":{"runs":[{"text":"Which one?"}]},
                  "backstageAttachment":{"pollRenderer":{"choices":[{"text":{"runs":[{"text":"A"}]}},{"text":{"runs":[{"text":"B"}]}}],"totalVotes":{"simpleText":"12K votes"}}}}}}},
                {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"NEXT"}}}}]}}]}}}}]}}}""",
            ),
        )
        assertEquals(listOf("P1", "P2"), posts.map { it.id })
        assertEquals("hello #tag", posts[0].text)
        assertEquals("16 hours ago", posts[0].time)
        assertEquals("https://yt3.ggpht.com/a=s1080", posts[0].image)
        assertEquals("1.5K", posts[0].likes)
        assertEquals(listOf("A", "B"), posts[1].poll)
        assertEquals("12K votes", posts[1].votes)
        assertEquals("NEXT", next)
        assertEquals("https://example.com/x?y=1", unwrapRedirect("https://www.youtube.com/redirect?q=https%3A%2F%2Fexample.com%2Fx%3Fy%3D1"))
        assertEquals("https://example.com", unwrapRedirect("https://example.com"))
    }

    @Test fun selectionBulk() {
        val a = item("aqz-KE-bpKQ")
        val b = item("dQw4w9WgXcQ")
        val c = item("jNQXAC9IVRw")
        Select.start(b)
        Select.useToggle(a)
        Select.loaded = listOf(a, b, c)
        Select.useAll()
        assertEquals(listOf(b, a, c), Select.picked.toList()) // in the order picked: the queue and download order
        Select.useToggle(b)
        assertEquals(listOf(a, c), Select.picked.toList())
        Select.clear()
        assertFalse(Select.on)
        assertTrue(Select.picked.isEmpty())
        val presets = bulkPresets()
        assertEquals(listOf("Best", "Up to 1080p", "Up to 720p", "Up to 480p"), presets.filter { !it.audio }.map { it.label })
        assertTrue("bv*[height<=720]+ba/b[height<=720]" in presets[2].args)
    }

    @Test fun forYouRanks() {
        val now = 100 * 86_400_000L
        fun v(id: String, ch: String, at: Long? = null) = item(id, channel = ch).apply { at?.let { uploadDate = DateWrapper(Instant.ofEpochMilli(it).atOffset(java.time.ZoneOffset.UTC)) } }
        val a = v("aaaaaaaaaaa", "UCa")
        val b = v("bbbbbbbbbbb", "UCb")
        val c = v("ccccccccccc", "UCc")
        val seeds = listOf("seed1111111" to 1f, "seed2222222" to 0f)
        val related = mapOf("seed1111111" to listOf(a, b), "seed2222222" to listOf(b, c))
        // b comes from two seeds (1.5 + 0.425), a from the newest fully watched one (1.5), c from the older unfinished one
        assertEquals(listOf(b, a, c), forYou(seeds, related, emptyList(), emptySet(), emptySet(), now))
        assertEquals(listOf(a, b, c), forYou(seeds, related, emptyList(), setOf("UCa"), emptySet(), now)) // a followed channel: +0.5
        assertEquals(listOf(b, c), forYou(seeds, related, emptyList(), emptySet(), setOf("aaaaaaaaaaa"), now)) // watched: out
        // the followed channels' uploads of the last week join in
        val fresh = v("ddddddddddd", "UCd", now - 86_400_000L)
        val old = v("eeeeeeeeeee", "UCe", now - 8 * 86_400_000L)
        assertEquals(listOf(fresh), forYou(emptyList(), emptyMap(), listOf(fresh, old), emptySet(), emptySet(), now))
        // at most 2 of a channel in each 10, while others are left
        val same = (1..5).map { v("sss${it}xxxxxxx", "UCs") }
        val others = (1..3).map { v("ooo${it}xxxxxxx", "UCo$it") }
        val r = forYou(listOf("seed1111111" to 1f, "seed2222222" to 1f), mapOf("seed1111111" to same + others, "seed2222222" to same), emptyList(), emptySet(), emptySet(), now)
        assertEquals(same.take(2) + others, r.take(5))
        assertEquals(8, r.size)
        assertEquals(r, forYou(listOf("seed1111111" to 1f, "seed2222222" to 1f), mapOf("seed1111111" to same + others, "seed2222222" to same), emptyList(), emptySet(), emptySet(), now))
        assertEquals(listOf(2, 0, 1), parseOrder("3, 1, 2", 3))
        assertEquals(listOf(1, 0, 2), parseOrder("2. Then 9, then 2 again", 3)) // out of range and repeats ignored
        assertEquals(listOf(0, 1, 2), parseOrder("I can't help with that", 3))
    }

    @Test fun watchTimeAndBreaks() {
        val utc = java.time.ZoneOffset.UTC
        val midnight = java.time.LocalDate.parse("2026-10-26").atStartOfDay(utc).toInstant().toEpochMilli()
        assertEquals("2026-10-25", dayKey(midnight - 60_000, utc))
        assertEquals("2026-10-26", dayKey(midnight + 60_000, utc))
        assertEquals(listOf("2026-10-24", "2026-10-25", "2026-10-26"), lastDays(3, midnight + 60_000, utc))
        val time = mapOf(
            "phone" to mapOf("2026-10-26" to mapOf("" to 600_000L, "Blender" to 400_000L, "Cats" to 200_000L)),
            "monitor" to mapOf("2026-10-26" to mapOf("" to 300_000L, "Cats" to 300_000L), "2026-10-25" to mapOf("" to 100_000L, "Dogs" to 100_000L)),
        )
        val (totals, top) = recap(time, listOf("2026-10-25", "2026-10-26"))
        assertEquals(listOf(100_000L, 900_000L), totals) // both devices
        assertEquals(listOf("Cats" to 500_000L, "Blender" to 400_000L, "Dogs" to 100_000L), top)
        val l = Limits(dailyMin = 120, breakMin = 30, bedFrom = 23 * 60, bedTo = 6 * 60)
        assertEquals("limit", nudge(10 * 60, 120 * 60_000L, 0, l, emptySet()))
        assertNull(nudge(10 * 60, 120 * 60_000L, 0, l, setOf("limit"))) // once
        assertEquals("break", nudge(10 * 60, 0, 30 * 60_000L, l, emptySet()))
        assertEquals("bedtime", nudge(60, 0, 0, l, emptySet())) // 1:00, inside 23:00–6:00
        assertNull(nudge(12 * 60, 0, 0, l, emptySet()))
        assertNull(nudge(60, 0, 0, l, setOf("bedtime")))
        assertNull(nudge(60, 999 * 60_000L, 999 * 60_000L, Limits(), emptySet())) // all off
        assertTrue(inWindow(0, 0, 420) && !inWindow(420, 0, 420))
        assertEquals("2 h 5 min", spent(125 * 60_000L))
        assertEquals("15 min", spent(15 * 60_000L + 30_000))
    }

    @Test fun backupPlayer() {
        assertEquals(10L, rangeLength(0, null, null, 10)) // the length unknown yet: a whole chunk
        assertEquals(5L, rangeLength(20, null, 25, 10)) // the stream's last bytes
        assertEquals(2L, rangeLength(20, 22, 25, 10)) // the read ends first
        assertEquals(100L, totalOf("bytes 0-9/100"))
        assertNull(totalOf("bytes 0-9/*"))
        assertEquals(
            listOf(BackupStream("v", mapOf("User-Agent" to "x"), false), BackupStream("a", emptyMap(), false)),
            pickBackup(listOf(Fmt("v", null, mapOf("User-Agent" to "x")), Fmt("a", null, null)), Fmt("whole", null, null)),
        )
        assertEquals(listOf(BackupStream("https://x/index.m3u8", emptyMap(), true)), pickBackup(emptyList(), Fmt("https://x/index.m3u8", null, null)))
        assertTrue(pickBackup(emptyList(), Fmt(null, null, null)).isEmpty())
        assertTrue(backupWorth("YouTube answered HTTP 403"))
        assertFalse(backupWorth("Sign in to confirm your age"))
        assertFalse(backupWorth("This video is private"))
    }

    @Test fun chooseGeminiModel() = kotlinx.coroutines.runBlocking {
        fun m(name: String, method: String = "generateContent") = """{"name":"models/$name","supportedGenerationMethods":["$method"]}"""
        val list = listOf(
            m("gemini-3.8-flash"), m("gemini-3.10-flash"), m("gemini-4-argon"), m("gemini-3.1-pro-preview"), m("gemini-3.8-flash-lite"),
            m("gemini-3.1-flash-lite-image"), m("gemini-3.8-flash-tts"), m("gemini-robotics-er-2-preview"), m("gemini-flash-latest"), m("gemini-3-embedding", "embedContent"), m("veo-3"),
        ).joinToString(",")
        assertEquals(listOf("gemini-4-argon", "gemini-3.10-flash", "gemini-3.8-flash", "gemini-3.8-flash-lite", "gemini-3.1-pro-preview"), chatModels("""{"models":[$list]}"""))
        assertEquals("Gemini 3.8 Flash Lite", modelName("gemini-3.8-flash-lite"))
        val tried = mutableListOf<String>()
        // the chosen model first; gone from Google's list, it moves on where another model's own error wouldn't
        assertEquals("b", tryModels(listOf("gone", "b"), "gone") { tried += it; if (it == "gone") throw GeminiException("not found") else it })
        assertEquals(listOf("gone", "b"), tried)
        // a bad key fails on the next model too, and shows
        assertEquals("bad key", runCatching { tryModels(listOf("x", "y", "z"), "x") { throw GeminiException("bad key") } }.exceptionOrNull()?.message)
    }

    @Test fun askGeminiNeverLosesTheResults() = kotlinx.coroutines.runBlocking {
        fun item(id: String) = org.schabi.newpipe.extractor.stream.StreamInfoItem(0, "https://www.youtube.com/watch?v=$id", id, org.schabi.newpipe.extractor.stream.StreamType.VIDEO_STREAM)
        val ids = listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc", "ddddddddddd", "eeeeeeeeeee", "fffffffffff")
        val results = ids.map(::item)
        fun picked(b: List<Block>) = b.filterIsInstance<Block.Pick>().map { it.item.name }
        assertEquals(listOf("bbbbbbbbbbb"), picked(picksOrResults(results) { "[[bbbbbbbbbbb]] Fits." })) // Gemini's choice
        for (fail in listOf<suspend () -> String>({ throw GeminiException(TOO_LONG, busy = true) }, { "" }, { "[[zzzzzzzzzzz]] Made up." })) {
            val shown = picksOrResults(results, fail)
            assertEquals(ids.take(5), picked(shown)) // stalled, empty or invented: the search's own first five
            assertTrue(shown.first() is Block.Words)
        }
        assertEquals(listOf(Block.Words("None fit.")), picksOrResults(results) { "None fit." }) // its own words stay
        assertTrue(hasThinkingLevels("gemini-3.8-flash") && hasThinkingLevels("gemini-10-flash-lite"))
        assertFalse(hasThinkingLevels("gemini-2.5-flash") || hasThinkingLevels("gemini-flash-latest"))
        // A model that never answers gives up at the limit and counts as busy, so the next one is asked
        java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { silent ->
            val started = System.currentTimeMillis()
            val e = runCatching { Gemini.call("k", okhttp3.Request.Builder().url("http://127.0.0.1:${silent.localPort}/"), 300) }.exceptionOrNull() as GeminiException
            assertEquals(TOO_LONG, e.message)
            assertTrue(e.busy && System.currentTimeMillis() - started < 5000)
        }
    }

    @Test fun cutBeforeDownload() {
        assertEquals(10_000L..60_000L, cutRange(10_000, 60_000, 120_000))
        assertEquals(0L..60_000L, cutRange(-1000, 60_000, 120_000)) // the stepper stops at the start
        assertEquals(10_000L..120_000L, cutRange(10_000, 130_000, 120_000)) // and at the end
        assertEquals(10_000L..11_000L, cutRange(10_000, 9_000, 120_000)) // the end can't pass the start
        assertEquals(119_000L..120_000L, cutRange(120_000, 120_000, 120_000)) // always a second to keep
        assertEquals(0L..1000L, cutRange(0, 1000, 1000))

        val mp3 = AUDIO_PRESETS.first { it.label == "MP3" }
        val part = partArgs(mp3, 30_000, 40_000)
        assertEquals("ba[ext=m4a]/ba", part[part.indexOf("-f") + 1]) // Opus in WebM can't be cut exactly
        assertEquals(listOf("--download-sections", "*30.000-40.000"), part.takeLast(2))
        assertEquals("%(title).150B [%(id)s] clip.%(ext)s", outName(part))
        val best = presets(listOf(1080 to 30)).first()
        assertEquals(best.args + clipArgs(0, 5000), partArgs(best, 0, 5000)) // video is untouched
        val shown = partPresets(presets(listOf(1080 to 30))).map { it.label }
        assertTrue("Opus" !in shown && "MP3" in shown && "Best 1080p" in shown)

        assertTrue(wantsSubs(best.args))
        assertFalse(wantsSubs(best.args + clipArgs(0, 5000))) // whole-video times in a part
        assertFalse(wantsSubs(mp3.args))
    }

    @Test fun offlineFirst() {
        assertEquals("dQw4w9WgXcQ", savedId("Rick Astley - Never Gonna Give You Up [dQw4w9WgXcQ].m4a"))
        assertEquals("dQw4w9WgXcQ", savedId("Title [x] [dQw4w9WgXcQ] (2).mp4")) // saved twice; brackets in the title
        assertEquals("dQw4w9WgXcQ", savedId("Title [dQw4w9WgXcQ] clip.mp4"))
        assertNull(savedId("holiday.mp4"))
        assertEquals("clip", copyKind("Title [dQw4w9WgXcQ] clip.mp4"))
        assertEquals("cut", copyKind("Title [dQw4w9WgXcQ] cut (1).mp4"))
        assertEquals("full", copyKind("Title [dQw4w9WgXcQ].mp4"))
        assertEquals("%(title).150B [%(id)s] clip.%(ext)s", outName(listOf("-f", "b") + clipArgs(83_000, 125_500)))
        assertEquals("%(title).150B [%(id)s] cut.%(ext)s", outName(sponsorArgs(true, setOf("sponsor"))))
        assertEquals("%(title).150B [%(id)s].%(ext)s", outName(listOf("-f", "b")))
        assertEquals(listOf("--no-embed-chapters", "--download-sections", "*83.000-125.500"), clipArgs(83_000, 125_500))
        assertTrue("en.*" in subArgs("hy").last() && "-live_chat" in subArgs("hy").last())
        fun copy(audio: Boolean, kind: String = "full") = Copy("dQw4w9WgXcQ", "content://media/x/${if (audio) "a" else "v"}$kind", "x", audio, kind)
        val video = copy(false)
        val song = copy(true)
        assertEquals(video, pickCopy(listOf(song, video), audio = false, online = true)) // a video copy always plays
        assertEquals(song, pickCopy(listOf(song, video), audio = true, online = true)) // sound only, asked for
        assertNull(pickCopy(listOf(song), audio = false, online = true)) // online: the video streams, not the song alone
        assertEquals(song, pickCopy(listOf(song), audio = false, online = false)) // offline: what there is
        assertNull(pickCopy(listOf(copy(false, "clip")), audio = false, online = false)) // never a part
        assertNull(pickCopy(null, audio = false, online = true))
    }

    @Test fun tvKeys() {
        assertEquals("playPause", tvKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, playerOpen = false, controlsShown = false))
        assertEquals("back", tvKey(KeyEvent.KEYCODE_DPAD_LEFT, playerOpen = true, controlsShown = false)) // over the video: seek
        assertNull(tvKey(KeyEvent.KEYCODE_DPAD_LEFT, playerOpen = true, controlsShown = true)) // the controls: focus moves
        assertNull(tvKey(KeyEvent.KEYCODE_DPAD_RIGHT, playerOpen = false, controlsShown = false)) // the pages: focus moves
        assertEquals("controls", tvKey(KeyEvent.KEYCODE_DPAD_CENTER, playerOpen = true, controlsShown = false))
        assertNull(tvKey(KeyEvent.KEYCODE_DPAD_CENTER, playerOpen = true, controlsShown = true)) // Center presses the focused button
        assertEquals("menu", tvKey(KeyEvent.KEYCODE_MENU, playerOpen = true, controlsShown = true))
        assertEquals("search", tvKey(KeyEvent.KEYCODE_SEARCH, playerOpen = false, controlsShown = false))
        assertNull(tvKey(KeyEvent.KEYCODE_A, playerOpen = true, controlsShown = false))
    }

    @Test fun syncMerges() {
        fun w(id: String, at: Long, pos: Long = 0) = Watch(id, "https://www.youtube.com/watch?v=$id", "t", null, null, 1000, pos, at)
        val a = mapOf("aaaaaaaaaaa" to w("aaaaaaaaaaa", 10, 100), "bbbbbbbbbbb" to w("bbbbbbbbbbb", 5))
        val b = mapOf("aaaaaaaaaaa" to w("aaaaaaaaaaa", 20, 900), "ccccccccccc" to w("ccccccccccc", 7))
        val goneB = mapOf("bbbbbbbbbbb" to 6L)
        val (m, g) = lww(a, b, Watch::at, emptyMap(), goneB)
        assertEquals(900L, m.getValue("aaaaaaaaaaa").positionMs) // the newer resume point
        assertNull(m["bbbbbbbbbbb"]) // removed there after it was watched here
        assertEquals(6L, g["bbbbbbbbbbb"])
        assertTrue("ccccccccccc" in m)
        assertEquals(m to g, lww(b, a, Watch::at, goneB, emptyMap())) // either way round
        assertEquals(m to g, lww(m, m, Watch::at, g, g)) // and again
        assertTrue("bbbbbbbbbbb" in lww(mapOf("bbbbbbbbbbb" to w("bbbbbbbbbbb", 9)), emptyMap(), Watch::at, emptyMap(), goneB).first) // watched again later: back
        assertEquals(Section(5, "x"), newer(Section(5, "x"), Section(3, "y")))
        assertEquals(newer(Section(5, "a"), Section(5, "b")), newer(Section(5, "b"), Section(5, "a")))
        // the first sync: one playlist of the same name, the smaller id, both's videos
        val (ma, mb) = matchByName(listOf(Playlist("zz1", "Music", listOf(w("aaaaaaaaaaa", 1)), 10)), listOf(Playlist("aa2", "music", listOf(w("ccccccccccc", 1)), 20)))
        assertEquals(ma, mb)
        assertEquals("aa2", ma[0].id)
        assertEquals(listOf("ccccccccccc", "aaaaaaaaaaa"), ma[0].items.map { it.id })
        assertEquals(20L, ma[0].at)
        // watch time: each device's own, the later copy
        val t1 = mapOf("phone" to mapOf("2026-10-25" to mapOf("" to 5L)), "tv" to mapOf("2026-10-26" to mapOf("" to 1L)))
        val t2 = mapOf("phone" to mapOf("2026-10-26" to mapOf("" to 9L)))
        assertEquals(mapOf("2026-10-26" to mapOf("" to 9L)), mergeTime(t1, t2)["phone"])
        assertEquals(mergeTime(t1, t2), mergeTime(t2, t1))
    }

    @Test fun pairingCode() {
        val nA = ByteArray(32) { 1 }
        val nB = ByteArray(32) { 2 }
        val code = pairingCode("aa".repeat(32), "bb".repeat(32), nA, nB)
        assertTrue(code.length == 6 && code.all { it.isDigit() })
        assertEquals(code, pairingCode("aa".repeat(32), "bb".repeat(32), nA, nB))
        assertFalse(code == pairingCode("ab".repeat(32), "bb".repeat(32), nA, nB)) // another certificate in the middle
        assertFalse(code == pairingCode("aa".repeat(32), "bb".repeat(32), nA, ByteArray(32) { 3 }))
        assertTrue(opens(commitment(nB), nB))
        assertFalse(opens(commitment(nB), nA)) // a nonce changed after the commitment
        assertTrue(nB.contentEquals(unhex(hex(nB))))
    }

    @Test fun syncFrames() {
        val buf = java.io.ByteArrayOutputStream()
        val n = com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("t", "play").put("id", "dQw4w9WgXcQ")
        writeFrame(java.io.DataOutputStream(buf), n)
        assertEquals(n, readFrame(java.io.DataInputStream(buf.toByteArray().inputStream())))
        val huge = java.io.ByteArrayOutputStream().also { java.io.DataOutputStream(it).writeInt(MAX_FRAME + 1) }
        assertTrue(runCatching { readFrame(java.io.DataInputStream(huge.toByteArray().inputStream())) }.exceptionOrNull() is java.io.IOException)
        assertTrue(validVideoId("dQw4w9WgXcQ"))
        assertFalse(validVideoId("../etc/pass"))
        assertFalse(validVideoId("https://x.y/"))
    }

    @Test fun apkTransferHeader() {
        val m = ObjectMapper()
        fun h(code: Int, abi: String = "arm64-v8a", size: Long = 98_000_000) = m.createObjectNode().put("t", "apk").put("size", size).put("versionCode", code).put("abi", abi)
        val arm = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        assertNull(apkOk(h(28), arm, 27))
        assertEquals("That's not newer", apkOk(h(27), arm, 27))
        assertEquals("That's not newer", apkOk(h(26), arm, 27))
        assertEquals("Built for x86_64, not this device", apkOk(h(28, "x86_64"), arm, 27))
        assertNull(apkOk(h(28, "armeabi-v7a"), arm, 27)) // a 32-bit build on a 64-bit phone
        assertEquals("Bad size", apkOk(h(28, size = 0), arm, 27))
        assertEquals("Bad size", apkOk(h(28, size = MAX_APK + 1), arm, 27))
    }

    @Test fun remoteMessages() {
        for (r in listOf(Remote("playPause"), Remote("next"), Remote("prev"), Remote("seek", -10_000), Remote("search", q = "big buck bunny")))
            assertEquals(r, parseRemote(remoteMessage(r)))
        val m = ObjectMapper()
        assertNull(parseRemote(m.createObjectNode().put("t", "ctl").put("a", "rm -rf")))
        assertNull(parseRemote(m.createObjectNode().put("t", "ctl").put("a", "seek").put("ms", 3_600_000)))
        assertNull(parseRemote(m.createObjectNode().put("t", "search").put("q", "   ")))
        assertNull(parseRemote(m.createObjectNode().put("t", "search").put("q", "x".repeat(300))))
        assertNull(parseRemote(m.createObjectNode().put("t", "play")))
    }

    @Test fun sessionHandoff() {
        val header = "SID=abc; __Secure-3PSID=def; SAPISID=ghi/jk; __Host-GAPS=1"
        val lines = handoffCookies(header)!!
        assertTrue(lines.all { "Path=/" in it && "Secure" in it })
        assertTrue(lines.single { it.startsWith("__Host-") }.let { "Domain" !in it })
        assertEquals(3, lines.count { "Domain=.youtube.com" in it })
        assertEquals(parseCookies(header), lines.associate { it.substringBefore(';').substringBefore('=') to it.substringBefore(';').substringAfter('=') })
        assertNull(handoffCookies("SID=abc; HSID=x")) // no SAPISID: not a session
        assertNull(handoffCookies("SAPISID=a\r\nSet-Cookie: x=y"))
        assertNull(handoffCookies("SAPISID=" + "a".repeat(20_000)))
    }

    @Test fun shortsPages() {
        val s1 = item("aaaaaaaaaaa").apply { isShortFormContent = true }
        val s2 = item("bbbbbbbbbbb").apply { isShortFormContent = true }
        val long = item("ccccccccccc")
        val (xs, at) = shortsPages(listOf(s1, long, s2, s2), s2)
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), xs.map { videoId(it.url) }) // Shorts only, once each
        assertEquals(1, at)
        assertEquals(listOf(long) to 0, shortsPages(emptyList(), long)) // not among them: it alone
    }

    @Test fun offlineMix() {
        val now = 10L * 24 * 3_600_000
        val watched = mapOf("aaaaaaaaaaa" to 1f, "bbbbbbbbbbb" to .95f, "ccccccccccc" to .2f)
        val w = { id: String -> watched[id] ?: 0f }
        val c = listOf(item("aaaaaaaaaaa"), item("ccccccccccc"), item("ddddddddddd"), item("ddddddddddd"), item("eeeeeeeeeee"), item("fffffffffff", type = StreamType.LIVE_STREAM), item("ggggggggggg", seconds = 4 * 3600))
        // not watched, not saved, not live; once each; at most n
        assertEquals(listOf("ccccccccccc", "ddddddddddd"), pickMix(c, w, setOf("eeeeeeeeeee"), 5, now).map { videoId(it.url) })
        assertEquals(1, pickMix(c, w, emptySet(), 1, now).size)
        // the mix's files: watched and a day old go; the oldest go while over the cap; other files never
        data class F(val name: String, val size: Long, val at: Long)
        val day = 24 * 3_600_000L
        val files = listOf(
            F("A [aaaaaaaaaaa] mix.mp4", 10, now - 2 * day), // watched, old: goes
            F("B [bbbbbbbbbbb] mix.mp4", 10, now - 3_600_000), // watched, an hour old: stays (for now)
            F("C [ccccccccccc] mix (1).mp4", 30, now - 5 * day), // oldest left: goes when over the cap
            F("D [ddddddddddd] mix.mp4", 30, now - day),
            F("E [eeeeeeeeeee].mp4", 500, now - 9 * day), // saved by hand: never
        )
        fun clean(cap: Long) = mixCleanup(files, F::name, F::size, F::at, w, now, cap).map { it.name.first() }
        assertEquals(listOf('A'), clean(100))
        assertEquals(listOf('A', 'C'), clean(50))
        assertEquals("%(title).150B [%(id)s] mix.%(ext)s", outName(listOf("-f", "b"), mix = true))
        assertEquals("%(title).150B [%(id)s] cut.%(ext)s", outName(listOf("--sponsorblock-remove", "sponsor"), mix = true))
        assertEquals("mix", copyKind("Song [aaaaaaaaaaa] mix (1).mp4"))
        assertEquals("aaaaaaaaaaa", savedId("Song [aaaaaaaaaaa] mix.mp4"))
        assertEquals("mix", pickCopy(listOf(Copy("aaaaaaaaaaa", "u", "Song [aaaaaaaaaaa] mix.mp4", false, "mix")), audio = false, online = true)?.kind) // a mix copy plays
    }

    @Test fun settingsSearch() {
        assertTrue(matches("dark", "Theme", "mode dark light black night system amoled"))
        assertTrue(matches("TEXT si", "Text size", "font bigger smaller larger"))
        assertTrue(matches("sponsor", "Skip sponsored segments", ""))
        assertFalse(matches("on", "Notifications", ""))
        assertFalse(matches(" ", "Text size", ""))
        assertFalse(matches("size dark", "Text size", "font"))
        // 0.12: Expert mode became the Advanced page, last, and its rows answer to their old name too
        assertEquals(Category.Advanced, Category.entries.last())
        assertTrue(matches("stats", "Stats for nerds and fine speed", "expert advanced stats nerds codec bitrate speed slider"))
        assertTrue(matches("expert", "Fine-tune colors", "expert advanced secondary tertiary neutral colors"))
    }

    @Test fun tabStacks() {
        val n = Nav(Tab.Home)
        n.push(Screen.Chat)
        n.push(Screen.Chat) // the same screen twice stays once
        assertEquals(listOf<Screen>(Screen.Chat), n.stack.toList())
        assertFalse(n.select(Tab.Library)) // another tab opens as it was left
        assertNull(n.top)
        n.push(Screen.Downloads)
        assertFalse(n.select(Tab.Home)) // Home still has its screen
        assertEquals(Screen.Chat, n.top)
        assertFalse(n.select(Tab.Home)) // the open tab again: back to its first screen…
        assertNull(n.top)
        assertTrue(n.select(Tab.Home)) // …and again: to the top of its feed
        n.select(Tab.Library)
        assertEquals(Screen.Downloads, n.top)
        assertTrue(n.back(Tab.Home)) // pops You's screen
        assertTrue(n.back(Tab.Home)) // You's first screen: Home, not out of the app
        assertEquals(Tab.Home, n.tab)
        assertFalse(n.back(Tab.Home)) // Home's first screen: the app leaves
        assertFalse(n.canBack(Tab.Home))
        assertTrue(n.canBack(Tab.Subs)) // a start tab other than Home is where Back ends
        n.push(Screen.Chat)
        n.reset(Tab.Subs)
        assertEquals(Tab.Subs, n.tab)
        n.select(Tab.Home)
        assertNull(n.top)
    }

    @Test fun tabsStayReachable() {
        val all = Tab.entries.toList()
        assertEquals(all, visibleTabs(all, emptySet()))
        assertEquals(listOf(Tab.Home, Tab.Library), visibleTabs(all, all.toSet())) // Home and You can't be hidden
        assertEquals(listOf(Tab.Library, Tab.Home, Tab.Subs), visibleTabs(listOf(Tab.Library, Tab.Home, Tab.Subs, Tab.Downloads), setOf(Tab.Downloads)))
    }

    @Test fun offlineKeepsTheFeed() {
        val a = "UCBR8-60-B28hp2BmDPdntcQ"
        val b = "UCSMOQeBJ2RAnuFungnQOxLg"
        val old = listOf(item("aaaaaaaaaaa", channel = a), item("bbbbbbbbbbb", channel = b))
        assertNull(refreshed(old, listOf(a to null, b to null))) // every channel failed: the old feed and its cache stay
        val r = refreshed(old, listOf(a to listOf(item("ccccccccccc", channel = a)), b to null))!!
        assertEquals(setOf("ccccccccccc", "bbbbbbbbbbb"), r.map { videoId(it.url) }.toSet()) // b failed: its old video stays
        assertEquals(0, refreshed(old, emptyList())!!.size) // no channels, no feed
    }

    @Test fun twoFingerGestures() {
        fun g(ax: Float, ay: Float, bx: Float, by: Float, zoom: Float = 1f, ms: Long = 200) = twoFingerGesture(Offset(ax, ay), Offset(bx, by), zoom, ms, far = 100f, slop = 10f)
        assertEquals(Two.Down, g(5f, 150f, -10f, 140f))
        assertEquals(Two.Up, g(0f, -130f, 20f, -160f, zoom = 1.1f))
        assertEquals(Two.Left, g(-150f, 30f, -120f, 10f))
        assertEquals(Two.Right, g(140f, -20f, 160f, 0f))
        assertEquals(Two.Apart, g(150f, 0f, 160f, 0f, zoom = 1.3f)) // spread while moving: a pinch, never a swipe
        assertEquals(Two.Together, g(0f, 0f, 0f, 0f, zoom = .7f))
        assertEquals(Two.Tap, g(3f, 2f, -2f, 1f, zoom = 1.02f, ms = 150))
        assertNull(g(3f, 2f, -2f, 1f, ms = 600)) // held, not tapped
        assertNull(g(50f, 0f, 60f, 0f)) // too short for a swipe
        assertNull(g(0f, 0f, 260f, 0f)) // a resting thumb while the other finger scrubs
        assertNull(g(150f, 0f, -150f, 0f, zoom = 1.1f)) // opposite ways
    }

    @Test fun wideLayouts() {
        // 12.3-inch 1920x720 at 160 dpi, below a 24 dp status bar: the video takes the height, details beside it
        assertTrue(sideBySide(1920f, 696f))
        assertEquals(1237.3f, wideVideoWidth(1920f, 696f), .5f)
        // the same screen at 240 dpi
        assertTrue(sideBySide(1280f, 456f))
        assertEquals(810.7f, wideVideoWidth(1280f, 456f), .5f)
        // a tablet sideways keeps the details under the video
        assertFalse(sideBySide(1280f, 776f))
        assertEquals(793.6f, wideVideoWidth(1280f, 776f), .5f)
        // a phone sideways: two thirds of the width
        assertTrue(sideBySide(851f, 369f))
        assertEquals(561.7f, wideVideoWidth(851f, 369f), .5f)
    }

    @Test fun chapterJumps() {
        val chs = listOf(Chapter("Intro", 0, null), Chapter("Two", 60_000, null), Chapter("Three", 120_000, null))
        assertEquals("Two", chapterTarget(chs, 10_000, forward = true)?.title)
        assertNull(chapterTarget(chs, 130_000, forward = true))
        assertEquals("Two", chapterTarget(chs, 70_000, forward = false)?.title) // 10 s in: this chapter's start
        assertEquals("Intro", chapterTarget(chs, 61_000, forward = false)?.title) // just begun: the one before
        assertNull(chapterTarget(chs, 1_000, forward = false))
        assertNull(chapterTarget(emptyList(), 5_000, forward = true))
    }

    @Test fun longScreens() {
        assertTrue(longScreen(1920 to 720)); assertTrue(longScreen(720 to 1920)); assertTrue(longScreen(1280 to 480))
        assertFalse(longScreen(2400 to 1080)); assertFalse(longScreen(1280 to 800)); assertFalse(longScreen(1080 to 1080))
    }

    @Test fun commentPosting() {
        assertEquals("EgtkUXc0dzlXZ1hjUSoCCABQBw%3D%3D", commentParams("dQw4w9WgXcQ"))
        assertEquals("EgtkUXc0dzlXZ1hjUSIGVWd4QUJDKgIIAFAH", commentParams("dQw4w9WgXcQ", "UgxABC"))
    }

    @Test fun inboxAlerts() {
        assertEquals(emptyList<String>(), newNotes(listOf("a", "b"), emptyList())) // the first check only remembers
        assertEquals(emptyList<String>(), newNotes(listOf("a", "b"), listOf("x"))) // a whole page new: too many to tell
        assertEquals(listOf("a"), newNotes(listOf("a", "b", "c"), listOf("b", "c")))
        assertEquals(5, newNotes((1..9).map { "$it" } + "old", listOf("old")).size)
    }

    @Test fun commentTokens() {
        val page = com.grack.nanojson.JsonParser.`object`().from("""
            {"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
              {"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentId":"UgxMINE","commentKey":"k1","commentSurfaceKey":"s1","toolbarStateKey":"st1","toolbarSurfaceKey":"ts1"}}}},
              {"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentId":"UgxOTHER","commentKey":"k2","commentSurfaceKey":"s2","toolbarStateKey":"st2","toolbarSurfaceKey":"ts2"}}}},
              {"commentRenderer":{"commentId":"UgxOLD","actionButtons":{"replyButton":{"createCommentReplyDialogEndpoint":{"dialog":{"replyButton":{"serviceEndpoint":{"createCommentReplyEndpoint":{"createReplyParams":"R-OLD"}}}}}}}}}
            ]}}],
             "frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"entityKey":"ts1","payload":{"engagementToolbarSurfaceEntityPayload":{
                 "likeCommand":{"innertubeCommand":{"performCommentActionEndpoint":{"action":"LIKE1"}}},
                 "unlikeCommand":{"innertubeCommand":{"performCommentActionEndpoint":{"action":"UNLIKE1"}}},
                 "replyCommand":{"innertubeCommand":{"createCommentReplyDialogEndpoint":{"dialog":{"replyButton":{"serviceEndpoint":{"createCommentReplyEndpoint":{"createReplyParams":"R1"}}}}}}}}}},
              {"entityKey":"st1","payload":{"engagementToolbarStateEntityPayload":{"likeState":"TOOLBAR_LIKE_STATE_LIKED"}}},
              {"entityKey":"s1","payload":{"commentSurfaceEntityPayload":{"menu":{"items":[
                 {"item":{"icon":{"iconType":"EDIT"},"serviceEndpoint":{"updateCommentEndpoint":{"updateCommentParams":"E1"}}}},
                 {"item":{"icon":{"iconType":"DELETE"},"serviceEndpoint":{"confirmDialog":{"confirmButton":{"performCommentActionEndpoint":{"action":"DEL1"}}}}}},
                 {"item":{"icon":{"iconType":"FLAG"},"serviceEndpoint":{"performCommentActionEndpoint":{"action":"OTHER"}}}}]}}}},
              {"entityKey":"ts2","payload":{"engagementToolbarSurfaceEntityPayload":{"likeCommand":{"innertubeCommand":{"performCommentActionEndpoint":{"action":"LIKE2"}}}}}}
            ]}}}
        """.trimIndent())
        val t = parseCommentTokens(page)
        val mine = t.getValue("UgxMINE")
        assertEquals("R1", mine.reply)
        assertEquals(Triple("comment/update_comment", "updateCommentParams", "E1"), mine.edit)
        assertEquals("DEL1", mine.delete)
        assertEquals("LIKE1", mine.like); assertEquals("UNLIKE1", mine.unlike); assertTrue(mine.liked)
        val other = t.getValue("UgxOTHER")
        assertNull(other.edit); assertNull(other.delete); assertEquals("LIKE2", other.like); assertFalse(other.liked)
        assertEquals("R-OLD", t.getValue("UgxOLD").reply)
    }

    @Test fun highlightedComment() {
        // YouTube's own params in this comment's link (publishedTimeCommand, 2026-10-30), URL-decoded
        assertEquals("ehpVZ3pmRS12QklqUlVIQlpiUk4xNEFhQUJBZ6ICA8ABAA==", highlightParams("UgzfE-vBIjRUHBZbRN14AaABAg"))
    }

    @Test fun translations() {
        val c = Catalog("Search\tПоиск\nSize {} %\tРазмер {} %\nOn\tВкл.\nRepeat: {}\tПовтор: {}\nbad {}\tплохо\nTwo\\nlines\tДве\\nстроки")
        assertEquals("Поиск", c.tr("Search"))
        assertEquals("Размер 115 %", c.tr("Size 115 %"))
        assertEquals("Повтор: Вкл.", c.tr("Repeat: On")) // a value that is itself a phrase
        assertEquals("Поиск · Размер 90 %", c.tr("Search · Size 90 %"))
        assertEquals("bad 1", c.tr("bad 1")) // a translation that lost its {} is dropped
        assertEquals("Две\nстроки", c.tr("Two\nlines"))
        assertEquals("A video title", c.tr("A video title"))
        for (lang in listOf("ru", "hy")) { // the shipped catalogs: every line parsed, no key lost
            val tsv = java.io.File("src/main/assets/i18n/$lang.tsv").readText()
            assertNotEquals("Settings", Catalog(tsv).tr("Settings"))
            assertNotEquals("Size 115 %", Catalog(tsv).tr("Size 115 %"))
        }
    }

    @Test fun notInterestedTokens() {
        // a signed-in Home lockup's menu (YouTube.js shape) and an older videoRenderer menu
        val lockup = JsonParser.`object`().from("""{"contentId":"abc","metadata":{"menuButton":{"sheetViewModel":{"listItems":[
            {"listItemViewModel":{"title":{"content":"Не интересует"},"leadingImage":{"sources":[{"clientResource":{"imageName":"NOT_INTERESTED"}}]},
              "rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{"feedbackEndpoint":{"feedbackToken":"T1"}}}}}}},
            {"listItemViewModel":{"title":{"content":"x"},"leadingImage":{"sources":[{"clientResource":{"imageName":"REMOVE"}}]},
              "rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{"feedbackEndpoint":{"feedbackToken":"T2"}}}}}}}]}}}}""")
        assertEquals("T1" to "T2", feedbackTokens(lockup))
        val old = JsonParser.`object`().from("""{"videoId":"v","menu":{"menuRenderer":{"items":[
            {"menuServiceItemRenderer":{"icon":{"iconType":"NOT_INTERESTED"},"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"N"}}}}]}}}""")
        assertEquals("N" to null, feedbackTokens(old))
        Feedback.keep(listOf("lockupViewModel" to lockup))
        assertEquals("T1", Feedback.tokens["abc"]?.first)
    }
}
