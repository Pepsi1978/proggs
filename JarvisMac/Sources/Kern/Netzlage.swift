import Foundation
import Network

/// Reine Einordnung einer Verbindungsstörung (wie NetzEinordnung.kt am Handy ab 1.8.1021/1.8.1022), genutzt von `Netzlage` und `log("fehler", …)`.
///
/// Nur ein echter Transportfehler (Zeitüberschreitung, Namensauflösung, Verbindungsabbruch) wird überhaupt eingeordnet. Anmelde-, Rechte-,
/// Konfigurations- und Programmfehler bleiben unangetastet Fehler mit Meldung, ebenso Störungen bei Geräten im Heimnetz (Kaffeemaschine, Lampe,
/// Tenda, Tunnel), denn die hängen nicht am Internet. Als Netzunterbrechung gilt ein Transportfehler nur mit einem Beleg aus der Netzlage;
/// sonst ist der Anbieter gestört und die Meldung bleibt.
/// Am Mac kommen Fehler meist als Text an (`localizedDescription` im Logbuch-Text, deutsch oder englisch); liegt das Fehlerobjekt vor,
/// zählen die URLError- und POSIX-Codes samt `NSUnderlyingError`-Kette und der Zielrechner aus `failingURL`.
enum NetzEinordnung {
    enum Ursache {
        /// Kein Transportfehler: Anmeldung, Rechte, Konfiguration oder Programm. Bisheriger Weg mit Meldung.
        case keinTransport
        /// Transportfehler gegen ein Gerät im Heimnetz oder im Tunnel: hat mit dem Internet nichts zu tun. Bisheriger Weg mit Meldung.
        case lokalesGeraet
        case netzFehlt
        case netzInstabil
        /// Internet nachweislich erreichbar (Probe gelungen), nur dieser Dienst nicht: echte Störung, Meldung bleibt.
        case anbieter
        /// Netz vom System gemeldet, Probe aber nicht gelaufen (Sprachgespräch): Ursache offen, Meldung bleibt, ohne etwas zu behaupten.
        case ungeprueft

        var text: String {
            switch self {
            case .keinTransport, .lokalesGeraet: return ""
            case .netzFehlt: return "Kein nutzbares Internet zum Störungszeitpunkt"
            case .netzInstabil: return "Instabile oder schwache Internetverbindung zum Störungszeitpunkt"
            case .anbieter: return "Internet zum Störungszeitpunkt erreichbar, nur dieser Dienst antwortete nicht"
            case .ungeprueft: return "Netz vom System als verbunden gemeldet, Internetprobe nicht gelaufen; Ursache offen"
            }
        }
        var netzbedingt: Bool { self == .netzFehlt || self == .netzInstabil }
    }

    /// Netzlage rund um den Störungszeitpunkt.
    /// `nutzbar`: aktives Netz mit Internet, vom System gemeldet und keine gescheiterte Probe der letzten Minute.
    /// `abbruchImFenster`: Das Netz war kurz vor oder nach der Störung unbrauchbar (Abbruch, Wechsel, Ruhezustand, Wiederverbindung).
    /// `sonde`: Ergebnis der kurzen Internetprobe an zwei unabhängige Ziele; nil = nicht geprüft.
    /// `andereGestoert`: Zahl anderer Funktionen mit Transportfehlern kurz davor oder danach.
    /// `signalSchwach`: Empfang gemessen schwach (am Mac ohne Ortungsrecht nicht messbar, darum immer false).
    struct Lage {
        var nutzbar: Bool
        var abbruchImFenster = false
        var sonde: Bool? = nil
        var andereGestoert = 0
        var signalSchwach = false
    }

    /// Ab so vielen anderen gleichzeitig gestörten Funktionen gilt die Verbindung als instabil (drei unabhängige Dienste zusammen).
    static let andereFuerInstabil = 2

