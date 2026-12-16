import Foundation

/// Laedt programs.json zur Laufzeit aus dem Repo-Ordner -- neue Programme brauchen keinen Neubau.
/// 1:1-Port von Services/Katalogdienst.cs.
enum Katalogdienst {
    static func laden() -> (katalog: ProgrammKatalog, fehler: String?) {
        var datei = Pfade.katalogDatei
        if !FileManager.default.fileExists(atPath: datei) {
            // Rueckfallebene: die Kopie im App-Buendel, damit ein Lauf ohne Repo trotzdem etwas zeigt.
            datei = (Bundle.main.resourcePath ?? "") + "/programs.json"
        }
        guard FileManager.default.fileExists(atPath: datei) else {
            return (ProgrammKatalog(), "Katalog nicht gefunden: \(Pfade.katalogDatei)")
        }

        guard let daten = FileManager.default.contents(atPath: datei) else {
            return (ProgrammKatalog(), "Katalog konnte nicht gelesen werden: \(datei)")
        }

        do {
            var katalog = try JSONDecoder().decode(ProgrammKatalog.self, from: daten)
            if katalog.programme.isEmpty {
                return (ProgrammKatalog(), "Katalog ist leer: \(datei)")
            }
            // Eintraege, die es nur auf manchen Rechnern gibt, verschwinden hier still: derselbe
            // Katalog gilt fuer alle Geraete, zeigt aber nur, was hier wirklich installiert ist.
            katalog.programme.removeAll { $0.ausblendenWennFehlt && !$0.aufDiesemRechnerVorhanden }
            return (katalog, nil)
        } catch {
            return (ProgrammKatalog(), "Katalog konnte nicht gelesen werden: \(error.localizedDescription)")
        }
    }

    /// Der Eintrag, wie programs.json ihn JETZT hält, oder nil (fehlt, unlesbar, halb gespeichert).
    /// Eine Reparatursitzung korrigiert den Katalog bei laufender App; ohne das behielten die Karten
    /// den Eintrag vom App-Start bis zum Neustart (Windows 16.12.2026, Git).
    static func frischerEintrag(_ id: String) -> ProgrammEintrag? {
        let (katalog, fehler) = laden()
        return fehler == nil ? katalog.programme.first { $0.id == id } : nil
    }
}
