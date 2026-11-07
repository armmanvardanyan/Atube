import Foundation

public struct Video: Sendable, Hashable, Codable, Identifiable {
    public var id: String
    public var title: String
    public var channel: String?
    public var channelId: String?
    public var channelAvatar: String?
    public var thumb: String?
    /// Seconds; 0 when live, upcoming or unknown.
    public var duration: Int = 0
    /// YouTube's own words: "115K views", "4 months ago".
    public var views: String?
    public var published: String?
    public var isLive = false
    public var isUpcoming = false
    public var isShort = false
    /// The exact upload time when a feed gives one (RSS), else nil.
    public var uploaded: Date?

    public init(id: String, title: String, channel: String? = nil, channelId: String? = nil, channelAvatar: String? = nil,
                thumb: String? = nil, duration: Int = 0, views: String? = nil, published: String? = nil,
                isLive: Bool = false, isUpcoming: Bool = false, isShort: Bool = false, uploaded: Date? = nil) {
        self.id = id; self.title = title; self.channel = channel; self.channelId = channelId; self.channelAvatar = channelAvatar
        self.thumb = thumb; self.duration = duration; self.views = views; self.published = published
        self.isLive = isLive; self.isUpcoming = isUpcoming; self.isShort = isShort; self.uploaded = uploaded
    }

    public var url: String { "\(YT_ORIGIN)/watch?v=\(id)" }
    /// YouTube's own thumbnail when a list gave none (feeds, history).
    public var thumbOrDefault: String { thumb ?? "https://i.ytimg.com/vi/\(id)/hqdefault.jpg" }
}

public struct Channel: Sendable, Hashable, Codable, Identifiable {
    public var id: String
    public var name: String
    public var avatar: String?
    /// "1.2M subscribers" or a handle, as YouTube shows it.
    public var info: String?
    public init(id: String, name: String, avatar: String? = nil, info: String? = nil) {
        self.id = id; self.name = name; self.avatar = avatar; self.info = info
    }
    public var url: String { "\(YT_ORIGIN)/channel/\(id)" }
}

public struct Playlist: Sendable, Hashable, Codable, Identifiable {
    public var id: String
    public var title: String
    public var thumb: String?
    /// "12 videos".
    public var count: String?
    public var channel: String?
    public init(id: String, title: String, thumb: String? = nil, count: String? = nil, channel: String? = nil) {
        self.id = id; self.title = title; self.thumb = thumb; self.count = count; self.channel = channel
    }
    public var url: String { "\(YT_ORIGIN)/playlist?list=\(id)" }
}

public enum Item: Sendable, Hashable, Identifiable {
    case video(Video), channel(Channel), playlist(Playlist)
    public var id: String {
        switch self { case .video(let v): "v" + v.id; case .channel(let c): "c" + c.id; case .playlist(let p): "p" + p.id }
    }
    public var video: Video? { if case .video(let v) = self { v } else { nil } }
}

/// The blocks that become list items. Everything else is only searched through.
let RENDERERS: Set<String> = [
    "videoRenderer", "gridVideoRenderer", "compactVideoRenderer", "playlistVideoRenderer", "lockupViewModel",
    "gridPlaylistRenderer", "playlistRenderer", "channelRenderer", "gridChannelRenderer",
]

/// Ads, Shorts and filter chips are never searched, so nothing inside them can become an item.
let SKIP: Set<String> = [
    "adSlotRenderer", "promotedSparklesWebRenderer", "promotedVideoRenderer", "compactPromotedVideoRenderer", "searchPyvRenderer",
    "statementBannerRenderer", "brandVideoSingletonRenderer", "brandVideoShelfRenderer", "bannerPromoRenderer", "mealbarPromoRenderer",
    "reelShelfRenderer", "reelItemRenderer", "shortsLockupViewModel", "feedFilterChipBarRenderer", "chipCloudChipRenderer",
    "gridShelfViewModel", // the Shorts grid in search results: only shortsLockupViewModel inside
    "engagementPanels", "showEngagementPanelEndpoint", // a channel header's About panel: its "load more" isn't the list's
]

/**
 Whitelist walk over any browse response: known renderers become items (in page order), and the token of the last
 "load more" block is the next page. Ads, Shorts and promos are dropped because they are never matched. `shorts` lets
 a channel's Shorts tab through.
 */
public func walk(_ root: J, shorts: Bool = false) -> (found: [(String, J)], next: String?) {
    var found: [(String, J)] = []
    var next: String?
    func token(_ v: Any?) -> String? { find(v, "continuationCommand")?.str("token") }
    func visit(_ v: Any?) {
        if let o = v as? J {
            // sorted: JSONSerialization keeps no key order; lists live in arrays, which keep theirs
            for (k, x) in o.sorted(by: { $0.key < $1.key }) {
                let short = shorts && (k == "shortsLockupViewModel" || k == "reelItemRenderer")
                if SKIP.contains(k) && !short && !(shorts && k == "reelShelfRenderer") { continue }
                if RENDERERS.contains(k) || short, let x = x as? J { found.append((k, x)) }
                else if k == "continuationItemRenderer" || k == "continuationItemViewModel" { if let t = token(x) { next = t } }
                else { visit(x) }
            }
        } else if let a = v as? [Any] { a.forEach(visit) }
    }
    visit(root)
    return (found, next)
}

