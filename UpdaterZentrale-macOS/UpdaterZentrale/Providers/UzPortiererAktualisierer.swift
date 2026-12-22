import Foundation

/// Windows-UpdateZentrale-Portierer: duenne Karte ueber der gemeinsamen Logik `Werkzeuge/updatezentrale-portierer/portierer.py`,
/// Richtung windows-nach-mac (die Windows-Zentrale nutzt dasselbe Skript als mac-nach-windows, Gegenstueck zu
/// Providers/UzPortiererAktualisierer.cs). Pruefen zaehlt die Commits seit dem letzten Abgleich, die nur `UpdateZentrale/`
/// geaendert haben (nicht im Gleichschritt gebaut, keine Portierungs-Markierung); Aktualisieren beansprucht die Richtung
/// atomar (Push ins Buch, Basis-Commit festgehalten) und startet eine OpenLauncher-Sitzung (neuestes Opus aus models.json,
/// Profil minimal, Schnellmodus, Effort high), die jede portierbare neue Funktion in die Mac-Zentrale uebernimmt
/// und mit einem Standard-Review (zwei Agenten, höchstens 20 Befunde) abschliesst.
///
/// Gleiche Kartensemantik wie `UzOptimiererAktualisierer`: Der Fingerabdruck enthaelt den Anspruch, eine laufende Sitzung
/// gilt als "aktuell", der versteckte Anmeldestart liest nur.
struct UzPortiererAktualisierer: Aktualisierer {
    let art = "uzportierer"

    static let richtung = "windows-nach-mac"

    static var skript: String {
        (Pfade.repoWurzel as NSString).appendingPathComponent("Werkzeuge/updatezentrale-portierer/portierer.py")
    }

    static let befehlsbeschreibung = "python3 Werkzeuge/updatezentrale-portierer/portierer.py starten --richtung \(richtung) → OpenLauncher "
        + "--jarvis-auftrag <auftrag> --profil minimal --modus schnell --modell <neuestes Opus> --effort high"

    private static func lauf(_ befehl: [String], zeit: TimeInterval) async -> (BefehlErgebnis, [String: Any]?) {
        let json = (NSTemporaryDirectory() as NSString).appendingPathComponent("uzportierer-\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(atPath: json) }
        let erg = await Kommandozeile.ausfuehren("/usr/bin/python3", [skript] + befehl + ["--richtung", richtung], zeitlimit: zeit,
                                                 arbeitsverzeichnis: Pfade.repoWurzel,
                                                 zusatzUmgebung: ["UZPORT_JSON": json])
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
        guard FileManager.default.fileExists(atPath: Self.skript) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Skript fehlt: " + Self.skript)
        }
        let marke = AbbruchMarke.aktuell
        // Das Skript begrenzt sich selbst auf knapp 10 Minuten (Holen 60 s, Push 90 s, drei Runden). Ohne Abbruch-Marke:
        // Ein Abbruch nach dem gelandeten Push, aber vor dem JSON, hinterliesse einen Anspruch ohne Sitzung (24 h "laeuft").
        // Nacheinander mit Optimierer und Konsolidierer, damit jeder den Anspruch des anderen schon auf origin/main sieht.
        let start = Laufart.startArgumente
        let (erg, daten) = await SitzungsStartSperre.geteilt.exklusiv {
            await AbbruchMarke.$aktuell.withValue(nil) { await Self.lauf(start, zeit: 660) }
        }
        protokoll.berichte(erg.ausgabe)
        guard let g = daten?["gestartet"] as? [String: Any] else {
            var e = Self.einordnen(daten, erg)
            if e.zustand != .fehler && e.zustand != .aktuell { e.zustand = .abgebrochen }
            return e
        }
        let text = g["text"] as? String ?? ""
        guard (g["ok"] as? Bool) == true, let auftrag = g["auftrag"] as? String, let modell = g["modell"] as? String else {
            // Nicht faellig, laeuft anderswo, pausiert oder Optimierer/Konsolidierer laufen: nichts beansprucht.
            let e = Self.einordnen(daten, erg)
            if e.zustand == .aktuell || e.zustand == .fehler { return e }
            return PruefErgebnis(zustand: .abgebrochen, meldung: text, protokoll: erg.ausgabe)
        }
        let name = g["name"] as? String ?? "Windows-UpdateZentrale-Portierer"
        // Abbrechen waehrend `starten` (oder des Wartens auf die Sperre): Anspruch zurueck, keine Sitzung.
        if marke?.istAbgebrochen == true {
            await Self.freigeben("abgebrochen")
            return PruefErgebnis(zustand: .abgebrochen, meldung: "Abgebrochen – Anspruch zurückgegeben, keine Sitzung gestartet.",
                                 protokoll: erg.ausgabe)
        }

        // Ab hier ist die Richtung beansprucht: Scheitert der Launcher, wird der Anspruch zurueckgegeben.
        guard FileManager.default.isExecutableFile(atPath: OpenCodeSitzungAktualisierer.launcherExe) else {
            await Self.freigeben("OpenLauncher fehlt")
            return PruefErgebnis(zustand: .fehler, meldung: "OpenLauncher nicht gefunden: " + OpenCodeSitzungAktualisierer.launcherExe
                                                           + " – Anspruch zurückgegeben.")
        }
        let argumente = ["--jarvis-auftrag", auftrag, "--name", name,
                         "--profil", g["profil"] as? String ?? "minimal", "--modus", g["modus"] as? String ?? "schnell",
                         "--modell", modell, "--effort", g["effort"] as? String ?? "high", "--ordner", Pfade.repoWurzel]
        protokoll.berichte("OpenLauncher " + argumente.joined(separator: " "))
        guard let code = await OpenCodeSitzungAktualisierer.launcherStarten(argumente) else {
            return PruefErgebnis(zustand: .fertig,
                                 meldung: "Der OpenLauncher hat sich nach zwei Minuten nicht zurückgemeldet – die Sitzung läuft vermutlich. "
                                        + "Die Karte zeigt, auf welchem Rechner sie läuft.")
        }
        if code != 0 {
            await Self.freigeben("OpenLauncher-Code \(code)")
            return PruefErgebnis(zustand: .fehler,
                                 meldung: "Der OpenLauncher konnte die Sitzung nicht starten (Code \(code)) – Anspruch zurückgegeben.")
        }
        protokoll.berichte("Sitzung gestartet, Auftrag: " + auftrag)
        return PruefErgebnis(zustand: .fertig, installierteVersion: daten?["eingebaut"] as? String ?? "",
                             meldung: "OpenLauncher-Sitzung gestartet (\(modell), minimal, Schnellmodus, Effort high): portiert die neuen, portierbaren "
                                    + "Funktionen der Windows-UpdateZentrale in die macOS-UpdaterZentrale, danach Standard-Review (zwei Agenten, höchstens 20 Befunde). "
                                    + "Danach meldet sie sich als erledigt, und die Karte ist aktuell, bis unter Windows wieder etwas Neues dazukommt.",
                             protokoll: erg.ausgabe)
    }

