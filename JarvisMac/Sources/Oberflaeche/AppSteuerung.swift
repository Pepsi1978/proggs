import AppKit
import Carbon.HIToolbox
import SwiftUI

enum Bereich: String, CaseIterable, Identifiable {
    case start, zentrale, biomarker, ablage, listen, gedaechtnis, tools, cad, gespraech, einstellungen
    var id: String { rawValue }
    var titel: String {
        switch self {
        case .start: return "Start"
        case .zentrale: return "Zentrale"
        case .ablage: return "Ablage"
        case .listen: return "Listen"
        case .gedaechtnis: return "Langzeitgedächtnis"
        case .tools: return "Tools"
        case .cad: return "Drucker-Skill"
        case .gespraech: return "Gespräch"
        case .biomarker: return "Biomarker"
        case .einstellungen: return "Einstellungen"
        }
    }
    var symbol: String {
        switch self {
        case .start: return "house.fill"
        case .zentrale: return "sparkles"
        case .ablage: return "tray.full.fill"
        case .listen: return "checklist"
        case .gedaechtnis: return "brain"
        case .tools: return "square.grid.2x2.fill"
        case .cad: return "square.stack.3d.up.fill"
        case .gespraech: return "bubble.left.and.text.bubble.right.fill"
        case .biomarker: return "bolt.heart.fill"
        case .einstellungen: return "gearshape.fill"
        }
    }
}

/// Zentrale Steuerung: Navigation, Weckwort, globales Tastenkürzel, Sprachpille.
@MainActor @Observable
final class AppSteuerung {
    static let shared = AppSteuerung()
    var bereich: Bereich = .start { didSet { if bereich != oldValue { log("oberflaeche", "Bereich geöffnet: \(bereich.titel)", wo: "Seitenleiste") } } }
    var gespraech: Gespraech? {
        // Ein „Nachtrag:“ gehört zur Sitzung, in der er begonnen wurde: Im nächsten Gespräch bleibt nur der Text.
        didSet {
            guard gespraech !== oldValue else { return }
            programmierVorwahlSchliessen()
            if nachtragAktiv { eingabeText = ProgrammierVorspann.ohneNachtrag(eingabeText) }
            zurueckgelegtVormerken()
        }
    }
    /// Der Text der Sprechblase, wie am Handy einer für alle Ansichten: Er überlebt jeden Ansichtswechsel, und die schwebenden Knöpfe können ihn bearbeiten.
    var eingabeText = "" { didSet { if !eingabeText.isEmpty { geleerterText = nil; blaseKompakt = false } else { zurueckgelegtVormerken() } } }
    /// Höhe der Blase samt Rand: Die schwebenden Knöpfe stehen direkt darüber.
    var blaseHoehe: CGFloat = 96
    /// Eingeklappt zeigt die Blase nur ihre untere Zeile; mit Text bleibt sie immer offen.
    var blaseKompakt = true
    /// Zählt hoch, wenn die Blase den Fokus bekommen soll.
    var blaseFokus = 0
    /// Was der Papierkorb der Blase zuletzt geleert hat, für „Rückgängig“.
    var geleerterText: String?
    /// Vorformulierter Text für die Blase (Prompt senden, in neuem Gespräch fortsetzen). Schon Getipptes bleibt dahinter stehen.
    var entwurf: String {
        get { eingabeText }
        set { eingabeText = AufgabenText.verbinde(newValue, eingabeText); if !newValue.isEmpty { blaseFokus += 1 } }
    }
    /// Der Prompt, der gerade im Vollbild bearbeitet wird.
    var promptBearbeiten: PromptEintrag?
    /// Der noch nicht gespeicherte neue Prompt: Er überlebt das Vollbild und den Wechsel des Bereichs.
    var promptEntwurf = ""
    /// Der eben gesendete Prompt, solange die Frage offen ist, ob er aus der Ablage weg soll.
    var promptLoeschenFrage: PromptEintrag?
    var promptLoeschenFehler: String?
    /// Die Erinnerung, deren Detail gerade offen ist (Kennung).
    var erinnerungOffen: String?
    /// Die Erinnerung, die gerade im Vollbild entsteht oder bearbeitet wird.
    var erinnerungEntwurf: ErinnerungEntwurf?
    var handyVerbunden = false
    var handyVersion = ""
    private var hotKeyRefs: [EventHotKeyRef] = []
    private var hotKeyHandler = false
    /// Jarvis ist die vordere App. Danach richten sich die Animationen: Im Hintergrund rechnen sie nicht.
    private(set) var appVorn = true
    /// Stand von `fensterVorn` bei der letzten Fensteränderung: Nur die Rückkehr zu Jarvis zeigt das Sprachgespräch, nicht jeder Dialog.
    @ObservationIgnored private var warVorn = false
    /// Öffnet das geschlossene Hauptfenster neu (setzt `HauptFenster`): macOS selbst täte das nicht, solange noch eine Fernwartung offen ist.
    @ObservationIgnored var hauptfensterOeffnen: (() -> Void)?
    /// Jarvis' eigene Fenster, ohne Fernwartungen.
    private var eigeneFenster: [NSWindow] { NSApp.windows.filter { $0.canBecomeMain && !($0 is FernwartungsFenster) } }
    var hauptfensterDa: Bool { eigeneFenster.contains { $0.isVisible || $0.isMiniaturized } }
    private let pille = SprachPille()
    /// Laufende Fragen aus der Eingabeblase, zum Abbrechen.
    private var fragen: [Int: (gespraech: UUID, aufgabe: Task<Void, Never>)] = [:]
    private var fragenNummer = 0

