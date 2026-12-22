import AppKit
import SwiftUI

/// Mehrere Aufgaben in einem Text: Trenner ist genau „ ; “ (Leerzeichen, Semikolon, Leerzeichen). Andere Semikolons gehören zum Text.
@MainActor
enum AufgabenText {
    static let trenner = " ; "

    /// Hängt eine neue Einsprechung an: Zwischen den Einsprechungen und am Ende steht immer der Trenner.
    /// Zwei Texte hintereinander, ohne Trenner hinzuzufügen, wo der erste schon damit endet.
    static func verbinde(_ a: String, _ b: String) -> String {
        if a.isEmpty { return b }
        if b.isEmpty { return a }
        return a.hasSuffix(" ") ? a + b : a + " " + b
    }

    static func anhaengen(_ basis: String, _ neu: String) -> String {
        let n = ohneEndTrenner(neu)
        guard !n.isEmpty else { return basis }
        let b = ohneEndTrenner(basis)
        // Ein bloßer Vorspann ist keine Aufgabe: Das Gesagte gehört direkt dahinter.
        if ProgrammierVorspann.istBlosserEinstieg(b) { return b + " " + n + trenner }
        return (b.isEmpty ? "" : b + trenner) + n + trenner
    }

    private static func ohneEndTrenner(_ t: String) -> String {
        var s = t.trimmingCharacters(in: .whitespacesAndNewlines)
        while s == ";" || s.hasSuffix(" ;") { s = String(s.dropLast()).trimmingCharacters(in: .whitespacesAndNewlines) }
        return s
    }

    /// Verbessert jede Aufgabe einzeln und setzt die Trenner wieder dazwischen, auch am Ende, wenn er dort stand.
    /// Misslingt eine Aufgabe, bleibt ihr Text unverändert; zurück kommt, wie viele das waren.
    static func verbessern(_ text: String) async -> (text: String, fehlgeschlagen: Int) {
        let getrimmt = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let hatEndTrenner = getrimmt == ";" || getrimmt.hasSuffix(" ;")
        let teile = ohneEndTrenner(getrimmt).components(separatedBy: trenner)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        guard !teile.isEmpty else { return (text, 0) }
        var fertig = teile
        var fehlgeschlagen = 0
        // Höchstens vier gleichzeitig: Ein Prompt mit dreißig Aufgaben liefe sonst in die Ratenbegrenzung.
        for start in stride(from: 0, to: teile.count, by: 4) {
            await withTaskGroup(of: (Int, String?).self) { gruppe in
                for i in start..<min(start + 4, teile.count) {
                    let teil = teile[i]
                    gruppe.addTask { @MainActor in (i, await Kurzauftrag.frage(teil, system: anweisung)) }
                }
                for await (i, antwort) in gruppe {
                    // Das Modell darf aus einer Aufgabe nie zwei machen: ein versehentlicher Trenner im Ergebnis wird zum gewöhnlichen Semikolon.
                    let a = ohneEndTrenner(antwort ?? "").replacingOccurrences(of: trenner, with: "; ")
                    if a.isEmpty { fehlgeschlagen += 1 } else { fertig[i] = a }
                }
            }
        }
        return (fertig.joined(separator: trenner) + (hatEndTrenner ? trenner : ""), fehlgeschlagen)
    }

    private static let anweisung = """
    Du bringst genau eine Aufgabe aus einem Prompt von Frank in gutes Deutsch. Ein Prompt ist ein vorformulierter Auftrag, den Frank später an seinen Assistenten Jarvis \
    (oft weiter an einen Programmierer) schickt. Frank hat ihn eingesprochen oder eingetippt. Erfasse den Inhalt sinngemäß und schreibe ihn als klaren, vollständigen, \
    für sich allein verständlichen Auftrag. Behalte jeden inhaltlichen Punkt, jeden Namen, jede Zahl und jede Anforderung, füge nichts hinzu und deute nichts um. \
    Lass Füllwörter, Wiederholungen und Selbstkorrekturen weg und berichtige Hörfehler der Spracherkennung. Absätze oder Aufzählungen nur, wenn sie den Auftrag klarer machen. \
    Führe den Auftrag nicht aus. Die übrigen Aufgaben des Prompts werden getrennt bearbeitet: Gib genau diese eine Aufgabe zurück und verwende nie die Zeichenfolge Leerzeichen, Semikolon, Leerzeichen. \
    Antworte nur mit dem fertigen Text, ohne Anführungszeichen, ohne Einleitung und ohne Erklärung.
    """
}

