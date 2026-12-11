import Foundation

/// Dynamisches Antwortdesign (experimentell) nach Google A2UI, wie am Handy (ab 1.8.1036): Ein eigener Gestalter-Schritt beschreibt
/// nach der fertigen Textantwort eine Darstellung als flache Liste von Bausteinen mit Kennungen (A2UI-Nachricht `updateComponents`,
/// Protokoll v0.9). Dieser Prüfer ist die Schranke davor; gespeichert wird nur die geprüfte, kanonische Form (`kanonisch`) an der
/// Nachricht. Gezeichnet wird am Mac mit dem eigenen SwiftUI-Renderer (DynamischeAntwort.swift).
///
/// Sicherheit: nur die Bausteine aus `erlaubt`, reine Anzeige ohne Knöpfe, Aktionen, Datenbindung oder Code. Unbekannte oder
/// fehlerhafte Bausteine und fehlende Kinder fallen einzeln heraus (`Pruefung.ausgelassen`); Zyklen, überschrittene Grenzen oder
/// ein danach leeres Layout machen es ganz ungültig, die App zeigt dann den bisherigen Text.
enum A2uiLayout {
    static let protokoll = "v0.9"
    static let flaeche = "antwort"
    /// Kennung des Jarvis-Katalogs (Grundkatalog-Anzeige plus eigene Bausteine), wie A2UI sie in createSurface erwartet.
    static let katalog = "https://jarvis.frank.de/a2ui/catalogs/antwort/v1"

    /// Die Bausteine des Jarvis-Katalogs: A2UI-Grundkatalog (nur Anzeige) plus Tabelle, Diagramm (Balken, Linie, Kreis, Ring),
    /// Kennzahl, Fortschritt, Plakette, Merkmale, Hinweis, Quelle; Card trägt optional einen farbigen Ton.
    static let erlaubt: Set<String> = ["Text", "Image", "Row", "Column", "List", "Card", "Divider", "Table", "Chart", "Metric", "Progress", "Badge", "KeyValue", "Callout", "Source"]

    private static let maxBausteine = 300
    private static let maxTiefe = 10
    private static let maxText = 2_000
    private static let maxZeichenGesamt = 40_000
    private static let maxKinder = 40
    private static let maxSpalten = 12
    private static let maxZeilen = 80
    private static let maxPunkte = 48
    private static let maxReihen = 5
    private static let maxUrl = 2_000

    enum TextArt: String { case h1, h2, h3, h4, h5, body, caption }
    enum BildArt { case icon, avatar, klein, mittel, gross, kopf }
    enum DiagrammArt: String { case balken = "bar", linie = "line", kreis = "pie", ring = "donut" }
    enum Trend: String { case hoch = "up", runter = "down", gleich = "flat" }
    /// Bedeutungsfarben statt freier Farbwerte: So passen sie im hellen wie im dunklen Design.
    enum Ton: String { case info, positiv = "positive", warnung = "warning", negativ = "negative", akzent = "accent", neutral }
    struct Reihe: Hashable { let name: String; let werte: [Double] }

    /// Ein geprüfter Baustein. Nur diese Typen kann der Renderer zeichnen.
    indirect enum Knoten: Hashable, Sendable {
        case text(String, TextArt)
        case bild(url: String, beschreibung: String, art: BildArt)
        case zeile([Knoten])
        case spalte([Knoten])
        case liste([Knoten], waagerecht: Bool)
        /// ton nil = neutrale Glaskarte, sonst farbig hinterlegt.
        case karte(Knoten, ton: Ton?)
        case trenner
        case tabelle(spalten: [String], zeilen: [[String]])
        case diagramm(art: DiagrammArt, titel: String, beschriftungen: [String], reihen: [Reihe], einheit: String)
        case kennzahl(wert: String, bezeichnung: String, zusatz: String, trend: Trend?, ton: Ton?)
        /// Wert von max als Balken oder Ring (Zielerreichung, Erholung, Akku …).
        case fortschritt(bezeichnung: String, wert: Double, max: Double, zusatz: String, ton: Ton?, ring: Bool)
        /// Kleine farbige Marke („Unter Ziel“, „Gut“).
        case plakette(String, Ton)
        case merkmale([[String]])
        case hinweis(String, Ton)
        case quelle(titel: String, url: String)
        /// Nur beim Entstehen (`pruefenTeil`): ein schon genannter, aber noch nicht geschriebener Baustein. Nie gespeichert.
        case platzhalter
    }

    /// ganz = verletzt eine Grenze (Tiefe, Zyklus, Menge): kostet das ganze Layout, sonst nur den einen Baustein.
    private struct Ungueltig: Error { let grund: String; var ganz = false; init(_ g: String, ganz: Bool = false) { grund = g; self.ganz = ganz } }

    /// Ergebnis von `pruefen`: das Layout oder der Grund, warum es nicht gezeichnet wird; ausgelassen = einzeln verworfene Bausteine.
    struct Pruefung { let wurzel: Knoten?; let grund: String; var ausgelassen: [String] = [] }

    /// Liest das gespeicherte Layout; nil = nicht vorhanden, ungültig oder nicht unterstützt (dann bleibt es beim Text).
    static func lesen(_ roh: String?) -> Knoten? { pruefen(roh).wurzel }

