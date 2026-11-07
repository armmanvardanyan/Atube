import Foundation

/// The app's languages: code to its own name.
public let languages = [("ru", "Русский"), ("hy", "Հայերեն"), ("en", "English")]

/**
 gettext-style, the same catalogs as Android (`app/src/main/assets/i18n/<lang>.tsv`): the English text is the key,
 each line is `English<TAB>translation`, and `{}` stands for a value ("Size {} %"). The app writes English and every
 shown string goes through `tr`.
 */
public final class Catalog: @unchecked Sendable {
    private var words: [String: String] = [:]
    private var patterns: [(lit: String, re: NSRegularExpression, to: String)] = [] // longest literal part first

    public init(tsv: String) {
        for line in tsv.split(separator: "\n", omittingEmptySubsequences: true) {
            let cols = line.split(separator: "\t", omittingEmptySubsequences: false).map { Self.unescape(String($0)) }
            guard cols.count == 2 else { continue }
            let (en, to) = (cols[0], cols[1])
            if !en.contains("{}") { words[en] = to; continue }
            let parts = en.components(separatedBy: "{}")
            guard parts.count == to.components(separatedBy: "{}").count else { continue }
            let pattern = "^" + parts.map(NSRegularExpression.escapedPattern(for:)).joined(separator: "(.+?)") + "$"
            if let re = try? NSRegularExpression(pattern: pattern, options: [.dotMatchesLineSeparators]) {
                patterns.append((parts.max { $0.count < $1.count } ?? "", re, to))
            }
        }
        patterns.sort { $0.lit.count > $1.lit.count }
    }

    // ponytail: a value can itself match ("I watched {} videos" in a video's title); keys are app phrases, so rare
    public func tr(_ s: String, deep: Bool = true) -> String {
        if let w = words[s] { return w }
        let ns = s as NSString
        for p in patterns where s.contains(p.lit) {
            guard let m = p.re.firstMatch(in: s, range: NSRange(location: 0, length: ns.length)) else { continue }
            let values = (1..<m.numberOfRanges).map { ns.substring(with: m.range(at: $0)) }
            var parts = p.to.components(separatedBy: "{}")
            var out = parts.removeFirst()
            for (v, part) in zip(values, parts) { out += (deep ? tr(v, deep: false) : v) + part }
            return out
        }
        if deep && s.contains(" · ") { return s.components(separatedBy: " · ").map { tr($0, deep: false) }.joined(separator: " · ") }
        return s
    }

    static func unescape(_ s: String) -> String {
        s.replacingOccurrences(of: "\\n", with: "\n").replacingOccurrences(of: "\\t", with: "\t").replacingOccurrences(of: "\\\\", with: "\\")
    }
}

public enum I18n {
    nonisolated(unsafe) public private(set) static var catalog: Catalog?
    nonisolated(unsafe) public private(set) static var lang = "en"
    nonisolated(unsafe) private static var cache: [String: String] = [:]
    private static let lock = NSLock()

    /// Loads `<lang>.tsv` from `bundle` (English: none).
    public static func use(_ code: String, bundle: Bundle = .main) {
        lock.lock(); defer { lock.unlock() }
        lang = code
        cache = [:]
        catalog = code == "en" ? nil : bundle.url(forResource: code, withExtension: "tsv")
            .flatMap { try? String(contentsOf: $0, encoding: .utf8) }.map(Catalog.init(tsv:))
    }

    public static func tr(_ s: String) -> String {
        lock.lock(); defer { lock.unlock() }
        guard let c = catalog else { return s }
        if let hit = cache[s] { return hit }
        let t = c.tr(s)
        if cache.count > 4000 { cache = [:] }
        cache[s] = t
        return t
    }
}

public func tr(_ s: String) -> String { I18n.tr(s) }