    static func einordnen(text: String, ursache: Error?, lage: Lage) -> Ursache {
        guard transportfehler(text: text, ursache: ursache) else { return .keinTransport }
        if lokalesZiel(text: text, ursache: ursache) { return .lokalesGeraet }
        return einordnen(lage)
    }

    /// Transportfehler ins Internet (nicht ins Heimnetz): nur solche ordnet `Netzlage` ein.
    static func internetTransport(text: String, ursache: Error?) -> Bool {
        transportfehler(text: text, ursache: ursache) && !lokalesZiel(text: text, ursache: ursache)
    }

    /// Für einen bereits als Transportfehler ins Internet erkannten Fehler.
    static func einordnen(_ lage: Lage) -> Ursache {
        if !lage.nutzbar { return .netzFehlt }
        if lage.abbruchImFenster { return .netzInstabil }
        if lage.sonde == false { return .netzFehlt }
        if lage.signalSchwach { return .netzInstabil }
        // Die gelungene Probe schlägt die Zählung: Mehrere Funktionen können denselben ausgefallenen Anbieter treffen.
        if lage.sonde == true { return .anbieter }
        if lage.andereGestoert >= andereFuerInstabil { return .netzInstabil }
        return .ungeprueft
    }

    /// URLError-Codes, die ein Transportproblem sind (Zeitüberschreitung, Namensauflösung, keine Verbindung, Abbruch, offline, Roaming).
    static let transportCodes: Set<Int> = [
        NSURLErrorTimedOut, NSURLErrorCannotFindHost, NSURLErrorCannotConnectToHost, NSURLErrorNetworkConnectionLost,
        NSURLErrorDNSLookupFailed, NSURLErrorNotConnectedToInternet, NSURLErrorInternationalRoamingOff, NSURLErrorCallIsActive,
        NSURLErrorDataNotAllowed, NSURLErrorSecureConnectionFailed, NSURLErrorBackgroundSessionWasDisconnected,
    ]
    /// POSIX-Fehler eines Abbruchs (ECONNRESET, ETIMEDOUT, ENETUNREACH, EHOSTUNREACH, ENETDOWN, EHOSTDOWN, ECONNABORTED, ENOTCONN, EPIPE, ECONNREFUSED).
    static let transportPosix: Set<Int> = [Int(ECONNRESET), Int(ETIMEDOUT), Int(ENETUNREACH), Int(EHOSTUNREACH), Int(ENETDOWN),
                                           Int(EHOSTDOWN), Int(ECONNABORTED), Int(ENOTCONN), Int(EPIPE), Int(ECONNREFUSED)]

    /// Die Ursachenkette (`NSUnderlyingError`) ohne Schleifen, höchstens 12 Glieder.
    static func kette(_ e: Error) -> [NSError] {
        var liste: [NSError] = []
        var x: NSError? = e as NSError
        while let n = x, liste.count < 12, !liste.contains(where: { $0 === n }) {
            liste.append(n)
            x = n.userInfo[NSUnderlyingErrorKey] as? NSError
        }
        return liste
    }

    /// Typische Texte von URLSession und Netzwerk-Stack, deutsch und englisch (die Fehler stehen am Mac meist nur als Text im Logbuch).
    static let transportText = try! NSRegularExpression(pattern:
        "the request timed out|zeitüberschreitung bei der anforderung|" +
        "a server with the specified hostname could not be found|es wurde kein server mit dem angegebenen hostnamen gefunden|" +
        "could not connect to the server|verbindung zum server konnte nicht hergestellt werden|es konnte keine verbindung zum server hergestellt werden|" +
        "the network connection was lost|die netzwerkverbindung wurde unterbrochen|" +
        "the internet connection appears to be offline|die internetverbindung scheint offline zu sein|" +
        "dns lookup failed|die dns-suche ist fehlgeschlagen|" +
        "connection reset by peer|broken pipe|software caused connection abort|network is unreachable|network is down|" +
        "socket is not connected|operation timed out|nsurlerrordomain\\s*(code|error)?\\s*[=:]?\\s*-10(01|03|04|05|06|09|18|20)\\b",
        options: [.caseInsensitive])
    /// Anmelde-, Rechte- und Zertifikatsfehler zählen nie als Transportfehler.
    static let keinTransportText = try! NSRegularExpression(pattern:
        "certificate|zertifikat|trust|unauthori[sz]ed|forbidden|invalid credentials|authenticat|anmeldung|\\b(http|code|status|fehler)\\s*:?\\s*(401|403)\\b",
        options: [.caseInsensitive])