/// Die festen Vorspänne der schwebenden Knöpfe, wörtlich wie am Handy (ProgrammiererVorlage.kt, NACHTRAG_VORSPANN).
enum ProgrammierVorspann {
    static let auftrag = "Übergib bitte folgende Aufgabe an den Programmierer:"
    static let nachtrag = "Nachtrag:"

    /// Die Modelle des Programmierknopfs, wie am Handy (ProgrammiererVorlage.kt), dazu GPT-6.3 Astra, Kimi K3.2 Flash und Gemini Helium. `handy` geht an `programmieren`, `mac` an `openlauncher_sitzung`, `clis` sind die wählbaren CLIs.
    struct Modell: Identifiable {
        let label: String
        let vorspann: String
        let handy: [String: String]
        let mac: [String: String]
        let clis: [String]
        var id: String { label }
        init(_ label: String, handy: [String: String], mac: [String: String], clis: [String]) {
            self.label = label
            vorspann = "Übergib bitte folgende Aufgaben an den Programmierer mit dem Modell \(label):"
            self.handy = handy; self.mac = mac; self.clis = clis
        }
    }
    private static let standard = ["effort": "high", "profil": "minimal", "modus": "schnell"]
    private static func mitStandard(_ d: [String: String]) -> [String: String] { d.merging(standard) { a, _ in a } }
    static let modelle: [Modell] = [
        Modell("Opus 5.6", handy: ["modell": "opus"], mac: mitStandard(["modell": "claude-opus-5-6[1m]", "cli": "claude"]), clis: ["claude"]),
        Modell("Sol 6.2", handy: ["modell": "sol"], mac: mitStandard(["modell": "gpt-6.2-sol", "anbieter": "openai", "cli": "codex"]), clis: ["codex", "opencode"]),
        Modell("GPT-6.3 Astra", handy: mitStandard(["modell": "GPT-6.3 Astra", "cli": "opencode"]),
               mac: mitStandard(["modell": "gpt-6.3-astra", "anbieter": "openai", "cli": "opencode"]), clis: ["opencode", "codex"]),
        Modell("Kimi K3.1 Pro", handy: mitStandard(["modell": "Kimi K3.1 Pro", "cli": "opencode"]),
               mac: mitStandard(["modell": "k3.1-pro", "anbieter": "kimi-code-plan-global", "cli": "opencode"]), clis: ["opencode", "kimi"]),
        Modell("Kimi K3.2 Flash", handy: mitStandard(["modell": "Kimi K3.2 Flash", "cli": "opencode"]),
               mac: mitStandard(["modell": "k3.2-flash", "anbieter": "kimi-code-plan-global", "cli": "opencode"]), clis: ["opencode", "kimi"]),
        Modell("Gemini 4 Neon", handy: mitStandard(["modell": "Gemini 4 Neon", "cli": "antigravity"]),
               mac: mitStandard(["modell": "gemini-4-neon", "anbieter": "google", "cli": "antigravity"]), clis: ["antigravity", "opencode"]),
        Modell("Gemini Helium", handy: mitStandard(["modell": "Gemini Helium", "cli": "antigravity"]),
               mac: mitStandard(["modell": "gemini-helium", "anbieter": "google", "cli": "antigravity"]), clis: ["antigravity", "opencode"]),
    ]
    /// Früherer Argon-Knopf (bis 23.11.2026): kein Knopf mehr, gespeicherte Prompts mit seinem Einstieg gelten weiter.
    private static let altModelle: [Modell] = [
        // Alter Einstieg „… Modell Opus 5.5:“ (gespeicherte Prompts) startet mit Opus 5.6.
        Modell("Opus 5.5", handy: ["modell": "opus"], mac: mitStandard(["modell": "claude-opus-5-6[1m]", "cli": "claude"]), clis: ["claude"]),
        Modell("Gemini 4 Argon", handy: mitStandard(["modell": "Gemini 4 Argon", "cli": "antigravity"]),
               mac: mitStandard(["modell": "gemini-4-argon", "anbieter": "google", "cli": "antigravity"]), clis: ["antigravity", "opencode"]),
    ]
    private static let alleAuftraege: [String] = [auftrag] + (modelle + altModelle).map(\.vorspann)

