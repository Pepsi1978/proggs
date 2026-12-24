import AppKit
import AVFoundation
import Foundation
import Observation

// SCHNITTSTELLE (fest): Die Oberfläche nutzt genau diese Typen und Mitglieder.

// MARK: - Stimme (Vorlesen)

/// Sprachausgabe mit allen Anbietern der Android-App (Edge, Chirp 3 HD, Gemini 3.8 Flash/Lite, Azure, Alibaba, eigene
/// Stimme) satzweise und lückenlos, Rückfallkette wie am Handy, zuletzt die beste deutsche Systemstimme. Während des Sprechens ruht das Weckwort (kein Selbstauslösen).
@MainActor @Observable final class Stimme: NSObject, AVSpeechSynthesizerDelegate {
    static let shared = Stimme()
    private(set) var spricht = false
    private(set) var pegel: Float = 0          // 0…1 für die Animation

    private var generation = 0
    private var engine: AVAudioEngine?
    private var spieler: AVAudioPlayerNode?
    private let format = AVAudioFormat(standardFormatWithSampleRate: 24000, channels: 1)!
    private var geplant = 0
    private var gespielt = 0
    private let system = AVSpeechSynthesizer()
    private var systemFertig: CheckedContinuation<Void, Never>?
    private var pegelUhr: Timer?

    /// Stimmen des gewählten Anbieters (Kennung, Anzeigename), Favoriten oben – für einfache Auswahllisten.
    var stimmen: [(id: String, name: String)] {
        let v = VorleseEinstellungen.shared
        return v.stimmenListe(v.anbieter).map { st in
            (st.id, "\(v.favoriten.contains(st.id) ? "★ " : "")\(st.name) (\(st.geschlecht == .weiblich ? "weiblich" : "männlich"), \(v.anbieter.kurz))")
        }
    }

    override init() {
        super.init()
        system.delegate = self
    }

    /// Liest den Text vor und kehrt zurück, wenn fertig oder gestoppt.
    func sprich(_ text: String) async { await sprich(text, stimme: nil) }

    /// Hörprobe einer bestimmten Stimme (bestimmt auch den Anbieter).
    func probe(_ stimmeId: String) async {
        let f = DateFormatter(); f.locale = Locale(identifier: "de_DE"); f.dateFormat = "EEEE, d. MMMM"
        await sprich("Hallo Frank, ich bin Jarvis. Heute ist \(f.string(from: Date())), es ist \(Date().formatted(date: .omitted, time: .shortened)) Uhr.",
                     stimme: stimmeId)
    }

    /// Liest mit der gewählten (oder einer Sonder-)Stimme vor; scheitert sie, Rückfallkette, dann Edge, zuletzt die Systemstimme.
    func sprich(_ text: String, stimme sonder: String?) async {
        stopp()
        generation += 1
        let meine = generation
        let sauber = SprechText.fuerStimme(text)
        guard !sauber.isEmpty else { return }
        Weckwort.shared.pausieren()
        defer { Weckwort.shared.fortsetzen() }
        spricht = true
        defer { if generation == meine { spricht = false; pegel = 0 } }

        let stand = VorleseEinstellungen.shared.stand(sonderStimme: sonder)
        if stand.anbieter == .system {
            await sprichSystem(sauber, tempo: stand.tempo(.system), generation: meine)
            return
        }
        let rest = await sprichKette(SprechText.stuecke(sauber), stand: stand, generation: meine)
        guard generation == meine, !rest.isEmpty else { return }
        // Die Ursache melden schon die Sprachausgabe (FehlerMelder) bzw. die Wiedergabe-Fehler: hier keine zweite Mitteilung.
        log("fehler", "Vorlesen: Stimmen oder Wiedergabe gescheitert – Rückfall auf die Systemstimme", melden: false)
        await sprichSystem(rest.joined(separator: " "), tempo: stand.tempo(.system), generation: meine)
    }

    func stopp() {
        generation += 1
        spieler?.stop()
        if system.isSpeaking { system.stopSpeaking(at: .immediate) }
        let k = systemFertig; systemFertig = nil; k?.resume()
        pegelUhr?.invalidate(); pegelUhr = nil
        spricht = false
        pegel = 0
    }

    // MARK: Google Cloud TTS

    private func bereiteEngine() throws -> AVAudioPlayerNode {
        if let spieler, let engine, engine.isRunning { return spieler }
        let e = AVAudioEngine()
        let s = AVAudioPlayerNode()
        e.attach(s)
        e.connect(s, to: e.mainMixerNode, format: format)
        e.mainMixerNode.installTap(onBus: 0, bufferSize: 1024, format: nil) { [weak self] p, _ in
            let wert = min(1, Mikrofon.pegel(p) * 6)
            Task { @MainActor in
                guard let self, self.spricht else { return }
                self.pegel = self.pegel * 0.5 + wert * 0.5
            }
        }
        e.prepare()
        try e.start()
        engine = e; spieler = s
        return s
    }

