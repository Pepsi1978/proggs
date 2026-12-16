import Foundation

/// Namensraum des CAD-Kerns: zeilengleicher Port von Jarvis/app/src/main/java/de/frank/jarvis/cad (Android).
/// Reines Foundation, ohne App-Teile: `tools/cad-selbsttest.sh` baut diese Dateien allein zu einem Prüfprogramm.
enum Cad {}

/**
 * Datenmodell des CAD Skills: ein Entwurf mit einem parametrischen Bauplan und der Maßliste.
 * Jedes Maß trägt einen festen Buchstaben, der sich nach der Vergabe nie mehr ändert.
 * Messwerte ([Mass.wert]) sind verbindlich; Schätzungen aus Fotos und Annahmen stehen getrennt und gekennzeichnet daneben.
 * Am Mac entsteht ein Entwurf im CAD Skill (gespeichert wie am Handy, `Entwurf.json`) oder kommt als Quell-JSON (`format: jarvis-cad-skill/1`) aus der Ablage.
 */
extension Cad {
    enum Schaetzart: String {
        case foto, annahme, vorschlag, unbekannt

        var kennung: String { rawValue }
        var titel: String {
            switch self {
            case .foto: return "aus Fotos geschätzt"
            case .annahme: return "Annahme, auf den Fotos nicht sichtbar"
            case .vorschlag: return "Vorschlag (Entwurf)"
            case .unbekannt: return "unbekannt"
            }
        }

        static func aus(_ s: String?) -> Schaetzart {
            Schaetzart(rawValue: (s ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()) ?? .unbekannt
        }
    }

    enum MassStatus { case gemessen, geschaetzt, fehlt }

    struct Mass: Equatable {
        var buchstabe: String
        var name: String
        /// Zwischen welchen Punkten gemessen wird, in einem Satz.
        var messhinweis = ""
        /// Franks Messwert in mm, verbindlich.
        var wert: Double? = nil
        /// Schätzung von Astra in mm; nur Vorschau, nie verbindlich.
        var schaetzung: Double? = nil
        var schaetzart: Schaetzart = .unbekannt
        /// Der Wert ist von Frank festgelegt (Objektidee oder übernommener Vorschlag), nicht nachgemessen.
        var festgelegt = false

        var wirksam: Double? { wert ?? schaetzung }
        var status: MassStatus {
            if wert != nil { return .gemessen }
            if schaetzung != nil { return .geschaetzt }
            return .fehlt
        }

        func json() -> [String: Any] {
            ["buchstabe": buchstabe, "name": name, "messhinweis": messhinweis,
             "wert": wert.map { $0 as Any } ?? NSNull(), "schaetzung": schaetzung.map { $0 as Any } ?? NSNull(),
             "schaetzart": schaetzart.kennung, "festgelegt": festgelegt]
        }

        static func aus(_ o: [String: Any]) -> Mass {
            Mass(
                buchstabe: text(o["buchstabe"]).trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
                name: text(o["name"]),
                messhinweis: text(o["messhinweis"]),
                wert: zahl(o["wert"]),
                schaetzung: zahl(o["schaetzung"]),
                schaetzart: Schaetzart.aus(text(o["schaetzart"])),
                festgelegt: wahr(o["festgelegt"])
            )
        }
    }

    /// Verweis auf ein Maß: ein Buchstabe oder „mitte“ (nur bei Lochpositionen: mittig zwischen den Kanten).
    static let MITTE = "mitte"
    static let DURCH = "durch"

    /// Ein Abschnitt eines Drehteils: Außendurchmesser [d] über die Höhe [h], von unten nach oben gestapelt.
    struct Stufe: Equatable { var d: String; var h: String }

    /// Eine Bohrung entlang der Achse: Durchmesser [d], Tiefe [t] ab der vorigen Bohrungsstufe; [t] = „durch“ geht durch das ganze Teil.
    struct Bohrung: Equatable { var d: String; var t: String }

    /// Ein senkrechtes Durchgangsloch in einer Platte: Durchmesser und Mittelpunkt ab linker ([x]) und vorderer ([y]) Kante.
    struct Loch: Equatable { var d: String; var x: String; var y: String }

    struct Fehler: LocalizedError {
        let text: String
        var errorDescription: String? { text }
    }