    private static func trifft(_ r: NSRegularExpression, _ t: String) -> Bool {
        r.firstMatch(in: t, range: NSRange(t.startIndex..., in: t)) != nil
    }

    /// Ist der Fehler (Objekt oder Text) ein Transportfehler? Anmelde- und Zertifikatsfehler zählen nie dazu.
    static func transportfehler(text: String, ursache: Error?) -> Bool {
        if let ursache {
            let k = kette(ursache)
            if k.contains(where: { $0.domain == NSURLErrorDomain && ($0.code <= NSURLErrorServerCertificateHasBadDate && $0.code >= NSURLErrorClientCertificateRequired
                                   || $0.code == NSURLErrorUserAuthenticationRequired || $0.code == NSURLErrorUserCancelledAuthentication) }) { return false }
            if k.contains(where: { ($0.domain == NSURLErrorDomain && transportCodes.contains($0.code))
                                   || ($0.domain == NSPOSIXErrorDomain && transportPosix.contains($0.code)) }) {
                // Ein gescheiterter TLS-Aufbau (-1200) zählt nur, wenn darunter ein Abbruch liegt, nie bei Zertifikat-Ablehnung.
                if k.contains(where: { $0.domain == NSURLErrorDomain && $0.code == NSURLErrorSecureConnectionFailed }) {
                    return k.contains(where: { ($0.domain == NSPOSIXErrorDomain && transportPosix.contains($0.code))
                                               || ($0.domain == NSURLErrorDomain && $0.code != NSURLErrorSecureConnectionFailed && transportCodes.contains($0.code)) })
                }
                return true
            }
        }
        let t = text + " " + (ursache.map { ($0 as NSError).localizedDescription } ?? "")
        if trifft(keinTransportText, t) { return false }
        return trifft(transportText, t)
    }

    static let lokal = try! NSRegularExpression(pattern:
        "(^|[^0-9.])(10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}|127\\.0\\.0\\.1)([^0-9]|$)|" +
        "localhost|\\.lan\\b|\\.local\\b|fritz\\.box|tendawifi",
        options: [.caseInsensitive])
    /// Die eigene Adresse des Geräts („… from /192.168.178.20 (port 39548)“) ist nie das Ziel.
    static let eigeneAdresse = try! NSRegularExpression(pattern: "\\bfrom\\s+/?[0-9a-fA-F:.%\\w-]+(\\s*\\(port\\s*\\d+\\))?", options: [.caseInsensitive])

    /// Ziel im Heimnetz oder Tunnel (private Adresse, .lan, .local …): im Text, in den Fehlertexten der Kette oder als Rechner der fehlgeschlagenen Adresse.
    static func lokalesZiel(text: String, ursache: Error?) -> Bool {
        var texte = [text]
        if let ursache {
            for e in kette(ursache) {
                texte.append(e.localizedDescription)
                if let u = e.userInfo[NSURLErrorFailingURLErrorKey] as? URL { texte.append(" " + (u.host ?? "") + " ") }
            }
        }
        return texte.contains { t in
            let ohne = eigeneAdresse.stringByReplacingMatches(in: t, range: NSRange(t.startIndex..., in: t), withTemplate: " ")
            return trifft(lokal, ohne)
        }
    }
}

