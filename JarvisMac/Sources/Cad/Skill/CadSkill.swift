import AppKit
import Foundation
import Observation

// Drucker-Skill am Mac (früher „CAD Skill“; Handy `cad/CadSkill.kt`, `cad/CadAndroid.kt`, `faehigkeit/CadSkillFaehigkeit.kt`; Windows `Sources/Cad/CadSkill.cs`):
// Speicher, Astra-Auswertung, Gesprächswerkzeug, Export und Übergabe. Liegt unter Cad/Skill, weil es App-Teile braucht:
// `tools/cad-selbsttest.sh` baut nur den reinen Kern in Sources/Cad (ohne diesen Ordner).

/// Was der CAD-Bereich gerade zeigt: Übersicht oder ein Entwurf. Ein eigener Bereich in der Leiste.
@MainActor @Observable final class CadSkillZustand {
    static let shared = CadSkillZustand()
    /// Geöffneter Entwurf; nil = Übersicht.
    var entwurfId: String?
    /// Fotos (JPEG), die beim Öffnen als neuer Entwurf übernommen werden sollen (nur auf ausdrücklichen Aufruf).
    var startFotos: [Data] = []
    /// Zählt bei jeder Änderung von außen (Auswertung fertig, Maß aus dem Gespräch): offene Ansichten laden neu.
    var stand = 0
    /// Laufende Auswertungen: Entwurf-ID → Startzeit.
    var laeuft: [String: Date] = [:]
    /// Letzter Fehler je Entwurf.
    var fehler: [String: String] = [:]
}

/// Öffnet und schließt den Drucker-Skill (Handy `CadAndroid.oeffnen`).
@MainActor enum CadSkillStart {
    /// Wechselt zum Bereich Drucker-Skill; mitgebrachte Fotos werden ein neuer Entwurf (leer = nur öffnen).
    static func oeffnen(fotos: [Data]) {
        let z = CadSkillZustand.shared
        z.startFotos = fotos
        z.entwurfId = nil
        z.stand += 1
        AppSteuerung.shared.bereich = .cad
        AppSteuerung.shared.fensterZeigen()
        log("aktion", "Drucker-Skill geöffnet" + (fotos.isEmpty ? "" : " mit \(fotos.count) Foto(s)"), wo: "Drucker-Skill")
    }

    static func zeigen(_ id: String?) {
        CadSkillZustand.shared.entwurfId = id
        CadSkillZustand.shared.stand += 1
        AppSteuerung.shared.bereich = .cad
        AppSteuerung.shared.fensterZeigen()
    }

    static func uebersicht() {
        CadSkillZustand.shared.entwurfId = nil
        CadSkillZustand.shared.stand += 1
    }
}

/// Speicher der Entwürfe: Application Support/JarvisMac/cad/<id>/entwurf.json, Fotos in fotos/, erzeugte Dateien je Version in v<n>/.
enum CadSpeicher {
    private static let sperre = NSLock()
    /// Gelöschte Entwürfe: Ein noch ausstehendes Speichern legt sie nicht wieder an.
    nonisolated(unsafe) private static var geloescht = Set<String>()
    /// Ein einziger Schreiber in Aufrufreihenfolge (Handy `CadSpeicher.schreiber`): Bei schnellem Tippen gewinnt immer der neueste Stand,
    /// und Lesen-Ändern-Schreiben von Gespräch, Astra und Oberfläche überschreibt sich nie gegenseitig.
    private static let reihe = DispatchQueue(label: "jarvis.cad.speicher", qos: .userInitiated)

    static var wurzel: URL {
        let w = Pfade.unterstuetzung.appendingPathComponent("cad", isDirectory: true)
        try? FileManager.default.createDirectory(at: w, withIntermediateDirectories: true)
        return w
    }
    static func ordner(_ id: String) -> URL { wurzel.appendingPathComponent(id, isDirectory: true) }
    static func fotoOrdner(_ id: String) -> URL {
        let o = ordner(id).appendingPathComponent("fotos", isDirectory: true)
        try? FileManager.default.createDirectory(at: o, withIntermediateDirectories: true)
        return o
    }
    static func foto(_ id: String, _ name: String) -> URL { fotoOrdner(id).appendingPathComponent((name as NSString).lastPathComponent) }

    private static func gueltig(_ id: String) -> Bool { id.range(of: "^[0-9a-f]{16}$", options: .regularExpression) != nil }

    static func alle() -> [Cad.Entwurf] {
        let ids = (try? FileManager.default.contentsOfDirectory(atPath: wurzel.path)) ?? []
        return ids.compactMap { laden($0) }.sorted { $0.geaendert > $1.geaendert }
    }

