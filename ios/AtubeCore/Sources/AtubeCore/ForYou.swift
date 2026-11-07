import Foundation

/// The For you ranking: each seed (the newest watched first) lends its related videos 0.85^rank × (0.5 + how much of
/// it was watched); a followed channel adds 0.5; its uploads of the last 7 days join in at 1.0, less as they age.
/// Seeds and watched videos stay out (`exclude`), and every 10 has at most 2 of one channel. The top 60.
public func forYou(seeds: [(id: String, watched: Double)], related: [String: [Video]], subsFeed: [Video],
                   subscribed: Set<String>, exclude: Set<String>, now: Int64) -> [Video] {
    var score: [String: Double] = [:]
    var items: [String: Video] = [:]
    func add(_ v: Video, _ s: Double) {
        if exclude.contains(v.id) { return }
        if items[v.id] == nil { items[v.id] = v }
        score[v.id, default: 0] += s
    }
    for (rank, seed) in seeds.enumerated() {
        for v in related[seed.id] ?? [] { add(v, pow(0.85, Double(rank)) * (0.5 + seed.watched)) }
    }
    let week: Int64 = 7 * 86_400_000
    for v in subsFeed {
        guard let up = v.uploaded else { continue }
        let age = now - Int64(up.timeIntervalSince1970 * 1000)
        if (0...week).contains(age) { add(v, 1 - Double(age) / Double(week)) }
    }
    func total(_ id: String) -> Double {
        score[id]! + (items[id]!.channelId.map(subscribed.contains) == true ? 0.5 : 0)
    }
    var left = items.keys.sorted { (-total($0), $0) < (-total($1), $1) }.map { items[$0]! }
    var out: [Video] = []
    while !left.isEmpty && out.count < 60 {
        let ten = out.suffix(out.count % 10) // this 10 so far
        let k = left.firstIndex { c in ten.filter { $0.channelId == c.channelId }.count < 2 } ?? 0
        out.append(left.remove(at: k))
    }
    return out
}

/// An on-device model's answer ("3, 1, 2…", counting from 1) as an order of indices; what it skipped keeps its place after.
public func parseOrder(_ out: String, _ n: Int) -> [Int] {
    var picked: [Int] = []
    for d in out.split(whereSeparator: { !($0.isASCII && $0.isNumber) }) {
        if let i = Int(d).map({ $0 - 1 }), (0..<n).contains(i), !picked.contains(i) { picked.append(i) }
    }
    return picked + (0..<n).filter { !picked.contains($0) }
}
