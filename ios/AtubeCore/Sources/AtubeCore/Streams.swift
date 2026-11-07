import Foundation

/// One adaptive stream from the visionOS player: a direct googlevideo URL (no cipher).
public struct Format: Sendable, Hashable, Codable {
    public var itag: Int
    public var url: String
    public var mime: String      // "video/mp4"
    public var codecs: String    // "avc1.640028"
    public var width = 0, height = 0, fps = 0
    public var bitrate = 0
    public var size: Int64 = 0   // contentLength
    public var audioTrackId: String?
    public var audioTrackName: String?
    public var audioIsDefault = false
    public var isAudio: Bool { mime.hasPrefix("audio/") }
    /// A stream's "p": its short side, so a portrait Short's 1080×1920 is 1080p like YouTube says.
    public var lines: Int { width > 0 ? min(width, height) : height }
}

public struct CaptionTrack: Sendable, Hashable, Codable, Identifiable {
    public var url: String
    public var lang: String
    public var name: String
    public var auto: Bool
    public var id: String { lang + (auto ? ".auto" : "") }
}

/// The storyboard spec: preview frames for scrubbing.
public struct Storyboard: Sendable, Hashable {
    public var url: String       // with $M for the sheet number
    public var width: Int, height: Int, count: Int, cols: Int, rows: Int
    /// Milliseconds per frame.
    public var interval: Int
}

/// What the player needs for one video: the HLS manifest AVPlayer plays, the direct formats (downloads, sound only),
/// captions and the preview frames.
public struct StreamInfo: Sendable {
    public var id: String
    public var title: String
    public var channel: String
    public var channelId: String?
    public var duration: Int
    public var description: String
    public var keywords: [String]
    public var hls: URL?
    public var formats: [Format]
    public var captions: [CaptionTrack]
    public var storyboard: Storyboard?
    public var isLive: Bool
    public var isUpcoming: Bool
    public var thumb: String?
    public var viewCount: Int?
    /// When the URLs stop working.
    public var expires: Date

    public var video: Video {
        Video(id: id, title: title, channel: channel, channelId: channelId, thumb: thumb, duration: duration, isLive: isLive, isUpcoming: isUpcoming)
    }
}

