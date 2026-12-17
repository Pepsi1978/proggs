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
/// Die Antwort EINER brew-Abfrage fuer alle Karten einer Sammelpruefung ("Alle prüfen", Pruefung beim Start). Vorher
/// startete jede Karte ihr eigenes brew, Casks sogar zwei nacheinander: rund 40 Ruby-Prozesse zugleich, 4 bis 5 s je Karte.
/// Alle Formeln zusammen beantwortet brew in 0,5 s, alle Casks in 0,3 s (gemessen 17.12.2026).
///
/// Nur lesbar, solange die Sammelpruefung laeuft (`aktuell` ist ein Task-Local um genau diesen Lauf), und nur fuer
/// `pruefen`. Fingerabdruck, Einzelpruefung und die ganze Update-Kette fragen brew immer frisch: Nach einem Upgrade
/// meldete ein gemerkter Stand sonst weiter "veraltet", und der Lauf gaelte als nicht verifiziert.
final class BrewSammelstand: @unchecked Sendable {
    @TaskLocal static var aktuell: BrewSammelstand?

    private let formeln: [String: [String: Any]]
    private let casks: [String: [String: Any]]

    private init(formeln: [String: [String: Any]], casks: [String: [String: Any]]) {
        self.formeln = formeln
        self.casks = casks
    }

    func formel(_ name: String) -> [String: Any]? { formeln[name] }
    func cask(_ name: String) -> [String: Any]? { casks[name] }

    /// Fehlt ein Name (umbenannt, unbekannt -- dann scheitert die ganze Abfrage), fragt seine Karte selbst nach.
    static func laden(_ eintraege: [ProgrammEintrag]) async -> BrewSammelstand {
        let brew = eintraege.filter { $0.art.lowercased() == "brew" }
        let formeln = Array(Set(brew.compactMap(\.formel).filter { !$0.istLeer })).sorted()
        let casks = Array(Set(brew.filter { $0.formel?.istLeer ?? true }.compactMap(\.cask).filter { !$0.istLeer })).sorted()
        async let formelAntwort = abfragen(["info", "--json=v2", "--formula"] + formeln, "formulae", formeln)
        async let caskAntwort = abfragen(["info", "--json=v2", "--cask"] + casks, "casks", casks)
        return BrewSammelstand(formeln: nachNamen(await formelAntwort, ["name", "full_name"], ["aliases", "oldnames"]),
                               casks: nachNamen(await caskAntwort, ["token", "full_token"], ["old_tokens"]))
    }

    private final class Liste: @unchecked Sendable {
        let werte: [[String: Any]]
        init(_ werte: [[String: Any]]) { self.werte = werte }
    }

    private static func abfragen(_ argumente: [String], _ feld: String, _ namen: [String]) async -> Liste {
        guard !namen.isEmpty, FileManager.default.isExecutableFile(atPath: Pfade.brew) else { return Liste([]) }
        let lauf = await Kommandozeile.ausfuehren(Pfade.brew, argumente, zeitlimit: 60)
        let werte = lauf.abgelaufen ? [] : (BrewAktualisierer.jsonObjekt(lauf)?[feld] as? [[String: Any]] ?? [])
        if werte.count < namen.count {
            Diagnose.ereignis(.info, "brew", "brew.sammelabfrage", "\(werte.count) von \(namen.count) \(feld) aus der Sammelabfrage, "
                              + "der Rest fragt einzeln (Exit \(lauf.exitCode)): " + String(lauf.ausgabe.prefix(werte.isEmpty ? 300 : 0)))
        }
        return Liste(werte)
    }

    private static func nachNamen(_ liste: Liste, _ felder: [String], _ listenFelder: [String]) -> [String: [String: Any]] {
        var ergebnis: [String: [String: Any]] = [:]
        // Zuerst die Nebennamen, dann die eigentlichen: Ein Alias verdraengt nie einen echten Namen.
        for wert in liste.werte {
            for feld in listenFelder { for name in wert[feld] as? [String] ?? [] { ergebnis[name] = wert } }
        }
        for wert in liste.werte {
            for feld in felder { if let name = wert[feld] as? String { ergebnis[name] = wert } }
        }
        return ergebnis
    }
}

struct BrewAktualisierer: Aktualisierer {
    let art = "brew"

    // MARK: - Pruefen

