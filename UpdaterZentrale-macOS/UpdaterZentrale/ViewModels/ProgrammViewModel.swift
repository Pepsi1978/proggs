import AppKit

/// Eine Karte in der Liste: der Katalog-Eintrag plus alles, was die Oberflaeche darueber zeigt.
/// 1:1-Port von ViewModels/ProgrammViewModel.cs.
///
/// WPF meldete Aenderungen ueber INotifyPropertyChanged; AppKit hat das nicht. An seine Stelle
/// tritt `beiAenderung` -- die Kartenansicht traegt sich dort ein und zeichnet sich neu.
///
/// Nicht portiert (kein macOS-Gegenstueck, siehe PORTING.md): `AlsAdministrator`,
/// `AutostartUmstellen`, `AdminWarnung`, `KonsolenAdminWarnung`, `AutostartAlsAufgabe`.
@MainActor
final class ProgrammViewModel {

    private let aktualisierer: Aktualisierer?
    private let einstellungen: Einstellungen
    private let koordination: Laufkoordination
    private var protokollPuffer = ""

    static let belegtText = "Es läuft bereits ein anderer Vorgang – erst danach ist das möglich."

    /// Was die Karte fuer den Detailbereich im Speicher haelt -- begrenzt, der neueste Text gewinnt.
    private static let maxProtokollZeichen = 200_000

    /// Wird nach jeder sichtbaren Aenderung aufgerufen.
    var beiAenderung: (() -> Void)?
    /// Wird fuer Meldungen aufgerufen, die ein Hinweisfenster verdienen.
    var beiMeldung: ((String) -> Void)?
    /// Called after every check that ends in a failure (entry, result, card log) --
    /// the check-failure handover collects them for one Claude Code session.
    var beiPruefFehler: ((ProgrammEintrag, PruefErgebnis, String) -> Void)?
    /// Called after every check WITHOUT a failure (program id): a queued failure is gone.
    var beiPruefOhneFehler: ((String) -> Void)?

    /// Wird vor jeder Prüfung eines Updates frisch aus programs.json übernommen (katalogAuffrischen).
    private(set) var eintrag: ProgrammEintrag

    init(eintrag: ProgrammEintrag, aktualisierer: Aktualisierer?, einstellungen: Einstellungen,
         koordination: Laufkoordination) {
        self.eintrag = eintrag
        self.aktualisierer = aktualisierer
        self.einstellungen = einstellungen
        self.koordination = koordination

        if aktualisierer == nil {
            zustand = .fehler
            statusText = "Unbekannte Update-Art: \(eintrag.art)"
        }
        zustandAktualisieren()
    }

    // MARK: - Unveraenderliche Anzeige

    var name: String { eintrag.name }
    var gruppe: String { eintrag.gruppe }
    var beschreibung: String { eintrag.beschreibung }
    var akzent: String { eintrag.akzent }
    var hinweis: String? { eintrag.hinweis }
    var hatHinweis: Bool { !(eintrag.hinweis?.istLeer ?? true) }

    /// Bis zu zwei Anfangsbuchstaben fuer die Kachel; Klammern und Zeichen werden uebersprungen.
    var kuerzel: String {
        let teile = eintrag.name
            .split(whereSeparator: { $0 == " " || $0 == "-" || $0 == "/" })
            .filter { $0.first?.isLetter == true || $0.first?.isNumber == true }
            .prefix(2)
        return String(teile.compactMap { $0.first?.uppercased().first })
    }

    var artText: String {
        switch eintrag.art {
        case "brew": return "Homebrew"
        case "cli": return "Selbst-Update"
        case "reposkript": return "Eigenes Skript"
        case "opencodesitzung": return "OpenLauncher-Sitzung"
        case "jarvisverteilung": return "Jarvis-Verteilung"
        case "kimodelle": return "KI-Modell-Updater"
        case "flaschenhals": return "Wöchentliche Regel-Konsolidierung"
        case "uzoptimierer": return "UpdateZentrale-Prüfung alle 8 Tage"
        case "uzportierer": return "Portierung Windows → macOS"
        default: return eintrag.art
        }
    }

    /// Tooltip des ⚠ neben dem Namen.
    var cliRisiko: String? { eintrag.cliRisiko.map { "Kann CLI-Sitzungen beenden: " + $0 } }
    var kannCliBeenden: Bool { eintrag.kannCliBeenden }

    /// Ein App-Buendel laeuft ueber den Finder-Weg, ein Werkzeug ueber seinen Pfad.
    var kannStarten: Bool { eintrag.istAppBuendel || !eintrag.exePfadWirksam.istLeer }

    // MARK: - Veraenderlicher Zustand

    private(set) var zustand: UpdateZustand = .unbekannt {
        didSet {
            if zustand == .aktuell && einstellungen.fuer(eintrag.id).updateUebergebenAm != nil { uebergabeMerken(nil) }
            melden()
        }
    }
    private(set) var statusText = "Noch nicht geprüft" { didSet { melden() } }
    private(set) var installierteVersion = "" { didSet { melden() } }
    private(set) var verfuegbareVersion = "" { didSet { melden() } }
    private(set) var istBeschaeftigt = false { didSet { melden() } }
    private(set) var laeuft = false { didSet { melden() } }
    private(set) var imAutostart = false { didSet { melden() } }

    var letzterBericht: UpdateBericht? { didSet { melden() } }

    /// Der Abbrechen-Knopf des laufenden Updates; nil, solange keins laeuft.
    private var abbruchMarke: AbbruchMarke? { didSet { melden() } }

    /// Der Benutzer hat das letzte Update dieser Karte abgebrochen; ein neues Update setzt das zurueck.
    private var vomNutzerAbgebrochen = false

    /// Vom Sammellauf gesetzt fuer eine Karte, an der er vorbei ist: darf gerade eine Sitzung starten?
    private var uebergabeImSammel: (() -> Bool)?

    /// Nicht fuer Repo-Skripte und Sitzungsstarts: Skripte fremder Projekte beendet die App nie (CLAUDE.md),
    /// und eine vom Launcher schon gestartete Sitzung stoppte ohnehin nicht.
    private var abbruchMoeglich: Bool {
        let art = eintrag.art.lowercased()
        return art != "reposkript" && !Self.istSitzungsArt(art)
    }

    var kannAbbrechen: Bool { abbruchMoeglich && (abbruchMarke.map { !$0.istAbgebrochen } ?? false) }

    /// Eine im laufenden Sammellauf abgebrochene Karte darf an eine Sitzung, obwohl er die Sperre haelt: er
    /// ist an ihr vorbei. Aber erst, wenn keine Phase mehr aussteht, die das Terminal der Sitzung schliesst.
    private var uebergabeNachAbbruch: Bool {
        vomNutzerAbgebrochen && !istBeschaeftigt && letzterBericht?.ergebnis == .abgebrochen && uebergabeImSammel?() == true
    }

    var kannCliKnopf: Bool { (aktionMoeglich || uebergabeNachAbbruch) && !uebergibtAnClaude }

    func imSammelFreigeben(_ erlaubt: (() -> Bool)?) {
        uebergabeImSammel = erlaubt
        melden()
    }

    func aktionsstandMelden() { melden() }

