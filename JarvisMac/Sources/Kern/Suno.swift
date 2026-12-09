import AppKit
import CryptoKit
import Foundation
import Network
import Observation

/// Was von der Suno-Anmeldung gespeichert bleibt: nur verschlüsselt im Tresor („suno“), nie im Gedächtnis oder Klartext.
struct SunoZugang: Codable {
    var clientId: String?
    var clientRuecksprung: String?
    var access: String?
    var refresh: String?
    var ablauf: Date?
    var scope: String?
    var seit: Date?
}

/// Für die Oberfläche: Stand der Suno-Verbindung (wie SunoKonto.stand/anmeldungLaeuft/meldung am Handy).
@MainActor @Observable final class SunoAnzeige {
    static let shared = SunoAnzeige()
    var verbunden = false
    var anmeldungLaeuft = false
    var meldung: String?
    var scopes = ""
    var seit: Date?
    var liste: SunoMcp.Liste?

    @ObservationIgnored private var ablaufWecker: Task<Void, Never>?

    func auffrischen() {
        Task {
            let (z, istVerbunden) = await SunoKonto.shared.stand()
            let l = await SunoMcp.shared.liste()
            verbunden = istVerbunden
            // Ohne Refresh-Token endet die Verbindung mit dem Zugangstoken: dann neu anzeigen.
            ablaufWecker?.cancel()
            if istVerbunden, z.refresh == nil, let ablauf = z.ablauf {
                // Die Anzeige ist ein dauerhaftes Einzelstück (shared): starke Bindung ist hier unbedenklich.
                ablaufWecker = Task {
                    try? await Task.sleep(for: .seconds(max(1, ablauf.timeIntervalSinceNow + 1)))
                    if !Task.isCancelled { self.auffrischen() }
                }
            }
            scopes = z.scope ?? ""
            seit = z.seit
            liste = l
        }
    }

    func anmeldungStarten() {
        guard !anmeldungLaeuft else { return }
        meldung = "Die Suno-Anmeldung ist im Browser geöffnet. Melde dich dort an und erlaube Jarvis den Zugriff (höchstens fünf Minuten)."
        anmeldungLaeuft = true
        Task {
            let grund = await SunoKonto.shared.anmelden()
            anmeldungLaeuft = false
            if let grund { meldung = grund } else { meldung = "Suno ist verbunden. \(await SunoMcp.shared.beschreibung())." }
            auffrischen()
        }
    }

    func aktualisierenStarten() {
        meldung = "Lese das Werkzeugangebot bei Suno …"
        Task {
            do { meldung = "Aktuell: \(try await SunoMcp.shared.werkzeugeAktualisieren().werkzeuge.count) Suno-Werkzeuge." }
            catch { meldung = (error as? LocalizedError)?.errorDescription ?? "Das Werkzeugangebot ließ sich nicht lesen." }
            auffrischen()
        }
    }

    func anmeldungAbbrechen() {
        Task { await SunoKonto.shared.anmeldungAbbrechen() }
    }

    func trennenStarten() {
        Task {
            let widerrufen = await SunoKonto.shared.trennen()
            meldung = widerrufen ? "Suno ist getrennt. Jarvis hat die Anmeldung bei Suno widerrufen und auf diesem Mac gelöscht."
                : "Suno ist auf diesem Mac getrennt und die Anmeldung gelöscht. Den Widerruf bei Suno konnte Jarvis nicht bestätigen (Netz oder Suno nicht erreichbar)."
            auffrischen()
        }
    }
}