    static func laden(_ id: String) -> Cad.Entwurf? {
        guard gueltig(id), let d = try? Data(contentsOf: ordner(id).appendingPathComponent("entwurf.json")),
              let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] else { return nil }
        return Cad.Entwurf.aus(o)
    }

    static func speichern(_ e: Cad.Entwurf) {
        sperre.withLock {
            guard !geloescht.contains(e.id) else { return }
            let o = ordner(e.id)
            try? FileManager.default.createDirectory(at: o, withIntermediateDirectories: true)
            do { try Data(Cad.jsonText(e.json()).utf8).write(to: o.appendingPathComponent("entwurf.json"), options: .atomic) }
            catch { log("fehler", "Drucker-Skill: Speichern", wo: "Drucker-Skill", fehler: error.localizedDescription) }
        }
    }

    /// Reiht eine Arbeit in die Schreibreihe ein und wartet, bis sie erledigt ist.
    static func einreihen(_ a: @escaping @Sendable () -> Void) async {
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in reihe.async { a(); c.resume() } }
    }

    /// Speichert später, in Reihenfolge (Oberfläche).
    static func speichernSpaeter(_ e: Cad.Entwurf) { let kopie = e; reihe.async { speichern(kopie) } }

    /// Lädt den neuesten Stand, wendet f an und speichert, alles in der Schreibreihe; nil, wenn es den Entwurf nicht mehr gibt.
    static func aendern(_ id: String, _ f: @escaping @Sendable (Cad.Entwurf) throws -> Cad.Entwurf) async throws -> Cad.Entwurf? {
        final class Ergebnis: @unchecked Sendable { var e: Cad.Entwurf?; var f: Error? }
        let erg = Ergebnis()
        await einreihen {
            do {
                guard let akt = laden(id) else { return }
                let neu = try f(akt)
                speichern(neu)
                erg.e = neu
            } catch { erg.f = error }
        }
        if let f = erg.f { throw f }
        return erg.e
    }

    static func neu() -> Cad.Entwurf {
        let id = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(16))
        let e = Cad.Entwurf(id: id)
        speichern(e)
        return e
    }

    static func loeschen(_ id: String) {
        sperre.withLock {
            geloescht.insert(id)
            try? FileManager.default.removeItem(at: ordner(id))
        }
    }

    /// Übernimmt ein Foto (verkleinert wie Chat-Anhänge) in den Fotoordner des Entwurfs; liefert den Dateinamen.
    static func fotoUebernehmen(_ id: String, _ daten: Data) -> String? {
        guard let jpg = NSImage(data: daten)?.jpgDaten() else { return nil }
        let name = "foto_\(Cad.jetztMs())_\(Int.random(in: 100..<1000)).jpg"
        do { try jpg.write(to: foto(id, name)); return name } catch { return nil }
    }
}

/// Astra-Auswertungen des CAD Skills, unabhängig davon, ob sie aus der Oberfläche oder aus dem Gespräch kommen. Läuft weiter, wenn
/// die Ansicht zugeht; das Ergebnis landet im Speicher und `CadSkillZustand.stand` meldet es, damit offene Ansichten neu laden.
@MainActor enum CadAuswertung {
    private static var auftraege: [String: Task<(Cad.Entwurf?, String?), Never>] = [:]

    static func geaendert() { CadSkillZustand.shared.stand += 1 }

    /// Startet eine Auswertung für Entwurf id mit Franks nachricht. Läuft schon eine: ohne neue Nachricht die laufende; mit Nachricht
    /// danach eine eigene, damit Franks Antwort nie verloren geht (Astra sieht sie im nächsten Zug mit dem Ergebnis der laufenden).
    static func starten(_ id: String, _ nachricht: String) -> Task<(Cad.Entwurf?, String?), Never> {
        if let alt = auftraege[id] {
            guard !nachricht.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return alt }
            return Task { @MainActor in
                _ = await alt.value
                return await starten(id, nachricht).value
            }
        }
        let z = CadSkillZustand.shared
        z.laeuft[id] = Date()
        z.fehler[id] = nil
        geaendert()
        let t = Task { () -> (Cad.Entwurf?, String?) in
            defer {
                z.laeuft[id] = nil
                auftraege[id] = nil
                geaendert()
            }
            do {
                guard let vorher = await Task.detached(operation: { CadSpeicher.laden(id) }).value else { throw Cad.Fehler(text: "Den Entwurf gibt es nicht mehr.") }
                let jetzt = Cad.jetztMs()
                @Sendable func mitNachricht(_ e: Cad.Entwurf) -> Cad.Entwurf {
                    guard !nachricht.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return e }
                    var n = e
                    n.verlauf.append(Cad.Verlaufseintrag(rolle: "frank", text: nachricht, zeit: jetzt))
                    return n
                }
                let antwort = try await CadExport.astraFragen(mitNachricht(vorher), nachricht)
                // Auf den neuesten Stand anwenden, in der Schreibreihe: Werte, die Frank währenddessen eingetragen hat, bleiben.
                guard let neu = try await CadSpeicher.aendern(id, { akt in
                    let erg = try Cad.CadAstra.uebernehmen(mitNachricht(akt), antwort)
                    return erg.planNeu && erg.entwurf.nichtAbbildbar.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                        ? erg.entwurf.versionSichern("Astra-Auswertung").entwurf : erg.entwurf
                }) else { throw Cad.Fehler(text: "Den Entwurf gibt es nicht mehr.") }
                log("aktion", "Drucker-Skill: Astra-Auswertung fertig", wo: "Drucker-Skill")
                return (neu, nil)
            } catch {
                let text = "Auswertung fehlgeschlagen: " + error.localizedDescription
                z.fehler[id] = text
                log("fehler", "Drucker-Skill: Auswertung", wo: "Drucker-Skill", fehler: error.localizedDescription, ursache: error)
                return (nil, text)
            }
        }
        auftraege[id] = t
        return t
    }
}

/// Was der CAD Skill aus dem laufenden Gespräch braucht: die Fotos der letzten Nachrichten, das Foto in der Eingabeblase und den
/// Entwurf, an dem gerade gearbeitet wird.
enum CadSitzung {
    private static var aktuellDatei: URL { CadSpeicher.wurzel.appendingPathComponent("aktuell.txt") }