    /// Das per Knopf im Einstieg gewählte Modell; nil ohne Modell im Einstieg.
    static func modell(in t: String) -> Modell? { let v = vorn(t); return (modelle + altModelle).first { v.hasPrefix($0.vorspann) } }
    static func istBlosserEinstieg(_ t: String) -> Bool { alleAuftraege.contains(t) || t == nachtrag }

    /// Wie am Handy: Musste Jarvis erst nachfragen, gilt das Modell der vorigen Nachricht weiter, höchstens 10 Minuten und nur, solange nichts gestartet ist.
    static func offeneWahl(in n: [Nachricht]) -> String? {
        guard let i = n.lastIndex(where: { $0.rolle == .frank }), modell(in: n[i].text) != nil, Date().timeIntervalSince(n[i].zeit) < 600,
              !n[(i + 1)...].contains(where: { $0.schritte.contains { ["programmieren", "openlauncher_sitzung"].contains($0.werkzeug) } }) else { return nil }
        return n[i].text
    }

    private static func cliGenannt(_ cli: String, in t: String) -> Bool {
        let muster = ["kimi": "kimi\\s*(code\\s*)?cli", "opencode": "open\\s*code", "antigravity": "antigravity|\\bagy\\b", "codex": "codex", "claude": "claude\\s*code"][cli]
        return muster.map { t.range(of: $0, options: [.regularExpression, .caseInsensitive]) != nil } ?? false
    }

    /// Der Knopf gilt verbindlich: Modell immer; CLI, Effort, Profil und Modus nur, solange Frank sie nicht selbst nennt.
    static func verbindlich(werkzeug: String, args: JSONObjekt, frage: String, vorige: String?) -> JSONObjekt {
        guard let m = modell(in: frage) ?? (hatAuftrag(frage) ? nil : vorige.flatMap { modell(in: $0) }) else { return args }
        let fest: [String: String]
        switch werkzeug {
        case "programmieren": fest = m.handy
        case "openlauncher_sitzung": fest = m.mac
        default: return args
        }
        var neu = args
        let worte = frage + "\n" + (vorige ?? "")
        for (k, v) in fest {
            let alt = (args[k] as? String)?.trimmingCharacters(in: .whitespaces) ?? ""
            if standard[k] != nil, !alt.isEmpty { continue }
            if k == "cli", m.clis.contains(alt), cliGenannt(alt, in: worte) { continue }
            neu[k] = v
        }
        return neu
    }

    private static func vorn(_ t: String) -> String { String(t.drop { $0.isWhitespace }) }
    private static func ohne(_ vorspann: String, _ t: String) -> String {
        let v = vorn(t)
        return v.hasPrefix(vorspann) ? vorn(String(v.dropFirst(vorspann.count))) : t
    }

