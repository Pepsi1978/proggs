import AppKit

/// Fensterlogik. 1:1-Port von ViewModels/HauptViewModel.cs.
///
/// Nicht portiert (kein macOS-Gegenstueck, siehe PORTING.md): `ImmerAlsAdmin`,
/// `AlsAdminNeuStarten`, `IstErhoeht`, `RechteText` -- macOS kennt keine Rechte-Erhoehung fuer
/// Programme, und Homebrew verweigert den Betrieb als root sogar ausdruecklich.
@MainActor
final class HauptViewModel {

    private let einstellungen = Einstellungen.laden()

    /// App-weit: hoechstens ein externer Vorgang (Pruefung, Update, Sammellauf) zur Zeit.
    private let koordination = Laufkoordination()

    /// Alle bekannten Mechanismen, ueber das Katalogfeld "art" erreichbar. Ein neues Programm ist
    /// ein JSON-Eintrag; nur ein wirklich neuer Mechanismus braucht hier einen Eintrag.
    private let aktualisierer: [String: Aktualisierer] = [
        "brew": BrewAktualisierer(),
        "cli": CliAktualisierer(),
        "reposkript": RepoSkriptAktualisierer(),
        "opencodesitzung": OpenCodeSitzungAktualisierer(),
        "jarvisverteilung": JarvisVerteilungAktualisierer(),
        "kimodelle": KiModelleAktualisierer(),
        "flaschenhals": FlaschenhalsAktualisierer(),
        "uzoptimierer": UzOptimiererAktualisierer(),
        "uzportierer": UzPortiererAktualisierer()
    ]

    /// Wird nach jeder Aenderung gefeuert, die das Fenster neu zeichnen muss.
    var beiAenderung: (() -> Void)?
    /// Wird gefeuert, wenn die Kartenliste ausgetauscht wurde (Katalog neu geladen).
    var beiListenWechsel: (() -> Void)?

    private(set) var programme: [ProgrammViewModel] = []

    var ausgewaehltesProgramm: ProgrammViewModel? {
        didSet { beiAenderung?() }
    }

    private(set) var kopfStatus = "Bereit." { didSet { beiAenderung?() } }
    private(set) var laeuftSammelvorgang = false { didSet { beiAenderung?() } }

    /// Collects failed checks and, 20 s after the last new failure and outside any batch operation, starts
    /// ONE Claude Code session for all of them. Cards are looked up by id because "Neu laden" replaces
    /// the card objects.
    private lazy var pruefFehler = PruefFehlerUebergabe(
        einstellungen: einstellungen,
        sammelLaeuft: { [weak self] in self?.laeuftSammelvorgang ?? false },
        karteMelden: { [weak self] id, text in
            self?.programme.first { $0.eintrag.id == id }?.pruefFehlerUebergabeMelden(text)
        },
        protokollLesen: { [weak self] id in self?.programme.first { $0.eintrag.id == id }?.protokoll },
        karteHatFehler: { [weak self] id in
            self?.programme.first { $0.eintrag.id == id }.map { !$0.istBeschaeftigt && $0.zustand == .fehler }
        },
        neuPruefen: { [weak self] id in
            // Wait for the coordination (30 min at most): a refused start would lose the failure.
            for _ in 0..<900 {
                guard let self else { return false }
                if !self.belegt { break }
                try? await Task.sleep(nanoseconds: 2_000_000_000)
            }
            guard let self, !self.belegt, let karte = self.programme.first(where: { $0.eintrag.id == id }) else { return false }
            await karte.pruefen()
            return true
        })

    /// Zweite Fusszeile waehrend eines Sammellaufs: was gerade laeuft, an welcher Position, seit wann.
    private(set) var laufDetail = "" { didSet { beiAenderung?() } }

    /// Wie weit Sammelpruefung bzw. Sammellauf sind: x von n fertig (Fortschrittsbalken der Fusszeile).
    private(set) var fortschrittFertig = 0
    private(set) var fortschrittGesamt = 1
    private(set) var katalogFehler: String? { didSet { beiAenderung?() } }

    /// Was den Besitz gerade haelt: "pruefung" oder "installation" (fuer die Fernsteuerung aus Jarvis), sonst nil.
    private(set) var laufArt: String?
    /// Ende der letzten vollstaendigen Pruefung aller Programme.
    private(set) var pruefungEnde: Date?
    /// Die Anfangspruefung (samt Fortsetzung nach einem Selbst-Update) ist durch.
    private(set) var erstePruefungFertig = false
    var belegt: Bool { koordination.belegt }
    /// Der Rest eines Sammellaufs wartet auf seine Fortsetzung nach dem Selbst-Update (hoechstens 30 Minuten gueltig). Steht in
    /// stand.json: Zwischen Neustart und Startpruefung saehe eine CLI-Sitzung sonst eine ruhende Zentrale und baute sie neu.
    var fortsetzungOffen: Bool {
        einstellungen.sammelFortsetzen.map { Date().timeIntervalSince($0.zeit) <= Self.fortsetzungsFrist } ?? false
    }
    private static let fortsetzungsFrist: TimeInterval = 30 * 60
    var fortschritt: (fertig: Int, gesamt: Int) { (fortschrittFertig, fortschrittGesamt) }

    init() {
        hellModusIntern = einstellungen.hellModus
        Darstellung.anwenden(hellModusIntern)
        koordination.beiAenderung.append { [weak self] in
            guard let self else { return }
            for programm in self.programme { programm.sperreGeaendert() }
            self.beiAenderung?()
        }
        katalogLaden()
    }

    // MARK: - Gruppierung

    /// Die Karten nach Gruppe gebuendelt, die Gruppen in der Reihenfolge des Katalogs. Innerhalb
    /// jeder Gruppe: Katalogreihenfolge, oder -- mit "⏱ nach Dauer" -- das kuerzeste erwartete
    /// Update zuerst. Ersetzt die CollectionViewSource-Gruppierung und -Sortierung aus WPF.
    var gruppen: [(name: String, programme: [ProgrammViewModel])] {
        var reihenfolge: [String] = []
        var inhalt: [String: [ProgrammViewModel]] = [:]
        for programm in programme {
            if inhalt[programm.gruppe] == nil {
                inhalt[programm.gruppe] = []
                reihenfolge.append(programm.gruppe)
            }
            inhalt[programm.gruppe]?.append(programm)
        }
        return reihenfolge.map { name in
            var liste = inhalt[name] ?? []
            if nachDauerSortieren {
                liste.sort { a, b in
                    a.erwarteteDauerSekunden != b.erwarteteDauerSekunden
                        ? a.erwarteteDauerSekunden < b.erwarteteDauerSekunden
                        : a.katalogIndex < b.katalogIndex
                }
            }
            return (name, liste)
        }
    }

    // MARK: - Sortierung