    func hochfahren() {
        DesignStand.shared.starten()
        fensterBeobachten()
        VorderApp.beobachten()
        TresorSperre.shared.beobachten()
        Weckwort.shared.beiErkennung = { [weak self] in self?.weckwortErkannt() }
        if Einstellungen.shared.weckwortAn { Weckwort.shared.starten() }
        if Einstellungen.shared.globalesKuerzel { kuerzelRegistrieren() }
        AgentenKanal.shared.starten()
        // Angeklickte, noch nicht eingesetzte Reparaturaufträge (Jarvis wurde beim Warten beendet): weiter vorbereiten, sobald es still ist.
        if !FehlerAuftrag.wartende().isEmpty { fehlerAuftragAbarbeiten() }
        Task {
            while true {
                // Frisch im Hintergrund: Die Liste ist warm und der Stand stimmt, wenn Frank fragt.
                let liste = await McpKlient.shared.werkzeuge(frisch: true)
                handyVerbunden = !liste.isEmpty
                handyVersion = await McpKlient.shared.serverVersion
                let unsicher = await McpKlient.shared.unsicher
                try? await Task.sleep(for: .seconds(handyVerbunden && !unsicher ? 300 : 30))
            }
        }
        // Solarbatterie im eingestellten Takt (0 = nur Start und Knopf), nie während eines Sprachgesprächs.
        Task {
            var zuletzt = Date()
            while true {
                // Jede Minute nachsehen: Ein geänderter Takt gilt sofort, nicht erst nach Ablauf des alten.
                try? await Task.sleep(for: .seconds(60))
                let m = Einstellungen.shared.solarTaktMinuten
                guard m > 0, Date().timeIntervalSince(zuletzt) >= Double(m) * 60 - 6 else { continue }
                guard SprachSchleife.shared.zustand == .aus, handyVerbunden else { continue }
                zuletzt = Date()
                await SolarDaten.shared.lesen()
            }
        }
        // Guthaben wie am Handy alle 15 Minuten, nicht während eines Sprachgesprächs und nicht, solange weder Handy noch eigene Console-Anmeldung es liefern können.
        Task { if await ConsoleSitzung.altbestandUebernehmen() { await Guthaben.shared.laden(frisch: true) } }
        Task {
            while true {
                let spricht = SprachSchleife.shared.zustand != .aus
                if spricht { Guthaben.shared.letztesGespraech = Date() }
                guard handyVerbunden || ConsoleSitzung.angemeldet, !spricht else { try? await Task.sleep(for: .seconds(30)); continue }
                await Guthaben.shared.laden(hintergrund: true)
                // Wurde Google zurückgestellt (niemand am Mac), holt die nächste Eingabe oder das Ende des nächsten Gesprächs es binnen 30 Sekunden nach.
                for _ in 0..<30 {
                    try? await Task.sleep(for: .seconds(30))
                    if SprachSchleife.shared.zustand != .aus { Guthaben.shared.letztesGespraech = Date() }
                    if Guthaben.shared.googleVerschoben, !Guthaben.shared.unbeobachtet { break }
                }
            }
        }
    }

    var projekt: String?   // offenes Projekt in der Leiste

    /// imProjekt = aus der Projektleiste („Neues Gespräch im Projekt“); alles andere beginnt auf dem Startbildschirm.
    func neuesGespraech(imProjekt: Bool = false) {
        guard imProjekt else { startOeffnen(spracheBeenden: false); return }
        // Ein offener Entwurf bleibt: Mehrmaliges Drücken legt nichts an.
        let g = entwurfOderNeu()
        g.projekt = projekt
        gespraech = g
        bereich = .gespraech
    }

