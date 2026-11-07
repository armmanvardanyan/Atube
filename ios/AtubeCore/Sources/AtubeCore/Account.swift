import CryptoKit
import Foundation

/// A Cookie header ("a=1; b=2") as a map.
public func parseCookies(_ header: String?) -> [String: String] {
    var out: [String: String] = [:]
    for c in (header ?? "").split(separator: ";") {
        guard let i = c.firstIndex(of: "="), i != c.startIndex else { continue }
        out[c[..<i].trimmingCharacters(in: .whitespaces)] = c[c.index(after: i)...].trimmingCharacters(in: .whitespaces)
    }
    return out
}

/// A Google session sent from a paired device (its youtube.com cookie header) as name/value pairs, or nil unless it
/// is one: SAPISID present, at most 16 KB, no control characters.
public func handoffCookies(_ header: String) -> [String: String]? {
    if header.count > 16_384 || header.unicodeScalars.contains(where: { $0.value < 0x20 }) { return nil }
    let c = parseCookies(header)
    return c["SAPISID"] == nil ? nil : c
}

public func sha1Hex(_ s: String) -> String { Insecure.SHA1.hash(data: Data(s.utf8)).map { String(format: "%02x", $0) }.joined() }

/// What youtube.com itself sends: one hash per API cookie present. Nil when there is no session.
public func authHeader(_ cookies: [String: String], origin: String, ts: Int) -> String? {
    let parts = [("SAPISID", "SAPISIDHASH"), ("__Secure-1PAPISID", "SAPISID1PHASH"), ("__Secure-3PAPISID", "SAPISID3PHASH")]
        .compactMap { c, scheme in cookies[c].map { "\(scheme) \(ts)_\(sha1Hex("\(ts) \($0) \(origin)"))" } }
    return parts.isEmpty ? nil : parts.joined(separator: " ")
}

/// The headers for one call as the account, from the youtube.com cookie header; nil without a session.
public func accountHeaders(cookieHeader: String, now: Int = Int(Date().timeIntervalSince1970)) -> [String: String]? {
    guard let auth = authHeader(parseCookies(cookieHeader), origin: YT_ORIGIN, ts: now) else { return nil }
    return ["Cookie": cookieHeader, "Authorization": auth, "X-Origin": YT_ORIGIN, "X-Goog-AuthUser": "0"]
}

struct Proto {
    var b: [UInt8] = []
    mutating func varint(_ v: Int) { var x = UInt(v); while x >= 0x80 { b.append(UInt8(x & 0x7F | 0x80)); x >>= 7 }; b.append(UInt8(x)) }
    mutating func str(_ field: Int, _ s: String) { let d = Array(s.utf8); varint(field << 3 | 2); varint(d.count); b += d }
}

/// What comment/create_comment(_reply) takes: a protobuf of the video (field 2), the comment answered (4), {1: 0} (5)
/// and 7 (10), base64 then URL-encoded, as YouTube.js builds it.
public func commentParams(_ videoId: String, parent: String? = nil) -> String {
    var p = Proto()
    p.str(2, videoId)
    if let parent { p.str(4, parent) }
    p.varint(5 << 3 | 2); p.varint(2); p.varint(1 << 3); p.varint(0)
    p.varint(10 << 3); p.varint(7)
    return Data(p.b).base64EncodedString().addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-_.*"))) ?? ""
}

/// `next`'s params that put one comment first: the comment's id (field 15) and {24: 0} (36), byte for byte YouTube's.
public func highlightParams(_ commentId: String) -> String {
    let b = Array(commentId.utf8)
    return Data([0x7a, UInt8(b.count)] + b + [0xa2, 0x02, 0x03, 0xc0, 0x01, 0x00]).base64EncodedString()
}

/// What the account may do with one comment, from YouTube's own pages read signed in.
public struct CommentTokens: Sendable, Hashable {
    public var reply: String?
    /// (endpoint, params field, params)
    public var edit: [String]?
    public var delete: String?
    public var like: String?
    public var unlike: String?
    public var liked = false
}

