import Foundation

/// Search filters, in YouTube's own numbers. type: 1 videos, 2 channels, 3 playlists. date: 1 last hour, 2 today,
/// 3 this week, 4 this month, 5 this year. length: 4 under 3 min, 5 from 3 to 20, 2 over 20. sort: 3 popularity
/// (0 relevance). YouTube ignores sorting by date or rating since its January 2026 change, so those aren't offered.
public struct SearchFilter: Sendable, Hashable, Codable {
    public var type = 0, date = 0, length = 0, sort = 0
    public init(type: Int = 0, date: Int = 0, length: Int = 0, sort: Int = 0) { self.type = type; self.date = date; self.length = length; self.sort = sort }
    public var none: Bool { self == SearchFilter() }
}

/// A filter as YouTube's `sp`: protobuf with the sort in field 1, a message of date (1), type (2) and length (3) in
/// field 2, and field 30 = 1, in URL-safe Base64 with `=` written %3D (byte for byte Android Atube's and NewPipe's).
public func searchParams(_ f: SearchFilter) -> String {
    let inner = [(0x08, f.date), (0x10, f.type), (0x18, f.length)].filter { $0.1 > 0 }.flatMap { [$0.0, $0.1] }
    var bytes: [Int] = []
    if f.sort > 0 { bytes += [0x08, f.sort] }
    if !inner.isEmpty { bytes += [0x12, inner.count] + inner }
    bytes += [0xF0, 0x01, 0x01]
    return Data(bytes.map { UInt8($0) }).base64EncodedString()
        .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "%3D")
}

/// Search, page by page; a length filter also drops live streams, which YouTube lets through.
public func searchPages(_ q: String, _ f: SearchFilter = SearchFilter()) -> Pages<Item> {
    var body: J = ["query": q]
    // InnerTube takes the params decoded; %3D is how the website writes it in URLs
    body["params"] = searchParams(f).removingPercentEncoding ?? ""
    let pages = publicPages("search", body)
    return f.length == 0 ? pages : pages.filter { $0.video.map { $0.duration > 0 } ?? true }
}

/// What YouTube suggests for a half-typed search (the website's own suggest endpoint, JSON flavor).
public func suggestions(_ q: String, hl: String = InnerTube.shared.locale.hl, gl: String = InnerTube.shared.locale.gl) async throws -> [String] {
    var c = URLComponents(string: "https://suggestqueries-clients6.youtube.com/complete/search")!
    c.queryItems = [.init(name: "client", value: "youtube"), .init(name: "ds", value: "yt"), .init(name: "hl", value: hl),
                    .init(name: "gl", value: gl), .init(name: "q", value: q), .init(name: "xhr", value: "t")]
    let data = try await InnerTube.shared.get(c.url!)
    return parseSuggestions(data)
}

/// `[q, [[s, 0, [...]], ...], {...}]` → the suggestions.
public func parseSuggestions(_ data: Data) -> [String] {
    guard let a = try? JSONSerialization.jsonObject(with: data) as? [Any], a.count > 1, let list = a[1] as? [Any] else { return [] }
    return list.compactMap { ($0 as? [Any])?.first as? String }
}