    /// Das Bild, das noch in der Eingabeblase liegt (noch nicht gesendet), mit dem Gespräch der Blase. Die Blase meldet es mit `blaseMelden`.
    @MainActor private static var blase: (gespraech: UUID?, bild: Data)?
    /// Leert die Blase, wenn der CAD Skill ihr Foto übernommen hat (setzt die Blase).
    @MainActor static var blaseLeeren: (() -> Void)?

    @MainActor static func blaseMelden(gespraech: UUID?, bild: Data?) { blase = bild.map { (gespraech, $0) } }

    /// Das Gespräch des laufenden Werkzeugaufrufs (nicht das gerade angezeigte: Sprachschleife und Hintergrundläufe arbeiten auch,
    /// während Frank anderswo ist).
    @MainActor private static func laufGespraech(_ kennung: JarvisAgent.FranksNachricht?) -> Gespraech? {
        guard let k = kennung else { return nil }
        if let a = AppSteuerung.shared.gespraech, a.id == k.gespraech { return a }
        return GespraechsSpeicher.shared.alle.first { $0.id == k.gespraech }
    }

    /// Bilder aus Franks Nachrichten des Gesprächs, aus dem der Aufruf kommt (höchstens die letzten 12).
    @MainActor static func bilderImGespraech(_ kennung: JarvisAgent.FranksNachricht?) -> [Data] {
        guard let g = laufGespraech(kennung) else { return [] }
        return Array(g.nachrichten.filter { $0.rolle == .frank }.compactMap(\.bild).suffix(12))
    }

    /// Das Bild, das noch in der Eingabeblase liegt, nur wenn die Blase zu genau diesem Gespräch gehört.
    @MainActor static func offenesBild(_ kennung: JarvisAgent.FranksNachricht?) -> Data? {
        guard let g = laufGespraech(kennung), let b = blase, b.gespraech == g.id else { return nil }
        return b.bild
    }

    @MainActor static func offenesEntfernen() { blase = nil; blaseLeeren?() }

    static func aktuell() -> String? {
        guard let id = try? String(contentsOf: aktuellDatei, encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines),
              CadSpeicher.laden(id) != nil else { return nil }
        return id
    }

    static func setzeAktuell(_ id: String) { try? Data(id.utf8).write(to: aktuellDatei, options: .atomic) }
}

/// Die Dateien genau einer Version: Zeichnung, Maßtabelle, Quellen und – wenn alle Maße gemessen sind – CAD- und Druckdateien.
struct CadPaket {
    let version: Cad.CadVersion
    let entwurf: Cad.Entwurf
    let dateien: [URL]
    let cadDateien: Bool
    let pruefung: Cad.Pruefung
    func datei(_ endung: String) -> URL? { dateien.first { $0.lastPathComponent.lowercased().hasSuffix(endung.lowercased()) } }
}