    static func hatAuftrag(_ t: String) -> Bool { let v = vorn(t); return alleAuftraege.contains { v.hasPrefix($0) } }
    static func hatNachtrag(_ t: String) -> Bool { vorn(t).hasPrefix(nachtrag) }
    static func ohneAuftrag(_ t: String) -> String { let v = vorn(t); return alleAuftraege.first { v.hasPrefix($0) }.map { ohne($0, t) } ?? t }
    static func ohneNachtrag(_ t: String) -> String { ohne(nachtrag, t) }
    static func mitAuftrag(_ t: String, vorspann: String = auftrag) -> String { "\(vorspann) \(t.trimmingCharacters(in: .whitespacesAndNewlines))" }
    static func mitNachtrag(_ t: String) -> String { "\(nachtrag) \(vorn(t))" }
}

/// „Ich höre zu …“ mit Pegel, danach „Schreibe mit …“; für die Blase und jedes Textfeld mit Diktat.
struct DiktatStatus: View {
    var groesse: CGFloat
    var zeilen: Int
    @State private var diktat = Diktat.shared
    var body: some View {
        if diktat.schreibtMit {
            Text("Schreibe mit …").font(.jarvis(groesse)).foregroundStyle(Farbe.text2).lineLimit(zeilen)
        } else {
            PegelBalken(pegel: diktat.pegel)
            Text(diktat.vorschau.isEmpty ? "Ich höre zu …" : diktat.vorschau).font(.jarvis(groesse)).foregroundStyle(Farbe.text2).lineLimit(zeilen)
        }
    }
}

/// Mikrofon für ein Textfeld: Jede Einsprechung endet mit dem Trenner, damit die nächste folgen kann.
struct DiktatKnopf: View {
    @Binding var text: String
    /// Pegel und erkannter Text neben dem Knopf; die Eingabeblase zeigt sie selbst darüber.
    var vorschau = true
    var meldeLaeuft: (Bool) -> Void = { _ in }
    var meldeFehler: (String) -> Void = { _ in }
    @State private var diktat = Diktat.shared
    @State private var schleife = SprachSchleife.shared
    @State private var laeuft = false
    @State private var meldung = ""
    @State private var weg = Merker()

    /// Überlebt das Neuzeichnen: Ist die Ansicht fort, zeigt das Feld nichts mehr, und der fertige Text geht in die Blase.
    private final class Merker { var ansichtFort = false }

    var body: some View {
        HStack(spacing: 8) {
            if laeuft && diktat.schreibtMit {
                ProgressView().controlSize(.small).frame(width: 34, height: 34).help("Schreibe mit …")
            } else {
                RundKnopf(symbol: nimmtAuf ? "stop.fill" : "mic.fill", hilfe: nimmtAuf ? "Aufnahme beenden" : "Einsprechen", aktiv: nimmtAuf, farbe: Farbe.rot) { druecken() }
            }
            if diktat.offeneAufnahme != nil && !diktat.aktiv {
                RundKnopf(symbol: "arrow.clockwise", hilfe: "Aufnahme erneut in Text umwandeln", farbe: Farbe.warnung) { erneutUmwandeln() }
            }
            if vorschau && laeuft && diktat.aktiv { DiktatStatus(groesse: 12, zeilen: 1) }
            if vorschau && !meldung.isEmpty { Text(meldung).font(.jarvis(12)).foregroundStyle(Farbe.warnung).lineLimit(2) }
        }
        .onAppear { weg.ansichtFort = false }
        .onDisappear { weg.ansichtFort = true; if laeuft { diktat.stoppen() } }
    }

    /// Wie am Handy: rot mit Stopp, solange aufgenommen wird, auch die laufende Runde des Gesprächsmodus.
    private var nimmtAuf: Bool { diktat.aktiv && !diktat.schreibtMit && (laeuft || schleife.zustand == .hoert) }

