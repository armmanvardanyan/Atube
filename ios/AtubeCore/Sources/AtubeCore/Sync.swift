import Foundation

/// Kotlin's String order (UTF-16 code units), not Swift's: a merge must pick the same on Android and iOS.
private func before(_ a: String, _ b: String) -> Bool { a.utf16.lexicographicallyPrecedes(b.utf16) }

/// Last writer wins, with deletions: per key, the newest of the two entries and the two tombstones (`gone`, when it
/// was deleted) is kept. The same in either order and when repeated, so two devices end up the same. Equal times
/// pick by content (`tie`), and a deletion wins a tie.
/// ponytail: the default `tie` isn't Android's data-class toString, so an exact-millisecond tie between an iPhone and an
/// Android device can keep different entries; give the Android format here if that ever shows up.
public func lww<T>(_ a: [String: T], _ b: [String: T], at: (T) -> Int64, goneA: [String: Int64], goneB: [String: Int64],
                   tie: (T) -> String = { "\($0)" }) -> (kept: [String: T], gone: [String: Int64]) {
    var kept: [String: T] = [:]
    var gone: [String: Int64] = [:]
    for k in Set(a.keys).union(b.keys).union(goneA.keys).union(goneB.keys) {
        let best = [a[k], b[k]].compactMap { $0 }.max { at($0) != at($1) ? at($0) < at($1) : before(tie($0), tie($1)) }
        let dead = [goneA[k], goneB[k]].compactMap { $0 }.max()
        if let best, dead.map({ at(best) > $0 }) ?? true { kept[k] = best } else if let dead { gone[k] = dead }
    }
    return (kept, gone)
}

/// A section kept whole (groups, feed rules, bells, reminders): when it changed and its JSON.
public struct SyncSection: Sendable, Hashable {
    public var at: Int64
    public var data: String
    public init(at: Int64, data: String) { self.at = at; self.data = data }
}

public func newer(_ a: SyncSection?, _ b: SyncSection?) -> SyncSection? {
    [a, b].compactMap { $0 }.max { $0.at != $1.at ? $0.at < $1.at : before($0.data, $1.data) }
}

/// The first sync: a playlist of the same name (any case) on both, under ids the other side doesn't have, becomes one:
/// the smaller id, the videos of both (the smaller id's first), the later time.
public func matchByName(_ a: [LocalPlaylist], _ b: [LocalPlaylist]) -> ([LocalPlaylist], [LocalPlaylist]) {
    let aIds = Set(a.map(\.id)), bIds = Set(b.map(\.id))
    var aa = a, bb = b
    for pa in a {
        guard !bIds.contains(pa.id), let pb = b.first(where: { $0.name.lowercased() == pa.name.lowercased() && !aIds.contains($0.id) }) else { continue }
        let (first, second) = before(pa.id, pb.id) ? (pa, pb) : (pb, pa)
        var merged = first
        var seen = Set<String>()
        merged.items = (first.items + second.items).filter { seen.insert($0.id).inserted }
        merged.at = max(pa.at, pb.at)
        merged.autoClear = pa.autoClear || pb.autoClear
        aa = aa.map { $0.id == pa.id ? merged : $0 }
        bb = bb.map { $0.id == pb.id ? merged : $0 }
    }
    return (aa, bb)
}

/// Each device's own watch time: per device, the copy that reaches the later day, then the bigger total.
public func mergeTime(_ a: [String: [String: [String: Int64]]], _ b: [String: [String: [String: Int64]]]) -> [String: [String: [String: Int64]]] {
    func rank(_ m: [String: [String: Int64]]) -> (String, Int64) { (m.keys.max() ?? "", m.values.reduce(0) { $0 + ($1[""] ?? 0) }) }
    var out: [String: [String: [String: Int64]]] = [:]
    for d in Set(a.keys).union(b.keys) { out[d] = [a[d], b[d]].compactMap { $0 }.max { rank($0) < rank($1) } }
    return out
}