/// "3:51", "1:02:03" in seconds.
public func durationSeconds(_ s: String?) -> Int {
    guard let s, s.contains(":") else { return 0 }
    return s.split(separator: ":").reduce(0) { $0 * 60 + (Int($1.trimmingCharacters(in: .whitespaces)) ?? 0) }
}

/// The channel a byline points at: its UC id.
func bylineChannel(_ o: J) -> (name: String?, id: String?) {
    for k in ["ownerText", "longBylineText", "shortBylineText"] {
        let runs = o.obj(k).arr("runs")
        if let r = runs.first as? J {
            return (r.str("text"), find(r, "browseEndpoint")?.str("browseId"))
        }
    }
    return (nil, nil)
}

func videoOf(_ o: J) -> Video? {
    guard let id = o.str("videoId") else { return nil }
    let (name, cid) = bylineChannel(o)
    let overlayTime = o.arr("thumbnailOverlays").compactMap { ($0 as? J)?.obj("thumbnailOverlayTimeStatusRenderer") }.first
    let style = overlayTime?.str("style")
    let badges = mentions(o.arr("badges"), "BADGE_STYLE_TYPE_LIVE_NOW") || style == "LIVE"
    let avatar = image(find(o, "channelThumbnailWithLinkRenderer")?.obj("thumbnail")) ?? image(find(o, "avatarViewModel")?.obj("image"))
    return Video(
        id: id, title: text(o["title"]) ?? "", channel: name, channelId: cid, channelAvatar: avatar,
        thumb: image(o.obj("thumbnail")), duration: durationSeconds(text(o["lengthText"]) ?? text(overlayTime?["text"])),
        views: text(o["shortViewCountText"]) ?? text(o["viewCountText"]), published: text(o["publishedTimeText"]),
        isLive: badges, isUpcoming: o["upcomingEventData"] != nil || style == "UPCOMING",
        isShort: style == "SHORTS" || (find(o, "navigationEndpoint").map { mentions($0, "/shorts/") } ?? false)
    )
}

/// A lockup's metadata rows as plain parts: [["AURA - Music"], ["1.2M", "2mo ago"]].
func lockupRows(_ m: J) -> [[String]] {
    find(m, "contentMetadataViewModel")?.arr("metadataRows").compactMap { r in
        (r as? J)?.arr("metadataParts").compactMap { text(($0 as? J)?["text"]) }
    } ?? []
}

func lockupOf(_ o: J) -> Item? {
    guard let id = o.str("contentId") else { return nil }
    let meta = find(o, "lockupMetadataViewModel") ?? [:]
    let title = text(meta["title"]) ?? ""
    let rows = lockupRows(meta)
    let badges = allUnder(o.obj("contentImage"), "thumbnailBadgeViewModel")
    let badgeText = badges.compactMap { $0.str("text") }.first
    switch o.str("contentType") {
    case "LOCKUP_CONTENT_TYPE_VIDEO":
        let avatarVM = find(meta, "decoratedAvatarViewModel")
        let cid = avatarVM.flatMap { find($0, "browseEndpoint")?.str("browseId") }
            ?? find(meta, "browseEndpoint")?.str("browseId")
        // The channel's row is the one before views · date; on a channel's own page there is only the latter.
        let stats = rows.last ?? []
        let channel = rows.count > 1 ? rows.first?.first : nil
        let live = badges.contains { ($0.str("badgeStyle") ?? "").contains("LIVE") } || badgeText == "LIVE"
        let upcoming = badges.contains { ($0.str("badgeStyle") ?? "").contains("UPCOMING") } || mentions(meta, "UPCOMING")
        return .video(Video(
            id: id, title: title, channel: channel, channelId: cid,
            channelAvatar: image(find(avatarVM, "avatarViewModel")?.obj("image")),
            thumb: image(find(o.obj("contentImage"), "thumbnailViewModel")?.obj("image")),
            duration: durationSeconds(badgeText), views: stats.first, published: stats.count > 1 ? stats[1] : nil,
            isLive: live, isUpcoming: upcoming, isShort: mentions(o.obj("rendererContext"), "/shorts/")
        ))
    case "LOCKUP_CONTENT_TYPE_PLAYLIST", "LOCKUP_CONTENT_TYPE_PODCAST", "LOCKUP_CONTENT_TYPE_COURSE":
        let thumbVM = find(o.obj("contentImage"), "thumbnailViewModel")
        return .playlist(Playlist(id: id, title: title, thumb: image(thumbVM?.obj("image")), count: badgeText, channel: rows.first?.first))
    default:
        return nil
    }
}