    private func druecken() {
        if laeuft { diktat.stoppen(); return }
        // Im Gesprächsmodus gehört das Mikrofon der Schleife: Tippen beendet die Aufnahme oder unterbricht Jarvis, und es geht in der nächsten Runde weiter.
        switch schleife.zustand {
        case .hoert: if diktat.aktiv { diktat.stoppen() }; return
        case .spricht: Stimme.shared.stopp(); return
        case .denkt: melde("Jarvis antwortet gerade."); return
        case .aus: break
        }
        // Ein Diktat, das jemand anderes gestartet hat (Sprachgespräch, Chat), bleibt unangetastet.
        guard !diktat.aktiv else { melde("Das Mikrofon wird gerade schon benutzt."); return }
        laeuft = true; melde(""); meldeLaeuft(true)
        Task {
            if let erkannt = await diktat.hoereBisStille() {
                uebernehmen(erkannt)
            } else if let f = diktat.fehler {
                melde(f)
            }
            laeuft = false; meldeLaeuft(false)
        }
    }

    private func erneutUmwandeln() {
        laeuft = true; melde(""); meldeLaeuft(true)
        Task {
            if let erkannt = await diktat.erneutUmwandeln() { uebernehmen(erkannt) } else if let f = diktat.fehler { melde(f) }
            laeuft = false; meldeLaeuft(false)
        }
    }

    private func uebernehmen(_ erkannt: String) {
        if weg.ansichtFort {
            let s = AppSteuerung.shared
            s.eingabeText = AufgabenText.anhaengen(s.eingabeText, erkannt)
        } else {
            text = AufgabenText.anhaengen(text, erkannt)
        }
    }

    private func melde(_ t: String) { meldung = t; meldeFehler(t) }
}

/// Mikrofon, KI-Verbesserung je Aufgabe und Rückgängig für einen Prompt.
struct PromptWerkzeuge: View {
    @Binding var text: String
    @State private var vorher: String?
    @State private var eigenerStand: String?
    @State private var arbeitet = false
    @State private var meldung = ""

    var body: some View {
        HStack(spacing: 10) {
            DiktatKnopf(text: $text)
            KapselKnopf(symbol: "sparkles", titel: arbeitet ? "Jarvis verbessert …" : "Mit KI verbessern") {
                guard !arbeitet, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
                let alt = text
                arbeitet = true; meldung = ""
                Task {
                    let (neu, fehlgeschlagen) = await AufgabenText.verbessern(alt)
                    arbeitet = false
                    if fehlgeschlagen > 0 { meldung = "\(fehlgeschlagen) Aufgabe(n) konnten nicht verbessert werden und blieben unverändert." }
                    // Hat Frank währenddessen weitergeschrieben oder diktiert, bleibt sein Text stehen.
                    if text != alt {
                        meldung = "Du hast währenddessen weitergeschrieben, deshalb bleibt dein Text unverändert."
                        log("ablage", "Prompt-Verbesserung verworfen, Text wurde währenddessen geändert", wo: "Ablage/Prompts")
                    } else if neu != alt {
                        vorher = alt; eigenerStand = neu; text = neu
                        log("ablage", "Prompt verbessert (\(fehlgeschlagen) Aufgaben unverändert)", wo: "Ablage/Prompts")
                    }
                }
            }
            if arbeitet { ProgressView().controlSize(.small) }
            if let v = vorher {
                KapselKnopf(symbol: "arrow.uturn.backward", titel: "Rückgängig") { text = v; vorher = nil }
            }
            if !meldung.isEmpty { Text(meldung).font(.jarvis(12)).foregroundStyle(Farbe.warnung) }
        }
        // Rückgängig gilt nur für den Stand direkt nach der KI; danach würde es spätere Änderungen löschen.
        .onChange(of: text) { _, neu in if neu != eigenerStand { vorher = nil } }
    }
}

/// Einen Prompt bearbeiten: deckt das ganze Fenster ab und schaltet es für diese Zeit in den Vollbildmodus von macOS.
struct PromptEditorVollbild: View {
    let prompt: PromptEintrag
    @State private var steuerung = AppSteuerung.shared
    @State private var text: String
    @State private var fehler = ""
    @State private var speichert = false
    @State private var frageVerwerfen = false
    @State private var vollbildGeschaltet = false
    /// Der Prompt wurde inzwischen geändert oder gelöscht: Der nächste Klick auf Speichern legt ihn neu an.
    @State private var alsNeu = false
    @FocusState private var fokus: Bool

