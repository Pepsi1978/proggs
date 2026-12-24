import Foundation

/// Eigene Werkzeuge in ~/proggs. 1:1-Port von Providers/RepoSkriptAktualisierer.cs.
///
/// Das Aktualisieren baut die vorhandenen Skripte NIE nach, es ruft sie nur auf -- und niemals mit
/// einem Force-Schalter, weil jedes Skript seine eigene Rueckfrage stellen soll.
///
/// Zwei Unterschiede zur Windows-Fassung:
///
/// 1. **`bash` statt `pwsh`**, und die Skripte heissen anders: update-launcher.sh statt
///    update-launcher.ps1, rebuild-overlay.sh statt rebuild-overlay.ps1.
///
/// 2. **Eintraege mit leerem `statusPraefix`** (die Updater-Zentrale selbst) fragt die App SELBST, bevor das
///    Skript startet; das Ergebnis kommt aus Exit-Code und Schlusszeile. `update-launcher.sh` und seit dem
///    21.09.2026 auch `rebuild-overlay.sh` fragen dagegen selbst und melden ihre Statuszeile. Das Overlay-Skript
///    meldet sie nur bei "Nein" und ohne Antwort: ein gelungener Lauf endet mit Exit 0 und "Fertig — alle Ziele".
struct RepoSkriptAktualisierer: Aktualisierer {
    let art = "reposkript"

    // MARK: - Pruefen

    func pruefen(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        let installiert = installierteVersion(eintrag)

        // Merkmal 1: liegen auf der Gegenstelle Commits mit Quellcode fuer diesen Ordner, die hier fehlen?
        // Zuerst: der Abgleich darin spult das Repo vor, erst danach steht die wartende Version fest.
        let hinterstand = await Self.hinterstand(eintrag.repoOrdner, protokoll, basis: Self.gebauterCommit(eintrag))
        let quelle = quellVersion(eintrag)
        let hatRepoOrdner = !(eintrag.repoOrdner?.istLeer ?? true)

        // Merkmal 2: ist der Quellstand neuer als die gebaute Fassung? Numerisch verglichen -- ein
        // Praefixvergleich hielte "1.24.5" fuer aktuell, wenn aus "1.24.50" gebaut wurde.
        let quellstandNeuer = !quelle.istLeer && !installiert.istLeer
                              && Versionen.istNeuer(quelle, als: installiert)

        protokoll.berichte("gebaut: \(installiert) | Quelle: \(quelle)")

        if installiert.istLeer {
            return PruefErgebnis(zustand: .nichtInstalliert, verfuegbareVersion: quelle,
                                 meldung: "Noch nicht gebaut.")
        }

        if (hinterstand ?? 0) > 0 || quellstandNeuer {
            let grund = (hinterstand ?? 0) > 0
                ? "\(hinterstand!) neue Commit(s) mit Quellcode auf origin/main"
                : "Quellstand \(quelle) neuer als der gebaute Stand"
            return PruefErgebnis(zustand: .updateVerfuegbar, installierteVersion: installiert,
                                 verfuegbareVersion: quelle, meldung: grund + ".")
        }

        // Eine gescheiterte Git-Abfrage ist "unbekannt", nie "aktuell": die Karte behaelt dann ihre
        // Update-Schaltflaeche, statt einen offenen Build hinter einer gruenen Plakette zu verstecken.
        if hatRepoOrdner && hinterstand == nil {
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert, verfuegbareVersion: quelle,
                                 meldung: "Der Git-Stand ließ sich nicht abfragen – ob neue Commits vorliegen, ist unbekannt.")
        }