/// A comments page (or create_comment's answer), read signed in: each comment's id → what the account may do with it.
public func parseCommentTokens(_ root: J) -> [String: CommentTokens] {
    var entities: [String: Any] = [:]
    for m in root.obj("frameworkUpdates").obj("entityBatchUpdate").arr("mutations") {
        guard let m = m as? J, let key = m.str("entityKey") else { continue }
        entities[key] = m.obj("payload").values.first
    }
    func read(_ parts: [Any?], _ toolbar: Any?, _ state: Any?) -> CommentTokens {
        let edit = parts.lazy.compactMap { p -> [String]? in
            if let s = findString(p, "updateCommentParams") { return ["comment/update_comment", "updateCommentParams", s] }
            if let s = findString(p, "updateReplyParams") { return ["comment/update_comment_reply", "updateReplyParams", s] }
            return nil
        }.first
        let delete = parts.lazy.compactMap { p in
            deepest(p) { mentions($0, "performCommentActionEndpoint") && mentions($0, "DELETE") }
                .flatMap { findString(find($0, "performCommentActionEndpoint"), "action") }
        }.first
        let t = toolbar as? J
        return CommentTokens(
            reply: parts.lazy.compactMap { findString($0, "createReplyParams") }.first, edit: edit, delete: delete,
            like: findString(t?.obj("likeCommand"), "action"), unlike: findString(t?.obj("unlikeCommand"), "action"),
            liked: findString(state, "likeState") == "TOOLBAR_LIKE_STATE_LIKED"
        )
    }
    var out: [String: CommentTokens] = [:]
    for vm in allUnder(root, "commentViewModel") {
        guard let id = vm.str("commentId") else { continue }
        let toolbar = vm.str("toolbarSurfaceKey").flatMap { entities[$0] }
        let parts: [Any?] = [vm, vm.str("commentKey").flatMap { entities[$0] }, vm.str("commentSurfaceKey").flatMap { entities[$0] }, toolbar]
        out[id] = read(parts, toolbar, vm.str("toolbarStateKey").flatMap { entities[$0] })
    }
    for c in allUnder(root, "commentRenderer") { if let id = c.str("commentId"), out[id] == nil { out[id] = read([c], nil, nil) } }
    return out
}

/// A row of Notifications: what it says, when, the channel's picture, the video's, where it leads, and its section.
public struct Note: Sendable, Hashable, Identifiable, Codable {
    public var id: String
    public var text: String
    public var time: String?
    public var avatar: String?
    public var thumb: String?
    public var url: String?
    public var section: String?
}

/// YouTube's notification inbox: the notifications in order, each with its section's title, and the next page's request.
public func parseNotes(_ root: J) -> (notes: [Note], next: J?) {
    var out: [Note] = []
    var next: J?
    func note(_ o: J, _ section: String?) -> Note? {
        guard let id = o.str("notificationId"), let msg = text(o["shortMessage"]) else { return nil }
        let nav = o.obj("navigationEndpoint")
        let path = nav.obj("commandMetadata").obj("webCommandMetadata").str("url") ?? nav.obj("watchEndpoint").str("videoId").map { "/watch?v=\($0)" }
        return Note(id: id, text: msg, time: text(o["sentTimeText"]), avatar: image(o.obj("thumbnail")), thumb: image(o.obj("videoThumbnail")),
                    url: path.map { $0.hasPrefix("/") ? YT_ORIGIN + $0 : $0 }, section: section)
    }
    func visit(_ v: Any?, _ section: String?) {
        if let o = v as? J {
            for (k, x) in o {
                if k == "multiPageMenuNotificationSectionRenderer", let x = x as? J { visit(x["items"], text(x["notificationSectionTitle"])) }
                else if k == "notificationRenderer", let x = x as? J { if let n = note(x, section) { out.append(n) } }
                else if k == "continuationItemRenderer" { if let e = find(x, "getNotificationMenuEndpoint") { next = e } }
                else { visit(x, section) }
            }
        } else if let a = v as? [Any] { a.forEach { visit($0, section) } }
    }
    visit(root, nil)
    return (out, next)
}