    /// Innerhalb jeder Gruppe: Katalogreihenfolge, oder das kuerzeste erwartete Update zuerst.
    var nachDauerSortieren: Bool {
        get { einstellungen.nachDauerSortieren }
        set {
            guard einstellungen.nachDauerSortieren != newValue else { return }
            einstellungen.nachDauerSortieren = newValue
            einstellungen.speichern()
            sortierungAnwenden()
        }
    }

    /// Ordnet die Karten neu -- nur, wenn gerade nichts laeuft; sonst nach dem Lauf.
    private func sortierungAnwenden() {
        guard !laeuftSammelvorgang else { return }
        beiListenWechsel?()
        beiAenderung?()
    }

    // MARK: - Darstellung

    private var hellModusIntern: Bool

    /// Hell oder dunkel; die Wahl wird in settings.json gemerkt.
    var hellModus: Bool {
        get { hellModusIntern }
        set {
            guard hellModusIntern != newValue else { return }
            hellModusIntern = newValue

            Darstellung.anwenden(newValue)
            einstellungen.hellModus = newValue
            einstellungen.speichern()

            for programm in programme { programm.darstellungAuffrischen() }
            beiAenderung?()
        }
    }

    var darstellungsText: String { hellModus ? "Heller Modus" : "Dunkler Modus" }

    // MARK: - Terminal

    private(set) var terminalAusgabe = "" { didSet { beiAenderung?() } }
    private(set) var terminalLaeuft = false { didSet { beiAenderung?() } }

    /// Kurz gehalten: daneben stehen noch zwei Schaltflaechen, und die rechte Spalte ist schmal.
    var terminalKopf: String { "Terminal · zsh" }

    func befehlAusfuehren(_ eingabe: String) async {
        let befehl = eingabe.trimmed
        guard !befehl.isEmpty, !terminalLaeuft else { return }

        terminalLaeuft = true
        terminalAusgabe += (terminalAusgabe.isEmpty ? "" : "\n\n") + "$ " + befehl + "\n"

        let vorgang = Diagnose.vorgangBeginnen("terminal", nil, "Terminalbefehl: " + String(befehl.prefix(300)))
        let ausgabe = await Terminal.ausfuehren(befehl, arbeitsverzeichnis: Terminal.arbeitsverzeichnis)
        vorgang.beenden("abgeschlossen")
        terminalAusgabe += ausgabe
        terminalLaeuft = false
    }

    func terminalLeeren() { terminalAusgabe = "" }

    func terminalFensterOeffnen() {
        if !Terminal.fensterOeffnen() {
            Dialoge.hinweis("Es ließ sich kein Terminalfenster öffnen.")
        }
    }

    // MARK: - Kopf- und Fusszeile

    var anwendungsVersion: String {
        let info = Bundle.main.infoDictionary
        let version = (info?["CFBundleShortVersionString"] as? String) ?? "?"
        let stempel = info?["BuildTimestamp"] as? String
        let text = "Version " + version
        return stempel == nil ? text : text + "  ·  Build " + stempel!
    }

    var anzahlUpdates: Int { programme.filter(\.hatUpdate).count }

    /// Gruen nur, wenn jede Karte geprueft ist und weder ein Update noch ein Fehler offen steht.
    var allesAktuell: Bool {
        !programme.isEmpty && programme.allSatisfy {
            switch $0.zustand {
            case .unbekannt, .pruefe, .updateVerfuegbar, .fehler: return false
            default: return true
            }
        }
    }

    /// Beide Teilplaene aus EINEM Plan, getrennt nach dem CLI-Risiko der Karte -- nicht nach der
    /// Phase: ein Repo-Skript oder ein "zuletzt"-Eintrag mit cliRisiko hat eine andere Phase und
    /// gehoert trotzdem zum CLI-Knopf.
    /// Vor jedem Sammelplan: jede Karte übernimmt programs.json, wie es jetzt ist, einmal gelesen. Eine
    /// Reparatursitzung kann cliRisiko, nach oder die Wartezeit eines Eintrags bei laufender App geändert haben.
    private func katalogAuffrischen() {
        guard let katalog = Katalogdienst.frischerKatalog() else { return }
        for p in programme { p.katalogAuffrischen(katalog) }
    }

    private func plaeneBerechnen() -> (sicher: [Sammelplan.Schritt], cli: [Sammelplan.Schritt]) {
        let alles = Sammelplan.planen(programme.filter(\.hatUpdate))
        // Wartet ein Update auf eine offene CLI-kritische Voraussetzung ("nach": npm nach Node.js), laeuft es mit ihr im
        // CLI-Plan -- sonst kaeme etwa eine neue npm-Hauptversion vor dem passenden Node.js.
        let cliIds = Set(alles.filter { $0.programm.eintrag.istCliKritisch }.map { $0.programm.eintrag.id.lowercased() })
        func kritisch(_ s: Sammelplan.Schritt) -> Bool {
            s.programm.eintrag.istCliKritisch || s.programm.eintrag.nach.contains { cliIds.contains($0.lowercased()) }
        }
        return (alles.filter { !kritisch($0) }, alles.filter(kritisch))
    }

    /// Beschriftung des Knopfs fuer alles, was nicht CLI-kritisch ist.
    var sicherText: String {
        let n = plaeneBerechnen().sicher.count
        if n == 0 { return allesAktuell ? "✔ Alles aktuell" : "Keine unkritischen Updates" }
        return (n == 1 ? "1 Update installieren" : "\(n) Updates installieren") + "  ·  nicht CLI-kritisch"
    }

    /// Beschriftung des Knopfs fuer die CLI-kritischen Updates.
    var cliText: String {
        let n = plaeneBerechnen().cli.count
        return n == 0 ? "Keine CLI-kritischen Updates"
            : (n == 1 ? "1 CLI-kritisches Update" : "\(n) CLI-kritische Updates") + " installieren"
    }

    /// Namen hinter einem Knopf, fuer seinen Tooltip (mit Hinweis auf einen echten Hauptversionswechsel).
    func knopfListe(cli: Bool) -> String {
        let plaene = plaeneBerechnen()
        let l = cli ? plaene.cli : plaene.sicher
        guard !l.isEmpty else { return "" }
        return "\n\n" + l.map { s in
            "• " + s.programm.name + "  " + s.programm.installierteVersion + " → " + s.programm.verfuegbareVersion
                + (s.programm.istHauptversionsSprung ? "  (neue Hauptversion)" : "")
        }.joined(separator: "\n")
    }

    /// Die gefundenen Updates mit Namen fuer die Kopfzeile, getrennt wie die beiden Knoepfe.
    var updateNamen: String {
        let plaene = plaeneBerechnen()
        func namen(_ l: [Sammelplan.Schritt]) -> String {
            l.map { $0.programm.name + ($0.programm.istHauptversionsSprung ? " (neue Hauptversion)" : "") }.joined(separator: ", ")
        }
        return (plaene.cli.isEmpty ? "" : "  ·  Kritische Updates: " + namen(plaene.cli))
            + (plaene.sicher.isEmpty ? "" : "  ·  Weitere: " + namen(plaene.sicher))
    }

