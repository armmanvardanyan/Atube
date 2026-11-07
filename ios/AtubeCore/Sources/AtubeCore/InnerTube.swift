import Foundation

public let YT_ORIGIN = "https://www.youtube.com"
public let BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
/// Google's own sign-in page, which sends the browser back to youtube.com once signed in.
public let SIGN_IN_URL = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"

/// InnerTube clients, values from NewPipeExtractor v0.26.5 (`ClientsConstants`), as Android Atube sends them.
enum Client {
    static let webVersion = "2.20260120.01.00"
    static let visionVersion = "1.02"
    static let visionUA = "com.google.visionos.youtube/1.02(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; US)"
}

/// The language and country YouTube answers in: the app's language, the phone's country.
public struct Locale_: Sendable {
    public var hl: String
    public var gl: String
    public init(hl: String, gl: String) { self.hl = hl; self.gl = gl.isEmpty ? "US" : gl }
}

/**
 youtube.com's own API. Public calls carry no cookies; `account` adds the signed-in session's headers (the app's
 Session reads them from the WKWebView's cookie store) only for calls made as the account.
 */
public final class InnerTube: @unchecked Sendable {
    public static let shared = InnerTube()

    public var locale = Locale_(hl: "en", gl: Locale.current.region?.identifier ?? "US")
    /// The session's headers for one call, nil when signed out. Set by the app.
    public var account: (@Sendable () async -> [String: String]?)?
    /// Called when YouTube says the session died (`loggedOut`).
    public var onSignedOut: (@Sendable () async -> Void)?

    let http: URLSession = {
        let c = URLSessionConfiguration.default
        c.httpCookieStorage = nil // never cookies by itself: only `account` adds them
        c.httpShouldSetCookies = false
        c.timeoutIntervalForRequest = 30
        return URLSession(configuration: c)
    }()

    func webContext() -> J {
        ["client": [
            "clientName": "WEB", "clientVersion": Client.webVersion, "hl": locale.hl, "gl": locale.gl,
            "platform": "DESKTOP", "originalUrl": YT_ORIGIN, "utcOffsetMinutes": TimeZone.current.secondsFromGMT() / 60,
        ] as J, "request": ["useSsl": true, "internalExperimentFlags": [Any]()] as J, "user": ["lockedSafetyMode": false]]
    }

    /// A call to `youtubei/v1/<endpoint>` as the WEB client, like the website.
    func request(_ endpoint: String, _ body: J, context: J? = nil, headers: [String: String] = [:], ua: String = BROWSER_UA) throws -> URLRequest {
        var r = URLRequest(url: URL(string: "\(YT_ORIGIN)/youtubei/v1/\(endpoint)?prettyPrint=false")!)
        r.httpMethod = "POST"
        var b = body
        b["context"] = context ?? webContext()
        r.httpBody = try JSONSerialization.data(withJSONObject: b)
        let all = ["Content-Type": "application/json", "User-Agent": ua, "X-YouTube-Client-Name": "1",
                   "X-YouTube-Client-Version": Client.webVersion, "Origin": YT_ORIGIN, "Referer": YT_ORIGIN + "/"]
            .merging(headers) { $1 }
        for (k, v) in all { r.setValue(v, forHTTPHeaderField: k) }
        return r
    }

    func send(_ r: URLRequest) async throws -> J {
        let (data, resp) = try await http.data(for: r)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        if code == 429 { throw YtError.rateLimited }
        guard (200..<300).contains(code) else { throw YtError.http(code) }
        return try parseJson(data)
    }

    /// youtube.com's API without the session's cookies: watch pages, channel pages, search.
    public func publicJson(_ endpoint: String, _ body: J) async throws -> J {
        try await send(request(endpoint, body))
    }

    /// One call as the account. Throws `signedOut` without a session, or when YouTube ended it.
    public func post(_ endpoint: String, _ body: J = [:]) async throws -> J {
        guard let headers = await account?() else {
            await onSignedOut?()
            throw YtError.signedOut
        }
        let json = try await send(request(endpoint, body, headers: headers))
        if json.obj("responseContext").obj("mainAppWebResponseContext").bool("loggedOut") {
            await onSignedOut?()
            throw YtError.signedOut
        }
        return json
    }

    /// As the account when signed in, else public (comments: the account's pages carry its reply/edit tokens).
    public func maybeAccount(_ endpoint: String, _ body: J) async throws -> J {
        if let headers = await account?() { return try await send(request(endpoint, body, headers: headers)) }
        return try await publicJson(endpoint, body)
    }

    /// The visionOS player: an HLS manifest (144p–4K) and direct adaptive URLs, no signature cipher, no PoToken
    /// (measured 2026-11-02). Never with cookies: playback stays anonymous.
    public func player(_ videoId: String) async throws -> J {
        let ctx: J = ["client": [
            "clientName": "VISIONOS", "clientVersion": Client.visionVersion, "deviceMake": "Apple",
            "deviceModel": "RealityDevice14,1", "osName": "visionOS", "osVersion": "25.6.0.23O471",
            "hl": locale.hl, "gl": locale.gl, "utcOffsetMinutes": TimeZone.current.secondsFromGMT() / 60,
        ] as J]
        let body: J = ["videoId": videoId, "contentCheckOk": true, "racyCheckOk": true]
        var r = try request("player", body, context: ctx, headers: ["X-YouTube-Client-Name": "101", "X-YouTube-Client-Version": Client.visionVersion], ua: Client.visionUA)
        r.setValue(nil, forHTTPHeaderField: "Origin")
        return try await send(r)
    }

    /// A plain GET (feeds, captions, SponsorBlock...), with no cookies.
    public func get(_ url: URL, headers: [String: String] = [:]) async throws -> Data {
        var r = URLRequest(url: url)
        r.setValue(BROWSER_UA, forHTTPHeaderField: "User-Agent")
        for (k, v) in headers { r.setValue(v, forHTTPHeaderField: k) }
        let (data, resp) = try await http.data(for: r)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        if code == 429 { throw YtError.rateLimited }
        guard (200..<300).contains(code) else { throw YtError.http(code) }
        return data
    }
}

/// A list page: its items and the next page's token.
public struct Chunk<T: Sendable>: Sendable {
    public var items: [T]
    public var next: String?
    public init(_ items: [T], _ next: String?) { self.items = items; self.next = next }
}

/// First page, then each next page by its token; the app's Paged drives it.
public struct Pages<T: Sendable>: Sendable {
    public let first: @Sendable () async throws -> Chunk<T>
    public let more: @Sendable (String) async throws -> Chunk<T>
    public init(first: @escaping @Sendable () async throws -> Chunk<T>, more: @escaping @Sendable (String) async throws -> Chunk<T>) {
        self.first = first; self.more = more
    }

    public func filter(_ keep: @escaping @Sendable (T) -> Bool) -> Pages<T> {
        let f = first, m = more
        return Pages(first: { let c = try await f(); return Chunk(c.items.filter(keep), c.next) },
                     more: { let c = try await m($0); return Chunk(c.items.filter(keep), c.next) })
    }
}

/// A list's items page by page, up to `limit` (Download all, Download newest...).
public func collect<T>(_ pages: Pages<T>, _ limit: Int) async throws -> [T] {
    var c = try await pages.first()
    var out = c.items
    while out.count < limit, let n = c.next {
        c = try await pages.more(n)
        out += c.items
    }
    return Array(out.prefix(limit))
}