    /// „Start“: neues Gespräch mit offener Blase. Angelegt wird es erst mit der ersten Nachricht, leere Gespräche gibt es also nicht.
    func startOeffnen(spracheBeenden: Bool = true) {
        Task { await McpKlient.shared.kontextVorladen() }
        if spracheBeenden, SprachSchleife.shared.zustand != .aus { SprachSchleife.shared.beenden() }
        gespraech = nil
        bereich = .start
        blaseKompakt = false
        blaseFokus += 1
    }

    /// „Neue Session“ der schwebenden Knöpfe, wie am Handy: leeres Gespräch, die Blase klappt ohne Text ein.
    func neueSession() {
        programmierVorwahlSchliessen()
        startOeffnen()
        blaseKompakt = true
    }

    // MARK: Programmierung und Nachtrag (Bedienlogik wie ProgrammierSchweber und AppViewModel am Handy)

    var programmiererAktiv: Bool { ProgrammierVorspann.hatAuftrag(eingabeText) }
    var programmierVorwahlOffen = false
    private var vorwahlFrist: Task<Void, Never>?
    var nachtragAktiv: Bool { ProgrammierVorspann.hatNachtrag(eingabeText) }
    var nachtragMoeglich: Bool { gespraech?.auftragId != nil }

    private func zurBlase() {
        blaseKompakt = false
        blaseFokus += 1
    }

    /// Setzt den Vorspann vor den Text; ein zweiter Klick nimmt genau ihn wieder heraus. Ein „Nachtrag:“ vorn weicht ihm.
    func programmierVorwahlSchliessen() {
        vorwahlFrist?.cancel()
        programmierVorwahlOffen = false
    }

    func programmiererUmschalten() {
        vorwahlFrist?.cancel()
        if programmiererAktiv { programmierVorwahlOffen = false; eingabeText = ProgrammierVorspann.ohneAuftrag(eingabeText); return }
        programmierVorwahlOffen.toggle()
        // Vergessene Modellwahl schließt sich wie am Handy nach einer Minute.
        if programmierVorwahlOffen {
            vorwahlFrist = Task { [weak self] in
                try? await Task.sleep(for: .seconds(60))
                if !Task.isCancelled { self?.programmierVorwahlOffen = false }
            }
        }
    }

    /// Knopf der Modellwahl: setzt den Einstieg mit diesem Modell vor den Text; gesendet wird erst von Frank.
    func programmierVorwahl(_ modell: ProgrammierVorspann.Modell) {
        programmierVorwahlSchliessen()
        eingabeText = ProgrammierVorspann.mitAuftrag(ProgrammierVorspann.ohneAuftrag(ProgrammierVorspann.ohneNachtrag(eingabeText)), vorspann: modell.vorspann)
        zurBlase()
    }

    func nachtragUmschalten() {
        guard nachtragMoeglich else { return }
        programmierVorwahlSchliessen()
        if nachtragAktiv { eingabeText = ProgrammierVorspann.ohneNachtrag(eingabeText); return }
        eingabeText = ProgrammierVorspann.mitNachtrag(ProgrammierVorspann.ohneAuftrag(eingabeText))
        zurBlase()
    }