    /// Beendet das laufende Update dieser Karte; danach wird der echte Stand nachgelesen (`nachAbbruch`).
    /// Fragt zuerst, denn ein beendeter Installer kann ein halb ersetztes Programm hinterlassen.
    func updateAbbrechen() {
        guard kannAbbrechen else { return }
        guard Dialoge.fragen("Das Update von \(name) jetzt abbrechen?\n\nDie laufende Installation wird beendet. "
                             + "Das kann ein halb ersetztes Programm hinterlassen; die Updater-Zentrale prüft das danach und meldet es.",
                             "Update abbrechen?") else { return }
        // Der Lauf kann geendet haben, waehrend die Frage offen war.
        guard let marke = abbruchMarke, !marke.istAbgebrochen else { return }
        vomNutzerAbgebrochen = true
        statusText = "Bricht das Update ab …"
        Diagnose.ereignis(.info, "karte", "update.abbruch", "\(name): Update vom Nutzer abgebrochen.", ["programm": eintrag.id])
        marke.abbrechen()
        melden()
    }

    /// Uebernimmt die gemerkte Antwort der letzten Pruefung, damit die Liste sofort etwas zeigt.
    func standUebernehmen(_ stand: PruefstandEintrag) {
        guard let gemerkt = Pruefstand.zustand(stand.zustand) else { return }
        zustand = gemerkt
        installierteVersion = stand.installiert
        verfuegbareVersion = stand.verfuegbar
        statusText = stand.meldung.istLeer ? "Stand vom " + Formate.zeitpunkt(stand.zeit) : stand.meldung
    }

    var protokoll: String { protokollPuffer }

    /// Ein schon an eine CLI-Sitzung uebergebenes Update wird nicht erneut angeboten: weder hier noch dem Sammellauf.
    /// Ebenso wenig dasselbe Update, das noch auf seine Uebernahme wartet: bis dahin meldet jede Pruefung wieder
    /// die alte Version, und der Sammellauf installierte dasselbe Paket ein zweites Mal. Ein neueres Angebot als
    /// das ausstehende und eine Sitzungskarte mit eigener Sperre bleiben planbar -- sonst hielte ein
    /// ausstehendes Update die Karte bis zu sieben Tage fest (Windows 1.3.125/1.3.126).
    var hatUpdate: Bool { zustand == .updateVerfuegbar && !updateUebergeben && !gleichesUpdateAusstehend }

    private var gleichesUpdateAusstehend: Bool {
        uebernahmeOffen && !Self.istSitzungsArt(eintrag.art) && !neueresAngebotAlsAusstehend
    }

    private var neueresAngebotAlsAusstehend: Bool {
        let ziel = Versionen.versionsZahl(letzterBericht?.ausstehendeVersion)
        let angebot = Versionen.versionsZahl(verfuegbareVersion)
        return !ziel.isEmpty && !angebot.isEmpty && Versionen.vergleiche(angebot, ziel) > 0
    }

    /// Eine Sitzung hat dieses Update; nach dieser Zeit gilt sie als beendet, wie eine OpenCode-Sitzung.
    var updateUebergeben: Bool {
        guard let am = einstellungen.fuer(eintrag.id).updateUebergebenAm else { return false }
        return Date().timeIntervalSince(am) < OpenCodeSitzungAktualisierer.sperrzeit
    }

    /// Nicht fuer die OpenCode-Karte: ihr normales Update ist schon so eine Sitzung, mit eigener Sperre.
    /// Das Update selbst ist eine CLI-Sitzung (OpenCode, KI-Modelle): keine Uebergabe, kein Abbruch, "Sitzung baut".
    static func istSitzungsArt(_ art: String) -> Bool {
        let a = art.lowercased()
        return a == "opencodesitzung" || a == "kimodelle" || a == "flaschenhals" || a == "uzoptimierer"
            || a == "uzportierer"
    }

    var kannAnCliUebergeben: Bool { aktionBetont && !Self.istSitzungsArt(eintrag.art) }

    private func uebergabeMerken(_ zeitpunkt: Date?) {
        einstellungen.fuer(eintrag.id).updateUebergebenAm = zeitpunkt
        einstellungen.speichern()
        melden()
    }

    /// Die Update-Schaltflaeche laedt nur dann zum Klick ein, wenn wirklich eine neuere Version
    /// vorliegt. Hat eine Pruefung nichts gefunden, steht dort "Aktuell" und sie ist abgeschaltet,
    /// statt Arbeit vorzutaeuschen.
    var aktionMoeglich: Bool {
        aktualisierer != nil && !istBeschaeftigt && !koordination.belegt && zustand != .aktuell && !uebernahmeOffen
    }

    var aktionsText: String {
        if uebernahmeOffen { return Self.istSitzungsArt(eintrag.art) ? "Sitzung baut" : "Neustart nötig" }
        switch zustand {
        case .aktuell: return "Aktuell"
        case .updateVerfuegbar: return updateUebergeben ? "Sitzung läuft" : "Aktualisieren"
        case .pruefe: return "Prüft …"
        case .nichtInstalliert: return "Installieren"
        default: return "Aktualisieren"
        }
    }

    /// Nur ein echtes Update bekommt die Akzentfarbe; alles andere bleibt ruhig.
    var aktionBetont: Bool { hatUpdate && !uebernahmeOffen }

    var kannPruefen: Bool { aktualisierer != nil && !istBeschaeftigt && !koordination.belegt }

    /// „Manuell starten“: jede Karte der Gruppe „Eigene Werkzeuge“ ausser der App selbst (deren Neubau beendet die
    /// laufende App ueber den Helfer, das bleibt beim normalen Update). Startet unabhaengig vom Zeitplan.
    var kannManuellStarten: Bool {
        istEigenesWerkzeug && aktualisierer != nil && !istBeschaeftigt && !koordination.belegt && !uebernahmeOffen
    }

    var istEigenesWerkzeug: Bool { gruppe == "Eigene Werkzeuge" && !Sammelplan.istSelbst(self) }

    /// Warum Jarvis (Reiter „Manuelle Updates“) dieses Werkzeug gerade nicht starten kann; nil = startbar. Ohne die
    /// app-weite Sperre, die zeigt der Stand getrennt. Installieren bleibt ein Klick am Mac (`installieren`).
    var manuellHindernis: String? {
        if aktualisierer == nil { return "Unbekannte Update-Art: \(eintrag.art)" }
        // Wie `hatUpdate`: Ein neueres Angebot bleibt startbar, und Sitzungskarten haben ihre eigene Sperre gegen eine zweite
        // Sitzung -- sonst hielte eine abgestuerzte Sitzung das Werkzeug bis zu sieben Tage fest.
        if gleichesUpdateAusstehend { return "Schon installiert – wird nach einem Neustart des Programms aktiv." }
        if updateUebergeben { return "Dieses Update bearbeitet schon eine CLI-Sitzung am Mac." }
        if zustand == .nichtInstalliert { return "Nicht installiert – Installieren geht nur am Mac." }
        return nil
    }

    var versionsText: String {
        if installierteVersion.istLeer { return "–" }
        if verfuegbareVersion.istLeer || verfuegbareVersion == installierteVersion {
            return installierteVersion
        }
        return installierteVersion + "   →   " + verfuegbareVersion
    }