    enum Bauplan: Equatable {
        /// Drehteil (Abdeckkappe, Abstandshalter, Hülse, Stopfen): koaxiale Stufen außen, Bohrungen von unten und oben.
        struct Drehteil: Equatable {
            var stufen: [Stufe]
            var bohrungUnten: [Bohrung]
            var bohrungOben: [Bohrung]
            let typ = "drehteil"
            func buchstaben() -> [String] {
                let roh = stufen.flatMap { [$0.d, $0.h] } + (bohrungUnten + bohrungOben).flatMap { [$0.d, $0.t] }
                return Cad.eindeutig(roh.filter { $0 != DURCH && $0 != MITTE })
            }
            static func == (a: Drehteil, b: Drehteil) -> Bool { a.stufen == b.stufen && a.bohrungUnten == b.bohrungUnten && a.bohrungOben == b.bohrungOben }
        }

        /// Quaderförmige Platte oder Klotz (Länge x, Breite y, Höhe z) mit senkrechten Durchgangslöchern.
        struct Platte: Equatable {
            var l: String
            var b: String
            var h: String
            var loecher: [Loch]
            let typ = "platte"
            func buchstaben() -> [String] {
                let roh = [l, b, h] + loecher.flatMap { [$0.d, $0.x, $0.y] }
                return Cad.eindeutig(roh.filter { $0 != MITTE && $0 != DURCH })
            }
            static func == (a: Platte, c: Platte) -> Bool { a.l == c.l && a.b == c.b && a.h == c.h && a.loecher == c.loecher }
        }

        /**
         * Freiform (Maus, Griff, organische Teile): aus mehreren Perspektiven rekonstruierte Außenform. [l], [b], [h] sind Franks
         * Gesamtmaße (Länge x, Breite y, Höhe z) und verbindlich; [umriss] (Draufsicht), [seite] (Oberkante von der Seite, x→z) und
         * [front] (Oberkante von vorn, y→z) sind aus Fotos geschätzte Konturen, relativ (werden auf die Gesamtmaße skaliert).
         * Der Körper ist die Schnittmenge der drei Silhouetten (Sichtkörper) mit ebenem Boden.
         */
        struct Freiform: Equatable {
            var l: String
            var b: String
            var h: String
            var umriss: [SIMD2<Double>]
            var seite: [SIMD2<Double>]
            var front: [SIMD2<Double>]
            let typ = "freiform"
            func buchstaben() -> [String] { Cad.eindeutig([l, b, h].filter { $0 != MITTE && $0 != DURCH }) }
            static func == (a: Freiform, c: Freiform) -> Bool {
                a.l == c.l && a.b == c.b && a.h == c.h && a.umriss == c.umriss && a.seite == c.seite && a.front == c.front
            }
        }

        case drehteil(Drehteil)
        case platte(Platte)
        case freiform(Freiform)

        var typ: String {
            switch self {
            case .drehteil(let p): return p.typ
            case .platte(let p): return p.typ
            case .freiform(let p): return p.typ
            }
        }

        func json() -> [String: Any] {
            func punkte(_ p: [SIMD2<Double>]) -> [[Double]] { p.map { [$0.x, $0.y] } }
            switch self {
            case .drehteil(let p):
                return ["typ": p.typ, "stufen": p.stufen.map { ["d": $0.d, "h": $0.h] },
                        "bohrung_unten": p.bohrungUnten.map { ["d": $0.d, "t": $0.t] }, "bohrung_oben": p.bohrungOben.map { ["d": $0.d, "t": $0.t] }]
            case .platte(let p):
                return ["typ": p.typ, "l": p.l, "b": p.b, "h": p.h, "loecher": p.loecher.map { ["d": $0.d, "x": $0.x, "y": $0.y] }]
            case .freiform(let p):
                return ["typ": p.typ, "l": p.l, "b": p.b, "h": p.h, "umriss": punkte(p.umriss), "seite": punkte(p.seite), "front": punkte(p.front)]
            }
        }

        func buchstaben() -> [String] {
            switch self {
            case .drehteil(let p): return p.buchstaben()
            case .platte(let p): return p.buchstaben()
            case .freiform(let p): return p.buchstaben()
            }
        }

        /// Punktliste aus JSON: je Punkt [x, y] oder {x|y, z|y}; ungültige Punkte fallen weg (wie am Handy).
        private static func punkte(_ a: Any?) -> [SIMD2<Double>] {
            func roh(_ v: Any?) -> Double {
                if let n = v as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() { return n.doubleValue }
                if let s = v as? String { return Double(s.trimmingCharacters(in: .whitespaces)) ?? .nan }
                return .nan
            }
            return (a as? [Any] ?? []).compactMap { e in
                let x: Double, y: Double
                if let l = e as? [Any] {
                    x = roh(l.first); y = roh(l.count > 1 ? l[1] : nil)
                } else if let o = e as? [String: Any] {
                    x = roh(o["x"] ?? o["y"]); y = roh(o["z"] ?? o["y"])
                } else { return nil }
                return x.isFinite && y.isFinite ? SIMD2(x, y) : nil
            }
        }