    /// „Nachtrag:“ vorn: Der Handy-Jarvis bereitet den Text mit der KI auf (ab Handy 1.8.1003, auch über MCP) und schickt ihn dann in genau die
    /// Sitzung dieses Gesprächs; die gesendete Fassung steht im Gespräch der Session am Handy. Die Blase leert sich sofort (kein zweites Senden).
    /// Scheitert die Aufbereitung oder fragt sie zurück, geht nichts raus: Die Mitschrift kommt in die Blase zurück, sonst steht sie im Gespräch.
    func nachtragSenden(_ g: Gespraech, id: String, text: String) {
        let roh = eingabeText
        eingabeText = ""
        blaseKompakt = true
        let gesendet = Nachricht(rolle: .frank, text: "\(ProgrammierVorspann.nachtrag) \(text)")
        let antwortFeld = Nachricht(rolle: .jarvis, text: "Jarvis bereitet den Nachtrag auf …", laeuft: true)
        g.nachrichten += [gesendet, antwortFeld]
        g.speichern()
        Task {
            // Bis zu 60 s Aufbereitung am Handy kommen zur Zustellung dazu.
            let r = await McpKlient.shared.rufe("programmier_nachtrag", ["auftrag_id": id, "text": text, "franks_worte": "Nachtrag in die gleiche Session \(id)"], sekunden: 240)
            log("gespraech", "Nachtrag per Knopf", wo: "Schwebeknöpfe", fehler: r.fehler ? r.text : nil)
            let antwort = McpKlient.ohneKontextHinweis(r.text).trimmingCharacters(in: .whitespacesAndNewlines)
            let rueckfrage = (r.struktur?["rueckfrage"] as? String).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.flatMap { $0.isEmpty ? nil : $0 }
            // Gespeichert und wird von selbst nachgeschickt, oder schon da: nicht noch einmal senden.
            let unterwegs = r.struktur?["gespeichert"] as? Bool == true || r.struktur?["doppelt"] as? Bool == true
            let zurueck = r.fehler && !unterwegs && gespraech === g && eingabeText.isEmpty
            if let i = g.nachrichten.firstIndex(where: { $0.id == antwortFeld.id }) {
                if let rueckfrage {
                    g.nachrichten[i].text = "❓ Vor der Übergabe des Nachtrags: \(rueckfrage)\n\n" + (zurueck ? "Ergänze den Nachtrag im Eingabefeld und sende ihn erneut."
                        : "Er wurde noch nicht gesendet. Deine Mitschrift zum Ergänzen und erneuten Senden:\n\n\(text)")
                } else if r.fehler && !unterwegs && !zurueck {
                    g.nachrichten[i].text = (antwort.isEmpty ? "Der Nachtrag ging nicht raus." : antwort) + "\n\n⚠️ Nachtrag nicht gesendet, deine Mitschrift zum erneuten Senden:\n\n\(text)"
                } else {
                    g.nachrichten[i].text = antwort.isEmpty ? (r.fehler ? "Der Nachtrag ging nicht raus." : "Nachtrag übergeben.") : antwort
                }
                g.nachrichten[i].laeuft = false
            }
            if r.fehler && !unterwegs {
                // Nichts ging raus: zum erneuten Senden zurück in die freie Blase; sonst steht die Mitschrift oben in der Antwort.
                if zurueck {
                    g.nachrichten.removeAll { $0.id == gesendet.id }
                    eingabeText = roh
                }
            } else {
                // Der Verlauf ans Modell darf hier nicht wachsen, er könnte gerade zwischen tool_use und tool_result stehen: Die nächste Frage bringt den Nachtrag mit.
                g.gesendeteNachtraege.append("\(text) (Franks Mitschrift; der Handy-Jarvis hat sie vor dem Senden zur Programmieranweisung aufbereitet)")
            }
            g.speichern()
        }
    }

    // MARK: Reparaturauftrag aus einer Fehlermitteilung (wie AppViewModel.fehlerAuftragOeffnen am Handy ab 1.8.1016/1.8.1018)

    /// Eingaben, die vor einem Reparaturauftrag in der Blase standen, mit ihrem Gespräch. Sie kommen zurück, sobald Frank wieder in diesem
    /// Gespräch ist und die Blase leer ist (nach Senden oder Verwerfen des Auftrags); jüngste zuerst. Liegen app-privat und überstehen einen Neustart.
    @ObservationIgnored private lazy var zurueckgelegt: [FehlerAuftrag.Zurueckgelegt] = FehlerAuftrag.zurueckgelegt() {
        didSet { FehlerAuftrag.zurueckgelegtSetzen(zurueckgelegt) }
    }
    @ObservationIgnored private var fehlerAuftragWarten: Task<Void, Never>?
    /// Der zuletzt eingesetzte Auftrag: Wirft Frank ihn weg und kommt dafür ein zurückgelegter Entwurf zurück (das „Rückgängig“ entfällt dann),
    /// wird er unter seiner Kennung wieder abgelegt, damit ein erneuter Klick auf die Mitteilung ihn zurückholt.
    @ObservationIgnored private var eingesetzt: (kennung: String, text: String)?

    /// Klick auf eine Fehlermitteilung: Startbildschirm mit dem Reparaturauftrag genau dieser Meldung in der Blase, Programmierknopf leuchtet
    /// (Opus 5.6, keine Modellfrage). Nichts wird gesendet. Laufen Diktat, Mitschrift, Sprachgespräch oder Vorlesen, wartet die Vorbereitung
    /// ohne jeden Eingriff, bis es still ist. `kennung` stammt aus der Mitteilung; der Text liegt app-privat, eine unbekannte Kennung öffnet nur Jarvis.
    func fehlerAuftragOeffnen(_ kennung: String) {
        guard FehlerAuftrag.holen(kennung) != nil else {
            fensterZeigen()
            log("oberflaeche", "Reparaturauftrag nicht mehr vorhanden", wo: "Fehlermitteilung", ergebnis: "Schon vorbereitet oder aufgeräumt; Jarvis nur geöffnet.")
            return
        }
        let wartend = FehlerAuftrag.wartende()
        if !wartend.contains(kennung) { FehlerAuftrag.wartendeSetzen(wartend + [kennung]) }
        if !fehlerAuftragFrei { log("oberflaeche", "Reparaturauftrag wartet", wo: "Fehlermitteilung", ergebnis: "Diktat, Sprachgespräch oder Vorlesen läuft") }
        fehlerAuftragAbarbeiten()
    }

