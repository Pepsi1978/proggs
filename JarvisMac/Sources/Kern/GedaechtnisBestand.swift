import Foundation

/// Ein Eintrag im Langzeitgedächtnis, wie ihn Cortex liefert, samt vollem Text.
struct GedaechtnisEintrag: Identifiable, Equatable, Sendable {
    let id: String
    let titel: String
    let kategorien: [String]
    let angelegt: String
    /// Letzte inhaltliche Änderung (ISO, UTC); Kategorien zählen nicht.
    let geaendert: String
    let aenderungen: Int
    let text: String
    /// Vorab gerechnet, damit Liste und Suche beim Scrollen und Tippen nichts mehr tun müssen.
    let anzeigeTitel: String
    let anriss: String
    let suchtext: String

    init?(_ j: JSONObjekt) {
        guard let id = j["id"] as? String, !id.isEmpty else { return nil }
        self.id = id
        titel = j["titel"] as? String ?? ""
        kategorien = j["kategorien"] as? [String] ?? []
        angelegt = j["angelegt"] as? String ?? ""
        geaendert = j["geaendert"] as? String ?? ""
        aenderungen = j["aenderungen"] as? Int ?? 0
        text = j["text"] as? String ?? ""
        anzeigeTitel = Self.ohneKennung(titel)
        anriss = text.prefix(260).split(whereSeparator: \.isWhitespace).joined(separator: " ")
        suchtext = ([titel] + kategorien + [text]).joined(separator: " ").folding(options: [.caseInsensitive], locale: nil).precomposedStringWithCanonicalMapping
    }

    /// Titel ohne die technische Kennung, die Entropie Reductor an seine Einträge hängt.
    static func ohneKennung(_ t: String) -> String {
        guard let r = t.range(of: #"\s*·\s*EntropieReductor:\w+\s*·\s*\S+\s*$"#, options: .regularExpression) else { return t }
        let kurz = String(t[..<r.lowerBound])
        return kurz.isEmpty ? t : kurz
    }
}

/// Eine Zeile des Spektrums: Kategorie (oder Unterkategorie), Anzahl der Einträge und ihr jüngster Stand.
struct GedaechtnisPosten: Identifiable, Equatable {
    let name: String
    let anzahl: Int
    let neuester: String
    var id: String { GedaechtnisBestand.schluessel(name) }
}

enum GedaechtnisSortierung: String, CaseIterable, Identifiable {
    case aktualitaet, menge, alphabet
    var id: String { rawValue }
    var titel: String {
        switch self {
        case .aktualitaet: return "Aktualität"
        case .menge: return "Menge"
        case .alphabet: return "Alphabet"
        }
    }
}

/// Der ganze Bestand des Langzeitgedächtnisses, am Mac zwischengespeichert: Die Ansicht steht sofort da und sucht ohne Netz.
/// Maßgeblich bleibt Cortex: Eine Marke sagt dem Server, welchen Stand der Mac hat; unverändert kostet die Nachfrage Millisekunden.
@MainActor @Observable
final class GedaechtnisBestand {
    static let shared = GedaechtnisBestand()
    static let ohneKategorie = "Ohne Kategorie"

    /// Die neuesten zuerst.
    private(set) var eintraege: [GedaechtnisEintrag] = []
    /// Es gibt einen Bestand, aus der Datei oder vom Server.
    private(set) var geladen = false
    /// Wann der Server diesen Stand zuletzt bestätigt hat.
    private(set) var bestaetigt: Date?
    private(set) var fehler = ""
    private(set) var fragenOffen = 0
    @ObservationIgnored private var marke = ""
    @ObservationIgnored private var laeuft: Task<Void, Never>?
    @ObservationIgnored private var nochmal = false
    private nonisolated static let datei = Pfade.unterstuetzung.appendingPathComponent("langzeitgedaechtnis.json")