/// Franks Suno-Konto am offiziellen Suno-MCP (`https://api.suno.com/mcp`, Beta seit 28.10.2026), wie SunoKonto.kt am Handy (1.8.1025).
///
/// Anmeldung nach OAuth 2.1 für native Apps (RFC 8252): Jarvis registriert sich einmal selbst als öffentlicher Client
/// (Dynamic Client Registration, kein Geheimnis), öffnet die Suno-Anmeldung im Browser und nimmt den Code über eine
/// Loopback-Adresse an (`http://127.0.0.1:<PORT>/callback`). Suno lehnt eigene App-Schemata als Rücksprung ab, Loopback nimmt es an.
/// Die Registrierung geschieht bei jeder Anmeldung frisch: Ein von Suno abgeräumter alter Client führte sonst ins Leere.
/// Code-Tausch mit PKCE (S256), Erneuerung über das Refresh-Token (`offline_access`). Eigene Anmeldung nur für diesen Mac: Das Handy bleibt
/// unabhängig verbunden. Alle Schlüssel liegen nur verschlüsselt im Tresor dieses Macs.
actor SunoKonto {
    static let shared = SunoKonto()
    static let mcpURL = "https://api.suno.com/mcp"
    private static let authBasis = "https://studio-api-prod.suno.com/api/v2/external/oauth"
    private static let authorize = "\(authBasis)/authorize/"
    private static let tokenAdresse = "\(authBasis)/token/"
    private static let registrierung = "\(authBasis)/register/"
    private static let widerruf = "\(authBasis)/revoke_token/"
    /// Fester Loopback-Port: Die Rücksprungadresse ist bei Suno genau so registriert.
    static let port: UInt16 = 38_765
    static let ruecksprung = "http://127.0.0.1:\(port)/callback"
    /// Alle Berechtigungen, die der Suno-MCP laut seinen öffentlichen Metadaten anbietet: Jarvis soll alles können, was das Konto darf.
    static let scopes = "api:v0 credits:spend download library:read library:search library:write offline_access profile:read"
    private static let anmeldeZeit: TimeInterval = 5 * 60
    private static let tresorName = "suno"

    nonisolated static let sitzung: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 180
        c.timeoutIntervalForResource = 600
        return URLSession(configuration: c)
    }()

    private(set) var zugang: SunoZugang

    init() {
        zugang = Tresor.lade(SunoZugang.self, name: Self.tresorName, klartext: Pfade.unterstuetzung.appendingPathComponent("suno-alt.json")) ?? SunoZugang()
    }

    /// Verbunden = erneuerbar (Refresh-Token) oder ein noch gültiges Zugangstoken.
    var verbunden: Bool { zugang.refresh != nil || (zugang.access != nil && (zugang.ablauf ?? .distantPast) > Date()) }

    /// Zugang und Verbindungsstand aus einem Zustand (für die Oberfläche).
    func stand() -> (SunoZugang, Bool) { (zugang, verbunden) }

    private func sichern() {
        Tresor.sichere(zugang, name: Self.tresorName)
        Task { @MainActor in SunoAnzeige.shared.auffrischen() }
    }

    struct Fehler: LocalizedError {
        let text: String
        var errorDescription: String? { text }
    }

    /// Nicht oder nicht mehr verbunden: Frank muss sich (neu) anmelden.
    struct NichtVerbunden: LocalizedError {
        let text: String
        var errorDescription: String? { "\(text) Frank kann Suno in Jarvis unter Einstellungen → Konten und APIs, Bereich Suno verbinden." }
    }

    private struct TokenFehler: LocalizedError {
        let ungueltig: Bool
        /// Suno kennt die registrierte Anwendung nicht mehr: Beim nächsten Anmelden neu registrieren.
        var clientUngueltig = false
        let text: String
        var errorDescription: String? { text }
    }

    // MARK: Anmeldung

    private var anmeldungLaeuft = false
    private var empfaenger: SunoRuecksprung?
    /// Zählt jedes Trennen: Eine Erneuerung, die vorher begann, speichert danach nichts mehr.
    private var generation = 0

    /// Bricht eine laufende Anmeldung im Browser ab (der Empfänger gibt den Port sofort frei).
    func anmeldungAbbrechen() { empfaenger?.abbrechen() }

    /// Ganze Anmeldung: Client registrieren, Browser öffnen, auf den Rücksprung warten, Code tauschen.
    /// Gibt nil zurück, wenn es geklappt hat, sonst den Grund in einem Satz.
    func anmelden() async -> String? {
        guard !anmeldungLaeuft else { return "Die Suno-Anmeldung läuft schon im Browser." }
        anmeldungLaeuft = true
        defer { anmeldungLaeuft = false }
        do {
            // Bei jeder Anmeldung frisch registrieren: Ein von Suno abgeräumter alter Client führte sonst ins Leere.
            let clientId = try await clientRegistrieren()
            let verifier = Self.zufall(48)
            let challenge = Self.b64(Data(SHA256.hash(data: Data(verifier.utf8))))
            let zustand = Self.zufall(24)
            var k = URLComponents(string: Self.authorize)!
            k.queryItems = [
                URLQueryItem(name: "response_type", value: "code"), URLQueryItem(name: "client_id", value: clientId),
                URLQueryItem(name: "redirect_uri", value: Self.ruecksprung), URLQueryItem(name: "scope", value: Self.scopes),
                URLQueryItem(name: "state", value: zustand), URLQueryItem(name: "code_challenge", value: challenge),
                URLQueryItem(name: "code_challenge_method", value: "S256"), URLQueryItem(name: "resource", value: Self.mcpURL),
            ]
            guard let adresse = k.url else { return "Die Suno-Anmeldeadresse ließ sich nicht bilden." }
            // Erst lauschen, dann den Browser öffnen: Sonst könnte ein schneller Rücksprung (schon angemeldet) ins Leere gehen.
            let e = SunoRuecksprung(zustand: zustand)
            try await e.starten()
            empfaenger = e
            defer { e.beenden(); empfaenger = nil }
            await MainActor.run { _ = NSWorkspace.shared.open(adresse) }
            let code = try await e.warte(frist: Self.anmeldeZeit)
            try await codeTauschen(clientId: clientId, code: code, verifier: verifier)
            log("werkzeug", "Suno: Konto verbunden (Berechtigungen: \(zugang.scope ?? ""))", wo: "Suno")
            // Neue Anmeldung, neue Sitzung; gleich danach das tatsächliche Werkzeugangebot holen: erst dann weiß Jarvis, was dieses Konto kann.
            await SunoMcp.shared.sitzungZuruecksetzen()
            do { _ = try await SunoMcp.shared.werkzeugeAktualisieren() }
            catch { log("fehler", "Suno Werkzeugliste: \(error.localizedDescription)", wo: "Suno", ursache: error) }
            await MainActor.run { NSApp.activate() }
            return nil
        } catch let f as SunoRuecksprung.Fehler {
            switch f {
            case .belegt: return "Der Anmelde-Empfänger auf diesem Mac ist belegt (Port \(Self.port)). Bitte gleich noch einmal versuchen."
            case .zeit: return "Die Suno-Anmeldung wurde nicht innerhalb von fünf Minuten abgeschlossen."
            case .abgelehnt(let grund): return "Suno hat die Anmeldung abgelehnt (\(grund))."
            case .abgebrochen: return "Die Suno-Anmeldung ist abgebrochen."
            }
        } catch let f as TokenFehler where f.clientUngueltig {
            // Betrifft nur den eben registrierten Client; der nächste Versuch registriert ohnehin neu.
            return "\(f.text) Bitte noch einmal verbinden; Jarvis meldet sich dabei neu bei Suno an."
        } catch {
            log("fehler", "Suno Anmeldung: \(error.localizedDescription)", wo: "Suno", ursache: error)
            return error.localizedDescription.isEmpty ? "Die Suno-Anmeldung ist gescheitert." : error.localizedDescription
        }
    }

    /// Selbstregistrierung bei Suno als öffentlicher Client mit Loopback-Rücksprung; gespeichert wird die Kennung erst mit den Tokens.
    private func clientRegistrieren() async throws -> String {
        let koerper: JSONObjekt = [
            "client_name": "Jarvis", "redirect_uris": [Self.ruecksprung], "grant_types": ["authorization_code", "refresh_token"],
            "response_types": ["code"], "token_endpoint_auth_method": "none", "scope": Self.scopes,
        ]
        var r = URLRequest(url: URL(string: Self.registrierung)!)
        r.httpMethod = "POST"
        r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        r.httpBody = JSON.daten(koerper)
        let (d, a) = try await Self.sitzung.data(for: r)
        let code = (a as? HTTPURLResponse)?.statusCode ?? 0
        let j = JSON.objekt(d)
        guard (200..<300).contains(code), let id = j?["client_id"] as? String, !id.isEmpty else {
            let grund = (j?["error_description"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? String(String(decoding: d, as: UTF8.self).prefix(120))
            throw Fehler(text: "Suno hat Jarvis nicht als Anwendung registriert (\(code): \(grund)).")
        }
        return id
    }

    private func codeTauschen(clientId: String, code: String, verifier: String) async throws {
        let j = try await tokenAnfrage(["grant_type": "authorization_code", "code": code, "redirect_uri": Self.ruecksprung,
                                        "client_id": clientId, "code_verifier": verifier, "resource": Self.mcpURL])
        // Neue Anmeldung: alles Alte ersetzen, die frisch registrierte Kennung gehört zu diesen Tokens.
        generation += 1
        zugang = SunoZugang(clientId: clientId, clientRuecksprung: Self.ruecksprung)
        speichereTokens(j, neu: true)
    }

    private static func formular(_ werte: [String: String]) -> Data {
        var erlaubt = CharacterSet.alphanumerics
        erlaubt.insert(charactersIn: "-._~")
        return Data(werte.map { k, v in
            (k.addingPercentEncoding(withAllowedCharacters: erlaubt) ?? k) + "=" + (v.addingPercentEncoding(withAllowedCharacters: erlaubt) ?? v)
        }.joined(separator: "&").utf8)
    }

    private func tokenAnfrage(_ werte: [String: String]) async throws -> JSONObjekt {
        var r = URLRequest(url: URL(string: Self.tokenAdresse)!)
        r.httpMethod = "POST"
        r.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        r.httpBody = Self.formular(werte)
        let (d, a) = try await Self.sitzung.data(for: r)
        let code = (a as? HTTPURLResponse)?.statusCode ?? 0
        let j = JSON.objekt(d)
        guard (200..<300).contains(code), let j, let t = j["access_token"] as? String, !t.isEmpty else {
            let art = j?["error"] as? String
            let grund = (j?["error_description"] as? String).flatMap { $0.isEmpty ? nil : $0 }
                ?? (j?["error"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "HTTP \(code)"
            // invalid_grant (Token widerrufen) und invalid_client/unauthorized_client (Client von Suno abgeräumt): neu anmelden.
            let clientWeg = art == "invalid_client" || art == "unauthorized_client"
            throw TokenFehler(ungueltig: art == "invalid_grant" || clientWeg, clientUngueltig: clientWeg,
                              text: "Suno hat die Anmeldung nicht angenommen (\(grund)).")
        }
        return j
    }

    private func speichereTokens(_ j: JSONObjekt, neu: Bool) {
        let dauer = max((j["expires_in"] as? NSNumber)?.doubleValue ?? 3600, 60)
        zugang.access = j["access_token"] as? String
        zugang.ablauf = Date().addingTimeInterval(dauer)
        // Manche Server drehen das Refresh-Token bei jeder Erneuerung; ohne neues bleibt das alte gültig.
        if let r = j["refresh_token"] as? String, !r.isEmpty { zugang.refresh = r }
        if let s = j["scope"] as? String, !s.isEmpty { zugang.scope = s } else if neu { zugang.scope = Self.scopes }
        if neu { zugang.seit = Date() }
        sichern()
    }

    private var erneuerung: Task<String, Error>?

    /// Ein gültiges Zugangstoken, bei Bedarf erneuert. `erzwingen` nach einer 401-Antwort des Servers.
    /// Eine abgelaufene, nicht erneuerbare Anmeldung wird gelöscht und meldet `NichtVerbunden`.
    func token(erzwingen: Bool = false) async throws -> String {
        if !erzwingen, let a = zugang.access, let ablauf = zugang.ablauf, ablauf.addingTimeInterval(-60) > Date() { return a }
        // Nur eine Erneuerung zugleich (wie die tokenSperre am Handy): ein gedrehtes Refresh-Token gilt nur einmal.
        if let laeuft = erneuerung { return try await laeuft.value }
        let t = Task { try await erneuern() }
        erneuerung = t
        defer { erneuerung = nil }
        return try await t.value
    }

    private func erneuern() async throws -> String {
        guard let refresh = zugang.refresh else {
            let warDa = zugang.access != nil
            // Nicht erneuerbar: als getrennt zeigen, damit Oberfläche und Anweisung wieder „nicht verbunden“ sagen.
            if warDa { loeschen() }
            throw NichtVerbunden(text: warDa ? "Die Suno-Anmeldung ist abgelaufen." : "Suno ist nicht verbunden.")
        }
        guard let clientId = zugang.clientId else { loeschen(); throw NichtVerbunden(text: "Suno ist nicht verbunden.") }
        let start = generation
        let j: JSONObjekt
        do {
            j = try await tokenAnfrage(["grant_type": "refresh_token", "refresh_token": refresh, "client_id": clientId, "resource": Self.mcpURL])
        } catch let f as TokenFehler {
            if f.clientUngueltig { clientVergessen() }
            if f.ungueltig { loeschen(); throw NichtVerbunden(text: "Die Suno-Anmeldung ist abgelaufen oder wurde widerrufen.") }
            throw f
        }
        // Während der Anfrage getrennt: nichts mehr speichern, das neue Token gleich widerrufen.
        guard start == generation else {
            if let neu = j["refresh_token"] as? String { await widerrufen([(neu, "refresh_token")]) }
            throw NichtVerbunden(text: "Suno ist nicht verbunden.")
        }
        speichereTokens(j, neu: false)
        guard let a = zugang.access else { throw NichtVerbunden(text: "Suno ist nicht verbunden.") }
        return a
    }

    /// Trennen: erst alles Gespeicherte löschen (laufende Erneuerungen speichern danach nichts mehr), dann die Token bei Suno widerrufen,
    /// soweit erreichbar. true = Widerruf bestätigt.
    func trennen() async -> Bool {
        let paare = [(zugang.refresh, "refresh_token"), (zugang.access, "access_token")].compactMap { t, art in t.map { ($0, art) } }
        let clientId = zugang.clientId
        generation += 1
        loeschen()
        await SunoMcp.shared.vergessen()
        let ok = await widerrufen(paare, clientId: clientId)
        log("werkzeug", "Suno: Konto getrennt\(ok ? "" : " (Widerruf bei Suno nicht bestätigt)")", wo: "Suno")
        return ok
    }

    @discardableResult
    private func widerrufen(_ paare: [(String, String)], clientId: String? = nil) async -> Bool {
        var alle = !paare.isEmpty
        for (token, art) in paare {
            var werte = ["token": token, "token_type_hint": art]
            if let c = clientId ?? zugang.clientId { werte["client_id"] = c }
            var r = URLRequest(url: URL(string: Self.widerruf)!)
            r.httpMethod = "POST"
            r.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            r.httpBody = Self.formular(werte)
            r.timeoutInterval = 20
            let code = ((try? await Self.sitzung.data(for: r))?.1 as? HTTPURLResponse)?.statusCode ?? 0
            if !(200..<300).contains(code) { alle = false }
        }
        return alle
    }

    /// Nach `NichtVerbunden` vom Server (zweite 401): als getrennt zeigen.
    func abgelaufen() { if zugang.access != nil || zugang.refresh != nil { loeschen() } }

    private func clientVergessen() {
        zugang.clientId = nil
        zugang.clientRuecksprung = nil
        sichern()
    }

    private func loeschen() {
        zugang.access = nil; zugang.refresh = nil; zugang.ablauf = nil; zugang.scope = nil; zugang.seit = nil
        sichern()
    }

    private static func zufall(_ bytes: Int) -> String {
        var d = Data(count: bytes)
        _ = d.withUnsafeMutableBytes { SecRandomCopyBytes(kSecRandomDefault, bytes, $0.baseAddress!) }
        return b64(d)
    }

    private static func b64(_ d: Data) -> String {
        d.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }
}

/// Lässt etwas genau einmal durch (Bereit- oder Fehlermeldung des Empfängers).
final class SunoEinmal: @unchecked Sendable {
    private let lock = NSLock()
    private var erledigt = false
    func ausloesen() -> Bool { lock.withLock { if erledigt { return false }; erledigt = true; return true } }
}

/// Nimmt den Rücksprung des Browsers auf 127.0.0.1 an, antwortet mit einer kleinen Seite und liefert den Code. Fremde oder leere
/// Verbindungen (Browser öffnen gern Sockets auf Vorrat) werden übergangen; nur die Gesamtfrist beendet das Warten.
final class SunoRuecksprung: @unchecked Sendable {
    enum Fehler: Error { case belegt, zeit, abgelehnt(String), abgebrochen }

    private let zustand: String
    private let lock = NSLock()
    private let queue = DispatchQueue(label: "jarvis.suno.ruecksprung")
    private var listener: NWListener?
    private var ergebnis: Result<String, Error>?
    private var wartend: CheckedContinuation<String, Error>?

    init(zustand: String) { self.zustand = zustand }

    func starten() async throws {
        let p = NWParameters.tcp
        p.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: NWEndpoint.Port(rawValue: SunoKonto.port)!)
        p.allowLocalEndpointReuse = true
        let l: NWListener
        do { l = try NWListener(using: p) } catch { throw Fehler.belegt }
        listener = l
        l.newConnectionHandler = { [weak self] v in self?.bearbeite(v) }
        try await withCheckedThrowingContinuation { (k: CheckedContinuation<Void, Error>) in
            let einmal = SunoEinmal()
            l.stateUpdateHandler = { zustand in
                switch zustand {
                case .ready: if einmal.ausloesen() { k.resume() }
                case .failed, .cancelled: if einmal.ausloesen() { k.resume(throwing: Fehler.belegt) }
                default: break
                }
            }
            l.start(queue: queue)
        }
    }

    func beenden() {
        listener?.cancel()
        listener = nil
        abschliessen(.failure(CancellationError()))
    }

    func abbrechen() { abschliessen(.failure(Fehler.abgebrochen)) }

    func warte(frist: TimeInterval) async throws -> String {
        let zeitgeber = Task { [weak self] in
            try? await Task.sleep(for: .seconds(frist))
            if !Task.isCancelled { self?.abschliessen(.failure(Fehler.zeit)) }
        }
        defer { zeitgeber.cancel() }
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { k in
                lock.lock()
                if let e = ergebnis { lock.unlock(); k.resume(with: e); return }
                wartend = k
                lock.unlock()
            }
        } onCancel: { [weak self] in self?.abbrechen() }
    }

    private func abschliessen(_ r: Result<String, Error>) {
        lock.lock()
        guard ergebnis == nil else { lock.unlock(); return }
        ergebnis = r
        let k = wartend
        wartend = nil
        lock.unlock()
        k?.resume(with: r)
    }

    private func bearbeite(_ v: NWConnection) {
        v.start(queue: queue)
        var puffer = Data()
        let ende = Date().addingTimeInterval(3)
        func lies() {
            v.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] daten, _, fertig, fehler in
                guard let self else { v.cancel(); return }
                if let daten { puffer.append(daten) }
                // Kopf bis zur Leerzeile lesen, sonst setzt das Schließen die Verbindung zurück, bevor die Seite ankommt.
                if puffer.range(of: Data("\r\n\r\n".utf8)) != nil || fertig || fehler != nil || Date() > ende || puffer.count > 65_536 {
                    self.antworte(v, String(decoding: puffer, as: UTF8.self))
                } else { lies() }
            }
        }
        lies()
    }

    private func antworte(_ v: NWConnection, _ anfrage: String) {
        let zeile = anfrage.split(separator: "\r\n", maxSplits: 1).first.map(String.init) ?? ""
        let pfad = zeile.split(separator: " ").dropFirst().first.map(String.init) ?? ""
        guard pfad.hasPrefix("/callback") else { seite(v, 404, "Nicht gefunden."); return }
        guard let teile = URLComponents(string: "http://127.0.0.1" + pfad) else { seite(v, 400, "Ungültige Anfrage."); return }
        let werte = Dictionary((teile.queryItems ?? []).compactMap { q in q.value.map { (q.name, $0) } }, uniquingKeysWith: { a, _ in a })
        let state = werte["state"]
        // Das Ergebnis steht fest, bevor die Seite geschrieben wird.
        // Auch eine Ablehnung zählt nur mit unserem state: Sonst könnte jede Webseite die Anmeldung über 127.0.0.1 abbrechen.
        if let f = werte["error"], state == zustand {
            let grund = werte["error_description"] ?? f
            abschliessen(.failure(Fehler.abgelehnt(grund)))
            seite(v, 400, "Suno hat die Anmeldung abgelehnt: \(grund). Du kannst dieses Fenster schließen.")
            return
        }
        if state != zustand { seite(v, 400, "Diese Anmeldung gehört nicht zu Jarvis. Bitte in Jarvis neu starten."); return }
        guard let code = werte["code"], !code.isEmpty else { seite(v, 400, "Suno hat keinen Anmeldecode geschickt."); return }
        abschliessen(.success(code))
        seite(v, 200, "Suno ist jetzt mit Jarvis verbunden. Du kannst dieses Fenster schließen und zu Jarvis zurückkehren.")
    }

    private func seite(_ v: NWConnection, _ code: Int, _ text: String) {
        let html = "<!doctype html><html lang=\"de\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Jarvis · Suno</title></head>" +
            "<body style=\"font-family:sans-serif;padding:32px;font-size:18px;line-height:1.5\"><h2>Jarvis · Suno</h2><p>\(text.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;"))</p></body></html>"
        let rumpf = Data(html.utf8)
        let status = code == 200 ? "200 OK" : (code == 404 ? "404 Not Found" : "400 Bad Request")
        var d = Data("HTTP/1.1 \(status)\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: \(rumpf.count)\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".utf8)
        d.append(rumpf)
        v.send(content: d, completion: .contentProcessed { _ in v.cancel() })
    }
}

