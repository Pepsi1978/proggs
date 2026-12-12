import AppKit
import Network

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

    /// Startzeit dieser Instanz (vom System, nicht beim ersten Zugriff): nur eine spaetere Bitte zaehlt.
    static var gestartet: Date { NSRunningApplication.current.launchDate ?? Date.distantPast }

    /// Bleibende Bitte ums Fenster (Gegenstueck zum Windows-Ereignis, das bestehen bleibt).
    private static var zeigenDatei: String {
        (Pfade.benutzerOrdner as NSString).appendingPathComponent("fenster-zeigen")
    }

    static func zeigenAnfordern() {
        Pfade.ordnerAnlegen(Pfade.benutzerOrdner)
        FileManager.default.createFile(atPath: zeigenDatei, contents: Data())
    }

    static func zeigenAngefordert() -> Bool {
        guard let zeit = (try? FileManager.default.attributesOfItem(atPath: zeigenDatei))?[.modificationDate] as? Date else { return false }
        return zeit >= gestartet.addingTimeInterval(-1)
    }

    static func zeigenErledigt() {
        try? FileManager.default.removeItem(atPath: zeigenDatei)
    }

    /// Direkt nach der Anmeldung steht das Netz oft noch nicht (WLAN, VPN). Windows startet die Aufgabe deshalb
    /// 45 s verzoegert. Hier: warten, bis ein Weg ins Netz besteht, dann 5 s Ruhe, hoechstens 45 s; ein von Hand
    /// geoeffnetes Fenster beendet das Warten sofort.
    static func aufNetzWarten() async {
        let monitor = NWPathMonitor()
        final class Stand: @unchecked Sendable { var verbunden = false }
        let stand = Stand()
        monitor.pathUpdateHandler = { stand.verbunden = $0.status == .satisfied }
        monitor.start(queue: DispatchQueue(label: "de.frank.updaterzentrale.netz"))
        defer { monitor.cancel() }
        let ende = Date().addingTimeInterval(45)
        var verbundenSeit: Date?
        while Date() < ende && !fensterSichtbar {
            if stand.verbunden {
                if verbundenSeit == nil { verbundenSeit = Date() }
                if let seit = verbundenSeit, Date().timeIntervalSince(seit) >= 5 { break }
            } else {
                verbundenSeit = nil
            }
            try? await Task.sleep(nanoseconds: 500_000_000)
        }
        Diagnose.ereignis(.info, "hintergrund", "hintergrund.netz",
                          stand.verbunden ? "Netz bereit, Prüfung beginnt." : "Kein Netz nach 45 s, Prüfung beginnt trotzdem.",
                          ["sekunden": Int(Date().timeIntervalSince(gestartet))])
    }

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
            "LimitLoadToSessionType": "Aqua"
            // Kein ProcessType "Background": launchd drosselte sonst den ganzen Prozess samt brew und git,
            // auch nachdem das Fenster von Hand geoeffnet wurde.
        ]
        if let vorhanden = NSDictionary(contentsOfFile: plistPfad), vorhanden.isEqual(to: inhalt) {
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
