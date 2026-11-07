import CryptoKit
import Foundation

/// A part of a video (ms) and what SponsorBlock says it is: `action` skip, mute, full (the whole video), poi (a
/// moment), chapter.
public struct Segment: Sendable, Hashable, Codable {
    public var start: Int, end: Int
    public var category: String
    public var action = "skip"
    public var title: String?
    public init(start: Int, end: Int, category: String, action: String = "skip", title: String? = nil) {
        self.start = start; self.end = end; self.category = category; self.action = action; self.title = title
    }
}

/// SponsorBlock's categories in order, with the colors its own extension uses on the seek bar (0xRRGGBB).
public let SB_CATEGORIES: [(key: String, label: String, color: UInt32)] = [
    ("sponsor", "Sponsor", 0x00D400), ("selfpromo", "Self-promotion", 0xFFFF00), ("interaction", "Like/subscribe reminder", 0xCC00FF),
    ("intro", "Intro", 0x00FFFF), ("outro", "Endcards", 0x0202ED), ("preview", "Preview/recap", 0x008FD6),
    ("hook", "Hook/greetings", 0x395699), ("music_offtopic", "Non-music part", 0xFF9900), ("filler", "Tangents/jokes", 0x7300FF),
    ("poi_highlight", "Highlight", 0xFF1684), ("exclusive_access", "Exclusive access", 0x008A5C), ("chapter", "Chapters from viewers", 0xFFD679),
]

/// Categories that mark a moment, the whole video or chapters: they show or not, but never skip.
public let SB_MARKS: Set<String> = ["poi_highlight", "exclusive_access", "chapter"]
public let SB_DEFAULT: Set<String> = ["sponsor", "selfpromo", "interaction"]

/// What to do with a category: the choice made ("cat=choice"), else skip for the ones in `skipped` and show for the rest.
public func sbChoice(_ cat: String, skipped: Set<String>, chosen: Set<String>) -> String {
    if let c = chosen.first(where: { $0.hasPrefix(cat + "=") }) { return String(c.dropFirst(cat.count + 1)) }
    return skipped.contains(cat) && !SB_MARKS.contains(cat) ? "skip" : "show"
}

/// What a segment does with its category's choice: skip, mute, show, highlight, chapter, label (the whole video), or
/// nil. SponsorBlock's mute segments are never skipped.
public func actionFor(_ seg: Segment, _ choice: String) -> String? {
    if choice == "off" { return nil }
    switch seg.action {
    case "poi": return "highlight"
    case "chapter": return "chapter"
    case "full": return "label"
    case "mute": return choice == "show" ? "show" : "mute"
    default: return choice
    }
}

/// Only the first 4 hex chars of sha256(videoId) leave the phone; the server answers for every video sharing them.
public func sbPrefix(_ videoId: String) -> String {
    String(SHA256.hash(data: Data(videoId.utf8)).map { String(format: "%02x", $0) }.joined().prefix(4))
}

/// This video's segments (ms) from a hash-prefix answer, in the wanted categories, sorted by start.
public func sbSegments(_ data: Data, _ videoId: String, _ categories: Set<String>) -> [Segment] {
    guard let a = try? JSONSerialization.jsonObject(with: data) as? [J] else { return [] }
    return a.filter { $0.str("videoID") == videoId }.flatMap { $0.arr("segments").compactMap { $0 as? J } }
        .filter { categories.contains($0.str("category") ?? "") }
        .compactMap { s in
            guard let seg = s["segment"] as? [NSNumber], seg.count == 2 else { return nil }
            let d = s.str("description").flatMap { $0.trimmingCharacters(in: .whitespaces).isEmpty ? nil : $0 }
            return Segment(start: Int(seg[0].doubleValue * 1000), end: Int(seg[1].doubleValue * 1000), category: s.str("category")!,
                           action: s.str("actionType") ?? "skip", title: d)
        }.sorted { $0.start < $1.start }
}

/// A video's DeArrow branding: a better title and a thumbnail time (seconds), each when the community gave one.
public struct Branding: Sendable, Hashable { public var title: String?; public var thumbAt: Double? }

/// DeArrow marks words to keep as typed with ">"; the mark isn't shown.
public func cleanTitle(_ t: String) -> String {
    t.replacingOccurrences(of: #"(^|\s)>(\S)"#, with: "$1$2", options: .regularExpression).trimmingCharacters(in: .whitespaces)
}

/// DeArrow's own rule: the first title and thumbnail, unless voted below 0 and not locked; `original` keeps YouTube's.
public func dearrowBranding(_ data: Data, _ videoId: String) -> Branding? {
    guard let root = try? parseJson(data), let n = root[videoId] as? J else { return nil }
    func first(_ key: String) -> J? {
        guard let o = n.arr(key).first as? J, o.bool("locked") || (o.int("votes") ?? 0) >= 0, !o.bool("original") else { return nil }
        return o
    }
    let title = first("titles")?.str("title").map(cleanTitle).flatMap { $0.isEmpty ? nil : $0 }
    return Branding(title: title, thumbAt: (first("thumbnails")?["timestamp"] as? NSNumber)?.doubleValue)
}

public func dearrowThumb(_ videoId: String, _ at: Double) -> String { "https://dearrow-thumb.ajay.app/api/v1/getThumbnail?videoID=\(videoId)&time=\(at)" }

/// The dislike count in a Return YouTube Dislike answer.
public func rydDislikes(_ data: Data) -> Int? { ((try? parseJson(data))?["dislikes"] as? NSNumber)?.intValue }

/// Each video's whole-video label (its first full-video category) in a /api/videoLabels answer.
public func sbLabels(_ data: Data) -> [String: String] {
    guard let a = try? JSONSerialization.jsonObject(with: data) as? [J] else { return [:] }
    var out: [String: String] = [:]
    for v in a { if let id = v.str("videoID"), let c = (v.arr("segments").first as? J)?.str("category"), !c.isEmpty { out[id] = c } }
    return out
}

public enum SponsorBlock {
    public static func segments(_ videoId: String, _ categories: Set<String>) async throws -> [Segment] {
        var c = URLComponents(string: "https://sponsor.ajay.app/api/skipSegments/\(sbPrefix(videoId))")!
        c.queryItems = [.init(name: "categories", value: "[" + categories.sorted().map { "\"\($0)\"" }.joined(separator: ",") + "]"),
                        .init(name: "actionTypes", value: #"["skip","mute","full","poi","chapter"]"#)]
        do { return sbSegments(try await InnerTube.shared.get(c.url!), videoId, categories) }
        catch YtError.http(404) { return [] } // nothing submitted for this prefix
    }

    public static func branding(_ videoId: String) async throws -> Branding? {
        dearrowBranding(try await InnerTube.shared.get(URL(string: "https://sponsor.ajay.app/api/branding/\(sbPrefix(videoId))")!), videoId)
    }

    /// Sends the video id to returnyoutubedislikeapi.com, so it is off unless turned on in Settings.
    public static func dislikes(_ videoId: String) async throws -> Int? {
        rydDislikes(try await InnerTube.shared.get(URL(string: "https://returnyoutubedislikeapi.com/votes?videoId=\(videoId)")!))
    }

    public static func labels(prefix: String) async throws -> [String: String] {
        sbLabels(try await InnerTube.shared.get(URL(string: "https://sponsor.ajay.app/api/videoLabels/\(prefix)")!))
    }
}
