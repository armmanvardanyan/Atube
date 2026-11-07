import Foundation
@testable import AtubeCore

// Live YouTube, like Android's YtSmokeTest: these fail first when YouTube changes something.

func playerGivesHls() async throws {
    let s = try await Yt.stream("dQw4w9WgXcQ")
    expect(s.hls != nil)
    expect(s.title.contains("Never Gonna Give You Up"))
    expect(s.duration > 200 && s.channelId == "UCuAXFkgsw1L7xaCfnd5JJOw")
    expect(pickVideo(s.formats, max: 1080)?.lines == 1080)
    expect(pickAudio(s.formats, trackId: nil)?.mime == "audio/mp4")
    expect(!s.captions.isEmpty && s.storyboard != nil)
    let m3u8 = String(decoding: try await InnerTube.shared.get(s.hls!), as: UTF8.self)
    expect(m3u8.contains("#EXT-X-STREAM-INF") && m3u8.contains("1920x1080"))
}

func searchFinds() async throws {
    let c = try await searchPages("rick astley never gonna give you up").first()
    expect(c.items.contains { $0.video?.id == "dQw4w9WgXcQ" })
    expect(c.next != nil)
    let more = try await searchPages("rick astley never gonna give you up").more(c.next!)
    expect(!more.items.isEmpty)
    let v = c.items.compactMap(\.video).first { $0.id == "dQw4w9WgXcQ" }
    expect(v?.channelId == "UCuAXFkgsw1L7xaCfnd5JJOw" && (v?.duration ?? 0) > 200 && v?.views != nil)
}

func filteredSearch() async throws {
    let c = try await searchPages("music", SearchFilter(type: 2)).first()
    expect(!c.items.isEmpty && c.items.allSatisfy { if case .channel = $0 { true } else { false } })
    let short = try await searchPages("cat", SearchFilter(type: 1, length: 4)).first()
    expect(!short.items.isEmpty && short.items.compactMap(\.video).allSatisfy { $0.duration > 0 && $0.duration <= 240 })
}

func watchPageLoads() async throws {
    let w = try await Yt.watch("rfscVS0vtbw")
    expect(w.title.contains("Python"))
    expect(w.channel?.id == "UC8butISFwT-Wl7EV0hUK0BQ" && w.channel?.info != nil)
    expect(w.chapters.count > 20)
    expect(w.related.count >= 10 && w.commentsToken != nil)
    expect(w.likes != nil && w.views != nil && w.date != nil)
    expect(w.description.contains { if case .link = $0 { true } else { false } })
}

func heatmapLoads() async throws {
    let w = try await Yt.watch("dQw4w9WgXcQ")
    expect((w.heat?.markers.count ?? 0) >= 50)
}

func channelVideosTab() async throws {
    let c = try await publicPages("browse", ["browseId": "UCuAXFkgsw1L7xaCfnd5JJOw", "params": "EgZ2aWRlb3PyBgQKAjoA"]).first()
    let vs = c.items.compactMap(\.video)
    expect(vs.count >= 20 && vs.allSatisfy { $0.duration > 0 || $0.isLive || $0.isUpcoming })
    expect(c.next != nil)
}

func playlistPages() async throws {
    let c = try await publicPages("browse", ["browseId": "VLPLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI"]).first()
    expect(c.items.compactMap(\.video).count >= 50)
}

func suggestionsLoad() async throws {
    let s = try await suggestions("rick ast")
    expect(s.contains { $0.contains("rick astley") })
}

func captionsLoad() async throws {
    let s = try await Yt.stream("dQw4w9WgXcQ")
    let t = captionChoices(s.captions, lang: "en").first!
    expect(t.lang.hasPrefix("en") && !t.auto)
    let cues = try await Yt.captions(t)
    expect(cues.count > 20 && cues.contains { $0.text.lowercased().contains("never gonna") })
}

func sponsorBlockLive() async throws {
    // any video sharing a prefix has segments; read one through the same call the player makes
    let raw = try JSONSerialization.jsonObject(with: try await InnerTube.shared.get(URL(string: "https://sponsor.ajay.app/api/skipSegments/2d71")!)) as? [J] ?? []
    let id = try require(raw.first { !$0.arr("segments").isEmpty }?.str("videoID"))
    let segs = try await SponsorBlock.segments(id, Set(SB_CATEGORIES.map(\.key)))
    expect(!segs.isEmpty && segs.allSatisfy { $0.end > $0.start })
    _ = try await SponsorBlock.branding("dQw4w9WgXcQ")
    let dis = try await SponsorBlock.dislikes("dQw4w9WgXcQ") ?? 0
    expect(dis > 1000)
}