func shortOf(_ o: J) -> Video? {
    let id = find(o, "reelWatchEndpoint")?.str("videoId") ?? o.str("videoId")
    guard let id else { return nil }
    let title = text(find(o, "overlayMetadata")?["primaryText"]) ?? text(o["headline"]) ?? ""
    return Video(id: id, title: title, thumb: image(o.obj("thumbnail")) ?? image(find(o, "thumbnailViewModel")?.obj("image")),
                 views: text(find(o, "overlayMetadata")?["secondaryText"]) ?? text(o["viewCountText"]), isShort: true)
}

/// Each found renderer as an item, once (by id), in page order. Unknown or broken blocks are skipped.
public func items(_ found: [(String, J)]) -> [Item] {
    var seen = Set<String>()
    return found.compactMap { k, o -> Item? in
        let item: Item? = switch k {
        case "lockupViewModel": lockupOf(o)
        case "gridPlaylistRenderer", "playlistRenderer":
            o.str("playlistId").map {
                .playlist(Playlist(id: $0, title: text(o["title"]) ?? "", thumb: image(o.obj("thumbnail")) ?? image(o.arr("thumbnails").first),
                                   count: text(o["videoCountText"]) ?? o.str("videoCount").map { "\($0) videos" }, channel: bylineChannel(o).name))
            }
        case "channelRenderer", "gridChannelRenderer":
            o.str("channelId").map {
                .channel(Channel(id: $0, name: text(o["title"]) ?? "", avatar: image(o.obj("thumbnail")),
                                 info: text(o["videoCountText"]) ?? text(o["subscriberCountText"])))
            }
        case "shortsLockupViewModel", "reelItemRenderer": shortOf(o).map { .video($0) }
        default: videoOf(o).map { .video($0) }
        }
        guard let item, seen.insert(item.id).inserted else { return nil }
        return item
    }
}

/// A browse/search/next page as items and its next token.
public func page(_ root: J, shorts: Bool = false) -> Chunk<Item> {
    let (found, next) = walk(root, shorts: shorts)
    return Chunk(items(found), next)
}

/// A public list page by page: the first request, then each "load more" token.
public func publicPages(_ endpoint: String, shorts: Bool = false, _ first: J) -> Pages<Item> {
    nonisolated(unsafe) let body = first
    return Pages(
        first: { page(try await InnerTube.shared.publicJson(endpoint, body), shorts: shorts) },
        more: { page(try await InnerTube.shared.publicJson(endpoint, ["continuation": $0]), shorts: shorts) }
    )
}

/// The video id in any YouTube link (watch, youtu.be, shorts, live, embed), or a bare 11-character id.
public func videoId(_ url: String) -> String? {
    let s = url.trimmingCharacters(in: .whitespaces)
    if s.range(of: #"^[A-Za-z0-9_-]{11}$"#, options: .regularExpression) != nil { return s }
    let patterns = [#"[?&]v=([A-Za-z0-9_-]{11})"#, #"youtu\.be/([A-Za-z0-9_-]{11})"#, #"/(?:shorts|live|embed|v)/([A-Za-z0-9_-]{11})"#]
    for p in patterns {
        if let r = s.range(of: p, options: .regularExpression) {
            let m = String(s[r])
            return String(m.suffix(11))
        }
    }
    return nil
}

/// A channel's UC id in a /channel/ link (handles need a lookup: `resolveChannel`).
public func channelId(_ url: String) -> String? {
    guard let r = url.range(of: #"(?:/channel/|^)(UC[A-Za-z0-9_-]{22})"#, options: .regularExpression) else { return nil }
    return String(url[r].suffix(24))
}

/// The start time in a link (t=90, t=90s, t=1m30s, start=90), in seconds.
public func startSeconds(_ url: String) -> Int? {
    guard let r = url.range(of: #"[?&#](?:t|start)=([0-9hms]+)"#, options: .regularExpression) else { return nil }
    let v = String(url[r]).split(separator: "=").last.map(String.init) ?? ""
    if let n = Int(v) { return n }
    var total = 0, num = 0, any = false
    for c in v {
        if let d = c.wholeNumberValue { num = num * 10 + d; continue }
        switch c { case "h": total += num * 3600; case "m": total += num * 60; case "s": total += num; default: return nil }
        num = 0; any = true
    }
    return any ? total : nil
}

/// A link that starts at `sec` (Share at the current time).
public func withTime(_ url: String, _ sec: Int) -> String { url + (url.contains("?") ? "&" : "?") + "t=\(sec)s" }

/// A channel's uploads as a playlist (UC... → UU...), for Play all and Shuffle.
public func uploadsId(_ channelId: String) -> String? { channelId.hasPrefix("UC") ? "UU" + channelId.dropFirst(2) : nil }

/// YouTube's /redirect?q=<link> wrapper, taken off.
public func unwrapRedirect(_ url: String) -> String {
    guard let c = URLComponents(string: url), c.path == "/redirect", let q = c.queryItems?.first(where: { $0.name == "q" })?.value else { return url }
    return q
}