    /// Beginnt eine Ausgabe, die während der Modellantwort wächst: Der erste Satz klingt schon, während das Modell noch schreibt.
    /// `beiErsterTon` läuft, sobald wirklich etwas zu hören ist.
    func strom(beiErsterTon: (() -> Void)? = nil, stimme sonder: String? = nil) -> VorleseStrom {
        stopp()
        generation += 1
        let meine = generation
        let s = VorleseStrom { [weak self] in
            // Stoppt nur, solange dieser Strom noch der aktuelle ist: Ein später Abbruch darf keine neue Antwort abschneiden.
            if self?.generation == meine { self?.stopp() }
        }
        let quelle = s.stuecke
        s.lauf = Task { [weak self] in
            guard let self else { return }
            Weckwort.shared.pausieren()
            defer { Weckwort.shared.fortsetzen() }
            defer { if generation == meine { spricht = false; pegel = 0 } }
            let stand = VorleseEinstellungen.shared.stand(sonderStimme: sonder)
            var erster = false
            @MainActor func ton() { if !erster { erster = true; spricht = true; beiErsterTon?() } }
            if stand.anbieter == .system {
                for await stueck in quelle {
                    guard generation == meine else { return }
                    ton()
                    await sprichSystem(stueck, tempo: stand.tempo(.system), generation: meine)
                }
                return
            }
            let rest = await sprichKette(quelle, stand: stand, generation: meine, beiErsterTon: ton)
            guard generation == meine, !rest.isEmpty else { return }
            // Die Ursache melden schon die Sprachausgabe (FehlerMelder) bzw. die Wiedergabe-Fehler: hier keine zweite Mitteilung.
        log("fehler", "Vorlesen: Stimmen oder Wiedergabe gescheitert – Rückfall auf die Systemstimme", melden: false)
            ton()
            await sprichSystem(rest.joined(separator: " "), tempo: stand.tempo(.system), generation: meine)
        }
        return s
    }

    /// Hält die Stücke einer Kette, die laufenden Synthesen und wie weit der Strom schon gelesen ist.
    @MainActor private final class KettenLauf {
        var stuecke: [String] = []
        var fertig = false
        var aktuell = 0
        var aufgaben: [Int: Task<AVAudioPCMBuffer?, Never>] = [:]
        let stand: VorleseStand
        let format: AVAudioFormat
        init(stand: VorleseStand, format: AVAudioFormat) { self.stand = stand; self.format = format }

        func sichere(_ i: Int) {
            guard i < stuecke.count, aufgaben[i] == nil else { return }
            let text = stuecke[i], fmt = format, stand = stand
            aufgaben[i] = Task.detached {
                do {
                    let (ton, anbieter) = try await VorleseSynthese.synthetisiere(text, stand)
                    // Gemini kennt kein Sprechtempo: der fertige Ton wird gestreckt (Tonhöhe bleibt).
                    let strecken = anbieter.istGemini ? stand.tempo(anbieter) : 1
                    return VorleseSynthese.puffer(ton, format: fmt, strecken: strecken)
                } catch {
                    if !(error is CancellationError) { log("fehler", "Vorlesen: \(error.localizedDescription)", melden: false, ursache: error) }
                    return nil
                }
            }
        }
        func abbrechen() { aufgaben.values.forEach { $0.cancel() } }
    }

    private func sprichKette(_ stuecke: [String], stand: VorleseStand, generation meine: Int) async -> [String] {
        let (quelle, zufluss) = AsyncStream.makeStream(of: String.self)
        for s in stuecke { zufluss.yield(s) }
        zufluss.finish()
        return await sprichKette(quelle, stand: stand, generation: meine, beiErsterTon: {})
    }

