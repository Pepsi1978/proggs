import Foundation

/// Flaschenhals-Konsolidierer: duenne Karte ueber der gemeinsamen Logik `Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py`
/// (dieselbe Datei nutzt die Windows-Zentrale, Port von Providers/FlaschenhalsAktualisierer.cs). Einmal pro Woche, auf
/// genau einem Rechner (Power-PC, HP-Laptop oder Mac), prueft und konsolidiert eine Sitzung alle Regeln, die der Skill
/// session-flaschenhals aufgestellt hat, damit sie das Programmieren beschleunigen statt bremsen. Pruefen liest das Buch
/// auf origin/main (letzter Lauf, naechster Termin); Aktualisieren beansprucht die Woche atomar (Push ins Buch) und
/// startet eine OpenLauncher-Sitzung (neuestes Opus aus models.json, Profil minimal, Schnellmodus, Effort max).
///
/// Der Lauf endet "ausstehend": Fingerabdruck = Zeitpunkt der letzten fertigen Konsolidierung, die naechste Pruefung
/// bestaetigt ihn, sobald die Sitzung "erledigt" gemeldet hat. Eine verfuegbare Version zeigt die Karte nie an.
struct FlaschenhalsAktualisierer: Aktualisierer {
    let art = "flaschenhals"

    static var skript: String {
        (Pfade.repoWurzel as NSString).appendingPathComponent("Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py")
    }

    static let befehlsbeschreibung = "python3 Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py starten → OpenLauncher --jarvis-auftrag <auftrag> "
        + "--profil minimal --modus schnell --modell <neuestes Opus> --effort max"

    private static func lauf(_ befehl: [String], zeit: TimeInterval) async -> (BefehlErgebnis, [String: Any]?) {
        let json = (NSTemporaryDirectory() as NSString).appendingPathComponent("flaschenhals-\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(atPath: json) }
        let erg = await Kommandozeile.ausfuehren("/usr/bin/python3", [skript] + befehl, zeitlimit: zeit,
                                                 arbeitsverzeichnis: Pfade.repoWurzel,
                                                 zusatzUmgebung: ["FLASCHENHALS_JSON": json])
        let daten = (try? Data(contentsOf: URL(fileURLWithPath: json)))
            .flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
        return (erg, daten)
    }

    func pruefen(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        guard FileManager.default.fileExists(atPath: Self.skript) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Skript fehlt: " + Self.skript)
        }
        let (erg, daten) = await Self.lauf(["status"], zeit: 180)
        protokoll.berichte(erg.ausgabe)
        return Self.einordnen(daten, erg)
    }

    func aktualisieren(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        let (erg, daten) = await Self.lauf(["starten"], zeit: 300)
        protokoll.berichte(erg.ausgabe)
        guard let g = daten?["gestartet"] as? [String: Any] else {
            var e = Self.einordnen(daten, erg)
            if e.zustand != .fehler && e.zustand != .aktuell { e.zustand = .abgebrochen }
            return e
        }
        let text = g["text"] as? String ?? ""
        guard (g["ok"] as? Bool) == true, let auftrag = g["auftrag"] as? String, let modell = g["modell"] as? String else {
            // Nicht faellig, laeuft anderswo oder pausiert: nichts beansprucht.
            let e = Self.einordnen(daten, erg)
            if e.zustand == .aktuell || e.zustand == .fehler { return e }
            return PruefErgebnis(zustand: .abgebrochen, meldung: text, protokoll: erg.ausgabe)
        }
        let name = g["name"] as? String ?? "Updater-Zentrale: Flaschenhals-Konsolidierer"

        guard FileManager.default.isExecutableFile(atPath: OpenCodeSitzungAktualisierer.launcherExe) else {
            _ = await Self.lauf(["freigeben", "--grund", "OpenLauncher fehlt"], zeit: 120)
            return PruefErgebnis(zustand: .fehler, meldung: "OpenLauncher nicht gefunden: " + OpenCodeSitzungAktualisierer.launcherExe)
        }
        let argumente = ["--jarvis-auftrag", auftrag, "--name", name,
                         "--profil", g["profil"] as? String ?? "minimal", "--modus", g["modus"] as? String ?? "schnell",
                         "--modell", modell, "--effort", g["effort"] as? String ?? "max", "--ordner", Pfade.repoWurzel]
        protokoll.berichte("OpenLauncher " + argumente.joined(separator: " "))
        guard let code = await OpenCodeSitzungAktualisierer.launcherStarten(argumente) else {
            return PruefErgebnis(zustand: .fertig,
                                 meldung: "Der OpenLauncher hat sich nach zwei Minuten nicht zurückgemeldet – die Sitzung läuft vermutlich. "
                                        + "Die Karte bestätigt den Lauf, sobald die Sitzung ihn als erledigt meldet.",
                                 erstNachNeustart: true)
        }
        if code != 0 {
            _ = await Self.lauf(["freigeben", "--grund", "OpenLauncher-Code \(code)"], zeit: 120)
            return PruefErgebnis(zustand: .fehler,
                                 meldung: "Der OpenLauncher konnte die Sitzung nicht starten (Code \(code)) – Anspruch zurückgegeben.")
        }
        protokoll.berichte("Sitzung gestartet, Auftrag: " + auftrag)
        return PruefErgebnis(zustand: .fertig, installierteVersion: daten?["eingebaut"] as? String ?? "",
                             meldung: "OpenLauncher-Sitzung gestartet (\(modell), minimal, Schnellmodus, Effort max): prüft und konsolidiert alle "
                                    + "Session-Flaschenhals-Regeln mit dem Berater, danach Review mit bis zu 100 Befunden. Die Karte bestätigt "
                                    + "den Lauf, sobald die Sitzung ihn als erledigt meldet.",
                             protokoll: erg.ausgabe, erstNachNeustart: true)
    }

    func fingerabdruck(_ eintrag: ProgrammEintrag) async -> String {
        let (_, daten) = await Self.lauf(["status", "--ohne-holen"], zeit: 120)
        return daten?["fingerabdruck"] as? String ?? ""
    }

    static func einordnen(_ daten: [String: Any]?, _ erg: BefehlErgebnis) -> PruefErgebnis {
        guard let d = daten, let z = d["zustand"] as? String else {
            let letzte = erg.ausgabe.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.last { !$0.isEmpty } ?? ""
            return PruefErgebnis(zustand: .fehler, meldung: "Flaschenhals-Konsolidierer ohne Ergebnis: " + letzte, protokoll: erg.ausgabe)
        }
        let zustand: UpdateZustand
        switch z {
        case "aktuell": zustand = .aktuell
        // Laeuft (hier oder anderswo) oder pausiert nach Fehlstarts: der Grund steht auf der Karte; Aktualisieren meldet
        // ihn dann nur und startet nichts.
        case "faellig", "laeuft", "blockiert": zustand = .updateVerfuegbar
        case "gestartet": zustand = .fertig
        case "fehler": zustand = .fehler
        default: zustand = .unbekannt
        }
        return PruefErgebnis(zustand: zustand, installierteVersion: d["eingebaut"] as? String ?? "", verfuegbareVersion: "",
                             meldung: d["text"] as? String ?? "", protokoll: erg.ausgabe)
    }
}