        return PruefErgebnis(zustand: .aktuell, installierteVersion: installiert,
                             verfuegbareVersion: quelle, meldung: "Gebauter Stand ist aktuell.")
    }

    /// Nur Dateien, die im Build landen, zaehlen. Die Ordner tragen auch Laufzeit- und Profildaten,
    /// die andere Rechner laufend committen; als "neue Commits" gezaehlt kuendigten sie ein Update
    /// an, das das Skript zu Recht nicht baute -- und die Karte bot dasselbe Update immer wieder an.
    static let bauQuellen = ["*.swift", "*.plist", "*.sh", "*.entitlements", "*.icns"]

    /// Commits auf origin/main, die Build-Quellen des Ordners beruehren; 0 ohne Ordner; nil, wenn
    /// git nicht antworten konnte -- nie eine stille 0, die als "aktuell" gelesen wuerde.
    /// basis: der Commit, aus dem gebaut wurde (gebauterCommit), sonst HEAD. Ein Bau von origin/main an einem
    /// blockierten Checkout vorbei laesst HEAD zurueck; ab HEAD gezaehlt boete die Karte dasselbe Update endlos an.
    static func hinterstand(_ ordner: String?, _ protokoll: Fortschritt, basis: String? = nil) async -> Int? {
        await hinterstandMitBasis(ordner, protokoll, basis: basis).anzahl
    }

    /// Die Zahl und ob ab einem gemerkten Baucommit vor HEAD gezaehlt wurde.
    static func hinterstandMitBasis(_ ordner: String?, _ protokoll: Fortschritt,
                                    basis: String? = nil) async -> (anzahl: Int?, gebautVoraus: Bool) {
        guard let ordner, !ordner.istLeer else { return (0, false) }
        // Ein gemeinsamer Abgleich fuer alle Karten: fetch plus Vorspulen, hoechstens alle zwei
        // Minuten -- parallele Karten stuenden sich sonst mit eigenen fetches im Weg.
        let abgleich = await RepoAbgleich.shared.abgleichen()
        if !abgleich.geholtOk {
            protokoll.berichte(abgleich.meldung + " – Remote-Stand unbekannt.")
            return (nil, false)
        }
        if !abgleich.gezogenOk { protokoll.berichte(abgleich.meldung) }
        let sauber = ordner.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let muster = bauQuellen.map { ":(glob)\(sauber)/**/\($0)" }
        // Der gemerkte Commit zaehlt nur, solange er zwischen HEAD und origin/main liegt. Sonst ist er veraltet
        // (spaeter von Hand gebautes HEAD, umgeschriebener Push), und HEAD ist wieder die Basis.
        var von = "HEAD"
        if let basis, !basis.istLeer,
           await istVorfahr("HEAD", basis), await istVorfahr(basis, "origin/main"), !(await istVorfahr(basis, "HEAD")) {
            von = basis
        }
        var zaehl = await Kommandozeile.ausfuehren("/usr/bin/git",
                                                   ["rev-list", "--count", "\(von)..origin/main", "--"] + muster,
                                                   zeitlimit: 120, arbeitsverzeichnis: Pfade.repoWurzel)
        // Ein unbekannter gemerkter Commit (Verlauf umgeschrieben) faellt auf HEAD zurueck, nie auf "unbekannt".
        if von != "HEAD" && !zaehl.abgelaufen && zaehl.exitCode != 0 {
            von = "HEAD"
            zaehl = await Kommandozeile.ausfuehren("/usr/bin/git", ["rev-list", "--count", "HEAD..origin/main", "--"] + muster,
                                                   zeitlimit: 120, arbeitsverzeichnis: Pfade.repoWurzel)
        }
        let anzahl = !zaehl.abgelaufen && zaehl.exitCode == 0 ? Int(zaehl.ausgabe.trimmed) : nil
        protokoll.berichte("git rev-list \(von == "HEAD" ? "HEAD" : String(von.prefix(9)))..origin/main -- \(ordner) (Quellcode) -> "
                           + (anzahl.map(String.init) ?? "FEHLER Code \(zaehl.exitCode): \(zaehl.ausgabe)"))
        return (anzahl, von != "HEAD" && anzahl != nil)
    }

    /// git merge-base --is-ancestor: true nur, wenn git ja sagt (Exit 0).
    static func istVorfahr(_ vorfahr: String, _ nachfahr: String) async -> Bool {
        let lauf = await Kommandozeile.ausfuehren("/usr/bin/git", ["merge-base", "--is-ancestor", vorfahr, nachfahr],
                                                  zeitlimit: 30, arbeitsverzeichnis: Pfade.repoWurzel)
        return !lauf.abgelaufen && lauf.exitCode == 0
    }

    /// Vom Selbstupdate-Helfer nach dem Einspielen abgelegt: der volle Commit, aus dem gebaut wurde.
    static var gebautAusDatei: String { (Pfade.benutzerOrdner as NSString).appendingPathComponent("quelle-commit.txt") }

    /// Der gemerkte Commit, oder nil (keine Datei, kein voller Hash, andere Werkzeuge).
    static func gebauterCommit(_ eintrag: ProgrammEintrag) -> String? {
        guard !(eintrag.quellArgument?.istLeer ?? true),
              let text = try? String(contentsOfFile: gebautAusDatei, encoding: .utf8) else { return nil }
        let sha = text.trimmed.lowercased()
        return sha.count == 40 && sha.allSatisfy({ $0.isHexDigit }) ? sha : nil
    }

    /// Der volle Hash von origin/main (gerade von hinterstand geholt), oder nil.
    private static func upstreamCommit() async -> String? {
        let lauf = await Kommandozeile.ausfuehren("/usr/bin/git", ["rev-parse", "--verify", "--quiet", "origin/main^{commit}"],
                                                  zeitlimit: 30, arbeitsverzeichnis: Pfade.repoWurzel)
        let sha = lauf.ausgabe.trimmed
        return !lauf.abgelaufen && lauf.exitCode == 0 && sha.count == 40 && sha.allSatisfy({ $0.isHexDigit }) ? sha : nil
    }

    // MARK: - Aktualisieren

    func aktualisieren(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        let skript = (Pfade.repoWurzel as NSString).appendingPathComponent(eintrag.skript ?? "")
        guard FileManager.default.fileExists(atPath: skript) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Skript fehlt: \(skript)")
        }

        let hatEigeneRueckfrage = !(eintrag.statusPraefix?.istLeer ?? true)

        // Skripte ohne eigenes Ja/Nein-Fenster: hier wird gefragt, sonst gar nicht.
        if !hatEigeneRueckfrage {
            let frage = "\(eintrag.name) wird jetzt neu gebaut und neu gestartet.\n\n"
                      + "Das Skript beendet das laufende Programm dafür selbstständig; nicht "
                      + "gespeicherte Eingaben gehen verloren. Der Vorgang dauert ein bis zwei Minuten.\n\n"
                      + "Jetzt aktualisieren?"
            let freigegeben = await MainActor.run { Dialoge.fragen(frage, "\(eintrag.name) neu bauen?") }
            if !freigegeben {
                return PruefErgebnis(zustand: .abgebrochen,
                                     meldung: "Du hast abgelehnt – es wurde nichts geändert.")
            }
            protokoll.berichte("Update per Klick freigegeben.")
        }

        // Die Pruefung meldet ein Update, sobald origin/main Commits fuer diesen Ordner traegt -- die
        // Skripte bauen aber nur, was auf der Platte liegt. Ohne vorheriges Ziehen antworteten sie
        // "bereits aktuell", die naechste Pruefung faende dieselben Commits wieder, und die Karte
        // boete dasselbe Update endlos an. Nur Fast-Forward, wie der Launcher selbst.
        var quellArgumente: [String] = []
        let stand = await Self.hinterstandMitBasis(eintrag.repoOrdner, protokoll, basis: Self.gebauterCommit(eintrag))
        // origin/main an HEAD vorbei zu bauen ist nur richtig, solange HEAD nichts Eigenes traegt: ungepushte
        // lokale Commits (abweichender Verlauf) fielen sonst still aus dem Bau.
        let option = eintrag.quellArgument?.trimmed ?? ""
        var ausGitMoeglich = false
        if !option.isEmpty { ausGitMoeglich = await Self.istVorfahr("HEAD", "origin/main") }
        if let ordner = eintrag.repoOrdner, !ordner.istLeer, let neu = stand.anzahl, neu > 0 {
            // hinterstand hat gerade geholt, ein pull taete nur noch dieses Vorspulen; anders als ein
            // pull haengt es nicht an der pull.rebase-Einstellung des Rechners.
            protokoll.berichte("git merge --ff-only (\(neu) neue Commit(s) für \(ordner))")
            let zug = await RepoAbgleich.vorspulen(Pfade.repoWurzel, nutzerStart: true, protokoll: protokoll)
            protokoll.berichte(zug.ausgabe)
            if zug.abgelaufen || zug.exitCode != 0 {
                // Fremde Arbeit im geteilten Checkout (kollidiertes stash pop, ueberlappende Aenderungen) blockierte das
                // Vorspulen tagelang und damit jedes Update (Windows 20.–24.12.2026). Ein Skript, das einen Commit direkt
                // aus Git bauen kann, baut dann origin/main; der Arbeitsbaum bleibt unberuehrt.
                var gefunden: String? = nil
                if !zug.abgelaufen && ausGitMoeglich { gefunden = await Self.upstreamCommit() }
                guard let ziel = gefunden else {
                    return PruefErgebnis(zustand: .fehler,
                                         meldung: "Das Repo ließ sich nicht vorspulen (\(RepoAbgleich.vorspulGrund(zug))). "
                                                + "Das Update-Skript wurde nicht gestartet.",
                                         protokoll: zug.ausgabe)
                }
                protokoll.berichte("Arbeitsbaum blockiert das Vorspulen (\(RepoAbgleich.vorspulGrund(zug))) – das Skript baut origin/main "
                                   + String(ziel.prefix(9)) + " direkt aus Git, der Arbeitsbaum bleibt unberührt.")
                quellArgumente = [option, ziel]
            }
        }
        // Gebaut wurde ein Commit vor dem blockierten HEAD: ein schlichter Lauf baute das aeltere HEAD.
        if quellArgumente.isEmpty && stand.gebautVoraus && ausGitMoeglich, let oben = await Self.upstreamCommit() {
            protokoll.berichte("Der gebaute Stand liegt vor HEAD (Checkout blockiert) – das Skript baut origin/main "
                               + String(oben.prefix(9)) + " direkt aus Git statt des älteren HEAD.")
            quellArgumente = [option, oben]
        }

        let exeVorher = await fingerabdruck(eintrag)
        var argumente = [skript]
        if let skriptArgumente = eintrag.skriptArgumente, !skriptArgumente.istLeer {
            argumente.append(contentsOf: Kommandozeile.zerlegen(skriptArgumente))
        }
        argumente += quellArgumente
        // Die Updater-Zentrale selbst: der Helfer des Skripts wartet auf das Ende GENAU dieses
        // Prozesses (die App beendet sich, sobald ihr Bericht geschrieben ist) und legt erst dann
        // die neue Fassung nach /Applications -- statt die App nach festen Sekunden von aussen zu schliessen.
        let selbst = eintrag.id.caseInsensitiveCompare(Sammelplan.selbstId) == .orderedSame
        if selbst { argumente += ["--app-pid", String(ProcessInfo.processInfo.processIdentifier)] }

        protokoll.berichte("bash " + argumente.joined(separator: " "))
        if hatEigeneRueckfrage {
            protokoll.berichte("Das Skript zeigt jetzt ein Ja/Nein-Fenster. Ohne Klick auf 'Ja' passiert nichts.")
        }

        // Die Skripte mit Dialog warten bis zu 240 s auf den Klick; das Zeitlimit muss klar
        // darueber liegen. Die ohne Dialog warten bis zu 300 s auf eine laufende Aufnahme.
        let zeitlimit = TimeInterval(max(eintrag.dialogWartezeitSekunden, 300) + eintrag.zeitlimitMinuten * 60)
        let lauf = await Kommandozeile.ausfuehren("/bin/bash", argumente,
                                                  zeitlimit: zeitlimit,
                                                  arbeitsverzeichnis: Pfade.repoWurzel)
        protokoll.berichte(lauf.ausgabe)

        // Wie der Prozess endete, wiegt schwerer als das, was er ausgab: ein "started" vor einem
        // Zeitlimit ist nie ein fertiges Update.
        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .fehler, meldung: "Zeitlimit überschritten.", protokoll: lauf.ausgabe)
        }
        let exeNachher = await fingerabdruck(eintrag)
        let buildUnveraendert = !exeVorher.istLeer && exeVorher == exeNachher

        // Weg A: das Skript meldet seinen Status selbst (update-launcher.sh).
        if hatEigeneRueckfrage {
            let status = statusLesen(lauf.ausgabe, eintrag.statusPraefix)
            switch status {
            case "cancelled":
                return PruefErgebnis(zustand: .abgebrochen,
                                     meldung: "Du hast im Ja/Nein-Fenster auf 'Nein' geklickt – es wurde nichts geändert.",
                                     protokoll: lauf.ausgabe)
            case "no-answer":
                return PruefErgebnis(zustand: .abgebrochen,
                                     meldung: "Kein Klick im Zeitfenster – es wurde nichts geändert.",
                                     protokoll: lauf.ausgabe)
            case "failed", "refused":
                return PruefErgebnis(zustand: .fehler,
                                     meldung: status == "refused" ? "Das Skript hat das Update verweigert – siehe Protokoll."
                                                                  : "Das Skript meldet einen Fehler beim Bauen oder Starten – siehe Protokoll.",
                                     protokoll: lauf.ausgabe)
            case "already-current":
                return PruefErgebnis(zustand: .aktuell, meldung: "War bereits aktuell.",
                                     protokoll: lauf.ausgabe)
            case "built":
                return PruefErgebnis(zustand: .fertig, meldung: "Neu gebaut, aber nicht gestartet.",
                                     protokoll: lauf.ausgabe)
            case "started":
                // "started" allein beweist kein Update: das Skript sagt es auch, wenn der Build schon
                // aktuell war und es nur die vorhandene Fassung gestartet hat.
                return buildUnveraendert
                    ? PruefErgebnis(zustand: .aktuell, meldung: "Der Build war bereits aktuell – das Skript hat ihn nur gestartet.",
                                    protokoll: lauf.ausgabe)
                    : PruefErgebnis(zustand: .fertig, meldung: "Neue Version gebaut und gestartet.",
                                    protokoll: lauf.ausgabe)
            case "dialog-fehler":
                return PruefErgebnis(zustand: .abgebrochen,
                                     meldung: "Das Ja/Nein-Fenster ließ sich nicht anzeigen – es wurde nichts geändert.",
                                     protokoll: lauf.ausgabe)
            case "":
                break   // keine Statuszeile: Exit-Code und Schlusszeile entscheiden
            default:
                // Ein Status, den diese Fassung nicht kennt, ist nie ein Erfolg.
                return PruefErgebnis(zustand: .fehler, meldung: "Das Skript meldet einen unbekannten Status („\(status)“) – siehe Protokoll.",
                                     protokoll: lauf.ausgabe)
            }
        }

        // Weg B: kein Statusband -- Exit-Code und Schlusszeile entscheiden (rebuild-overlay.sh).
        // Die Updater-Zentrale selbst ist danach ein abgelegtes Update: die neue Fassung kommt erst
        // nach dem Ende dieses Prozesses nach /Applications und bestaetigt es bei ihrem Start.
        if lauf.exitCode == 0 && selbst {
            return PruefErgebnis(zustand: .fertig,
                                 meldung: "Neu gebaut – die Updater-Zentrale startet in der neuen Fassung neu und bestätigt das Update dann selbst.",
                                 protokoll: lauf.ausgabe, erstNachNeustart: true)
        }
        if lauf.exitCode == 0 {
            let meldung = lauf.ausgabe.contains("Fertig — alle Ziele")
                       || lauf.ausgabe.contains("Fertig - alle Ziele")
                ? "Neue Version gebaut, gestartet und verifiziert."
                : "Skript erfolgreich durchgelaufen."
            return PruefErgebnis(zustand: .fertig, meldung: meldung, protokoll: lauf.ausgabe)
        }

        if lauf.ausgabe.contains("Fertig mit Problemen bei") {
            return PruefErgebnis(zustand: .fehler,
                                 meldung: "Das Skript konnte den Neustart nicht verifizieren – Einzelheiten im Protokoll.",
                                 protokoll: lauf.ausgabe)
        }

        return PruefErgebnis(zustand: .fehler, meldung: "Das Skript endete mit Code \(lauf.exitCode).",
                             protokoll: lauf.ausgabe)
    }

    // MARK: - Fingerabdruck

    /// Die Versionsnummer allein bewegt sich nur, wenn jemand sie hochzaehlt -- sie wuerde nach
    /// einem Neubau faelschlich einen Fehlschlag melden. Was sich hier wirklich aendert, ist die
    /// Schreibzeit der gebauten Programmdatei.
    func fingerabdruck(_ eintrag: ProgrammEintrag) async -> String {
        let exe = Pfade.aufloesen(eintrag.exePfadWirksam)
        guard !exe.isEmpty, FileManager.default.fileExists(atPath: exe) else { return "" }

        let zeit = Pfade.schreibZeit(exe)
        guard !zeit.isEmpty else { return "" }
        let version = installierteVersion(eintrag)
        return (version.istLeer ? "" : version + " vom ") + zeit
    }

    // MARK: - Intern

    /// Die LETZTE Zeile, die mit dem Praefix beginnt. Nur Zeilenanfaenge zaehlen: ein Skript, das
    /// seinen eigenen Quelltext ausgibt, enthielte "…_STATUS=no-answer" sonst mitten in einer Zeile.
    private func statusLesen(_ ausgabe: String, _ praefix: String?) -> String {
        guard let praefix, !praefix.istLeer else { return "" }
        var status = ""
        for zeile in ausgabe.split(separator: "\n", omittingEmptySubsequences: false) {
            let text = String(zeile).trimmed
            guard text.lowercased().hasPrefix(praefix.lowercased()) else { continue }
            let rest = String(text.dropFirst(praefix.count)).trimmed
            status = rest.split(separator: " ").first.map(String.init) ?? ""
        }
        return status
    }

    /// Die gebaute Fassung. Unter Windows war das FileVersionInfo der exe; auf dem Mac liegt die
    /// Version in der Info.plist des gebauten App-Buendels.
    private func installierteVersion(_ eintrag: ProgrammEintrag) -> String {
        // Bevorzugt das App-Buendel; sonst das Buendel um die Programmdatei herum ableiten
        // (<App>.app/Contents/MacOS/<Name> -> <App>.app).
        if let appPfad = eintrag.appPfad, !appPfad.istLeer {
            let pfad = Pfade.aufloesen(appPfad)
            if FileManager.default.fileExists(atPath: pfad) { return Pfade.appVersion(pfad) }
        }

        let exe = Pfade.aufloesen(eintrag.exePfadWirksam)
        guard !exe.isEmpty, FileManager.default.fileExists(atPath: exe) else { return "" }

        let macOsOrdner = (exe as NSString).deletingLastPathComponent          // …/Contents/MacOS
        let contents = (macOsOrdner as NSString).deletingLastPathComponent     // …/Contents
        let buendel = (contents as NSString).deletingLastPathComponent         // …/<App>.app
        guard buendel.hasSuffix(".app") else { return "" }
        return Pfade.appVersion(buendel)
    }

    /// Der Soll-Stand aus der Quelle. Unter Windows das `<Version>`-Element der csproj, auf dem
    /// Mac das CFBundleShortVersionString der Info.plist im Quellordner.
    ///
    /// Gelesen aus dem committeten Stand (HEAD), nicht aus der Arbeitskopie: update-zentrale.sh baut
    /// HEAD, und ein nicht committeter Bump einer parallelen Sitzung boete sonst ein Update an, das
    /// nie ankommt. Antwortet git nicht, gilt die Arbeitskopie.
    /// Almanach: bugs/bug-cases/2026-12-08-updatezentrale-selbstupdate-baut-fremde-arbeitskopie.md
    private func quellVersion(_ eintrag: ProgrammEintrag) -> String {
        guard let projektDatei = eintrag.projektDatei, !projektDatei.istLeer else { return "" }
        if let daten = Self.committeterInhalt(Pfade.repoWurzel, projektDatei),
           let plist = try? PropertyListSerialization.propertyList(from: daten, options: [], format: nil),
           let woerterbuch = plist as? [String: Any],
           let version = woerterbuch["CFBundleShortVersionString"] as? String {
            return version
        }
        let datei = (Pfade.repoWurzel as NSString).appendingPathComponent(projektDatei)
        guard FileManager.default.fileExists(atPath: datei) else { return "" }
        return Pfade.plistWert(datei, schluessel: "CFBundleShortVersionString")
    }

    /// Der Inhalt einer Datei in HEAD (`git show`), nil wenn git scheitert.
    private static func committeterInhalt(_ repoWurzel: String, _ relativ: String) -> Data? {
        let prozess = Process()
        prozess.executableURL = URL(fileURLWithPath: "/usr/bin/git")
        prozess.arguments = ["-C", repoWurzel, "show", "HEAD:" + relativ]
        prozess.environment = Kommandozeile.umgebung   // DEVELOPER_DIR: sonst Xcode-Lizenzabfrage
        let ausgabe = Pipe()
        prozess.standardOutput = ausgabe
        prozess.standardError = FileHandle.nullDevice
        do { try prozess.run() } catch { return nil }
        let daten = ausgabe.fileHandleForReading.readDataToEndOfFile()
        prozess.waitUntilExit()
        return prozess.terminationStatus == 0 ? daten : nil
    }
}