    /// Beim Start der App: erst die Datei, einige Sekunden später leise der Server. Nie während eines Sprachgesprächs.
    func hochfahren() {
        Task {
            if let (m, liste, zeit) = await Task.detached(priority: .utility, operation: { Self.ausDatei() }).value, !geladen {
                eintraege = liste; marke = m; bestaetigt = zeit; geladen = true
            }
            try? await Task.sleep(for: .seconds(8))
            while true {
                while SprachSchleife.shared.zustand != .aus { try? await Task.sleep(for: .seconds(10)) }
                await auffrischen()
                await fragenZaehlen()
                try? await Task.sleep(for: .seconds(fehler.isEmpty ? 900 : 120))
            }
        }
    }

    /// Holt den Stand, wenn er sich geändert hat. Mehrere Aufrufer teilen sich einen Abruf.
    func auffrischen() async {
        if let laeuft { await laeuft.value; return }
        let t = Task {
            repeat { nochmal = false; await holen() } while nochmal
        }
        laeuft = t
        await t.value
        laeuft = nil
    }

    /// Nach einer Änderung: Ein schon laufender Abruf kann den alten Stand bringen, darum danach noch einer.
    func nachAenderung() async {
        if laeuft != nil { nochmal = true }
        await auffrischen()
    }

    private func holen() async {
        do {
            let j = try await Cortex.rufe("bestand", ["marke": geladen ? marke : ""], sekunden: 25)
            if j["gleich"] as? Bool != true {
                // Eine Antwort ohne Liste darf nie als „0 Einträge“ erscheinen.
                guard let roh = j["eintraege"] as? [JSONObjekt], let neu = j["marke"] as? String else { throw Cortex.Fehler.abgelehnt("Cortex hat keine Einträge geliefert") }
                let daten = JSON.daten(["marke": neu, "zeit": Date().timeIntervalSince1970, "eintraege": roh] as JSONObjekt)
                let kasten = Kasten(roh)
                let liste = await Task.detached(priority: .userInitiated) {
                    try? daten.write(to: Self.datei, options: .atomic)
                    try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: Self.datei.path)
                    return kasten.wert.compactMap(GedaechtnisEintrag.init)
                }.value
                if liste != eintraege { eintraege = liste }
                marke = neu
            }
            bestaetigt = Date(); geladen = true
            if !fehler.isEmpty { fehler = "" }
        } catch {
            if Task.isCancelled { return }
            if fehler.isEmpty { log("gedaechtnis", "Bestand des Langzeitgedächtnisses nicht aufgefrischt", wo: "Cortex", ergebnis: error.localizedDescription) }
            fehler = error.localizedDescription
        }
    }

    func fragenZaehlen() async {
        if let j = try? await Cortex.rufe("pflege", nil, sekunden: 15), let n = j["fragen"] as? Int { fragenOffen = n }
    }
    func setzeFragen(_ n: Int) { fragenOffen = max(0, n) }

    private struct Kasten: @unchecked Sendable { let wert: [JSONObjekt]; init(_ w: [JSONObjekt]) { wert = w } }

    private nonisolated static func ausDatei() -> (String, [GedaechtnisEintrag], Date)? {
        guard let d = try? Data(contentsOf: datei), let j = JSON.objekt(d), let roh = j["eintraege"] as? [JSONObjekt], let m = j["marke"] as? String else { return nil }
        return (m, roh.compactMap(GedaechtnisEintrag.init), Date(timeIntervalSince1970: j["zeit"] as? Double ?? 0))
    }

    // MARK: Kategorien