enum CadExport {
    static func stand(_ ms: Int64) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "de_DE"); f.dateFormat = "dd.MM.yyyy, HH:mm 'Uhr'"
        return f.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    static func dateiname(_ e: Cad.Entwurf, _ v: Cad.CadVersion) -> String {
        let roh = e.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Teil" : e.name
        var n = roh.replacingOccurrences(of: #"[^\p{L}\p{N} _-]"#, with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: " ", with: "_")
        if n.count > 40 { n = String(n.prefix(40)) }
        return (n.isEmpty ? "Teil" : n) + "_V\(v.nr)"
    }

    /// Erzeugt die Dateien der Version v aus basis; alle Inhalte stammen aus genau dieser Version.
    static func paket(_ basis: Cad.Entwurf, _ v: Cad.CadVersion) throws -> CadPaket {
        let e = basis.mitVersion(v)
        let ordner = CadSpeicher.ordner(e.id).appendingPathComponent("v\(v.nr)", isDirectory: true)
        try? FileManager.default.removeItem(at: ordner)
        try FileManager.default.createDirectory(at: ordner, withIntermediateDirectories: true)
        let name = dateiname(e, v)
        let pr = Cad.pruefen(e)
        let g = Cad.geometrie(e)
        var liste: [URL] = []
        func schreib(_ endung: String, _ daten: Data) throws { let p = ordner.appendingPathComponent(name + endung); try daten.write(to: p); liste.append(p) }
        try schreib("_Masstabelle.md", Data(Cad.CadDateien.masstabelle(e, v.nr).utf8))
        try schreib("_Quelle.json", Data(Cad.CadDateien.quelle(e, v.nr).utf8))
        if let g {
            try schreib("_Zeichnung.pdf", Cad.CadPdf.seite(e, g, v, stand(v.zeit)))
            try schreib("_Zeichnung.svg", Data(Cad.ZeichnungsBlatt.svg(e, g, v.nr, stand(v.zeit)).utf8))
        }
        let cad = g != nil && pr.exportbereit
        if let g, cad {
            let n = Cad.netz(g)
            let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
            let zeit = f.string(from: Date(timeIntervalSince1970: Double(v.zeit) / 1000))
            // STEP nur mit echten Flächen (Ebenen, Zylinder); Freiformen gehen als 3MF/STL.
            if case .freiform = g.plan {} else {
                let step = try Cad.StepExport.schreiben(g, "\(e.name) V\(v.nr)", zeit)
                try schreib(".step", step.data(using: .isoLatin1) ?? Data(step.utf8))
            }
            try schreib(".3mf", Cad.CadDateien.dreiMf(n, "\(e.name) V\(v.nr)"))
            try schreib(".stl", Cad.CadDateien.stl(n, "\(e.name) V\(v.nr)"))
            try schreib(".scad", Data(Cad.CadDateien.scad(e, g).utf8))
        }
        return CadPaket(version: v, entwurf: e, dateien: liste, cadDateien: cad, pruefung: pr)
    }

    /// Legt die Dateien in der Ablage unter „CAD: <Name> V<n> (id4)“ ab; sie gleichen sich mit Handy und Windows ab.
    static func inAblage(_ p: CadPaket, _ fotos: [URL]) async throws -> String {
        // Mit Kurzkennung des Entwurfs: Zwei Teile gleichen Namens landen nie im selben Ablage-Eintrag.
        let titel = "CAD: \(p.entwurf.name) V\(p.version.nr) (\(p.entwurf.id.prefix(4)))"
        try await AblageAbgleich.shared.dateienAlsEintrag(titel: titel, dateien: p.dateien + fotos, herkunft: "Drucker-Skill", beschreibung: "Version \(p.version.nr), Maße in mm")
        return titel
    }

    /// Öffnet die STEP-Datei (sonst 3MF) der Version mit dem Programm, das macOS dafür kennt; false, wenn keins zuständig ist.
    @MainActor static func inCadOeffnen(_ p: CadPaket) -> Bool {
        for d in [p.datei(".step"), p.datei(".3mf")].compactMap({ $0 }) where NSWorkspace.shared.urlForApplication(toOpen: d) != nil {
            if NSWorkspace.shared.open(d) { return true }
        }
        return false
    }

    /// Zeigt den Ordner der Version im Finder mit der Zeichnung markiert (zum Weitergeben an CAD, Slicer, Mail …).
    @MainActor static func ordnerZeigen(_ p: CadPaket) {
        guard let d = p.datei(".step") ?? p.datei("_Zeichnung.pdf") ?? p.dateien.first else { return }
        NSWorkspace.shared.activateFileViewerSelecting([d])
    }

    /// Auftragstext für den Jarvis-Programmierer zu genau dieser Version.
    static func programmiererAuftrag(_ p: CadPaket, _ mitFotos: Int, _ ablage: String?) -> String {
        let e = p.entwurf
        var b = "Weiterbearbeitung eines Teils aus dem Jarvis-Plugin „Drucker-Skill“: \(e.name), Version \(p.version.nr) (\(stand(p.version.zeit))).\n"
        b += "Angehängt sind ausschließlich Dateien dieser Version: " + p.dateien.map(\.lastPathComponent).joined(separator: ", ")
        if mitFotos > 0 { b += " sowie \(mitFotos) von mir ausgewählte Referenzfoto(s)" }
        b += ".\n"
        // Am Mac gibt es keine Dateianhänge an den Programmierer: Die Dateien liegen in der Ablage (gleicht sich mit allen Geräten ab) und hier im Ordner.
        if let ablage, let erste = p.dateien.first {
            b += "Die Dateien liegen in der Jarvis-Ablage unter „\(ablage)“ und auf dem Mac im Ordner \(erste.deletingLastPathComponent().path).\n"
        }
        if !p.cadDateien { b += "STEP, 3MF und STL fehlen, weil noch nicht alle Maße gemessen bzw. widerspruchsfrei sind; die parametrische Quelle (JSON) und die Zeichnung sind dabei.\n" }
        b += "Alle Maße in mm. Gemessene oder festgelegte Werte sind verbindlich; GESCHÄTZT, VORSCHLAG und OFFEN sind nicht gemessen und dürfen nicht als Messwert gelten.\n\n"
        b += Cad.CadDateien.masstabelle(e, p.version.nr).components(separatedBy: "\n").dropFirst(4).joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines) + "\n\n"
        b += "Bitte bearbeite das Teil so weiter, wie ich es dir unten sage, und bereite die Druckdatei (3MF) für den vorhandenen Slicer- und Druckweg vor. "
        b += "Starte keinen Druck automatisch; der Druckstart bleibt bei mir.\n\nWas geändert werden soll: "
        return b
    }

    /// Fragt Astra mit allen Fotos des Entwurfs; Rückgabe: Astras rohe Antwort.
    static func astraFragen(_ e: Cad.Entwurf, _ nachricht: String) async throws -> String {
        var inhalt: [JSONObjekt] = [["type": "input_text", "text": Cad.CadAstra.anfrage(e, nachricht)]]
        for n in e.fotos.suffix(8) {
            if let d = try? Data(contentsOf: CadSpeicher.foto(e.id, n)) {
                inhalt.append(["type": "input_image", "image_url": "data:image/jpeg;base64," + d.base64EncodedString()])
            }
        }
        let rumpf: JSONObjekt = [
            "model": ModellPflicht.astra,
            "instructions": Cad.CadAstra.ANWEISUNG,
            "input": [["role": "user", "content": inhalt] as JSONObjekt],
            "reasoning": ["effort": "high"],
        ]
        // Modellpflicht: Die Antwort gilt nur, wenn der Server GPT-6.3 Astra bestätigt (nie still ein anderes Modell).
        let a = try await ModellPflicht.$aktuell.withValue(.astraPflichtig) { try await OpenAIKlient.responsesZug(rumpf) }
        let text = a.elemente.filter { ($0["type"] as? String) == "message" }
            .map { m in (m["content"] as? [JSONObjekt] ?? []).map { $0["text"] as? String ?? "" }.joined() }
            .joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { throw Cad.Fehler(text: "Astra hat keine Antwort geliefert.") }
        return text
    }
}

