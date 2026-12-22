import Foundation

/// Flaschenhals-Konsolidierer: duenne Karte ueber der gemeinsamen Logik `Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py`
/// (dieselbe Datei nutzt die Windows-Zentrale, Port von Providers/FlaschenhalsAktualisierer.cs). Einmal pro Woche, auf
/// genau einem Rechner (Power-PC, HP-Laptop oder Mac), prueft und konsolidiert eine Sitzung alle Regeln, die der Skill
/// session-flaschenhals aufgestellt hat, damit sie das Programmieren beschleunigen statt bremsen. Pruefen liest das Buch
/// auf origin/main (letzter Lauf, naechster Termin); Aktualisieren beansprucht die Woche atomar (Push ins Buch) und
/// startet eine OpenLauncher-Sitzung (neuestes Opus aus models.json, Profil minimal, Schnellmodus, Effort xhigh).
///
/// Der Knopf beansprucht und startet; genau das bestaetigt die Kette sofort: Der Fingerabdruck enthaelt den Anspruch und
/// bewegt sich damit beim Beanspruchen, eine laufende Sitzung (hier oder anderswo) gilt als "aktuell". Kein
/// "ausstehend": das wuerde nach 7 Tagen als nicht verifiziert gelten, genau wenn die Karte wieder faellig ist.
struct FlaschenhalsAktualisierer: Aktualisierer {
    let art = "flaschenhals"

    static var skript: String {
        (Pfade.repoWurzel as NSString).appendingPathComponent("Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py")
    }

    static let befehlsbeschreibung = "python3 Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py starten → OpenLauncher --jarvis-auftrag <auftrag> "
        + "--profil minimal --modus schnell --modell <neuestes Opus> --effort xhigh"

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
        // Der versteckte Anmeldestart liest nur (Windows: App.FensterSichtbar).
        guard Hintergrund.fensterSichtbar else {
            return PruefErgebnis(zustand: .abgebrochen, meldung: "Im versteckten Start wird keine Sitzung gestartet.")
        }
        // Das Skript begrenzt sich selbst auf knapp 10 Minuten (Holen 60 s, Push 90 s, drei Runden).
        let start = Laufart.startArgumente
        let (erg, daten) = await SitzungsStartSperre.geteilt.exklusiv { await Self.lauf(start, zeit: 660) }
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
            _ = await Self.lauf(["freigeben", "--grund", "OpenLauncher fehlt"], zeit: 660)
            return PruefErgebnis(zustand: .fehler, meldung: "OpenLauncher nicht gefunden: " + OpenCodeSitzungAktualisierer.launcherExe)
        }
        let argumente = ["--jarvis-auftrag", auftrag, "--name", name,
                         "--profil", g["profil"] as? String ?? "minimal", "--modus", g["modus"] as? String ?? "schnell",
                         "--modell", modell, "--effort", g["effort"] as? String ?? "xhigh", "--ordner", Pfade.repoWurzel]
        protokoll.berichte("OpenLauncher " + argumente.joined(separator: " "))
        guard let code = await OpenCodeSitzungAktualisierer.launcherStarten(argumente) else {
            return PruefErgebnis(zustand: .fertig,
                                 meldung: "Der OpenLauncher hat sich nach zwei Minuten nicht zurückgemeldet – die Sitzung läuft vermutlich. "
                                        + "Die Karte zeigt, auf welchem Rechner sie läuft.")
        }
        if code != 0 {
            _ = await Self.lauf(["freigeben", "--grund", "OpenLauncher-Code \(code)"], zeit: 660)
            return PruefErgebnis(zustand: .fehler,
                                 meldung: "Der OpenLauncher konnte die Sitzung nicht starten (Code \(code)) – Anspruch zurückgegeben.")
        }
        protokoll.berichte("Sitzung gestartet, Auftrag: " + auftrag)
        return PruefErgebnis(zustand: .fertig, installierteVersion: daten?["eingebaut"] as? String ?? "",
                             meldung: "OpenLauncher-Sitzung gestartet (\(modell), minimal, Schnellmodus, Effort xhigh): prüft und konsolidiert alle "
                                    + "Session-Flaschenhals-Regeln, danach Standard-Review (zwei Agenten, höchstens 20 Befunde). Danach meldet sie "
                                    + "sich als erledigt, und die Karte ist eine Woche lang aktuell.",
                             protokoll: erg.ausgabe)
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
        // Laeuft hier oder anderswo oder pausiert nach Fehlstarts (wird danach von selbst wieder faellig): nichts zu tun,
        // der Text sagt wo, seit wann oder bis wann. Nie .fehler/.unbekannt: beides gilt als gescheiterte Pruefung.
        case "aktuell", "laeuft", "blockiert": zustand = .aktuell
        case "faellig": zustand = .updateVerfuegbar
        case "gestartet": zustand = .fertig
        case "fehler": zustand = .fehler
        default: zustand = .unbekannt
        }
        return PruefErgebnis(zustand: zustand, installierteVersion: d["eingebaut"] as? String ?? "", verfuegbareVersion: "",
                             meldung: d["text"] as? String ?? "", protokoll: erg.ausgabe)
    }
}