    /// Setzt alle angeklickten Aufträge der Reihe nach ein, sobald es still ist; der zuletzt angeklickte steht danach in der Blase, frühere sind zurückgelegt.
    func fehlerAuftragAbarbeiten() {
        guard fehlerAuftragWarten == nil else { return }
        fehlerAuftragWarten = Task {
            while true {
                while !fehlerAuftragFrei { try? await Task.sleep(for: .milliseconds(500)) }
                guard let kennung = FehlerAuftrag.wartende().first else { break }
                if let auftrag = FehlerAuftrag.holen(kennung) { fehlerAuftragEinsetzen(auftrag, kennung: kennung) }
                FehlerAuftrag.verbrauchen(kennung)
                FehlerAuftrag.wartendeSetzen(FehlerAuftrag.wartende().filter { $0 != kennung })
            }
            fehlerAuftragWarten = nil
            zurueckgelegtVormerken()
        }
    }

    /// Still genug zum Wechsel: kein Diktat, keine Mitschrift, kein Sprachgespräch, kein Vorlesen.
    private var fehlerAuftragFrei: Bool {
        SprachSchleife.shared.zustand == .aus && !Diktat.shared.aktiv && !Diktat.shared.schreibtMit && !Stimme.shared.spricht
    }

    private func fehlerAuftragEinsetzen(_ auftrag: String, kennung: String) {
        fensterZeigen()
        // Vorhandene Eingabe geht nie verloren, auch kein früherer Reparaturauftrag: zurücklegen, mit ihrem Gespräch.
        if !eingabeText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { zurueckgelegt.append(.init(sitzung: gespraech?.id, text: eingabeText)) }
        // Ein offenes „Rückgängig“ bleibt: Es erscheint wieder, sobald die Blase leer ist.
        let rueckgaengig = geleerterText
        eingabeText = ""
        programmierVorwahlSchliessen()
        // Neues, leeres Gespräch: Der Auftrag wird ein neuer Programmierauftrag, nie ein Nachtrag zu einer offenen Sitzung.
        startOeffnen(spracheBeenden: false)
        eingabeText = auftrag
        geleerterText = rueckgaengig
        eingesetzt = (kennung, auftrag)
        log("oberflaeche", "Reparaturauftrag vorbereitet", wo: "Fehlermitteilung",
            ergebnis: zurueckgelegt.isEmpty ? nil : "Bisheriger Entwurf zurückgelegt; er kommt zurück, sobald Frank wieder in seinem Gespräch ist und die Blase leer ist.")
    }

    /// Nach jeder Änderung: erst wenn der Wechsel fertig ist (nie innerhalb der Beobachter der Blase selbst).
    private func zurueckgelegtVormerken() {
        guard !zurueckgelegt.isEmpty else { return }
        Task { zurueckgelegtPruefen() }
    }

    /// Leere Blase im Gespräch eines zurückgelegten Entwurfs: den jüngsten davon zurück.
    private func zurueckgelegtPruefen() {
        guard fehlerAuftragWarten == nil, eingabeText.isEmpty, !Diktat.shared.aktiv, !Diktat.shared.schreibtMit else { return }
        guard let i = zurueckgelegt.lastIndex(where: { $0.sitzung == gespraech?.id }) else { return }
        // Eben weggeworfener Auftrag: Sein „Rückgängig“ entfällt gleich, darum bleibt er über die Mitteilung erreichbar.
        if let e = eingesetzt, geleerterText == e.text {
            FehlerAuftrag.ablegen(e.kennung, e.text)
            log("oberflaeche", "Verworfener Reparaturauftrag bleibt über die Mitteilung erreichbar", wo: "Fehlermitteilung")
        }
        eingesetzt = nil
        let z = zurueckgelegt.remove(at: i)
        eingabeText = z.text
        log("oberflaeche", "Zurückgelegter Entwurf wieder da", wo: "Fehlermitteilung")
    }

    private func entwurfOderNeu() -> Gespraech {
        Task { await McpKlient.shared.kontextVorladen() }
        if let g = gespraech, g.nachrichten.isEmpty, !g.arbeitet { return g }
        return GespraechsSpeicher.shared.neu()
    }

