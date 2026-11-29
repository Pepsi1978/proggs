import Foundation

/// Grafische Programme, die auf dem Mac ueber ein Homebrew-Cask kommen.
/// Gegenstueck zu Providers/WingetAktualisierer.cs UND Providers/StoreAktualisierer.cs -- auf dem
/// Mac gibt es fuer beide nur diesen einen Weg (siehe PORTING.md).
///
/// Drei Dinge laufen hier bewusst anders als unter Windows:
///
/// 1. **Die installierte Version kommt NIE von brew, sondern aus der Info.plist des Programms.**
///    Keine der verwalteten Apps wurde ueber brew installiert (`installed` ist bei allen null) --
///    sie bringen ihren eigenen Updater mit. Wuerde hier `brew list` befragt, stuende bei jeder
///    Karte "nicht installiert", obwohl die App da ist.
///
/// 2. **Ein Cask kann der App HINTERHERLAUFEN.** winget kennt nur "Upgrade steht an"; ein Cask ist
///    dagegen eine unabhaengige Rezeptdatei, die aelter sein kann als das, was der eingebaute
///    Updater der App schon installiert hat. Deshalb wird numerisch verglichen (Versionen.istNeuer)
///    statt auf Ungleichheit geprueft -- sonst waere ein Downgrade als "Update" angeboten worden.
///
/// 3. **Die Cask-Version traegt ein Komma-Anhaengsel** ("2.2553.1,c38127e2…"), das die Info.plist
///    nicht kennt. Ohne das Abschneiden waere jede Karte dauerhaft falsch als veraltet markiert.
struct BrewAktualisierer: Aktualisierer {
    let art = "brew"

    // MARK: - Pruefen