    /// Erzeugt die Stücke (zwei im Voraus) und spielt sie lückenlos, auch während der Strom noch wächst. Gibt die Stücke zurück, die keine Stimme erzeugen konnte.
    private func sprichKette(_ quelle: AsyncStream<String>, stand: VorleseStand, generation meine: Int, beiErsterTon: @escaping () -> Void) async -> [String] {
        let k = KettenLauf(stand: stand, format: format)
        let leser = Task { @MainActor in
            for await stueck in quelle {
                k.stuecke.append(stueck)
                if k.stuecke.count - 1 <= k.aktuell + 2 { k.sichere(k.stuecke.count - 1) }
            }
            k.fertig = true
        }
        defer { leser.cancel() }
        /// Wartet auf das Ende des Stroms und gibt alles ab i zurück (für die Systemstimme).
        func restAb(_ i: Int) async -> [String] {
            while !k.fertig && generation == meine { try? await Task.sleep(for: .milliseconds(30)) }
            return i < k.stuecke.count ? Array(k.stuecke[i...]) : []
        }
        let s: AVAudioPlayerNode
        do { s = try bereiteEngine() } catch {
            log("fehler", "Vorlesen: Audioausgabe nicht startbar (\(error.localizedDescription))")
            return await restAb(0)
        }
        geplant = 0; gespielt = 0
        var rest: [String] = []
        var i = 0
        while true {
            // Auf das nächste Stück warten, solange das Modell noch schreibt.
            while k.stuecke.count <= i && !k.fertig && generation == meine { try? await Task.sleep(for: .milliseconds(30)) }
            guard generation == meine else { k.abbrechen(); return [] }
            guard i < k.stuecke.count else { break }
            k.aktuell = i
            k.sichere(i); k.sichere(i + 1); k.sichere(i + 2)
            let puffer = await k.aufgaben[i]?.value
            guard generation == meine else { k.abbrechen(); return [] }
            guard let puffer else {
                k.abbrechen()
                rest = await restAb(i)
                break
            }
            geplant += 1
            s.scheduleBuffer(puffer, completionCallbackType: .dataPlayedBack) { [weak self] _ in
                // Nur Rückrufe der eigenen Wiedergabe zählen – stopp() löst die alten nachträglich aus.
                Task { @MainActor in if self?.generation == meine { self?.gespielt += 1 } }
            }
            if !s.isPlaying {
                // play() kann ohne Tonlauf Sekunden warten und dann eine Ausnahme werfen: nicht auf dem Hauptfaden.
                // Danach übernimmt der Rückfall des Aufrufers den Rest, die Engine wird nicht wiederverwendet.
                let ausnahme = await Task.detached { JarvisSpielen(s) }.value
                guard generation == meine else { k.abbrechen(); return [] }
                if let ausnahme {
                    log("fehler", "Vorlesen: Wiedergabe nicht startbar (\(ausnahme.localizedDescription))")
                    engine?.stop(); engine = nil; spieler = nil
                    k.abbrechen()
                    return await restAb(i)
                }
            }
            beiErsterTon()
            i += 1
        }
        // Warten, bis alles geplante gespielt ist.
        while generation == meine && gespielt < geplant {
            // Steht die Engine (Gerätewechsel), kommen keine Rückmeldungen mehr: nicht ewig warten.
            guard engine?.isRunning == true else {
                log("fehler", "Vorlesen: Audioausgabe während der Wiedergabe gestoppt")
                break
            }
            try? await Task.sleep(for: .milliseconds(40))
        }
        return generation == meine ? rest : []
    }

    // MARK: Systemstimme

    static func besteDeutscheStimme() -> AVSpeechSynthesisVoice? {
        let deutsch = AVSpeechSynthesisVoice.speechVoices().filter { $0.language.hasPrefix("de") }
        return deutsch.max { a, b in
            if a.quality.rawValue != b.quality.rawValue { return a.quality.rawValue < b.quality.rawValue }
            return (a.language == "de-DE" ? 1 : 0) < (b.language == "de-DE" ? 1 : 0)
        } ?? AVSpeechSynthesisVoice(language: "de-DE")
    }

    private func sprichSystem(_ text: String, tempo: Double, generation meine: Int) async {
        guard generation == meine else { return }
        let u = AVSpeechUtterance(string: text)
        u.voice = Self.besteDeutscheStimme()
        u.rate = Float(min(max(Double(AVSpeechUtteranceDefaultSpeechRate) * tempo, 0.3), 0.65))
        // Der Systemstimme fehlt ein Pegel – sanft pulsierende Animation stattdessen.
        let start = Date()
        pegelUhr?.invalidate()
        pegelUhr = Timer.scheduledTimer(withTimeInterval: 0.05, repeats: true) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.spricht else { return }
                let t = Date().timeIntervalSince(start)
                self.pegel = Float(0.35 + 0.25 * sin(t * 9) + 0.15 * sin(t * 23))
            }
        }
        await withCheckedContinuation { (k: CheckedContinuation<Void, Never>) in
            systemFertig = k
            system.speak(u)
        }
        pegelUhr?.invalidate(); pegelUhr = nil
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        Task { @MainActor in let k = self.systemFertig; self.systemFertig = nil; k?.resume() }
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        Task { @MainActor in let k = self.systemFertig; self.systemFertig = nil; k?.resume() }
    }
}