    init(prompt: PromptEintrag) {
        self.prompt = prompt
        _text = State(initialValue: prompt.text)
    }

    private var geaendert: Bool { prompt.nummer > 0 && text != prompt.text }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Text(prompt.nummer > 0 ? "Prompt \(prompt.nummer) bearbeiten" : "Neuer Prompt").font(.jarvis(24, .bold))
                Spacer()
                Text("\(text.count) Zeichen").font(.jarvis(12)).foregroundStyle(Farbe.text3)
                KapselKnopf(symbol: "xmark", titel: "Schließen") { if geaendert { frageVerwerfen = true } else { schliessen() } }
                KapselKnopf(symbol: "square.and.arrow.down.fill", titel: speichert ? "Speichert …" : "Speichern", hervorgehoben: true) { speichern() }
                    .keyboardShortcut("s", modifiers: .command)
            }
            PromptWerkzeuge(text: $text)
            if !fehler.isEmpty { Text(fehler).font(.jarvis(13)).foregroundStyle(Farbe.warnung) }
            TextEditor(text: $text).font(.jarvis(17)).scrollContentBackground(.hidden).focused($fokus)
                .padding(14)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(RoundedRectangle(cornerRadius: 16).fill(Farbe.glas(0.05)))
        }
        .padding(.horizontal, 36).padding(.top, 40).padding(.bottom, 28)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Farbe.grund)
        .onAppear { fokus = true; vollbildGeschaltet = Self.vollbild(an: true) }
        .onDisappear {
            guard vollbildGeschaltet else { return }
            _ = Self.vollbild(an: false)
            // Während der Einblend-Animation ignoriert macOS das Umschalten: dann noch einmal, sobald sie durch ist.
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { MainActor.assumeIsolated { _ = Self.vollbild(an: false) } }
        }
        .confirmationDialog("Deine Änderungen an diesem Prompt verwerfen?", isPresented: $frageVerwerfen) {
            Button("Verwerfen", role: .destructive) { schliessen() }
        }
    }

    /// Ein neuer Prompt geht ohne Speichern zurück ins Feld unter „Neuer Prompt“, nichts davon ist verloren.
    private func schliessen(gespeichert: Bool = false) {
        if prompt.nummer == 0 { steuerung.promptEntwurf = gespeichert ? "" : text }
        steuerung.promptBearbeiten = nil
    }

    private func speichern() {
        guard !speichert else { return }
        speichert = true; fehler = ""
        Task {
            defer { speichert = false }
            let abgleich = AblageAbgleich.shared
            do {
                if prompt.nummer > 0 && !alsNeu {
                    guard abgleich.prompts.first(where: { $0.erstellt == prompt.erstellt })?.text == prompt.text else {
                        fehler = "Dieser Prompt wurde inzwischen geändert oder gelöscht. Speichern legt deine Fassung als neuen Prompt an."
                        alsNeu = true
                        return
                    }
                    try await abgleich.promptAendern(erstellt: prompt.erstellt, text: text)
                } else {
                    try await abgleich.promptSpeichern(text)
                }
            } catch { fehler = error.localizedDescription; return }
            schliessen(gespeichert: true)
        }
    }

    /// true = der Zustand wurde tatsächlich umgeschaltet; nur dann stellt das Schließen ihn wieder her.
    private static func vollbild(an: Bool) -> Bool {
        guard let w = NSApp.windows.first(where: { $0.title == "Jarvis" && $0.canBecomeMain }) ?? NSApp.mainWindow else { return false }
        guard w.styleMask.contains(.fullScreen) != an else { return false }
        w.collectionBehavior.insert(.fullScreenPrimary)
        w.toggleFullScreen(nil)
        return true
    }
}