    var hatBericht: Bool { letzterBericht != nil }
    /// Das rote Band. Es verschwindet erst, wenn es weggeklickt wurde -- und nur fuer genau diesen
    /// Lauf: ein spaeterer Fehler hat einen spaeteren Zeitstempel und wird wieder gezeigt.
    var berichtIstFehler: Bool {
        guard let bericht = letzterBericht, bericht.istFehler else { return false }
        if let marke = einstellungen.fuer(eintrag.id).fehlerQuittiertBis, marke >= bericht.zeit { return false }
        return true
    }
    var berichtKurz: String { letzterBericht?.kurzfassung ?? "" }
    var berichtGrund: String { letzterBericht?.meldung ?? "" }

    /// Das Update ist heruntergeladen und installiert, das Programm hat es nur noch nicht
    /// uebernommen. Ohne diesen Hinweis findet eine neue Pruefung dasselbe Update wieder und es
    /// sieht aus, als waere nichts passiert -- genau so faellt es in der Praxis auf.
    var uebernahmeOffen: Bool { letzterBericht?.ergebnis == .ausstehend }

    var uebernahmeText: String {
        if let text = eintrag.uebernahmeText, !text.istLeer { return text }
        return "Das Update ist bereits heruntergeladen und installiert. Es wird aktiv, sobald \(name) "
             + "einmal neu gestartet wurde – bis dahin meldet die Prüfung weiterhin die alte Version."
    }

    /// Diese Karte ist die App selbst, und ihr Skript hat gerade gebaut: der Helfer wartet darauf,
    /// dass die App endet.
    var istSelbstupdateNeustart: Bool {
        guard Sammelplan.istSelbst(self), let b = letzterBericht, b.ergebnis == .ausstehend else { return false }
        return Date().timeIntervalSince(b.zeit) < 5 * 60
    }

    /// "Jetzt starten und übernehmen" nur, wo es etwas zu starten gibt (nicht fuer die
    /// OpenCode-Sitzung und nicht fuer die App selbst).
    var uebernahmeStartbar: Bool { kannStarten && !Sammelplan.istSelbst(self) }

    // MARK: - Dauer und Reihenfolge

    /// Stelle in programs.json; die Reihenfolge der Katalogansicht.
    var katalogIndex = 0

    private var dauern: [Double] = []

    /// Gemessene Dauern echter Updates, aelteste zuerst (aus verlauf.jsonl).
    func dauernSetzen(_ werte: [Double]) {
        dauern = werte
        melden()
    }

    var dauerGemessen: Bool { !dauern.isEmpty }

    /// Median der letzten drei gemessenen Updates; ohne Messung die Katalog-Schaetzung, sonst ein
    /// Viertel des Zeitlimits -- grob, aber die grossen Installer stehen so am Ende, bis echte
    /// Zahlen vorliegen.
    var erwarteteDauerSekunden: Double {
        if !dauern.isEmpty {
            let letzte = dauern.suffix(3).sorted()
            return letzte[letzte.count / 2]
        }
        if let schaetzung = eintrag.dauerSchaetzungSekunden { return Double(schaetzung) }
        return Double(max(1, eintrag.zeitlimitMinuten)) * 15
    }

    var dauerText: String {
        dauerGemessen
            ? "⏱ Update zuletzt " + Protokollierung.dauerText(erwarteteDauerSekunden)
              + (dauern.count > 1 ? " (Median aus \(min(dauern.count, 3)))" : "")
            : "⏱ Update ≈ " + Protokollierung.dauerText(erwarteteDauerSekunden) + " (geschätzt)"
    }

    /// Liegt wirklich ein Wechsel der Hauptversion vor (11.x → 12.x)? Nur ein Hinweis fuer die Anzeige;
    /// das Update laeuft trotzdem mit den Sammelknoepfen.
    var istHauptversionsSprung: Bool {
        guard hatUpdate else { return false }
        func haupt(_ v: String) -> String {
            String(v.drop(while: { "<> v".contains($0) }).prefix(while: { $0.isNumber }))
        }
        // Nur "x.y…" mit kleiner Hauptzahl: Datums- und Buildnummern (2025.11.30, 20251101) sind kein Hauptversionswechsel.
        func semver(_ v: String, _ h: String) -> Bool {
            let rest = v.drop(while: { "<> v".contains($0) }).dropFirst(h.count)
            return !h.isEmpty && h.count <= 3 && rest.first == "."
        }
        let alt = haupt(installierteVersion), neu = haupt(verfuegbareVersion)
        return semver(installierteVersion, alt) && semver(verfuegbareVersion, neu) && alt != neu
    }

    /// Wird von der Fensterlogik gerufen, wenn sich die app-weite Sperre aendert.
    func sperreGeaendert() { melden() }

    private func melden() { beiAenderung?() }

    // MARK: - Zustand einlesen

    func zustandAktualisieren() {
        laeuft = Prozessdienst.laeuft(eintrag)
        imAutostart = Systemdienst.imAutostart(eintrag)
    }

    /// Frischt die Darstellung nach einem Hell/Dunkel-Wechsel auf.
    func darstellungAuffrischen() { melden() }

    // MARK: - Ausstehende Uebernahme

    /// Ein abgelegtes Update (Claude Desktop macht das) wird erst beim naechsten Start des
    /// Programms echt. Bei einem spaeteren Start der Updater-Zentrale wird es hier rueckwirkend
    /// bestaetigt -- oder als nie angekommen ausgewiesen, was sonst unbemerkt bliebe.
    /// - Parameter frisch: eine gerade gelaufene Pruefung -- wiederverwendet statt neu gefragt.
    func ausstehendesPruefen(_ frisch: PruefErgebnis? = nil) async {
        guard let aktualisierer,
              let offen = letzterBericht, offen.ergebnis == .ausstehend else { return }

        // Bestaetigt nur mit erreichtem Ziel UND echter "aktuell"-Pruefung -- eine andere
        // Aenderung des Fingerabdrucks ist kein Beweis, solange ein Update angeboten wird.
        let jetzt = await aktualisierer.fingerabdruck(eintrag)
        var pruefung = frisch
        if pruefung == nil { pruefung = await aktualisierer.pruefen(eintrag, Fortschritt { _ in }) }
        guard let pruefung else { return }
        guard let urteil = UpdateKette.stagedUrteil(offen, jetzt: jetzt, pruefung: pruefung, zeitpunkt: Date()) else { return }

        var nachtrag = UpdateBericht()
        nachtrag.zeit = Date()
        nachtrag.programmId = eintrag.id
        nachtrag.name = name
        nachtrag.art = eintrag.art
        nachtrag.ergebnis = urteil.ergebnis
        nachtrag.versionVorher = offen.versionNachher
        nachtrag.versionNachher = jetzt
        nachtrag.befehl = offen.befehl
        nachtrag.meldung = urteil.meldung
        Protokollierung.laufBeenden(&nachtrag)
        letzterBericht = nachtrag
        Diagnose.ereignis(urteil.ergebnis == .erfolgreich ? .info : .warnung, "karte", "ausstehend.urteil",
                          urteil.meldung, ["programm": eintrag.id])
    }

    /// Nimmt das rote Band von der Karte. Gemeldet bleibt der Lauf trotzdem: im Tagesprotokoll und
    /// in verlauf.jsonl steht er unveraendert, und die graue "Zuletzt:"-Zeile nennt ihn weiter.
    func fehlerQuittieren() {
        guard let bericht = letzterBericht, bericht.istFehler else { return }
        einstellungen.fuer(eintrag.id).fehlerQuittiertBis = bericht.zeit
        einstellungen.speichern()
        melden()
    }

