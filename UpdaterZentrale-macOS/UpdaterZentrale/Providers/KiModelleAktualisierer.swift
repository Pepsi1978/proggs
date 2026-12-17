import Foundation

/// KI-Modell-Updater: duenne Karte ueber der gemeinsamen Logik `Werkzeuge/ki-modelle/ki_modelle.py` (dieselbe Datei
/// nutzt die Windows-Zentrale, Port von Providers/KiModelleAktualisierer.cs). Pruefen vergleicht die in
/// OpenLauncher/models.json (origin/main) eingebauten Modelle mit models.dev und OpenRouter: eine hoehere Version einer
/// schon genutzten Familie (GPT Astra, Claude Opus, Gemini Argon, Kimi Pro …) ist ein Update. Aktualisieren beansprucht
/// es atomar fuer alle Rechner (Push ins Buch) und startet genau eine OpenLauncher-Sitzung (neuestes Opus aus
/// models.json, Profil minimal, Schnellmodus, Effort high), die das neue Modell ueberall einbaut -- Jarvis auf dem
/// Handy zuerst -- und den Vorgaenger derselben Familie entfernt.
///
/// Wie die OpenCode-Sitzung endet der Lauf "ausstehend": die naechste Pruefung bestaetigt ihn, sobald models.json auf
/// origin/main das neue Modell zeigt (Fingerabdruck = Hash der beobachteten Slugs). Eine verfuegbare Version zeigt die
/// Karte bewusst nie an -- sie wuerde sonst mit diesem Hash verglichen.
struct KiModelleAktualisierer: Aktualisierer {
    let art = "kimodelle"

    static var skript: String {
        (Pfade.repoWurzel as NSString).appendingPathComponent("Werkzeuge/ki-modelle/ki_modelle.py")
    }

    static let befehlsbeschreibung = "python3 Werkzeuge/ki-modelle/ki_modelle.py starten → OpenLauncher --jarvis-auftrag <auftrag> "
        + "--profil minimal --modus schnell --modell <neuestes Opus> --effort high"

    private static func lauf(_ befehl: [String], zeit: TimeInterval) async -> (BefehlErgebnis, [String: Any]?) {
        let json = (NSTemporaryDirectory() as NSString).appendingPathComponent("ki-modelle-\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(atPath: json) }
        let erg = await Kommandozeile.ausfuehren("/usr/bin/python3", [skript] + befehl, zeitlimit: zeit,
                                                 arbeitsverzeichnis: Pfade.repoWurzel,
                                                 zusatzUmgebung: ["KI_MODELLE_JSON": json])
        let daten = (try? Data(contentsOf: URL(fileURLWithPath: json)))
            .flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
        return (erg, daten)
    }

    func pruefen(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        guard FileManager.default.fileExists(atPath: Self.skript) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Skript fehlt: " + Self.skript)
        }
        let (erg, daten) = await Self.lauf([Hintergrund.fensterSichtbar ? "pruefen" : "status"], zeit: 240)
        protokoll.berichte(erg.ausgabe)
        return Self.einordnen(daten, erg)
    }

