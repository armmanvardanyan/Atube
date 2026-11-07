// A plain check runner (`swift run atube-check`): the Command Line Tools have no swift-testing macros. With Xcode
// installed the same cases can move back under Tests/ as @Test functions.
import Foundation
@testable import AtubeCore

// Pure logic, offline. Cases and expected values ported from Android's LogicTest.kt, so both apps agree byte for byte.

func authHeaderLikeYoutubeCom() {
    expect(authHeader(parseCookies("PREF=f6=4; SAPISID=abc; __Secure-3PAPISID=xyz"), origin: YT_ORIGIN, ts: 1_700_000_000)
        == "SAPISIDHASH 1700000000_27b236f59d4ec583d7530f2c7055d2f9c6aecf92 SAPISID3PHASH 1700000000_4104cc6f95720ce2f621ba4619cd60068570557c")
    expect(authHeader(parseCookies("PREF=x"), origin: YT_ORIGIN, ts: 1) == nil)
}

func searchParamsMatchAndroid() {
    expect(searchParams(SearchFilter()) == "8AEB")
    expect(searchParams(SearchFilter(type: 1)) == "EgIQAfABAQ%3D%3D")
    expect(searchParams(SearchFilter(type: 3)) == "EgIQA_ABAQ%3D%3D")
    expect(searchParams(SearchFilter(date: 2)) == "EgIIAvABAQ%3D%3D")
    expect(searchParams(SearchFilter(type: 1, date: 3, length: 2, sort: 3)) == "CAMSBggDEAEYAvABAQ%3D%3D")
    expect(SearchFilter().none)
}

func commentPosting() {
    expect(commentParams("dQw4w9WgXcQ") == "EgtkUXc0dzlXZ1hjUSoCCABQBw%3D%3D")
    expect(commentParams("dQw4w9WgXcQ", parent: "UgxABC") == "EgtkUXc0dzlXZ1hjUSIGVWd4QUJDKgIIAFAH")
}

func highlightedComment() {
    expect(highlightParams("UgzfE-vBIjRUHBZbRN14AaABAg") == "ehpVZ3pmRS12QklqUlVIQlpiUk4xNEFhQUJBZ6ICA8ABAA==")
}

func sessionHandoff() {
    let header = "SID=abc; __Secure-3PSID=def; SAPISID=ghi/jk; __Host-GAPS=1"
    expect(handoffCookies(header) == parseCookies(header))
    expect(handoffCookies("SID=abc; HSID=x") == nil)
    expect(handoffCookies("SAPISID=a\r\nSet-Cookie: x=y") == nil)
    expect(handoffCookies("SAPISID=" + String(repeating: "a", count: 20_000)) == nil)
}

func translations() {
    let c = Catalog(tsv: "Search\tПоиск\nSize {} %\tРазмер {} %\nOn\tВкл.\nRepeat: {}\tПовтор: {}\nbad {}\tплохо\nTwo\\nlines\tДве\\nстроки")
    expect(c.tr("Search") == "Поиск")
    expect(c.tr("Size 115 %") == "Размер 115 %")
    expect(c.tr("Repeat: On") == "Повтор: Вкл.")
    expect(c.tr("Search · Size 90 %") == "Поиск · Размер 90 %")
    expect(c.tr("bad 1") == "bad 1")
    expect(c.tr("Two\nlines") == "Две\nстроки")
}

func androidCatalogsLoad() throws {
    // the iOS app ships Android's own files: they must parse and translate a known phrase
    let dir = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../../app/src/main/assets/i18n").standardized
    for lang in ["ru", "hy"] {
        let c = Catalog(tsv: try String(contentsOf: dir.appendingPathComponent("\(lang).tsv"), encoding: .utf8))
        expect(c.tr("hide watched") != "hide watched")
    }
}