    var hatSichereUpdates: Bool { !plaeneBerechnen().sicher.isEmpty }
    var hatCliUpdates: Bool { !plaeneBerechnen().cli.isEmpty }

    var updateZusammenfassung: String {
        switch anzahlUpdates {
        case 0: return "Keine Updates offen"
        case 1: return "1 Update verfügbar"
        default: return "\(anzahlUpdates) Updates verfügbar"
        }
    }

    // MARK: - Katalog

    private func katalogLaden() {
        programme.removeAll()

        let (katalog, fehler) = Katalogdienst.laden()
        katalogFehler = fehler
        Diagnose.ereignis(fehler == nil ? .info : .fehler, "katalog", "katalog.geladen",
                          fehler ?? "\(katalog.programme.count) Programme geladen.",
                          ["programme": katalog.programme.map { $0.id + ":" + $0.art }.joined(separator: ",")])
        let (berichte, dauern) = Protokollierung.verlaufLesen()

        for (index, eintrag) in katalog.programme.enumerated() {
            let dienst = aktualisierer[eintrag.art.lowercased()]
            let karte = ProgrammViewModel(eintrag: eintrag, aktualisierer: dienst, einstellungen: einstellungen,
                                          koordination: koordination)
            karte.katalogIndex = index
            if let gemessen = dauern[eintrag.id] { karte.dauernSetzen(gemessen) }
            karte.beiAenderung = { [weak self] in self?.beiAenderung?() }
            karte.beiMeldung = { text in Dialoge.hinweis(text) }
            karte.beiPruefFehler = { [weak self] eintrag, ergebnis, protokoll in
                self?.pruefFehler.melden(eintrag, ergebnis, protokoll: protokoll)
            }
            karte.beiPruefOhneFehler = { [weak self] id in self?.pruefFehler.erledigt(id) }

            // Der Verlauf ueberlebt Neustarts -- jede Karte kann zeigen, wie ihr letzter Lauf ging.
            if let bericht = berichte[eintrag.id] { karte.letzterBericht = bericht }

            // Ebenso die Antwort der letzten Pruefung -- die Liste ist aussagekraeftig, bevor etwas laeuft.
            if let stand = Pruefstand.lesen(eintrag.id) { karte.standUebernehmen(stand) }

            programme.append(karte)
        }

        ausgewaehltesProgramm = programme.first
        beiListenWechsel?()
        beiAenderung?()
    }

    /// Sammelschalter und "Neu laden" gehen nur, solange gar nichts laeuft.
    var sammelMoeglich: Bool { !koordination.belegt }

    func katalogNeuLaden() {
        // Neu laden wirft die Karten weg. Eine Karte mitten im Update verschwaende samt Ergebnis,
        // und von der frischen Karte waere ein zweiter Lauf desselben Installers moeglich.
        if koordination.belegt || laeuftSammelvorgang || programme.contains(where: \.istBeschaeftigt) {
            kopfStatus = "Neu laden geht erst, wenn alle laufenden Prüfungen und Updates fertig sind."
            sammelAbgewiesen("katalog-neu-laden")
            return
        }
        katalogLaden()
        kopfStatus = "Katalog neu geladen – \(programme.count) Programme."
    }

    /// Oeffnet programs.json, damit ein neues Programm ohne Eingriff in die App dazukommen kann.
    func katalogOeffnen() {
        let datei = Pfade.katalogDatei
        guard FileManager.default.fileExists(atPath: datei) else {
            Dialoge.hinweis("Der Katalog wurde nicht gefunden: \(datei)")
            return
        }
        NSWorkspace.shared.open(URL(fileURLWithPath: datei))
    }

    /// Oeffnet den Protokollordner; dort stehen Tagesprotokolle, Diagnose und Verlauf.
    func protokolleOeffnen() { Protokollierung.ordnerOeffnen() }

    private(set) var exportLaeuft = false { didSet { beiAenderung?() } }