    // MARK: - Befehle

    func protokollOeffnen() {
        Protokollierung.dateiOeffnen(letzterBericht?.protokollDatei)
    }

    /// Solange die Uebergabe laeuft, ist der Knopf gesperrt: ein Doppelklick startet eine Sitzung, nicht zwei.
    private(set) var uebergibtAnClaude = false { didSet { melden() } }

    /// Schickt den gescheiterten Lauf samt Protokoll an eine neue Claude-Code-Sitzung zum Analysieren,
    /// Beheben und Vorbeugen. `automatisch`: direkt nach dem Fehler, ohne Klick -- dann hoechstens
    /// eine Sitzung je Programm in `ClaudeUebergabe.sperrfrist`, damit nicht zwei denselben Fehler reparieren.
    func anClaudeUebergeben(automatisch: Bool = false) async {
        guard !uebergibtAnClaude, let bericht = letzterBericht, bericht.istFehler else { return }
        uebergibtAnClaude = true
        defer { uebergibtAnClaude = false }
        statusText = "Übergebe das Problem mit \(name) an Claude Code …"
        let ergebnis = automatisch
            ? await ClaudeUebergabe.automatischStarten([(eintrag, bericht)], einstellungen)
            : ClaudeUebergabe.AutoErgebnis(gestartet: true, problem: await ClaudeUebergabe.starten(eintrag, bericht))
        if !automatisch && ergebnis.problem == nil {
            // Die laufende Sitzung deckt auch eine automatische Uebergabe desselben Fehlers ab.
            einstellungen.fuer(eintrag.id).automatischUebergebenAm = Date()
            einstellungen.speichern()
        }
        if let problem = ergebnis.problem {
            statusText = problem
            beiMeldung?(problem)
        } else if ergebnis.gestartet {
            statusText = (automatisch ? "Fehler automatisch" : "Problem mit \(name)")
                + " an Claude Code übergeben – die Sitzung läuft im Terminal und beugt dem Fehler künftig vor."
        } else {
            statusText = ClaudeUebergabe.sperrHinweis
        }
    }

    /// Schickt das ganze anstehende Update als Auftrag an eine neue Claude-Code-Sitzung, statt es hier auszufuehren.
    /// Die Sitzung arbeitet ohne Nachfragen, also wird hier zuerst alles gefragt, was der normale Lauf fragen wuerde.
    /// Die app-weite Sperre bleibt belegt, solange der Launcher startet; das kann bis zu zwei Minuten dauern.
    func updateAnCliUebergeben() async {
        guard !uebergibtAnClaude, kannAnCliUebergeben else { return }

        if eintrag.istCliKritisch && !Dialoge.fragen(
            "\(name) ist CLI-kritisch und kann laufende Programmierarbeit unterbrechen:\n\n\(eintrag.cliKritischGrund ?? "")"
            + "\n\nSchließe vorher Claude Code, Codex und alle Terminalfenster. Jetzt trotzdem an eine CLI-Sitzung übergeben?",
            "CLI-Sitzungen in Gefahr") {
            return
        }

        let beendenNoetig = eintrag.beendenVorUpdate && Prozessdienst.laeuft(eintrag)
        if beendenNoetig && !Dialoge.fragen(
            "\(name) läuft gerade und muss zum Aktualisieren beendet werden. Das übernimmt die CLI-Sitzung.\n\nJetzt übergeben?",
            "Programm beenden?") {
            return
        }

        // Ohne Statuspraefix hat das Skript keine eigene Rueckfrage: dann muss die App fragen.
        let skriptFragen = eintrag.art.lowercased() == "reposkript" && (eintrag.statusPraefix ?? "").istLeer
        if skriptFragen && !Dialoge.fragen(
            "\(name) wird neu gebaut und neu gestartet.\n\nJetzt an eine CLI-Sitzung übergeben?", "\(name) aktualisieren?") {
            return
        }

        let eigen: Freigabe
        let ohneSperre = uebergabeNachAbbruch && koordination.belegt
        if ohneSperre {
            eigen = Freigabe(nil)
            // Ohne Sperre kann der Sammellauf waehrend des Launcher-Starts enden: zuerst vormerken,
            // damit nichts dieses Update erneut anbietet.
            uebergabeMerken(Date())
        } else {
            guard let erworben = erwerben(nil, "uebergabe") else { return }
            eigen = erworben
        }
        defer { eigen.freigeben() }
        uebergibtAnClaude = true
        defer { uebergibtAnClaude = false }
        statusText = "Übergebe das Update von \(name) an Claude Code …"
        let (problem, vielleicht) = await ClaudeUebergabe.updateStarten(eintrag, installiert: installierteVersion, verfuegbar: verfuegbareVersion,
                                                                        befehl: befehlsBeschreibung(), beendenZugestimmt: beendenNoetig,
                                                                        skriptZugestimmt: skriptFragen)
        // Ein stummer Launcher hat die Sitzung meist doch gestartet: ein zweiter Klick darf keine weitere starten.
        if problem == nil || vielleicht {
            uebergabeMerken(Date())
        } else if ohneSperre {
            uebergabeMerken(nil)
        }
        Diagnose.ereignis(problem == nil ? .info : .warnung, "uebergabe", "update.uebergeben",
                          problem ?? "\(name) an eine CLI-Sitzung übergeben.",
                          ["programm": eintrag.id, "ziel": verfuegbareVersion])
        if let problem {
            statusText = problem
            beiMeldung?(problem)
        } else {
            statusText = "Update von \(name) an Claude Code übergeben – die Sitzung läuft im Terminal. Danach bestätigt „Prüfen“ den neuen Stand."
        }
    }

    /// Status after a check failure was handed over automatically -- only while the card still shows the failure.
    func pruefFehlerUebergabeMelden(_ text: String) {
        guard !istBeschaeftigt, zustand == .fehler else { return }
        statusText = text
    }

    func starten() {
        if !Prozessdienst.starten(eintrag) {
            beiMeldung?("Konnte nicht gestartet werden: \(eintrag.zielPfad)")
        }
        zustandAktualisieren()
    }

    func pruefen(sammel: Laufbesitz? = nil) async {
        guard let aktualisierer else { return }
        if istBeschaeftigt { doppelt("pruefung"); return }
        guard let eigen = erwerben(sammel, "pruefung") else { return }
        defer { eigen.freigeben() }
        await lauf("pruefung") { fortschritt in
            self.statusText = "Wird geprüft …"
            self.zustand = .pruefe
            return await aktualisierer.pruefen(self.eintrag, fortschritt)
        }

        // Ein abgelegtes Update (die OpenCode-Sitzung) bestaetigt schon die Pruefung, die es
        // ankommen sieht -- nicht erst der naechste Start der App.
        if uebernahmeOffen, let frisch = letztePruefung, frisch.zustand == .aktuell {
            await ausstehendesPruefen(frisch)
        }
    }

    /// Die Antwort der gerade gelaufenen Pruefung (nil nach einem Update).
    private var letztePruefung: PruefErgebnis?

