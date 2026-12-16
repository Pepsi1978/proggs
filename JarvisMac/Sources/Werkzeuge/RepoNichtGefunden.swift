import Foundation

/// Antwort für repo_lesen am Mac, wenn eine angefragte Datei oder ein Ordner im Repo nicht existiert, wie RepoNichtGefunden am Handy (1.8.1081).
///
/// Hintergrund (15.12.2026): Ein Modell riet einen Pfad, den es im Repo nicht gibt, und bekam nur einen Fehler ohne Korrekturhilfe.
/// Ein falscher Pfad ist eine Eingabe des Modells, kein Fehler von Jarvis: Es bekommt eine normale Antwort mit dem Pfad und den
/// vorhandenen Einträgen des nächsten Ordners darüber. Gibt es den Pfad doch (etwa ein Symlink nach außen), liefert [text] nil und
/// der Aufrufer meldet den ursprünglichen Fehler. Nur reiner Textaufbau, damit er ohne git prüfbar bleibt.
enum RepoNichtGefunden {
    static let eintraegeHoechstens = 40
    static let gleichnamigHoechstens = 10
    /// Ende der ersten Zeile; am Mac liest Jarvis das Repo selbst, deshalb nicht „GitHub“ wie am Handy.
    static let ersteZeileEnde = " nicht (im Repo nicht gefunden)."

    /// [eintraege]: vollständige Pfade ab Repo-Wurzel mit „ist Ordner“. nil, wenn es [pfad] dort gibt.
    static func text(pfad: String, zweig: String, eintraege: [(pfad: String, ordner: Bool)], gekuerzt: Bool = false) -> String? {
        guard !pfad.isEmpty, !eintraege.contains(where: { $0.pfad == pfad }) else { return nil }
        let ordner = Set(eintraege.filter(\.ordner).map(\.pfad))
        // Nächster vorhandener Ordner über dem Pfad; "" = oberste Ebene.
        let teile = pfad.components(separatedBy: "/")
        let vorhanden = stride(from: teile.count - 1, through: 1, by: -1).map { teile.prefix($0).joined(separator: "/") }
            .first { ordner.contains($0) } ?? ""
        func letzter(_ p: String) -> String { p.components(separatedBy: "/").last ?? p }
        func gleich(_ a: String, _ b: String) -> Bool { a.caseInsensitiveCompare(b) == .orderedSame }
        let inhalt = Array(Set(eintraege.filter { e in
            e.pfad != vorhanden && (vorhanden.isEmpty ? !e.pfad.contains("/")
                : e.pfad.hasPrefix(vorhanden + "/") && !e.pfad.dropFirst(vorhanden.count + 1).contains("/"))
        }.map { letzter($0.pfad) + ($0.ordner ? "/" : "") })).sorted()
        let name = teile.last ?? pfad
        let schreibweise = eintraege.first { gleich($0.pfad, pfad) && $0.pfad != pfad }?.pfad
        var gesehen = Set<String>()
        let gleichnamig = eintraege.filter { gleich(letzter($0.pfad), name) && $0.pfad != pfad && $0.pfad != schreibweise }
            .map(\.pfad).filter { gesehen.insert($0).inserted }.prefix(gleichnamigHoechstens)
        var t = "„\(pfad)“ gibt es auf Zweig \(zweig)\(ersteZeileEnde)"
        if let schreibweise { t += "\nGleicher Pfad in anderer Schreibweise: \(schreibweise)" }
        if !gleichnamig.isEmpty { t += "\nGleichnamig an anderer Stelle: " + gleichnamig.joined(separator: ", ") }
        let liste = inhalt.prefix(eintraegeHoechstens).joined(separator: ", ")
        t += "\n" + (vorhanden.isEmpty ? "Oberste Ebene" : "Nächster vorhandener Ordner „\(vorhanden)“") + " enthält" +
            (inhalt.count > eintraegeHoechstens ? " (die ersten \(eintraegeHoechstens) von \(inhalt.count))" : "") + ": " + (liste.isEmpty ? "nichts" : liste)
        if gekuerzt { t += "\n(Die Liste ist gekürzt; Unterordner mit aktion=dateien einzeln abfragen.)" }
        t += "\nWeiter mit einem vorhandenen Pfad (aktion=datei oder dateien) oder aktion=suche; nicht raten."
        return t
    }

    /// Dateien von `git ls-files` als Einträge samt aller Ordner darüber. [nurOben]: nur die oberste Ebene (Ordner mit „/“ darunter).
    static func eintraege(lsFiles: String, nurOben: Bool) -> [(pfad: String, ordner: Bool)] {
        var gesehen = Set<String>(), r: [(pfad: String, ordner: Bool)] = []
        func dazu(_ p: String, _ o: Bool) { if gesehen.insert(p).inserted { r.append((p, o)) } }
        for z in lsFiles.split(separator: "\n") {
            let teile = z.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
            if nurOben { dazu(teile[0], teile.count > 1); continue }
            for i in stride(from: 1, to: teile.count, by: 1) { dazu(teile.prefix(i).joined(separator: "/"), true) }
            dazu(String(z), false)
        }
        return r
    }

    /// Zeilen von `git ls-tree` („<modus> <art> <sha>\t<pfad>“) als Einträge.
    static func eintraege(lsTree: String) -> [(pfad: String, ordner: Bool)] {
        lsTree.split(separator: "\n").compactMap { z in
            guard let tab = z.firstIndex(of: "\t") else { return nil }
            let kopf = z[..<tab].split(separator: " ")
            return (String(z[z.index(after: tab)...]), kopf.count > 1 && kopf[1] == "tree")
        }
    }
}
