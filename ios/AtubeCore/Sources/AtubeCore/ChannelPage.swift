import Foundation

/// A channel page: header, its tabs (Videos, Shorts, Live, Playlists, Posts... by the last part of their link →
/// `params`), the sort chips (Latest, Popular, Oldest with their tokens), in-channel search's params and About's token.
public struct ChannelPage: Sendable {
    public var channel: Channel
    public var handle: String?
    public var banner: String?
    public var subscribers: String?
    public var videos: String?
    public var description: String?
    public var tabs: [(key: String, title: String, params: String)]
    public var sorts: [(title: String, token: String)]
    public var search: String?
    public var about: String?
    /// The first page of the tab this page was opened on.
    public var firstPage: Chunk<Item>
}

public func parseChannelPage(_ id: String, _ r: J, shorts: Bool = false) -> ChannelPage {
    let h = find(r.obj("header"), "pageHeaderViewModel") ?? [:]
    let rows = lockupRows(h.obj("metadata"))
    let meta = r.obj("metadata").obj("channelMetadataRenderer")
    let flat = rows.flatMap { $0 }
    let tabs: [(String, String, String)] = r.obj("contents").obj("twoColumnBrowseResultsRenderer").arr("tabs").compactMap { t in
        guard let tr = (t as? J)?.obj("tabRenderer"), !tr.isEmpty else { return nil }
        let e = tr.obj("endpoint")
        guard let url = e.obj("commandMetadata").obj("webCommandMetadata").str("url"), let params = e.obj("browseEndpoint").str("params") else { return nil }
        return (String(url.split(separator: "/").last ?? ""), tr.str("title") ?? "", params.removingPercentEncoding ?? params)
    }
    let sorts: [(String, String)] = (find(r, "chipBarViewModel")?.arr("chips") ?? []).compactMap { c in
        guard let v = (c as? J)?.obj("chipViewModel"), let t = find(v, "continuationCommand")?.str("token") else { return nil }
        return (v.str("text") ?? "", t)
    }
    let search = find(r, "expandableTabRenderer").flatMap { find($0, "browseEndpoint")?.str("params") }
    let about = find(r.obj("header"), "descriptionPreviewViewModel").flatMap { find($0, "continuationCommand")?.str("token") }
    let name = text(find(h, "dynamicTextViewModel")?["text"]) ?? meta.str("title") ?? ""
    // the selected tab's contents only (the header's panels have tokens of their own)
    let selected = r.obj("contents").obj("twoColumnBrowseResultsRenderer").arr("tabs").first { (($0 as? J)?.obj("tabRenderer").bool("selected")) ?? false }
    return ChannelPage(
        channel: Channel(id: id, name: name, avatar: image(find(h.obj("image"), "avatarViewModel")?.obj("image")) ?? image(meta.obj("avatar")),
                         info: flat.first { $0.contains("subscriber") }),
        handle: flat.first { $0.hasPrefix("@") }, banner: image(find(h.obj("banner"), "imageBannerViewModel")?.obj("image")),
        subscribers: flat.first { $0.contains("subscriber") }, videos: flat.first { $0.contains("video") },
        description: text(find(h, "descriptionPreviewViewModel")?["description"]) ?? meta.str("description"),
        tabs: tabs, sorts: sorts, search: search.map { $0.removingPercentEncoding ?? $0 }, about: about,
        firstPage: page(selected as? J ?? [:], shorts: shorts)
    )
}

/// A channel's About page: description, links, and the facts YouTube lists.
public struct About: Sendable, Hashable {
    public var description: String
    public var links: [[String]] // [title, url]
    public var facts: [String]
}

public func parseAbout(_ root: J) -> About? {
    guard let m = find(root, "aboutChannelViewModel") else { return nil }
    func s(_ k: String) -> String? { (m[k] as? String) ?? text(m[k]) }
    let links: [[String]] = m.arr("links").compactMap { l in
        guard let v = (l as? J)?.obj("channelExternalLinkViewModel"), let shown = text(v["link"]) else { return nil }
        return [text(v["title"]) ?? shown, find(v, "urlEndpoint")?.str("url").map(unwrapRedirect) ?? "https://" + shown]
    }
    let facts = ["subscriberCountText", "videoCountText", "viewCountText", "joinedDateText", "country", "displayCanonicalChannelUrl"].compactMap(s)
    return About(description: s("description") ?? "", links: links, facts: facts)
}

/// A channel's post: its text, when, likes, and what's attached.
public struct Post: Sendable, Hashable, Identifiable {
    public var id: String
    public var text: String
    public var time: String?
    public var likes: String?
    public var image: String?
    public var video: Video?
    public var poll: [String]
    public var votes: String?
}

public func parsePosts(_ root: J) -> Chunk<Post> {
    var posts: [Post] = []
    var next: String?
    func visit(_ v: Any?) {
        if let o = v as? J {
            for (k, x) in o {
                if k == "header" || k == "engagementPanels" { continue }
                if k == "backstagePostThreadRenderer", let x = x as? J { if let p = postOf(x.obj("post")) { posts.append(p) } }
                else if k == "continuationItemRenderer" { if let t = find(x, "continuationCommand")?.str("token") { next = t } }
                else { visit(x) }
            }
        } else if let a = v as? [Any] { a.forEach(visit) }
    }
    visit(root)
    return Chunk(posts, next)
}