    /// Nach der Anfangspruefung: ein Lauf, der weiter aussteht, bekommt sein Urteil (gescheiterte Sitzung, sieben Tage ohne
    /// Ankunft) aus der eben gelaufenen Pruefung, statt davor ein zweites Mal alles abzufragen.
    func ausstehendesNachPruefung() async {
        guard uebernahmeOffen, let frisch = letztePruefung else { return }
        await ausstehendesPruefen(frisch)
    }

    /// Welcher Sammellauf, welche Phase und Position -- landet im Bericht.
    private var sammelKontext: SammelKontext?

    /// Übernimmt den Eintrag, wie programs.json ihn jetzt hält (Katalogdienst.frischerKatalog). VOR jeder
    /// Prüfung (CLI-Warnung, Installationsweg, Sammelplan), damit Prüfung und Lauf denselben Eintrag
    /// sehen. Nie während eines Laufs dieser Karte. Id und Art bleiben.
    func katalogAuffrischen(_ katalog: ProgrammKatalog? = nil) {
        guard !istBeschaeftigt, let katalog = katalog ?? Katalogdienst.frischerKatalog(),
              let frisch = katalog.programme.first(where: { $0.id == eintrag.id }), frisch.art == eintrag.art else { return }
        eintrag = frisch
    }

    /// Ein Klick auf der Karte. Eine riskante Karte bekommt dieselbe Warnung, die der Sammellauf
    /// durch das Zurueckhalten gibt.
    func aktualisierenGeklickt() async {
        katalogAuffrischen()
        if zustand == .nichtInstalliert { await installieren(); return }
        if eintrag.istCliKritisch && !Dialoge.fragen(
            "\(name) ist CLI-kritisch und kann laufende Programmierarbeit unterbrechen:\n\n\(eintrag.cliKritischGrund ?? "")"
            + "\n\nSchließe vorher Claude Code, Codex und alle Terminalfenster. Jetzt trotzdem aktualisieren?",
            "CLI-Sitzungen in Gefahr") {
            return
        }
        if updateUebergeben {
            // Die Sitzung kann vorzeitig geendet haben, also bleibt das moeglich -- aber nur mit Absicht.
            guard Dialoge.fragen("Dieses Update ging schon an eine CLI-Sitzung. Läuft sie noch, kämen sich beide Updates in die Quere."
                                 + "\n\nJetzt trotzdem hier aktualisieren?", "CLI-Sitzung läuft") else { return }
            uebergabeMerken(nil)
        }
        let vorher = letzterBericht?.zeit
        await aktualisieren()
        // Ein Klick auf die eigene Karte: der Lauf ist jetzt ganz geschrieben (Bericht, Karte), also
        // beendet sich die App, und der Helfer des Skripts spielt die neue Fassung ein. Im
        // Sammellauf erledigt das der Sammellauf nach seiner eigenen Protokollzeile.
        if letzterBericht?.zeit != vorher && istSelbstupdateNeustart { await Self.appBeenden() }
    }

    /// Franks Knopf „Manuell starten“ (Gruppe „Eigene Werkzeuge“): derselbe Lauf wie „Aktualisieren“ (Warnungen, Kette,
    /// Bericht, Ausstehend, Nachpruefung), nur ohne die Abkuerzung „bereits aktuell“ und mit `Laufart.manuell`: Die
    /// Sitzungskarten und die Jarvis-Verteilung (Portierungspruefung sofort statt im 7-Tage-Rhythmus) bekommen `--manuell`,
    /// die Repo-Skripte laufen ihren normalen Weg (nie Force).
    func manuellStarten() async {
        katalogAuffrischen()
        guard kannManuellStarten,
              Dialoge.fragen("\(name) jetzt manuell starten – unabhängig vom Zeitplan?\n\n\(eintrag.beschreibung)",
                             "\(name) manuell starten?") else { return }
        await Laufart.$manuell.withValue(true) { await aktualisierenGeklickt() }
    }

    /// Wann die Installation zuletzt an eine Claude-Code-Sitzung ging: ein zweiter Klick fragt dann nach.
    private var installationUebergebenAm: Date?

    /// Der Knopf einer Karte, deren Programm die Pruefung nicht fand (Windows 1.3.106-1.3.111). Nur auf
    /// diesen Klick, nie im Sammellauf oder aus der Ferne: Homebrew und npm installieren hier, Repo-Skripte
    /// und Spezial-Karten ueber ihr Update, der Rest geht an eine Claude-Code-Sitzung. Bestaetigt wird
    /// danach mit einer echten Pruefung, nicht mit dem Exit-Code des Installers.
    func installieren() async {
        guard let aktualisierer else { return }
        if istBeschaeftigt { doppelt("installation"); return }
        katalogAuffrischen()
        let weg = Installation.weg(eintrag)

        // Ein Installer kann laufende Sitzungen beenden wie ein Update (Node.js, Git, iTerm2 …).
        if eintrag.istCliKritisch && !Dialoge.fragen(
            "\(name) ist CLI-kritisch und kann laufende Programmierarbeit unterbrechen:\n\n\(eintrag.cliKritischGrund ?? "")"
            + "\n\nSchließe vorher Claude Code, Codex und alle Terminalfenster. Jetzt trotzdem installieren?",
            "CLI-Sitzungen in Gefahr") {
            return
        }

        switch weg {
        case .updateWeg:
            await aktualisieren()
            return
        case .cliSitzung:
            guard !uebergibtAnClaude else { return }
            let schonUebergeben = installationUebergebenAm.map { Date().timeIntervalSince($0) < OpenCodeSitzungAktualisierer.sperrzeit } ?? false
            let frage = schonUebergeben
                ? "Die Installation von \(name) ging schon an eine Claude-Code-Sitzung. Läuft sie noch, kämen sich beide in die Quere."
                  + "\n\nTrotzdem eine weitere Sitzung starten?"
                : "\(name) ist nicht installiert, und die Updater-Zentrale hat dafür keinen eigenen Installationsweg."
                  + "\n\nEine neue Claude-Code-Sitzung installieren lassen?"
            guard Dialoge.fragen(frage, "\(name) installieren?"), let eigen = erwerben(nil, "installation") else { return }
            defer { eigen.freigeben() }
            uebergibtAnClaude = true
            defer { uebergibtAnClaude = false }
            statusText = "Übergebe die Installation von \(name) an Claude Code …"
            let (problem, vielleicht) = await ClaudeUebergabe.installationStarten(eintrag)
            // Ein stummer Launcher hat die Sitzung meist doch gestartet.
            if problem == nil || vielleicht { installationUebergebenAm = Date() }
            Diagnose.ereignis(problem == nil ? .info : .warnung, "uebergabe", "installation.uebergeben",
                              problem ?? "Installation von \(name) an eine CLI-Sitzung übergeben.", ["programm": eintrag.id])
            statusText = problem ?? "Installation von \(name) an Claude Code übergeben – die Sitzung läuft im Terminal. Danach bestätigt „Prüfen“ den neuen Stand."
            return
        case .brew, .npm, .manifest, .befehl:
            break
        }

        guard Dialoge.fragen("\(name) ist auf diesem Mac nicht installiert.\n\nJetzt installieren?\n\n" + Installation.beschreibung(eintrag),
                             "\(name) installieren?"),
              let eigen = erwerben(nil, "installation") else { return }
        defer { eigen.freigeben() }
        let eintrag = self.eintrag, name = self.name
        await lauf("installation") { fortschritt in
            self.statusText = "Wird installiert …"
            self.zustand = .pruefe
            Protokollierung.schreiben(eintrag.id, "===== Installation \(name): " + Installation.beschreibung(eintrag))
            let ergebnis = await Installation.ausfuehren(eintrag, fortschritt)
            // Ein Fehlschlag laesst die Karte bei "nicht installiert": der Knopf bietet die Installation wieder an.
            if ergebnis.zustand == .fehler {
                var e = ergebnis
                e.zustand = .nichtInstalliert
                return e
            }
            fortschritt.berichte("Prüft, ob \(name) jetzt gefunden wird …")
            var neu = await aktualisierer.pruefen(eintrag, fortschritt)
            neu.meldung = neu.zustand == .nichtInstalliert
                ? "Der Installer meldete Erfolg, aber \(name) wird noch nicht gefunden (evtl. anderer Pfad als im Katalog). " + neu.meldung
                : "Installiert. " + neu.meldung
            Diagnose.ereignis(neu.zustand == .nichtInstalliert ? .warnung : .info, "karte", "installation.ergebnis", neu.meldung,
                              ["programm": eintrag.id, "version": neu.installierteVersion])
            return neu
        }
    }