// MARK: - Diktat

/// Spracheingabe mit Ende-Erkennung (Energie-VAD mit Rauschboden) und Transkription über Apple (on-device) oder Groq.
@MainActor @Observable final class Diktat {
    static let shared = Diktat()
    private(set) var aktiv = false
    private(set) var pegel: Float = 0
    private(set) var vorschau = ""             // Zwischenergebnis während des Sprechens
    private(set) var schreibtMit = false       // Mikrofon zu, die Aufnahme wird gerade in Text umgewandelt
    private(set) var offeneAufnahme: [Float]?  // gescheiterte Mitschrift, kann erneut umgewandelt werden
    private(set) var fehler: String?

    private var stoppWunsch = false
    private var abbruchWunsch = false

    /// Vom Audio-Thread beschrieben, vom Hauptthread gelesen.
    private final class Messung: @unchecked Sendable {
        let lock = NSLock()
        var pegel: Float = 0
        var rauschboden: Float = 0.004
        var messungen = 0
        var verlauf: [Float] = []                  // Pegel der letzten ~3 Sekunden
        var dauer: Double = 0
        var sprachZeit: Double = 0
        var begonnen = false
        var letzteSprache = Date.distantPast
        var samples: [Float] = []
        func mit<T>(_ f: (Messung) -> T) -> T { lock.lock(); defer { lock.unlock() }; return f(self) }
    }