    func pruefen(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        if let formel = eintrag.formel, !formel.istLeer {
            return await formelPruefen(formel, protokoll)
        }

        let appPfad = Pfade.aufloesen(eintrag.appPfad)
        let installiert = await installierteVersion(eintrag)

        if installiert.istLeer {
            return PruefErgebnis(zustand: .nichtInstalliert,
                                 meldung: appPfad.isEmpty
                                    ? "Kein Programmpfad hinterlegt."
                                    : "Nicht installiert: \(appPfad)")
        }
        protokoll.berichte("Installiert: \(installiert)  (\(appPfad))")

        guard let cask = eintrag.cask, !cask.istLeer else {
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert,
                                 meldung: "Kein Homebrew-Cask hinterlegt – das Update lässt sich trotzdem nicht prüfen.")
        }
        guard FileManager.default.isExecutableFile(atPath: Pfade.brew) else {
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert,
                                 meldung: "Homebrew wurde nicht gefunden (\(Pfade.brew)).")
        }

        protokoll.berichte("brew info --cask \(cask) --json=v2")
        let lauf = await Kommandozeile.ausfuehren(
            Pfade.brew, ["info", "--cask", cask, "--json=v2"], zeitlimit: 180)

        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert,
                                 meldung: "Zeitlimit beim Abfragen von Homebrew überschritten.",
                                 protokoll: lauf.ausgabe)
        }

        guard let info = caskInfo(lauf.ausgabe) else {
            // Der Cask-Name stimmt nicht oder die Ausgabe hat eine andere Form. "Aktuell" zu melden
            // waere hier eine Luege -- genau wie in der Windows-Fassung.
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert,
                                 meldung: "Homebrew kennt das Cask „\(cask)“ nicht oder lieferte keine lesbare Antwort.",
                                 protokoll: lauf.ausgabe)
        }

        let verfuegbar = Versionen.caskBereinigen(info.version)
        protokoll.berichte("Cask \(cask): \(info.version)"
                           + (info.version == verfuegbar ? "" : "  → verglichen wird \(verfuegbar)")
                           + (info.installiert == nil ? "  (nicht über Homebrew installiert)" : "  (über Homebrew installiert)"))

        if verfuegbar.istLeer {
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert,
                                 meldung: "Homebrew nennt für „\(cask)“ keine Version.",
                                 protokoll: lauf.ausgabe)
        }

        // Android Studio traegt in seiner Info.plist nur "2026.2", das Cask heisst "2026.2.1.8":
        // eine verkuerzte installierte Version ist die angebotene, kein ewig offenes Update
        // (Windows-Gegenstueck: `verfuegbar.StartsWith(installiert + ".")`, 1.3.22).
        if Versionen.istVerkuerzteForm(installiert, von: verfuegbar) {
            return PruefErgebnis(zustand: .aktuell, installierteVersion: installiert,
                                 meldung: "Auf dem neuesten Stand (\(verfuegbar)).", protokoll: lauf.ausgabe)
        }

        // Der Downgrade-Schutz: nur eine echt neuere Version ist ein Update.
        if Versionen.istNeuer(verfuegbar, als: installiert) {
            return PruefErgebnis(zustand: .updateVerfuegbar,
                                 installierteVersion: installiert,
                                 verfuegbareVersion: verfuegbar,
                                 meldung: "Neue Version \(verfuegbar) verfügbar.",
                                 protokoll: lauf.ausgabe)
        }

        // Cask ist aelter als das Installierte: die App hat sich selbst schon weiter aktualisiert.
        // Das ist kein Fehler, sondern der Normalfall bei Apps mit eigenem Updater.
        if Versionen.istNeuer(installiert, als: verfuegbar) {
            return PruefErgebnis(zustand: .aktuell,
                                 installierteVersion: installiert,
                                 meldung: "Auf dem neuesten Stand – neuer als das Homebrew-Rezept (\(verfuegbar)).",
                                 protokoll: lauf.ausgabe)
        }

        return PruefErgebnis(zustand: .aktuell, installierteVersion: installiert,
                             meldung: "Auf dem neuesten Stand.", protokoll: lauf.ausgabe)
    }

    // MARK: - Aktualisieren

    /// Groesse des Homebrew-Download-Ordners: waechst, solange ein Download laeuft, auch wenn brew
    /// ohne Terminal keinen Fortschritt ausgibt. Lebenszeichen fuer die Ruhezeit der Kommandozeile.
    static let downloadGroesse: @Sendable () -> Int64 = {
        let cache = Kommandozeile.umgebung["HOMEBREW_CACHE"]
            ?? (NSHomeDirectory() as NSString).appendingPathComponent("Library/Caches/Homebrew")
        let ordner = (cache as NSString).appendingPathComponent("downloads")
        // Nur laufende Downloads: fertige Dateien aendern sich nicht und kosten je 5 s ein stat.
        let dateien = ((try? FileManager.default.contentsOfDirectory(atPath: ordner)) ?? [])
            .filter { $0.hasSuffix(".incomplete") }
        return dateien.reduce(Int64(0)) { summe, name in
            let werte = try? FileManager.default.attributesOfItem(atPath: (ordner as NSString).appendingPathComponent(name))
            return summe + ((werte?[.size] as? NSNumber)?.int64Value ?? 0)
        }
    }

    /// Casks vorab laden (`brew fetch` laesst die installierte App unangetastet), damit das Beenden
    /// erst nach dem Download kommt und `brew upgrade` danach aus dem Cache installiert.
    func vorbereiten(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> String? {
        guard eintrag.formel?.istLeer ?? true, let cask = eintrag.cask, !cask.istLeer,
              FileManager.default.isExecutableFile(atPath: Pfade.brew) else { return nil }
        protokoll.berichte("brew update --quiet")
        let auffrischen = await Kommandozeile.ausfuehren(Pfade.brew, ["update", "--quiet"], zeitlimit: 300)
        if !auffrischen.ausgabe.istLeer { protokoll.berichte(auffrischen.ausgabe) }
        protokoll.berichte("brew fetch --cask \(cask)  (Download vorab, das Programm bleibt offen)")
        let laden = await Self.mitNetzWiederholung(protokoll) {
            await Kommandozeile.ausfuehren(Pfade.brew, ["fetch", "--cask", cask],
                                           zeitlimit: TimeInterval(eintrag.zeitlimitMinuten * 60),
                                           lebenszeichen: Self.downloadGroesse)
        }
        if !laden.ausgabe.istLeer { protokoll.berichte(laden.ausgabe) }
        if laden.abgelaufen {
            return "Download hängt (\(eintrag.zeitlimitMinuten) min ohne Fortschritt) – \(eintrag.name) bleibt offen, nichts geändert."
        }
        if laden.exitCode != 0 {
            let grund = fehlergrund(laden.ausgabe, exitCode: laden.exitCode)
            // Die Meldung muss mit dem Netz-Anfang beginnen, sonst geht der Fall an Claude (automatischRelevant).
            if grund.hasPrefix(Self.netzGestoertMeldung) { return grund }
            return "Download fehlgeschlagen – \(eintrag.name) bleibt offen, nichts geändert. " + grund
        }
        return nil
    }

    func aktualisieren(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        let ergebnis = await aktualisierenOhneNacharbeit(eintrag, protokoll)
        // Auch nach einem Fehler: `brew upgrade X` kann openjdk als Abhaengigkeit schon erneuert haben.
        await jdkSchutz(protokoll)
        return ergebnis
    }

    /// Ein JDK-Update loescht den alten Cellar-Ordner; ein Kotlin-Daemon, der darauf laeuft, bricht danach
    /// jeden Build ab („no class roots are found in the JDK path“). Das Skript beendet nur solche Daemons
    /// (laufende Java-Datei geloescht) und haelt Gradle-Init-Skript und launchd-Waechter aktuell.
    private func jdkSchutz(_ protokoll: Fortschritt) async {
        let skript = Pfade.repoWurzel + "/Werkzeuge/jvm-daemon-schutz/aufraeumen.sh"
        guard Pfade.existiert(skript) else {
            protokoll.berichte("JDK-Schutz: \(skript) fehlt, veraltete Gradle-/Kotlin-Daemons bitte von Hand beenden.")
            return
        }
        let lauf = await Kommandozeile.ausfuehren("/bin/bash", [skript], zeitlimit: 60)
        protokoll.berichte(lauf.ausgabe.istLeer ? "JDK-Schutz: keine Ausgabe (Exit \(lauf.exitCode))." : lauf.ausgabe)
    }

    private func aktualisierenOhneNacharbeit(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        if let formel = eintrag.formel, !formel.istLeer {
            return await formelAktualisieren(eintrag, formel, protokoll)
        }
        guard let cask = eintrag.cask, !cask.istLeer else {
            return PruefErgebnis(zustand: .fehler, meldung: "Kein Homebrew-Cask hinterlegt.")
        }
        guard FileManager.default.isExecutableFile(atPath: Pfade.brew) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Homebrew wurde nicht gefunden (\(Pfade.brew)).")
        }

        // Vor dem Installieren den Katalog frisch holen: ohne das kennt brew ein gerade
        // veroeffentlichtes Update noch gar nicht (Gegenstueck zum `git fetch` der Repo-Skripte).
        protokoll.berichte("brew update --quiet")
        let auffrischen = await Kommandozeile.ausfuehren(Pfade.brew, ["update", "--quiet"], zeitlimit: 300)
        if !auffrischen.ausgabe.istLeer { protokoll.berichte(auffrischen.ausgabe) }

        // Ueber brew installierte Apps werden aktualisiert; alle anderen ersetzt `--force`. `--adopt`
        // waere der saubere Weg, scheitert aber, sobald die installierte Version von der des Casks
        // abweicht -- und genau das ist hier immer der Fall.
        let infoJson = await infoLauf(["info", "--cask", cask, "--json=v2"]).ausgabe

        // Casks mit `installer manual:` (Windscribe) legen nur einen Installer in den Caskroom, die App
        // bleibt alt. `brew upgrade` waere hier schaedlich: es fuehrt die `delete`-Anweisungen des alten
        // Casks aus und loescht App und Helfer, ohne die neue App zu installieren. Deshalb nur laden.
        if let manuell = manuellerInstallerName(infoJson) {
            let verfuegbar = Versionen.caskBereinigen(caskInfo(infoJson)?.version ?? "")
            return await manuellAktualisieren(eintrag, cask, manuell, verfuegbar: verfuegbar, protokoll)
        }

        let ueberBrew = caskInfo(infoJson)?.installiert != nil
        let argumente = ueberBrew
            ? ["upgrade", "--cask", cask]
            : ["install", "--cask", "--force", cask]

        protokoll.berichte("brew " + argumente.joined(separator: " "))
        var lauf = await Self.mitNetzWiederholung(protokoll) {
            await Kommandozeile.ausfuehren(
                Pfade.brew, argumente, zeitlimit: TimeInterval(eintrag.zeitlimitMinuten * 60),
                lebenszeichen: Self.downloadGroesse)
        }
        protokoll.berichte(lauf.ausgabe)

        // Casks mit `auto_updates true` (Android Studio, JetBrains): Homebrew 7 vergleicht vor dem
        // upgrade die Bundle-Version der App. Nennt die Info.plist mehrere Patch-Staende gleich
        // („2026.2“), meldet brew „no newer app version was detected“ mit Exit 0 und tut nichts,
        // obwohl das Cask eine neuere Version anbietet. `install --force` hilft nicht: es leitet ein
        // installiertes Cask durch dieselbe Pruefung. Nur `reinstall` installiert ohne Bundle-Vergleich
        // die aktuelle Cask-Definition (Einstellungen bleiben, `zap` laeuft nicht).
        // Die Warnung bedeutet fuer brew „die App hat sich selbst aktualisiert“. Stimmt das (App-Buendel
        // nach der brew-Installation geaendert), waere `reinstall` ein Downgrade: dann nichts tun.
        var ausgabe = lauf.ausgabe
        if ueberBrew, !lauf.abgelaufen, Self.ueberspringtSelbstUpdater(lauf.ausgabe) {
            let appPfad = Pfade.aufloesen(eintrag.appPfad)
            if !appPfad.isEmpty, Self.appNachBrewGeaendert(cask: cask, appPfad: appPfad) {
                let stand = await fingerabdruck(eintrag)
                return PruefErgebnis(zustand: .fehler, installierteVersion: stand,
                                     meldung: "Die App hat sich nach der Homebrew-Installation selbst aktualisiert; "
                                        + "brew kann ihre Fassung nicht lesen. Kein reinstall, um kein Downgrade zu riskieren.",
                                     protokoll: ausgabe)
            }
            let ersatz = ["reinstall", "--cask", cask]
            protokoll.berichte("brew erkennt keine neuere App-Fassung – stattdessen: brew " + ersatz.joined(separator: " "))
            lauf = await Self.mitNetzWiederholung(protokoll) {
                await Kommandozeile.ausfuehren(
                    Pfade.brew, ersatz, zeitlimit: TimeInterval(eintrag.zeitlimitMinuten * 60),
                    lebenszeichen: Self.downloadGroesse)
            }
            protokoll.berichte(lauf.ausgabe)
            ausgabe += "\n--- Ersatzlauf: brew " + ersatz.joined(separator: " ") + " ---\n" + lauf.ausgabe
            if !lauf.abgelaufen, lauf.exitCode == 0, Self.ueberspringtSelbstUpdater(lauf.ausgabe) {
                return PruefErgebnis(zustand: .fehler, installierteVersion: await fingerabdruck(eintrag),
                                     meldung: "brew hat auch reinstall übersprungen („no newer app version was detected“).",
                                     protokoll: ausgabe)
            }
        }

        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .fehler, meldung: "Zeitlimit überschritten.", protokoll: ausgabe)
        }

        if istBereitsAktuell(lauf.ausgabe) {
            let stand = await fingerabdruck(eintrag)
            return PruefErgebnis(zustand: .aktuell, installierteVersion: stand,
                                 meldung: "War bereits aktuell.", protokoll: ausgabe)
        }

        if lauf.exitCode != 0 {
            return PruefErgebnis(zustand: .fehler, meldung: fehlergrund(lauf.ausgabe, exitCode: lauf.exitCode),
                                 protokoll: ausgabe)
        }

        let neu = await fingerabdruck(eintrag)
        return PruefErgebnis(zustand: .fertig, installierteVersion: neu,
                             meldung: "Update installiert.", protokoll: ausgabe)
    }

    // MARK: - Fingerabdruck

    /// Die Version aus der Info.plist -- direkt vom Programm gelesen, ohne Netz und ohne brew.
    /// Formeln und Casks ohne App-Buendel: die installierte Version laut brew (ebenfalls ohne Netz).
    func fingerabdruck(_ eintrag: ProgrammEintrag) async -> String {
        if let formel = eintrag.formel, !formel.istLeer {
            return formelInfo(await infoLauf(["info", "--json=v2", formel]).ausgabe)?.installiert ?? ""
        }
        return await installierteVersion(eintrag)
    }

    /// Die installierte Version eines Casks -- fuer Pruefung UND Fingerabdruck dieselbe Lesart.
    ///
    /// Grundlage ist die Info.plist des Programms. Hat brew das Cask selbst installiert und kennt
    /// es eine LAENGERE Fassung derselben Version (Android Studio: Info.plist "2026.2", brew
    /// "2026.2.1.8"), zaehlt die laengere: sie unterscheidet Patch-Staende, die die Info.plist
    /// verschluckt, und bewegt sich bei jedem brew-Update -- sonst saehe ein Patch-Update
    /// (2026.2.1.8 → 2026.2.1.9) wie "nichts passiert" aus. Weicht brew ab, weil die App sich
    /// selbst weiter aktualisiert hat, bleibt die Info.plist die Wahrheit.
    /// Casks ohne App-Buendel (dotnet-sdk): die installierte Version kennt nur brew selbst.
    private func installierteVersion(_ eintrag: ProgrammEintrag) async -> String {
        let appPfad = Pfade.aufloesen(eintrag.appPfad)
        guard let cask = eintrag.cask, !cask.istLeer else {
            return appPfad.isEmpty ? "" : Pfade.appVersion(appPfad)
        }
        if appPfad.isEmpty { return await caskInstalliert(cask) }
        let plist = Pfade.appVersion(appPfad)
        if plist.istLeer { return "" }
        let brewStand = await caskInstalliert(cask)
        return Versionen.istVerkuerzteForm(plist, von: brewStand) ? brewStand : plist
    }

    // MARK: - Formeln

    /// Kommandozeilen-Werkzeuge aus Homebrew (git, node, go …). Anders als bei den Casks ist brew
    /// hier die Wahrheit fuer beide Seiten: es hat sie installiert, und es kennt die neue Version.
    private func formelPruefen(_ formel: String, _ protokoll: Fortschritt) async -> PruefErgebnis {
        guard FileManager.default.isExecutableFile(atPath: Pfade.brew) else {
            return PruefErgebnis(zustand: .unbekannt, meldung: "Homebrew wurde nicht gefunden (\(Pfade.brew)).")
        }
        protokoll.berichte("brew info --json=v2 \(formel)")
        let lauf = await infoLauf(["info", "--json=v2", formel])
        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .unbekannt, meldung: "Zeitlimit beim Abfragen von Homebrew überschritten.",
                                 protokoll: lauf.ausgabe)
        }
        guard let info = formelInfo(lauf.ausgabe) else {
            return PruefErgebnis(zustand: .unbekannt,
                                 meldung: "Homebrew kennt die Formel „\(formel)“ nicht oder lieferte keine lesbare Antwort.",
                                 protokoll: lauf.ausgabe)
        }
        protokoll.berichte("Formel \(formel): installiert \(info.installiert.istLeer ? "–" : info.installiert), "
                           + "verfügbar \(info.verfuegbar)\(info.veraltet ? "  (veraltet)" : "")")

        if info.installiert.istLeer {
            return PruefErgebnis(zustand: .nichtInstalliert, verfuegbareVersion: info.verfuegbar,
                                 meldung: "Nicht über Homebrew installiert.", protokoll: lauf.ausgabe)
        }
        // brew selbst entscheidet "veraltet" (es kennt Revisionen wie 2.56.0_1); der Zahlenvergleich
        // faengt nur ab, wenn das Feld fehlt.
        if info.veraltet || Versionen.istNeuer(info.verfuegbar, als: info.installiert) {
            return PruefErgebnis(zustand: .updateVerfuegbar, installierteVersion: info.installiert,
                                 verfuegbareVersion: info.verfuegbar,
                                 meldung: "Neue Version \(info.verfuegbar) verfügbar.", protokoll: lauf.ausgabe)
        }
        return PruefErgebnis(zustand: .aktuell, installierteVersion: info.installiert,
                             meldung: "Auf dem neuesten Stand.", protokoll: lauf.ausgabe)
    }

    private func formelAktualisieren(_ eintrag: ProgrammEintrag, _ formel: String,
                                     _ protokoll: Fortschritt) async -> PruefErgebnis {
        guard FileManager.default.isExecutableFile(atPath: Pfade.brew) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Homebrew wurde nicht gefunden (\(Pfade.brew)).")
        }
        protokoll.berichte("brew update --quiet")
        let auffrischen = await Kommandozeile.ausfuehren(Pfade.brew, ["update", "--quiet"], zeitlimit: 300)
        if !auffrischen.ausgabe.istLeer { protokoll.berichte(auffrischen.ausgabe) }

        // Nur der Download wird wiederholt: `brew upgrade X` kann Abhaengigkeiten schon erneuert haben, bevor
        // es scheitert. `brew fetch --deps` aendert nichts, das upgrade danach installiert aus dem Cache.
        protokoll.berichte("brew fetch --deps \(formel)")
        let laden = await Self.mitNetzWiederholung(protokoll) {
            await Kommandozeile.ausfuehren(Pfade.brew, ["fetch", "--deps", formel],
                                           zeitlimit: TimeInterval(eintrag.zeitlimitMinuten * 60),
                                           lebenszeichen: Self.downloadGroesse)
        }
        if !laden.ausgabe.istLeer { protokoll.berichte(laden.ausgabe) }
        if Self.istNetzfehler(laden) {
            return PruefErgebnis(zustand: .fehler, meldung: fehlergrund(laden.ausgabe, exitCode: laden.exitCode),
                                 protokoll: laden.ausgabe)
        }

        protokoll.berichte("brew upgrade \(formel)")
        let lauf = await Kommandozeile.ausfuehren(Pfade.brew, ["upgrade", formel],
                                                  zeitlimit: TimeInterval(eintrag.zeitlimitMinuten * 60),
                                                  lebenszeichen: Self.downloadGroesse)
        protokoll.berichte(lauf.ausgabe)

        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .fehler, meldung: "Zeitlimit überschritten.", protokoll: lauf.ausgabe)
        }
        let neu = await fingerabdruck(eintrag)
        if lauf.exitCode != 0 {
            if istBereitsAktuell(lauf.ausgabe) {
                return PruefErgebnis(zustand: .aktuell, installierteVersion: neu,
                                     meldung: "War bereits aktuell.", protokoll: lauf.ausgabe)
            }
            return PruefErgebnis(zustand: .fehler, meldung: fehlergrund(lauf.ausgabe, exitCode: lauf.exitCode),
                                 protokoll: lauf.ausgabe)
        }
        return PruefErgebnis(zustand: .fertig, installierteVersion: neu,
                             meldung: "Update installiert.", protokoll: lauf.ausgabe)
    }

    private struct FormelInfo {
        let installiert: String
        let verfuegbar: String
        let veraltet: Bool
    }

    /// `versions.stable` ist die verfuegbare, der juengste `installed`-Eintrag die installierte Version.
    private func formelInfo(_ json: String) -> FormelInfo? {
        guard let daten = json.data(using: .utf8),
              let wurzel = try? JSONSerialization.jsonObject(with: daten) as? [String: Any],
              let formeln = wurzel["formulae"] as? [[String: Any]],
              let erste = formeln.first else { return nil }
        let versionen = erste["versions"] as? [String: Any]
        let stabil = (versionen?["stable"] as? String) ?? ""
        let revision = (erste["revision"] as? Int) ?? 0
        let installiert = ((erste["installed"] as? [[String: Any]]) ?? [])
            .compactMap { $0["version"] as? String }
            .max { Versionen.istNeuer($1, als: $0) } ?? ""
        return FormelInfo(installiert: installiert,
                          verfuegbar: revision > 0 ? "\(stabil)_\(revision)" : stabil,
                          veraltet: (erste["outdated"] as? Bool) ?? false)
    }

    private func infoLauf(_ argumente: [String]) async -> BefehlErgebnis {
        await Kommandozeile.ausfuehren(Pfade.brew, argumente, zeitlimit: 180)
    }

    /// Die ueber brew installierte Cask-Version, ohne Komma-Anhaengsel; leer, wenn nicht ueber brew.
    private func caskInstalliert(_ cask: String) async -> String {
        let lauf = await infoLauf(["info", "--cask", cask, "--json=v2"])
        return Versionen.caskBereinigen(caskInfo(lauf.ausgabe)?.installiert ?? "")
    }

    // MARK: - Intern

    private struct CaskInfo {
        let version: String
        let installiert: String?
    }

    /// Liest `version` und `installed` aus der JSON-Antwort von `brew info --json=v2`.
    private func caskInfo(_ json: String) -> CaskInfo? {
        guard let daten = json.data(using: .utf8),
              let wurzel = try? JSONSerialization.jsonObject(with: daten) as? [String: Any],
              let casks = wurzel["casks"] as? [[String: Any]],
              let erstes = casks.first else { return nil }

        let version = (erstes["version"] as? String) ?? ""
        let installiert = erstes["installed"] as? String
        return CaskInfo(version: version, installiert: installiert)
    }

    /// Name des Installers bei Casks mit `installer manual:` ("WindscribeInstaller.app"); nil bei normalen Casks.
    private func manuellerInstallerName(_ json: String) -> String? {
        guard let daten = json.data(using: .utf8),
              let wurzel = try? JSONSerialization.jsonObject(with: daten) as? [String: Any],
              let erstes = (wurzel["casks"] as? [[String: Any]])?.first,
              let artefakte = erstes["artifacts"] as? [[String: Any]] else { return nil }
        return artefakte
            .compactMap { $0["installer"] as? [[String: Any]] }
            .flatMap { $0 }
            .compactMap { $0["manual"] as? String }
            .first
    }

    /// `brew fetch` laedt nur herunter und laesst die installierte App unangetastet. Das Image oeffnet
    /// die Zentrale selbst und startet den Installer direkt (nicht ueber `open`), um sein Ende abzuwarten.
    /// Windscribe: `-update` klickt "Installieren" selbst, beendet die alte App und startet die neue.
    private func manuellAktualisieren(_ eintrag: ProgrammEintrag, _ cask: String, _ manuell: String,
                                      verfuegbar: String, _ protokoll: Fortschritt) async -> PruefErgebnis {
        let stand = await installierteVersion(eintrag)
        if !verfuegbar.istLeer, !stand.istLeer, !Versionen.istNeuer(verfuegbar, als: stand) {
            return PruefErgebnis(zustand: .aktuell, installierteVersion: stand, meldung: "War bereits aktuell.")
        }

        let zeitlimit = TimeInterval(eintrag.zeitlimitMinuten * 60)
        protokoll.berichte("brew fetch --cask \(cask)")
        let laden = await Self.mitNetzWiederholung(protokoll) {
            await Kommandozeile.ausfuehren(Pfade.brew, ["fetch", "--cask", cask], zeitlimit: zeitlimit,
                                           lebenszeichen: Self.downloadGroesse)
        }
        protokoll.berichte(laden.ausgabe)
        if laden.abgelaufen {
            return PruefErgebnis(zustand: .fehler, meldung: "Zeitlimit beim Herunterladen überschritten.",
                                 protokoll: laden.ausgabe)
        }
        if laden.exitCode != 0 {
            return PruefErgebnis(zustand: .fehler, meldung: fehlergrund(laden.ausgabe, exitCode: laden.exitCode),
                                 protokoll: laden.ausgabe)
        }

        let cache = await infoLauf(["--cache", "--cask", cask]).ausgabe
        guard let datei = cache.split(separator: "\n").map({ String($0).trimmed }).last(where: { $0.hasPrefix("/") }),
              FileManager.default.fileExists(atPath: datei) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Heruntergeladene Datei nicht gefunden.", protokoll: cache)
        }

        let ordner = FileManager.default.temporaryDirectory
            .appendingPathComponent("UpdaterZentrale-\(cask)-\(UUID().uuidString)").path
        try? FileManager.default.createDirectory(atPath: ordner, withIntermediateDirectories: true)
        let istImage = datei.lowercased().hasSuffix(".dmg")
        defer { try? FileManager.default.removeItem(atPath: ordner) }

        let auspacken: BefehlErgebnis
        if istImage {
            auspacken = await Kommandozeile.ausfuehren(
                "/usr/bin/hdiutil", ["attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", ordner, datei],
                zeitlimit: 300)
        } else {
            auspacken = await Kommandozeile.ausfuehren("/usr/bin/ditto", ["-x", "-k", datei, ordner], zeitlimit: 300)
        }
        if auspacken.exitCode != 0 {
            return PruefErgebnis(zustand: .fehler, meldung: "Download ließ sich nicht öffnen (\(datei)).",
                                 protokoll: auspacken.ausgabe)
        }

        let ergebnis = await installerStarten(eintrag, ordner + "/" + manuell, zeitlimit: zeitlimit, protokoll)
        if istImage {
            _ = await Kommandozeile.ausfuehren("/usr/bin/hdiutil", ["detach", ordner, "-force"], zeitlimit: 60)
        }
        return ergebnis
    }

    private func installerStarten(_ eintrag: ProgrammEintrag, _ installer: String, zeitlimit: TimeInterval,
                                  _ protokoll: Fortschritt) async -> PruefErgebnis {
        var programm = installer
        if installer.hasSuffix(".app") {
            let name = (NSDictionary(contentsOfFile: installer + "/Contents/Info.plist")?["CFBundleExecutable"]
                        as? String) ?? ""
            programm = name.istLeer ? "" : installer + "/Contents/MacOS/" + name
        }
        var istOrdner: ObjCBool = false
        guard !programm.istLeer,
              FileManager.default.fileExists(atPath: programm, isDirectory: &istOrdner), !istOrdner.boolValue,
              FileManager.default.isExecutableFile(atPath: programm) else {
            return PruefErgebnis(zustand: .fehler, meldung: "Installer nicht gefunden: \(installer)")
        }

        let argumente = eintrag.updateArgumente ?? ""
        protokoll.berichte("Installer: \(programm) \(argumente)")
        let lauf = await Kommandozeile.ausfuehren(programm, argumente, zeitlimit: zeitlimit)
        if !lauf.ausgabe.istLeer { protokoll.berichte(lauf.ausgabe) }
        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .fehler, meldung: "Installer: Zeitlimit überschritten.", protokoll: lauf.ausgabe)
        }
        if lauf.exitCode != 0 {
            return PruefErgebnis(zustand: .fehler, meldung: "Installer abgebrochen (Exit \(lauf.exitCode)).",
                                 protokoll: lauf.ausgabe)
        }
        let neu = await fingerabdruck(eintrag)
        return PruefErgebnis(zustand: .fertig, installierteVersion: neu,
                             meldung: "Update installiert.", protokoll: lauf.ausgabe)
    }

    /// `brew upgrade --cask` hat ein Cask mit Selbst-Updater uebersprungen, weil die Bundle-Version
    /// der App nicht neuer aussieht (Homebrew 7, cask/upgrade.rb). Gilt fuer alle `auto_updates`-Casks.
    static func ueberspringtSelbstUpdater(_ ausgabe: String) -> Bool {
        ausgabe.localizedCaseInsensitiveContains("no newer app version was detected")
    }

    /// Wurde das App-Buendel nach der letzten brew-Installation veraendert (Selbst-Update der App)?
    /// brew verschiebt die App unveraendert aus dem DMG, ihre Info.plist ist also aelter als der
    /// Installationsbeleg im Caskroom. Ein Selbst-Update schreibt die Info.plist neu. Unlesbar: nein.
    static func appNachBrewGeaendert(cask: String, appPfad: String) -> Bool {
        let caskroom = ((Pfade.brew as NSString).deletingLastPathComponent as NSString)
            .deletingLastPathComponent + "/Caskroom/\(cask)/.metadata/INSTALL_RECEIPT.json"
        let plist = (appPfad as NSString).appendingPathComponent("Contents/Info.plist")
        let fm = FileManager.default
        guard let beleg = (try? fm.attributesOfItem(atPath: caskroom))?[.modificationDate] as? Date,
              let app = (try? fm.attributesOfItem(atPath: plist))?[.modificationDate] as? Date else { return false }
        return app.timeIntervalSince(beleg) > 60
    }

    private func istBereitsAktuell(_ ausgabe: String) -> Bool {
        let hinweise = ["already installed", "is already up-to-date", "nothing to upgrade",
                        "no cask to upgrade", "No outdated"]
        return hinweise.contains { ausgabe.localizedCaseInsensitiveContains($0) }
    }

    /// Anfang der Fehlermeldung, wenn das Netz ueber alle Versuche gestoert blieb. Haelt den Fall aus der
    /// Claude-Uebergabe heraus: eine Sitzung kann ihn nicht reparieren. Gegenstueck: `NetzGestoertMeldung`.
    static let netzGestoertMeldung = "Netz gestört: "

    private static let netzVersuche = 3

    private static let netzHinweise = ["Could not resolve host", "Temporary failure in name resolution",
                                       "Network is unreachable", "Failed to connect", "curl: (6)", "curl: (7)",
                                       "curl: (35)", "curl: (52)", "curl: (56)"]

    /// Nur das Ende der Ausgabe: ein Mirror, auf den brew frueh ausgewichen ist, ist kein Grund des Scheiterns.
    private static func nenntNetzfehler(_ ausgabe: String) -> Bool {
        let ende = ausgabe.split(separator: "\n").suffix(8).joined(separator: "\n")
        return netzHinweise.contains { ende.localizedCaseInsensitiveContains($0) }
    }

    /// Ein selbst beendeter Lauf, der das Netz als Grund nennt, und kein Klick auf „Abbrechen“.
    static func istNetzfehler(_ lauf: BefehlErgebnis) -> Bool {
        !lauf.abgelaufen && lauf.exitCode != 0 && !(AbbruchMarke.aktuell?.istAbgebrochen ?? false)
            && nenntNetzfehler(lauf.ausgabe)
    }

    /// Ein kurzer DNS- oder Verbindungsaussetzer (Hotel-WLAN, VPN-Wechsel) ist meist schnell vorbei; bis
    /// dahin hat der Lauf nichts geaendert. Windows-Gegenstueck: `WingetAktualisierer.IstNetzfehler`.
    private static func mitNetzWiederholung(_ protokoll: Fortschritt,
                                            _ starten: () async -> BefehlErgebnis) async -> BefehlErgebnis {
        var lauf = await starten()
        var versuch = 2
        while versuch <= netzVersuche, istNetzfehler(lauf) {
            let pause: UInt64 = versuch == 2 ? 15 : 60
            protokoll.berichte(lauf.ausgabe)
            protokoll.berichte("Netzfehler beim Download – Versuch \(versuch) von \(netzVersuche) in \(pause) s …")
            // In Sekundenschritten: ein Klick auf „Abbrechen“ wartet die Pause nicht ab. `ausfuehren` startet
            // danach nichts mehr und meldet den Abbruch.
            for _ in 0..<pause where !(AbbruchMarke.aktuell?.istAbgebrochen ?? false) {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
            }
            lauf = await starten()
            versuch += 1
        }
        return lauf
    }

    /// Uebersetzt die haeufigen brew-Fehlschlaege in einen Satz, mit dem der Benutzer etwas
    /// anfangen kann. Das Gegenstueck zu `BrauchtRechte` unter Windows ist hier der Fall, dass
    /// brew nach einem Passwort fragen will -- ohne Terminal kann es das nicht.
    static func fehlergrundText(_ ausgabe: String, exitCode: Int) -> String {
        // sudo fragt ueber den Askpass-Helfer der App (Kommandozeile.umgebung) nach dem Passwort.
        // Die drei Ausgaenge des Dialogs lesen sich in der sudo-Ausgabe so:
        if ausgabe.localizedCaseInsensitiveContains("no password was provided")
            || ausgabe.localizedCaseInsensitiveContains("User canceled")
            || ausgabe.localizedCaseInsensitiveContains("gave up") {
            return "Die Passwort-Abfrage wurde abgebrochen – ohne Mac-Passwort kann Homebrew dieses Update nicht einspielen."
        }
        if ausgabe.localizedCaseInsensitiveContains("incorrect password")
            || ausgabe.localizedCaseInsensitiveContains("Sorry, try again")
            || ausgabe.localizedCaseInsensitiveContains("incorrect password attempt") {
            return "Das Mac-Passwort war falsch – das Update erneut starten und das Passwort noch einmal eingeben."
        }
        if ausgabe.localizedCaseInsensitiveContains("a terminal is required")
            || ausgabe.localizedCaseInsensitiveContains("askpass") {
            return "Homebrew wollte nach dem Passwort fragen, der Passwort-Dialog der App kam aber nicht zustande. "
                 + "Den Befehl einmal im Terminal ausführen (Schaltfläche „Fenster“ rechts unten)."
        }
        if ausgabe.localizedCaseInsensitiveContains("sudo")
            || ausgabe.localizedCaseInsensitiveContains("password")
            || ausgabe.localizedCaseInsensitiveContains("Passwort") {
            return "Homebrew ist an der Passwort-Abfrage (sudo) gescheitert – Einzelheiten stehen im Protokoll."
        }
        if ausgabe.localizedCaseInsensitiveContains("It seems the App source")
            || ausgabe.localizedCaseInsensitiveContains("is already an App") {
            return "Das Programm liegt bereits dort, wo Homebrew es hinlegen will, "
                 + "stammt aber nicht von Homebrew. Einzelheiten stehen im Protokoll."
        }
        if ausgabe.localizedCaseInsensitiveContains("No available formula")
            || ausgabe.localizedCaseInsensitiveContains("No available cask") {
            return "Homebrew kennt dieses Cask nicht (mehr)."
        }
        if ausgabe.localizedCaseInsensitiveContains("still running")
            || ausgabe.localizedCaseInsensitiveContains("quit the application") {
            return "Das Programm läuft noch und muss für das Update beendet werden."
        }
        // Zuletzt: die genaueren Gruende oben duerfen nicht hinter einer Netzzeile verschwinden.
        if nenntNetzfehler(ausgabe) {
            return netzGestoertMeldung + "Der Download kam nach \(netzVersuche) Versuchen nicht zustande – "
                 + "später oder in einem anderen Netz erneut versuchen."
        }
        return "Homebrew endete mit Code \(exitCode)."
    }

    private func fehlergrund(_ ausgabe: String, exitCode: Int) -> String {
        BrewAktualisierer.fehlergrundText(ausgabe, exitCode: exitCode)
    }
}