    /// Ja auf die Frage nach dem Senden: löscht nur den Eintrag der Ablage, der Text in der Eingabe bleibt.
    func gesendetenPromptLoeschen(_ p: PromptEintrag) {
        Task {
            // Über die feste Kennung und nur bei unverändertem Text: Eine inzwischen geänderte Fassung bleibt stehen.
            let r = await AblageAbgleich.shared.werkzeug("prompt_speichern", ["aktion": "loeschen", "nummer": p.nummer, "erstellt": p.erstellt, "text": p.text])
            if let r, r.fehler { promptLoeschenFehler = r.text; return }
            log("ablage", "Gesendeten Prompt gelöscht", wo: "Ablage/Prompts")
        }
    }

    func oeffne(_ g: Gespraech) {
        gespraech = g
        bereich = .gespraech
    }

    /// Entwerfen im Drucker-Skill nur mit GPT-6.3 Astra (Handy `astraFuerCad`): Modellwahl umstellen, Hinweis im offenen Gespräch; ohne ChatGPT-Anmeldung
    /// eine Meldung und nichts starten.
    func astraFuerCad() async -> Bool {
        guard await CodexAnmeldung.shared.angemeldet else {
            let a = NSAlert()
            a.messageText = "Drucker-Skill"
            a.informativeText = "Die Auswertung mit Astra im Drucker-Skill läuft nur über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden."
            a.runModal()
            return false
        }
        guard JarvisAgent.astraEinstellen() else { return true }
        if let g = gespraech, !g.arbeitet, !g.nachrichten.isEmpty {
            g.nachrichten.append(Nachricht(rolle: .hinweis, text: AstraPflicht.hinweis))
            g.speichern()
        } else {
            let a = NSAlert()
            a.messageText = "Drucker-Skill"
            a.informativeText = AstraPflicht.hinweis
            a.runModal()
        }
        return true
    }

    /// Übergabe aus dem Drucker-Skill: wie der Reparaturauftrag ein neues Gespräch mit dem vorbereiteten Programmierauftrag in der Blase
    /// (Frank ergänzt, was geändert werden soll, und sendet selbst). Die Dateien liegen in der Ablage; der Text nennt Titel und Ordner.
    func cadAnProgrammierer(_ text: String) {
        fensterZeigen()
        // Vorhandene Eingabe geht nie verloren: zurücklegen, mit ihrem Gespräch.
        if !eingabeText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { zurueckgelegt.append(.init(sitzung: gespraech?.id, text: eingabeText)) }
        let rueckgaengig = geleerterText
        eingabeText = ""
        programmierVorwahlSchliessen()
        startOeffnen(spracheBeenden: false)
        eingabeText = ProgrammierVorspann.mitAuftrag(text)
        geleerterText = rueckgaengig
        blaseFokus += 1
        log("oberflaeche", "Übergabe aus dem Drucker-Skill vorbereitet", wo: "Drucker-Skill")
    }

    /// Das Video für die nächste Frage (Plus → „Video“, Handy 1.8.1061): nur ein Verweis auf die Datei, sie wird nicht kopiert.
    var video: VideoVerweis? { didSet { if video != oldValue { videoVorschau = nil; if video != nil { anhangFehler = nil } } } }
    /// Vorschaubild der Videokachel (nil, solange es lädt oder wenn es nicht geht).
    private(set) var videoVorschau: Data?
    /// Ein Anhang ließ sich nicht übernehmen (etwa ein Videoformat, das der Mac nicht dekodiert): die Blase zeigt es an.
    var anhangFehler: String?

    /// Hängt ein Video an: prüft gleich, ob der Mac es öffnen und dekodieren kann, und meldet es sonst sofort.
    func videoAnhaengen(_ url: URL) async {
        anhangFehler = nil
        do {
            let v = try await VideoVerweis.anhaengen(url)
            video = v
            let bild = await VideoQuelle.vorschau(v.pfad, info: v.info, kante: 280)
            if video == v { videoVorschau = bild }
        } catch let f as VideoFehler {
            anhangFehler = f.text
        } catch {
            log("fehler", "Video ließ sich nicht anhängen", wo: "Eingabeblase", fehler: error.localizedDescription, ursache: error)
            anhangFehler = "Das Video lässt sich nicht öffnen (Datei nicht mehr erreichbar oder Format unbekannt)."
        }
    }