    /// Hört zu und gibt den erkannten Text zurück (nil = nichts). Wie am Handy: Das Diktat-Mikrofon läuft, bis Frank `stoppen()` auslöst.
    /// Mit `stilleSek` (Gesprächsmodus) endet die Aufnahme nach so viel Stille hinter dem letzten Wort, mit `wartenSek`, wenn bis dahin keine Sprache kam.
    func hoereBisStille(maxSekunden: Double = 600, stilleSek: Double? = nil, wartenSek: Double? = nil) async -> String? {
        guard !aktiv else { return nil }
        fehler = nil
        guard await SprachRechte.mikrofon() else {
            fehler = "Mikrofon nicht erlaubt (Systemeinstellungen → Datenschutz → Mikrofon → Jarvis)."
            log("fehler", "Diktat: \(fehler!)")
            return nil
        }
        Weckwort.shared.pausieren()
        defer { Weckwort.shared.fortsetzen() }
        aktiv = true; stoppWunsch = false; abbruchWunsch = false; vorschau = ""; pegel = 0
        defer { aktiv = false; pegel = 0; schreibtMit = false }

        _ = TranskriptionsEinstellungen.shared            // setzt beim ersten Mal die Vorgabe (Parakeet, falls vorhanden)
        let verfahren = Einstellungen.shared.transkription
        let apple = verfahren == "apple"
        if verfahren == "parakeet" { ParakeetLocalClient.shared.preload() }   // lädt, während Frank spricht
        let messung = Messung()
        let ziel16k = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 16000, channels: 1, interleaved: false)!
        let umwandler = Umwandler(ziel: ziel16k)
        var erkenner: ApfelErkenner?
        if apple {
            let e = ApfelErkenner(dauerbetrieb: false)
            e.beiText = { [weak self] text, _ in Task { @MainActor in self?.vorschau = text } }
            do { try await e.starten(); erkenner = e } catch {
                fehler = "Spracherkennung: \(error.localizedDescription)"
                log("fehler", "Diktat: \(fehler!)")
                return nil
            }
        }
        let mikro = Mikrofon()
        let mitSamples = !apple
        let hoechstSamples = 16000 * Int(maxSekunden)
        offeneAufnahme = nil
        mikro.beiPuffer = { p in
            erkenner?.fuettere(p)
            let rms = Mikrofon.pegel(p)
            let dauer = Double(p.frameLength) / p.format.sampleRate
            let w = mitSamples ? umwandler.wandle(p) : nil
            messung.mit { m in
                m.pegel = rms
                m.dauer += dauer
                // Die ersten 250 ms läuft der Piepton (wie am Handy): zählt weder als Sprache noch fürs Grundrauschen.
                if m.dauer >= 0.25 {
                    m.messungen += 1
                    m.verlauf.append(rms)
                    if m.verlauf.count > 70 { m.verlauf.removeFirst() }
                    if m.messungen <= 6 {                  // danach ~0,25 s: Rauschboden messen
                        m.rauschboden = max(0.002, (m.rauschboden * Float(m.messungen - 1) + rms) / Float(m.messungen))
                    } else if m.messungen % 5 == 0 {
                        // Die leisesten Stellen der letzten Sekunden: Sprache hat immer Lücken, und ein einzelner Aussetzer zählt nicht.
                        // So folgt der Boden auch einem Lüfter, der später anspringt, sonst hielte er die Aufnahme bis zur Höchstdauer offen.
                        let sortiert = m.verlauf.sorted()
                        m.rauschboden = max(0.002, sortiert[sortiert.count / 5])
                    }
                    let schwelle = max(m.rauschboden * 3.2, 0.012)
                    if rms > schwelle {
                        m.sprachZeit += dauer
                        m.letzteSprache = Date()
                        if m.sprachZeit > 0.18 { m.begonnen = true }
                    }
                }
                if let w, let k = w.floatChannelData, m.samples.count < hoechstSamples {
                    m.samples.append(contentsOf: UnsafeBufferPointer(start: k[0], count: Int(w.frameLength)))
                }
            }
        }
        messung.mit { $0.samples.reserveCapacity(16000 * 30) }   // nicht mitten in der Aufnahme umkopieren
        do { try await mikro.startenImHintergrund() } catch {
            fehler = error.localizedDescription
            log("fehler", "Diktat: Mikrofon startet nicht (\(fehler!))")
            if let erkenner { await erkenner.beenden(abschliessen: false) }
            return nil
        }
        Toene.start()
        let start = Date()
        // Der Rückfall SFSpeechRecognizer endet nach etwa einer Minute von selbst: lieber sichtbar abschließen als still den Rest verlieren.
        let hoechstDauer = erkenner?.nutztAnalyzer == false ? min(maxSekunden, 55) : maxSekunden
        var abgeschlossen = false
        while true {
            try? await Task.sleep(for: .milliseconds(50))
            let (p, begonnen, letzte) = messung.mit { ($0.pegel, $0.begonnen, $0.letzteSprache) }
            pegel = min(1, p * 8)
            if abbruchWunsch || Task.isCancelled { break }
            if stoppWunsch { abgeschlossen = true; break }
            let jetzt = Date()
            if jetzt.timeIntervalSince(start) > hoechstDauer { abgeschlossen = true; break }
            if begonnen {
                if let stilleSek, jetzt.timeIntervalSince(letzte) >= stilleSek { abgeschlossen = true; break }
            } else if let wartenSek, jetzt.timeIntervalSince(start) >= wartenSek {
                // Messwert für Franks Prüfung (Gegenstück zum Handy-Logbuch ab 1.8.965, am Mac ab Piepton-Beginn gemessen): Stille gegen die feste Wartezeit dieser Runde.
                log("sprache", "Aufnahme beendet: nichts gehört (Gesprächsmodus), Stille seit Piepton-Beginn \(Int(jetzt.timeIntervalSince(start) * 1000)) ms, feste Wartezeit \(Int(wartenSek * 1000)) ms")
                break
            }
        }
        await mikro.stoppenImHintergrund()
        guard abgeschlossen, messung.mit({ $0.begonnen }) || stoppWunsch else {
            if let erkenner { await erkenner.beenden(abschliessen: false) }
            vorschau = ""
            return nil
        }
        schreibtMit = true
        var text: String
        if let erkenner {
            text = await erkenner.beenden(abschliessen: true)
        } else {
            let samples = messung.mit { $0.samples }
            do {
                text = try await erkenneMitNeuversuch(samples)
            } catch {
                // Die Aufnahme bleibt erhalten: Frank soll zehn Minuten Diktat nicht neu sprechen müssen.
                offeneAufnahme = samples
                fehler = error.localizedDescription
                log("fehler", "Diktat (\(verfahren)): \(fehler!)")
                return nil
            }
        }
        text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        vorschau = text
        log("sprache", "Diktat erkannt (\(TranskriptionsEinstellungen.shared.anzeigeName)): \(text.prefix(120))")
        return text.isEmpty ? nil : text
    }

    private func erkenneMitNeuversuch(_ samples: [Float]) async throws -> String {
        do { return try await Transkription.erkenne(samples) } catch {
            log("sprache", "Mitschrift gescheitert, zweiter Versuch: \(error.localizedDescription)")
            try await Task.sleep(for: .seconds(1))
            return try await Transkription.erkenne(samples)
        }
    }

    /// Wandelt die zuletzt gescheiterte Aufnahme erneut um.
    func erneutUmwandeln() async -> String? {
        guard !aktiv, let samples = offeneAufnahme else { return nil }
        aktiv = true; schreibtMit = true; fehler = nil
        defer { aktiv = false; schreibtMit = false }
        do {
            let text = try await Transkription.erkenne(samples).trimmingCharacters(in: .whitespacesAndNewlines)
            offeneAufnahme = nil
            return text.isEmpty ? nil : text
        } catch {
            fehler = error.localizedDescription
            log("fehler", "Diktat, erneutes Umwandeln: \(fehler!)")
            return nil
        }
    }

    /// Beendet das Zuhören und erkennt das bisher Gesagte.
    func stoppen() { if aktiv { stoppWunsch = true } }
    /// Verwirft die laufende Aufnahme.
    func abbrechen() { if aktiv { abbruchWunsch = true } }
}

