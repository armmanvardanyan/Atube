import Foundation

public struct Comment: Sendable, Hashable, Identifiable {
    public var id: String
    public var author: String
    public var authorId: String?
    public var avatar: String?
    public var text: [Run]
    public var plain: String
    public var time: String?
    public var likes: String?
    public var replyCount: Int
    /// The token for this comment's replies.
    public var repliesToken: String?
    public var pinned = false
    public var hearted = false
    public var byCreator = false
    public var verified = false
    public var isReply = false
    public var tokens = CommentTokens()
}

/// A comments page (the `next` continuation of `commentsToken`, or of a replies token): the comments in order (view
/// models joined to their entities), and the next page's token.
public func parseComments(_ root: J) -> Chunk<Comment> {
    var entities: [String: J] = [:]
    for m in root.obj("frameworkUpdates").obj("entityBatchUpdate").arr("mutations") {
        guard let m = m as? J, let key = m.str("entityKey"), let p = m.obj("payload").values.first as? J else { continue }
        entities[key] = p
    }
    let tokens = parseCommentTokens(root)
    var out: [Comment] = []
    var next: String?
    var seen = Set<String>()

    func comment(_ vm: J, replies: J?) {
        guard let id = vm.str("commentId"), seen.insert(id).inserted,
              let e = vm.str("commentKey").flatMap({ entities[$0] }) else { return }
        let props = e.obj("properties"), author = e.obj("author"), toolbar = e.obj("toolbar")
        let state = vm.str("toolbarStateKey").flatMap { entities[$0] } ?? [:]
        let content = props.obj("content")
        let replyToken = replies.flatMap { find($0, "continuationCommand")?.str("token") }
        out.append(Comment(
            id: id, author: author.str("displayName") ?? "", authorId: author.str("channelId"), avatar: author.str("avatarThumbnailUrl"),
            text: descriptionRuns(content), plain: content.str("content") ?? "", time: props.str("publishedTime"),
            likes: toolbar.str("likeCountNotliked").flatMap { $0.isEmpty ? nil : $0 },
            replyCount: Int(toolbar.str("replyCount") ?? "") ?? 0, repliesToken: replyToken,
            pinned: vm["pinnedText"] != nil || props["pinnedText"] != nil,
            hearted: state.str("heartState") == "TOOLBAR_HEART_STATE_HEARTED",
            byCreator: author.bool("isCreator"), verified: author.bool("isVerified"), isReply: (props.int("replyLevel") ?? 0) > 0,
            tokens: tokens[id] ?? CommentTokens()
        ))
    }

    func visit(_ v: Any?) {
        if let o = v as? J {
            for (k, x) in o {
                if k == "commentThreadRenderer", let t = x as? J {
                    if let vm = find(t, "commentViewModel") { comment(vm.obj("commentViewModel").isEmpty ? vm : vm.obj("commentViewModel"), replies: t.obj("replies")) }
                } else if k == "commentViewModel", let vm = x as? J {
                    comment(vm.obj("commentViewModel").isEmpty ? vm : vm.obj("commentViewModel"), replies: nil)
                } else if k == "continuationItemRenderer" {
                    if let t = find(x, "continuationCommand")?.str("token") ?? find(x, "buttonRenderer").flatMap({ find($0, "continuationCommand")?.str("token") }) { next = t }
                } else if k != "frameworkUpdates" { visit(x) }
            }
        } else if let a = v as? [Any] { a.forEach(visit) }
    }
    visit(root.arr("onResponseReceivedEndpoints"))
    return Chunk(out, next)
}

/// "Newest first" in the comments' sort menu (its second item), from their first page.
public func newestToken(_ page: J) -> String? {
    guard let items = find(page, "sortFilterSubMenuRenderer")?.arr("subMenuItems"), items.count > 1 else { return nil }
    return find(items[1], "continuationCommand")?.str("token")
}

public extension Yt {
    /// A video's comments (Top), as the account when signed in so its reply/edit tokens come along.
    static func comments(_ videoId: String, newest: Bool = false, highlight: String? = nil) -> Pages<Comment> {
        Pages(
            first: {
                var body: J = ["videoId": videoId]
                if let highlight { body["params"] = highlightParams(highlight) }
                let watch = try await InnerTube.shared.publicJson("next", body)
                guard let first = commentsToken(watch) else {
                    throw YtError.refused("This video's comments are turned off")
                }
                let page = try await InnerTube.shared.maybeAccount("next", ["continuation": first])
                if !newest { return parseComments(page) }
                // the sort menu comes with the first page, or (2026-11) already in the watch page
                guard let n = newestToken(page) ?? newestToken(watch) else { throw YtError.refused("These comments can't be sorted") }
                return parseComments(try await InnerTube.shared.maybeAccount("next", ["continuation": n]))
            },
            more: { parseComments(try await InnerTube.shared.maybeAccount("next", ["continuation": $0])) }
        )
    }

    /// One comment's replies.
    static func replies(_ token: String) -> Pages<Comment> {
        Pages(first: { parseComments(try await InnerTube.shared.maybeAccount("next", ["continuation": token])) },
              more: { parseComments(try await InnerTube.shared.maybeAccount("next", ["continuation": $0])) })
    }
}
