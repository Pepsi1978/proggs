import Foundation

/// Suche in den Erinnerungen, wie ErinnerungSuche.kt am Handy. Gleichnamige sind normal (jede Hausmüll-Abholung heißt „Mülltonne rausstellen“):
/// Beim Lesen sind mehrere Treffer eine Auskunft, nur beim Ändern muss genau eine gemeint sein. Beide Antworten nennen je Treffer Datum und id.
enum ErinnerungSuche {
    private static let hoechstens = 40

    static func kopf(_ e: Erinnerung) -> String {
        "\(e.datumAnzeige): \(e.zeile) [id \(e.id)]" + (e.wecker ? " (Wecker)" : "")
            + (e.ort != nil && e.ortAusgeloest > 0 ? " (zuletzt ausgelöst \(ErinnerungZeit.zeitText(e.ortAusgeloest)))" : "") + (e.erledigt != 0 ? " (erledigt)" : "")
    }

    /// Wortteil in Listenzeile, Kurzfassung oder Inhalt; das Nächste zuerst, dann ohne Termin, dann Vergangenes und Erledigtes (Jüngstes zuerst).
    static func treffer(_ alle: [Erinnerung], _ suche: String, jetzt: Int64) -> [Erinnerung] {
        let wort = sauber(suche).lowercased()
        if wort.isEmpty { return [] }
        let passend = alle.filter { $0.zeile.lowercased().contains(wort) || $0.kurz.lowercased().contains(wort) || $0.text.lowercased().contains(wort) }
        func offen(_ e: Erinnerung) -> Bool { e.erledigt == 0 && (e.termin.map { $0 >= jetzt } ?? true) }
        return passend.filter(offen).sorted { ($0.termin ?? .max) < ($1.termin ?? .max) }
            + passend.filter { !offen($0) }.sorted { ($0.termin ?? 0) > ($1.termin ?? 0) }
    }

    static func keine(_ suche: String) -> String { "Keine Erinnerung passt zu „\(sauber(suche))“." }

    /// Antwort beim Lesen, wenn mehrere passen.
    static func auswahl(_ suche: String, _ treffer: [Erinnerung]) -> String {
        "\(treffer.count) Erinnerungen passen zu „\(sauber(suche))“:\n" + liste(treffer) + "\nEine davon vollständig: mit ihrer id erneut lesen."
    }

    /// Antwort beim Ändern, wenn mehrere passen.
    static func rueckfrage(_ suche: String, _ treffer: [Erinnerung]) -> String {
        "Nichts geändert: Mehrere Erinnerungen passen zu „\(sauber(suche))“:\n" + liste(treffer)
            + "\nRufe das Werkzeug mit der id der gemeinten erneut auf; ist unklar, welche, frag Frank nach dem Datum."
    }

    private static func sauber(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }

    /// Stehen Datum und Zeile mehrfach da, unterscheidet zusätzlich die Kurzfassung.
    private static func liste(_ treffer: [Erinnerung]) -> String {
        let anzahl = Dictionary(treffer.map { ([$0.datumAnzeige, $0.zeile], 1) }, uniquingKeysWith: +)
        let zeilen = treffer.prefix(hoechstens).map { e in
            "- " + kopf(e) + ((anzahl[[e.datumAnzeige, e.zeile]] ?? 0) > 1 && e.kurz != e.zeile ? " — \(e.kurz)" : "")
        }
        return zeilen.joined(separator: "\n") + (treffer.count > hoechstens ? "\n… und \(treffer.count - hoechstens) weitere, bitte genauer suchen." : "")
    }
}