/// MCP-Client für den offiziellen Suno-Server (Streamable HTTP, JSON-RPC 2.0), wie SunoMcp.kt am Handy. Jarvis kennt die Suno-Werkzeuge
/// nicht fest, sondern liest nach der Anmeldung das tatsächliche Angebot des Kontos (`tools/list`, alle Seiten) und ruft sie über
/// `tools/call` auf. So kommen neue oder geänderte Werkzeuge von Suno ohne App-Update an.
actor SunoMcp {
    static let shared = SunoMcp()
    private static let protokollVorgabe = "2025-06-18"
    /// Nach dieser Zeit liest Jarvis das Werkzeugangebot im Hintergrund neu.
    private static let frisch: TimeInterval = 12 * 3600
    private static var datei: URL { Pfade.unterstuetzung.appendingPathComponent("suno_werkzeuge.json") }

    /// Das zuletzt gelesene Werkzeugangebot samt Server-Hinweisen.
    struct Liste: @unchecked Sendable {
        let werkzeuge: [JSONObjekt]
        let anleitung: String
        let server: String
        let stand: Date
    }

    struct Fehler: LocalizedError {
        let text: String
        var errorDescription: String? { text }
    }

    private struct SitzungWeg: Error {}

    private var sitzung: String?
    private var protokoll = protokollVorgabe
    private var initialisiert = false
    private var initialisierung: Task<Void, Error>?
    private var naechsteId = 1
    private var zwischenspeicher: Liste?
    private var anleitung = ""
    private var serverName = ""
    private var letzteSitzungsAngabe = ""
    /// Nach einem gescheiterten Hintergrundabruf so lange nicht erneut versuchen.
    private static let pauseNachFehler: TimeInterval = 30 * 60
    private var hintergrundLaeuft = false
    private var letzterFehlschlag = Date.distantPast
    /// Zählt jedes Vergessen: Ein Lesen, das vorher begann, schreibt danach nichts mehr.
    private var generation = 0

    // MARK: Werkzeugangebot

    /// Gespeichertes Angebot (ohne Netz), nil = noch nie gelesen.
    func liste() -> Liste? {
        if let zwischenspeicher { return zwischenspeicher }
        guard let d = try? Data(contentsOf: Self.datei), let j = JSON.objekt(d), let w = j["werkzeuge"] as? [JSONObjekt] else { return nil }
        let l = Liste(werkzeuge: w, anleitung: j["anleitung"] as? String ?? "", server: j["server"] as? String ?? "",
                      stand: Date(timeIntervalSince1970: (j["stand"] as? NSNumber)?.doubleValue ?? 0))
        zwischenspeicher = l
        return l
    }

    func veraltet() -> Bool { liste().map { Date().timeIntervalSince($0.stand) > Self.frisch } ?? true }

    /// Liest das vollständige Angebot frisch (alle Seiten von `tools/list`) und speichert es.
    func werkzeugeAktualisieren() async throws -> Liste {
        let start = generation
        try await sicherInitialisiert()
        var alle: [JSONObjekt] = []
        var cursor: String?
        var seiten = 0
        repeat {
            var params: JSONObjekt = [:]
            if let cursor { params["cursor"] = cursor }
            let ergebnis = try await anfrage("tools/list", params)
            alle += ergebnis["tools"] as? [JSONObjekt] ?? []
            cursor = (ergebnis["nextCursor"] as? String).flatMap { $0.isEmpty || $0 == "null" ? nil : $0 }
            seiten += 1
        } while cursor != nil && seiten < 50
        let neu = Liste(werkzeuge: alle, anleitung: anleitung, server: serverName, stand: Date())
        // Inzwischen getrennt: nichts zurückschreiben.
        guard start == generation else { throw SunoKonto.NichtVerbunden(text: "Suno ist nicht verbunden.") }
        let j: JSONObjekt = ["werkzeuge": alle, "anleitung": neu.anleitung, "server": neu.server, "stand": neu.stand.timeIntervalSince1970]
        try? JSON.daten(j).write(to: Self.datei, options: .atomic)
        zwischenspeicher = neu
        log("werkzeug", "Suno Werkzeuge: \(alle.count) Werkzeuge: \(alle.map { $0["name"] as? String ?? "" }.joined(separator: ", "))", wo: "Suno")
        await MainActor.run { SunoAnzeige.shared.auffrischen() }
        return neu
    }

    /// Beim Trennen: Angebot und Sitzung vergessen.
    func vergessen() {
        try? FileManager.default.removeItem(at: Self.datei)
        zwischenspeicher = nil; generation += 1
        sitzungZuruecksetzen()
    }

    /// Nach neuer oder verlorener Anmeldung: nächste Anfrage baut die MCP-Sitzung neu auf.
    func sitzungZuruecksetzen() { sitzung = nil; initialisiert = false }

    /// Anmeldung und MCP-Sitzung sicherstellen, ohne etwas aufzurufen.
    func bereit() async throws {
        _ = try await SunoKonto.shared.token()
        try await sicherInitialisiert()
    }

    /// Ruft ein Suno-Werkzeug auf und liefert das rohe MCP-Ergebnis (`content`, `structuredContent`, `isError`).
    func aufrufen(_ name: String, _ argumente: JSONObjekt) async throws -> JSONObjekt {
        try await sicherInitialisiert()
        return try await anfrage("tools/call", ["name": name, "arguments": argumente])
    }

    /// Kurzer Status für die Oberfläche.
    func beschreibung() -> String {
        guard let l = liste() else { return "Werkzeugangebot noch nicht gelesen" }
        return "\(l.werkzeuge.count) Suno-Werkzeuge" + (l.server.isEmpty ? "" : " · \(l.server)")
    }

    /// Liest das Angebot neu, wenn es älter als 12 Stunden ist: höchstens ein Lauf gleichzeitig, nach Fehlern 30 Minuten Pause.
    func beiBedarfAktualisieren() async {
        guard !hintergrundLaeuft, veraltet(), Date().timeIntervalSince(letzterFehlschlag) >= Self.pauseNachFehler else { return }
        hintergrundLaeuft = true
        defer { hintergrundLaeuft = false }
        guard await SunoKonto.shared.verbunden else { return }
        do { _ = try await werkzeugeAktualisieren() }
        catch {
            letzterFehlschlag = Date()
            log("fehler", "Suno Werkzeugliste: \(error.localizedDescription)", wo: "Suno", melden: false, ursache: error)
        }
    }

    // MARK: Sitzung

    private func sicherInitialisiert() async throws {
        if initialisiert { return }
        if let laeuft = initialisierung { return try await laeuft.value }
        let t = Task { try await initialisieren() }
        initialisierung = t
        defer { initialisierung = nil }
        try await t.value
    }

    private func initialisieren() async throws {
        sitzung = nil
        let version = AppInfo.version
        let r = try await senden("initialize", ["protocolVersion": Self.protokollVorgabe, "capabilities": [String: Any](),
                                                "clientInfo": ["name": "Jarvis", "version": version]], mitId: true, imInit: true)
        guard let r else { throw Fehler(text: "Der Suno-Server hat die Verbindung nicht bestätigt.") }
        protokoll = (r["protocolVersion"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? Self.protokollVorgabe
        anleitung = r["instructions"] as? String ?? ""
        if let s = r["serverInfo"] as? JSONObjekt { serverName = "\(s["name"] as? String ?? "") \(s["version"] as? String ?? "")".trimmingCharacters(in: .whitespaces) }
        let angabe = "Server \(serverName), Protokoll \(protokoll), Fähigkeiten \(JSON.text(r["capabilities"] as? JSONObjekt ?? [:]))"
        // Nur wenn sich Server, Protokoll oder Fähigkeiten ändern: sonst stünde es bei jedem Start im Logbuch.
        if angabe != letzteSitzungsAngabe { letzteSitzungsAngabe = angabe; log("werkzeug", "Suno-Sitzung: \(angabe)", wo: "Suno") }
        _ = try await senden("notifications/initialized", nil, mitId: false, imInit: true)
        initialisiert = true
    }

    /// Eine Anfrage mit einer Erneuerung der Anmeldung (401) und einem Neuaufbau der Sitzung (404) als Wiederholung.
    private func anfrage(_ methode: String, _ params: JSONObjekt) async throws -> JSONObjekt {
        do {
            return try await senden(methode, params, mitId: true, imInit: false) ?? [:]
        } catch is SitzungWeg {
            initialisiert = false
            try await sicherInitialisiert()
            return try await senden(methode, params, mitId: true, imInit: false) ?? [:]
        }
    }

    private func senden(_ methode: String, _ params: JSONObjekt?, mitId: Bool, imInit: Bool) async throws -> JSONObjekt? {
        var erneuert = false
        while true {
            let token = try await SunoKonto.shared.token(erzwingen: erneuert)
            var id: Int?
            if mitId { id = naechsteId; naechsteId += 1 }
            var koerper: JSONObjekt = ["jsonrpc": "2.0", "method": methode]
            if let id { koerper["id"] = id }
            if let params { koerper["params"] = params }
            var r = URLRequest(url: URL(string: SunoKonto.mcpURL)!)
            r.httpMethod = "POST"
            r.httpBody = JSON.daten(koerper)
            r.setValue("application/json", forHTTPHeaderField: "Content-Type")
            r.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            r.setValue("application/json, text/event-stream", forHTTPHeaderField: "Accept")
            if let sitzung { r.setValue(sitzung, forHTTPHeaderField: "Mcp-Session-Id") }
            if !imInit || methode != "initialize" { r.setValue(protokoll, forHTTPHeaderField: "MCP-Protocol-Version") }
            let (bytes, antwort) = try await SunoKonto.sitzung.bytes(for: r)
            let http = antwort as? HTTPURLResponse
            let code = http?.statusCode ?? 0
            if code == 401 && !erneuert { erneuert = true; bytes.task.cancel(); continue }
            if code == 404 && sitzung != nil && !imInit { bytes.task.cancel(); throw SitzungWeg() }
            if methode == "initialize", let s = http?.value(forHTTPHeaderField: "Mcp-Session-Id") { sitzung = s }
            if code == 401 {
                bytes.task.cancel()
                await SunoKonto.shared.abgelaufen()
                throw SunoKonto.NichtVerbunden(text: "Suno nimmt die Anmeldung nicht mehr an.")
            }
            if code == 403 { bytes.task.cancel(); throw Fehler(text: "Suno verweigert diesen Zugriff (403). Vermutlich fehlt dem Konto die Berechtigung oder der Tarif.") }
            if code == 202 || id == nil { bytes.task.cancel(); return nil }
            if !(200..<300).contains(code) {
                var text = Data()
                for try await b in bytes { text.append(b); if text.count > 300 { break } }
                bytes.task.cancel()
                throw Fehler(text: "Der Suno-Server antwortet mit HTTP \(code): \(String(decoding: text, as: UTF8.self).prefix(300))")
            }
            let nachricht = try await Self.lies(bytes, art: http?.value(forHTTPHeaderField: "Content-Type") ?? "", id: id!)
            bytes.task.cancel()
            guard let nachricht else { throw Fehler(text: "Der Suno-Server hat auf \(methode) keine Antwort geschickt.") }
            if let f = nachricht["error"] as? JSONObjekt {
                let daten = f["data"].map { " · \($0)" } ?? ""
                throw Fehler(text: "Suno meldet einen Fehler (\((f["code"] as? NSNumber)?.intValue ?? 0)): \(f["message"] as? String ?? "")\(daten)")
            }
            return nachricht["result"] as? JSONObjekt ?? [:]
        }
    }

    private static func gleicheId(_ j: JSONObjekt, _ id: Int) -> Bool { (j["id"] as? NSNumber)?.intValue == id }

    /// Antwort als JSON oder als Server-Sent-Events: die Nachricht mit unserer Kennung.
    private static func lies(_ bytes: URLSession.AsyncBytes, art: String, id: Int) async throws -> JSONObjekt? {
        if !art.contains("text/event-stream") {
            var d = Data()
            for try await b in bytes { d.append(b) }
            let roh = String(decoding: d, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
            if roh.isEmpty { return nil }
            if roh.hasPrefix("["), let a = try? JSONSerialization.jsonObject(with: Data(roh.utf8)) as? [JSONObjekt] { return a.first { gleicheId($0, id) } }
            return JSON.objekt(Data(roh.utf8))
        }
        var daten = ""
        var zeile = Data()
        func ereignis() -> JSONObjekt? {
            defer { daten = "" }
            guard let j = JSON.objekt(Data(daten.trimmingCharacters(in: .whitespacesAndNewlines).utf8)) else { return nil }
            // Anfragen des Servers an den Client (Rückfragen, Sampling) unterstützt Jarvis nicht; Hinweise und Fortschritt überspringen.
            return j["id"] != nil && j["method"] == nil && gleicheId(j, id) ? j : nil
        }
        for try await b in bytes {
            if b != 0x0A { zeile.append(b); continue }
            var text = String(decoding: zeile, as: UTF8.self)
            zeile.removeAll(keepingCapacity: true)
            if text.hasSuffix("\r") { text.removeLast() }
            if text.hasPrefix("data:") {
                daten += String(text.dropFirst(5)).drop(while: { $0 == " " }) + "\n"
            } else if text.isEmpty && !daten.isEmpty {
                if let j = ereignis() { return j }
            }
        }
        if !zeile.isEmpty, let text = Optional(String(decoding: zeile, as: UTF8.self)), text.hasPrefix("data:") {
            daten += String(text.dropFirst(5)).drop(while: { $0 == " " })
        }
        return daten.isEmpty ? nil : ereignis()
    }
}