/// Drucker-Skill im Gespräch (früher „CAD Skill“; Text und Sprache), Handy `faehigkeit/CadSkillFaehigkeit.kt`: starten mit Fotos oder einer Objektidee,
/// Maße per Buchstabe setzen, Astra antworten, Stand lesen, in der App zeigen. Nur im Gespräch mit Frank und nur auf ausdrücklichen Wunsch.
enum CadWerkzeuge {
    static let hinweise =
        "Drucker-Skill (so heißt der frühere „CAD Skill“ in Jarvis) nur, wenn Frank ihn nennt (sinngemäß, auch „Druckerskill“, „Drucker Skill“) " +
        "oder ein laufendes Drucker-Skill-Gespräch fortsetzt (Maß mit Buchstabe wie „A ist 42 Millimeter“, Antwort auf Fragen zum Entwurf). " +
        "Nennt Frank den „CAD Skill“, meint er den Skill im CLI am Rechner, nicht dieses Werkzeug. " +
        "Gewöhnliche Fotos oder Fragen nie damit bearbeiten. Geschätzte oder vorgeschlagene Maße nie als gemessen bezeichnen; Rückfragen des Skills an Frank weitergeben."

    private static func textFeld(_ beschreibung: String, _ werte: [String]? = nil) -> JSONObjekt {
        var o: JSONObjekt = ["type": "string", "description": beschreibung]
        if let werte { o["enum"] = werte }
        return o
    }

    static let alle: [LokalesWerkzeug] = [
        LokalesWerkzeug(definition: WerkzeugDefinition(
            name: "drucker_skill",
            beschreibung: "Jarvis: Drucker-Skill am Mac (früher „CAD Skill“). aktion starten: neuer Entwurf mit Astra; fotos=true nimmt die Fotos aus diesem Gespräch bzw. der Eingabe " +
                "(„Wir nutzen den Drucker-Skill für diese Fotos“), sonst idee = Franks Beschreibung („Mach mit dem Drucker-Skill einen Entwurf für einen Abstandshalter …“). " +
                "aktion mass: buchstabe, wert, einheit (Standard mm) setzt Franks Wert („A ist 42 Millimeter“, „B auf 3,5 cm“). " +
                "aktion antwort: text an den Konstrukteur (Astra), etwa Antworten auf seine Fragen oder Geometrie-Wünsche. " +
                "aktion vorschlag_uebernehmen: buchstaben, nur wenn Frank Vorschläge ausdrücklich übernehmen will. aktion stand: Maßtabelle, Fragen, Prüfung. " +
                "aktion oeffnen: Entwurf in der App zeigen (Ansichten, 3D). Ohne entwurf gilt der aktuelle Entwurf. " +
                "aktion mass_seite: öffnet das Artefakt (die Maß-Seite) eines Teils vom Handy oder eines Projekts auf diesem Mac im Browser, name = Name des Teils, ohne name das neueste („Öffne das Artefakt vom Elefanten“, „zeig mir mein letztes Druckteil“). " +
                "aktion teile: alle Teile im Drucker-Skill am Handy und Tablet mit Stand. aktion ergaenzung: text zu einem Teil vom Handy (name) an den CAD Skill schicken („Sag dem CAD Skill, der Elefant soll größer werden“). " +
                "aktion neu_einlesen: alle Fotos und Beschreibungen dieses Teils noch einmal schicken, die neue Form ersetzt die alte; beides nur auf Franks ausdrücklichen Wunsch. Sind mehrere Rechner online, fragt das Werkzeug zurück: Frag Frank, an welchen, und ruf mit rechner erneut auf; wähle nie selbst. " + hinweise,
            schema: ["type": "object", "properties": [
                "aktion": textFeld("starten, mass, antwort, vorschlag_uebernehmen, stand, oeffnen, mass_seite, teile, ergaenzung oder neu_einlesen.", ["starten", "mass", "antwort", "vorschlag_uebernehmen", "stand", "oeffnen", "mass_seite", "teile", "ergaenzung", "neu_einlesen"]),
                "fotos": ["type": "boolean", "description": "Bei starten: true = Fotos aus diesem Gespräch und der Eingabe übernehmen."] as JSONObjekt,
                "idee": textFeld("Bei starten ohne Fotos: Franks Beschreibung des Objekts, möglichst wörtlich."),
                "name": textFeld("Optional: kurzer Name des Teils; bei mass_seite, ergaenzung und neu_einlesen der Name des Teils."),
                "buchstabe": textFeld("Bei mass: der Maßbuchstabe, etwa A."),
                "wert": ["type": "number", "description": "Bei mass: der Zahlenwert."] as JSONObjekt,
                "einheit": textFeld("Bei mass: mm (Standard), cm, m oder zoll.", ["mm", "cm", "m", "zoll"]),
                "text": textFeld("Bei antwort, ergaenzung und neu_einlesen: Franks Antwort oder Wunsch, möglichst wörtlich."),
                "buchstaben": ["type": "array", "items": ["type": "string"] as JSONObjekt, "description": "Bei vorschlag_uebernehmen: Buchstaben oder [\"alle\"]."] as JSONObjekt,
                "entwurf": textFeld("Optional: Name eines anderen gespeicherten Entwurfs."),
                "rechner": textFeld("Bei ergaenzung und neu_einlesen, nur wenn Frank einen Rechner nennt oder auf die Rückfrage geantwortet hat: mac, windows (HP-Laptop) oder power (Power-PC).", ["mac", "windows", "power"]),
                "trotzdem": ["type": "boolean", "description": "Nur bei neu_einlesen und ergaenzung, wenn Frank nach der Warnung vor einer noch laufenden Sitzung ausdrücklich zustimmt."] as JSONObjekt,
            ] as JSONObjekt, "required": ["aktion"]])) { a in
            // Astra nur fürs Entwerfen (Handy 1.8.1094): Maße setzen, Vorschläge übernehmen, Stand lesen und Öffnen gehen mit jedem Modell.
            if astraAktionen.contains(a["aktion"] as? String ?? ""), let nein = AstraPflicht.pruefen("Das Entwerfen im Drucker-Skill") { return nein }
            return await ausfuehren(a)
        },
    ]