// MARK: - Weckwort

/// Weckwort „Hey Jarvis“ – lauscht dauerhaft auf dem Mac (Apple On-Device-Erkennung).
/// Pausen werden gezählt: jedes `pausieren()` braucht ein `fortsetzen()`.
@MainActor @Observable final class Weckwort {
    static let shared = Weckwort()
    private(set) var lauscht = false
    private(set) var fehler: String?
    var beiErkennung: (() -> Void)?

    private var gewuenscht = false
    private var pausen = 0
    private var mikro: Mikrofon?
    private var erkenner: ApfelErkenner?
    private var startet = false
    private var nachStartErneut = false
    private var neustartAufgabe: Task<Void, Never>?
    private var letzterTreffer = Date.distantPast
    private var beobachter: [NSObjectProtocol] = []

    init() {
        let nc = NSWorkspace.shared.notificationCenter
        beobachter.append(nc.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.neuStarten(grund: "nach Ruhezustand") }
        })
        beobachter.append(nc.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in await self?.stoppeIntern() }
        })
    }

    func starten() {
        gewuenscht = true
        Task { await starteIntern() }
    }

    func stoppen() {
        gewuenscht = false
        Task { await stoppeIntern() }
    }

    /// Kurz anhalten, solange Diktat oder Vorlesen das Mikrofon brauchen.
    func pausieren() {
        pausen += 1
        if lauscht || startet { Task { await stoppeIntern() } }
    }

    func fortsetzen() {
        pausen = max(0, pausen - 1)
        guard pausen == 0, gewuenscht else { return }
        Task {
            try? await Task.sleep(for: .milliseconds(350))
            await starteIntern()
        }
    }

    private func neuStarten(grund: String) {
        guard gewuenscht, pausen == 0 else { return }
        log("sprache", "Weckwort startet neu (\(grund))")
        Task {
            await stoppeIntern()
            try? await Task.sleep(for: .milliseconds(500))
            await starteIntern()
        }
    }

    private func starteIntern() async {
        guard gewuenscht, pausen == 0, !lauscht, Einstellungen.shared.weckwortAn else { return }
        // Läuft noch ein Start, der gerade an einer Pause scheitern kann: danach neu prüfen, sonst bliebe das Weckwort aus.
        guard !startet else { nachStartErneut = true; return }
        startet = true
        defer {
            startet = false
            if nachStartErneut { nachStartErneut = false; Task { await starteIntern() } }
        }
        guard await SprachRechte.mikrofon() else {
            fehler = "Mikrofon nicht erlaubt – Weckwort aus."
            log("fehler", "Weckwort: \(fehler!)")
            return
        }
        let e = ApfelErkenner(dauerbetrieb: true)
        e.beiText = { [weak self] text, _ in
            Task { @MainActor in self?.pruefe(text) }
        }
        do { try await e.starten() } catch {
            fehler = "Weckwort: \(error.localizedDescription)"
            log("fehler", fehler!)
            return
        }
        // Während des Starts pausiert oder abgeschaltet?
        guard gewuenscht, pausen == 0 else { await e.beenden(abschliessen: false); return }
        let m = Mikrofon()
        m.beiPuffer = { p in e.fuettere(p) }
        m.beiGeraetewechsel = { [weak self] in Task { @MainActor in self?.neuStarten(grund: "Gerätewechsel") } }
        do { try await m.startenImHintergrund() } catch {
            fehler = "Weckwort: Mikrofon startet nicht (\(error.localizedDescription))"
            log("fehler", fehler!)
            await e.beenden(abschliessen: false)
            return
        }
        // Während des Mikrofonstarts pausiert oder abgeschaltet?
        guard gewuenscht, pausen == 0 else {
            await m.stoppenImHintergrund()
            await e.beenden(abschliessen: false)
            return
        }
        mikro = m; erkenner = e
        lauscht = true; fehler = nil
        log("sprache", "Weckwort lauscht auf „\(Einstellungen.shared.weckwort)“ (\(e.nutztAnalyzer ? "SpeechAnalyzer" : "SFSpeechRecognizer"))")
        // Regelmäßig frisch starten: SFSpeechRecognizer endet nach ~1 Minute, der Analyzer hält den Zustand klein.
        let intervall: Double = e.nutztAnalyzer ? 600 : 50
        neustartAufgabe?.cancel()
        neustartAufgabe = Task { [weak self] in
            try? await Task.sleep(for: .seconds(intervall))
            guard !Task.isCancelled else { return }
            self?.neuStarten(grund: "Intervall")
        }
    }

    private func stoppeIntern() async {
        if let e = await mikroAus() { await e.beenden(abschliessen: false) }
    }

    /// Erst das Mikrofon, danach der Erkenner: Solange der Tap läuft, füttert er ihn noch.
    private func mikroAus() async -> ApfelErkenner? {
        neustartAufgabe?.cancel(); neustartAufgabe = nil
        let m = mikro, e = erkenner
        mikro = nil; erkenner = nil
        lauscht = false
        await m?.stoppenImHintergrund()
        return e
    }

    private static let varianten = ["jarvis", "jarvice", "jervis", "javis", "jarwis", "jarwiss", "tschawis", "dschawis",
                                    "charvis", "scharvis", "jarviz", "jarvis's", "dravis", "travis"]

    /// Erkennt das Weckwort tolerant gegen Erkennungsvarianten.
    static func passt(_ roh: String, phrase: String) -> Bool {
        let t = GroqWhisper.normal(roh)
        guard !t.isEmpty else { return false }
        let p = GroqWhisper.normal(phrase)
        if !p.isEmpty && t.contains(p) { return true }
        let woerter = t.split(separator: " ").map(String.init)
        let einleitung: Set<String> = ["hey", "hej", "hei", "he", "hallo", "okay", "ok", "hi", "ey"]
        let phraseNutztJarvis = p.contains("jarvis") || p.isEmpty
        guard phraseNutztJarvis else { return false }
        for (i, w) in woerter.enumerated() {
            let istJarvis = varianten.contains(w) && (w != "travis" && w != "dravis" || (i > 0 && einleitung.contains(woerter[i - 1])))
            guard istJarvis else { continue }
            if i > 0 && einleitung.contains(woerter[i - 1]) { return true }
            if i == 0 { return true }                       // „Jarvis, …“ am Satzanfang
        }
        return false
    }

    private func pruefe(_ text: String) {
        guard lauscht, Self.passt(text, phrase: Einstellungen.shared.weckwort) else { return }
        guard Date().timeIntervalSince(letzterTreffer) > 2 else { return }
        letzterTreffer = Date()
        log("sprache", "Weckwort erkannt: „\(text.suffix(60))“")
        // Der Piepton kommt mit der ersten Gesprächsrunde. Sobald das Mikrofon frei ist, geht es los; der Erkenner endet nebenher.
        Task {
            let alterErkenner = await mikroAus()
            if let beiErkennung {
                beiErkennung()
            } else {
                SprachSchleife.shared.starten(in: GespraechsSpeicher.shared.neu())
            }
            if let alterErkenner { await alterErkenner.beenden(abschliessen: false) }
            // Hat niemand pausiert (z. B. leerer Handler), nach kurzer Zeit wieder lauschen.
            try? await Task.sleep(for: .seconds(2))
            if pausen == 0 { await starteIntern() }
        }
    }
}

