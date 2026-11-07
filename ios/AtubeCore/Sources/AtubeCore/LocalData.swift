import Foundation

// The data kept on the phone, in Android Atube's own JSON shapes (watched.json, local.json, subs.json and the
// backup file), so a backup moves between the two apps and sync speaks the same frames.

extension KeyedDecodingContainer {
    func or<T: Decodable>(_ k: Key, _ d: T) -> T { (try? decodeIfPresent(T.self, forKey: k)) ?? d }
}

/// How far a video was watched. `id` is the YouTube id, or "file:<path>" for a saved file. Times in ms.
public struct Watch: Codable, Sendable, Hashable, Identifiable {
    public var id: String
    public var url: String
    public var title: String
    public var channel: String?
    public var thumb: String?
    public var durationMs: Int64
    public var positionMs: Int64
    public var at: Int64

    enum CodingKeys: String, CodingKey { case id, url, title, channel, thumb, durationMs = "duration", positionMs = "position", at }
    public init(id: String, url: String, title: String, channel: String? = nil, thumb: String? = nil, durationMs: Int64, positionMs: Int64, at: Int64) {
        self.id = id; self.url = url; self.title = title; self.channel = channel; self.thumb = thumb
        self.durationMs = durationMs; self.positionMs = positionMs; self.at = at
    }
    public init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        id = c.or(.id, ""); url = c.or(.url, ""); title = c.or(.title, ""); channel = c.or(.channel, nil); thumb = c.or(.thumb, nil)
        durationMs = c.or(.durationMs, 0); positionMs = c.or(.positionMs, 0); at = c.or(.at, 0)
    }

    public var fraction: Double { durationMs > 0 ? min(1, max(0, Double(positionMs) / Double(durationMs))) : 0 }
    public var isVideo: Bool { url.hasPrefix("http") }
    public var video: Video { Video(id: id, title: title, channel: channel, thumb: thumb, duration: Int(durationMs / 1000)) }
}

public func watchOf(_ v: Video, positionMs: Int64, now: Int64) -> Watch {
    Watch(id: v.id, url: v.url, title: v.title, channel: v.channel, thumb: v.thumb, durationMs: Int64(max(0, v.duration)) * 1000, positionMs: positionMs, at: now)
}

/// Mark as watched: seen to the end (a video of unknown length counts as 1 ms, seen whole).
public func markWatched(_ v: Video, now: Int64) -> Watch {
    var w = watchOf(v, positionMs: 0, now: now)
    let d = w.durationMs > 0 ? w.durationMs : 1
    w.durationMs = d; w.positionMs = d
    return w
}

/// Seen to 90% counts as watched.
public let WATCHED = 0.9

/// Where a video seen before starts: where it stopped, unless that was in its first 10 s or its last 5%.
public func resumeAt(_ w: Watch?) -> Int64 {
    guard let w, w.positionMs > 10_000, w.fraction < 0.95 else { return 0 }
    return w.positionMs
}

/// The watch history, newest first: videos (not saved files) whose title or channel holds `q`.
public func history(_ all: [Watch], _ q: String) -> [Watch] {
    let t = q.trimmingCharacters(in: .whitespaces)
    return all.filter { $0.isVideo && (t.isEmpty || $0.title.localizedCaseInsensitiveContains(t) || ($0.channel?.localizedCaseInsensitiveContains(t) ?? false)) }
        .sorted { $0.at > $1.at }
}

/// Started but not finished, newest first: the Continue watching row.
public func unfinished(_ all: [Watch], _ n: Int = 20) -> [Watch] {
    Array(all.filter { $0.isVideo && $0.fraction > 0.02 && $0.fraction < WATCHED }.sorted { $0.at > $1.at }.prefix(n))
}

/// A channel kept on the phone.
public struct Sub: Codable, Sendable, Hashable, Identifiable {
    public var id: String
    public var name: String
    public var avatar: String?
    /// When it was followed (subs.json only).
    public var at: Int64?
    public init(id: String, name: String, avatar: String? = nil, at: Int64? = nil) { self.id = id; self.name = name; self.avatar = avatar; self.at = at }
    enum CodingKeys: String, CodingKey { case id, name, avatar, at }
    public init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        id = c.or(.id, ""); name = c.or(.name, ""); avatar = c.or(.avatar, nil); at = c.or(.at, nil)
    }
    public var url: String { "\(YT_ORIGIN)/channel/\(id)" }
}