    /// Text an Jarvis schicken (aus Zentrale, Menüleiste oder Chat).
    func sende(_ text: String, gesprochen: Bool = false, bild: Data? = nil, video: VideoVerweis? = nil) {
        programmierVorwahlSchliessen()
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty || bild != nil || video != nil else { return }
        log("gespraech", "Frage an Jarvis: \(t.prefix(500))", wo: gesprochen ? "Sprache" : "Texteingabe")
        let g = gespraech ?? GespraechsSpeicher.shared.neu()
        gespraech = g
        bereich = .gespraech
        fragenNummer += 1
        let nr = fragenNummer
        fragen[nr] = (g.id, Task {
            let antwort = await JarvisAgent.shared.frage(t.isEmpty ? (video != nil ? JarvisAgent.videoPlatzhalter : JarvisAgent.anhangPlatzhalter) : t,
                                                         in: g, gesprochen: gesprochen, bild: bild, video: video)
            fragen[nr] = nil
            if gesprochen && Einstellungen.shared.vorlesen && !Task.isCancelled { await Stimme.shared.sprich(antwort) }
        })
    }

    /// Stopp-Knopf wie am Handy: solange Jarvis in diesem Gespräch an einer Frage aus der Blase arbeitet oder das Sprachgespräch antwortet oder spricht.
    func abbrechbar(_ g: Gespraech) -> Bool {
        let s = SprachSchleife.shared
        if s.gespraech === g && (s.zustand == .denkt || s.zustand == .spricht) { return true }
        return g.arbeitet && fragen.values.contains { $0.gespraech == g.id }
    }

    func abbrechen(_ g: Gespraech) {
        gespraechBeendet(g)
        log("gespraech", "Antwort abgebrochen", wo: "Eingabeblase")
    }

    /// Laufende Fragen und das Sprachgespräch dieses Gesprächs enden, etwa beim Löschen.
    func gespraechBeendet(_ g: Gespraech) {
        for f in fragen.values where f.gespraech == g.id { f.aufgabe.cancel() }
        MacDialoge.vormerkungLoeschen()
        if SprachSchleife.shared.gespraech === g && SprachSchleife.shared.zustand != .aus { SprachSchleife.shared.beenden() }
    }

    func sprechen() { kuerzelSprechen() }

    /// Live-Knopf wie am Handy (`AppViewModel.liveTippen`): startet dieselbe Gesprächsschleife wie „Hey Jarvis“ in der geöffneten App
    /// (zuhören, antworten, vorlesen, wieder zuhören); läuft sie, beendet ein Klick sie. Ein zweites Echtzeit-Gespräch gibt es nicht mehr.
    func live() {
        if SprachSchleife.shared.zustand != .aus { SprachSchleife.shared.beenden(); log("sprache", "Live-Modus per Knopf beendet"); return }
        log("sprache", "Live-Modus per Knopf gestartet")
        Task { await McpKlient.shared.kontextVorladen() }
        let g = bereich == .gespraech ? (gespraech ?? GespraechsSpeicher.shared.neu()) : entwurfOderNeu()
        gespraech = g
        bereich = .gespraech
        SprachSchleife.shared.starten(in: g, inApp: true)
    }

    func fensterZeigen() {
        if NSApp.isHidden { NSApp.unhide(nil) }
        NSApp.activate()
        // Offene Fernwartungen bleiben, wo sie sind: Gemeint ist Jarvis selbst.
        for w in eigeneFenster {
            if w.isMiniaturized { w.deminiaturize(nil) }
            w.makeKeyAndOrderFront(nil)
        }
        // Geschlossen gibt es kein Fenster mehr zum Zeigen: Das erneute Öffnen der App legt es wieder an.
        Task {
            try? await Task.sleep(for: .milliseconds(200))
            guard !eigeneFenster.contains(where: \.isVisible) else { return }
            if let hauptfensterOeffnen { hauptfensterOeffnen() } else { NSWorkspace.shared.open(Bundle.main.bundleURL) }
        }
    }

    /// Ist Jarvis wirklich vorn? Dann ist die Blase unten die Anzeige, sonst die Pille. Eine Fernwartung davor verdeckt die Blase.
    var fensterVorn: Bool {
        // mainWindow statt keyWindow: Auch eine Rückfrage über der Fernwartung gehört zu ihr.
        NSApp.isActive && !(NSApp.mainWindow is FernwartungsFenster) && eigeneFenster.contains { $0.isVisible && !$0.isMiniaturized }
    }

    /// Bildschirm gesperrt oder im Ruhezustand: NSApp.isActive kann dann weiter true sein.
    static var bildschirmAus: Bool {
        let sitzung = CGSessionCopyCurrentDictionary() as? [String: Any]
        return sitzung?["CGSSessionScreenIsLocked"] as? Bool == true || CGDisplayIsAsleep(CGMainDisplayID()) != 0
    }

    /// „Hey Jarvis“: wie am Handy. Ist Jarvis vorn, geht das offene Gespräch weiter, sonst beginnt ein neues im Hintergrund mit der Pille.
    func weckwortErkannt() {
        guard SprachSchleife.shared.zustand == .aus else { return }
        log("sprache", "Weckwort erkannt")
        sprachgespraechStarten()
    }

