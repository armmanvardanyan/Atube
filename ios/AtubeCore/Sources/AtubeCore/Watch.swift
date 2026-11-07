import Foundation

public struct Chapter: Sendable, Hashable, Codable {
    public var title: String
    public var startMs: Int
    public var thumb: String?
    public init(title: String, startMs: Int, thumb: String? = nil) { self.title = title; self.startMs = startMs; self.thumb = thumb }
}

public struct Heat: Sendable, Hashable { public var startMs: Int, durMs: Int; public var value: Double }
public struct Heatmap: Sendable, Hashable { public var markers: [Heat]; public var peaks: [Int] }

/// A piece of a description: plain text, a link, a time in this video, or a channel/hashtag.
public enum Run: Sendable, Hashable {
    case text(String)
    case link(String, url: String)
    case time(String, seconds: Int)
}

/// The watch page (public `next`): what the player screen shows beside the video.
public struct WatchPage: Sendable {
    public var title: String
    public var views: String?
    public var shortViews: String?
    public var date: String?
    public var likes: String?
    public var channel: Channel?
    public var description: [Run]
    public var related: [Item]
    public var relatedNext: String?
    public var chapters: [Chapter]
    public var heat: Heatmap?
    public var commentsToken: String?
    public var commentCount: String?
    /// The live chat's first token, and whether it's a replay.
    public var chat: (token: String, replay: Bool)?
}

public func parseWatch(_ r: J) -> WatchPage {
    let primary = find(r, "videoPrimaryInfoRenderer") ?? [:]
    let secondary = find(r, "videoSecondaryInfoRenderer") ?? [:]
    let owner = find(secondary, "videoOwnerRenderer")
    let channel = owner.flatMap { o -> Channel? in
        guard let id = find(o, "browseEndpoint")?.str("browseId") else { return nil }
        return Channel(id: id, name: text(o["title"]) ?? "", avatar: image(o.obj("thumbnail")), info: text(o["subscriberCountText"]))
    }
    let likeVM = find(primary, "likeButtonViewModel")
    let likes = likeVM.flatMap { find($0, "buttonViewModel")?.str("title") }
    let secondaryResults = find(r, "secondaryResults") ?? [:]
    let rel = page(secondaryResults)
    let markers = find(r, "multiMarkersPlayerBarRenderer")?.arr("markersMap") ?? []
    var chapters = markers.flatMap { m -> [Chapter] in
        ((m as? J)?.obj("value").arr("chapters") ?? []).compactMap { c in
            guard let c = (c as? J)?.obj("chapterRenderer"), let start = c.int("timeRangeStartMillis") else { return nil }
            return Chapter(title: text(c["title"]) ?? "", startMs: start, thumb: image(c.obj("thumbnail")))
        }
    }.sorted { $0.startMs < $1.startMs }
    let desc = secondary.obj("attributedDescription")
    let runs = descriptionRuns(desc)
    if chapters.isEmpty { chapters = chaptersFromDescription(desc.str("content") ?? "") }
    let liveChat = find(r, "liveChatRenderer")
    let chatToken = liveChat.flatMap { lc in lc.arr("continuations").lazy.compactMap { find($0, "reloadContinuationData")?.str("continuation") }.first }
    return WatchPage(
        title: text(primary["title"]) ?? "", views: text(find(primary, "videoViewCountRenderer")?["viewCount"]),
        shortViews: text(find(primary, "videoViewCountRenderer")?["shortViewCount"]), date: text(primary["dateText"]),
        likes: likes, channel: channel, description: runs, related: rel.items, relatedNext: rel.next, chapters: chapters,
        heat: parseHeatmap(r), commentsToken: commentsToken(r),
        commentCount: text(find(findWhere(r) { $0.str("targetId") == "engagement-panel-comments-section" }, "contextualInfo")),
        chat: chatToken.map { ($0, liveChat?.bool("isReplay") ?? false) }
    )
}

/// The description's text with its links (`commandRuns`: links, times, channels, hashtags).
public func descriptionRuns(_ d: J) -> [Run] {
    let content = d.str("content") ?? ""
    let u = Array(content.utf16)
    var out: [Run] = []
    var at = 0
    func slice(_ a: Int, _ b: Int) -> String { String(decoding: u[max(0, min(a, u.count))..<max(0, min(b, u.count))], as: UTF16.self) }
    let cmds = d.arr("commandRuns").compactMap { $0 as? J }.sorted { ($0.int("startIndex") ?? 0) < ($1.int("startIndex") ?? 0) }
    for c in cmds {
        let s = c.int("startIndex") ?? 0, n = c.int("length") ?? 0
        guard s >= at else { continue }
        if s > at { out.append(.text(slice(at, s))) }
        let label = slice(s, s + n)
        let cmd = find(c, "innertubeCommand") ?? [:]
        if let w = cmd["watchEndpoint"] as? J, let t = w.int("startTimeSeconds"), label.contains(":") {
            out.append(.time(label, seconds: t))
        } else if let url = find(cmd, "urlEndpoint")?.str("url") {
            out.append(.link(label, url: unwrapRedirect(url)))
        } else if let path = find(cmd, "webCommandMetadata")?.str("url") {
            out.append(.link(label, url: path.hasPrefix("/") ? YT_ORIGIN + path : path))
        } else {
            out.append(.text(label))
        }
        at = s + n
    }
    if at < u.count { out.append(.text(slice(at, u.count))) }
    return out
}

