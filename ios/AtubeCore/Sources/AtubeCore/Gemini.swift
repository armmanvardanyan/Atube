import Foundation

/// The stable Flash and Flash-Lite models the key may use, newest first, Flash before Flash-Lite of the same version
/// (names change every few months): when one is busy, the next one answers.
public func flashModels(_ modelsJson: Data) throws -> [String] {
    let found: [(name: String, version: Int, lite: Bool)] = try parseJson(modelsJson).arr("models").compactMap { m in
        guard let m = m as? J, let full = m.str("name") else { return nil }
        let name = full.hasPrefix("models/") ? String(full.dropFirst(7)) : full
        guard let g = name.wholeMatch(of: /gemini-(\d+(?:\.\d+)?)-flash(-lite)?/.asciiOnlyDigits()),
              m.arr("supportedGenerationMethods").contains(where: { $0 as? String == "generateContent" }) else { return nil }
        let v = g.1.split(separator: ".").map { Int($0) ?? 0 }
        return (name, v[0] * 1000 + (v.count > 1 ? v[1] : 0), g.2 != nil)
    }
    return found.sorted { $0.version != $1.version ? $0.version > $1.version : !$0.lite && $1.lite }.map(\.name)
}

/// An error answer from Gemini. A busy one (overloaded, or the free quota of that model used up) is worth another model.
public struct GeminiError: Error, Sendable {
    public var message: String
    public var busy = false
    public init(_ message: String, busy: Bool = false) { self.message = message; self.busy = busy }
}

/// `ask` each model in turn until one answers; only busy errors move on to the next.
public func tryModels<T>(_ models: [String], ask: (String) async throws -> T) async throws -> T {
    var busy: GeminiError?
    for m in models {
        do {
            return try await ask(m)
        } catch let e as GeminiError where e.busy {
            busy = e
        }
    }
    throw busy ?? GeminiError("No Gemini model to use")
}

/// Gemini's own error message, from {"error": {"message": …}}.
public func geminiError(_ json: Data?, code: Int) -> String {
    let msg = json.flatMap { try? parseJson($0) }?.obj("error").str("message").flatMap { $0.isEmpty ? nil : $0 }
    if code == 429 { return "Gemini's free limit is used up for now" }
    if code == 503 { return "Gemini is busy right now, try again in a minute" }
    if msg?.lowercased().contains("api key not valid") == true { return "The Gemini API key isn't valid" }
    return msg ?? "Gemini answered HTTP \(code)"
}