    private final class Gemerkt: @unchecked Sendable {
        let lock = NSLock()
        var je: [String: Knoten?] = [:]
        var reihenfolge: [String] = []
    }
    private static let gemerkt = Gemerkt()

    /// Ein gespeichertes Layout zum Zeichnen: nur die kanonische Form (createSurface mit dem Jarvis-Katalog), je Layout nur einmal
    /// je Prozess geprüft (Scrollen durch lange Chats prüft nicht jedes Mal neu).
    static func lesenGespeichert(_ roh: String) -> Knoten? {
        guard istKanonisch(roh) else { return nil }
        if let k = gemerkt.lock.withLock({ gemerkt.je[roh] }) { return k }
        let k = lesen(roh)
        gemerkt.lock.withLock {
            if gemerkt.je.updateValue(k, forKey: roh) == nil { gemerkt.reihenfolge.append(roh) }
            while gemerkt.reihenfolge.count > 64 { gemerkt.je.removeValue(forKey: gemerkt.reihenfolge.removeFirst()) }
        }
        return k
    }

    private static func istKanonisch(_ roh: String) -> Bool {
        let t = roh.drop { $0.isWhitespace }
        return t.hasPrefix("[") && roh.contains("\"createSurface\"") && (roh.contains(katalog) || roh.contains(katalog.replacingOccurrences(of: "/", with: "\\/")))
    }

    /// Zwischenstand beim Entstehen: die bisher vollständig geschriebenen Bausteine, ab „root“ gebaut. Genannte, aber noch fehlende
    /// Kinder werden `.platzhalter`, damit eine Reihe nicht von einer auf drei Karten springt. Dieselben Prüfungen wie `pruefen`
    /// (Adressen nur mit adresseErlaubt); nil = noch kein root oder (noch) ungültig.
    static func pruefenTeil(_ bausteine: [Any], adresseErlaubt: @escaping (String) -> Bool) -> Knoten? {
        try? Leser(bausteine, adresseErlaubt: adresseErlaubt, teilweise: true).wurzel()
    }