        /// Liest einen Bauplan; wirft [Fehler] mit einem verständlichen Grund, wenn er nicht passt.
        static func aus(_ o: [String: Any]) throws -> Bauplan {
            func ref(_ v: Any?) -> String {
                guard let v, !(v is NSNull) else { return "" }
                let t = Cad.text(v).trimmingCharacters(in: .whitespacesAndNewlines)
                if t.lowercased() == MITTE { return MITTE }
                if t.lowercased() == DURCH { return DURCH }
                return t.uppercased()
            }
            func liste(_ name: String) -> [[String: Any]] { (o[name] as? [Any] ?? []).compactMap { $0 as? [String: Any] } }
            switch Cad.text(o["typ"]).lowercased() {
            case "drehteil", "rotation":
                let stufen = liste("stufen").map { Stufe(d: ref($0["d"]), h: ref($0["h"])) }
                guard !stufen.isEmpty else { throw Fehler(text: "Der Bauplan nennt keine Außenstufe.") }
                return .drehteil(Drehteil(
                    stufen: stufen,
                    bohrungUnten: liste("bohrung_unten").map { Bohrung(d: ref($0["d"]), t: ref($0["t"])) },
                    bohrungOben: liste("bohrung_oben").map { Bohrung(d: ref($0["d"]), t: ref($0["t"])) }
                ))
            case "freiform", "frei":
                return .freiform(Freiform(l: ref(o["l"]), b: ref(o["b"]), h: ref(o["h"]),
                                          umriss: punkte(o["umriss"]), seite: punkte(o["seite"]), front: punkte(o["front"])))
            case "platte", "quader":
                return .platte(Platte(l: ref(o["l"]), b: ref(o["b"]), h: ref(o["h"]),
                                      loecher: liste("loecher").map { Loch(d: ref($0["d"]), x: ref($0["x"]), y: ref($0["y"])) }))
            default:
                throw Fehler(text: "Unbekannter Bauplan-Typ „\(Cad.text(o["typ"]))“.")
            }
        }
    }

    struct AstraFrage: Equatable {
        var text: String
        var art: String = "info"
    }

    struct Verlaufseintrag: Equatable {
        var rolle: String
        var text: String
        var zeit: Int64
    }

    /// Fester Stand eines Entwurfs: alles, was Zeichnung, Maßtabelle und Dateien bestimmt.
    struct CadVersion: Equatable {
        var nr: Int
        var zeit: Int64
        var anlass: String
        var bauplan: Bauplan?
        var masse: [Mass]
        var annahmen: [String]

        func json() -> [String: Any] {
            ["nr": nr, "zeit": zeit, "anlass": anlass, "bauplan": bauplan?.json() ?? NSNull(),
             "masse": masse.map { $0.json() }, "annahmen": annahmen]
        }

        static func aus(_ o: [String: Any]) -> CadVersion {
            let plan = (o["bauplan"] as? [String: Any]).flatMap { try? Bauplan.aus($0) }
            return CadVersion(nr: Int(Cad.ganz(o["nr"])), zeit: Cad.ganz(o["zeit"]), anlass: Cad.text(o["anlass"]), bauplan: plan,
                              masse: Cad.objekte(o["masse"]).map { Mass.aus($0) }, annahmen: Cad.texte(o["annahmen"]))
        }
    }

    static func jetztMs() -> Int64 { Int64((Date().timeIntervalSince1970 * 1000).rounded()) }

    struct Entwurf: Equatable {
        var id: String
        var name: String
        var erstellt: Int64
        var geaendert: Int64
        /// Dateinamen im Fotoordner des Entwurfs, in Aufnahmereihenfolge.
        var fotos: [String]
        var bauplan: Bauplan?
        var masse: [Mass]
        var erkannt: String
        var annahmen: [String]
        var fragen: [AstraFrage]
        /// Was Astra nicht abbilden kann (organische Form o. Ä.); leer, wenn der Bauplan passt.
        var nichtAbbildbar: String
        /// Buchstaben, die einmal vergeben waren: werden nie für ein anderes Maß wiederverwendet.
        var vergeben: Set<String>
        var verlauf: [Verlaufseintrag]
        var versionen: [CadVersion]
        /// Entwurf aus einer beschriebenen Objektidee (ohne Fotos begonnen): Werte sind festgelegt, nicht gemessen.
        /// Die Quell-JSON trägt das Flag nicht; je Maß gilt dann [Mass.festgelegt].
        var ausIdee: Bool
        var idee: String
        /// Versionsnummer aus der Quell-JSON der Ablage (V<n>), sonst nil (Entwürfe des CAD Skills führen `versionen`).
        var version: Int?