/// A feed item's "Not interested" and "Don't recommend channel" tokens from its menu on the account's pages (public
/// pages carry none), found by icon name since the text is in the account's language. Same rule as Android's.
public func feedbackTokens(_ o: J) -> (notInterested: String?, channel: String?) {
    func near(_ icon: String) -> String? {
        deepest(o) { b in b["feedbackEndpoint"] != nil || mentions(b, "feedbackEndpoint") ? hasWord(b, icon) : false }
            .flatMap { findString($0, "feedbackToken") }
    }
    return (near("NOT_INTERESTED"), near("REMOVE"))
}

/// Whether some string in `v` is exactly `w` (an icon name, not REMOVE_FROM_HISTORY).
func hasWord(_ v: Any?, _ w: String) -> Bool {
    if let s = v as? String { return s == w }
    if let o = v as? J { return o.values.contains { hasWord($0, w) } }
    if let a = v as? [Any] { return a.contains { hasWord($0, w) } }
    return false
}

/// The tokens seen on the account's pages: video id → (Not interested, Don't recommend channel).
public enum Feedback {
    nonisolated(unsafe) public static var tokens: [String: (String?, String?)] = [:]
    static let lock = NSLock()
    static func keep(_ found: [(String, J)]) {
        lock.lock(); defer { lock.unlock() }
        for (_, o) in found {
            guard let id = o.str("videoId") ?? o.str("contentId") else { continue }
            let t = feedbackTokens(o)
            if t.0 != nil || t.1 != nil { tokens[id] = t }
        }
    }
    public static func of(_ id: String) -> (String?, String?)? { lock.lock(); defer { lock.unlock() }; return tokens[id] }
}

/// The signed-in account's calls (the app's Session holds the cookies and the profile).
public enum Account {
    static var yt: InnerTube { .shared }

    /// A comment action's answer: done, or YouTube's reason.
    static func done(_ r: J) throws {
        if r.obj("actionResult").str("status") != "STATUS_SUCCEEDED" && r.arr("actions").isEmpty {
            throw YtError.refused(text(find(r, "feedbackText") ?? find(r, "errorMessage")) ?? "YouTube didn't take it")
        }
    }

    /// Posts a comment, or (with `parent`) a reply; the new comment's id and tokens when YouTube says.
    public static func comment(_ videoId: String, _ text: String, parent: String? = nil, replyParams: String? = nil) async throws -> (String, CommentTokens)? {
        let r = parent == nil
            ? try await yt.post("comment/create_comment", ["commentText": text, "createCommentParams": commentParams(videoId)])
            : try await yt.post("comment/create_comment_reply", ["commentText": text, "createReplyParams": replyParams ?? commentParams(videoId, parent: parent)])
        try done(r)
        return parseCommentTokens(r).first.map { ($0.key, $0.value) }
    }

    public static func editComment(_ t: CommentTokens, _ text: String) async throws {
        guard let e = t.edit, e.count == 3 else { throw YtError.refused("YouTube didn't offer editing this comment here") }
        try done(try await yt.post(e[0], ["commentText": text, e[1]: e[2]]))
    }

    /// Delete, like and unlike: one of a comment's actions.
    public static func commentAction(_ action: String) async throws {
        try done(try await yt.post("comment/perform_comment_action", ["actions": [action]]))
    }

    /// The account's rating of a video: "LIKE", "DISLIKE" or "INDIFFERENT".
    public static func rating(_ videoId: String) async throws -> String {
        findString(try await yt.post("next", ["videoId": videoId]), "likeStatus") ?? "INDIFFERENT"
    }

    public static func rate(_ videoId: String, _ status: String) async throws {
        let ep = switch status { case "LIKE": "like/like"; case "DISLIKE": "like/dislike"; default: "like/removelike" }
        _ = try await yt.post(ep, ["target": ["videoId": videoId]])
    }