/// Google Takeout's subscriptions.csv: "Channel Id,Channel Url,Channel Title" rows under a header. Titles may be quoted.
public func parseTakeoutCsv(_ text: String) -> [Sub] {
    var seen = Set<String>()
    return text.components(separatedBy: .newlines).compactMap { line in
        var l = line.trimmingCharacters(in: .whitespaces)
        if l.hasPrefix("\u{FEFF}") { l.removeFirst() }
        let cells = csvCells(l)
        guard let id = cells.first?.trimmingCharacters(in: .whitespaces), id.range(of: #"^UC[\w-]{22}$"#, options: .regularExpression) != nil,
              seen.insert(id).inserted else { return nil }
        let name = cells.count > 2 ? cells[2].trimmingCharacters(in: .whitespaces) : ""
        return Sub(id: id, name: name.isEmpty ? id : name)
    }
}

func csvCells(_ line: String) -> [String] {
    var out: [String] = [], cur = "", quoted = false
    let a = Array(line)
    var i = 0
    while i < a.count {
        let c = a[i]
        if quoted && c == "\"" && i + 1 < a.count && a[i + 1] == "\"" { cur.append("\""); i += 1 }
        else if c == "\"" { quoted.toggle() }
        else if c == "," && !quoted { out.append(cur); cur = "" }
        else { cur.append(c) }
        i += 1
    }
    return out + [cur]
}

/// A playlist on this phone; `autoClear`: a video leaves it once watched. Its videos are Watch entries (`at` = added).
public struct LocalPlaylist: Codable, Sendable, Hashable, Identifiable {
    public var id: String
    public var name: String
    public var items: [Watch]
    public var at: Int64 = 0
    public var autoClear = false
    public init(id: String, name: String, items: [Watch], at: Int64 = 0, autoClear: Bool = false) {
        self.id = id; self.name = name; self.items = items; self.at = at; self.autoClear = autoClear
    }
    enum CodingKeys: String, CodingKey { case id, name, items, at, autoClear }
    public init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        id = c.or(.id, ""); name = c.or(.name, ""); items = c.or(.items, []); at = c.or(.at, 0); autoClear = c.or(.autoClear, false)
    }
    public func plus(_ w: Watch) -> LocalPlaylist {
        if items.contains(where: { $0.id == w.id }) { return self }
        var p = self; p.items.append(w); return p
    }
}

/// The self-cleaning playlists that hold `id`, each without it.
public func autoClear(_ playlists: [LocalPlaylist], _ id: String) -> [LocalPlaylist] {
    playlists.filter { p in p.autoClear && p.items.contains { $0.id == id } }.map { p in var q = p; q.items.removeAll { $0.id == id }; return q }
}

/// Imported playlists join one of the same name (any case) without duplicates, or come in as new ones.
public func mergePlaylists(_ old: [LocalPlaylist], _ new: [LocalPlaylist], newId: () -> String) -> [LocalPlaylist] {
    var out = old
    for n in new {
        if let i = out.firstIndex(where: { $0.name.caseInsensitiveCompare(n.name) == .orderedSame }) {
            out[i] = n.items.reduce(out[i]) { $0.plus($1) }
        } else { var p = n; p.id = newId(); out.append(p) }
    }
    return out
}

public extension Array {
    func moved(_ from: Int, _ to: Int) -> [Element] {
        var a = self; let x = a.remove(at: from); a.insert(x, at: Swift.min(Swift.max(0, to), a.count)); return a
    }
}

/// Moves `x` to the front, keeping at most `cap` items.
public func recent<T: Equatable>(_ list: inout [T], _ x: T, _ cap: Int) {
    list.removeAll { $0 == x }
    list.insert(x, at: 0)
    if list.count > cap { list.removeLast(list.count - cap) }
}

/// Whether to ask "Always ... for this channel?": the same choice made on a second video of the channel.
public func shouldAsk(_ prev: [String]?, _ value: String, _ video: String, _ remembered: String?) -> Bool {
    guard let prev, prev.count == 2 else { return false }
    return prev[0] == value && prev[1] != video && remembered != value
}

public struct Group: Codable, Sendable, Hashable {
    public var name: String
    public var ids: [String]
    public init(name: String, ids: [String]) { self.name = name; self.ids = ids }
}