        init(id: String, name: String = "Neues Teil", erstellt: Int64? = nil, geaendert: Int64? = nil, fotos: [String] = [], bauplan: Bauplan? = nil,
             masse: [Mass] = [], erkannt: String = "", annahmen: [String] = [], fragen: [AstraFrage] = [], nichtAbbildbar: String = "",
             vergeben: Set<String> = [], verlauf: [Verlaufseintrag] = [], versionen: [CadVersion] = [], ausIdee: Bool = false, idee: String = "", version: Int? = nil) {
            self.id = id; self.name = name
            let e = erstellt ?? Cad.jetztMs()
            self.erstellt = e; self.geaendert = geaendert ?? e
            self.fotos = fotos; self.bauplan = bauplan; self.masse = masse; self.erkannt = erkannt; self.annahmen = annahmen
            self.fragen = fragen; self.nichtAbbildbar = nichtAbbildbar; self.vergeben = vergeben; self.verlauf = verlauf
            self.versionen = versionen; self.ausIdee = ausIdee; self.idee = idee; self.version = version
        }

        /// Wie ein von Frank eingetragener Wert heißt: „gemessen“ bei Fotos, „festgelegt“ bei Idee oder übernommenem Vorschlag.
        func wertWort(_ m: Mass) -> String { ausIdee || m.festgelegt ? "festgelegt" : "gemessen" }

        func mass(_ b: String) -> Mass? { masse.first { $0.buchstabe == b } }
        var werte: [String: Double] {
            var w: [String: Double] = [:]
            for m in masse { if let v = m.wirksam { w[m.buchstabe] = v } }
            return w
        }
        var benutzt: [String] { bauplan?.buchstaben() ?? [] }

        /// Titel wie am Handy: „<Name> V<n>“.
        var titel: String { version.map { "\(name) V\($0)" } ?? name }

        /// Dieser Entwurf mit dem Stand einer Version (für Anzeige, Export und Übergabe genau dieser Version).
        func mitVersion(_ v: CadVersion) -> Entwurf {
            var e = self
            e.bauplan = v.bauplan; e.masse = v.masse; e.annahmen = v.annahmen
            return e
        }

        /// Gleicht der Arbeitsstand der letzten Version?
        func letzteVersionGleich() -> CadVersion? {
            guard let v = versionen.last, v.bauplan == bauplan, v.masse == masse, v.annahmen == annahmen else { return nil }
            return v
        }

        /// Sichert den Arbeitsstand als neue Version, sofern er sich von der letzten unterscheidet; liefert Entwurf und Version.
        func versionSichern(_ anlass: String, jetzt: Int64? = nil) -> (entwurf: Entwurf, version: CadVersion) {
            let zeit = jetzt ?? Cad.jetztMs()
            if let gleich = letzteVersionGleich() { return (self, gleich) }
            let v = CadVersion(nr: (versionen.map(\.nr).max() ?? 0) + 1, zeit: zeit, anlass: anlass, bauplan: bauplan, masse: masse, annahmen: annahmen)
            var e = self
            e.versionen.append(v)
            e.geaendert = zeit
            return (e, v)
        }

        func json() -> [String: Any] {
            [
                "format": 1, "id": id, "name": name, "erstellt": erstellt, "geaendert": geaendert,
                "fotos": fotos,
                "bauplan": bauplan?.json() ?? NSNull(),
                "masse": masse.map { $0.json() },
                "erkannt": erkannt,
                "annahmen": annahmen,
                "fragen": fragen.map { ["text": $0.text, "art": $0.art] },
                "nicht_abbildbar": nichtAbbildbar,
                "vergeben": vergeben.sorted(),
                "verlauf": verlauf.map { ["rolle": $0.rolle, "text": $0.text, "zeit": $0.zeit] as [String: Any] },
                "versionen": versionen.map { $0.json() },
                "aus_idee": ausIdee, "idee": idee,
            ]
        }