func walkKeepsVideosAndDropsAdsAndShorts() throws {
    let json = try parseJson(Data("""
    {"contents":{"richGridRenderer":{
      "header":{"feedFilterChipBarRenderer":{"contents":[{"chipCloudChipRenderer":{"navigationEndpoint":{"continuationCommand":{"token":"CHIP"}}}}]}},
      "contents":[
        {"richItemRenderer":{"content":{"videoRenderer":{"videoId":"aaaaaaaaaaa","title":{"runs":[{"text":"A"}]},"lengthText":{"simpleText":"1:02:03"}}}}},
        {"richItemRenderer":{"content":{"adSlotRenderer":{"x":{"videoRenderer":{"videoId":"ad"}}}}}},
        {"reelShelfRenderer":{"items":[{"reelItemRenderer":{"videoId":"short"}}]}},
        {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"NEXT"}}}}
      ]}}}
    """.utf8))
    let p = page(json)
    expect(p.items.map(\.id) == ["vaaaaaaaaaaa"])
    expect(p.items.first?.video?.duration == 3723)
    expect(p.next == "NEXT")
    expect(page(json, shorts: true).items.map(\.id).contains("vshort"))
}

func links() {
    expect(videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42") == "dQw4w9WgXcQ")
    expect(videoId("https://youtu.be/dQw4w9WgXcQ?si=x") == "dQw4w9WgXcQ")
    expect(videoId("https://youtube.com/shorts/dQw4w9WgXcQ") == "dQw4w9WgXcQ")
    expect(videoId("dQw4w9WgXcQ") == "dQw4w9WgXcQ")
    expect(videoId("https://www.youtube.com/@rick") == nil)
    expect(startSeconds("https://youtu.be/x?t=1m30s") == 90)
    expect(startSeconds("https://youtu.be/x?t=90") == 90)
    expect(startSeconds("https://youtu.be/x") == nil)
    expect(channelId("https://www.youtube.com/channel/UCuAXFkgsw1L7xaCfnd5JJOw") == "UCuAXFkgsw1L7xaCfnd5JJOw")
    expect(uploadsId("UCuAXFkgsw1L7xaCfnd5JJOw") == "UUuAXFkgsw1L7xaCfnd5JJOw")
    expect(unwrapRedirect("https://www.youtube.com/redirect?event=x&q=https%3A%2F%2Fexample.com%2Fa") == "https://example.com/a")
}

func descriptionChapters() {
    let d = "Intro text\n0:00 Intro\n1:45 - Install\n1:02:03 End\nnot 5:00 a chapter"
    expect(chaptersFromDescription(d).map(\.startMs) == [0, 105_000, 3_723_000])
    expect(chaptersFromDescription(d).map(\.title) == ["Intro", "Install", "End"])
    expect(chaptersFromDescription("1:00 a\n2:00 b\n3:00 c").isEmpty) // must start at 0:00
    let chs = chaptersFromDescription(d)
    expect(chapterTarget(chs, 106_000, forward: false)?.startMs == 0) // 1 s in: the one before
    expect(chapterTarget(chs, 110_000, forward: false)?.startMs == 105_000)
    expect(chapterTarget(chs, 0, forward: true)?.startMs == 105_000)
}

func storyboards() throws {
    let sb = try require(parseStoryboard("https://i.ytimg.com/sb/x/storyboard3_L$L/$N.jpg?sqp=a|48#27#100#10#10#0#default#rs$A|160#90#214#5#5#1000#M$M#rs$B"))
    expect(sb.width == 160 && sb.cols == 5 && sb.interval == 1000)
    expect(sb.url == "https://i.ytimg.com/sb/x/storyboard3_L1/M$M.jpg?sqp=a&sigh=rs$B")
    let f = try require(frameAt(sb, ms: 27_500, duration: 214))
    expect(f.url.contains("M1.jpg") && f.col == 2 && f.row == 0)
}

func streamChoice() {
    func v(_ h: Int, _ fps: Int = 30, _ codecs: String = "avc1.4d401f") -> Format {
        Format(itag: h, url: "u", mime: "video/mp4", codecs: codecs, width: h * 16 / 9, height: h, fps: fps)
    }
    let fs = [v(1080), v(720, 60), v(720), v(480), v(2160, 30, "vp09.00.50.08"),
              Format(itag: 140, url: "a", mime: "audio/mp4", codecs: "mp4a.40.2", bitrate: 130_000),
              Format(itag: 139, url: "b", mime: "audio/mp4", codecs: "mp4a.40.5", bitrate: 50_000)]
    expect(pickVideo(fs, max: 720)?.fps == 60)
    expect(pickVideo(fs, max: 100)?.lines == 480)
    expect(heights(fs) == [1080, 720, 480]) // VP9 isn't muxable to MP4 here
    expect(pickAudio(fs, trackId: nil)?.itag == 140)
    let portrait = Format(itag: 1, url: "", mime: "video/mp4", codecs: "avc1", width: 1080, height: 1920)
    expect(portrait.lines == 1080)
    expect(qualityLabel(1080, 60) == "1080p60" && qualityLabel(720, 30) == "720p")
}

func suggestionsParse() {
    expect(parseSuggestions(Data(#"["rick",[["rick astley",0,[512]],["rick roll",0]],{"k":1}]"#.utf8)) == ["rick astley", "rick roll"])
}

func androidBackupReads() throws {
    // the shape Android's exportBackup writes (keys, kinds, nesting)
    let json = """
    {"app":"atube","version":1,"prefs":{"lang":"ru","autoplay":true,"textSize":90,"tabs":["Home","Subs"]},
     "subs":[{"id":"UCuAXFkgsw1L7xaCfnd5JJOw","name":"Rick Astley","avatar":null}],
     "watched":[{"id":"dQw4w9WgXcQ","url":"https://www.youtube.com/watch?v=dQw4w9WgXcQ","title":"Never","channel":"Rick","thumb":null,"duration":213000,"position":60000,"at":1700000000000}],
     "local":{"hidden":["x"],"muted":[{"id":"UCa","name":"A"}],"words":["spoiler"],"groups":[{"name":"Music","ids":["UCuAXFkgsw1L7xaCfnd5JJOw"]}],
              "memo":{"UCa":{"speed":"150"}},"pending":{"UCa/speed":["150","v1"]},"subsVisit":5,"playlists":[{"id":"p1","name":"Car","at":1,"autoClear":true,"items":[]}],
              "bells":{"UCa":"live"},"time":{"dev":{"2026-10-26":{"":60000,"Rick":60000}}}}}
    """
    let b = try readBackup(Data(json.utf8))
    expect(b.prefs["lang"] == .string("ru") && b.prefs["autoplay"] == .bool(true) && b.prefs["textSize"] == .int(90) && b.prefs["tabs"] == .set(["Home", "Subs"]))
    expect(b.subs.first?.name == "Rick Astley" && b.watched.first?.positionMs == 60000)
    expect(b.local.words == ["spoiler"] && b.local.groups.first?.ids.count == 1 && b.local.memo["UCa"]?["speed"] == "150")
    expect(b.local.playlists.first?.autoClear == true && b.local.bells["UCa"] == "live" && b.local.time["dev"]?["2026-10-26"]?[""] == 60000)
    let again = try readBackup(try JSONEncoder().encode(b))
    expect(again.local == b.local && again.prefs == b.prefs)
    expect((try? readBackup(Data(#"{"app":"other"}"#.utf8))) == nil)
}

func feedRules() {
    let now = Date()
    let v = Video(id: "a", title: "Big spoiler inside", channelId: "UCm", duration: 300)
    let ok = { (x: Video, f: FeedFilter?) in keep(x, hidden: [], muted: [], words: [], watched: { _ in 0 }, f, now: now) }
    expect(ok(v, nil))
    expect(!keep(v, hidden: ["a"], muted: [], words: [], watched: { _ in 0 }, nil, now: now))
    expect(!keep(v, hidden: [], muted: ["UCm"], words: [], watched: { _ in 0 }, nil, now: now))
    expect(!keep(v, hidden: [], muted: [], words: ["SPOILER"], watched: { _ in 0 }, nil, now: now))
    expect(ok(v, FeedFilter(length: 2)) && !ok(v, FeedFilter(length: 1)))
    expect(!ok(v, FeedFilter(minMinutes: 10)) && ok(v, FeedFilter(maxMinutes: 10)))
    var live = v; live.isLive = true; live.duration = 0
    expect(!ok(live, FeedFilter(hideLive: true)) && ok(live, FeedFilter(length: 3))) // unknown length passes
    expect(!keep(v, hidden: [], muted: [], words: [], watched: { _ in 0.95 }, FeedFilter(hideWatched: true), now: now))
    var short = v; short.isShort = true
    expect(!keep(short, hidden: [], muted: [], words: [], watched: { _ in 0 }, nil, now: now, hideShorts: true))
    expect(bellAllows(nil, "video") && !bellAllows("none", "live") && bellAllows("live", "upcoming") && !bellAllows("live", "video"))
    expect(newNotes(["a", "b"], []) == [] && newNotes(["a", "b"], ["x"]) == [] && newNotes(["a", "b", "c"], ["b", "c"]) == ["a"])
}

func watchProgress() {
    func w(_ pos: Int64, _ dur: Int64 = 100_000) -> Watch { Watch(id: "a", url: "https://www.youtube.com/watch?v=a", title: "t", durationMs: dur, positionMs: pos, at: 0) }
    expect(resumeAt(w(5_000)) == 0 && resumeAt(w(50_000)) == 50_000 && resumeAt(w(97_000)) == 0 && resumeAt(nil) == 0)
    expect(markWatched(Video(id: "x", title: "t"), now: 1).fraction == 1)
    let h = heldOf(try! JSONEncoder().encode(Held(now: w(1), queue: [w(2)], repeatMode: 2, shuffle: true)))
    expect(h?.repeatMode == 2 && h?.queue.count == 1)
    var file = w(1); file.url = "file:///x"
    expect(heldOf(try! JSONEncoder().encode(Held(now: file, queue: [], repeatMode: 0, shuffle: false))) == nil)
}

func takeoutAndSearch() {
    let csv = "\u{FEFF}Channel Id,Channel Url,Channel Title\nUCuAXFkgsw1L7xaCfnd5JJOw,http://www.youtube.com/channel/UCuAXFkgsw1L7xaCfnd5JJOw,\"Rick, Astley\"\nbad,row,x\n"
    let subs = parseTakeoutCsv(csv)
    expect(subs.count == 1 && subs[0].name == "Rick, Astley")
    let hist = [Watch(id: "a", url: "https://www.youtube.com/watch?v=a", title: "Never Gonna Give", channel: "Rick", durationMs: 1, positionMs: 0, at: 2)]
    let hits = localSearch("rick", history: hist, playlists: [], saved: [], subs: subs, limit: 10)
    expect(hits.count == 2)
    if case .channel = hits[0] {} else { expect(false) }
    expect(localSearch("  ", history: hist, playlists: [], saved: [], subs: subs, limit: 10).isEmpty)
}

func watchTime() {
    let zone = TimeZone(identifier: "Asia/Yerevan")!
    expect(dayKey(1_761_480_000_000, zone: zone) == "2025-10-26")
    let days = lastDays(2, now: 1_761_480_000_000, zone: zone)
    expect(days == ["2025-10-25", "2025-10-26"])
    let r = recap(["d1": ["2025-10-26": ["": 100, "A": 60, "B": 40]], "d2": ["2025-10-26": ["": 50, "A": 50]]], days)
    expect(r.totals == [0, 150] && r.top.first?.0 == "A" && r.top.first?.1 == 110)
    expect(nudge(600, todayMs: 3_600_000, sessionMs: 0, Limits(dailyMin: 60), shown: []) == "limit")
    expect(nudge(600, todayMs: 0, sessionMs: 0, Limits(bedFrom: 1380, bedTo: 360), shown: []) == nil)
    expect(nudge(30, todayMs: 0, sessionMs: 0, Limits(bedFrom: 1380, bedTo: 360), shown: []) == "bedtime")
}

func sponsorBlock() {
    expect(sbPrefix("x") == "2d71")
    let json = Data("""
    [{"videoID":"other","segments":[{"segment":[1,2],"category":"sponsor","actionType":"skip"}]},
     {"videoID":"abc","segments":[{"segment":[30.5,45],"category":"sponsor","actionType":"skip"},
     {"segment":[5,10],"category":"selfpromo","actionType":"skip"},
     {"segment":[50,60],"category":"sponsor","actionType":"mute"},
     {"segment":[70,80],"category":"intro","actionType":"skip"}]}]
    """.utf8)
    expect(sbSegments(json, "abc", ["sponsor", "selfpromo"]) == [Segment(start: 5000, end: 10000, category: "selfpromo"),
        Segment(start: 30500, end: 45000, category: "sponsor"), Segment(start: 50000, end: 60000, category: "sponsor", action: "mute")])
    let skipped: Set<String> = ["sponsor", "selfpromo"]
    expect(sbChoice("sponsor", skipped: skipped, chosen: []) == "skip" && sbChoice("intro", skipped: skipped, chosen: []) == "show")
    expect(sbChoice("poi_highlight", skipped: skipped.union(["poi_highlight"]), chosen: []) == "show")
    expect(sbChoice("sponsor", skipped: skipped, chosen: ["sponsor=mute", "intro=off"]) == "mute")
    func seg(_ a: String) -> Segment { Segment(start: 0, end: 1000, category: "sponsor", action: a) }
    expect(actionFor(seg("skip"), "skip") == "skip" && actionFor(seg("skip"), "mute") == "mute" && actionFor(seg("mute"), "skip") == "mute")
    expect(actionFor(seg("mute"), "show") == "show" && actionFor(seg("poi"), "show") == "highlight" && actionFor(seg("full"), "skip") == "label")
    expect(actionFor(seg("skip"), "off") == nil)
}

func dearrowRules() {
    let json = Data("""
    {"vid":{"titles":[{"title":"Why >iPhone 17 is >NOT what you think","original":false,"votes":1,"locked":false}],
      "thumbnails":[{"timestamp":12.5,"original":false,"votes":0,"locked":false}]},
     "down":{"titles":[{"title":"Bad","original":false,"votes":-1,"locked":false}],"thumbnails":[{"timestamp":null,"original":true,"votes":3,"locked":false}]},
     "lock":{"titles":[{"title":"Locked","original":false,"votes":-2,"locked":true}],"thumbnails":[]}}
    """.utf8)
    expect(dearrowBranding(json, "vid") == Branding(title: "Why iPhone 17 is NOT what you think", thumbAt: 12.5))
    expect(dearrowBranding(json, "down") == Branding(title: nil, thumbAt: nil))
    expect(dearrowBranding(json, "lock")?.title == "Locked" && dearrowBranding(json, "missing") == nil)
    expect(rydDislikes(Data(#"{"id":"x","likes":19486242,"dislikes":521406,"rating":4.89}"#.utf8)) == 521406)
}

func notInterestedTokens() throws {
    let lockup = try parseJson(Data("""
    {"contentId":"abc","metadata":{"menuButton":{"sheetViewModel":{"listItems":[
      {"listItemViewModel":{"leadingImage":{"sources":[{"clientResource":{"imageName":"NOT_INTERESTED"}}]},
        "rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{"feedbackEndpoint":{"feedbackToken":"T1"}}}}}}},
      {"listItemViewModel":{"leadingImage":{"sources":[{"clientResource":{"imageName":"REMOVE"}}]},
        "rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{"feedbackEndpoint":{"feedbackToken":"T2"}}}}}}}]}}}}
    """.utf8))
    let t = feedbackTokens(lockup)
    expect(t.notInterested == "T1" && t.channel == "T2")
    Feedback.keep([("lockupViewModel", lockup)])
    expect(Feedback.of("abc")?.0 == "T1")
}

nonisolated(unsafe) var failures = 0
nonisolated(unsafe) var current = ""
func expect(_ ok: @autoclosure () throws -> Bool, file: StaticString = #file, line: UInt = #line) rethrows {
    if try !ok() { failures += 1; print("  ✘ \(current) line \(line)") }
}
struct Missing: Error {}
func require<T>(_ v: T?, line: UInt = #line) throws -> T {
    guard let v else { print("  ✘ \(current) line \(line): nil"); failures += 1; throw Missing() }
    return v
}
nonisolated(unsafe) let logic: [(String, () throws -> Void)] = [
    ("authHeaderLikeYoutubeCom", authHeaderLikeYoutubeCom),
    ("searchParamsMatchAndroid", searchParamsMatchAndroid),
    ("commentPosting", commentPosting),
    ("highlightedComment", highlightedComment),
    ("sessionHandoff", sessionHandoff),
    ("translations", translations),
    ("androidCatalogsLoad", androidCatalogsLoad),
    ("walkKeepsVideosAndDropsAdsAndShorts", walkKeepsVideosAndDropsAdsAndShorts),
    ("links", links),
    ("descriptionChapters", descriptionChapters),
    ("storyboards", storyboards),
    ("streamChoice", streamChoice),
    ("suggestionsParse", suggestionsParse), ("androidBackupReads", androidBackupReads), ("feedRules", feedRules),
    ("watchProgress", watchProgress), ("takeoutAndSearch", takeoutAndSearch), ("watchTime", watchTime), ("sponsorBlock", sponsorBlock), ("dearrowRules", dearrowRules), ("notInterestedTokens", notInterestedTokens),
]