    /// The account's playlists (Watch later first): id, name, and whether this video is in it.
    public static func playlistsFor(_ videoId: String) async throws -> [(id: String, name: String, has: Bool)] {
        allUnder(try await yt.post("playlist/get_add_to_playlist", ["videoIds": [videoId]]), "playlistAddToOptionRenderer").compactMap { o in
            guard let id = o.str("playlistId") else { return nil }
            return (id, text(o["title"]) ?? id, o.str("containsSelectedVideos") == "ALL")
        }
    }

    /// Adds a video to one of the account's playlists ("WL" = Watch later), or takes it out.
    public static func editPlaylist(_ playlistId: String, _ videoId: String, add: Bool) async throws {
        let action: J = add ? ["action": "ACTION_ADD_VIDEO", "addedVideoId": videoId] : ["action": "ACTION_REMOVE_VIDEO_BY_VIDEO_ID", "removedVideoId": videoId]
        let r = try await yt.post("browse/edit_playlist", ["playlistId": playlistId, "actions": [action]])
        if r.str("status") != "STATUS_SUCCEEDED" { throw YtError.refused("YouTube didn't take it") }
    }

    /// Any browse page of the account, page by page; its Not interested tokens are kept.
    public static func pages(_ browseId: String) -> Pages<Item> {
        @Sendable func read(_ r: J) -> Chunk<Item> { let w = walk(r); Feedback.keep(w.found); return Chunk(items(w.found), w.next) }
        return Pages(first: { read(try await yt.post("browse", ["browseId": browseId])) },
                     more: { read(try await yt.post("browse", ["continuation": $0])) })
    }

    /// Tells YouTube "Not interested" (or "Don't recommend channel").
    public static func feedback(_ token: String) async throws {
        _ = try await yt.post("feedback", ["feedbackTokens": [token], "isFeedbackTokenUnencrypted": false, "shouldMerge": false])
    }

    public static func home() -> Pages<Item> { pages("FEwhat_to_watch") }
    public static func subscriptionsFeed() -> Pages<Item> { pages("FEsubscriptions") }
    public static func history() -> Pages<Item> { pages("FEhistory") }
    public static func watchLater() -> Pages<Item> { pages("VLWL") }
    public static func liked() -> Pages<Item> { pages("VLLL") }
    public static func playlist(_ id: String) -> Pages<Item> { pages("VL" + id) }

    /// The account's notifications; the next page's request rides in the token as JSON.
    public static func notifications() -> Pages<Note> {
        @Sendable func chunk(_ r: J) throws -> Chunk<Note> {
            let (n, next) = parseNotes(r)
            return Chunk(n, try next.map { String(decoding: try JSONSerialization.data(withJSONObject: $0), as: UTF8.self) })
        }
        return Pages(
            first: { try chunk(try await yt.post("notification/get_notification_menu", ["notificationsMenuRequestType": "NOTIFICATIONS_MENU_REQUEST_TYPE_INBOX"])) },
            more: { try chunk(try await yt.post("notification/get_notification_menu", try parseJson(Data($0.utf8)))) }
        )
    }

    /// Name and picture of the signed-in account.
    public static func profile() async throws -> (name: String, avatar: String?) {
        let h = find(try await yt.post("account/account_menu"), "activeAccountHeaderRenderer")
        return (text(h?["accountName"]) ?? "Signed in", image(h?.obj("accountPhoto")))
    }

    /// Every page of a short list (channels, playlists). ponytail: capped at 20 pages.
    static func all(_ browseId: String) async throws -> [Item] {
        try await collect(pages(browseId), 20 * 100)
    }

    public static func channels() async throws -> [Channel] {
        try await all("FEchannels").compactMap { if case .channel(let c) = $0 { c } else { nil } }
    }

    public static func playlists() async throws -> [Playlist] {
        try await all("FEplaylist_aggregation").compactMap { if case .playlist(let p) = $0 { p } else { nil } }
    }

    public static func subscribe(_ channelId: String, _ on: Bool) async throws {
        _ = try await yt.post(on ? "subscription/subscribe" : "subscription/unsubscribe", ["channelIds": [channelId]])
    }
}