nonisolated(unsafe) let live: [(String, () async throws -> Void)] = [
    ("playerGivesHls", playerGivesHls), ("searchFinds", searchFinds), ("filteredSearch", filteredSearch),
    ("watchPageLoads", watchPageLoads), ("heatmapLoads", heatmapLoads), ("channelVideosTab", channelVideosTab),
    ("playlistPages", playlistPages), ("suggestionsLoad", suggestionsLoad), ("commentsRead", commentsRead),
    ("highlightedCommentFirst", highlightedCommentFirst), ("channelPageLoads", channelPageLoads), ("feedLoads", feedLoads), ("captionsLoad", captionsLoad), ("sponsorBlockLive", sponsorBlockLive),
]

func commentsRead() async throws {
    let c = try await Yt.comments("rfscVS0vtbw").first()
    expect(c.items.count >= 10 && c.next != nil)
    expect(c.items.contains { $0.byCreator })
    let withReplies = c.items.first { $0.repliesToken != nil }
    expect(withReplies != nil)
    if let t = withReplies?.repliesToken {
        let r = try await Yt.replies(t).first()
        expect(!r.items.isEmpty && r.items.allSatisfy(\.isReply))
    }
    let more = try await Yt.comments("rfscVS0vtbw").more(c.next!)
    expect(!more.items.isEmpty)
    let newest = try await Yt.comments("rfscVS0vtbw", newest: true).first()
    // a pinned comment leads both orders; what follows differs
    expect(!newest.items.isEmpty && newest.items.dropFirst().prefix(5).map(\.id) != c.items.dropFirst().prefix(5).map(\.id))
    expect(newest.items.dropFirst().prefix(3).allSatisfy { ($0.time ?? "").contains(where: { "smhd".contains($0) }) || ($0.time ?? "").contains("ago") })
}

func highlightedCommentFirst() async throws {
    let top = try await Yt.comments("rfscVS0vtbw").first()
    let pick = top.items[3].id
    let h = try await Yt.comments("rfscVS0vtbw", highlight: pick).first()
    expect(h.items.first?.id == pick)
}

func channelPageLoads() async throws {
    let c = try await Yt.channel("UCuAXFkgsw1L7xaCfnd5JJOw")
    expect(c.channel.name == "Rick Astley" && c.channel.avatar != nil && c.banner != nil)
    expect(c.handle == "@RickAstleyYT" && c.subscribers != nil)
    expect(["videos", "shorts", "streams", "playlists", "posts"].allSatisfy { k in c.tabs.contains { $0.key == k } })
    expect(c.sorts.count >= 2 && c.search != nil && c.about != nil)
    expect(c.firstPage.items.count >= 20 && c.firstPage.next != nil)
    let shorts = try await Yt.tab("UCuAXFkgsw1L7xaCfnd5JJOw", params: c.tabs.first { $0.key == "shorts" }!.params).first()
    expect(!shorts.items.isEmpty && shorts.items.compactMap(\.video).allSatisfy(\.isShort))
    let about = try await Yt.about(c.about!)
    expect(about != nil && !(about?.facts.isEmpty ?? true))
    let found = try await Yt.channelSearch("UCuAXFkgsw1L7xaCfnd5JJOw", params: c.search!, "never gonna").first()
    expect(found.items.contains { $0.video?.id == "dQw4w9WgXcQ" })
    let popular = try await Yt.sorted(c.sorts[1].token).first()
    expect(!popular.items.isEmpty)
    let posts = try await Yt.posts("UCuAXFkgsw1L7xaCfnd5JJOw", params: c.tabs.first { $0.key == "posts" }!.params).first()
    expect(!posts.items.isEmpty)
}

func feedLoads() async throws {
    let v = try await Yt.feed("UCuAXFkgsw1L7xaCfnd5JJOw")
    expect(v.count >= 10)
    let rid = try await Yt.resolveChannel("https://www.youtube.com/@RickAstleyYT")
    expect(rid == "UCuAXFkgsw1L7xaCfnd5JJOw")
}
