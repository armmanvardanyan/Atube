import Foundation

/// The artist and song a music video's title names, the way LRCLIB knows them: "Artist - Song (Official Video)" →
/// ("Artist", "Song"). Without a dash the channel is the artist ("Artist - Topic", "Artist VEVO"). Nil when unclear.
public func songOf(_ title: String, _ uploader: String?) -> (artist: String, song: String)? {
    let clean = title
        .replacing(/\s*[(\[][^)\]]*\b(official|lyrics?|audio|video|visuali[sz]er|hd|hq|4k|remaster(ed)?|live|mv)\b[^)\]]*[)\]]/.ignoresCase(), with: "")
        .replacing(/\s+(ft|feat)\.?\s.*$/.ignoresCase(), with: "")
        .replacing(/["“”]/, with: "")
        .trimmingCharacters(in: .whitespacesAndNewlines)
    let parts = clean.split(separator: /\s+[-–—]\s+/, maxSplits: 1, omittingEmptySubsequences: false)
    let channel = uploader?
        .replacing(/\s*-\s*Topic$/, with: "")
        .replacing(/\s*VEVO$/.ignoresCase(), with: "")
        .trimmingCharacters(in: .whitespacesAndNewlines)
    let artist: String, song: String
    if parts.count == 2 {
        artist = parts[0].trimmingCharacters(in: .whitespacesAndNewlines)
        song = parts[1].trimmingCharacters(in: .whitespacesAndNewlines)
    } else if let channel {
        (artist, song) = (channel, clean)
    } else {
        return nil
    }
    return artist.isEmpty || song.isEmpty ? nil : (artist, song)
}

/// LRC lyrics as timed lines: "[01:02.34] words" (a line can carry several times, for a repeated chorus), shifted by
/// an "[offset:ms]" tag (+ shows them sooner). Each line lasts until the next one; empty lines (pauses) end the one
/// before but aren't shown.
public func parseLrc(_ lrc: String) -> [Cue] {
    let offset = lrc.firstMatch(of: /\[offset:\s*([+-]?\d+)\s*\]/.ignoresCase().asciiOnlyDigits()).flatMap { Int($0.1) } ?? 0
    let stamp = /\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?\]/.asciiOnlyDigits()
    var timed: [(ms: Int, text: String)] = []
    for line in lrc.split(whereSeparator: \.isNewline) {
        let stamps = line.matches(of: stamp)
        guard let last = stamps.last else { continue }
        let text = line[last.range.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
        for m in stamps {
            let frac = String(m.3 ?? "").padding(toLength: 3, withPad: "0", startingAt: 0)
            let ms = (Int(m.1) ?? 0) * 60_000 + (Int(m.2) ?? 0) * 1000 + (Int(frac) ?? 0)
            timed.append((max(0, ms - offset), text))
        }
    }
    let sorted = timed.enumerated().sorted { ($0.element.ms, $0.offset) < ($1.element.ms, $1.offset) }.map(\.element)
    return sorted.indices.compactMap { i in
        let (start, text) = sorted[i]
        guard !text.isEmpty else { return nil }
        return Cue(startMs: start, endMs: i + 1 < sorted.count ? sorted[i + 1].ms : start + 5000, text: text)
    }
}

/// LRCLIB takes anyone's uploads, and some are junk (2026-10-26, Rick Astley's exact match: "[00:00.00]probe"); real lyrics have a few lines.
public func realLyrics(_ text: String?) -> Bool {
    (text ?? "").split(whereSeparator: \.isNewline).filter { !$0.allSatisfy(\.isWhitespace) }.count >= 5
}