    private func sprachgespraechStarten() {
        Task { await McpKlient.shared.kontextVorladen() }
        guard fensterVorn else {
            // Im Hintergrund bleibt die Ansicht, wie sie ist: Ein Fehlalarm darf nichts Offenes verdrängen. Klick auf die Pille oder die Rückkehr zu Jarvis zeigt das Gespräch.
            SprachSchleife.shared.starten(in: GespraechsSpeicher.shared.neu())
            return
        }
        let g = bereich == .gespraech ? (gespraech ?? GespraechsSpeicher.shared.neu()) : entwurfOderNeu()
        gespraech = g
        bereich = .gespraech
        SprachSchleife.shared.starten(in: g, inApp: true)
    }

    // MARK: Sprachpille

    /// Sichtbar im Gesprächsmodus, wenn Jarvis nicht vorn ist.
    func pilleAbgleichen() {
        pille.setze(sichtbar: SprachSchleife.shared.zustand != .aus && !fensterVorn)
    }

    /// Damit die Pille nicht auf dem Bildschirmfoto landet, das sie gerade angestoßen hat.
    func pilleFuerAufnahme(ausblenden: Bool) async {
        await pille.fuerAufnahme(ausblenden: ausblenden)
    }

    /// Klick auf die Pille: öffnet Jarvis mit dem laufenden Gespräch.
    func pilleOeffnen() {
        if let g = SprachSchleife.shared.gespraech { gespraech = g; bereich = .gespraech }
        fensterZeigen()
    }

    private func fensterBeobachten() {
        appVorn = NSApp.isActive
        let nc = NotificationCenter.default
        for name in [NSApplication.didBecomeActiveNotification, NSApplication.didResignActiveNotification, NSWindow.didMiniaturizeNotification,
                     NSWindow.didDeminiaturizeNotification, NSWindow.willCloseNotification, NSWindow.didBecomeKeyNotification] {
            nc.addObserver(forName: name, object: nil, queue: .main) { _ in
                // Einen Schritt später: Beim Schließen zählt das Fenster in diesem Moment noch als sichtbar.
                DispatchQueue.main.async {
                    MainActor.assumeIsolated {
                        let s = AppSteuerung.shared
                        if s.appVorn != NSApp.isActive { s.appVorn = NSApp.isActive }
                        s.pilleAbgleichen()
                        let vorn = s.fensterVorn, zurueck = vorn && !s.warVorn
                        s.warVorn = vorn
                        // Zurück in Jarvis, während das Gespräch im Hintergrund schon Inhalt hat: Es erscheint.
                        if zurueck, let g = SprachSchleife.shared.gespraech, SprachSchleife.shared.zustand != .aus, !g.nachrichten.isEmpty, s.gespraech !== g {
                            s.gespraech = g
                            s.bereich = .gespraech
                        }
                    }
                }
            }
        }
    }

    // MARK: Globales Tastenkürzel ⌥⌘J = sprechen, ⌥⌘K = Fenster

    func kuerzelRegistrieren() {
        guard hotKeyRefs.isEmpty else { return }
        if !hotKeyHandler {
            hotKeyHandler = true
            var typ = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
            InstallEventHandler(GetApplicationEventTarget(), { _, ereignis, _ in
                var id = EventHotKeyID()
                GetEventParameter(ereignis, EventParamName(kEventParamDirectObject), EventParamType(typeEventHotKeyID), nil,
                                  MemoryLayout<EventHotKeyID>.size, nil, &id)
                MainActor.assumeIsolated {
                    if id.id == 1 { AppSteuerung.shared.kuerzelSprechen() } else { AppSteuerung.shared.fensterZeigen() }
                }
                return noErr
            }, 1, &typ, nil, nil)
        }
        for (taste, nr) in [(kVK_ANSI_J, UInt32(1)), (kVK_ANSI_K, UInt32(2))] {
            var ref: EventHotKeyRef?
            RegisterEventHotKey(UInt32(taste), UInt32(cmdKey | optionKey), EventHotKeyID(signature: OSType(0x4A525653), id: nr),
                                GetApplicationEventTarget(), 0, &ref)
            if let ref { hotKeyRefs.append(ref) }
        }
    }

    func kuerzelAbmelden() {
        hotKeyRefs.forEach { UnregisterEventHotKey($0) }
        hotKeyRefs = []
    }

    func kuerzelSprechen() {
        if SprachSchleife.shared.zustand != .aus { SprachSchleife.shared.beenden(); return }
        sprachgespraechStarten()
    }
}