/// The small things kept on the phone (local.json), Android's keys exactly.
public struct LocalData: Codable, Sendable, Equatable {
    public var hidden: [String] = []
    /// Muted channels: id (or URL) and name.
    public var muted: [Sub] = []
    public var words: [String] = []
    public var groups: [Group] = []
    public var searches: [String] = []
    /// Channel id → setting (speed, captions, audio, silence) → value.
    public var memo: [String: [String: String]] = [:]
    /// "channel/setting" → [value, video id].
    public var pending: [String: [String]] = [:]
    public var subsVisit: Int64 = 0
    public var notified: [String] = []
    public var seenNotes: [String] = []
    public var playlists: [LocalPlaylist] = []
    public var autoDl: [Sub] = []
    /// A channel's bell: "live" or "none"; channels not here alert about everything.
    public var bells: [String: String] = [:]
    /// Premieres with a reminder: video id → when they start.
    public var reminders: [String: Int64] = [:]
    /// Deletions, for sync: "w:<id>", "s:<id>", "p:<id>" → when.
    public var gone: [String: Int64] = [:]
    public var sectionAt: [String: Int64] = [:]
    /// Watch time: device id → day → channel ("" = the day's total) → ms.
    public var time: [String: [String: [String: Int64]]] = [:]

    public init() {}
    enum CodingKeys: String, CodingKey {
        case hidden, muted, words, groups, searches, memo, pending, subsVisit, notified, seenNotes, playlists, autoDl, bells, reminders, gone, sectionAt, time
    }
    public init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        hidden = c.or(.hidden, []); muted = c.or(.muted, []); words = c.or(.words, []); groups = c.or(.groups, [])
        searches = c.or(.searches, []); memo = c.or(.memo, [:]); pending = c.or(.pending, [:]); subsVisit = c.or(.subsVisit, 0)
        notified = c.or(.notified, []); seenNotes = c.or(.seenNotes, []); playlists = c.or(.playlists, []); autoDl = c.or(.autoDl, [])
        bells = c.or(.bells, [:]); reminders = c.or(.reminders, [:]); gone = c.or(.gone, [:]); sectionAt = c.or(.sectionAt, [:]); time = c.or(.time, [:])
    }
}

// ---- feed rules ----

/// Subscriptions filters. `length`: 0 any, 1 under 4 min, 2 from 4 to 20 min, 3 over 20 min; min/max minutes 0 = no limit.
public struct FeedFilter: Codable, Sendable, Hashable {
    public var length = 0
    public var hideLive = false, hidePremieres = false, hideWatched = false
    public var minMinutes = 0, maxMinutes = 0
    public init(length: Int = 0, hideLive: Bool = false, hidePremieres: Bool = false, hideWatched: Bool = false, minMinutes: Int = 0, maxMinutes: Int = 0) {
        self.length = length; self.hideLive = hideLive; self.hidePremieres = hidePremieres; self.hideWatched = hideWatched
        self.minMinutes = minMinutes; self.maxMinutes = maxMinutes
    }
    /// RSS has no durations and no live or premiere marks, so these need each channel's Videos tab.
    public var needsDetails: Bool { length != 0 || hideLive || hidePremieres || minMinutes > 0 || maxMinutes > 0 }
}

/// Whether a feed shows a video: not swiped away, not from a muted channel, no muted word in its title, and with a
/// filter, the right length and kind. A video of unknown length passes the length filter.
public func keep(_ v: Video, hidden: Set<String>, muted: Set<String>, words: [String], watched: (String) -> Double,
                 _ f: FeedFilter?, now: Date, hideShorts: Bool = false) -> Bool {
    if hidden.contains(v.id) { return false }
    if let c = v.channelId, muted.contains(c) || muted.contains("\(YT_ORIGIN)/channel/\(c)") { return false }
    if words.contains(where: { v.title.localizedCaseInsensitiveContains($0) }) { return false }
    if hideShorts && v.isShort { return false }
    guard let f else { return true }
    let d = v.duration
    let length = d <= 0 ? f.length : d < 240 ? 1 : d <= 1200 ? 2 : 3
    if f.length != 0 && length != f.length { return false }
    if d > 0 && f.minMinutes > 0 && d < f.minMinutes * 60 { return false }
    if d > 0 && f.maxMinutes > 0 && d > f.maxMinutes * 60 { return false }
    if f.hideLive && v.isLive { return false }
    if f.hidePremieres && isUpcoming(v, now) { return false }
    if f.hideWatched && watched(v.id) >= WATCHED { return false }
    return true
}

/// A premiere or a scheduled stream that hasn't started: a date ahead, or YouTube's "Premieres ..." text.
public func isUpcoming(_ v: Video, _ now: Date) -> Bool {
    v.isUpcoming || (v.uploaded.map { $0 > now } ?? false) || (v.published?.localizedCaseInsensitiveContains("premiere") ?? false)
}

/// "live", "upcoming" or "video": what a channel's bell is asked about.
public func kindOf(_ v: Video, _ now: Date) -> String { v.isLive ? "live" : isUpcoming(v, now) ? "upcoming" : "video" }