    /// Ein Update im Sammellauf, innerhalb seines exklusiven Besitzes.
    /// - Returns: nur ein Bericht, den DIESER Lauf geschrieben hat; nil sonst.
    func aktualisierenImSammel(_ besitz: Laufbesitz, _ kontext: SammelKontext) async -> UpdateBericht? {
        sammelKontext = kontext
        defer { sammelKontext = nil }
        let vorher = letzterBericht?.zeit
        await aktualisieren(sammel: besitz)
        return letzterBericht?.zeit != vorher ? letzterBericht : nil
    }

    /// Beendet die App nach einem kurzen Moment, damit wartende Anzeige- und Protokollzeilen noch
    /// laufen. Der Helfer sieht den Prozess gehen und uebernimmt.
    static func appBeenden() async {
        Diagnose.ereignis(.info, "selbstupdate", "selbstupdate.beenden", "Selbst-Update: die App beendet sich für den Helfer.")
        try? await Task.sleep(nanoseconds: 500_000_000)
        NSApp.terminate(nil)
    }

    /// Ein Klick = eine begrenzte Update-Kette (siehe UpdateKette), innerhalb des Besitzes.
    /// Genau ein Protokollkopf und ein -fuss; der Bericht entsteht erst aus dem ENDURTEIL.
    func aktualisieren(sammel: Laufbesitz? = nil) async {
        guard let aktualisierer else { return }
        // Schon beschaeftigt: der Lauf wuerde verworfen -- aber erst, nachdem der Benutzer dem
        // Beenden zugestimmt hat. Deshalb wird der Besitz VOR dieser Frage genommen.
        if istBeschaeftigt { doppelt("update"); return }
        guard let eigen = erwerben(sammel, "update") else { return }
        defer { eigen.freigeben() }

        await lauf("update") { fortschritt in
            let uhr = Date()
            let kontext = self.sammelKontext
            let marke = AbbruchMarke.aktuell
            let angebotVorher = self.verfuegbareVersion
            let pfadVorLauf = self.eintrag.zielPfad
            let kette = UpdateKette(aktualisierer, self.eintrag, fortschritt) { self.statusText = $0 }
            if Laufart.frischerKatalog && self.eintrag.art.lowercased() == "brew" {
                self.statusText = "Homebrew-Katalog wird aufgefrischt …"
                let frisch = await Kommandozeile.ausfuehren(Pfade.brew, ["update", "--quiet"], zeitlimit: 300)
                if frisch.abgelaufen || frisch.exitCode != 0 {
                    fortschritt.berichte("⚠ brew update ist gescheitert – geprüft wird gegen den vorhandenen Katalog.")
                }
            }
            let (vorher, vorPruefung) = await kette.vorpruefen()
            Protokollierung.laufBeginnen(self.eintrag, befehl: self.befehlsBeschreibung(),
                                         fingerabdruckVorher: vorher)

            // Manueller Start: auch eine „aktuelle“ Karte laeuft (der Anbieter entscheidet selbst, ob es etwas zu tun gibt).
            var urteil = (Laufart.manuell ? nil : UpdateKette.bereitsAktuell(vorher, vorPruefung))
                ?? UpdateKette.formelNichtInstalliert(self.eintrag, vorher, vorPruefung)
                ?? UpdateKette.caskOhneAngebot(self.eintrag, vorher, vorPruefung)
            var liefVorher = false
            var vomUpdateGeschlossen = false

            // Schon in der Vorpruefung abgebrochen: keine Frage und kein Beenden mehr.
            if urteil == nil && marke?.istAbgebrochen == true {
                urteil = KettenUrteil(ergebnis: .abgebrochen, meldung: "Abgebrochen.",
                                      fingerabdruckVorher: vorher, fingerabdruckNachher: vorher,
                                      fuerKarte: vorPruefung, updateAufrufe: 0, updateLiefDurch: false)
            }

            if urteil == nil {
                liefVorher = Prozessdienst.laeuft(self.eintrag)

                // Installer haengen still, solange das Programm laeuft -- deshalb gehen die Helfer
                // mit herunter, aber erst nach Zustimmung und nur einmal je Kette.
                if self.eintrag.beendenVorUpdate && liefVorher {
                    let laufende = Prozessdienst.laufende(self.eintrag).count
                    let frage = "\(self.name) läuft gerade (\(laufende) Prozess(e) einschließlich Helferprogramme).\n\n"
                              + "Zum Aktualisieren muss das Programm beendet werden."
                              + (self.eintrag.neuStartenNachUpdate ? " Danach wird es automatisch neu gestartet." : "")
                              + "\n\nJetzt beenden und aktualisieren?"

                    var karte = vorPruefung
                    if !Dialoge.fragen(frage, "Programm beenden?") {
                        karte.zustand = .abgebrochen
                        urteil = KettenUrteil(ergebnis: .abgebrochen, meldung: "Abgebrochen – das Programm läuft weiter.",
                                              fingerabdruckVorher: vorher, fingerabdruckNachher: vorher,
                                              fuerKarte: karte, updateAufrufe: 0, updateLiefDurch: false)
                    } else if let problem = await aktualisierer.vorbereiten(self.eintrag, fortschritt) {
                        // Download hing oder scheiterte: das Programm bleibt offen, statt umsonst zu schliessen.
                        karte.zustand = .fehler
                        urteil = KettenUrteil(ergebnis: .fehlgeschlagen, meldung: problem,
                                              fingerabdruckVorher: vorher, fingerabdruckNachher: vorher,
                                              fuerKarte: karte, updateAufrufe: 0, updateLiefDurch: false)
                    } else if marke?.istAbgebrochen == true {
                        // Waehrend des Vorab-Downloads abgebrochen: das Programm bleibt offen.
                        urteil = KettenUrteil(ergebnis: .abgebrochen, meldung: "Abgebrochen.",
                                              fingerabdruckVorher: vorher, fingerabdruckNachher: vorher,
                                              fuerKarte: karte, updateAufrufe: 0, updateLiefDurch: false)
                    } else {
                        self.statusText = "Beendet das Programm …"
                        fortschritt.berichte("Beende " + self.eintrag.alleProzesse.joined(separator: ", ")
                                             + (self.eintrag.alleProzesse.isEmpty ? self.name : ""))
                        let beendet = await Prozessdienst.beenden(self.eintrag)
                        if let problem = beendet.problem { fortschritt.berichte(problem) }
                        vomUpdateGeschlossen = beendet.erfolgreich
                        if !beendet.erfolgreich {
                            karte.zustand = .fehler
                            urteil = KettenUrteil(ergebnis: .fehlgeschlagen,
                                                  meldung: "\(self.name) ließ sich nicht vollständig beenden – das Update wurde nicht gestartet. "
                                                         + (beendet.problem ?? ""),
                                                  fingerabdruckVorher: vorher, fingerabdruckNachher: vorher,
                                                  fuerKarte: karte, updateAufrufe: 0, updateLiefDurch: false)
                        }
                    }
                }

                if urteil == nil { urteil = await kette.ausfuehren(vorher, vorPruefung) }
            }
            var ende = urteil!

            // Die eine Stelle, die einen Abbruch beurteilt: Die Anbieter sehen darin ein abgelaufenes Kommando
            // und melden einen Fehler. Nur was das Update wirklich erreicht hat, bleibt stehen; der Stand wird nachgelesen.
            let nutzerAbbruch = marke?.istAbgebrochen == true
                && (ende.ergebnis == .fehlgeschlagen || ende.ergebnis == .nichtVerifiziert || ende.ergebnis == .abgebrochen)
            if nutzerAbbruch {
                ende = await self.nachAbbruch(ende, vorher: vorher, vorPruefung: vorPruefung,
                                              angebotVorher: angebotVorher, fortschritt)
            }

            // Ein abgebrochenes oder gescheitertes Update kann die App halb ersetzt zuruecklassen
            // (alte geloescht, neue nicht fertig verschoben). Das muss als eigener Befund sichtbar werden.
            // Auch bei einer schon vorher kaputten App: der Hinweis zum Neuinstallieren bleibt dann stehen.
            var programmFehlt = false
            if ende.ergebnis != .erfolgreich, let fehlt = Programmpruefung.vollstaendig(self.eintrag, pfadVorLauf: pfadVorLauf) {
                programmFehlt = true
                fortschritt.berichte("⚠ " + fehlt)
                ende.ergebnis = .fehlgeschlagen
                ende.meldung = fehlt + " Vorheriger Befund: " + ende.meldung
                ende.fuerKarte.zustand = .fehler
                ende.updateLiefDurch = false
            }

            // Einmal neu starten, nach der ganzen Kette -- nie zwischen Durchlaeufen, wo ein
            // laufendes Ziel den naechsten Installer blockieren wuerde.
            // Auch nach einem Abbruch, wenn dieses Update das Programm geschlossen hat: es soll nicht zu bleiben.
            if self.eintrag.neuStartenNachUpdate && liefVorher
                && (ende.updateLiefDurch || (nutzerAbbruch && vomUpdateGeschlossen && !Prozessdienst.laeuft(self.eintrag))) {
                fortschritt.berichte("Startet \(self.name) neu.")
                Prozessdienst.starten(self.eintrag)
            }

            var bericht = UpdateBericht()
            bericht.programmId = self.eintrag.id
            bericht.name = self.name
            bericht.art = self.eintrag.art
            bericht.ergebnis = ende.ergebnis
            bericht.meldung = ende.meldung
            bericht.versionVorher = ende.fingerabdruckVorher
            bericht.versionNachher = ende.fingerabdruckNachher
            bericht.ausstehendeVersion = ende.ausstehendeVersion
            bericht.befehl = self.befehlsBeschreibung()
            bericht.exitCode = ende.ergebnis == .fehlgeschlagen || ende.ergebnis == .nichtVerifiziert ? 1 : 0
            let dauer = Date().timeIntervalSince(uhr)
            bericht.dauerSekunden = (dauer * 10).rounded() / 10
            bericht.arbeitSekunden = ende.arbeitSekunden
            bericht.updateAufrufe = ende.updateAufrufe
            // Nach einem Abbruch geht nur ein unvollstaendig hinterlassenes Programm von selbst an eine Sitzung.
            bericht.ohneAutoUebergabe = nutzerAbbruch && !programmFehlt
            bericht.sammelId = kontext?.id
            bericht.sammelPhase = kontext?.phase
            bericht.sammelPosition = kontext?.position

            fortschritt.berichte(Self.abschlussZeile(bericht) + "  (Dauer " + Protokollierung.dauerText(dauer) + ")")
            Protokollierung.laufBeenden(&bericht)
            self.letzterBericht = bericht
            // Im Sammellauf uebergibt der Sammellauf, sobald kein CLI-kritischer Schritt mehr aussteht.
            if kontext == nil && ClaudeUebergabe.automatischRelevant(bericht) {
                Task { await self.anClaudeUebergeben(automatisch: true) }
            }
            if bericht.ergebnis == .erfolgreich || bericht.ergebnis == .ausstehend,
               let messwert = Protokollierung.messwert(bericht) {
                self.dauernSetzen(self.dauern + [messwert])
            }
            // Manueller Start ohne offenes Update, bei dem nichts zu tun war oder Frank „Nein“ sagte: Die Karte bleibt beim Befund
            // der Vorpruefung. Als „abgebrochen“ boete die Update-Zentrale sonst ein gescheitertes Update an, das es nie gab.
            if Laufart.manuell && !nutzerAbbruch && ende.ergebnis == .abgebrochen && vorPruefung.zustand == .aktuell {
                return vorPruefung
            }
            return ende.fuerKarte
        }
    }