        /// Liest einen gespeicherten Entwurf des CAD Skills (Schlüssel wie am Handy); ohne id kein Entwurf.
        static func aus(_ o: [String: Any]) -> Entwurf? {
            let id = Cad.text(o["id"])
            guard !id.isEmpty else { return nil }
            let plan = (o["bauplan"] as? [String: Any]).flatMap { try? Bauplan.aus($0) }
            let name = o["name"] == nil ? "Teil" : Cad.text(o["name"])
            return Entwurf(
                id: id, name: name,
                erstellt: o["erstellt"] == nil ? 0 : Cad.ganz(o["erstellt"]),
                geaendert: o["geaendert"] == nil ? 0 : Cad.ganz(o["geaendert"]),
                fotos: Cad.texte(o["fotos"]),
                bauplan: plan,
                masse: Cad.objekte(o["masse"]).map { Mass.aus($0) },
                erkannt: Cad.text(o["erkannt"]),
                annahmen: Cad.texte(o["annahmen"]),
                fragen: Cad.objekte(o["fragen"]).map { AstraFrage(text: Cad.text($0["text"]), art: $0["art"] == nil ? "info" : Cad.text($0["art"])) },
                nichtAbbildbar: Cad.text(o["nicht_abbildbar"]),
                vergeben: Set(Cad.texte(o["vergeben"])),
                verlauf: Cad.objekte(o["verlauf"]).map { Verlaufseintrag(rolle: Cad.text($0["rolle"]), text: Cad.text($0["text"]), zeit: Cad.ganz($0["zeit"])) },
                versionen: Cad.objekte(o["versionen"]).map { CadVersion.aus($0) },
                ausIdee: Cad.wahr(o["aus_idee"]),
                idee: Cad.text(o["idee"])
            )
        }

        /// Liest die Quell-JSON des Exports (`CadDateien.quelle`); nil, wenn es keine ist.
        static func ausQuelle(_ daten: Data, id: String = "ablage") -> Entwurf? {
            guard let o = (try? JSONSerialization.jsonObject(with: daten)) as? [String: Any],
                  Cad.text(o["format"]) == QUELL_FORMAT else { return nil }
            let bauplan = (o["bauplan"] as? [String: Any]).flatMap { try? Bauplan.aus($0) }
            let masse = (o["masse"] as? [Any] ?? []).compactMap { $0 as? [String: Any] }.map { Mass.aus($0) }
            let annahmen = (o["annahmen"] as? [Any] ?? []).map { Cad.text($0) }.filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            let version = Cad.zahl(o["version"]).map { Int($0) }
            let name = Cad.text(o["name"])
            return Entwurf(id: id, name: name.isEmpty ? "Teil" : name, bauplan: bauplan, masse: masse, annahmen: annahmen, version: version)
        }
    }

    /// Nächster freie Buchstabe: A … Z, danach AA, AB …; nie einer aus vergeben.
    static func naechsterBuchstabe(_ vergeben: Set<String>) -> String {
        var i = 0
        while true {
            let b = buchstabeNr(i)
            if !vergeben.contains(b) { return b }
            i += 1
        }
    }

    private static func buchstabeNr(_ i: Int) -> String {
        let z = String(UnicodeScalar(UInt8(65 + i % 26)))
        return i < 26 ? z : buchstabeNr(i / 26 - 1) + z
    }

    static let QUELL_FORMAT = "jarvis-cad-skill/1"

    /// mm-Zahl in deutscher Schreibweise: höchstens zwei Nachkommastellen, ohne überflüssige Nullen.
    static func mm(_ v: Double) -> String {
        let s = gerundet(v, 2)
        return (s == "-0" ? "0" : s).replacingOccurrences(of: ".", with: ",")
    }

    /// Wie Java `String.format(Locale.ROOT, "%.<n>f", v).trimEnd('0').trimEnd('.')`: kürzeste Dezimaldarstellung, dann kaufmännisch
    /// (HALF_UP) gerundet. `String(format:)` rundete das exakte Binärbild und wiche bei Fällen wie 0,125 vom Handy ab.
    static func gerundet(_ v: Double, _ stellen: Int) -> String {
        guard v.isFinite else { return ohneNullen(String(format: "%.\(stellen)f", v)) }
        var d = Decimal(string: "\(v)", locale: Locale(identifier: "en_US_POSIX")) ?? Decimal(v)
        var r = Decimal()
        NSDecimalRound(&r, &d, stellen, .plain)
        let t = NSDecimalNumber(decimal: r).description(withLocale: nil)
        // Nur Nachkommastellen kürzen: „80“ bleibt „80“.
        return t.contains(".") ? ohneNullen(t) : t
    }