    nonisolated static func schluessel(_ k: String) -> String {
        k.precomposedStringWithCanonicalMapping.lowercased().split(separator: "/").map { $0.trimmingCharacters(in: .whitespaces) }.joined(separator: "/")
    }
    nonisolated static func teile(_ k: String) -> [String] { k.split(separator: "/").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty } }

    /// Steht der Eintrag unter diesem Pfad (Haupt-, Unterkategorie …)?
    static func steht(_ e: GedaechtnisEintrag, unter pfad: [String]) -> Bool {
        guard !pfad.isEmpty else { return true }
        if e.kategorien.isEmpty { return pfad.count == 1 && pfad[0] == ohneKategorie }
        let ziel = pfad.map(schluessel)
        return e.kategorien.contains { k in teile(k).prefix(ziel.count).map(schluessel) == ziel }
    }

    /// Die Kategorien unterhalb von [pfad] (leer = Hauptkategorien). Jeder Eintrag zählt je Kategorie einmal, auch mit mehreren Unterkategorien darin.
    func posten(unter pfad: [String], _ sortierung: GedaechtnisSortierung) -> [GedaechtnisPosten] {
        var zahl: [String: (name: String, anzahl: Int, neuester: String)] = [:]
        let ziel = pfad.map(Self.schluessel)
        for e in eintraege {
            var hier: [String: String] = [:]
            if e.kategorien.isEmpty { if pfad.isEmpty { hier[Self.schluessel(Self.ohneKategorie)] = Self.ohneKategorie } }
            for k in e.kategorien {
                let t = Self.teile(k)
                guard t.count > ziel.count, t.prefix(ziel.count).map(Self.schluessel) == ziel else { continue }
                hier[Self.schluessel(t[ziel.count])] = hier[Self.schluessel(t[ziel.count])] ?? t[ziel.count]
            }
            for (s, name) in hier {
                let da = zahl[s]
                zahl[s] = (da?.name ?? name, (da?.anzahl ?? 0) + 1, max(da?.neuester ?? "", e.geaendert))
            }
        }
        let alle = zahl.values.map { GedaechtnisPosten(name: $0.name, anzahl: $0.anzahl, neuester: $0.neuester) }
        func nachName(_ a: GedaechtnisPosten, _ b: GedaechtnisPosten) -> Bool { a.name.localizedStandardCompare(b.name) == .orderedAscending }
        switch sortierung {
        case .aktualitaet: return alle.sorted { $0.neuester != $1.neuester ? $0.neuester > $1.neuester : nachName($0, $1) }
        case .menge: return alle.sorted { $0.anzahl != $1.anzahl ? $0.anzahl > $1.anzahl : nachName($0, $1) }
        case .alphabet: return alle.sorted(by: nachName)
        }
    }

    /// Einträge zu Pfad und Suche, die neuesten zuerst. Alle Wörter müssen vorkommen, gleich ob in Titel, Kategorien oder Text.
    func treffer(unter pfad: [String], suche: String) -> [GedaechtnisEintrag] {
        let worte = suche.folding(options: [.caseInsensitive], locale: nil).precomposedStringWithCanonicalMapping.split(whereSeparator: \.isWhitespace)
        guard !pfad.isEmpty || !worte.isEmpty else { return eintraege }
        return eintraege.filter { e in Self.steht(e, unter: pfad) && worte.allSatisfy { e.suchtext.contains($0) } }
    }

    /// Die vorhandene Kategorie, die ein gesprochener Name meint: genau, sonst fast gleich („Katze“ → „Katzen“) oder als Unterkategorie.
    func meint(_ name: String) -> [String]? {
        let n = Self.schluessel(name)
        guard !n.isEmpty else { return nil }
        if n == Self.schluessel(Self.ohneKategorie) { return [Self.ohneKategorie] }
        let alle = Array(Set(eintraege.flatMap(\.kategorien))).sorted()
        func nah(_ v: String) -> Bool {
            n.count >= 4 && v.count >= 4 && abs(n.count - v.count) <= 2 && n.commonPrefix(with: v).count >= max(4, min(n.count, v.count) - 1)
        }
        if let k = alle.first(where: { Self.schluessel($0) == n }) { return Self.teile(k) }
        let koepfe = Array(Set(alle.compactMap { Self.teile($0).first })).sorted()
        if let k = koepfe.first(where: { Self.schluessel($0) == n }) ?? koepfe.first(where: { nah(Self.schluessel($0)) }) { return [k] }
        if let k = alle.first(where: { Self.teile($0).last.map(Self.schluessel) == n }) ?? alle.first(where: { Self.teile($0).last.map { nah(Self.schluessel($0)) } == true }) { return Self.teile(k) }
        return nil
    }
}