    // MARK: - Sperre

    /// Ein Sammellauf reicht seinen Besitz herunter; ein Klick muss seinen eigenen erwerben.
    /// Wer dieses Rennen verliert, startet nichts.
    /// - Returns: ein Objekt zum Freigeben (beim Sammelbesitz ein leerer Platzhalter), oder nil.
    private func erwerben(_ sammel: Laufbesitz?, _ art: String) -> Freigabe? {
        if let sammel {
            if koordination.istAktiverSammelbesitz(sammel) { return Freigabe(nil) }
            abgewiesen(art, "Sammelbesitz ungültig oder nicht mehr aktiv.")
            return nil
        }
        if let eigen = koordination.einzelBeginnen() { return Freigabe(eigen) }
        abgewiesen(art, "Es läuft bereits ein anderer Vorgang.")
        return nil
    }

    /// Kapselt "nur freigeben, was man selbst erworben hat".
    @MainActor final class Freigabe {
        private let besitz: Laufbesitz?
        init(_ besitz: Laufbesitz?) { self.besitz = besitz }
        func freigeben() { besitz?.freigeben() }
    }

    private func abgewiesen(_ art: String, _ grund: String) {
        statusText = Self.belegtText
        Diagnose.ereignis(.warnung, "karte", "start.abgewiesen", "\(art) für \(name) abgewiesen: \(grund)",
                          ["programm": eintrag.id, "art": art])
    }

    private func doppelt(_ art: String) {
        Diagnose.ereignis(.warnung, "karte", "start.doppelt", "\(art) für \(name) ignoriert: die Karte arbeitet bereits.",
                          ["programm": eintrag.id, "art": art])
    }

    private static func beschreibe(_ fingerabdruck: String) -> String {
        fingerabdruck.istLeer ? "(unbekannt)" : fingerabdruck
    }