/// Chapters a description lists itself ("0:00 Intro" lines, starting at 0:00, 3 or more), like YouTube's rule.
public func chaptersFromDescription(_ s: String) -> [Chapter] {
    var out: [Chapter] = []
    for line in s.split(separator: "\n") {
        let l = line.trimmingCharacters(in: .whitespaces)
        guard let r = l.range(of: #"^\(?(\d{1,2}:)?\d{1,2}:\d{2}\)?"#, options: .regularExpression) else { continue }
        let stamp = l[r].trimmingCharacters(in: CharacterSet(charactersIn: "()"))
        var title = String(l[r.upperBound...]).trimmingCharacters(in: .whitespaces)
        while let f = title.first, "-–—:|·".contains(f) { title = String(title.dropFirst()).trimmingCharacters(in: .whitespaces) }
        out.append(Chapter(title: title, startMs: durationSeconds(stamp) * 1000))
    }
    guard out.count >= 3, out.first?.startMs == 0, zip(out, out.dropFirst()).allSatisfy({ $0.startMs < $1.startMs }) else { return [] }
    return out
}

public func parseHeatmap(_ root: J) -> Heatmap? {
    func num(_ o: J, _ k: String) -> Double? { (o[k] as? NSNumber)?.doubleValue ?? (o[k] as? String).flatMap(Double.init) }
    for m in root.obj("frameworkUpdates").obj("entityBatchUpdate").arr("mutations") {
        let list = (m as? J)?.obj("payload").obj("macroMarkersListEntity").obj("markersList") ?? [:]
        guard list.str("markerType") == "MARKER_TYPE_HEATMAP" else { continue }
        let markers = list.arr("markers").compactMap { o -> Heat? in
            guard let o = o as? J, let s = num(o, "startMillis"), let d = num(o, "durationMillis"), let v = num(o, "intensityScoreNormalized") else { return nil }
            return Heat(startMs: Int(s), durMs: Int(d), value: v)
        }
        if markers.isEmpty { continue }
        let peaks = list.obj("markersDecoration").arr("timedMarkerDecorations").compactMap { ($0 as? J).flatMap { num($0, "decorationTimeMillis") }.map(Int.init) }
        return Heatmap(markers: markers, peaks: peaks)
    }
    return nil
}

/// Where "Most replayed" jumps: the marked moment watched most, past the first 5 % (people restarting mark the start).
public func mostReplayed(_ h: Heatmap) -> Int? {
    guard let end = h.markers.map({ $0.startMs + $0.durMs }).max() else { return nil }
    func at(_ ms: Int) -> Double { h.markers.first { ms >= $0.startMs && ms < $0.startMs + $0.durMs }?.value ?? 0 }
    return h.peaks.filter { $0 > end / 20 }.max { at($0) < at($1) }
}

/// The comments' first page in a watch page: the section YouTube calls "comment-item-section".
public func commentsToken(_ next: J) -> String? {
    findWhere(next) { $0.str("sectionIdentifier") == "comment-item-section" }.flatMap { find($0, "continuationCommand")?.str("token") }
}

public func chapterAt(_ chs: [Chapter], _ ms: Int) -> Chapter? { chs.last { $0.startMs <= ms } }

/// Where the chapter playing at `ms` ends: the next one's start, else the end of the video.
public func chapterEnd(_ chs: [Chapter], _ ms: Int, _ durationMs: Int) -> Int { chs.first { $0.startMs > ms }?.startMs ?? durationMs }

/// A two-finger double-tap's chapter jump: forward, the next chapter's start; back, this chapter's start when 3 s or
/// more into it, else the one before.
public func chapterTarget(_ chs: [Chapter], _ ms: Int, forward: Bool) -> Chapter? {
    if forward { return chs.first { $0.startMs > ms } }
    guard let i = chs.lastIndex(where: { $0.startMs <= ms }) else { return nil }
    return ms - chs[i].startMs >= 3000 ? chs[i] : (i > 0 ? chs[i - 1] : nil)
}

public extension Yt {
    static func watch(_ id: String, params: String? = nil) async throws -> WatchPage {
        var body: J = ["videoId": id]
        if let params { body["params"] = params }
        return parseWatch(try await InnerTube.shared.publicJson("next", body))
    }

    /// More related videos (the up-next list's "load more").
    static func relatedMore(_ token: String) async throws -> Chunk<Item> {
        page(try await InnerTube.shared.publicJson("next", ["continuation": token]))
    }
}
