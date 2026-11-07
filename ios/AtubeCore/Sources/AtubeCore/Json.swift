import Foundation

/// A JSON object as JSONSerialization reads it. YouTube's answers are walked, not decoded: they move fields around.
public typealias J = [String: Any]

public extension Dictionary where Key == String, Value == Any {
    func obj(_ k: String) -> J { self[k] as? J ?? [:] }
    func arr(_ k: String) -> [Any] { self[k] as? [Any] ?? [] }
    func str(_ k: String) -> String? { self[k] as? String }
    func bool(_ k: String) -> Bool { self[k] as? Bool ?? false }
    /// A number YouTube sends as a number or as a string ("213").
    func int(_ k: String) -> Int? { (self[k] as? NSNumber)?.intValue ?? (self[k] as? String).flatMap { Int($0) } }
}

public func parseJson(_ data: Data) throws -> J {
    guard let o = try JSONSerialization.jsonObject(with: data) as? J else { throw YtError.badAnswer }
    return o
}

/// "simpleText", the joined "runs", or a view model's "content" of a YouTube text object.
public func text(_ o: Any?) -> String? {
    guard let o = o as? J else { return o as? String }
    if let s = o.str("simpleText") ?? o.str("content") { return s }
    let runs = o.arr("runs").compactMap { ($0 as? J)?.str("text") }.joined()
    return runs.isEmpty ? nil : runs
}

/// The first object under `key`, anywhere in `v` (depth first).
public func find(_ v: Any?, _ key: String) -> J? {
    if let o = v as? J {
        if let x = o[key] as? J { return x }
        for x in o.values { if let r = find(x, key) { return r } }
    } else if let a = v as? [Any] {
        for x in a { if let r = find(x, key) { return r } }
    }
    return nil
}

/// The first string under `key`, anywhere in `v`.
public func findString(_ v: Any?, _ key: String) -> String? {
    if let o = v as? J {
        if let s = o[key] as? String { return s }
        for x in o.values { if let r = findString(x, key) { return r } }
    } else if let a = v as? [Any] {
        for x in a { if let r = findString(x, key) { return r } }
    }
    return nil
}

/// The first object, anywhere in `v` (depth first), that `ok` accepts.
public func findWhere(_ v: Any?, _ ok: (J) -> Bool) -> J? {
    if let o = v as? J {
        if ok(o) { return o }
        for x in o.values { if let r = findWhere(x, ok) { return r } }
    } else if let a = v as? [Any] {
        for x in a { if let r = findWhere(x, ok) { return r } }
    }
    return nil
}

/// The deepest object in `v` that `ok` accepts (a menu item rather than the whole menu).
public func deepest(_ v: Any?, _ ok: (J) -> Bool) -> J? {
    if let o = v as? J {
        for x in o.values { if let r = deepest(x, ok) { return r } }
        return ok(o) ? o : nil
    } else if let a = v as? [Any] {
        for x in a { if let r = deepest(x, ok) { return r } }
    }
    return nil
}

/// Every object under `key`, anywhere in `v`, in page order.
public func allUnder(_ v: Any?, _ key: String) -> [J] {
    var out: [J] = []
    func visit(_ v: Any?) {
        if let o = v as? J {
            for (k, x) in o { if k == key, let x = x as? J { out.append(x) }; visit(x) }
        } else if let a = v as? [Any] { a.forEach(visit) }
    }
    visit(v)
    return out
}

/// Whether some string anywhere in `v` contains `s` (cheap "is it this kind of block").
func mentions(_ v: Any?, _ s: String) -> Bool {
    if let x = v as? String { return x.contains(s) }
    if let o = v as? J { return o.contains { $0.key.contains(s) || mentions($0.value, s) } }
    if let a = v as? [Any] { return a.contains { mentions($0, s) } }
    return false
}

/// The largest of a `thumbnails` / `sources` list, "//" links made https.
func image(_ v: Any?) -> String? {
    let o = v as? J ?? [:]
    let list = (o["thumbnails"] ?? o["sources"]) as? [Any] ?? []
    let best = list.compactMap { $0 as? J }.max { ($0.int("width") ?? 0) < ($1.int("width") ?? 0) }
    return best?.str("url").map { $0.hasPrefix("//") ? "https:" + $0 : $0 }
}

public enum YtError: Error, LocalizedError, Equatable {
    case badAnswer
    case http(Int)
    case unplayable(String)
    case signedOut
    case refused(String)
    case rateLimited

    public var errorDescription: String? {
        switch self {
        case .badAnswer: "YouTube's answer couldn't be read"
        case .http(let c): "YouTube answered HTTP \(c)"
        case .unplayable(let why): why
        case .signedOut: "YouTube signed you out. Sign in again."
        case .refused(let why): why
        case .rateLimited: "YouTube is rate-limiting this network. Try again later."
        }
    }
}