    func pruefen(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis {
        if let formel = eintrag.formel, !formel.istLeer {
            return await formelPruefen(formel, protokoll)
        }

        let appPfad = Pfade.aufloesen(eintrag.appPfad)
        // Ohne App-Buendel ist nichts zu fragen; sonst EINE Abfrage fuer beide Versionen.
        let fragbar = !(eintrag.cask?.istLeer ?? true) && FileManager.default.isExecutableFile(atPath: Pfade.brew)
            && (appPfad.isEmpty || !Pfade.appVersion(appPfad).istLeer)
        let antwort = fragbar ? await caskAbfrage(eintrag.cask ?? "", protokoll) : nil
        let installiert = installierteVersion(eintrag, antwort?.info)

        if installiert.istLeer, appPfad.isEmpty, let antwort, antwort.info == nil {
            // Nur brew kennt den Stand (dotnet-sdk) und hat nicht geantwortet: unbekannt, nicht "nicht installiert".
            return PruefErgebnis(zustand: .unbekannt, meldung: antwort.lauf.abgelaufen
                                    ? "Zeitlimit beim Abfragen von Homebrew überschritten."
                                    : "Homebrew kennt das Cask „\(eintrag.cask ?? "")“ nicht oder lieferte keine lesbare Antwort.",
                                 protokoll: antwort.lauf.ausgabe)
        }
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
        guard let antwort else {
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert,
                                 meldung: "Homebrew wurde nicht gefunden (\(Pfade.brew)).")
        }
        let lauf = antwort.lauf

        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .unbekannt, installierteVersion: installiert,
                                 meldung: "Zeitlimit beim Abfragen von Homebrew überschritten.",
                                 protokoll: lauf.ausgabe)
        }

        guard let info = antwort.info else {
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
        // (Windows-Gegenstueck: `verfuegbar.StartsWith(installiert + ".")`, 1.3.22). Nur, wenn die installierte
        // Version wirklich verkuerzt sein kann: Fuehrt brew genau diese Fassung als installiert, ist sie vollstaendig,
        // und "3.7.10" -> "3.7.10.1" ist ein echtes Update, kein "aktuell" (Windows 1.3.125, Git und Android Studio).
        if Versionen.istVerkuerzteForm(installiert, von: verfuegbar),
           Versionen.caskBereinigen(info.installiert ?? "") != installiert {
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
        let info = await caskAbfrage(cask, protokoll)

        // Casks mit `installer manual:` (Windscribe) legen nur einen Installer in den Caskroom, die App
        // bleibt alt. `brew upgrade` waere hier schaedlich: es fuehrt die `delete`-Anweisungen des alten
        // Casks aus und loescht App und Helfer, ohne die neue App zu installieren. Deshalb nur laden.
        if let manuell = info.info?.manuellerInstaller {
            let verfuegbar = Versionen.caskBereinigen(info.info?.version ?? "")
            return await manuellAktualisieren(eintrag, cask, manuell, verfuegbar: verfuegbar, protokoll)
        }

        // Ohne lesbare Antwort ist unklar, ob brew das Cask fuehrt: `install --force` waere dann ein Schuss ins Blaue.
        guard let caskStand = info.info else {
            return PruefErgebnis(zustand: .fehler, meldung: "Homebrew lieferte zum Cask „\(cask)“ keine lesbare Antwort – nichts installiert.",
                                 protokoll: info.lauf.ausgabe)
        }
        let ueberBrew = caskStand.installiert != nil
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
            return await formelAbfrage(formel, nil).info?.installiert ?? ""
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
        guard let cask = eintrag.cask, !cask.istLeer, appPfad.isEmpty || !Pfade.appVersion(appPfad).istLeer else {
            return installierteVersion(eintrag, nil)
        }
        return installierteVersion(eintrag, await caskAbfrage(cask, nil).info)
    }

    private func installierteVersion(_ eintrag: ProgrammEintrag, _ info: CaskInfo?) -> String {
        let appPfad = Pfade.aufloesen(eintrag.appPfad)
        let brewStand = Versionen.caskBereinigen(info?.installiert ?? "")
        if appPfad.isEmpty { return brewStand }
        let plist = Pfade.appVersion(appPfad)
        if plist.istLeer { return "" }
        // Android Studio: product-info.json nennt eine Stelle mehr ("2026.2.3") als die Info.plist ("2026.2"). Zaehlt, wenn
        // die App sich selbst aktualisiert hat und brews Stand deshalb nicht mehr passt (Windows: versionsDatei).
        let genau = Pfade.versionAusDatei(eintrag.versionsDatei, eintrag.versionsDateiMuster)
        let eigene = Versionen.istVerkuerzteForm(plist, von: genau) ? genau : plist
        return Versionen.istVerkuerzteForm(eigene, von: brewStand) ? brewStand : eigene
    }

    // MARK: - Formeln

    /// Kommandozeilen-Werkzeuge aus Homebrew (git, node, go …). Anders als bei den Casks ist brew
    /// hier die Wahrheit fuer beide Seiten: es hat sie installiert, und es kennt die neue Version.
    private func formelPruefen(_ formel: String, _ protokoll: Fortschritt) async -> PruefErgebnis {
        guard FileManager.default.isExecutableFile(atPath: Pfade.brew) else {
            return PruefErgebnis(zustand: .unbekannt, meldung: "Homebrew wurde nicht gefunden (\(Pfade.brew)).")
        }
        let (antwort, lauf) = await formelAbfrage(formel, protokoll)
        if lauf.abgelaufen {
            return PruefErgebnis(zustand: .unbekannt, meldung: "Zeitlimit beim Abfragen von Homebrew überschritten.",
                                 protokoll: lauf.ausgabe)
        }
        guard let info = antwort else {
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
    private func formelInfo(_ erste: [String: Any]?) -> FormelInfo? {
        guard let erste else { return nil }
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

    /// Das JSON-Objekt einer `brew info --json`-Antwort: nur stdout (Warnungen stehen auf stderr und hingen frueher am JSON),
    /// und nur ab der ersten geschweiften Klammer (brew meldet dort gelegentlich "==> Downloading …").
    static func jsonObjekt(_ lauf: BefehlErgebnis) -> [String: Any]? {
        let text = lauf.standardAusgabe
        guard let auf = text.firstIndex(of: "{"), let zu = text.lastIndex(of: "}"), auf < zu else { return nil }
        return try? JSONSerialization.jsonObject(with: Data(text[auf...zu].utf8)) as? [String: Any]
    }

    /// Eine brew-Auskunft zu genau einer Formel oder einem Cask. In einer Sammelpruefung aus deren gemeinsamer Abfrage, sonst
    /// frisch; eine unlesbare Antwort wird einmal wiederholt und mit ihrem Anfang protokolliert (November/Dezember 2026:
    /// 28 Karten "keine lesbare Antwort", Ursache ohne diese Zeile nicht mehr feststellbar).
    private func abfrage(_ argumente: [String], _ feld: String, _ protokoll: Fortschritt?) async -> ([String: Any]?, BefehlErgebnis) {
        var lauf = BefehlErgebnis(exitCode: -1, ausgabe: "", abgelaufen: false)
        for versuch in 1...2 {
            protokoll?.berichte("brew " + argumente.joined(separator: " "))
            lauf = await infoLauf(argumente)
            if let erstes = (Self.jsonObjekt(lauf)?[feld] as? [[String: Any]])?.first { return (erstes, lauf) }
            if lauf.abgelaufen || AbbruchMarke.aktuell?.istAbgebrochen == true { break }
            let anfang = String(lauf.ausgabe.prefix(400))
            protokoll?.berichte("Unlesbare Antwort von brew (Exit \(lauf.exitCode), Versuch \(versuch)): " + anfang)
            Diagnose.ereignis(.warnung, "brew", "brew.unlesbar", anfang, ["befehl": argumente.joined(separator: " "),
                                                                          "exitCode": lauf.exitCode, "versuch": versuch])
            if versuch == 1 { try? await Task.sleep(nanoseconds: 2_000_000_000) }
        }
        return (nil, lauf)
    }

    /// Aus der Sammelabfrage bedient: dieselben Felder wie eine frische Antwort, ohne eigenen brew-Prozess.
    private static let ausSammelabfrage = BefehlErgebnis(exitCode: 0, ausgabe: "(aus der gemeinsamen brew-Abfrage)", abgelaufen: false)

    /// - Parameter protokoll: nil heisst Fingerabdruck -- der liest nie aus der Sammelabfrage.
    private func formelAbfrage(_ formel: String, _ protokoll: Fortschritt?) async -> (info: FormelInfo?, lauf: BefehlErgebnis) {
        if protokoll != nil, let wert = BrewSammelstand.aktuell?.formel(formel) { return (formelInfo(wert), Self.ausSammelabfrage) }
        let (wert, lauf) = await abfrage(["info", "--json=v2", formel], "formulae", protokoll)
        return (formelInfo(wert), lauf)
    }

    private func caskAbfrage(_ cask: String, _ protokoll: Fortschritt?) async -> (info: CaskInfo?, lauf: BefehlErgebnis) {
        if protokoll != nil, let wert = BrewSammelstand.aktuell?.cask(cask) { return (caskInfo(wert), Self.ausSammelabfrage) }
        let (wert, lauf) = await abfrage(["info", "--cask", cask, "--json=v2"], "casks", protokoll)
        return (caskInfo(wert), lauf)
    }

    // MARK: - Intern

    private struct CaskInfo {
        let version: String
        let installiert: String?
        /// Name des Installers bei Casks mit `installer manual:` ("WindscribeInstaller.app"); nil bei normalen Casks.
        let manuellerInstaller: String?
    }

    /// Liest `version`, `installed` und den manuellen Installer aus einem Cask der Antwort von `brew info --json=v2`.
    private func caskInfo(_ erstes: [String: Any]?) -> CaskInfo? {
        guard let erstes else { return nil }
        return CaskInfo(version: (erstes["version"] as? String) ?? "", installiert: erstes["installed"] as? String,
                        manuellerInstaller: manuellerInstallerName(erstes))
    }

    private func manuellerInstallerName(_ cask: [String: Any]) -> String? {
        guard let artefakte = cask["artifacts"] as? [[String: Any]] else { return nil }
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
    static func mitNetzWiederholung(_ protokoll: Fortschritt,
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