    /// Wie Java `String.format(Locale.ROOT, "%.<n>f", v)`: genau [stellen] Nachkommastellen, kaufmännisch gerundet (HALF_UP).
    static func fest(_ v: Double, _ stellen: Int) -> String {
        guard v.isFinite else { return v.isNaN ? "NaN" : (v > 0 ? "Infinity" : "-Infinity") }
        let negativ = v.sign == .minus
        var d = Decimal(string: "\(abs(v))", locale: Locale(identifier: "en_US_POSIX")) ?? Decimal(abs(v))
        var r = Decimal()
        NSDecimalRound(&r, &d, stellen, .plain)
        var t = NSDecimalNumber(decimal: r).description(withLocale: nil)
        if stellen > 0 {
            if !t.contains(".") { t += "." }
            let nach = t.count - (t.firstIndex(of: ".").map { t.distance(from: t.startIndex, to: $0) } ?? t.count) - 1
            if nach < stellen { t += String(repeating: "0", count: stellen - nach) }
        }
        return negativ ? "-" + t : t
    }

    /// Liest eine mm-Eingabe („24,5“, „24.5 mm“); nil bei leer oder ungültig.
    static func mmLesen(_ text: String) -> Double? {
        var t = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if t.hasSuffix("mm") { t.removeLast(2) }
        t = t.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")
        if t.isEmpty { return nil }
        guard let d = Double(t), d.isFinite else { return nil }
        return d
    }

    /// Wie Kotlin `trimEnd('0').trimEnd('.')` (nur für Zahlen mit Dezimalpunkt).
    static func ohneNullen(_ s: String) -> String {
        guard s.contains(".") else { return s }
        var t = Substring(s)
        while t.last == "0" { t.removeLast() }
        while t.last == "." { t.removeLast() }
        return String(t)
    }

    // MARK: JSON-Helfer (wie org.json opt…)

    static func text(_ v: Any?) -> String {
        switch v {
        case let s as String: return s
        case let n as NSNumber: return n.stringValue
        default: return ""
        }
    }

    static func zahl(_ v: Any?) -> Double? {
        guard let v, !(v is NSNull) else { return nil }
        if let n = v as? NSNumber {
            if CFGetTypeID(n) == CFBooleanGetTypeID() { return nil }
            let d = n.doubleValue
            return d.isFinite ? d : nil
        }
        if let s = v as? String { return mmLesen(s) }
        return nil
    }

    static func wahr(_ v: Any?) -> Bool {
        if let b = v as? Bool { return b }
        if let s = v as? String { return s.lowercased() == "true" }
        return false
    }

    /// Ganzzahl wie `optLong` (abgeschnitten), sonst 0.
    static func ganz(_ v: Any?) -> Int64 {
        guard let d = zahl(v), d.isFinite else { return 0 }
        if d >= 9.2e18 { return Int64.max }
        if d <= -9.2e18 { return Int64.min }
        return Int64(d)
    }

    /// JSON-Liste als Objekte (nur die Objekte).
    static func objekte(_ v: Any?) -> [[String: Any]] { (v as? [Any] ?? []).compactMap { $0 as? [String: Any] } }

    /// JSON-Liste als Texte; leere fallen weg (wie `strings()` am Handy).
    static func texte(_ v: Any?) -> [String] {
        (v as? [Any] ?? []).map { text($0) }.filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    }

    /// JSON-Text (für Quelle, Speicher, Anfrage an Astra).
    static func jsonText(_ o: Any, schoen: Bool = false) -> String {
        var opt: JSONSerialization.WritingOptions = [.sortedKeys, .withoutEscapingSlashes]
        if schoen { opt.insert(.prettyPrinted) }
        guard JSONSerialization.isValidJSONObject(o), let d = try? JSONSerialization.data(withJSONObject: o, options: opt) else { return "{}" }
        return String(decoding: d, as: UTF8.self)
    }

    static func jsonObjekt(_ s: String) -> [String: Any]? {
        (try? JSONSerialization.jsonObject(with: Data(s.utf8))) as? [String: Any]
    }

    /// Reihenfolge erhaltend wie Kotlin `distinct()`.
    static func eindeutig(_ l: [String]) -> [String] {
        var gesehen = Set<String>()
        return l.filter { gesehen.insert($0).inserted }
    }
}