/// Die tatsächliche Internetlage für ganz Jarvis am Mac (wie Netzlage.kt am Handy ab 1.8.1021): ob gerade nutzbares Internet da ist und
/// wie eine Verbindungsstörung einzuordnen ist, bevor sie als Jarvis-Fehler gemeldet wird.
///
/// - `nutzbar`: aktiver Netzweg laut System (`NWPathMonitor` .satisfied) und keine gescheiterte Probe der letzten Minute. Der Mac kennt
///   keine Bestätigung wie VALIDATED am Handy: Gemeldetes Netz entscheidet im Zweifel die Probe.
/// - Netzwechsel merkt sich der passive Pfad-Beobachter (kostet weder Akku noch Daten); so fallen auch kurze Abbrüche, Ruhezustand und
///   Wiederverbindungen auf.
/// - Eine kurze Probe an zwei unabhängige Ziele (Google und Cloudflare, je 204 ohne Inhalt) nur bei einem Transportfehler trotz gemeldetem
///   Netz, höchstens einmal je Minute und nie während eines Sprachgesprächs oder Diktats.
/// - `einordnen` entscheidet im Hintergrund: Netzunterbrechung (Logbuch-Art „netz“, keine Meldung) oder echte Störung (bisheriger Weg:
///   Logbuch-Fehler mit Meldung, ergänzt um die Netzlage). Ist das Netz in Ordnung, wartet die Entscheidung eine kurze Nachfrist ab, damit
///   ein schwaches Netz, das mehrere Dienste zugleich trifft, nicht als Störung eines einzelnen Anbieters gemeldet wird.
final class Netzlage: @unchecked Sendable {
    static let shared = Netzlage()
    /// So lange vor (und während der Nachfrist nach) einer Störung zählt ein Netzabbruch als ihr Grund.
    static let fenster: TimeInterval = 60
    static let nachfrist: TimeInterval = 90
    static let andereZeitraum: TimeInterval = 5 * 60
    static let sondeGilt: TimeInterval = 60
    static let sondeZeitlimit: TimeInterval = 4
    static let sonden = ["https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204"]

    private let lock = NSLock()
    private let monitor = NWPathMonitor()
    private let queue = DispatchQueue(label: "jarvis.netzlage", qos: .utility)
    private var gestartet = false
    private var pfad: NWPath?
    private var zuletztNutzbar: Bool?
    private var sondeZeit = Date.distantPast
    private var sondeOk: Bool?
    private var sondeLaeuft: Task<Bool?, Never>?
    /// Zählt jeden vom System gemeldeten Wechsel: Eine Probe, die vorher begann, gilt danach nicht mehr.
    private var generation = 0
    private var sondeGeneration = 0
    /// Läuft, solange zurückgestellte Aufgaben auf die Wiederkehr warten und das System nichts meldet.
    private var nachholPruefung: Task<Void, Never>?
    /// Wechsel der Nutzbarkeit (Zeit, nutzbar), höchstens 40.
    private var wechsel: [(Date, Bool)] = []
    /// Transportfehler je Funktion (Zeit, Funktion), höchstens 60.
    private var stoerungen: [(Date, String)] = []
    /// Zurückgestellte Aufgaben, die bei Wiederkehr des Internets nachgeholt werden.
    private var nachholen: [@Sendable () -> Void] = []