// MARK: - Sprachschleife

/// Der Gesprächsmodus wie am Handy (SprechEnde.kt): Piepton, zuhören bis zur eingestellten Stillezeit nach dem letzten Wort, Jarvis, vorlesen, wieder von vorn.
/// Kommt nach dem Piepton nichts (7 Sekunden, ab der zweiten Runde 9), ist Schluss, ebenso bei einem Ausbefehl.
@MainActor @Observable final class SprachSchleife {
    static let shared = SprachSchleife()
    enum Zustand: String { case aus, hoert, denkt, spricht }

    /// Live-Zustand für die Jarvis-Verteilung der Update-Zentrale (Werkzeuge/jarvis-verteilung): Solange hier nicht „aus“ steht und
    /// der Prozess lebt, installiert sie nichts und startet keine Portierungssitzung, damit ein Live-Gespräch nie unterbrochen wird.
    /// Eine offene Fernwartung zählt genauso: Die Installation beendete Jarvis sonst mitten in der Arbeit am anderen Rechner.
    static func liveStatusSchreiben() {
        let z = shared.zustand != .aus ? shared.zustand.rawValue : Fernwartung.shared.verbunden ? "fernwartung" : "aus"
        let f = ISO8601DateFormatter()
        f.timeZone = .current
        let text = "{\"zustand\":\"\(z)\",\"pid\":\(ProcessInfo.processInfo.processIdentifier),\"zeit\":\"\(f.string(from: Date()))\"}"
        try? text.write(to: Pfade.unterstuetzung.appendingPathComponent("live.json"), atomically: true, encoding: .utf8)
    }
    private(set) var zustand: Zustand = .aus { didSet { if zustand != oldValue { AppSteuerung.shared.pilleAbgleichen(); Self.liveStatusSchreiben() } } }
    private(set) var gespraech: Gespraech?
    private var aufgabe: Task<Void, Never>?
    private var lauf = 0

