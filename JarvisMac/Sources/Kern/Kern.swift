import Foundation
import Observation

typealias JSONObjekt = [String: Any]

enum JSON {
    static func daten(_ wert: Any) -> Data {
        (try? JSONSerialization.data(withJSONObject: wert, options: [.sortedKeys])) ?? Data("{}".utf8)
    }
    static func text(_ wert: Any, schoen: Bool = false) -> String {
        let opt: JSONSerialization.WritingOptions = schoen ? [.sortedKeys, .prettyPrinted, .withoutEscapingSlashes] : [.sortedKeys, .withoutEscapingSlashes]
        guard let d = try? JSONSerialization.data(withJSONObject: wert, options: opt) else { return "{}" }
        return String(decoding: d, as: UTF8.self)
    }
    static func objekt(_ daten: Data) -> JSONObjekt? {
        (try? JSONSerialization.jsonObject(with: daten)) as? JSONObjekt
    }
    static func objekt(_ text: String) -> JSONObjekt? { objekt(Data(text.utf8)) }
    static func wert(_ daten: Data) -> Any? { try? JSONSerialization.jsonObject(with: daten, options: [.fragmentsAllowed]) }
}

enum Pfade {
    static let heim = FileManager.default.homeDirectoryForCurrentUser
    static let unterstuetzung: URL = {
        let u = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("JarvisMac", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }()
    static var gespraeche: URL {
        let u = unterstuetzung.appendingPathComponent("Gespraeche", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }
    static var temp: URL {
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("JarvisMac", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }
    static func sk(_ teil: String) -> URL { heim.appendingPathComponent("SK").appendingPathComponent(teil) }
}

extension Bundle {
    /// Eine mitgelieferte Markdown-Datei aus den Ressourcen der App.
    func mitgeliefert(_ name: String) -> String {
        url(forResource: name, withExtension: "md").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? "\(name).md fehlt im App-Bundle."
    }
}

enum AppInfo {
    static var version: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "dev" }
    static var stand: String { Bundle.main.object(forInfoDictionaryKey: "BuildTimestamp") as? String ?? "" }
}

// MARK: - Zugänge (Schlüssel). Liegen verschlüsselt im Tresor (Tresor.swift), nie im Klartext, nie im Git.

struct WeiteresKonto: Codable, Equatable, Sendable {
    var titel = ""
    var beschreibung = ""
    var wert = ""
    var dienst = ""
    var gesperrt = false
}

struct Zugang: Codable, Equatable {
    var anthropic = ""
    var openai = ""
    var gemini = ""
    var google = ""      // Google Cloud TTS (Chirp 3 HD)
    var groq = ""
    var relay = ""       // MCP-Relay des Handy-Jarvis (https://…/j/<token>)
    /// Zusätzliche Schlüssel für Helfer und neue Anwendungen, Kennung → Eintrag.
    var weitere: [String: WeiteresKonto] = [:]
    /// Feste Einträge, die Helfer nicht benutzen dürfen (eingebaute Funktionen arbeiten weiter).
    var gesperrtFuerHelfer: [String] = []

    init() {}

    /// Von Hand, nicht synthetisiert: Eine Tresordatei von vor diesen Feldern muss lesbar bleiben.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        anthropic = try c.decodeIfPresent(String.self, forKey: .anthropic) ?? ""
        openai = try c.decodeIfPresent(String.self, forKey: .openai) ?? ""
        gemini = try c.decodeIfPresent(String.self, forKey: .gemini) ?? ""
        google = try c.decodeIfPresent(String.self, forKey: .google) ?? ""
        groq = try c.decodeIfPresent(String.self, forKey: .groq) ?? ""
        relay = try c.decodeIfPresent(String.self, forKey: .relay) ?? ""
        weitere = try c.decodeIfPresent([String: WeiteresKonto].self, forKey: .weitere) ?? [:]
        gesperrtFuerHelfer = try c.decodeIfPresent([String].self, forKey: .gesperrtFuerHelfer) ?? []
    }

    static let datei = Pfade.unterstuetzung.appendingPathComponent("zugang.json")

    static func laden() -> Zugang {
        var z = Tresor.lade(Zugang.self, name: "zugang", klartext: datei) ?? Zugang()
        let vorher = z
        z.ergaenzeAusSK()
        if z != vorher { z.speichern() }
        z.geheimnisseMelden()
        return z
    }

    /// Erstbefüllung aus ~/SK (Regel 1: Zugangsdaten liegen dort). Vorhandene Werte bleiben.
    mutating func ergaenzeAusSK() {
        if let d = try? Data(contentsOf: Pfade.sk("VoiceAgent/keys.json")) {
            var roh = d
            if roh.starts(with: [0xEF, 0xBB, 0xBF]) { roh = roh.dropFirst(3) }
            if let o = JSON.objekt(roh) {
                func s(_ k: String) -> String { (o[k] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines) }
                if anthropic.isEmpty { anthropic = s("claude") }
                if openai.isEmpty { openai = s("openai") }
                if gemini.isEmpty { gemini = s("gemini") }
                if google.isEmpty { google = s("google") }
                if groq.isEmpty { groq = s("groq") }
            }
        }
        if relay.isEmpty, let u = try? String(contentsOf: Pfade.sk("Jarvis/plugin-url.txt"), encoding: .utf8) {
            relay = u.trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }

    func speichern() {
        Tresor.sichere(self, name: "zugang")
        geheimnisseMelden()
    }

    private func geheimnisseMelden() {
        let token = relay.split(separator: "/").last.map(String.init) ?? ""
        Geheimnisse.setzen("zugang", [anthropic, openai, gemini, google, groq, relay, token] + weitere.values.map(\.wert))
    }
}

// MARK: - Logbuch (Aktivität)

struct LogEintrag: Identifiable, Codable {
    var id = UUID()
    var zeit = Date()
    var art: String      // fehler, werkzeug, gehirn, sprache, system, oberflaeche, gespraech, einstellung, tresor, ablage, gedaechtnis
    var text: String     // Was ist passiert
    var wo: String? = nil          // In welchem Bereich
    var werkzeug: String? = nil    // Eingesetztes Werkzeug
    var eingabe: String? = nil     // Argumente des Werkzeugs
    var ergebnis: String? = nil    // Was herauskam
    var fehler: String? = nil      // Fehlertext, sonst leer
    var dauerMs: Int? = nil

    var anzeige: String {
        var t = text
        if let wo { t += " · \(wo)" }
        if let dauerMs { t += " · \(dauerMs) ms" }
        if let fehler { t += "\nFehler: \(fehler)" } else if let ergebnis { t += "\n\(ergebnis.prefix(300))" }
        return t
    }
}

/// Ausführliches Logbuch für die spätere Auswertung durch eine KI: je Tag eine Datei mit einer JSON-Zeile je Ereignis (was, wo, wann,
/// Werkzeug, Ergebnis, Fehler, Dauer). Bleibt höchstens 30 Tage liegen, Schlüssel werden vor dem Schreiben geschwärzt.
@MainActor @Observable
final class Logbuch {
    static let shared = Logbuch()
    nonisolated static let aufbewahrungTage = 30
    nonisolated static let ordner: URL = {
        let u = Pfade.unterstuetzung.appendingPathComponent("Logbuch", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        return u
    }()
    private(set) var eintraege: [LogEintrag] = []
    private var aufgeraeumtAm = ""
    private let tagFormat: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd"; return f }()
    private let zeitFormat: ISO8601DateFormatter = { let f = ISO8601DateFormatter(); f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]; f.timeZone = .current; return f }()

    init() {
        // Der alte Klartext-Mitschnitt ohne Altersgrenze entfällt.
        try? FileManager.default.removeItem(at: Pfade.unterstuetzung.appendingPathComponent("logbuch.txt"))
        aufraeumen()
    }

    func schreib(_ art: String, _ text: String, wo: String? = nil, werkzeug: String? = nil, eingabe: String? = nil,
                 ergebnis: String? = nil, fehler: String? = nil, dauerMs: Int? = nil, zeit: Date = Date()) {
        func sauber(_ s: String?, _ grenze: Int) -> String? { s.map { String(Geheimnisse.schwaerzen($0).prefix(grenze)) } }
        let e = LogEintrag(zeit: zeit, art: art, text: sauber(text, 4000) ?? "", wo: wo, werkzeug: werkzeug, eingabe: sauber(eingabe, 2000),
                           ergebnis: sauber(ergebnis, 4000), fehler: sauber(fehler, 2000), dauerMs: dauerMs)
        // Nach der Nachfrist der Netzeinordnung kommen Einträge mit früherer Zeit: zeitlich richtig einsortieren.
        if let letzte = eintraege.last, e.zeit < letzte.zeit, let i = eintraege.lastIndex(where: { $0.zeit <= e.zeit }) { eintraege.insert(e, at: i + 1) }
        else if let letzte = eintraege.last, e.zeit < letzte.zeit { eintraege.insert(e, at: 0) }
        else { eintraege.append(e) }
        if eintraege.count > 800 { eintraege.removeFirst(eintraege.count - 800) }
        aufraeumen()
        var o: JSONObjekt = ["zeit": zeitFormat.string(from: e.zeit), "art": e.art, "was": e.text, "version": AppInfo.version]
        o["wo"] = e.wo ?? Self.ort(art); o["werkzeug"] = e.werkzeug; o["eingabe"] = e.eingabe
        o["ergebnis"] = e.ergebnis; o["fehler"] = e.fehler ?? (art == "fehler" ? e.text : nil); o["dauer_ms"] = e.dauerMs
        let datei = Self.ordner.appendingPathComponent(tagFormat.string(from: e.zeit) + ".jsonl")
        // Auf die Platte im Hintergrund: Der Hauptfaden wartet bei jedem Ereignis sonst auf Öffnen, Schreiben und Schließen.
        Self.schreiber.async {
            var zeile = JSON.daten(o); zeile.append(0x0A)
            if let h = try? FileHandle(forWritingTo: datei) {
                h.seekToEndOfFile(); h.write(zeile); try? h.close()
            } else {
                FileManager.default.createFile(atPath: datei.path, contents: zeile, attributes: [.posixPermissions: 0o600])
            }
        }
    }

    nonisolated static let schreiber = DispatchQueue(label: "jarvis.logbuch", qos: .utility)

    /// Einstellungen ändern sich beim Ziehen und Tippen im Takt: Eingetragen wird nur der Endwert nach einer Sekunde Ruhe.
    @ObservationIgnored private var offeneEinstellungen: [String: Task<Void, Never>] = [:]
    func einstellung(_ name: String, _ wert: String, wo: String) {
        offeneEinstellungen[name]?.cancel()
        offeneEinstellungen[name] = Task { [weak self] in
            try? await Task.sleep(for: .seconds(1))
            if !Task.isCancelled { self?.schreib("einstellung", "\(name) = \(wert)", wo: wo) }
        }
    }

    private static func ort(_ art: String) -> String {
        switch art {
        case "gehirn": return "Gehirn"
        case "sprache": return "Sprache"
        case "werkzeug": return "Werkzeuge"
        default: return "App"
        }
    }

    /// Einmal am Tag: Dateien, deren Datum älter als 30 Tage ist, löschen.
    private func aufraeumen() {
        let heute = tagFormat.string(from: Date())
        guard heute != aufgeraeumtAm else { return }
        aufgeraeumtAm = heute
        let grenze = Date().addingTimeInterval(-Double(Self.aufbewahrungTage) * 86400)
        let dateien = (try? FileManager.default.contentsOfDirectory(at: Self.ordner, includingPropertiesForKeys: nil)) ?? []
        for d in dateien where d.pathExtension == "jsonl" {
            if let tag = tagFormat.date(from: d.deletingPathExtension().lastPathComponent), tag < grenze { try? FileManager.default.removeItem(at: d) }
        }
    }
}

/// Art „fehler“ zeigt Frank den Fehler zusätzlich als sichtbare Mitteilung (FehlerMelder, wie am Handy ab 1.8.1010).
/// `melden` = false nur für erwartete, sofort selbst behobene Fälle (etwa ein gelungener Wiederholversuch).
/// Ab 1.0.88 wie am Handy (1.8.1021–1.8.1024): Zeitüberschreitung, Namensauflösung oder Verbindungsabbruch ins Internet ordnet erst die
/// `Netzlage` ein. Fehlt das Internet oder ist es instabil, ist das eine Netzunterbrechung (Art „netz“, keine Meldung), kein Jarvis-Fehler.
/// Anmelde-, Rechte-, Programm- und Heimnetzfehler gehen unverändert den bisherigen Weg. `ursache`: das Fehlerobjekt, falls vorhanden
/// (genauer als der Text); `zeit`: Zeitpunkt des Ereignisses (Vorgabe jetzt).
func log(_ art: String, _ text: String, wo: String? = nil, werkzeug: String? = nil, eingabe: String? = nil,
         ergebnis: String? = nil, fehler: String? = nil, dauerMs: Int? = nil, melden: Bool = true, ursache: Error? = nil, zeit: Date? = nil) {
    let z = zeit ?? Date()
    if art == "fehler", Netzlage.shared.bereit,
       NetzEinordnung.internetTransport(text: text + " " + (fehler ?? ""), ursache: ursache) {
        let fehlerText = fehler ?? ursache.map { ($0 as NSError).localizedDescription }
        Netzlage.shared.einordnen(text, funktion: FehlerMelder.funktion(text), fehler: fehlerText, zeit: z) { zusatz in
            fehlerEintragen(text, wo: wo, werkzeug: werkzeug, eingabe: eingabe, ergebnis: ergebnis,
                            fehler: [fehlerText, zusatz.isEmpty ? nil : zusatz].compactMap { $0 }.joined(separator: " | "), dauerMs: dauerMs, melden: melden, zeit: z)
        }
        return
    }
    let fehlerText = art == "fehler" ? (fehler ?? ursache.map { ($0 as NSError).localizedDescription }) : fehler
    if art == "fehler" { fehlerEintragen(text, wo: wo, werkzeug: werkzeug, eingabe: eingabe, ergebnis: ergebnis, fehler: fehlerText, dauerMs: dauerMs, melden: melden, zeit: z); return }
    Task { @MainActor in Logbuch.shared.schreib(art, text, wo: wo, werkzeug: werkzeug, eingabe: eingabe, ergebnis: ergebnis, fehler: fehlerText, dauerMs: dauerMs, zeit: z) }
}

private func fehlerEintragen(_ text: String, wo: String?, werkzeug: String?, eingabe: String?, ergebnis: String?, fehler: String?, dauerMs: Int?, melden: Bool, zeit: Date) {
    Task { @MainActor in Logbuch.shared.schreib("fehler", text, wo: wo, werkzeug: werkzeug, eingabe: eingabe, ergebnis: ergebnis, fehler: fehler, dauerMs: dauerMs, zeit: zeit) }
    if melden { FehlerMelder.melde(FehlerMelder.funktion(text), fehler.map { "\(text) | \($0)" } ?? text, zeit: zeit) }
}

// MARK: - Einstellungen

enum Anbieter: String, CaseIterable, Identifiable, Codable {
    case anthropic, openai
    var id: String { rawValue }
    var name: String { self == .anthropic ? "Anthropic (Claude)" : "OpenAI (ChatGPT-Konto oder API-Schlüssel)" }
}

struct ModellWahl: Identifiable, Hashable {
    let id: String
    let name: String
    let anbieter: Anbieter
    static let alle: [ModellWahl] = [
        .init(id: "claude-opus-5-6", name: "Claude Opus 5.6", anbieter: .anthropic),
        .init(id: "claude-sonnet-5-6", name: "Claude Sonnet 5.6", anbieter: .anthropic),
        .init(id: "claude-haiku-5-5", name: "Claude Haiku 5.5", anbieter: .anthropic),
        .init(id: "claude-fable-5-2", name: "Claude Fable 5.2", anbieter: .anthropic),
        .init(id: "gpt-6.3-astra", name: "GPT-6.3 Astra", anbieter: .openai),
        .init(id: "gpt-6.2-sol", name: "GPT-6.2 Sol", anbieter: .openai),
        .init(id: "gpt-6-luna", name: "GPT-6 Luna", anbieter: .openai),
        .init(id: "gpt-6.1-terra", name: "GPT-6.1 Terra", anbieter: .openai),
    ]
    /// Für gründliche Recherchen: keine kleinen Modelle (Luna, Haiku).
    static var fuerRecherche: [ModellWahl] { alle.filter { !$0.id.contains("luna") && !$0.id.contains("haiku") } }
    static func zu(_ id: String) -> ModellWahl { alle.first { $0.id == id } ?? alle[0] }
    /// Abgelöste Modelle: Wer das alte gewählt hatte, bekommt den Nachfolger statt des ersten Eintrags der Liste.
    static func aktuell(_ id: String) -> String {
        switch id {
        case "gpt-5.6-terra": return "gpt-6.1-terra"
        case "gpt-6.1-sol", "gpt-6-sol": return "gpt-6.2-sol"
        case "gpt-6-astra", "gpt-6.2-astra": return "gpt-6.3-astra"
        case "claude-fable-5-1": return "claude-fable-5-2"
        case "claude-opus-5-5": return "claude-opus-5-6"
        case "claude-sonnet-5-5": return "claude-sonnet-5-6"
        default: return id
        }
    }
}

@MainActor @Observable
final class Einstellungen {
    static let shared = Einstellungen()
    private let d = UserDefaults.standard

    var zugang = Zugang.laden() { didSet { speicherUhr?.cancel(); speicherUhr = Task { [weak self] in
        // Erst nach kurzer Tipp-Pause verschlüsseln und schreiben, nicht bei jedem Tastendruck.
        try? await Task.sleep(for: .seconds(0.7))
        if !Task.isCancelled { self?.zugangSichern() }
    } } }
    @ObservationIgnored private var speicherUhr: Task<Void, Never>?
    func zugangSichern() { speicherUhr?.cancel(); speicherUhr = nil; zugang.speichern() }

    /// Eigene Tools: darf Jarvis fehlende Helfer selbst bauen lassen? Aus = Pause, vorhandene Helfer laufen weiter.
    var helferAutomatik: Bool { didSet { d.set(helferAutomatik, forKey: "helferAutomatik"); Logbuch.shared.einstellung("helferAutomatik", "\(helferAutomatik)", wo: "Einstellungen") } }
    var rechercheModell: String { didSet { d.set(rechercheModell, forKey: "rechercheModell"); Logbuch.shared.einstellung("rechercheModell", rechercheModell, wo: "Einstellungen") } }
    var rechercheEffort: String { didSet { d.set(rechercheEffort, forKey: "rechercheEffort"); Logbuch.shared.einstellung("rechercheEffort", rechercheEffort, wo: "Einstellungen") } }

    var modell: String { didSet { d.set(modell, forKey: "modell"); Logbuch.shared.einstellung("modell", "\(modell)", wo: "Einstellungen") } }
    var effort: String { didSet { d.set(effort, forKey: "effort"); Logbuch.shared.einstellung("effort", "\(effort)", wo: "Einstellungen") } }
    /// Denkstufe für gesprochene Fragen: Kurze Antworten fürs Vorlesen brauchen keine lange Denkzeit vor dem ersten Wort. Das Modell bleibt dasselbe.
    var sprachEffort: String { didSet { d.set(sprachEffort, forKey: "sprachEffort"); Logbuch.shared.einstellung("sprachEffort", sprachEffort, wo: "Einstellungen") } }
    var schrittLimit: Int { didSet { d.set(schrittLimit, forKey: "schrittLimit"); Logbuch.shared.einstellung("schrittLimit", "\(schrittLimit)", wo: "Einstellungen") } }
    var vorlesen: Bool { didSet { d.set(vorlesen, forKey: "vorlesen"); Logbuch.shared.einstellung("vorlesen", "\(vorlesen)", wo: "Einstellungen") } }
    var stimme: String { didSet { d.set(stimme, forKey: "stimme"); Logbuch.shared.einstellung("stimme", "\(stimme)", wo: "Einstellungen") } }
    var tempo: Double { didSet { d.set(tempo, forKey: "tempo"); Logbuch.shared.einstellung("tempo", "\(tempo)", wo: "Einstellungen") } }
    var weckwortAn: Bool { didSet { d.set(weckwortAn, forKey: "weckwortAn"); Logbuch.shared.einstellung("weckwortAn", "\(weckwortAn)", wo: "Einstellungen") } }
    var weckwort: String { didSet { d.set(weckwort, forKey: "weckwort"); Logbuch.shared.einstellung("weckwort", "\(weckwort)", wo: "Einstellungen") } }
    var transkription: String { didSet { d.set(transkription, forKey: "transkription"); Logbuch.shared.einstellung("transkription", "\(transkription)", wo: "Einstellungen") } }   // apple | groq
    /// Stille nach dem letzten Wort in Sekunden, bis das Mikrofon schließt: Gespräch bei Jarvis vorn bzw. im Hintergrund, per Weckwort, Kürzel oder Live-Knopf.
    var stilleInAppSek: Double { didSet { d.set(stilleInAppSek, forKey: "stilleInAppSek"); Logbuch.shared.einstellung("stilleInAppSek", "\(stilleInAppSek)", wo: "Einstellungen") } }
    var stilleAussenSek: Double { didSet { d.set(stilleAussenSek, forKey: "stilleAussenSek"); Logbuch.shared.einstellung("stilleAussenSek", "\(stilleAussenSek)", wo: "Einstellungen") } }
    static let stilleBereich = 1.0...15.0
    static let stilleStandard = 4.0
    /// Sekunden aus Text („2,5“, „2.5 Sekunden“, „Maximum“), auf eine Kommastelle gerundet. nil bei allem anderen,
    /// auch bei anderer Einheit oder Vorzeichen: „2 Minuten“ darf nie still 2 Sekunden werden.
    static func stilleAus(_ text: String) -> Double? {
        let t = text.trimmingCharacters(in: .whitespaces).lowercased()
        if ["maximal", "maximum", "max", "voll"].contains(t) { return stilleBereich.upperBound }
        if ["minimal", "minimum", "min"].contains(t) { return stilleBereich.lowerBound }
        guard t.range(of: #"^\d+([.,]\d+)?\s*(s|sek\.?|sekunden?)?$"#, options: .regularExpression) != nil,
              let r = t.range(of: #"^\d+([.,]\d+)?"#, options: .regularExpression),
              let x = Double(t[r].replacingOccurrences(of: ",", with: ".")) else { return nil }
        let gerundet = (x * 10).rounded() / 10
        return stilleBereich.contains(gerundet) ? gerundet : nil
    }
    private static func stilleGeladen(_ d: UserDefaults, _ schluessel: String) -> Double {
        min(max(d.object(forKey: schluessel) as? Double ?? stilleStandard, stilleBereich.lowerBound), stilleBereich.upperBound)
    }
    /// „2,5“ oder „2“: mit Komma nur, wenn nötig.
    static func stilleZahl(_ s: Double) -> String {
        s == s.rounded() ? String(Int(s)) : String(format: "%.1f", s).replacingOccurrences(of: ".", with: ",")
    }
    static func stilleText(_ s: Double) -> String { stilleZahl(s) + (s == 1 ? " Sekunde" : " Sekunden") }
    var vollzugriff: Bool { didSet { d.set(vollzugriff, forKey: "vollzugriff"); Logbuch.shared.einstellung("vollzugriff", "\(vollzugriff)", wo: "Einstellungen") } }
    // Langzeitgedächtnis (Cortex): dieselben Einstellungen wie am Handy (cortex_*). cortexWarten in Millisekunden.
    var cortexAn: Bool { didSet { d.set(cortexAn, forKey: "cortexAn"); Logbuch.shared.einstellung("cortexAn", "\(cortexAn)", wo: "Einstellungen") } }
    var cortexLernen: Bool { didSet { d.set(cortexLernen, forKey: "cortexLernen"); Logbuch.shared.einstellung("cortexLernen", "\(cortexLernen)", wo: "Einstellungen") } }
    var cortexTechnik: Bool { didSet { d.set(cortexTechnik, forKey: "cortexTechnik"); Logbuch.shared.einstellung("cortexTechnik", "\(cortexTechnik)", wo: "Einstellungen") } }
    var cortexStrenge: String { didSet { d.set(cortexStrenge, forKey: "cortexStrenge"); Logbuch.shared.einstellung("cortexStrenge", "\(cortexStrenge)", wo: "Einstellungen") } }
    var cortexAnzahl: Int { didSet { d.set(cortexAnzahl, forKey: "cortexAnzahl"); Logbuch.shared.einstellung("cortexAnzahl", "\(cortexAnzahl)", wo: "Einstellungen") } }
    var cortexWarten: Int { didSet { d.set(cortexWarten, forKey: "cortexWarten"); Logbuch.shared.einstellung("cortexWarten", "\(cortexWarten)", wo: "Einstellungen") } }
    var lernenAn: Bool { didSet { d.set(lernenAn, forKey: "lernenAn"); Logbuch.shared.einstellung("lernenAn", "\(lernenAn)", wo: "Einstellungen") } }
    var globalesKuerzel: Bool { didSet { d.set(globalesKuerzel, forKey: "globalesKuerzel"); Logbuch.shared.einstellung("globalesKuerzel", "\(globalesKuerzel)", wo: "Einstellungen") } }
    /// Reihenfolge der Karten in der Zentrale, Kennungen mit Komma; leer = Werks-Reihenfolge.
    var zentraleReihenfolge: String { didSet { d.set(zentraleReihenfolge, forKey: "zentraleReihenfolge"); Logbuch.shared.einstellung("zentraleReihenfolge", zentraleReihenfolge, wo: "Einstellungen") } }
    /// Karten der Zentrale, die nicht erscheinen sollen, Kennungen mit Komma.
    var zentraleAusgeblendet: String { didSet { d.set(zentraleAusgeblendet, forKey: "zentraleAusgeblendet"); Logbuch.shared.einstellung("zentraleAusgeblendet", zentraleAusgeblendet, wo: "Einstellungen") } }
    /// Listen mit Handy und Tablet abgleichen; aus = der Mac zeigt und ändert nur seine Kopie, nichts geht hoch.
    var listenAbgleichAn: Bool { didSet { d.set(listenAbgleichAn, forKey: "listenAbgleichAn"); Logbuch.shared.einstellung("listenAbgleichAn", "\(listenAbgleichAn)", wo: "Einstellungen") } }
    /// Vergleichszeitraum und Verlauf im Biomarker-Bereich: 7, 30 oder 90 Tage.
    var biomarkerTage: Int { didSet { d.set(biomarkerTage, forKey: "biomarkerTage"); Logbuch.shared.einstellung("biomarkerTage", "\(biomarkerTage)", wo: "Einstellungen") } }
    /// Beim Öffnen der Zentrale die Biomarker vom Handy lesen (höchstens alle fünf Minuten; ruft nie selbst bei den Quellen ab).
    var biomarkerBeimStart: Bool { didSet { d.set(biomarkerBeimStart, forKey: "biomarkerBeimStart"); Logbuch.shared.einstellung("biomarkerBeimStart", "\(biomarkerBeimStart)", wo: "Einstellungen") } }
    /// Solarbatterie einmal je App-Start von selbst lesen, wenn die Zentrale aufgeht (wie am Handy).
    var solarBeimStart: Bool { didSet { d.set(solarBeimStart, forKey: "solarBeimStart"); Logbuch.shared.einstellung("solarBeimStart", "\(solarBeimStart)", wo: "Einstellungen") } }
    /// Solarbatterie zusätzlich alle so vielen Minuten lesen, 0 = nur beim Start und per Knopf.
    /// Antwortdesign im Chat: „klassisch“ (Text wie bisher, Vorgabe) oder „dynamisch“ (Google A2UI, Layout vom Gestalter nach der Antwort).
    var antwortDesign: String { didSet { d.set(antwortDesign, forKey: "antwortDesign"); Logbuch.shared.einstellung("antwortDesign", antwortDesign, wo: "Einstellungen") } }
    var dynamischesDesign: Bool { antwortDesign == "dynamisch" }
    var solarTaktMinuten: Int { didSet { d.set(solarTaktMinuten, forKey: "solarTaktMinuten"); Logbuch.shared.einstellung("solarTaktMinuten", "\(solarTaktMinuten)", wo: "Einstellungen") } }

    init() {
        let d = UserDefaults.standard
        func s(_ k: String, _ v: String) -> String { d.string(forKey: k) ?? v }
        func b(_ k: String, _ v: Bool) -> Bool { d.object(forKey: k) as? Bool ?? v }
        helferAutomatik = b("helferAutomatik", true)
        rechercheModell = ModellWahl.aktuell(s("rechercheModell", "gpt-6.2-sol"))
        rechercheEffort = s("rechercheEffort", "high")
        // Vorgabe GPT-6.3 Astra wie auf Handy und Tablet (Frank, 11.12.2026); eine gespeicherte Wahl bleibt, 6.2 Astra wird zu 6.3.
        modell = ModellWahl.aktuell(s("modell", "gpt-6.3-astra"))
        effort = s("effort", "medium")
        sprachEffort = s("sprachEffort", "low")
        schrittLimit = d.object(forKey: "schrittLimit") as? Int ?? 40
        vorlesen = b("vorlesen", true)
        stimme = s("stimme", "de-DE-Chirp3-HD-Charon")
        tempo = d.object(forKey: "tempo") as? Double ?? 1.05
        weckwortAn = b("weckwortAn", true)
        weckwort = s("weckwort", "Hey Jarvis")
        transkription = s("transkription", "apple")
        stilleInAppSek = Self.stilleGeladen(d, "stilleInAppSek")
        stilleAussenSek = Self.stilleGeladen(d, "stilleAussenSek")
        vollzugriff = b("vollzugriff", true)
        cortexAn = b("cortexAn", true)
        cortexLernen = b("cortexLernen", true)
        cortexTechnik = b("cortexTechnik", false)
        cortexStrenge = d.string(forKey: "cortexStrenge") ?? "normal"
        cortexAnzahl = min(30, max(1, d.object(forKey: "cortexAnzahl") as? Int ?? 5))
        cortexWarten = min(5000, max(300, d.object(forKey: "cortexWarten") as? Int ?? 1000))
        lernenAn = b("lernenAn", true)
        globalesKuerzel = b("globalesKuerzel", true)
        zentraleReihenfolge = s("zentraleReihenfolge", "")
        zentraleAusgeblendet = s("zentraleAusgeblendet", "")
        listenAbgleichAn = b("listenAbgleichAn", true)
        biomarkerTage = d.object(forKey: "biomarkerTage") as? Int ?? 30
        biomarkerBeimStart = b("biomarkerBeimStart", true)
        solarBeimStart = b("solarBeimStart", true)
        solarTaktMinuten = d.object(forKey: "solarTaktMinuten") as? Int ?? 0
        antwortDesign = s("antwortDesign", "klassisch") == "dynamisch" ? "dynamisch" : "klassisch"
    }

    /// Hat Jarvis überhaupt einen Kopf? (Claude-Schlüssel, ChatGPT-Anmeldung oder OpenAI-Schlüssel)
    func gehirnZugang() async -> Bool {
        if !zugang.anthropic.isEmpty || !zugang.openai.isEmpty { return true }
        return await CodexAnmeldung.shared.angemeldet
    }

    var modellWahl: ModellWahl { ModellWahl.zu(modell) }
}
