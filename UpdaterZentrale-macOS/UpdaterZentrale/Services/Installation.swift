import Foundation

/// Neuinstallation eines Programms, das die Pruefung nicht gefunden hat -- nur auf einen
/// ausdruecklichen Klick auf seine Karte, nie im Sammellauf und nie aus der Ferne (Jarvis).
/// Port von Services/Installation.cs (Windows 1.3.106-1.3.111), Wege nach Mac-Art:
///
/// * Homebrew-Cask oder -Formel: `brew install --cask <cask>` bzw. `brew install <formel>` (statt winget)
/// * npm-Werkzeuge, deren Katalog-Update ohnehin `npm install -g …` ist: genau dieser Befehl
/// * native CLIs mit Auto-Updater-Manifest (Antigravity): Datei aus dem Manifest laden, Pruefsumme pruefen
/// * CLIs mit `installExePfad` (Kimi Code): der eigene Installationsbefehl des Herstellers (Windows 1.3.144)
/// * Repo-Skripte, OpenCode-Fix-Build und die eigenen Spezial-Karten: ihr normales Update baut bzw. installiert
/// * alles andere (native Installer wie Claude Code, Codex): eine Claude-Code-Sitzung
///
/// Das Ergebnis bestaetigt danach eine echte Pruefung, nicht der Exit-Code des Installers.
enum Installation {
    enum Weg { case brew, npm, manifest, befehl, updateWeg, cliSitzung }

    static func weg(_ eintrag: ProgrammEintrag) -> Weg {
        switch eintrag.art.lowercased() {
        case "brew":
            return brewArgumente(eintrag) == nil ? .cliSitzung : .brew
        case "cli":
            if let datei = eintrag.installExePfad, !datei.istLeer { return .befehl }
            if npmInstallBefehl(eintrag) != nil { return .npm }
            if eintrag.ersatzDownload, !(eintrag.versionsUrl ?? "").istLeer, !eintrag.exePfad.istLeer { return .manifest }
            return .cliSitzung
        // opencodesitzung: "installiert" heisst der eigene Mac-Fix-Build, und den baut genau ihre Update-Sitzung.
        case "reposkript", "jarvisverteilung", "kimodelle", "flaschenhals", "uzoptimierer", "uzportierer", "opencodesitzung":
            return .updateWeg
        default:
            return .cliSitzung
        }
    }

    static func brewArgumente(_ eintrag: ProgrammEintrag) -> [String]? {
        if let formel = eintrag.formel, !formel.istLeer { return ["install", formel] }
        if let cask = eintrag.cask, !cask.istLeer { return ["install", "--cask", cask] }
        return nil
    }

    /// Das Katalog-Update eines npm-Werkzeugs ist schon die Installation (`npm install -g paket@latest`).
    static func npmInstallBefehl(_ eintrag: ProgrammEintrag) -> (datei: String, argumente: String)? {
        guard let paket = eintrag.npmPaket, !paket.istLeer,
              let datei = eintrag.updateExePfad, (datei as NSString).lastPathComponent == "npm",
              let argumente = eintrag.updateArgumente,
              argumente.trimmingCharacters(in: .whitespaces).hasPrefix("install -g") else { return nil }
        let pfad = Pfade.aufloesen(datei)
        let npm = FileManager.default.isExecutableFile(atPath: pfad) ? pfad : Pfade.npm
        return (npm, argumente)
    }

    /// Der Befehl fuer Rueckfrage und Protokoll.
    static func beschreibung(_ eintrag: ProgrammEintrag) -> String {
        switch weg(eintrag) {
        case .brew: return "brew " + (brewArgumente(eintrag) ?? []).joined(separator: " ")
        case .npm: return "npm " + (npmInstallBefehl(eintrag)?.argumente ?? "")
        case .manifest:
            return "Programmdatei laut Hersteller-Manifest laden, Prüfsumme prüfen und nach "
                + Pfade.aufloesen(eintrag.exePfad) + " legen."
        case .befehl:
            return "Installer des Herstellers: " + ((Pfade.aufloesen(eintrag.installExePfad ?? "") as NSString).lastPathComponent)
                + " " + (eintrag.installArgumente ?? "")
        default: return ""
        }
    }