    /// Gibt den Anspruch zurueck, auch wenn der Nutzer das Update gerade abgebrochen hat (Windows: CancellationToken.None).
    private static func freigeben(_ grund: String) async {
        _ = await AbbruchMarke.$aktuell.withValue(nil) { await lauf(["freigeben", "--grund", grund], zeit: 660) }
    }

    func fingerabdruck(_ eintrag: ProgrammEintrag) async -> String {
        let (_, daten) = await Self.lauf(["status", "--ohne-holen"], zeit: 120)
        return daten?["fingerabdruck"] as? String ?? ""
    }

    /// "Installiert" ist der zuletzt abgeglichene Windows-Stand; offene Aenderungen und letzter Abgleich stehen in der Meldung.
    static func einordnen(_ daten: [String: Any]?, _ erg: BefehlErgebnis) -> PruefErgebnis {
        guard let d = daten, let z = d["zustand"] as? String else {
            let letzte = erg.ausgabe.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.last { !$0.isEmpty } ?? ""
            return PruefErgebnis(zustand: .fehler, meldung: "Windows-UpdateZentrale-Portierer ohne Ergebnis: " + letzte, protokoll: erg.ausgabe)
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

/// Das Beanspruchen der Sitzungs-Karten, die an denselben Dateien der Zentralen arbeiten (Optimierer, Konsolidierer,
/// Portierer), laeuft in dieser App nacheinander. Sonst holen im Sammellauf zwei `starten` zugleich origin/main, sehen beide
/// keinen fremden Anspruch und starten zwei Sitzungen. Die Skripte pruefen einander (`fremder_lauf`), sobald der erste
/// Anspruch gepusht ist; die Sperre sorgt nur dafuer, dass er das ist, bevor der naechste holt.
actor SitzungsStartSperre {
    static let geteilt = SitzungsStartSperre()
    private var belegt = false
    private var wartende: [CheckedContinuation<Void, Never>] = []

    func exklusiv<T>(_ arbeit: () async -> T) async -> T {
        if belegt {
            await withCheckedContinuation { wartende.append($0) }  // die Freigabe reicht `belegt` direkt weiter
        } else {
            belegt = true
        }
        let ergebnis = await arbeit()
        if wartende.isEmpty { belegt = false } else { wartende.removeFirst().resume() }
        return ergebnis
    }
}