/// Whether a channel's bell lets an alert through: all (none chosen), "live" for live and premieres only, or "none".
public func bellAllows(_ bell: String?, _ kind: String) -> Bool {
    switch bell { case "none": false; case "live": kind != "video"; default: true }
}

/// Which of the inbox's ids (newest first) to announce: those not seen, at most 5; none while none were seen.
public func newNotes(_ ids: [String], _ seen: [String]) -> [String] {
    let s = Set(seen)
    return ids.contains(where: s.contains) ? Array(ids.filter { !s.contains($0) }.prefix(5)) : []
}

/// Which of `ids` (newest first) to announce: those not seen before, none on the first run, at most 5.
public func newIds(_ ids: [String], _ seen: [String]) -> [String] {
    if seen.isEmpty { return [] }
    let s = Set(seen)
    return Array(ids.filter { !s.contains($0) }.prefix(5))
}

/// What auto-downloads takes from a check: new videos (none on the first check) of the chosen channels, no live,
/// premieres or Shorts; at most 10.
public func autoPicks(_ items: [Video], channels: Set<String>, seen: [String], now: Date) -> [Video] {
    if seen.isEmpty || channels.isEmpty { return [] }
    let s = Set(seen)
    return Array(items.filter { !s.contains($0.id) && channels.contains($0.channelId ?? "") && !$0.isLive && !isUpcoming($0, now) && !$0.isShort }.prefix(10))
}

// ---- watch time ----

/// The day a moment falls on, in the phone's zone ("2026-10-26").
public func dayKey(_ ms: Int64, zone: TimeZone = .current) -> String {
    var cal = Calendar(identifier: .gregorian); cal.timeZone = zone
    let c = cal.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(ms) / 1000))
    return String(format: "%04d-%02d-%02d", c.year!, c.month!, c.day!)
}

/// The last `n` days, oldest first.
public func lastDays(_ n: Int, now: Int64, zone: TimeZone = .current) -> [String] {
    (0..<n).reversed().map { dayKey(now - Int64($0) * 86_400_000, zone: zone) }
}

/// Over `days`: each day's total (every device's), and the 3 channels watched most.
public func recap(_ time: [String: [String: [String: Int64]]], _ days: [String]) -> (totals: [Int64], top: [(String, Int64)]) {
    let totals = days.map { d in time.values.reduce(0) { $0 + ($1[d]?[""] ?? 0) } }
    var ch: [String: Int64] = [:]
    for dev in time.values { for d in days { for (c, ms) in dev[d] ?? [:] where !c.isEmpty { ch[c, default: 0] += ms } } }
    return (totals, ch.sorted { ($0.value, $1.key) > ($1.value, $0.key) }.prefix(3).map { ($0.key, $0.value) })
}

/// The nudges: a daily limit and a break after (minutes, 0 = off), bedtime from–to (minutes of the day, -1 = off).
public struct Limits: Sendable, Equatable {
    public var dailyMin = 0, breakMin = 0, bedFrom = -1, bedTo = -1
    public init(dailyMin: Int = 0, breakMin: Int = 0, bedFrom: Int = -1, bedTo: Int = -1) { self.dailyMin = dailyMin; self.breakMin = breakMin; self.bedFrom = bedFrom; self.bedTo = bedTo }
}

public func inWindow(_ m: Int, _ from: Int, _ to: Int) -> Bool { from <= to ? (from..<to).contains(m) : m >= from || m < to }

/// Which nudge is due: "limit", "break" or "bedtime", each once.
public func nudge(_ minuteOfDay: Int, todayMs: Int64, sessionMs: Int64, _ l: Limits, shown: Set<String>) -> String? {
    if l.dailyMin > 0 && todayMs >= Int64(l.dailyMin) * 60_000 && !shown.contains("limit") { return "limit" }
    if l.breakMin > 0 && sessionMs >= Int64(l.breakMin) * 60_000 && !shown.contains("break") { return "break" }
    if l.bedFrom >= 0 && l.bedTo >= 0 && inWindow(minuteOfDay, l.bedFrom, l.bedTo) && !shown.contains("bedtime") { return "bedtime" }
    return nil
}

// ---- search everything on the phone ----

public enum Hit: Sendable, Hashable {
    case video(Watch, from: String?)
    case playlist(LocalPlaylist)
    case channel(Sub)
}