    private static let astraAktionen: Set<String> = ["starten", "antwort"]

    private static func fehler(_ t: String) -> WerkzeugErgebnis { WerkzeugErgebnis(text: t, fehler: true) }

    private static func ausfuehren(_ a: JSONObjekt) async -> WerkzeugErgebnis {
        if AgentenKanal.imLauf { return fehler("Den Drucker-Skill nutzt Jarvis nur im Gespräch mit Frank, nicht im Agentenkanal oder in Hintergrund-Aufträgen.") }
        // Das Gespräch des Aufrufs, solange der Lauf-Kontext noch da ist.
        let kennung = JarvisAgent.franksNachricht
        switch a["aktion"] as? String ?? "" {
        case "starten": return await starten(a, kennung)
        case "mass":
            switch mitEntwurf(a) { case .success(let e): return await masseSetzen(e, a); case .failure(let f): return f.ergebnis }
        case "antwort":
            switch mitEntwurf(a) {
            case .success(let e):
                let t = (a["text"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                return t.isEmpty ? fehler("Bitte den Text für den Konstrukteur angeben.") : await auswerten(e, t)
            case .failure(let f): return f.ergebnis
            }
        case "vorschlag_uebernehmen":
            switch mitEntwurf(a) { case .success(let e): return await vorschlaege(e, a); case .failure(let f): return f.ergebnis }
        case "oeffnen":
            switch mitEntwurf(a) {
            case .success(let e):
                await MainActor.run { CadSkillStart.zeigen(e.id) }
                return WerkzeugErgebnis(text: "Der Entwurf „\(e.name)“ ist in Jarvis geöffnet (Ansichten, Maße, 3D-Vorschau, Übergabe).")
            case .failure(let f): return f.ergebnis
            }
        case "teile":
            await DruckerHandy.shared.laden(erzwingen: true)
            let (teile, meldung) = await MainActor.run { (DruckerHandy.shared.teile, DruckerHandy.shared.meldung) }
            return WerkzeugErgebnis(text: (meldung.isEmpty ? "" : meldung + "\n") + (teile.isEmpty ? "Keine Teile im Drucker-Skill." : teile.map { "„\($0.name)“: \($0.stand)" }.joined(separator: "\n")))
        case "ergaenzung", "neu_einlesen":
            await DruckerHandy.shared.laden()
            let (teil, frage) = await DruckerHandy.shared.zuName(a["name"] as? String ?? "")
            if let frage { return fehler(frage) }
            guard let teil else {
                let da = await MainActor.run { DruckerHandy.shared.teile }
                return fehler("Welches Teil? Vorhanden: " + da.prefix(8).map { "„\($0.name)“" }.joined(separator: ", "))
            }
            let e = await DruckerHandy.shared.abschicken(teil.id, text: a["text"] as? String ?? "", neu: a["aktion"] as? String == "neu_einlesen", trotzdem: a["trotzdem"] as? Bool ?? false, rechner: a["rechner"] as? String ?? "")
            return e.ok ? WerkzeugErgebnis(text: e.text) : fehler(e.text)
        case "mass_seite":
            let wunsch = (a["name"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            await DruckerHandy.shared.laden()
            let projekte = CadProjekte.alle()
            let vomHandyAlle = await MainActor.run { DruckerHandy.shared.teile }
            // Der genaue Name geht vor, am Handy wie auf diesem Mac: „Halter“ meint nicht den „Kabelhalter“.
            let genauHier = !vomHandyAlle.contains { $0.name.caseInsensitiveCompare(wunsch) == .orderedSame } && projekte.contains { $0.name.caseInsensitiveCompare(wunsch) == .orderedSame }
            var vomHandy: HandyTeil?, rueckfrage: String?
            if !genauHier { let zu = await DruckerHandy.shared.zuName(wunsch); vomHandy = zu.teil; rueckfrage = zu.frage }
            if let rueckfrage { return fehler(rueckfrage) }
            let neuestes = vomHandyAlle.first { $0.modell }
            if let t = vomHandy ?? (wunsch.isEmpty ? neuestes : nil) {
                if let grund = await DruckerHandy.shared.artefaktOeffnen(t.id) { return fehler(grund) }
                return WerkzeugErgebnis(text: "Das Artefakt von „\(t.name)“ ist im Browser geöffnet.")
            }
            let genau = projekte.first { $0.name.caseInsensitiveCompare(wunsch) == .orderedSame }
            let teils = projekte.filter { wunsch.isEmpty || $0.name.range(of: wunsch, options: .caseInsensitive) != nil }
            if genau == nil, !wunsch.isEmpty, Set(teils.map(\.name)).count > 1 {
                return fehler("Mehrere Projekte passen zu „\(wunsch)“: " + teils.prefix(8).map { "„\($0.name)“" }.joined(separator: ", ") + ". Frag Frank, welches er meint.")
            }
            guard let p = genau ?? teils.first else {
                return fehler(projekte.isEmpty ? "Auf diesem Rechner gibt es noch keine Projekte vom CAD Skill."
                    : "Ein Projekt „\(wunsch)“ gibt es auf diesem Rechner nicht. Vorhanden: " + projekte.prefix(8).map { "„\($0.name)“" }.joined(separator: ", "))
            }
            if let grund = await CadProjekte.seiteOeffnen(p) { return fehler(grund) }
            return WerkzeugErgebnis(text: "Die Maß-Seite von „\(p.name)“ ist im Browser geöffnet.")
        default:
            switch mitEntwurf(a) { case .success(let e): return WerkzeugErgebnis(text: zusammenfassung(e)); case .failure(let f): return f.ergebnis }
        }
    }

    private struct Absage: Error { let ergebnis: WerkzeugErgebnis }

    private static func mitEntwurf(_ a: JSONObjekt) -> Result<Cad.Entwurf, Absage> {
        let gesucht = (a["entwurf"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let e: Cad.Entwurf
        if !gesucht.isEmpty {
            let alle = CadSpeicher.alle()
            guard let t = alle.first(where: { $0.name.range(of: gesucht, options: .caseInsensitive) != nil }) else {
                let vorhanden = alle.prefix(8).map { "„\($0.name)“" }.joined(separator: ", ")
                return .failure(Absage(ergebnis: fehler("Einen Entwurf „\(gesucht)“ gibt es nicht. Vorhanden: " + (vorhanden.isEmpty ? "keiner" : vorhanden))))
            }
            e = t
        } else {
            guard let id = CadSitzung.aktuell(), let t = CadSpeicher.laden(id) else {
                return .failure(Absage(ergebnis: fehler("Es gibt noch keinen aktuellen Entwurf im Drucker-Skill. Starte ihn mit Fotos oder einer Objektidee (aktion starten).")))
            }
            e = t
        }
        CadSitzung.setzeAktuell(e.id)
        return .success(e)
    }

    private static func starten(_ a: JSONObjekt, _ kennung: JarvisAgent.FranksNachricht?) async -> WerkzeugErgebnis {
        let idee = (a["idee"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let mitFotos = Cad.wahr(a["fotos"])
        let offen = mitFotos ? await MainActor.run { CadSitzung.offenesBild(kennung) } : nil
        var quellen = mitFotos ? await MainActor.run { CadSitzung.bilderImGespraech(kennung) } : []
        if let offen, !quellen.contains(offen) { quellen.append(offen) }
        if mitFotos && quellen.isEmpty && idee.isEmpty {
            return fehler("In diesem Gespräch und in der Eingabe liegen keine Fotos. Frank soll Fotos anhängen (Bild auswählen oder Bildschirmfoto) oder die Objektidee beschreiben.")
        }
        if !mitFotos && idee.isEmpty { return fehler("Bitte Fotos (fotos=true) oder eine Objektidee (idee) angeben.") }
        var e = CadSpeicher.neu()
        let namen = quellen.compactMap { CadSpeicher.fotoUebernehmen(e.id, $0) }
        if offen != nil { await MainActor.run { CadSitzung.offenesEntfernen() } }
        let name = (a["name"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if !name.isEmpty { e.name = String(name.prefix(60)) }
        e.fotos = namen
        e.ausIdee = namen.isEmpty
        e.idee = idee
        let fertig = e
        await CadSpeicher.einreihen { CadSpeicher.speichern(fertig) }
        CadSitzung.setzeAktuell(e.id)
        await MainActor.run { CadAuswertung.geaendert() }
        log("aktion", "Drucker-Skill: im Gespräch gestartet, \(namen.count) Foto(s)" + (namen.isEmpty ? ", aus Objektidee" : ""), wo: "Drucker-Skill")
        return await auswerten(e, idee)
    }

    private static func auswerten(_ e: Cad.Entwurf, _ nachricht: String) async -> WerkzeugErgebnis {
        if e.fotos.isEmpty && e.idee.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && nachricht.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return fehler("Der Entwurf hat weder Fotos noch eine Beschreibung.")
        }
        let lauf = await MainActor.run { CadAuswertung.starten(e.id, nachricht) }
        // Höchstens 100 Sekunden warten; die Auswertung läuft danach weiter und landet im Entwurf.
        let ergebnis: (Cad.Entwurf?, String?)? = await withTaskGroup(of: (Cad.Entwurf?, String?)?.self) { g in
            g.addTask { await lauf.value }
            g.addTask { try? await Task.sleep(for: .seconds(100)); return nil }
            let erstes = await g.next() ?? nil
            g.cancelAll()
            return erstes
        }
        guard let ergebnis else {
            return WerkzeugErgebnis(text: "Der Konstrukteur (GPT-6.3 Astra) arbeitet noch an „\(e.name)“. Das Ergebnis kommt in den Entwurf; frag gleich mit aktion stand nach.")
        }
        if let neu = ergebnis.0 { return WerkzeugErgebnis(text: zusammenfassung(neu)) }
        return fehler(ergebnis.1 ?? "Auswertung fehlgeschlagen.")
    }

    private static func masseSetzen(_ e: Cad.Entwurf, _ a: JSONObjekt) async -> WerkzeugErgebnis {
        let b = (a["buchstabe"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard let m = e.mass(b) else {
            return fehler("Im Entwurf „\(e.name)“ gibt es kein Maß \(b). Vorhanden: " + e.masse.map { "\($0.buchstabe) (\($0.name))" }.joined(separator: ", "))
        }
        guard let roh = Cad.zahl(a["wert"]), roh > 0 else { return fehler("Bitte einen Wert größer als 0 angeben.") }
        let faktor: Double
        switch (a["einheit"] as? String ?? "").lowercased() {
        case "cm": faktor = 10
        case "m": faktor = 1000
        case "zoll", "inch", "in": faktor = 25.4
        default: faktor = 1
        }
        let wert = roh * faktor
        let neu = try? await CadSpeicher.aendern(e.id) { akt in
            var n = akt
            n.masse = akt.masse.map { x in var y = x; if y.buchstabe == b { y.wert = wert }; return y }
            n.geaendert = Cad.jetztMs()
            return n
        }
        guard let neu else { return fehler("Den Entwurf „\(e.name)“ gibt es nicht mehr.") }
        await MainActor.run { CadAuswertung.geaendert() }
        return WerkzeugErgebnis(text: "\(b) (\(m.name)) = \(Cad.mm(wert)) mm übernommen" + (m.wert.map { " (vorher \(Cad.mm($0)) mm)" } ?? "") +
            ". Maßtabelle, Ansichten und 3D-Vorschau sind aktualisiert.\n\n" + zusammenfassung(neu))
    }

    private static func vorschlaege(_ e: Cad.Entwurf, _ a: JSONObjekt) async -> WerkzeugErgebnis {
        let liste = (a["buchstaben"] as? [Any] ?? []).map { Cad.text($0).trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }
        let alleWahl = liste.isEmpty || liste.contains("ALLE")
        let betroffen = e.masse.filter { $0.wert == nil && $0.schaetzung != nil && (alleWahl || liste.contains($0.buchstabe)) }
        if betroffen.isEmpty { return WerkzeugErgebnis(text: "Es gibt keine offenen Vorschläge oder Schätzungen zu übernehmen.") }
        let buchstaben = Set(betroffen.map(\.buchstabe))
        let neu = try? await CadSpeicher.aendern(e.id) { akt in
            var n = akt
            n.masse = akt.masse.map { m in
                var x = m
                if buchstaben.contains(m.buchstabe) && m.wert == nil, let s = m.schaetzung { x.wert = s; x.festgelegt = true }
                return x
            }
            n.geaendert = Cad.jetztMs()
            return n
        }
        guard let neu else { return fehler("Den Entwurf „\(e.name)“ gibt es nicht mehr.") }
        await MainActor.run { CadAuswertung.geaendert() }
        return WerkzeugErgebnis(text: "Als festgelegt übernommen (nicht gemessen): " + betroffen.map { "\($0.buchstabe) = \(Cad.mm($0.schaetzung!)) mm" }.joined(separator: ", ") +
            ".\n\n" + zusammenfassung(neu))
    }

    /// Stand für das Modell: Maße mit Status (nie geschätzt als gemessen), Fragen, Prüfung.
    static func zusammenfassung(_ e: Cad.Entwurf) -> String {
        let p = Cad.pruefen(e)
        var b = "Drucker-Skill – Entwurf „\(e.name)“ (" + (e.ausIdee ? "aus Objektidee, Werte sind Vorschläge bis Frank sie festlegt" : "aus \(e.fotos.count) Foto(s)") + ")"
        if let v = e.versionen.last { b += ", Version \(v.nr)" }
        b += ".\n"
        if !e.erkannt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { b += e.erkannt + "\n" }
        if !e.nichtAbbildbar.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { b += "Nicht abbildbar: \(e.nichtAbbildbar)\n" }
        if e.bauplan != nil {
            b += "Maße (mm):\n"
            let benutzt = e.benutzt
            for m in e.masse where benutzt.contains(m.buchstabe) {
                b += "- \(m.buchstabe) \(m.name): "
                switch m.status {
                case .gemessen: b += "\(Cad.mm(m.wert!)) mm, \(e.wertWort(m))"
                case .geschaetzt: b += "≈ \(Cad.mm(m.schaetzung!)) mm, " + (m.schaetzart == .vorschlag ? "nur Vorschlag" : "nur geschätzt") + ", NICHT gemessen"
                case .fehlt: b += "offen"
                }
                if !m.messhinweis.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { b += " (\(m.messhinweis))" }
                b += "\n"
            }
        }
        if !e.fragen.isEmpty { b += "Offene Fragen des Konstrukteurs an Frank:\n"; for q in e.fragen { b += "- \(q.text)\n" } }
        if !e.annahmen.isEmpty { b += "Annahmen: " + e.annahmen.joined(separator: "; ") + "\n" }
        for w in p.widersprueche { b += "Widerspruch: \(w.text)\n" }
        if e.bauplan != nil {
            if p.exportbereit { b += "Alle Maße stehen fest; STEP, 3MF und STL sind in der App unter Übergabe und Export erhältlich.\n" }
            else { b += "Noch nicht festgelegt: " + p.ungemessen.joined(separator: ", ") + ". CAD-Dateien gibt es erst danach.\n" }
        }
        b += "Ansichten und 3D-Vorschau zeigt Jarvis in der App (aktion oeffnen)."
        return b
    }
}