/// The visionOS player's answer as StreamInfo; YouTube's reason when it won't play.
public func parsePlayer(_ r: J) throws -> StreamInfo {
    let st = r.obj("playabilityStatus")
    let status = st.str("status") ?? "ERROR"
    let d = r.obj("videoDetails")
    let live = d.bool("isLive") || d.bool("isLiveContent") && d.int("lengthSeconds") == 0
    let upcoming = d.bool("isUpcoming")
    if status != "OK" && !(upcoming && status == "LIVE_STREAM_OFFLINE") {
        throw YtError.unplayable(st.str("reason") ?? text(find(st, "subreason")) ?? "This video can't be played")
    }
    let sd = r.obj("streamingData")
    let formats = sd.arr("adaptiveFormats").compactMap { f -> Format? in
        guard let f = f as? J, let url = f.str("url"), let mt = f.str("mimeType") else { return nil }
        let mime = String(mt.split(separator: ";").first ?? "")
        let codecs = mt.range(of: #"codecs="([^"]+)""#, options: .regularExpression).map { String(mt[$0].dropFirst(8).dropLast()) } ?? ""
        let track = f.obj("audioTrack")
        return Format(itag: f.int("itag") ?? 0, url: url, mime: mime, codecs: codecs, width: f.int("width") ?? 0, height: f.int("height") ?? 0,
                      fps: f.int("fps") ?? 0, bitrate: f.int("bitrate") ?? 0, size: Int64(f.str("contentLength") ?? "") ?? 0,
                      audioTrackId: track.str("id"), audioTrackName: track.str("displayName"), audioIsDefault: track.bool("audioIsDefault"))
    }
    let captions = r.obj("captions").obj("playerCaptionsTracklistRenderer").arr("captionTracks").compactMap { t -> CaptionTrack? in
        guard let t = t as? J, let url = t.str("baseUrl"), let lang = t.str("languageCode") else { return nil }
        return CaptionTrack(url: url, lang: lang, name: text(t["name"]) ?? lang, auto: t.str("kind") == "asr")
    }
    let expires = Date().addingTimeInterval(TimeInterval(sd.int("expiresInSeconds") ?? 21_000))
    return StreamInfo(
        id: d.str("videoId") ?? "", title: d.str("title") ?? "", channel: d.str("author") ?? "", channelId: d.str("channelId"),
        duration: d.int("lengthSeconds") ?? 0, description: d.str("shortDescription") ?? "", keywords: d.arr("keywords").compactMap { $0 as? String },
        hls: sd.str("hlsManifestUrl").flatMap(URL.init(string:)), formats: formats, captions: captions,
        storyboard: parseStoryboard(find(r.obj("storyboards"), "playerStoryboardSpecRenderer")?.str("spec")),
        isLive: live, isUpcoming: upcoming, thumb: image(d.obj("thumbnail")), viewCount: d.int("viewCount"), expires: expires
    )
}

/// The storyboard spec ("url|w#h#count#cols#rows#interval#name#sigh|..."): the largest level, with $L and $N filled
/// in and the sheet number left as $M.
public func parseStoryboard(_ spec: String?) -> Storyboard? {
    guard let spec else { return nil }
    let parts = spec.split(separator: "|").map(String.init)
    guard parts.count > 1 else { return nil }
    let level = parts.count - 2
    let f = parts[parts.count - 1].split(separator: "#").map(String.init)
    guard f.count >= 8, let w = Int(f[0]), let h = Int(f[1]), let n = Int(f[2]), let c = Int(f[3]), let rws = Int(f[4]), let iv = Int(f[5]) else { return nil }
    var url = parts[0].replacingOccurrences(of: "$L", with: String(level)).replacingOccurrences(of: "$N", with: f[6])
    url += (url.contains("?") ? "&" : "?") + "sigh=" + f[7]
    return Storyboard(url: url, width: w, height: h, count: n, cols: c, rows: rws, interval: iv > 0 ? iv : 1000)
}

/// Where frame `ms` sits: the sheet's URL and the frame's cell.
public func frameAt(_ sb: Storyboard, ms: Int, duration: Int) -> (url: String, col: Int, row: Int)? {
    guard sb.count > 0 else { return nil }
    let i = min(sb.count - 1, max(0, ms / sb.interval))
    let perSheet = sb.cols * sb.rows
    let sheet = i / perSheet, cell = i % perSheet
    return (sb.url.replacingOccurrences(of: "$M", with: String(sheet)), cell % sb.cols, cell / sb.cols)
}

public enum Yt {
    public static func stream(_ id: String) async throws -> StreamInfo { try parsePlayer(try await InnerTube.shared.player(id)) }
}

// ---- stream choice (pure, unit-tested) ----

/// Codecs this player decodes: H.264 everywhere; VP9/AV1 only through HLS, where AVPlayer picks itself.
public func downloadable(_ f: Format) -> Bool { f.isAudio ? f.mime == "audio/mp4" : f.codecs.hasPrefix("avc1") }

/// Heights a download can have (H.264 MP4, which AVFoundation muxes), highest first.
public func heights(_ formats: [Format]) -> [Int] {
    Array(Set(formats.filter { !$0.isAudio && downloadable($0) }.map(\.lines))).sorted(by: >)
}

/// A quality's name: "1080p60", "720p".
public func qualityLabel(_ h: Int, _ fps: Int) -> String { "\(h)p" + (fps > 30 ? "\(fps)" : "") }

/// The highest H.264 stream at or below `max` lines, else the smallest; at equal height the higher frame rate.
public func pickVideo(_ formats: [Format], max: Int) -> Format? {
    let ok = formats.filter { !$0.isAudio && downloadable($0) }
    return ok.filter { $0.lines <= max }.max { ($0.lines, $0.fps) < ($1.lines, $1.fps) } ?? ok.min { $0.lines < $1.lines }
}

public struct AudioTrack: Sendable, Hashable { public var id: String; public var name: String }

public func audioTracks(_ formats: [Format]) -> [AudioTrack] {
    var seen = Set<String>()
    return formats.compactMap { f in
        guard f.isAudio, let id = f.audioTrackId, seen.insert(id).inserted else { return nil }
        return AudioTrack(id: id, name: f.audioTrackName ?? id)
    }
}

/// The chosen track; else one in `lang` (never a described one); else the original, so AI dubs never start by
/// themselves. M4A at the highest bitrate.
public func pickAudio(_ formats: [Format], trackId: String?, lang: String = "") -> Format? {
    let ok = formats.filter { $0.isAudio && downloadable($0) }
    func language(_ f: Format) -> String? { f.audioTrackId?.split(separator: ".").first.map { String($0.split(separator: "-").first ?? "") } }
    let described = { (f: Format) in (f.audioTrackName ?? "").localizedCaseInsensitiveContains("descri") }
    var pick = ok.filter { trackId != nil && $0.audioTrackId == trackId }
    if pick.isEmpty, !lang.isEmpty {
        let inLang = ok.filter { language($0) == lang && !described($0) }
        pick = inLang.filter(\.audioIsDefault).isEmpty ? inLang : inLang.filter(\.audioIsDefault)
    }
    if pick.isEmpty { pick = ok.filter { $0.audioTrackId == nil || $0.audioIsDefault } }
    if pick.isEmpty { pick = ok }
    return pick.max { $0.bitrate < $1.bitrate }
}