func postOf(_ post: J) -> Post? {
    let b = post.obj("backstagePostRenderer")
    guard !b.isEmpty else { return nil }
    let att = b.obj("backstageAttachment")
    let img = att["backstageImageRenderer"] as? J ?? (att.obj("postMultiImageRenderer").arr("images").first as? J)?.obj("backstageImageRenderer")
    let poll = att.obj("pollRenderer")
    return Post(id: b.str("postId") ?? "", text: text(b["contentText"]) ?? "", time: text(b["publishedTimeText"]), likes: text(b["voteCount"]),
                image: image(img?.obj("image")), video: (att["videoRenderer"] as? J).flatMap(videoOf),
                poll: poll.arr("choices").compactMap { text(($0 as? J)?["text"]) }, votes: text(poll["totalVotes"]))
}

/// A channel's newest uploads from its RSS feed (exact dates), as videos.
public func parseFeed(_ data: Data) -> [Video] {
    final class P: NSObject, XMLParserDelegate {
        var out: [Video] = []
        var cur: [String: String] = [:]
        var thumb: String?
        var buf = ""
        var inEntry = false
        func parser(_ p: XMLParser, didStartElement e: String, namespaceURI: String?, qualifiedName q: String?, attributes a: [String: String] = [:]) {
            if e == "entry" { inEntry = true; cur = [:]; thumb = nil }
            if e == "media:thumbnail" { thumb = a["url"] }
            if e == "media:statistics" { cur["views"] = a["views"] }
            buf = ""
        }
        func parser(_ p: XMLParser, foundCharacters s: String) { buf += s }
        func parser(_ p: XMLParser, didEndElement e: String, namespaceURI: String?, qualifiedName q: String?) {
            if inEntry { cur[e] = (cur[e] ?? "") + buf.trimmingCharacters(in: .whitespacesAndNewlines) }
            if e == "entry" {
                inEntry = false
                if let id = cur["yt:videoId"] {
                    let date = cur["published"].flatMap { ISO8601DateFormatter().date(from: $0) }
                    out.append(Video(id: id, title: cur["title"] ?? "", channel: cur["name"], channelId: cur["yt:channelId"], thumb: thumb,
                                     views: cur["views"].map { "\($0) views" }, isShort: (cur["link"] ?? "").contains("/shorts/"), uploaded: date))
                }
            }
            buf = ""
        }
    }
    let p = P()
    let x = XMLParser(data: data)
    x.delegate = p
    x.parse()
    return p.out
}

public extension Yt {
    static let videosParams = "EgZ2aWRlb3PyBgQKAjoA"

    /// A channel page opened on a tab (Videos by default).
    static func channel(_ id: String, params: String = videosParams) async throws -> ChannelPage {
        let shorts = params.hasPrefix("EgZzaG9ydH") // "\x12\x06short..."
        return parseChannelPage(id, try await InnerTube.shared.publicJson("browse", ["browseId": id, "params": params]), shorts: shorts)
    }

    /// A tab's items page by page.
    static func tab(_ id: String, params: String) -> Pages<Item> {
        let shorts = params.hasPrefix("EgZzaG9ydH") // "\x12\x06short..."
        return Pages(first: { try await channel(id, params: params).firstPage },
                     more: { page(try await InnerTube.shared.publicJson("browse", ["continuation": $0]), shorts: shorts) })
    }

    /// A sort chip's videos (Popular, Oldest...).
    static func sorted(_ token: String) -> Pages<Item> {
        Pages(first: { page(try await InnerTube.shared.publicJson("browse", ["continuation": token])) },
              more: { page(try await InnerTube.shared.publicJson("browse", ["continuation": $0])) })
    }

    /// A search inside one channel.
    static func channelSearch(_ id: String, params: String, _ q: String) -> Pages<Item> {
        publicPages("browse", ["browseId": id, "params": params, "query": q])
    }

    static func about(_ token: String) async throws -> About? { parseAbout(try await InnerTube.shared.publicJson("browse", ["continuation": token])) }

    static func posts(_ id: String, params: String) -> Pages<Post> {
        Pages(first: { parsePosts(try await InnerTube.shared.publicJson("browse", ["browseId": id, "params": params])) },
              more: { parsePosts(try await InnerTube.shared.publicJson("browse", ["continuation": $0])) })
    }

    /// A public playlist page by page.
    static func playlist(_ id: String) -> Pages<Item> { publicPages("browse", ["browseId": id.hasPrefix("VL") ? id : "VL" + id]) }

    /// A channel's newest videos: its RSS feed (exact dates), or its Videos tab when the feed fails (YouTube's feeds
    /// have outages of hours or days; every feed answered 404 on 2026-10-14).
    static func feed(_ channelId: String) async throws -> [Video] {
        if let data = try? await InnerTube.shared.get(URL(string: "\(YT_ORIGIN)/feeds/videos.xml?channel_id=\(channelId)")!) {
            let v = parseFeed(data)
            if !v.isEmpty { return v }
        }
        return try await channel(channelId).firstPage.items.compactMap(\.video).map {
            var v = $0; v.channelId = v.channelId ?? channelId; return v
        }
    }

    /// Any youtube.com link (handles, /c/, /user/) → its channel's UC id, through YouTube's own resolver.
    static func resolveChannel(_ url: String) async throws -> String? {
        if let id = channelId(url) { return id }
        let r = try await InnerTube.shared.publicJson("navigation/resolve_url", ["url": url.hasPrefix("http") ? url : "\(YT_ORIGIN)/\(url)"])
        return find(r, "browseEndpoint")?.str("browseId")
    }
}
