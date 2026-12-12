import Foundation

/// Pruefung nach der Mac-Anmeldung. Gegenstueck zur geplanten Aufgabe „Hintergrund“ der Windows-Zentrale
/// (`--hintergrund`, Services/Aufgabenplanung.cs): ein LaunchAgent startet die App nach der Anmeldung
/// unsichtbar (ohne Fenster und Dock-Symbol). Sie gleicht das Repo ab, prueft alle Programme, merkt sich
/// die Antworten und beendet sich wieder. Wird sie waehrenddessen von Hand geoeffnet, erscheint das
/// Fenster mit der laufenden Pruefung.
///
/// Der versteckte Start liest nur: keine Sitzung, kein Sammellauf, keine Portierung (wie unter Windows,
/// `App.FensterSichtbar`). Erst wenn das Fenster sichtbar ist, duerfen die Spezial-Karten etwas anstossen.
enum Hintergrund {
    static let schalter = "--hintergrund"
    static let kennung = "de.frank.updaterzentrale.hintergrund"

    /// Diese Instanz wurde vom LaunchAgent gestartet.
    static let istHintergrundStart = CommandLine.arguments.contains(schalter)

    /// Wahr, sobald das Fenster gezeigt wurde (Start von Hand oder der versteckte Start wurde sichtbar).
    /// Bis dahin startet nichts von selbst.
    nonisolated(unsafe) static var fensterSichtbar = !istHintergrundStart

    /// Bittet eine laufende (womoeglich versteckte) Instanz, ihr Fenster zu zeigen.
    static let zeigenNachricht = Notification.Name("de.frank.updaterzentrale.fensterZeigen")

    static var plistPfad: String {
        (Pfade.heim as NSString).appendingPathComponent("Library/LaunchAgents/\(kennung).plist")
    }

    /// Nur die installierte App traegt sich ein -- ein Pruefbau aus build/ wuerde sonst nach jeder
    /// Anmeldung den Stand eines alten Bauordners starten.
    static var programmDatei: String? {
        let buendel = Bundle.main.bundlePath
        guard buendel.hasPrefix("/Applications/"), let exe = Bundle.main.executablePath else { return nil }
        return exe
    }

    /// Legt den LaunchAgent an oder richtet ihn auf diese Programmdatei aus. Wirkt ab der naechsten Anmeldung;
    /// bewusst kein `launchctl bootstrap`, das wuerde sofort eine zweite Instanz starten.
    /// - Returns: nil bei Erfolg oder wenn nichts zu tun war, sonst der Grund.
    @discardableResult
    static func sicherstellen() -> String? {
        guard let exe = programmDatei else {
            Diagnose.ereignis(.info, "hintergrund", "hintergrund.uebersprungen",
                              "Nicht aus /Applications gestartet – kein LaunchAgent.", ["pfad": Bundle.main.bundlePath])
            return "Die Prüfung nach der Anmeldung lässt sich nur aus der installierten App (/Applications) einrichten."
        }
        let inhalt: [String: Any] = [
            "Label": kennung,
            "ProgramArguments": [exe, schalter],
            "RunAtLoad": true,
            "LimitLoadToSessionType": "Aqua",
            "ProcessType": "Background"
        ]
        if let vorhanden = NSDictionary(contentsOfFile: plistPfad) as? [String: Any],
           (vorhanden["ProgramArguments"] as? [String]) == [exe, schalter] {
            return nil
        }
        do {
            Pfade.ordnerAnlegen((plistPfad as NSString).deletingLastPathComponent)
            let daten = try PropertyListSerialization.data(fromPropertyList: inhalt, format: .xml, options: 0)
            try daten.write(to: URL(fileURLWithPath: plistPfad), options: .atomic)
            Diagnose.ereignis(.info, "hintergrund", "hintergrund.eingerichtet", "LaunchAgent angelegt: \(plistPfad)", ["exe": exe])
            return nil
        } catch {
            Diagnose.ereignis(.warnung, "hintergrund", "hintergrund.fehler", error.localizedDescription, ["pfad": plistPfad])
            return "Die Prüfung nach der Anmeldung ließ sich nicht einrichten: \(error.localizedDescription)"
        }
    }

    /// Entfernt den LaunchAgent. Kein `launchctl bootout`: das beendete eine gerade laufende versteckte Instanz.
    static func entfernen() {
        guard FileManager.default.fileExists(atPath: plistPfad) else { return }
        do {
            try FileManager.default.removeItem(atPath: plistPfad)
            Diagnose.ereignis(.info, "hintergrund", "hintergrund.entfernt", "LaunchAgent entfernt: \(plistPfad)", [:])
        } catch {
            Diagnose.ereignis(.warnung, "hintergrund", "hintergrund.fehler", error.localizedDescription, ["pfad": plistPfad])
        }
    }
}