    func aktualisieren(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        // Der versteckte Anmeldestart liest nur (Windows: App.FensterSichtbar).
        guard Hintergrund.fensterSichtbar else {
            return PruefErgebnis(zustand: .abgebrochen, meldung: "Im versteckten Start wird keine Sitzung gestartet.")
        }
        let (erg, daten) = await Self.lauf(Laufart.startArgumente, zeit: 540)
        protokoll.berichte(erg.ausgabe)
        guard let g = daten?["gestartet"] as? [String: Any] else {
            // Nichts zu starten (schon aktuell, Sitzung laeuft anderswo, blockiert): kein Fehler, keine Uebergabe.
            var e = Self.einordnen(daten, erg)
            if e.zustand != .fehler && e.zustand != .aktuell { e.zustand = .abgebrochen }
            return e
        }
        let text = g["text"] as? String ?? ""
        guard (g["ok"] as? Bool) == true, let auftrag = g["auftrag"] as? String, let modell = g["modell"] as? String else {
            return PruefErgebnis(zustand: .abgebrochen, meldung: text, protokoll: erg.ausgabe)
        }
        let schluessel = (g["schluessel"] as? [String] ?? []).joined(separator: ",")
        let name = g["name"] as? String ?? "Updater-Zentrale: KI-Modelle"

        guard FileManager.default.isExecutableFile(atPath: OpenCodeSitzungAktualisierer.launcherExe) else {
            _ = await Self.lauf(["freigeben", "--schluessel", schluessel, "--grund", "OpenLauncher fehlt"], zeit: 120)
            return PruefErgebnis(zustand: .fehler, meldung: "OpenLauncher nicht gefunden: " + OpenCodeSitzungAktualisierer.launcherExe)
        }
        let argumente = ["--jarvis-auftrag", auftrag, "--name", name,
                         "--profil", g["profil"] as? String ?? "minimal", "--modus", g["modus"] as? String ?? "schnell",
                         "--modell", modell, "--effort", g["effort"] as? String ?? "high", "--ordner", Pfade.repoWurzel]
        protokoll.berichte("OpenLauncher " + argumente.joined(separator: " "))
        guard let code = await OpenCodeSitzungAktualisierer.launcherStarten(argumente) else {
            return PruefErgebnis(zustand: .fertig,
                                 meldung: "Der OpenLauncher hat sich nach zwei Minuten nicht zurückgemeldet – die Sitzung läuft vermutlich. "
                                        + "Die Karte bestätigt das Update, sobald models.json das neue Modell zeigt.",
                                 erstNachNeustart: true)
        }
        if code != 0 {
            _ = await Self.lauf(["freigeben", "--schluessel", schluessel, "--grund", "OpenLauncher-Code \(code)"], zeit: 120)
            return PruefErgebnis(zustand: .fehler,
                                 meldung: "Der OpenLauncher konnte die Sitzung nicht starten (Code \(code)) – Anspruch zurückgegeben.")
        }
        protokoll.berichte("Sitzung gestartet, Auftrag: " + auftrag)
        return PruefErgebnis(zustand: .fertig, installierteVersion: daten?["eingebaut"] as? String ?? "",
                             meldung: "OpenLauncher-Sitzung gestartet (\(modell), minimal, Schnellmodus, high): "
                                    + text.replacingOccurrences(of: "Beansprucht: ", with: "")
                                    + " wird überall eingebaut, Jarvis auf dem Handy zuerst. Die Karte bestätigt es, sobald models.json das neue Modell zeigt.",
                             protokoll: erg.ausgabe, erstNachNeustart: true)
    }

    func fingerabdruck(_ eintrag: ProgrammEintrag) async -> String {
        let (_, daten) = await Self.lauf(["fingerabdruck"], zeit: 60)
        return daten?["fingerabdruck"] as? String ?? ""
    }

    static func einordnen(_ daten: [String: Any]?, _ erg: BefehlErgebnis) -> PruefErgebnis {
        guard let d = daten, let z = d["zustand"] as? String else {
            let letzte = erg.ausgabe.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.last { !$0.isEmpty } ?? ""
            return PruefErgebnis(zustand: .fehler, meldung: "KI-Modelle ohne Ergebnis: " + letzte, protokoll: erg.ausgabe)
        }
        let zustand: UpdateZustand
        switch z {
        case "aktuell": zustand = .aktuell
        // Sitzung laeuft (hier oder anderswo) oder ein Modell wartet/ist blockiert: Neueres existiert, der Grund steht
        // auf der Karte; Aktualisieren meldet ihn dann nur und startet nichts.
        case "neu", "laeuft", "blockiert": zustand = .updateVerfuegbar
        case "gestartet": zustand = .fertig
        case "fehler": zustand = .fehler
        default: zustand = .unbekannt
        }
        return PruefErgebnis(zustand: zustand, installierteVersion: d["eingebaut"] as? String ?? "", verfuegbareVersion: "",
                             meldung: d["text"] as? String ?? "", protokoll: erg.ausgabe,
                             ohneEinbau: ohneEinbau(d["nichtUebernommen"]))
    }

    private static func ohneEinbau(_ liste: Any?) -> [OhneEinbau] {
        (liste as? [[String: Any]] ?? []).compactMap { e in
            guard let text = e["zeit"] as? String, let zeit = ISO8601DateFormatter().date(from: text) else { return nil }
            let status = e["status"] as? String ?? "fehler"
            let was = status == "fehler" ? "Fehler" : (status == "spaeter" ? "noch nicht nutzbar" : "übersprungen")
            return OhneEinbau(zeit: zeit, text: "\(e["name"] as? String ?? "?"): \(was) – \(e["grund"] as? String ?? "ohne Grund")",
                              istFehler: status == "fehler")
        }
    }
}