    /// Fuehrt den Installer aus. `.fertig` = der Installer meldete Erfolg; die Karte bestaetigt das
    /// danach mit einer echten Pruefung.
    static func ausfuehren(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        let zeitlimit = TimeInterval(max(5, eintrag.zeitlimitMinuten) * 60)
        switch weg(eintrag) {
        case .brew:
            guard FileManager.default.isExecutableFile(atPath: Pfade.brew) else {
                return PruefErgebnis(zustand: .fehler, meldung: "Homebrew wurde nicht gefunden (\(Pfade.brew)).")
            }
            let argumente = brewArgumente(eintrag) ?? []
            protokoll.berichte("brew " + argumente.joined(separator: " "))
            let lauf = await BrewAktualisierer.mitNetzWiederholung(protokoll) {
                await Kommandozeile.ausfuehren(Pfade.brew, argumente, zeitlimit: zeitlimit,
                                               lebenszeichen: BrewAktualisierer.downloadGroesse)
            }
            protokoll.berichte(lauf.ausgabe)
            return urteil(lauf) { BrewAktualisierer.fehlergrundText(lauf.ausgabe, exitCode: Int(lauf.exitCode)) }
        case .npm:
            guard let befehl = npmInstallBefehl(eintrag), FileManager.default.isExecutableFile(atPath: befehl.datei) else {
                return PruefErgebnis(zustand: .fehler, meldung: "npm wurde nicht gefunden – zuerst Node.js installieren.")
            }
            protokoll.berichte("npm " + befehl.argumente)
            // Arbeitsverzeichnis = npm-Ordner: der Shim sucht seine Module relativ dazu (sonst MODULE_NOT_FOUND).
            let lauf = await Kommandozeile.ausfuehren(befehl.datei, Kommandozeile.zerlegen(befehl.argumente),
                                                      zeitlimit: zeitlimit,
                                                      arbeitsverzeichnis: (befehl.datei as NSString).deletingLastPathComponent,
                                                      lebenszeichen: NpmGlobal.downloadGroesse)
            protokoll.berichte(lauf.ausgabe)
            return urteil(lauf) { "Installation fehlgeschlagen (Code \(lauf.exitCode))" + letzteZeile(lauf.ausgabe) }
        case .manifest:
            return await CliAktualisierer.manifestInstallieren(eintrag, protokoll)
        case .befehl:
            let datei = Pfade.aufloesen(eintrag.installExePfad ?? "")
            guard FileManager.default.isExecutableFile(atPath: datei) else {
                return PruefErgebnis(zustand: .fehler, meldung: "Installer-Programm nicht gefunden: " + datei)
            }
            let argumente = eintrag.installArgumente ?? ""
            protokoll.berichte((datei as NSString).lastPathComponent + " " + argumente)
            let lauf = await Kommandozeile.ausfuehren(datei, Kommandozeile.zerlegen(argumente), zeitlimit: zeitlimit)
            protokoll.berichte(lauf.ausgabe)
            return urteil(lauf) { "Installation fehlgeschlagen (Code \(lauf.exitCode))" + letzteZeile(lauf.ausgabe) }
        case .updateWeg, .cliSitzung:
            return PruefErgebnis(zustand: .fehler, meldung: "Für \(eintrag.name) gibt es hier keinen eigenen Installationsweg.")
        }
    }

    private static func urteil(_ lauf: BefehlErgebnis, _ grund: () -> String) -> PruefErgebnis {
        if AbbruchMarke.aktuell?.istAbgebrochen == true {
            return PruefErgebnis(zustand: .fehler, meldung: "Installation abgebrochen.", protokoll: lauf.ausgabe)
        }
        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .fehler, meldung: "Die Installation hat das Zeitlimit überschritten.", protokoll: lauf.ausgabe)
        }
        if lauf.exitCode == 0 { return PruefErgebnis(zustand: .fertig, meldung: "Installiert.", protokoll: lauf.ausgabe) }
        return PruefErgebnis(zustand: .fehler, meldung: grund(), protokoll: lauf.ausgabe)
    }

    private static func letzteZeile(_ text: String) -> String {
        let letzte = text.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.last { !$0.isEmpty } ?? ""
        return letzte.isEmpty ? "." : ": " + letzte
    }
}
