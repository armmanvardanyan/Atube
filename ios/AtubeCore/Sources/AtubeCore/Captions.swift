import Foundation

/// One caption line: from, to (ms), text.
public struct Cue: Sendable, Hashable {
    public var startMs: Int
    public var endMs: Int
    public var text: String
    public init(startMs: Int, endMs: Int, text: String) { self.startMs = startMs; self.endMs = endMs; self.text = text }
}

/// YouTube's json3 captions (`fmt=json3`): each event's segments joined; empty and newline-only events dropped.
public func parseJson3(_ data: Data) -> [Cue] {
    guard let r = try? parseJson(data) else { return [] }
    return r.arr("events").compactMap { e in
        guard let e = e as? J, let start = e.int("tStartMs") else { return nil }
        let t = e.arr("segs").compactMap { ($0 as? J)?.str("utf8") }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return nil }
        return Cue(startMs: start, endMs: start + (e.int("dDurationMs") ?? 2000), text: t)
    }
}

/// The lines on screen at `ms` (automatic captions overlap: the newest two at most).
public func cuesAt(_ cues: [Cue], _ ms: Int) -> [Cue] {
    Array(cues.filter { $0.startMs <= ms && ms < $0.endMs }.suffix(2))
}

/// The caption choices in one order: your language first, a person's before automatic, then the rest by name.
public func captionChoices(_ tracks: [CaptionTrack], lang: String) -> [CaptionTrack] {
    tracks.sorted { a, b in
        func rank(_ t: CaptionTrack) -> Int { (t.lang.hasPrefix(lang) ? 0 : 2) + (t.auto ? 1 : 0) }
        return (rank(a), a.name) < (rank(b), b.name)
    }
}

public extension Yt {
    /// A caption track's lines; a failure never stops the video (the caller shows it).
    static func captions(_ t: CaptionTrack) async throws -> [Cue] {
        var c = URLComponents(string: t.url)!
        c.queryItems = (c.queryItems ?? []).filter { $0.name != "fmt" } + [URLQueryItem(name: "fmt", value: "json3")]
        return parseJson3(try await InnerTube.shared.get(c.url!))
    }
}