    private static func abschlussZeile(_ bericht: UpdateBericht) -> String {
        switch bericht.ergebnis {
        case .erfolgreich, .bereitsAktuell: return "✔ " + bericht.meldung
        case .ausstehend: return "⏳ " + bericht.meldung
        case .abgebrochen: return "– " + bericht.meldung
        default: return "✘ " + bericht.meldung
        }
    }

    /// Verstaendliche Beschreibung dessen, was diese Karte wirklich ausfuehrt -- fuer den
    /// Protokollkopf.
    private func befehlsBeschreibung() -> String {
        switch eintrag.art {
        case "brew":
            if let formel = eintrag.formel, !formel.istLeer { return "brew upgrade " + formel }
            if let installer = eintrag.updateArgumente, !installer.istLeer {
                return "brew fetch --cask " + (eintrag.cask ?? "?") + " + Installer " + installer
            }
            return "brew install --cask --force " + (eintrag.cask ?? "?")
        case "cli":
            return Pfade.aufloesen(CliAktualisierer.updateExe(eintrag)) + " " + (eintrag.updateArgumente ?? "update")
        case "reposkript":
            return "bash " + (eintrag.skript ?? "") + " " + (eintrag.skriptArgumente ?? "")
        case "opencodesitzung":
            return OpenCodeSitzungAktualisierer.befehlsbeschreibung
        case "kimodelle":
            return KiModelleAktualisierer.befehlsbeschreibung
        case "flaschenhals":
            return FlaschenhalsAktualisierer.befehlsbeschreibung
        case "uzoptimierer":
            return UzOptimiererAktualisierer.befehlsbeschreibung
        case "uzportierer":
            return UzPortiererAktualisierer.befehlsbeschreibung
        case "jarvisverteilung":
            return "python3 Werkzeuge/jarvis-verteilung/jarvis_verteilung.py installieren"
        default:
            return eintrag.art
        }
    }

    // MARK: - Abbruch

    /// Was ein abgebrochenes Update wirklich hinterlassen hat, ohne die gesetzte Marke gelesen: Ein schon
    /// fertiger Installer zaehlt als erledigt, und die Karte zeigt das Angebot der Pruefung statt des Abbruchs.
    private func nachAbbruch(_ bisher: KettenUrteil, vorher: String, vorPruefung: PruefErgebnis,
                             angebotVorher: String, _ fortschritt: Fortschritt) async -> KettenUrteil {
        guard let aktualisierer else { return bisher }
        statusText = "Abgebrochen – prüft den Stand …"
        let eintrag = self.eintrag
        // Ohne Marke: mit ihr startete kein Lese-Kommando mehr.
        let (stand, jetzt) = await AbbruchMarke.$aktuell.withValue(nil) { () async -> (String, PruefErgebnis) in
            let gelesen = await aktualisierer.fingerabdruck(eintrag)
            let pruefung = await aktualisierer.pruefen(eintrag, fortschritt)
            return (gelesen, pruefung)
        }

        var urteil = bisher
        urteil.fingerabdruckNachher = stand.istLeer ? "(nicht lesbar)" : stand
        var karte = jetzt
        if jetzt.zustand == .aktuell {
            let bewegt = !stand.istLeer && !vorher.istLeer && stand != vorher
            urteil.ergebnis = bewegt ? .erfolgreich : .bereitsAktuell
            urteil.meldung = bewegt ? "Das Update war beim Abbruch schon durch: \(vorher) → \(stand)"
                                    : "Abgebrochen, die Prüfung meldet aber den aktuellen Stand."
            urteil.updateLiefDurch = bewegt
            karte.meldung = "Auf dem neuesten Stand."
        } else {
            let angebot = [jetzt.verfuegbareVersion, vorPruefung.verfuegbareVersion, angebotVorher]
                .first { !$0.istLeer } ?? ""
            urteil.ergebnis = .abgebrochen
            urteil.meldung = "Vom Nutzer abgebrochen."
            urteil.updateLiefDurch = false
            karte.zustand = angebot.istLeer ? .abgebrochen : .updateVerfuegbar
            karte.verfuegbareVersion = angebot
            karte.meldung = "Abgebrochen – das Update ist weiter offen."
        }
        urteil.fuerKarte = karte
        return urteil
    }

    // MARK: - Lauf-Rahmen

    /// Jede Pruefung und jedes Update jeder Karte laeuft hier durch: ein Diagnose-Vorgang mit
    /// Beginn, Ende, Dauer und Urteil.
    private func lauf(_ art: String, _ arbeit: @escaping (Fortschritt) async -> PruefErgebnis) async {
        if istBeschaeftigt { doppelt(art); return }
        istBeschaeftigt = true
        let vorgang = Diagnose.vorgangBeginnen(art, eintrag.id, "\(art) \(name)")

        let id = eintrag.id
        let fortschritt = Fortschritt { [weak self] zeile in
            Protokollierung.schreiben(id, zeile)
            Task { @MainActor in
                guard let self else { return }
                self.protokollAnhaengen(zeile.trimmed)
                self.melden()
            }
        }

        letztePruefung = nil
        let marke = (art == "update" || art == "installation") ? AbbruchMarke() : nil
        if art == "update" || art == "installation" { vomNutzerAbgebrochen = false }
        abbruchMarke = marke
        let ergebnis = await AbbruchMarke.$aktuell.withValue(marke) { await arbeit(fortschritt) }
        abbruchMarke = nil
        if art == "pruefung" { letztePruefung = ergebnis }

        zustand = ergebnis.zustand
        if !ergebnis.installierteVersion.istLeer { installierteVersion = ergebnis.installierteVersion }
        verfuegbareVersion = ergebnis.verfuegbareVersion
        statusText = ergebnis.meldung.istLeer ? aktionsText : ergebnis.meldung
        let schwere: Schwere
        switch ergebnis.zustand {
        case .fehler: schwere = .fehler
        case .unbekannt, .abgebrochen: schwere = .warnung
        default: schwere = .info
        }
        vorgang.beenden("\(ergebnis.zustand)", ergebnis.meldung, schwere)

        // Eine Pruefung wird gemerkt (nur klare Antworten); nach einem Update ist sie hinfaellig.
        if art == "pruefung" {
            Pruefstand.merken(eintrag.id, ergebnis)
        } else {
            Pruefstand.vergessen(eintrag.id)
        }

        istBeschaeftigt = false
        zustandAktualisieren()
        melden()

        // A failed check (including a query exception, which ends as a failure) goes to Claude Code, collected;
        // a check without a failure drops a queued one.
        if art == "pruefung" {
            if ergebnis.zustand == .fehler {
                beiPruefFehler?(eintrag, ergebnis, protokollPuffer)
            } else {
                beiPruefOhneFehler?(eintrag.id)
            }
        }
    }

    private func protokollAnhaengen(_ text: String) {
        protokollPuffer += text + "\n"
        if protokollPuffer.count > Self.maxProtokollZeichen {
            protokollPuffer = "…[ältere Zeilen gekürzt]…\n" + String(protokollPuffer.suffix(Self.maxProtokollZeichen))
        }
    }
}

/// Welcher Sammellauf, welche Phase und Position ein Update hatte -- steht in seinem Bericht.
struct SammelKontext {
    let id: String
    let phase: Int
    let position: Int
}