    /// Baut das maskierte Diagnose-ZIP abseits der Oberflaeche und zeigt es im Finder.
    func diagnoseExportieren() async {
        guard !exportLaeuft else { return }
        exportLaeuft = true
        defer { exportLaeuft = false }
        let vorgang = Diagnose.vorgangBeginnen("diagnose-export", nil, "Diagnosepaket erstellen")
        let katalog = programme.map(\.eintrag)
        let ergebnis: Result<String, Error> = await Task.detached { Result { try Diagnose.exportieren(katalog: katalog) } }.value
        switch ergebnis {
        case .success(let pfad):
            vorgang.beenden("erstellt", pfad)
            kopfStatus = "Diagnosepaket erstellt: " + pfad
            NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: pfad)])
        case .failure(let fehler):
            vorgang.beenden("Ausnahme", fehler.localizedDescription, .fehler)
            Dialoge.hinweis("Das Diagnosepaket ließ sich nicht erstellen:\n" + fehler.localizedDescription)
        }
    }

    private func sammelAbgewiesen(_ art: String) {
        Diagnose.ereignis(.warnung, "sammel", "start.abgewiesen", "\(art) abgewiesen: es läuft bereits ein Vorgang.")
    }

    func zustaendeAuffrischen() {
        Systemdienst.zwischenspeicherLeeren()
        for programm in programme { programm.zustandAktualisieren() }
        kopfStatus = "Laufende Programme und Autostart wurden neu eingelesen."
    }

    // MARK: - Sammelvorgaenge

    /// Laeuft einmal, nachdem das Fenster steht -- so ist die Liste ohne ersten Klick aussagekraeftig,
    /// und die Update-Schaltflaechen zeigen ueberall dort "Aktuell", wo nichts ansteht.
    func erstePruefung(hintergrund: Bool = false) async {
        await erstePruefungKern()
        hintergrundSicherstellen()

        // Ein vom Selbst-Update unterbrochener Sammellauf geht jetzt weiter -- nie aus dem versteckten Anmeldestart.
        if !hintergrund && einstellungen.sammelFortsetzen != nil { await sammelFortsetzen() }
        erstePruefungFertig = true
    }

    // MARK: - Pruefung nach der Anmeldung

    /// Nach der Mac-Anmeldung unsichtbar pruefen (Windows: „Prüfung beim Windows-Start“). Das Oeffnen des
    /// Fensters prueft zusaetzlich alles neu.
    var beimAnmeldenPruefen: Bool {
        get { einstellungen.hintergrundPruefung }
        set {
            guard einstellungen.hintergrundPruefung != newValue else { return }
            einstellungen.hintergrundPruefung = newValue
            einstellungen.speichern()
            if newValue {
                if let problem = Hintergrund.sicherstellen() { Dialoge.hinweis(problem) }
            } else {
                Hintergrund.entfernen()
            }
        }
    }

    private func hintergrundSicherstellen() {
        if einstellungen.hintergrundPruefung { Hintergrund.sicherstellen() }
    }

    private func erstePruefungKern() async {
        try? await Task.sleep(nanoseconds: 400_000_000)

        // Die Anfangspruefung fragt brew, git und die Werkzeuge ab wie ein Sammellauf und haelt
        // denselben exklusiven Besitz -- ein Klick waehrenddessen wartet, statt daneben zu laufen.
        guard let besitz = koordination.sammelBeginnen() else {
            kopfStatus = ProgrammViewModel.belegtText
            sammelAbgewiesen("startpruefung")
            return
        }
        defer { besitz.freigeben() }
        laufArt = "pruefung"
        defer { laufArt = nil }
        let vorgang = Diagnose.vorgangBeginnen("startpruefung", nil, "Anfangsprüfung aller Programme")
        laeuftSammelvorgang = true
        defer { laeuftSammelvorgang = false }

        // Jeder Start fragt jedes Programm neu ab: installiert, welche Version, was ist verfuegbar.
        // Eine gemerkte Antwort fuellt die Karten nur, bis die frische da ist -- sie ersetzt die
        // Pruefung nie.
        await allePruefenMitBesitz(besitz)

        // Ist ein zuvor abgelegtes Update inzwischen angekommen -- oder haengt es noch? Ein angekommenes hat die Pruefung
        // eben schon bestaetigt; das hier sind die uebrigen.
        for programm in programme { await programm.ausstehendesNachPruefung() }
        vorgang.beenden("abgeschlossen", kopfStatus)
    }

    func allePruefen() async {
        guard let besitz = koordination.sammelBeginnen() else {
            kopfStatus = "Alle prüfen geht erst, wenn der laufende Vorgang fertig ist."
            sammelAbgewiesen("sammelpruefung")
            return
        }
        defer { besitz.freigeben() }
        laufArt = "pruefung"
        defer { laufArt = nil }
        laeuftSammelvorgang = true
        defer { laeuftSammelvorgang = false }
        let vorgang = Diagnose.vorgangBeginnen("sammelpruefung", nil, "Alle prüfen")
        await allePruefenMitBesitz(besitz)
        vorgang.beenden("abgeschlossen", kopfStatus)
    }

    private func allePruefenMitBesitz(_ besitz: Laufbesitz) async {
        // Eine Momentaufnahme: die Liste darf sich unter dem Lauf nicht verschieben.
        let liste = programme

        // Erst den Homebrew-Katalog auffrischen, DANN pruefen. Ohne das liest `brew info` den
        // lokalen Tap, und der kann Tage alt sein -- die Pruefung meldete dann "Aktuell", obwohl
        // ein Cask laengst neuer ist. `winget list` unter Windows hat dieses Problem nicht, weil es
        // seine Quelle selbst aktuell haelt.
        let brewKarten = liste.map { $0.eintrag }.filter { $0.art == "brew" }
        async let brewBereit = Self.brewVorbereiten(brewKarten)

        // Die eigenen Werkzeuge werden aus ~/proggs gebaut -- also zuerst den Checkout abgleichen,
        // einmal fuer alle und bevor eine Karte daraus eine Version liest. Gleichzeitig mit brew: beide
        // warten nur auf das Netz und teilen nichts.
        var repoHinweis: String?
        kopfStatus = "Homebrew-Katalog und Repo werden aufgefrischt …"
        if liste.contains(where: { $0.eintrag.art == "reposkript" }) {
            let abgleich = await RepoAbgleich.shared.abgleichen(erzwingen: true)
            if !abgleich.gezogenOk { repoHinweis = abgleich.meldung }
        }
        let brewStand = await brewBereit

        // Alle gleichzeitig: die Pruefungen warten auf verschiedene Dinge (brew, die Registries,
        // git). Nacheinander dauerte derselbe Durchgang Minuten; jetzt bestimmt die
        // langsamste einzelne Pruefung das Tempo.
        var offen = liste.map(\.name)
        var fertig = 0
        fortschrittGesamt = max(liste.count, 1)
        func anzeigen() {
            fortschrittFertig = fertig
            kopfStatus = "Prüft … \(fertig) von \(liste.count) fertig"
                + (offen.isEmpty ? "" : " – läuft noch: " + offen.prefix(4).joined(separator: ", ")
                                        + (offen.count > 4 ? " …" : ""))
        }
        anzeigen()
        await BrewSammelstand.$aktuell.withValue(brewStand) { await withTaskGroup(of: String.self) { gruppe in
            for programm in liste {
                gruppe.addTask {
                    await programm.pruefen(sammel: besitz)
                    return await programm.name
                }
            }
            for await name in gruppe {
                if let stelle = offen.firstIndex(of: name) { offen.remove(at: stelle) }
                fertig += 1
                anzeigen()
            }
        } }

        kopfStatus = "Prüfung abgeschlossen – " + updateZusammenfassung + "."
                   + (repoHinweis.map { "  ·  " + $0 } ?? "") + updateNamen
        pruefungEnde = Date()
    }

    /// Katalog auffrischen, danach EINE Abfrage fuer alle brew-Karten (`BrewSammelstand`). nil, wenn es keine gibt.
    private nonisolated static func brewVorbereiten(_ eintraege: [ProgrammEintrag]) async -> BrewSammelstand? {
        guard !eintraege.isEmpty else { return nil }
        _ = await Kommandozeile.ausfuehren(Pfade.brew, ["update", "--quiet"], zeitlimit: 300)
        return await BrewSammelstand.laden(eintraege)
    }

    /// Zwei unabhaengige Knoepfe: alles, was keine CLI-Sitzung beruehren kann, und die
    /// CLI-kritischen Updates. Jeder darf zuerst -- keiner wartet auf den anderen.
    func sichereAktualisieren() async { await sammelStarten(cli: false) }

    /// Fernsteuerung (Jarvis): derselbe Teilplan wie hinter dem jeweiligen Knopf, ohne die Frage am Mac. Die
    /// Bestaetigung der kritischen Updates hat Frank am Handy gegeben; Fragen waehrend des Laufs (laufende Programme,
    /// Ja/Nein der Skripte, Passwort) bleiben lokal.
    func fernPlan(kritisch: Bool) -> [Sammelplan.Schritt] {
        katalogAuffrischen()
        let plaene = plaeneBerechnen()
        return kritisch ? plaene.cli : plaene.sicher
    }

    /// Ein einzelnes Update aus Jarvis (Knopf „Aktualisieren“ je Programm): ein Ein-Schritt-Plan durch denselben Sammellauf.
    /// Geht auch für ein eben gescheitertes oder abgebrochenes Update (erneut versuchen). Sonst Phase und Grund:
    /// „fertig“ (kein Update mehr offen), „abgewiesen“ (wartet auf eine Voraussetzung) oder „fehler“ (nicht im Katalog).
    func fernEinzelPlan(_ id: String) -> (plan: [Sammelplan.Schritt], kritisch: Bool, name: String, grund: String?, phase: String) {
        guard !id.isEmpty, let p = programme.first(where: { $0.eintrag.id.lowercased() == id.lowercased() }) else {
            return ([], false, id, "Das Programm steht nicht mehr im Katalog – nichts installiert.", "fehler")
        }
        katalogAuffrischen()
        guard einzelMoeglich(p) else { return ([], false, p.name, "Kein Update mehr offen.", "fertig") }
        let offeneIds = Set(programme.filter { $0.eintrag.id != p.eintrag.id && einzelMoeglich($0) }.map { $0.eintrag.id.lowercased() })
        if let vor = p.eintrag.nach.first(where: { offeneIds.contains($0.lowercased()) }) {
            let vorName = programme.first { $0.eintrag.id.lowercased() == vor.lowercased() }?.name ?? vor
            return ([], false, p.name, "Wartet auf das Update von \(vorName) – das zuerst installieren.", "abgewiesen")
        }
        return (Sammelplan.planen([p]), p.eintrag.istCliKritisch, p.name, nil, "")
    }

    /// Ein Werkzeug aus Jarvis' Reiter „Manuelle Updates“: läuft auch ohne erkanntes Update. Eigene Werkzeuge laufen wie hinter
    /// „Manuell starten“ (`manuell` = true, unabhängig vom Zeitplan), alle anderen prüfen und installieren nur, was wirklich neu ist.
    func fernManuellPlan(_ id: String) -> (plan: [Sammelplan.Schritt], manuell: Bool, grund: String?, phase: String) {
        guard !id.isEmpty, let p = programme.first(where: { $0.eintrag.id.lowercased() == id.lowercased() }) else {
            return ([], false, "Das Werkzeug steht nicht mehr im Katalog – nichts gestartet.", "fehler")
        }
        katalogAuffrischen()
        if let hindernis = p.manuellHindernis { return ([], false, hindernis, "abgewiesen") }
        // Wie beim Einzel-Update: nie vor einer offenen Voraussetzung (npm nach Node.js). Auch ohne angezeigtes Update, denn der
        // Lauf prüft frisch und kann eines finden. Eigene Werkzeuge prüfen einander selbst.
        if !p.istEigenesWerkzeug, let vor = programme.first(where: { v in
            v !== p && einzelMoeglich(v) && p.eintrag.nach.contains { $0.lowercased() == v.eintrag.id.lowercased() }
        }) {
            return ([], false, "Wartet auf das Update von \(vor.name) – das zuerst ausführen.", "abgewiesen")
        }
        return (Sammelplan.planen([p]), p.istEigenesWerkzeug, nil, "")
    }

    /// Ergebnis eines Werkzeuglaufs für Jarvis: Phase (fertig, abgewiesen = nichts geändert, fehler) und kurzer Text.
    static func manuellErgebnis(_ p: ProgrammViewModel, _ b: UpdateBericht) -> (phase: String, text: String) {
        switch b.ergebnis {
        case .erfolgreich:
            // Ohne gezählte Aufrufe ist es die nachträgliche Bestätigung eines abgelegten Updates (`ausstehendesPruefen`).
            if ProgrammViewModel.istSitzungsArt(p.eintrag.art) {
                return ("fertig", b.updateAufrufe == nil && !b.meldung.istLeer ? b.meldung : "Sitzung am Mac gestartet.")
            }
            return ("fertig", b.versionNachher.istLeer ? "Erfolgreich ausgeführt." : "Erfolgreich, jetzt " + b.versionNachher + ".")
        case .bereitsAktuell:
            return ("fertig", p.istEigenesWerkzeug && !b.meldung.istLeer ? b.meldung : "Geprüft, bereits aktuell.")
        case .ausstehend:
            return ("fertig", b.meldung)
        case .abgebrochen:
            // „Nichts geändert“ nur, wenn es stimmt: Ein am Mac abgebrochener Installer kann schon etwas ersetzt haben.
            let aufrufe = b.updateAufrufe ?? 0
            if aufrufe > 0 && (b.ohneAutoUebergabe || b.versionVorher != b.versionNachher) {
                return ("abgewiesen", "Während des Laufs abgebrochen, der Stand kann verändert sein. " + b.meldung)
            }
            return ("abgewiesen", "Nichts geändert" + (b.meldung.istLeer ? "." : ": " + b.meldung))
        case .fehlgeschlagen, .nichtVerifiziert:
            return ("fehler", grund(b))
        }
    }

    /// Offenes Update oder ein eben gescheitertes/abgebrochenes, das sich erneut starten lässt.
    func einzelMoeglich(_ p: ProgrammViewModel) -> Bool {
        p.hatUpdate || ((p.zustand == .fehler || p.zustand == .abgebrochen) && letzterFehlschlag(p) != nil)
    }

    /// Der Bericht des letzten Updates, wenn es scheiterte oder abgebrochen wurde und noch zählt: höchstens 24 h alt, nach der
    /// letzten Gesamtprüfung (sonst gilt deren Befund) und am Mac nicht weggeklickt. Nil während das Programm beschäftigt ist.
    func letzterFehlschlag(_ p: ProgrammViewModel) -> UpdateBericht? {
        guard !p.istBeschaeftigt, let b = p.letzterBericht, b.istFehler || b.ergebnis == .abgebrochen,
              Date().timeIntervalSince(b.zeit) < 86_400, b.zeit > (pruefungEnde ?? .distantPast) else { return nil }
        if let marke = einstellungen.fuer(p.eintrag.id).fehlerQuittiertBis, marke >= b.zeit { return nil }
        return b
    }

    func fernInstallieren(_ plan: [Sammelplan.Schritt], kritisch: Bool) async {
        let stempel = DateFormatter()
        stempel.dateFormat = "yyyyMMdd-HHmmss"
        await sammelAusfuehren(plan, sammelId: "fern-" + (kritisch ? "cli-" : "") + stempel.string(from: Date()), cliBestaetigt: kritisch)
    }
    func cliAktualisieren() async { await sammelStarten(cli: true) }

    private func sammelStarten(cli: Bool) async {
        if koordination.belegt {
            kopfStatus = "Updates gehen erst, wenn der laufende Vorgang fertig ist."
            sammelAbgewiesen("sammelupdate")
            return
        }

        katalogAuffrischen()
        let plaene = plaeneBerechnen()
        let plan = cli ? plaene.cli : plaene.sicher
        guard !plan.isEmpty else {
            Dialoge.hinweis(cli
                ? "Es ist kein CLI-kritisches Update offen."
                : "Es ist kein unkritisches Update offen. Prüfe zuerst.")
            return
        }

        let liste = plan.enumerated().map { i, s in
            "  \(i + 1). \(s.programm.name)  (\(Sammelplan.phasenName(s.phase)), "
            + Protokollierung.dauerText(s.programm.erwarteteDauerSekunden) + ")"
            + (s.programm.istHauptversionsSprung ? "  – neue Hauptversion " + s.programm.verfuegbareVersion : "")
        }.joined(separator: "\n")
        let frage = cli
            ? "Diese Updates können laufende CLI-Sitzungen beenden:\n\n"
              + plan.enumerated().map { i, s in "  \(i + 1). \(s.programm.name) – \(s.programm.eintrag.cliKritischGrund ?? "")"
                  + (s.programm.istHauptversionsSprung ? "  (neue Hauptversion " + s.programm.verfuegbareVersion + ")" : "") }
                  .joined(separator: "\n")
              + "\n\nSchließe vorher Claude Code, Codex, OpenCode und alle Terminalfenster, dann „Ja“."
              + "\n\nBei laufenden Programmen wird vorher nachgefragt."
            : "Reihenfolge der Updates (keines davon ist CLI-kritisch):\n\n" + liste
              + Self.abhaengigkeiten(plan, plaene.cli)
              + "\n\nBei laufenden Programmen wird vorher nachgefragt."
        guard Dialoge.fragen(frage, cli ? "CLI-kritische Updates installieren?" : "Unkritische Updates installieren?") else { return }

        let stempel = DateFormatter()
        stempel.dateFormat = "yyyyMMdd-HHmmss"
        // Die Frage des CLI-Knopfs war schon "jetzt die CLIs schließen" -- im Lauf keine zweite.
        await sammelAusfuehren(plan, sammelId: "sammel-" + (cli ? "cli-" : "") + stempel.string(from: Date()), cliBestaetigt: cli)
    }

    /// Warum ein Update im Sammellauf nicht bestaetigt installiert wurde, kurz und lesbar.
    nonisolated static func grund(_ b: UpdateBericht?) -> String {
        guard let b else { return "nicht gelaufen – das Programm war beschäftigt oder das Update wurde nicht gestartet" }
        let erste = b.meldung.split(whereSeparator: \.isNewline).map { $0.trimmingCharacters(in: .whitespaces) }
            .first { !$0.isEmpty } ?? ""
        let ersatz = b.ergebnis == .abgebrochen ? "abgebrochen oder am Mac abgelehnt" : b.ergebnisText
        let text = erste.isEmpty ? ersatz : b.ergebnisText + " – " + erste
        return text.count > 160 ? String(text.prefix(159)) + "…" : text
    }

    /// Mit zwei Knoepfen bestimmt der Benutzer die Reihenfolge -- manche unkritischen Updates bauen
    /// aber auf einem CLI-kritischen auf (npm-Werkzeuge auf Node, Gradle/Kotlin auf dem JDK). Die
    /// Frage nennt das, damit die Wahl eine bewusste ist.
    private static func abhaengigkeiten(_ plan: [Sammelplan.Schritt], _ cliOffen: [Sammelplan.Schritt]) -> String {
        var offen: [String: String] = [:]
        for s in cliOffen { offen[s.programm.eintrag.id.lowercased()] = s.programm.name }
        var paare: [(vorher: String, danach: [String])] = []
        for s in plan {
            for v in s.programm.eintrag.nach {
                guard let name = offen[v.lowercased()] else { continue }
                if let i = paare.firstIndex(where: { $0.vorher == name }) {
                    paare[i].danach.append(s.programm.name)
                } else {
                    paare.append((name, [s.programm.name]))
                }
            }
        }
        guard !paare.isEmpty else { return "" }
        return "\n\nHinweis: Diese Updates bauen auf CLI-kritischen auf, die noch offen sind. Am besten zuerst den Knopf "
            + "„⚠ CLI-kritische Updates“:\n" + paare.map { "  • \($0.vorher) vor " + $0.danach.joined(separator: ", ") }.joined(separator: "\n")
    }

    /// Ein Programm eines Sammellaufs, wie es in sammellaeufe.jsonl steht.
    private struct SammelLauf {
        let position: Int, id: String, phase: Int, parallel: Bool
        let beginn: Date, ende: Date, sekunden: Double, ergebnis: String, erwartetSekunden: Double

        var json: [String: Any] {
            let f = ISO8601DateFormatter()
            return ["position": position, "id": id, "phase": phase, "parallel": parallel,
                    "beginn": f.string(from: beginn), "ende": f.string(from: ende), "sekunden": sekunden,
                    "ergebnis": ergebnis, "erwartetSekunden": erwartetSekunden]
        }
    }

    /// Fuehrt einen Sammelplan in EINEM exklusiven Besitz aus. Die Updater-Zentrale selbst geht
    /// zuerst und allein: ihr Skript startet die App neu, also wird der Rest gesichert und von der
    /// neuen Fassung fortgesetzt. Ein Plan vom CLI-Knopf wurde mit dessen Frage bestaetigt; jeder
    /// andere Plan, der doch CLI-kritische Schritte enthaelt, haelt davor einmal an und fragt. Die
    /// Phasen laufen nacheinander; innerhalb einer Phase laufen "parallel"-Eintraege in einer
    /// zweiten Bahn (hoechstens drei) neben der seriellen (brew, npm, Skripte).
    private func sammelAusfuehren(_ plan: [Sammelplan.Schritt], sammelId: String, versatz: Int = 0,
                                  planGroesse: Int = 0, cliBestaetigt: Bool = false) async {
        // Erst jetzt erworben: die Frage davor ist modal, und was inzwischen startete, gewinnt.
        guard let besitz = koordination.sammelBeginnen() else {
            kopfStatus = "Updates gehen erst, wenn der laufende Vorgang fertig ist."
            sammelAbgewiesen("sammelupdate")
            return
        }
        defer { besitz.freigeben() }
        laufArt = "installation"
        defer { laufArt = nil }

        let gesamtZahl = max(planGroesse, plan.count + versatz)
        let laufName = cliBestaetigt ? "CLI-kritische Updates" : "Updates"
        laeuftSammelvorgang = true
        let gesamtBeginn = Date()
        var laeufe: [SammelLauf] = []
        var laufend: [(name: String, zeile: String)] = []
        var fertig = 0
        var cliHinweis = ""
        var uebergabeHinweise: [String] = []
        var offeneFehler: [(ProgrammEintrag, UpdateBericht)] = []
        var probleme: [String] = []   // "Name: Grund" jedes Updates, das nicht bestaetigt installiert wurde
        // Fehler gehen sofort an eine Sitzung. Nur solange die eigenen Werkzeuge und die CLI-kritischen
        // Updates noch ausstehen, warten sie: diese Schritte wollen alle Terminals zu und beendeten die Sitzung.
        var fehlerHalten = plan.contains { $0.phase <= Sammelplan.phaseCli }
        var uebergabeLaeuft = false   // was waehrend eines Launcher-Starts scheitert, kommt in die naechste gemeinsame Sitzung
        var abschlussStatus: String?
        fortschrittGesamt = max(plan.count, 1)
        fortschrittFertig = 0
        let vorgang = Diagnose.vorgangBeginnen("sammelupdate", nil, laufName + ": " + plan.map(\.programm.eintrag.id).joined(separator: ", "))
        Protokollierung.sammellaufSchreiben([
            "sammelId": sammelId, "ereignis": versatz == 0 ? "plan" : "fortsetzung", "versatz": versatz, "planGroesse": gesamtZahl,
            "plan": plan.enumerated().map { i, s in
                ["position": versatz + i + 1, "id": s.programm.eintrag.id, "phase": s.phase, "parallel": s.parallel,
                 "erwartetSekunden": s.programm.erwarteteDauerSekunden.rounded(), "gemessen": s.programm.dauerGemessen] as [String: Any]
            }
        ])

        func uebergabeText() -> String { uebergabeHinweise.map { "  ·  " + $0 }.joined() }

        func anzeigen() {
            fortschrittFertig = fertig
            kopfStatus = laufName + ": \(versatz + fertig) von \(gesamtZahl) fertig, \(laufend.count) laufen gerade"
                + " – seit " + Protokollierung.dauerText(Date().timeIntervalSince(gesamtBeginn)) + "." + cliHinweis + uebergabeText()
            laufDetail = laufend.map(\.zeile).joined(separator: "\n")
        }

        func uebergabeFertig(_ hinweis: String, problem: Bool) {
            if !uebergabeHinweise.contains(hinweis) {
                uebergabeHinweise.append(hinweis)
                if let status = abschlussStatus {
                    if kopfStatus == status {
                        kopfStatus = status + "  ·  " + hinweis
                        abschlussStatus = kopfStatus
                    } else if problem {
                        // Inzwischen lief schon etwas anderes: dessen Status bleibt, ausser die Reparatur startete gar nicht.
                        kopfStatus += "  ·  " + hinweis
                    }
                } else {
                    anzeigen()
                }
            }
            uebergabeLaeuft = false
            if !fehlerHalten { fehlerFreigeben() }
        }

        // Eigene Aufgabe: ein langsamer Launcher haelt weder die anderen Updates noch den Sammelbesitz auf.
        func fehlerFreigeben() {
            if fehlerHalten {
                fehlerHalten = false
                for s in plan { s.programm.aktionsstandMelden() }   // der CLI-Knopf einer abgebrochenen Karte kann jetzt frei werden
            }
            guard !uebergabeLaeuft, !offeneFehler.isEmpty else { return }
            uebergabeLaeuft = true
            let faelle = offeneFehler
            offeneFehler = []
            Task { @MainActor in
                let ergebnis = await ClaudeUebergabe.automatischStarten(faelle, self.einstellungen)
                if let problem = ergebnis.problem {
                    uebergabeFertig(problem, problem: true)
                } else if ergebnis.gestartet {
                    uebergabeFertig("Fehler von " + faelle.map(\.1.name).joined(separator: ", ") + " automatisch an Claude Code übergeben.", problem: false)
                } else {
                    uebergabeFertig(ClaudeUebergabe.sperrHinweis, problem: false)
                }
            }
        }

        func abschluss(_ ereignis: String) {
            Protokollierung.sammellaufSchreiben([
                "sammelId": sammelId, "ereignis": ereignis,
                "gesamtSekunden": (Date().timeIntervalSince(gesamtBeginn) * 10).rounded() / 10,
                "laeufe": laeufe.map(\.json)
            ])
        }

        func einer(_ s: Sammelplan.Schritt) async -> UpdateBericht? {
            let position = versatz + (plan.firstIndex { $0.programm === s.programm } ?? 0) + 1
            laufend.append((s.programm.name, "▶ " + s.programm.name + "  ·  Position \(position) von \(gesamtZahl)"
                            + "  ·  " + Sammelplan.phasenName(s.phase) + (s.parallel ? " (parallel)" : "")
                            + "  ·  gestartet " + Formate.uhrzeitMitSekunden(Date())
                            + "  ·  erwartet ≈ " + Protokollierung.dauerText(s.programm.erwarteteDauerSekunden)))
            anzeigen()
            let beginn = Date()
            let bericht = await s.programm.aktualisierenImSammel(besitz, SammelKontext(id: sammelId, phase: s.phase, position: position))
            if let bericht, ClaudeUebergabe.automatischRelevant(bericht) {
                offeneFehler.append((s.programm.eintrag, bericht))
                if !fehlerHalten { fehlerFreigeben() }
            }
            if bericht?.ergebnis == .abgebrochen { s.programm.imSammelFreigeben { !fehlerHalten } }
            if bericht == nil || bericht!.istFehler || bericht!.ergebnis == .abgebrochen {
                probleme.append(s.programm.name + ": " + Self.grund(bericht))
            }
            laufend.removeAll { $0.name == s.programm.name }
            fertig += 1
            anzeigen()
            laeufe.append(SammelLauf(position: position, id: s.programm.eintrag.id, phase: s.phase, parallel: s.parallel,
                                     beginn: beginn, ende: Date(),
                                     sekunden: (Date().timeIntervalSince(beginn) * 10).rounded() / 10,
                                     ergebnis: bericht?.ergebnisText ?? "ohne Bericht",
                                     erwartetSekunden: s.programm.erwarteteDauerSekunden.rounded()))
            return bericht
        }

        var ende = "abgeschlossen"
        var rest = plan
        if let selbst = plan.first(where: { Sammelplan.istSelbst($0.programm) }) {
            rest = plan.filter { !Sammelplan.istSelbst($0.programm) }
            // VOR dem Lauf gesichert: der Helfer des Skripts uebernimmt, sobald die App endet.
            if rest.isEmpty {
                einstellungen.sammelFortsetzen = nil
            } else {
                let f = SammelFortsetzung()
                f.sammelId = sammelId
                f.zeit = Date()
                f.versatz = versatz + 1
                f.planGroesse = gesamtZahl
                f.programmIds = rest.map(\.programm.eintrag.id)
                f.cliBestaetigt = cliBestaetigt
                einstellungen.sammelFortsetzen = f
            }
            einstellungen.speichern()
            ausgewaehltesProgramm = selbst.programm
            let bericht = await einer(selbst)

            // Nur ein echtes "gebaut" startet die App neu: das Selbst-Update ist ausstehend (die neue
            // Fassung kommt erst nach dem Ende dieses Prozesses). Alles andere -- Nein, Fehler, nichts
            // zu tun -- geht hier sofort weiter.
            if bericht?.ergebnis == .ausstehend {
                ende = "selbstupdate"
                abschluss("selbstupdate-neustart")   // jetzt geschrieben: dieser Prozess erreicht das Ende nicht
                kopfStatus = rest.isEmpty
                    ? "Die Updater-Zentrale startet in der neuen Fassung neu …"
                    : "Die Updater-Zentrale startet neu und setzt die übrigen \(rest.count) Updates danach fort …"
                laufDetail = ""
                // Alles dieses Laufs ist geschrieben: die App beendet sich, der Helfer wartet genau darauf.
                await ProgrammViewModel.appBeenden()
                try? await Task.sleep(nanoseconds: 90_000_000_000)
                // Noch am Leben: der Neustart kam nicht zustande -- diese Fassung macht selbst weiter.
                ende = "abgeschlossen"
                Diagnose.ereignis(.warnung, "sammel", "sammel.kein_neustart",
                                  "Kein Neustart nach dem Selbst-Update – der Sammellauf geht hier weiter.")
            }
            einstellungen.sammelFortsetzen = nil
            einstellungen.speichern()
        }

        let phasen = Array(Set(rest.map(\.phase))).sorted()
        func halteSchrittFertig(_ erledigt: Int) {
            if !rest.contains(where: { $0.phase > erledigt && $0.phase <= Sammelplan.phaseCli }) { fehlerFreigeben() }
        }

        halteSchrittFertig(0)   // nichts Kritisches, oder nur das gerade gelaufene Selbst-Update
        for phase in phasen {
            let schritte = rest.filter { $0.phase == phase }

            // Der eine Moment, in dem die CLIs zu sein muessen: direkt vor den Updates, die ihre
            // Sitzungen beenden koennen. "Nein" laesst sie fuer einen spaeteren Klick offen.
            if phase == Sammelplan.phaseCli && !cliBestaetigt {
                laufDetail = ""
                let frage = "Jetzt kommen die CLI-kritischen Updates:\n\n"
                    + schritte.map { "  • \($0.programm.name) – \($0.programm.eintrag.cliKritischGrund ?? "")" + ($0.programm.istHauptversionsSprung ? "  (neue Hauptversion " + $0.programm.verfuegbareVersion + ")" : "") }.joined(separator: "\n")
                    + "\n\nSchließe jetzt Claude Code, Codex, OpenCode und alle Terminalfenster und klicke dann auf „Ja“."
                    + "\n„Nein“ überspringt sie (sie bleiben offen); die übrigen Updates laufen weiter."
                if !Dialoge.fragen(frage, "CLI-kritische Updates jetzt installieren?") {
                    Diagnose.ereignis(.info, "sammel", "sammel.cli_uebersprungen", "\(schritte.count) CLI-kritische Updates übersprungen.")
                    Protokollierung.sammellaufSchreiben(["sammelId": sammelId, "ereignis": "cli-uebersprungen",
                                                         "ids": schritte.map(\.programm.eintrag.id)])
                    fertig += schritte.count
                    cliHinweis = "  ·  CLI-kritische Updates übersprungen – sie bleiben offen."
                    anzeigen()
                    halteSchrittFertig(phase)
                    continue
                }
            }

            let seriell = schritte.filter { !$0.parallel }
            let parallel = schritte.filter(\.parallel)

            await withTaskGroup(of: Void.self) { gruppe in
                gruppe.addTask { @MainActor in
                    for s in seriell {
                        self.ausgewaehltesProgramm = s.programm
                        _ = await einer(s)
                    }
                }
                // Parallele Bahn: hoechstens drei zugleich.
                gruppe.addTask { @MainActor in
                    var index = 0
                    await withTaskGroup(of: Void.self) { bahn in
                        func naechster() {
                            guard index < parallel.count else { return }
                            let s = parallel[index]
                            index += 1
                            bahn.addTask { @MainActor in _ = await einer(s) }
                        }
                        for _ in 0..<3 { naechster() }
                        for await _ in bahn { naechster() }
                    }
                }
            }

            if phase == Sammelplan.phaseCli && rest.contains(where: { $0.phase > Sammelplan.phaseCli }) {
                cliHinweis = "  ✔ CLI-kritische Updates sind durch – du kannst im CLI weiterarbeiten."
                anzeigen()
                Diagnose.ereignis(.info, "sammel", "sammel.cli_fertig", kopfStatus)
            }

            halteSchrittFertig(phase)
        }

        kopfStatus = laufName + " sind durchgelaufen (" + Protokollierung.dauerText(Date().timeIntervalSince(gesamtBeginn)) + ")"
            + (probleme.isEmpty ? "." : " – nicht installiert: " + probleme.joined(separator: "; ") + ".")
            + (cliHinweis.contains("übersprungen") ? cliHinweis : "")
            + (cliBestaetigt ? "  ✔ Du kannst im CLI weiterarbeiten." : "")
            + uebergabeText()
        vorgang.beenden("abgeschlossen", kopfStatus)
        abschluss(ende)
        laeuftSammelvorgang = false
        abschlussStatus = kopfStatus
        fehlerFreigeben()
        for s in plan { s.programm.imSammelFreigeben(nil) }
        laufDetail = ""
        if nachDauerSortieren { sortierungAnwenden() }
    }

    /// Nach dem Selbst-Update in einem Sammellauf setzt die neue Fassung den gesicherten Rest fort --
    /// einmal, und nur, wenn er frisch ist. Dem ganzen Lauf hat der Benutzer schon zugestimmt; die
    /// CLI-kritische Phase stellt trotzdem ihre eigene Frage (ausser der Lauf kam vom CLI-Knopf).
    private func sammelFortsetzen() async {
        guard let offen = einstellungen.sammelFortsetzen else { return }
        einstellungen.sammelFortsetzen = nil
        einstellungen.speichern()
        guard Date().timeIntervalSince(offen.zeit) <= Self.fortsetzungsFrist else { return }

        let ids = Set(offen.programmIds.map { $0.lowercased() })
        katalogAuffrischen()
        let plan = Sammelplan.planen(programme.filter {
            $0.hatUpdate && ids.contains($0.eintrag.id.lowercased()) && !Sammelplan.istSelbst($0)
        })
        // Die frische Startpruefung entscheidet ueber den Plan: Ein Programm mit gescheiterter Pruefung
        // kann nicht dabei sein. Der Nutzer hat ihm zugestimmt, also wird es genannt statt still entfernt.
        let ausgefallen = programme.filter {
            ids.contains($0.eintrag.id.lowercased()) && ($0.zustand == .fehler || $0.zustand == .unbekannt)
        }.map(\.name)
        Diagnose.ereignis(.info, "sammel", "sammel.fortsetzung", "\(plan.count) Updates nach dem Selbst-Update fortgesetzt.")
        if !plan.isEmpty {
            await sammelAusfuehren(plan, sammelId: offen.sammelId, versatz: offen.versatz, planGroesse: offen.planGroesse,
                                   cliBestaetigt: offen.cliBestaetigt)
        }
        if !ausgefallen.isEmpty {
            kopfStatus += "  ·  Nicht fortgesetzt, Prüfung gescheitert: " + ausgefallen.joined(separator: ", ")
        }
    }
}
