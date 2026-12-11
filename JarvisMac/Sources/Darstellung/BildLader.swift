import AppKit
import Foundation

/// Lädt Bilder des dynamischen Antwortdesigns: nur https, nur image/…, höchstens 8 MB, verkleinert auf Anzeigegröße.
/// Ein Download läuft je Adresse nur einmal; das Ergebnis bleibt im Speicher. Dauerhafte Fehler (4xx, kein Bild) merkt er sich,
/// Netzfehler nur zwei Minuten. Weiterleitungen folgt er höchstens dreimal und nur zu https auf öffentlichen Hosts, und kein Name,
/// der auf eine Adresse im Heim-, VPN- oder Mobilfunknetz zeigt, wird angefragt.
@MainActor
final class BildLader {
    static let shared = BildLader()
    private nonisolated static let maxBytes = 8 * 1024 * 1024
    /// Längste Seite nach dem Verkleinern; Karten sind höchstens rund 400 pt breit.
    private nonisolated static let zielPx: CGFloat = 900
    private static let netzfehlerSek: TimeInterval = 120

    enum Stand { case laedt, fertig(NSImage), fehler }

    private let speicher: NSCache<NSString, NSImage> = { let c = NSCache<NSString, NSImage>(); c.totalCostLimit = 32 * 1024 * 1024; return c }()
    /// Adresse → bis wann sie als gescheitert gilt (distantFuture = dauerhaft).
    private var gescheitert: [String: Date] = [:]
    private var laufend: [String: Task<(NSImage?, Bool), Never>] = [:]

    /// Sofort bekannter Stand, ohne zu laden (für das erste Zeichnen).
    func stand(_ url: String) -> Stand {
        if let b = speicher.object(forKey: url as NSString) { return .fertig(b) }
        if let bis = gescheitert[url], bis > Date() { return .fehler }
        return .laedt
    }

    func laden(_ url: String) async -> Stand {
        if case .laedt = stand(url) {} else { return stand(url) }
        let auftrag = laufend[url] ?? Task.detached(priority: .utility) { await Self.holen(url) }
        laufend[url] = auftrag
        let (bild, dauerhaft) = await auftrag.value
        laufend[url] = nil
        if let bild {
            speicher.setObject(bild, forKey: url as NSString, cost: Int(bild.size.width * bild.size.height * 4))
            gescheitert[url] = nil
            return .fertig(bild)
        }
        gescheitert[url] = dauerhaft ? .distantFuture : Date().addingTimeInterval(Self.netzfehlerSek)
        return .fehler
    }