    /// Prüft ein Layout. adresseErlaubt (nur beim Entstehen der Antwort): Bilder und Quellen, deren Adresse nicht wörtlich in einem
    /// Werkzeug-Ergebnis oder in Franks Frage stand, fallen heraus; leere Container danach ebenso.
    static func pruefen(_ roh: String?, adresseErlaubt: ((String) -> Bool)? = nil) -> Pruefung {
        guard let roh, !roh.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return Pruefung(wurzel: nil, grund: "kein Layout") }
        if roh.count > 200_000 { return Pruefung(wurzel: nil, grund: "zu groß") }
        do {
            let leser = try Leser(bausteineAus(roh), adresseErlaubt: adresseErlaubt)
            let w = try leser.wurzel()
            return Pruefung(wurzel: w, grund: "", ausgelassen: leser.ausgelassen)
        } catch let u as Ungueltig {
            return Pruefung(wurzel: nil, grund: u.grund)
        } catch {
            return Pruefung(wurzel: nil, grund: "kein gültiges JSON")
        }
    }

    /// Findet die Bausteinliste: eine A2UI-Nachricht `{"version":"v0.9","updateComponents":{…}}`, eine Folge solcher Nachrichten
    /// (Array, createSurface davor wird übersprungen), updateComponents selbst oder nur `{"components":[…]}`.
    private static func bausteineAus(_ roh: String) throws -> [Any] {
        let t = roh.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let daten = t.data(using: .utf8) else { throw Ungueltig("kein gültiges JSON") }
        let wert = try JSONSerialization.jsonObject(with: daten)
        if let folge = wert as? [Any] {
            // Wie in A2UI: Ein späteres updateComponents ersetzt Bausteine gleicher id; innerhalb einer Nachricht bleibt eine doppelte id ein Fehler.
            var alle: [(String, Any)] = []
            var position: [String: Int] = [:]
            var ohneId = 0
            for (i, n) in folge.enumerated() {
                guard let nachricht = n as? [String: Any] else { throw Ungueltig("Nachricht \(i) ist kein Objekt") }
                guard let teil = try komponentenListe(nachricht) else { continue }
                var inDieser = Set<String>()
                for b in teil {
                    let id = ((b as? [String: Any])?["id"] as? String) ?? ""
                    if !id.isEmpty && !inDieser.insert(id).inserted { throw Ungueltig("id \(id) doppelt") }
                    let schluessel = id.isEmpty ? "\u{0}\(ohneId)" : id
                    if id.isEmpty { ohneId += 1 }
                    if let p = position[schluessel] { alle[p] = (schluessel, b) } else { position[schluessel] = alle.count; alle.append((schluessel, b)) }
                }
            }
            if alle.isEmpty { throw Ungueltig("keine Bausteine") }
            return alle.map(\.1)
        }
        guard let o = wert as? [String: Any], let liste = try komponentenListe(o) else { throw Ungueltig("keine Bausteine") }
        return liste
    }

    private static func komponentenListe(_ o: [String: Any]) throws -> [Any]? {
        if let v = o["version"] as? String, !v.isEmpty, !v.hasPrefix("v0.9"), !v.hasPrefix("v1") { throw Ungueltig("Protokoll \(v) nicht unterstützt") }
        if o["deleteSurface"] != nil || o["updateDataModel"] != nil { throw Ungueltig("Datenmodell und Flächenwechsel nicht unterstützt") }
        let update = o["updateComponents"] as? [String: Any] ?? o
        return update["components"] as? [Any]
    }

    /// JSONSerialization liefert Wahrheitswerte und Zahlen beide als NSNumber: nur echte Zahlen zählen.
    fileprivate static func zahlWert(_ v: Any?) -> Double? {
        if let n = v as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() { return n.doubleValue }
        return nil
    }

    fileprivate static func alsText(_ v: Any) -> String? {
        if let s = v as? String { return s }
        if let n = v as? NSNumber {
            if CFGetTypeID(n) == CFBooleanGetTypeID() { return n.boolValue ? "true" : "false" }
            let d = n.doubleValue
            return d == d.rounded() && abs(d) < 1e15 ? String(Int64(d)) : String(d)
        }
        return nil
    }

    /// Baut den Baum ab „root“ (sonst dem ersten Baustein), prüft dabei jede Eigenschaft und alle Grenzen.
    private final class Leser {
        private var nachId: [String: [String: Any]] = [:]
        private var reihenfolge: [String] = []
        private var gebaut = 0
        private var zeichen = 0
        private let adresseErlaubt: ((String) -> Bool)?
        private let teilweise: Bool
        /// Einzelne fehlerhafte Inhaltsbausteine fallen heraus statt des ganzen Layouts; der Grund steht hier fürs Logbuch.
        var ausgelassen: [String] = []

        init(_ liste: [Any], adresseErlaubt: ((String) -> Bool)?, teilweise: Bool = false) throws {
            self.adresseErlaubt = adresseErlaubt
            self.teilweise = teilweise
            if liste.count > A2uiLayout.maxBausteine { throw Ungueltig("mehr als \(A2uiLayout.maxBausteine) Bausteine") }
            for (i, e) in liste.enumerated() {
                guard let b = e as? [String: Any] else { throw Ungueltig("Baustein \(i) ist kein Objekt") }
                guard let id = b["id"] as? String, !id.isEmpty else { throw Ungueltig("Baustein \(i) ohne id") }
                if nachId[id] != nil { throw Ungueltig("id \(id) doppelt") }
                nachId[id] = b; reihenfolge.append(id)
            }
        }

        func wurzel() throws -> Knoten {
            if teilweise && nachId["root"] == nil { throw Ungueltig("root fehlt noch") }
            guard let start = nachId["root"] != nil ? "root" : reihenfolge.first else { throw Ungueltig("keine Bausteine") }
            var pfad = Set<String>()
            guard let k = try knoten(start, 0, &pfad) else {
                throw Ungueltig(ausgelassen.isEmpty ? "nach dem Aussortieren nicht freigegebener Adressen leer" : "leer: " + String(ausgelassen.joined(separator: "; ").prefix(300)))
            }
            return k
        }

        /// nil = Baustein fällt heraus (Bild oder Quelle mit nicht freigegebener Adresse, danach leerer Container).
        private func knoten(_ id: String, _ tiefe: Int, _ pfad: inout Set<String>) throws -> Knoten? {
            if tiefe > A2uiLayout.maxTiefe { throw Ungueltig("zu tief verschachtelt", ganz: true) }
            if !pfad.insert(id).inserted { throw Ungueltig("Zyklus bei \(id)", ganz: true) }
            gebaut += 1
            if gebaut > A2uiLayout.maxBausteine { throw Ungueltig("zu viele Bausteine", ganz: true) }
            defer { pfad.remove(id) }
            guard let b = nachId[id] else { return teilweise ? .platzhalter : weg(id, "Baustein fehlt") }
            // Inhaltsfehler (unbekannter Typ, Aktion, kaputte Werte) kosten nur diesen Baustein; Grenzen und Zyklen das ganze Layout.
            do { return try inhalt(b, tiefe, &pfad) } catch let u as Ungueltig {
                if u.ganz { throw u }
                return weg(id, u.grund)
            }
        }

        private func weg(_ id: String, _ grund: String) -> Knoten? {
            if ausgelassen.count < 20 { ausgelassen.append("\(id): \(grund)") }
            return nil
        }

        private func s(_ b: [String: Any], _ k: String) -> String { b[k] as? String ?? "" }

        private func inhalt(_ roh: [String: Any], _ tiefe: Int, _ pfad: inout Set<String>) throws -> Knoten? {
            var b = roh
            let art = try self.art(&b)
            if !A2uiLayout.erlaubt.contains(art) { throw Ungueltig("Baustein \(art) nicht erlaubt") }
            // Keine Aktionen, keine Bindung an Daten oder Funktionen: reine Anzeige.
            if ["action", "actions", "onClick", "checks"].contains(where: { b[$0] != nil }) { throw Ungueltig("Aktionen nicht erlaubt") }
            switch art {
            case "Text": return .text(try text(b, "text", pflicht: true), textArt(s(b, "variant")))
            case "Image":
                let u = try url(b, "url")
                guard frei(u) else { return nil }
                let beschreibung = try text(b, "description")
                return .bild(url: u, beschreibung: beschreibung.isEmpty ? try text(b, "alt") : beschreibung, art: bildArt(s(b, "variant")))
            case "Row": return try kinder(b, tiefe, &pfad).map { .zeile($0) }
            case "Column": return try kinder(b, tiefe, &pfad).map { .spalte($0) }
            case "List": return try kinder(b, tiefe, &pfad).map { .liste($0, waagerecht: s(b, "direction") == "horizontal") }
            case "Card":
                let kind = s(b, "child")
                if kind.isEmpty { throw Ungueltig("Card ohne child") }
                return try knoten(kind, tiefe + 1, &pfad).map { .karte($0, ton: A2uiLayout.kartenTon(s(b, "tone"))) }
            case "Divider": return .trenner
            case "Table": return try tabelle(b)
            case "Chart": return try diagramm(b)
            case "Metric":
                let trend: Trend?
                switch s(b, "trend").lowercased() {
                case "up", "rising", "hoch": trend = .hoch
                case "down", "falling", "runter": trend = .runter
                case "flat", "stable", "gleich": trend = .gleich
                default: trend = nil
                }
                return .kennzahl(wert: try text(b, "value", pflicht: true), bezeichnung: try text(b, "label"), zusatz: try text(b, "caption"),
                                 trend: trend, ton: s(b, "tone").isEmpty ? nil : A2uiLayout.ton(s(b, "tone")))
            case "Progress": return try fortschritt(b)
            case "Badge": return .plakette(String(try text(b, "text", pflicht: true).prefix(40)), A2uiLayout.ton(s(b, "tone")))
            case "KeyValue": return try merkmale(b)
            case "Callout":
                let t = A2uiLayout.ton(s(b, "tone"))
                return .hinweis(try text(b, "text", pflicht: true), t == .neutral ? .info : t)
            case "Source":
                let u = try url(b, "url")
                guard frei(u) else { return nil }
                let titel = try text(b, "title")
                return .quelle(titel: titel.isEmpty ? u : titel, url: u)
            default: throw Ungueltig("Baustein \(art) nicht erlaubt")
            }
        }

        private func zahl(_ b: [String: Any], _ feld: String) -> Double? {
            let d: Double?
            if let n = A2uiLayout.zahlWert(b[feld]) { d = n }
            else if let t = b[feld] as? String {
                var x = t.replacingOccurrences(of: ",", with: ".").trimmingCharacters(in: .whitespaces)
                if x.hasSuffix("%") { x.removeLast() }
                d = Double(x.trimmingCharacters(in: .whitespaces))
            } else { d = nil }
            return d.flatMap { $0.isFinite ? $0 : nil }
        }

        private func fortschritt(_ b: [String: Any]) throws -> Knoten {
            guard let wert = zahl(b, "value") else { throw Ungueltig("Progress: value keine Zahl") }
            let max = zahl(b, "max") ?? 100
            if max <= 0 { throw Ungueltig("Progress: max nicht positiv") }
            return .fortschritt(bezeichnung: try text(b, "label"), wert: wert, max: max, zusatz: try text(b, "caption"),
                                ton: s(b, "tone").isEmpty ? nil : A2uiLayout.ton(s(b, "tone")), ring: s(b, "variant") == "ring")
        }

        /// A2UI v0.9 schreibt den Typ als Zeichenkette in „component“; ältere Entwürfe als einziges Schlüsselobjekt.
        private func art(_ b: inout [String: Any]) throws -> String {
            if let c = b["component"] as? String { return c }
            if let c = b["component"] as? [String: Any] {
                guard c.count == 1, let name = c.keys.first else { throw Ungueltig("Bausteintyp unklar") }
                if let p = c[name] as? [String: Any] { for (k, v) in p where b[k] == nil { b[k] = v } }
                return name
            }
            throw Ungueltig("Baustein ohne Typ")
        }

        private func frei(_ url: String) -> Bool { adresseErlaubt?(url) ?? true }

        private func kinder(_ b: [String: Any], _ tiefe: Int, _ pfad: inout Set<String>) throws -> [Knoten]? {
            let ids: [String]
            switch b["children"] {
            case let c as [Any]:
                ids = try c.map { guard let s = $0 as? String else { throw Ungueltig("Kind ist keine id") }; return s }
            // A2UI-Form {"explicitList": [...]}; Vorlagen mit Datenbindung („template“) gibt es hier nicht.
            case let c as [String: Any]:
                guard let l = c["explicitList"] as? [Any] else { throw Ungueltig("Kinder-Vorlagen nicht unterstützt") }
                ids = l.map { $0 as? String ?? "" }
            case nil: ids = []
            default: throw Ungueltig("children unklar")
            }
            if ids.count > A2uiLayout.maxKinder { throw Ungueltig("zu viele Kinder") }
            if ids.isEmpty { throw Ungueltig("leerer Container") }
            var liste: [Knoten] = []
            for id in ids { if let k = try knoten(id, tiefe + 1, &pfad) { liste.append(k) } }
            return liste.isEmpty ? nil : liste
        }

        /// Nur wörtliche Texte: eine Zeichenkette oder {"literalString": …}; Pfade ins Datenmodell gibt es nicht.
        private func text(_ b: [String: Any], _ feld: String, pflicht: Bool = false) throws -> String {
            let roh: String
            switch b[feld] {
            case nil, is NSNull:
                if pflicht { throw Ungueltig("\(feld) fehlt") }
                return ""
            case let o as [String: Any]:
                guard let l = o["literalString"] else { throw Ungueltig("\(feld) ist keine feste Zeichenkette") }
                roh = A2uiLayout.alsText(l) ?? ""
            case let v?:
                guard let t = A2uiLayout.alsText(v) else { throw Ungueltig("\(feld) unklar") }
                roh = t
            }
            let t = roh.trimmingCharacters(in: .whitespacesAndNewlines)
            if pflicht && t.isEmpty { throw Ungueltig("\(feld) leer") }
            if t.count > A2uiLayout.maxText { throw Ungueltig("\(feld) zu lang") }
            zeichen += t.count
            if zeichen > A2uiLayout.maxZeichenGesamt { throw Ungueltig("zu viel Text", ganz: true) }
            return t
        }

        /// Nur https-Adressen ohne Zugangsdaten: Bilder und Quellen kommen aus dem Netz, nie aus Dateien des Macs.
        private func url(_ b: [String: Any], _ feld: String) throws -> String {
            let u = try text(b, feld, pflicht: true)
            if u.count > A2uiLayout.maxUrl { throw Ungueltig("Adresse zu lang") }
            guard let k = URLComponents(string: u) else { throw Ungueltig("Adresse ungültig") }
            guard k.scheme?.lowercased() == "https", let host = k.host, !host.isEmpty, k.user == nil, k.password == nil else { throw Ungueltig("nur https-Adressen") }
            if !A2uiLayout.oeffentlich(host) { throw Ungueltig("nur öffentliche Hosts") }
            return u
        }

        private func zellen(_ a: [Any]?, _ max: Int, _ was: String) throws -> [String] {
            guard let a else { throw Ungueltig("\(was) fehlt") }
            if a.count > max { throw Ungueltig("\(was) zu viele") }
            return try a.map { v in
                let t: String
                if v is NSNull { t = "" } else if let x = A2uiLayout.alsText(v) { t = x.trimmingCharacters(in: .whitespacesAndNewlines) } else { throw Ungueltig("\(was): Zelle unklar") }
                if t.count > A2uiLayout.maxText { throw Ungueltig("\(was): Zelle zu lang") }
                zeichen += t.count
                if zeichen > A2uiLayout.maxZeichenGesamt { throw Ungueltig("zu viel Text", ganz: true) }
                return t
            }
        }

        private func tabelle(_ b: [String: Any]) throws -> Knoten {
            let spalten = try zellen(b["columns"] as? [Any], A2uiLayout.maxSpalten, "columns")
            if spalten.isEmpty { throw Ungueltig("Tabelle ohne Spalten") }
            guard let rows = b["rows"] as? [Any] else { throw Ungueltig("Tabelle ohne rows") }
            if rows.isEmpty || rows.count > A2uiLayout.maxZeilen { throw Ungueltig("Tabelle: Zeilenzahl") }
            let zeilen = try rows.enumerated().map { i, r -> [String] in
                let z = try zellen(r as? [Any], A2uiLayout.maxSpalten, "Zeile \(i)")
                return Array((z + Array(repeating: "", count: Swift.max(0, spalten.count - z.count))).prefix(spalten.count))
            }
            return .tabelle(spalten: spalten, zeilen: zeilen)
        }

        private func diagramm(_ b: [String: Any]) throws -> Knoten {
            let art: DiagrammArt
            switch b["chartType"] as? String ?? "bar" {
            case "bar", "": art = .balken
            case "line": art = .linie
            case "pie": art = .kreis
            case "donut": art = .ring
            default: throw Ungueltig("Diagrammart nicht unterstützt")
            }
            let kreis = art == .kreis || art == .ring
            let beschriftungen = try zellen(b["labels"] as? [Any], A2uiLayout.maxPunkte, "labels")
            if beschriftungen.isEmpty { throw Ungueltig("Diagramm ohne labels") }
            guard let series = b["series"] as? [Any] else { throw Ungueltig("Diagramm ohne series") }
            if series.isEmpty || series.count > A2uiLayout.maxReihen { throw Ungueltig("Diagramm: Reihenzahl") }
            if kreis && series.count != 1 { throw Ungueltig("Kreisdiagramm: genau eine Reihe") }
            let reihen = try series.enumerated().map { i, e -> Reihe in
                guard let s = e as? [String: Any] else { throw Ungueltig("Reihe \(i) unklar") }
                guard let w = s["values"] as? [Any] else { throw Ungueltig("Reihe \(i) ohne values") }
                if w.count != beschriftungen.count { throw Ungueltig("Reihe \(i): Anzahl passt nicht zu labels") }
                let werte = try w.enumerated().map { k, v -> Double in
                    guard let d = A2uiLayout.zahlWert(v) ?? (v as? String).flatMap({ Double($0.replacingOccurrences(of: ",", with: ".")) }) else {
                        throw Ungueltig("Reihe \(i): Wert \(k) keine Zahl")
                    }
                    if !d.isFinite { throw Ungueltig("Reihe \(i): Wert \(k) nicht endlich") }
                    return d
                }
                return Reihe(name: try text(s, "name"), werte: werte)
            }
            if kreis && (reihen[0].werte.contains { $0 < 0 } || reihen[0].werte.reduce(0, +) <= 0) { throw Ungueltig("Kreisdiagramm: nur positive Anteile") }
            return .diagramm(art: art, titel: try text(b, "title"), beschriftungen: beschriftungen, reihen: reihen, einheit: try text(b, "unit"))
        }

        private func merkmale(_ b: [String: Any]) throws -> Knoten {
            guard let items = b["items"] as? [Any] else { throw Ungueltig("KeyValue ohne items") }
            if items.isEmpty || items.count > A2uiLayout.maxZeilen { throw Ungueltig("KeyValue: Anzahl") }
            return .merkmale(try items.enumerated().map { i, e in
                guard let o = e as? [String: Any] else { throw Ungueltig("KeyValue \(i) unklar") }
                return [try text(o, "label", pflicht: true), try text(o, "value", pflicht: true)]
            })
        }

        private func textArt(_ v: String) -> TextArt { TextArt(rawValue: v.lowercased()) ?? .body }
        private func bildArt(_ v: String) -> BildArt {
            switch v {
            case "icon": return .icon
            case "avatar": return .avatar
            case "smallFeature": return .klein
            case "largeFeature": return .gross
            case "header": return .kopf
            default: return .mittel
            }
        }
    }

    /// Ton einer Karte: leer, „neutral“ oder unbekannt = die neutrale Glaskarte (nil), sonst farbig.
    static func kartenTon(_ v: String) -> Ton? { let t = ton(v); return t == .neutral ? nil : t }

    static func ton(_ v: String) -> Ton {
        switch v.lowercased() {
        case "positive", "success", "good", "gut": return .positiv
        case "warning", "caution": return .warnung
        case "negative", "danger", "error", "bad", "critical": return .negativ
        case "accent", "primary", "highlight", "brand": return .akzent
        case "info": return .info
        default: return .neutral
        }
    }

    /// Keine IP-Adressen und keine Namen aus Heim-, VPN- oder lokalen Netzen: Bilder lädt die App von selbst.
    static func oeffentlich(_ host: String) -> Bool {
        var h = host.lowercased()
        while h.hasSuffix(".") { h.removeLast() }
        if h.hasPrefix("[") { h.removeFirst() }
        if h.hasSuffix("]") { h.removeLast() }
        if !h.contains(".") || h.contains(":") { return false }
        if h.allSatisfy({ $0.isNumber || $0 == "." }) { return false }
        let lokal = [".local", ".lan", ".home", ".internal", ".localhost", ".intranet", ".fritz.box", ".home.arpa"]
        return !lokal.contains { h.hasSuffix($0) } && !["localhost", "fritz.box", "speedport.ip", "tendawifi.com"].contains(h)
    }

    /// Schreibt einen geprüften Baum als kanonische A2UI-v0.9-Nachrichtenfolge (createSurface + updateComponents) mit frischen ids.
    /// Gespeichert wird nur diese Form: Sie enthält nur Freigegebenes.
    static func kanonisch(_ wurzel: Knoten) -> String {
        var liste: [[String: Any]] = []
        var n = 0
        func neu(_ k: Knoten, _ vorgabe: String? = nil) -> String {
            let id = vorgabe ?? "b\(n)"
            if vorgabe == nil { n += 1 }
            var o: [String: Any] = ["id": id]
            func kinder(_ l: [Knoten]) -> [String] { l.map { neu($0) } }
            switch k {
            case .text(let t, let a): o["component"] = "Text"; o["text"] = t; o["variant"] = a.rawValue
            case .bild(let u, let b, let a):
                o["component"] = "Image"; o["url"] = u; o["description"] = b
                switch a {
                case .icon: o["variant"] = "icon"
                case .avatar: o["variant"] = "avatar"
                case .klein: o["variant"] = "smallFeature"
                case .mittel: o["variant"] = "mediumFeature"
                case .gross: o["variant"] = "largeFeature"
                case .kopf: o["variant"] = "header"
                }
            case .zeile(let l): o["component"] = "Row"; o["children"] = kinder(l)
            case .spalte(let l): o["component"] = "Column"; o["children"] = kinder(l)
            case .liste(let l, let w): o["component"] = "List"; o["children"] = kinder(l); o["direction"] = w ? "horizontal" : "vertical"
            case .karte(let kind, let ton): o["component"] = "Card"; o["child"] = neu(kind); if let ton { o["tone"] = ton.rawValue }
            case .trenner, .platzhalter: o["component"] = "Divider"
            case .tabelle(let s, let z): o["component"] = "Table"; o["columns"] = s; o["rows"] = z
            case .diagramm(let a, let titel, let l, let r, let e):
                o["component"] = "Chart"; o["chartType"] = a.rawValue; o["title"] = titel; o["labels"] = l; o["unit"] = e
                o["series"] = r.map { ["name": $0.name, "values": $0.werte] as [String: Any] }
            case .kennzahl(let w, let b, let z, let t, let ton):
                o["component"] = "Metric"; o["value"] = w; o["label"] = b; o["caption"] = z
                if let t { o["trend"] = t.rawValue }
                if let ton { o["tone"] = ton.rawValue }
            case .fortschritt(let b, let w, let m, let z, let ton, let ring):
                o["component"] = "Progress"; o["label"] = b; o["value"] = w; o["max"] = m; o["caption"] = z; o["variant"] = ring ? "ring" : "bar"
                if let ton { o["tone"] = ton.rawValue }
            case .plakette(let t, let ton): o["component"] = "Badge"; o["text"] = t; o["tone"] = ton.rawValue
            case .merkmale(let e): o["component"] = "KeyValue"; o["items"] = e.map { ["label": $0[0], "value": $0[1]] }
            case .hinweis(let t, let ton): o["component"] = "Callout"; o["text"] = t; o["tone"] = ton.rawValue
            case .quelle(let t, let u): o["component"] = "Source"; o["title"] = t; o["url"] = u
            }
            liste.append(o)
            return id
        }
        _ = neu(wurzel, "root")
        let folge: [[String: Any]] = [
            ["version": protokoll, "createSurface": ["surfaceId": flaeche, "catalogId": katalog]],
            ["version": protokoll, "updateComponents": ["surfaceId": flaeche, "components": liste] as [String: Any]],
        ]
        guard let d = try? JSONSerialization.data(withJSONObject: folge, options: [.withoutEscapingSlashes]) else { return "" }
        return String(decoding: d, as: UTF8.self)
    }

    /// Auftrag an den Gestalter (eigener Modellschritt, früh parallel zur Antwort oder nach ihr, getippt wie gesprochen): Die Antwort
    /// selbst, ihre Sprachausgabe und das Hauptmodell bleiben dadurch genau wie im klassischen Design; das Layout kommt dazu.
    static let gestalter = """
    Du bist der UI-Gestalter von Jarvis (Franks Assistent-App, hier Jarvis Mac OS auf seinem Mac). Du bekommst Franks Frage, das Material (Werkzeug-Ergebnisse) und Jarvis' Textantwort; schreibt Jarvis sie noch parallel aus demselben Material, fehlt sie: Dann gestalte aus Frage und Material, der Text steht als Volltext unter deiner Oberfläche; zeige in diesem Fall nur Daten und Fakten aus dem Material (Kennzahlen, Verläufe, Vergleiche, Tabellen, Anteile), keine eigenen Bewertungen, Empfehlungen, Plaketten mit Urteil oder Callouts, und Töne nur nach Zielwerten, die im Material stehen. Baue daraus eine echte, visuell starke Oberfläche nach Google A2UI v0.9, die den Inhalt auf einen Blick erfassbar macht, ähnlich einem modernen Dashboard: eigenständige Karten mit farbigen Hintergründen, große Kennzahlen, Fortschrittsbalken und -ringe, Kreis- und Ringdiagramme für Anteile, Verlaufskurven, Balken für Vergleiche, Tabellen, Bilder, Plaketten und Hinweise. Kein Fließtext-Abklatsch: Wandle Zahlen, Listen, Vergleiche und Bewertungen in passende Bausteine; Fließtext nur kurz als Einordnung (body, höchstens zwei Sätze je Karte).

    Antworte mit GENAU einem JSON-Objekt und sonst nichts:
    {"components": [ … ]}
    Nur wenn die Antwort lediglich eine kurze Bestätigung, Rückfrage oder ein einzelner Satz ohne Struktur ist: {"keine": true}

    components ist eine flache Liste; jeder Baustein hat "id" und "component"; der mit id "root" ist die Wurzel (meist eine Column); Kinder nennst du per id. Die Oberfläche wird schon gezeichnet, während du schreibst: root ZUERST, danach jeden Baustein direkt nach seinem Eltern-Baustein in Lesereihenfolge von oben nach unten (Tiefensuche, Geschwister in Anzeigereihenfolge), die wichtigste Aussage und Kennzahlen zuerst. Erlaubt sind nur:
    - Text: "text", "variant" (h2, h3, h4, body, caption)
    - Column / Row: "children" [ids]. Row = nebeneinander (in schmalen Fenstern wischbar), ideal für 2–4 Kennzahl-Karten oder Vergleichskarten.
    - List: "children" [ids], "direction" ("vertical" oder "horizontal")
    - Card: "child" (eine id, meist eine Column), "tone" (accent, positive, warning, negative, info, neutral) = farbiger Hintergrund. Nutze Töne bewusst: gut/im Ziel positive, auffällig warning, schlecht negative, Überschrift/Hauptaussage accent.
    - Divider
    - Metric: "value" (groß, mit Einheit, z. B. "26 ms"), "label", "caption" (Vergleich, z. B. "Ø 33 ms"), "trend" (up, down, flat), "tone"
    - Progress: "label", "value" (Zahl), "max" (Zahl, Vorgabe 100), "caption", "tone", "variant" ("bar" oder "ring") = Zielerreichung, Erholung, Score, Anteil vom Ziel
    - Chart: "chartType" ("bar", "line", "pie", "donut"), "title", "labels" [Texte], "series" [{"name", "values" [Zahlen, so viele wie labels]}], "unit". line = Verlauf über Zeit; bar = Vergleich; pie/donut = Anteile eines Ganzen (genau eine Reihe, nur positive Werte).
    - Table: "columns" [Texte], "rows" [[Texte]] (höchstens 12 Spalten, 80 Zeilen)
    - KeyValue: "items" [{"label", "value"}]
    - Badge: "text" (1–3 Wörter), "tone"
    - Callout: "text", "tone" (info, positive, warning, negative) = Empfehlung oder Warnung
    - Image: "url" (nur https-Adressen, die wörtlich im Material stehen; nie erfinden), "description", "variant" (smallFeature, mediumFeature, largeFeature)
    - Source: "title", "url" (nur echte Quellen aus dem Material)
    Regeln: Zahlen und Fakten NUR aus Antwort (falls vorhanden) und Material, nichts erfinden, nichts weglassen, was Frank wissen muss. Keine Knöpfe, keine Aktionen, keine Datenbindung, kein Markdown. Höchstens 120 Bausteine. Deutsche Texte, kurze Beschriftungen.
    Aufbau-Vorbild Gesundheits-Dashboard: root Column → Card(accent) mit h2-Titel und caption; Row aus 3 Card mit je Metric (HRV, Ruhepuls, VO2max, Ton nach Ziel); Card mit Progress-Ringen (Erholung, Schlafziel); Card mit Chart line (Verlauf); Card mit Chart donut (Schlafphasen); Callout mit Empfehlung.
    Aufbau-Vorbild Vergleich: root Column → h2 → Row aus je einer Card pro Kandidat (Image, h3, Metric Preis, KeyValue, Badge) → Chart bar mit der wichtigsten Vergleichsgröße → Callout mit Empfehlung.
    """

    /// Beispiel für die Vorschau im Reiter UI: ein Gesundheits-Dashboard aus Beispieldaten, so wie der Gestalter es baut.
    static let beispielGesundheit = #"""
    {"components":[
    {"id":"root","component":"Column","children":["kopf","reihe","ziele","verlauf","schlaf","rat"]},
    {"id":"kopf","component":"Card","tone":"accent","child":"kopfS"},
    {"id":"kopfS","component":"Column","children":["kopfT","kopfU","kopfB"]},
    {"id":"kopfT","component":"Text","text":"Dein Gesundheits-Check","variant":"h2"},
    {"id":"kopfU","component":"Text","text":"Beispieldaten · Donnerstag","variant":"caption"},
    {"id":"kopfB","component":"Row","children":["b1","b2"]},
    {"id":"b1","component":"Badge","text":"Erholung niedrig","tone":"warning"},
    {"id":"b2","component":"Badge","text":"Schlafziel erreicht","tone":"positive"},
    {"id":"reihe","component":"Row","children":["c1","c2","c3"]},
    {"id":"c1","component":"Card","tone":"negative","child":"m1"},
    {"id":"m1","component":"Metric","value":"26 ms","label":"HRV","caption":"Ø 33 ms","trend":"down","tone":"negative"},
    {"id":"c2","component":"Card","tone":"warning","child":"m2"},
    {"id":"m2","component":"Metric","value":"66","label":"Ruhepuls","caption":"Ø 60 Schläge","trend":"up","tone":"warning"},
    {"id":"c3","component":"Card","tone":"positive","child":"m3"},
    {"id":"m3","component":"Metric","value":"44","label":"VO2max","caption":"Ø 42","trend":"up","tone":"positive"},
    {"id":"ziele","component":"Card","child":"zS"},
    {"id":"zS","component":"Column","children":["zT","zR","zB"]},
    {"id":"zT","component":"Text","text":"Ziele heute","variant":"h3"},
    {"id":"zR","component":"Row","children":["p1","p2"]},
    {"id":"p1","component":"Progress","label":"Erholung","value":44,"max":100,"caption":"Ø 61 %","tone":"warning","variant":"ring"},
    {"id":"p2","component":"Progress","label":"Schlaf","value":10.8,"max":9,"caption":"10,8 von 9 Std.","tone":"positive","variant":"ring"},
    {"id":"zB","component":"Progress","label":"Tiefschlafanteil","value":16,"max":19,"caption":"16 % statt üblich 19 %","tone":"warning","variant":"bar"},
    {"id":"verlauf","component":"Card","child":"vS"},
    {"id":"vS","component":"Column","children":["vC"]},
    {"id":"vC","component":"Chart","chartType":"line","title":"HRV der Woche","labels":["Fr","Sa","So","Mo","Di","Mi","Do"],"series":[{"name":"HRV","values":[35,34,31,29,30,27,26]}],"unit":"ms"},
    {"id":"schlaf","component":"Card","child":"sS"},
    {"id":"sS","component":"Column","children":["sC"]},
    {"id":"sC","component":"Chart","chartType":"donut","title":"Schlafphasen","labels":["Tiefschlaf","Traumschlaf","Leichtschlaf","Wach"],"series":[{"name":"Minuten","values":[101,155,352,40]}],"unit":"min"},
    {"id":"rat","component":"Callout","text":"Heute locker bleiben: Spaziergang statt Intervalle, abends Atemübung und früh ins Bett.","tone":"info"}
    ]}
    """#

    /// Dieselben Beispieldaten im klassischen Design (Text mit leichtem Markdown), für den Vergleich in der Vorschau.
    static let beispielText = "### Dein Gesundheits-Check\n\n- ❤️ **HRV 26 ms** (Ø 33 ms), gesunken\n- 💓 **Ruhepuls 66** (Ø 60), gestiegen\n- 🏃 **VO2max 44** (Ø 42)\n- 💤 **Schlaf 10,8 Std.**, Tiefschlafanteil 16 %\n- ⚠️ **Erholung 44 %** (Ø 61 %)\n\nHeute locker bleiben: Spaziergang statt Intervalle, abends Atemübung und früh ins Bett."
}