    /// [inApp]: Das Gespräch begann bei Jarvis vorn; sonst gilt die Stillezeit für außerhalb.
    func starten(in g: Gespraech, inApp: Bool = false) {
        aufgabe?.cancel()
        Diktat.shared.abbrechen()
        Stimme.shared.stopp()
        lauf += 1
        let meiner = lauf
        gespraech = g
        aufgabe = Task { [weak self] in await self?.schleife(g, lauf: meiner, inApp: inApp) }
    }

    func beenden() {
        lauf += 1
        aufgabe?.cancel(); aufgabe = nil
        Diktat.shared.abbrechen()
        Stimme.shared.stopp()
        zustand = .aus
    }

    private func schleife(_ g: Gespraech, lauf meiner: Int, inApp: Bool) async {
        Weckwort.shared.pausieren()
        defer {
            Weckwort.shared.fortsetzen()
            if lauf == meiner { zustand = .aus }
        }
        log("sprache", "Sprachschleife gestartet")
        var runde = 0
        while lauf == meiner && !Task.isCancelled {
            if runde > 0 { try? await Task.sleep(for: .milliseconds(300)) }
            guard lauf == meiner, !Task.isCancelled else { break }
            zustand = .hoert
            // Ein abgebrochenes Diktat ist gleich frei, eine laufende Mitschrift braucht länger und wird abgewartet.
            var warte = 0
            while Diktat.shared.aktiv && warte < 1200 && lauf == meiner { try? await Task.sleep(for: .milliseconds(50)); warte += 1 }
            guard lauf == meiner, !Task.isCancelled else { break }
            if Diktat.shared.aktiv { log("fehler", "Gesprächsmodus: Das Mikrofon wurde nicht frei"); break }
            // Je Runde neu: Eine per Sprache geänderte Zeit gilt ab der nächsten Frage, ebenso das Verlassen des Fensters oder ein gesperrter Bildschirm.
            let stilleJetzt = inApp && AppSteuerung.shared.fensterVorn && !AppSteuerung.bildschirmAus ? Einstellungen.shared.stilleInAppSek : Einstellungen.shared.stilleAussenSek
            guard let text = await Diktat.shared.hoereBisStille(maxSekunden: 120, stilleSek: stilleJetzt, wartenSek: runde == 0 ? 7 : 9) else { break }
            guard lauf == meiner, !Task.isCancelled else { break }
            if SprachBefehle.istSessionEnde(text) {
                // Geht nie ans Modell: kein Eintrag im Gespräch, nur die kurze Bestätigung.
                log("sprache", "Sprachschleife beendet („\(text)“)")
                zustand = .spricht
                await Stimme.shared.sprich("Okay, Sprachsession beendet.")
                break
            }
            zustand = .denkt
            // Satzweise, während das Modell noch schreibt: Der erste Ton kommt nach dem ersten Satz, nicht nach der ganzen Antwort.
            let strom: VorleseStrom? = Einstellungen.shared.vorlesen
                ? Stimme.shared.strom(beiErsterTon: { [weak self] in if self?.lauf == meiner { self?.zustand = .spricht } })
                : nil
            let antwort = await JarvisAgent.shared.frage(text, in: g, gesprochen: true, onText: strom.map { s in { s.text($0) } })
            guard lauf == meiner, !Task.isCancelled else { strom?.abbrechen(); break }
            if let strom {
                await strom.ende(antwort)
                guard lauf == meiner, !Task.isCancelled else { break }
            }
            let schritte = g.nachrichten.last(where: { $0.rolle == .jarvis })?.schritte ?? []
            if schritte.contains(where: { $0.werkzeug == "sprachsession_beenden" }) { break }
            // Atemübung oder mentale Sätze am Mac gestartet oder fortgesetzt: Das Mikrofon bleibt zu, sonst begännen sie erst nach der nächsten Stille.
            if schritte.contains(where: { $0.werkzeug == "mac_tools_ansicht" }), AtemUebung.shared.willLaufen || MentalSpieler.shared.willLaufen { break }
            runde += 1
        }
    }
}