    /// Prüft jeden Sprung selbst: höchstens drei Weiterleitungen, jede nur zu https auf einem öffentlichen Host.
    private final class Weiterleitung: NSObject, URLSessionTaskDelegate {
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest) async -> URLRequest? { nil }
    }
    /// Merkt sich je Abruf die Adresse, mit der URLSession tatsächlich verbunden war (gegen DNS-Rebinding zwischen Prüfung und Abruf).
    private final class Verbindung: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
        private let lock = NSLock()
        private var adresse: String?
        var entfernt: String? { lock.withLock { adresse } }
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest) async -> URLRequest? { nil }
        func urlSession(_ session: URLSession, task: URLSessionTask, didFinishCollecting metrics: URLSessionTaskMetrics) {
            let a = metrics.transactionMetrics.last { $0.remoteAddress != nil }?.remoteAddress
            lock.withLock { adresse = a }
        }
    }
    private nonisolated static let sitzung: URLSession = {
        let k = URLSessionConfiguration.ephemeral
        k.timeoutIntervalForRequest = 12
        k.timeoutIntervalForResource = 20
        k.httpCookieStorage = nil
        k.urlCache = nil
        return URLSession(configuration: k, delegate: Weiterleitung(), delegateQueue: nil)
    }()

    /// (Bild, dauerhaft gescheitert?)
    private nonisolated static func holen(_ url: String) async -> (NSImage?, Bool) {
        var ziel = url
        for _ in 0..<4 {
            guard let u = URL(string: ziel), u.scheme?.lowercased() == "https", let host = u.host, A2uiLayout.oeffentlich(host) else { return (nil, true) }
            guard await nurOeffentlich(host) else { return (nil, true) }
            var req = URLRequest(url: u)
            req.setValue("image/*", forHTTPHeaderField: "Accept")
            let bytes: URLSession.AsyncBytes, antwort: URLResponse
            // Nur https mit Zertifikatsprüfung: Zeigt der Name nach der Prüfung (DNS-Rebinding) auf ein Gerät im Heimnetz, scheitert
            // schon der TLS-Handschlag, bevor eine HTTP-Anfrage dort ankommt. Zusätzlich wird die tatsächlich verbundene Adresse geprüft.
            let verbindung = Verbindung()
            do { (bytes, antwort) = try await sitzung.bytes(for: req, delegate: verbindung) } catch { return (nil, false) }
            guard let http = antwort as? HTTPURLResponse else { return (nil, true) }
            if (300..<400).contains(http.statusCode) {
                guard let ort = http.value(forHTTPHeaderField: "Location"), let neu = URL(string: ort, relativeTo: u)?.absoluteURL else { return (nil, true) }
                ziel = neu.absoluteString
                continue
            }
            if http.statusCode >= 500 { return (nil, false) }
            guard (200..<300).contains(http.statusCode), (http.mimeType ?? "").hasPrefix("image/") else { return (nil, true) }
            if http.expectedContentLength > Int64(maxBytes) { return (nil, true) }
            var daten = Data()
            do {
                for try await b in bytes {
                    daten.append(b)
                    if daten.count > maxBytes { return (nil, true) }
                }
            } catch { return (nil, false) }
            if let ip = verbindung.entfernt, !adresseOeffentlich(ip) { return (nil, true) }
            return (verkleinert(daten), true)
        }
        return (nil, true)
    }

    /// Löst den Namen auf und lehnt ihn ab, sobald eine Adresse aus Loopback, privaten, link-lokalen, CGNAT- (100.64/10) oder ULA-Netzen (fc00::/7) dabei ist.
    private nonisolated static func nurOeffentlich(_ host: String) async -> Bool {
        await Task.detached(priority: .utility) { () -> Bool in
            var hinweis = addrinfo(ai_flags: 0, ai_family: AF_UNSPEC, ai_socktype: SOCK_STREAM, ai_protocol: 0, ai_addrlen: 0, ai_canonname: nil, ai_addr: nil, ai_next: nil)
            var liste: UnsafeMutablePointer<addrinfo>?
            guard getaddrinfo(host, nil, &hinweis, &liste) == 0, let start = liste else { return false }
            defer { freeaddrinfo(liste) }
            var p: UnsafeMutablePointer<addrinfo>? = start
            var gefunden = false
            while let a = p {
                if let sa = a.pointee.ai_addr {
                    if a.pointee.ai_family == AF_INET {
                        let v4 = sa.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr.s_addr }
                        if !v4Oeffentlich(withUnsafeBytes(of: v4) { Array($0) }) { return false }
                        gefunden = true
                    } else if a.pointee.ai_family == AF_INET6 {
                        let v6 = sa.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) { $0.pointee.sin6_addr }
                        if !v6Oeffentlich(withUnsafeBytes(of: v6) { Array($0) }) { return false }
                        gefunden = true
                    }
                }
                p = a.pointee.ai_next
            }
            return gefunden
        }.value
    }

    /// Keine Adressen aus Loopback, privaten, link-lokalen, CGNAT- (100.64/10), IETF- (192.0.0/24), Benchmark- (198.18/15) oder Multicast-Netzen.
    private nonisolated static func v4Oeffentlich(_ b: [UInt8]) -> Bool {
        guard b.count == 4 else { return false }
        let privat = b[0] == 0 || b[0] == 10 || b[0] == 127 || (b[0] == 169 && b[1] == 254) || (b[0] == 172 && (b[1] & 0xF0) == 16)
            || (b[0] == 192 && b[1] == 168) || (b[0] == 100 && (b[1] & 0xC0) == 64) || (b[0] == 192 && b[1] == 0 && b[2] == 0)
            || (b[0] == 198 && (b[1] & 0xFE) == 18) || b[0] >= 224
        return !privat
    }

    /// Keine Loopback-, unbestimmten, ULA- (fc00::/7), link-lokalen oder Multicast-Adressen; eingebettete IPv4-Adressen (::ffff:0:0/96,
    /// NAT64 64:ff9b::/96, 6to4 2002::/16) zählen nach ihrer IPv4-Adresse.
    private nonisolated static func v6Oeffentlich(_ b: [UInt8]) -> Bool {
        guard b.count == 16 else { return false }
        if b[0..<15].allSatisfy({ $0 == 0 }) { return false }   // :: und ::1
        if b[0..<10].allSatisfy({ $0 == 0 }) && b[10] == 0xFF && b[11] == 0xFF { return v4Oeffentlich(Array(b[12..<16])) }
        if b[0] == 0x00 && b[1] == 0x64 && b[2] == 0xFF && b[3] == 0x9B && b[4..<12].allSatisfy({ $0 == 0 }) { return v4Oeffentlich(Array(b[12..<16])) }
        if b[0] == 0x20 && b[1] == 0x02 { return v4Oeffentlich(Array(b[2..<6])) }
        return !((b[0] & 0xFE) == 0xFC || (b[0] == 0xFE && (b[1] & 0xC0) == 0x80) || b[0] == 0xFF)
    }

    /// Eine Adresse als Text (aus den Verbindungsdaten), etwa „1.2.3.4“ oder „2001:db8::1“.
    private nonisolated static func adresseOeffentlich(_ text: String) -> Bool {
        let t = text.split(separator: "%").first.map(String.init) ?? text
        var v4 = in_addr()
        if inet_pton(AF_INET, t, &v4) == 1 { return v4Oeffentlich(withUnsafeBytes(of: v4) { Array($0) }) }
        var v6 = in6_addr()
        if inet_pton(AF_INET6, t, &v6) == 1 { return v6Oeffentlich(withUnsafeBytes(of: v6) { Array($0) }) }
        return false
    }

    private nonisolated static func verkleinert(_ daten: Data) -> NSImage? {
        guard let quelle = CGImageSourceCreateWithData(daten as CFData, nil) else { return nil }
        let optionen: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
                                         kCGImageSourceThumbnailMaxPixelSize: zielPx]
        guard let cg = CGImageSourceCreateThumbnailAtIndex(quelle, 0, optionen as CFDictionary) else { return nil }
        return NSImage(cgImage: cg, size: NSSize(width: cg.width, height: cg.height))
    }
}