    private let sitzung: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = Netzlage.sondeZeitlimit
        c.timeoutIntervalForResource = Netzlage.sondeZeitlimit
        c.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        c.waitsForConnectivity = false
        return URLSession(configuration: c)
    }()

    var bereit: Bool { lock.lock(); defer { lock.unlock() }; return gestartet }

    func starte() {
        lock.lock()
        guard !gestartet else { lock.unlock(); return }
        gestartet = true
        lock.unlock()
        monitor.pathUpdateHandler = { [weak self] p in
            guard let self else { return }
            self.lock.lock(); self.pfad = p; self.lock.unlock()
            self.merke(p.status == .satisfied, ausSystem: true)
        }
        monitor.start(queue: queue)
    }

    /// `ausSystem`: Wechsel vom System gemeldet (dann gilt eine alte Probe nicht mehr); sonst aus einer Probe beobachtet.
    private func merke(_ nutzbar: Bool, ausSystem: Bool) {
        lock.lock()
        let erster = zuletztNutzbar == nil
        guard zuletztNutzbar != nutzbar else { lock.unlock(); return }
        zuletztNutzbar = nutzbar
        if ausSystem { sondeZeit = .distantPast; generation += 1 }
        var faellig: [@Sendable () -> Void] = []
        if !erster {
            wechsel.append((Date(), nutzbar))
            if wechsel.count > 40 { wechsel.removeFirst(wechsel.count - 40) }
        }
        if nutzbar { faellig = nachholen; nachholen = [] }
        lock.unlock()
        if !erster { log("netz", nutzbar ? "Internet wieder nutzbar" : "Internet nicht nutzbar", wo: "Netzlage", ergebnis: zustandText()) }
        for a in faellig { a() }
    }

    /// Ist gerade nutzbares Internet da? Ohne gestarteten Beobachter im Zweifel true, damit nichts grundlos liegen bleibt.
    /// Eine gescheiterte Probe der letzten Minute zählt mit: verbunden ohne Internetzugang.
    var nutzbar: Bool {
        lock.lock(); defer { lock.unlock() }
        guard gestartet, let pfad else { return true }
        if pfad.status != .satisfied { return false }
        return !(sondeOk == false && Date().timeIntervalSince(sondeZeit) < Self.sondeGilt)
    }

    /// Vor einer internetabhängigen Hintergrundaufgabe: nutzbar? Gemeldetes Netz entscheidet die Probe (nie im Sprachgespräch, dann true).
    func nutzbarGeprueft() async -> Bool {
        guard nutzbar else { return false }
        return await sonde() != false
    }

    /// Stellt eine Aufgabe zurück, bis das Internet wieder nutzbar ist (einmalig; ist es schon da, sofort).
    func beiWiederkehr(_ aktion: @escaping @Sendable () -> Void) {
        lock.lock()
        if gestartet, pfad?.status != .satisfied || (sondeOk == false && Date().timeIntervalSince(sondeZeit) < Self.sondeGilt) {
            nachholen.append(aktion)
            if nachholen.count > 20 { nachholen.removeFirst(nachholen.count - 20) }
            // Hängt es nur an einer gescheiterten Probe (Netz gemeldet), kommt kein Systemwechsel: jede Minute erneut prüfen, bis
            // das Internet wieder da ist (eine gelungene Probe holt alles nach) oder nichts mehr wartet, höchstens 6 Stunden.
            if nachholPruefung == nil {
                nachholPruefung = Task { [weak self] in
                    for _ in 0..<360 {
                        try? await Task.sleep(for: .seconds(Self.sondeGilt + 1))
                        guard let self else { return }
                        if self.lock.withLock({ self.nachholen.isEmpty }) { break }
                        if self.nutzbarLaut(pfadOnly: true) { _ = await self.sonde() }
                    }
                    self?.lock.withLock { self?.nachholPruefung = nil }
                }
            }
            lock.unlock()
            return
        }
        lock.unlock()
        aktion()
    }

    /// Nur der Netzweg laut System, ohne Probe.
    private func nutzbarLaut(pfadOnly: Bool) -> Bool {
        lock.withLock { !gestartet || pfad == nil || pfad?.status == .satisfied }
    }

    private func nachholenAusfuehren() {
        let faellig = lock.withLock { let f = nachholen; nachholen = []; return f }
        for a in faellig { a() }
    }

    /// Kurzer Zustand fürs Logbuch, ohne Adressen: Netzart, Status, letzte Probe.
    func zustandText() -> String {
        lock.lock()
        let p = pfad, ok = sondeOk, zeit = sondeZeit
        lock.unlock()
        guard let p else { return "unbekannt" }
        guard p.status == .satisfied else { return p.status == .requiresConnection ? "kein aktives Netz (Verbindung nötig)" : "kein aktives Netz" }
        let art: String
        if p.usesInterfaceType(.wifi) { art = "WLAN" }
        else if p.usesInterfaceType(.wiredEthernet) { art = "Kabel" }
        else if p.usesInterfaceType(.cellular) { art = "Mobilfunk" }
        else { art = "anderes Netz" }
        var t = art + (p.isExpensive ? " (getaktet, etwa Handy-Hotspot)" : "") + (p.isConstrained ? ", Datensparmodus" : "")
        if Date().timeIntervalSince(zeit) < Self.sondeGilt, let ok { t += ok ? ", Internetprobe gelungen" : ", Internetprobe gescheitert" }
        else { t += ", Netz gemeldet" }
        return t
    }

    /// Kurze Internetprobe an zwei unabhängige Ziele; eine Minute gemerkt, nie im Sprachgespräch oder Diktat (dann nil). Läuft nie doppelt.
    func sonde() async -> Bool? {
        let (gemerkt, aufgabe): (Bool?, Task<Bool?, Never>?) = lock.withLock {
            if Date().timeIntervalSince(sondeZeit) < Self.sondeGilt, let ok = sondeOk { return (ok, nil) }
            if let laeuft = sondeLaeuft { return (nil, laeuft) }
            let t = Task<Bool?, Never> { [weak self] in await self?.probe() ?? nil }
            sondeLaeuft = t
            sondeGeneration = generation
            return (nil, t)
        }
        if let gemerkt { return gemerkt }
        guard let aufgabe else { return nil }
        let ergebnis = await aufgabe.value
        let gueltig: Bool = lock.withLock {
            if sondeLaeuft == aufgabe { sondeLaeuft = nil }
            // Hat das System inzwischen einen Wechsel gemeldet, beschreibt das Ergebnis die alte Lage: nicht merken.
            guard sondeGeneration == generation else { return false }
            if let ergebnis { sondeOk = ergebnis; sondeZeit = Date() }
            return true
        }
        // Internet nachweislich da: zurückgestellte Aufgaben nachholen, auch ohne Systemwechsel (etwa WLAN blieb, Uplink kam zurück).
        if gueltig && ergebnis == true { nachholenAusfuehren() }
        return ergebnis
    }

    private func probe() async -> Bool? {
        let imGespraech = await MainActor.run { SprachSchleife.shared.zustand != .aus || Diktat.shared.aktiv }
        if imGespraech { return nil }
        for adresse in Self.sonden {
            guard let url = URL(string: adresse) else { continue }
            var r = URLRequest(url: url)
            r.timeoutInterval = Self.sondeZeitlimit
            if let (_, a) = try? await sitzung.data(for: r), (a as? HTTPURLResponse)?.statusCode == 204 { return true }
        }
        return false
    }

    /// Netzlage für eine Störung um `zeit`: Abbruch zwischen `zeit` − Fenster und jetzt, andere gestörte Funktionen im Umkreis.
    /// `mitZaehlung` = false: ohne andere gestörte Funktionen (vor der Probe, denn die gelungene Probe schlägt die Zählung).
    private func lage(_ funktion: String, _ zeit: Date, sonde: Bool?, mitZaehlung: Bool = true) -> NetzEinordnung.Lage {
        let jetzt = Date()
        let start = zeit.addingTimeInterval(-Self.fenster)
        let anderStart = zeit.addingTimeInterval(-Self.andereZeitraum)
        lock.lock()
        let abbruch = wechsel.contains { !$0.1 && $0.0 >= start && $0.0 <= jetzt }
        let andere = Set(stoerungen.filter { $0.1 != funktion && $0.0 >= anderStart && $0.0 <= jetzt }.map(\.1)).count
        lock.unlock()
        return NetzEinordnung.Lage(nutzbar: nutzbar, abbruchImFenster: abbruch, sonde: sonde, andereGestoert: mitZaehlung ? andere : 0, signalSchwach: false)
    }

    private func frischeSonde() -> Bool? {
        lock.lock(); defer { lock.unlock() }
        return Date().timeIntervalSince(sondeZeit) < Self.sondeGilt ? sondeOk : nil
    }

    /// Ordnet einen Transportfehler ins Internet ein. Netzbedingt: Logbuch-Eintrag der Art „netz“ ohne Meldung.
    /// Sonst über `weiter` der bisherige Fehlerweg, ergänzt um die Netzlage („Netzlage: …“).
    func einordnen(_ text: String, funktion: String, fehler: String?, zeit: Date, weiter: @escaping @Sendable (String) -> Void) {
        lock.withLock {
            stoerungen.append((zeit, funktion))
            if stoerungen.count > 60 { stoerungen.removeFirst(stoerungen.count - 60) }
        }
        let zustand = zustandText()
        Task.detached(priority: .utility) { [self] in
            // Erst ohne Zählung: Kein Netz, Abbruch oder eine frische gescheiterte Probe entscheiden sofort. Sonst entscheidet die Probe;
            // die Zahl anderer gestörter Funktionen zählt nur, wenn keine Probe laufen durfte (Sprachgespräch).
            var ursache = NetzEinordnung.einordnen(lage(funktion, zeit, sonde: frischeSonde() == false ? false : nil, mitZaehlung: false))
            if !ursache.netzbedingt { ursache = NetzEinordnung.einordnen(lage(funktion, zeit, sonde: await sonde())) }
            if ursache.netzbedingt { return abschliessen(text, fehler: fehler, zeit: zeit, ursache: ursache, zustand: zustand, weiter: weiter) }
            // Netz sieht gut aus: kurze Nachfrist, ob andere Dienste mitbetroffen sind oder das Netz doch wegbricht. Vorläufiger
            // Eintrag sofort, damit die Störung auch bei einem Beenden in der Nachfrist im Logbuch steht.
            log("netz", "Verbindungsstörung, Einordnung folgt (Netzunterbrechung oder Fehler): \(text)", wo: "Netzlage", ergebnis: String((fehler ?? text).prefix(300)) + " (\(zustand))", zeit: zeit)
            try? await Task.sleep(for: .seconds(Self.nachfrist))
            let spaeter: Bool? = if let s = frischeSonde() { s } else { await sonde() }
            abschliessen(text, fehler: fehler, zeit: zeit, ursache: NetzEinordnung.einordnen(lage(funktion, zeit, sonde: spaeter)), zustand: zustand, weiter: weiter)
        }
    }

    private func abschliessen(_ text: String, fehler: String?, zeit: Date, ursache: NetzEinordnung.Ursache, zustand: String, weiter: (String) -> Void) {
        let netzText = "Netzlage: \(ursache.text) (\(zustand))"
        if ursache.netzbedingt {
            log("netz", "Netzunterbrechung: \(text)", wo: "Netzlage", ergebnis: [netzText, fehler].compactMap { $0 }.joined(separator: " | "), zeit: zeit)
        } else {
            weiter(netzText)
        }
    }

    /// Wie `log("fehler", …)`, aber die Mitteilung baut der Aufrufer selbst (`melde` mit dem Netzlage-Zusatz, etwa mit Vorrang und Stimme).
    /// Ein Transportfehler ins Internet wird vorher eingeordnet: Netzunterbrechung = nur Logbuch, sonst `melde`.
    /// `zeit`: Zeitpunkt des Fehlers; der Aufrufer reicht ihn an `FehlerMelder.melde` weiter (auch nach der Nachfrist).
    static func meldeEingeordnet(_ text: String, ursache: Error?, zeit: Date, melde: @escaping @Sendable (String) -> Void) {
        let fehlerText = ursache.map { ($0 as NSError).localizedDescription }
        guard shared.bereit, NetzEinordnung.internetTransport(text: text + " " + (fehlerText ?? ""), ursache: ursache) else { melde(""); return }
        shared.einordnen(text, funktion: FehlerMelder.funktion(text), fehler: fehlerText, zeit: zeit, weiter: melde)
    }
}