/// Every word of `q` (any case) in a video's title or channel, or a playlist's or channel's name. Channels and
/// playlists first, then videos newest first.
public func localSearch(_ q: String, history: [Watch], playlists: [LocalPlaylist], saved: [Watch], subs: [Sub], limit: Int) -> [Hit] {
    let words = q.lowercased().split(whereSeparator: { $0 == " " || $0 == "\t" }).map(String.init)
    if words.isEmpty { return [] }
    func ok(_ s: String?...) -> Bool { let t = s.compactMap { $0 }.joined(separator: " ").lowercased(); return words.allSatisfy(t.contains) }
    var videos: [String: (Watch, String?)] = [:]
    func add(_ w: Watch, _ from: String?) { if (videos[w.id]?.0.at ?? -1) < w.at { videos[w.id] = (w, from) } }
    for w in history where w.isVideo && ok(w.title, w.channel) { add(w, nil) }
    for p in playlists { for w in p.items where ok(w.title, w.channel) { add(w, p.name) } }
    for w in saved where ok(w.title) { add(w, "Downloaded") }
    var seenSubs = Set<String>()
    let channels = subs.filter { seenSubs.insert($0.id).inserted && ok($0.name) }.sorted { $0.name.lowercased() < $1.name.lowercased() }.map { Hit.channel($0) }
    let lists = playlists.filter { ok($0.name) }.map { Hit.playlist($0) }
    let vids = videos.values.sorted { $0.0.at > $1.0.at }.map { Hit.video($0.0, from: $0.1) }
    return Array((channels + lists + vids).prefix(limit))
}

// ---- the player's held queue (queue.json) ----

public struct Held: Codable, Sendable, Equatable {
    public var now: Watch?
    public var queue: [Watch]
    public var repeatMode: Int
    public var shuffle: Bool
    enum CodingKeys: String, CodingKey { case now, queue, repeatMode = "repeat", shuffle }
    public init(now: Watch?, queue: [Watch], repeatMode: Int, shuffle: Bool) { self.now = now; self.queue = queue; self.repeatMode = repeatMode; self.shuffle = shuffle }
    public init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        now = c.or(.now, nil); queue = c.or(.queue, []); repeatMode = c.or(.repeatMode, 0); shuffle = c.or(.shuffle, false)
    }
}

/// nil for nothing to bring back, or a broken file. Saved files aren't brought back: they may be gone.
public func heldOf(_ data: Data) -> Held? {
    guard var h = try? JSONDecoder().decode(Held.self, from: data) else { return nil }
    if let n = h.now, !n.isVideo { h.now = nil }
    h.queue = h.queue.filter(\.isVideo)
    return h.now == nil && h.queue.isEmpty ? nil : h
}

// ---- backup ----

/// A setting's value as a backup carries it: Android's prefs are booleans, ints, longs, strings and string sets.
public enum PrefValue: Codable, Sendable, Hashable {
    case bool(Bool), int(Int64), string(String), set([String])
    public init(from d: Decoder) throws {
        let c = try d.singleValueContainer()
        if let b = try? c.decode(Bool.self) { self = .bool(b) }
        else if let i = try? c.decode(Int64.self) { self = .int(i) }
        else if let s = try? c.decode(String.self) { self = .string(s) }
        else { self = .set(try c.decode([String].self)) }
    }
    public func encode(to e: Encoder) throws {
        var c = e.singleValueContainer()
        switch self { case .bool(let b): try c.encode(b); case .int(let i): try c.encode(i); case .string(let s): try c.encode(s); case .set(let s): try c.encode(s) }
    }
}

/// Settings, subscriptions, watch progress and the local rules in one file (Android's format). Never the session.
public struct Backup: Codable, Sendable {
    public var app = "atube"
    public var version = 1
    public var prefs: [String: PrefValue] = [:]
    public var subs: [Sub] = []
    public var watched: [Watch] = []
    public var local = LocalData()
    public init(prefs: [String: PrefValue], subs: [Sub], watched: [Watch], local: LocalData) {
        self.prefs = prefs; self.subs = subs; self.watched = Array(watched.sorted { $0.at > $1.at }.prefix(1000)); self.local = local
    }
    enum CodingKeys: String, CodingKey { case app, version, prefs, subs, watched, local }
    public init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        app = c.or(.app, ""); version = c.or(.version, 1); prefs = c.or(.prefs, [:]); subs = c.or(.subs, []); watched = c.or(.watched, []); local = c.or(.local, LocalData())
    }
}

public func readBackup(_ data: Data) throws -> Backup {
    let b = try JSONDecoder().decode(Backup.self, from: data)
    guard b.app == "atube" else { throw YtError.refused("This isn't an Atube backup") }
    return b
}

/// Written to a temp file first, so a crash mid-write can't lose what was there.
public func writeAtomically(_ url: URL, _ data: Data) throws { try data.write(to: url, options: .atomic) }
