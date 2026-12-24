import AVFoundation
import Foundation

/// Ein Atemprofil vom Handy (`atem/AtemProfil.kt`), Zeiten in Zehntelsekunden. Sätze: je Zeile einer, sie wechseln von Zug zu Zug.
struct AtemProfil: Identifiable, Equatable {
    var id = ""
    var name = ""
    var ein = 40
    var halt1 = 0
    var aus = 60
    var halt2 = 0
    var zyklen = 10
    /// Kartenfarbe als ARGB.
    var farbe = 0xFF3DDC97
    var vorlesen = true
    var geraeusch = true
    var intro = true
    var outro = true
    var saetzeAn = false
    var satzEin = ""
    var satzAus = ""
    var satzHalt1 = ""
    var satzHalt2 = ""
    var dauer: Double { Double((ein + halt1 + aus + halt2) * zyklen) / 10 }

    static func sekunden(_ z: Int) -> String { z % 10 == 0 ? "\(z / 10)" : "\(z / 10),\(z % 10)" }
    static func dauerText(_ s: Double) -> String { let g = Int(s.rounded()); return g >= 3600 ? String(format: "%d:%02d:%02d", g / 3600, g / 60 % 60, g % 60) : String(format: "%d:%02d", g / 60, g % 60) }
    var muster: String { [ein, halt1, aus, halt2].enumerated().filter { $0.offset % 2 == 0 || $0.element > 0 }.map { Self.sekunden($0.element) }.joined(separator: " · ") }

    /// Die Sätze einer Phase; eine Haltephase ohne Dauer spricht keine.
    func saetze(_ p: AtemUebung.Phase) -> [String] {
        guard saetzeAn else { return [] }
        let roh: String
        switch p {
        case .ein: roh = satzEin
        case .haltOben: roh = halt1 > 0 ? satzHalt1 : ""
        case .aus: roh = satzAus
        case .haltUnten: roh = halt2 > 0 ? satzHalt2 : ""
        case .intro, .ausklang: roh = ""
        }
        return roh.split(whereSeparator: \.isNewline).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }
    var alleSaetze: [String] { [.ein, .haltOben, .aus, .haltUnten].flatMap(saetze) }
}

extension AtemProfil {
    init?(_ o: JSONObjekt) {
        guard let id = o["id"] as? String, let name = o["name"] as? String, let ein = o["ein"] as? Int, let aus = o["aus"] as? Int else { return nil }
        func text(_ k: String) -> String { o[k] as? String ?? "" }
        func an(_ k: String, _ sonst: Bool = true) -> Bool { o[k] as? Bool ?? sonst }
        self.init(id: id, name: name, ein: ein, halt1: o["halt1"] as? Int ?? 0, aus: aus, halt2: o["halt2"] as? Int ?? 0, zyklen: max(1, o["zyklen"] as? Int ?? 10), farbe: o["farbe"] as? Int ?? 0xFF3DDC97,
                  vorlesen: an("vorlesen"), geraeusch: an("geraeusch"), intro: an("intro"), outro: an("outro"), saetzeAn: an("saetzeAn", false),
                  satzEin: text("satzEin"), satzAus: text("satzAus"), satzHalt1: text("satzHalt1"), satzHalt2: text("satzHalt2"))
    }
}

/// Eine laufende Atemübung am Mac, wie `atem/AtemSitzung.kt` am Handy: Eine einzige, pausierbare Uhr bestimmt Animation, Ansagen, Sätze und Atemgeräusch,
/// so driftet auch eine 25-Minuten-Übung nicht.
@MainActor @Observable
final class AtemUebung {
    static let shared = AtemUebung()
    enum Phase { case intro, ein, haltOben, aus, haltUnten, ausklang
        var anzeige: String {
            switch self {
            case .intro: return "Mach es dir bequem"
            case .ein: return "Einatmen"
            case .haltOben, .haltUnten: return "Halten"
            case .aus: return "Ausatmen"
            case .ausklang: return "Nachspüren"
            }
        }
    }
    struct Abschnitt { let phase: Phase; let start: Double; let dauer: Double; let zyklus: Int; var ende: Double { start + dauer } }
    /// Dieselben Worte wie am Handy (`AtemStimme.kt`).
    private static let begruessung = "Mach es dir bequem. Setz oder leg dich entspannt hin, lass die Schultern sinken und atme ganz natürlich. Gleich geht es los."
    private static let abschluss = "Sehr gut gemacht. Atme jetzt wieder ganz natürlich und spür noch einen Moment nach, wie ruhig dein Körper geworden ist."

    private(set) var profil: AtemProfil?
    private(set) var plan: [Abschnitt] = []
    private(set) var pausiert = false
    /// Per Sprache gewünscht: Sie beginnt, sobald das Gespräch zu Ende ist, und lässt sich bis dahin absagen.
    private(set) var wartet: AtemProfil?
    /// Frank ist während der pausierten Übung zu einem anderen Tool gegangen; „Weiter“ holt sie zurück.
    private(set) var verlassen = false
    /// Die Ansagen entstehen noch, die Uhr steht.
    private(set) var bereitet = false
    /// Der gerade gesprochene Satz des Profils, als Untertitel.
    private(set) var satz: String?
    /// Beide gelten für die laufende Übung; beim Start zählt das Profil.
    var vorlesen = true { didSet { if !vorlesen { ansage.stopp() } else if !oldValue, let profil { ladeAnsagen(profil) } } }
    var geraeusch = true { didSet { lautstaerke() } }
    var pegel = UserDefaults.standard.object(forKey: "atem_pegel") as? Double ?? 0.5 { didSet { UserDefaults.standard.set(pegel, forKey: "atem_pegel"); lautstaerke() } }

    @ObservationIgnored private var beginn = Date()
    @ObservationIgnored private var pausen = 0.0
    @ObservationIgnored private var pauseSeit: Date?
    /// Ein Sprachgespräch hat angehalten: Danach geht es von selbst weiter.
    @ObservationIgnored private var pauseDurchGespraech = false
    @ObservationIgnored private var lauf: Task<Void, Never>?
    @ObservationIgnored private var lader: Task<Void, Never>?
    @ObservationIgnored private var warter: Task<Void, Never>?
    @ObservationIgnored private var wach: NSObjectProtocol?
    @ObservationIgnored private let ansage = ClipSpieler()
    /// Fertige Ansagen nach Text; ein leerer Eintrag heißt: ließ sich nicht erzeugen.
    @ObservationIgnored private var clips: [String: AVAudioPCMBuffer?] = [:]
    /// Was zu einer Übungszeit geschehen soll (Stichwort vorbei, dann Satz, dann Untertitel weg).
    @ObservationIgnored private var termine: [(zeit: Double, tun: () -> Void)] = []
    @ObservationIgnored private var engine: AVAudioEngine?
    @ObservationIgnored private var spieler: AVAudioPlayerNode?
    @ObservationIgnored private var toene: [Bool: AVAudioPCMBuffer] = [:]

    var gesamt: Double { plan.last?.ende ?? 0 }
    /// Läuft, oder läuft von selbst los, sobald das Gespräch zu Ende ist.
    var willLaufen: Bool { wartet != nil || (profil != nil && !fertig && (!pausiert || pauseDurchGespraech)) }
    var fertig: Bool { profil != nil && !bereitet && zeit() >= gesamt }
    /// Verstrichene Übungszeit, steht in der Pause und während der Vorbereitung.
    func zeit() -> Double { bereitet ? 0 : max(0, (pauseSeit ?? Date()).timeIntervalSince(beginn) - pausen) }
    func abschnitt(_ t: Double) -> (Int, Abschnitt)? { plan.firstIndex { t < $0.ende }.map { ($0, plan[$0]) } }

    /// Start aus dem Sprachgespräch: Mitten darin hielte die Übung sofort wieder an.
    func vormerken(_ p: AtemProfil) {
        beenden()
        MentalSpieler.shared.pause()
        wartet = p
        warter = Task { [weak self] in
            let bis = Date().addingTimeInterval(120)
            while !Task.isCancelled, Stimme.belegt, Date() < bis { try? await Task.sleep(for: .milliseconds(250)) }
            guard let self, !Task.isCancelled else { return }
            if Stimme.belegt { wartet = nil; log("oberflaeche", "Atemübung nicht gestartet: Das Gespräch dauerte zu lange", wo: "Tools") } else { starten(p) }
        }
    }

    func starten(_ p: AtemProfil) {
        beenden()
        MentalSpieler.shared.pause()
        vorlesen = p.vorlesen; geraeusch = p.geraeusch
        profil = p; bereitet = true
        wachHalten()
        log("oberflaeche", "Atemübung gestartet", wo: "Tools")
        ladeAnsagen(p)
        lauf = Task { [weak self] in
            let ein = Double(p.ein) / 10, aus = Double(p.aus) / 10
            let (a, b) = await Task.detached(priority: .userInitiated) { (AtemKlang.ton(einatmen: true, sekunden: ein), AtemKlang.ton(einatmen: false, sekunden: aus)) }.value
            guard let self, !Task.isCancelled else { return }
            toene = [true: a, false: b].compactMapValues { AtemKlang.puffer($0) }
            baueTon()
            // Stichworte und Begrüßung sollen beim Start bereitliegen; was nach 12 Sekunden fehlt, kommt während der Übung dazu.
            let bis = Date().addingTimeInterval(12), noetig = noetig(p)
            while !Task.isCancelled, vorlesen, Date() < bis, noetig.contains(where: { self.clips[$0] == nil }) { try? await Task.sleep(for: .milliseconds(80)) }
            guard !Task.isCancelled else { return }
            plan = baue(p)
            pausen = 0; pauseSeit = nil; beginn = Date(); bereitet = false
            var zuletzt = -1
            while !Task.isCancelled {
                // Ein Sprachgespräch geht vor: Die Übung hält an, statt dem Mikrofon hineinzuatmen.
                if !pausiert, Stimme.belegt, !fertig { pause(); pauseDurchGespraech = true } else if pausiert, pauseDurchGespraech, !Stimme.belegt { weiter() }
                let t = zeit()
                guard let (i, x) = abschnitt(t) else { break }
                if !pausiert {
                    if i != zuletzt { zuletzt = i; einsatz(x, p) }
                    let faellig = termine.filter { $0.zeit <= t }
                    termine.removeAll { $0.zeit <= t }
                    faellig.forEach { $0.tun() }
                }
                try? await Task.sleep(for: .milliseconds(min(40, max(4, Int((x.ende - t) * 1000)))))
            }
            if !Task.isCancelled { satz = nil; schlafErlauben() }
        }
    }

    private func baue(_ p: AtemProfil) -> [Abschnitt] {
        var liste: [Abschnitt] = [], t = 0.0
        func dazu(_ phase: Phase, _ dauer: Double, _ zyklus: Int = 0) { liste.append(Abschnitt(phase: phase, start: t, dauer: dauer, zyklus: zyklus)); t += dauer }
        if p.intro { dazu(.intro, vorlesen ? (laenge(Self.begruessung) ?? 5) + 2.4 : 5) }
        for z in 1...max(1, p.zyklen) {
            for (phase, zehntel) in [(Phase.ein, p.ein), (.haltOben, p.halt1), (.aus, p.aus), (.haltUnten, p.halt2)] where zehntel > 0 { dazu(phase, Double(zehntel) / 10, z) }
        }
        if p.outro { dazu(.ausklang, (vorlesen ? laenge(Self.abschluss) ?? SprachClip.schaetze(Self.abschluss) : 2.5) + 3.5) }
        return liste
    }

    // MARK: Ansagen und Sätze

    private func noetig(_ p: AtemProfil) -> [String] {
        (p.intro ? [Self.begruessung] : []) + ["Einatmen.", "Ausatmen."] + (p.halt1 > 0 || p.halt2 > 0 ? ["Halten."] : [])
    }
    /// Erst die Stichworte, dann Sätze und Abschluss, nacheinander: So laufen die Stimmen nicht in ihre Ratengrenze.
    private func ladeAnsagen(_ p: AtemProfil) {
        guard vorlesen else { return }
        lader?.cancel()
        lader = Task { [weak self] in
            for text in (self?.noetig(p) ?? []) + p.alleSaetze + (p.outro ? [Self.abschluss] : []) {
                guard let self, !Task.isCancelled else { return }
                if let da = clips[text], da != nil { continue }
                let ton = await SprachClip.hole(text, merken: true)
                if Task.isCancelled { return }
                clips.updateValue(ton, forKey: text)
            }
        }
    }
    private func clip(_ text: String) -> AVAudioPCMBuffer? { clips[text] ?? nil }
    private func laenge(_ text: String) -> Double? { clip(text).map(SprachClip.dauer) }
    private func sprich(_ text: String) { if vorlesen, let ton = clip(text) { Task { _ = await ansage.spiele(ton) } } }

    private func einsatz(_ x: Abschnitt, _ p: AtemProfil) {
        spieler?.stop()
        switch x.phase {
        case .intro: termine.append((x.start + 0.7, { [weak self] in self?.sprich(Self.begruessung) }))
        case .ausklang: verabschiede(ab: x.start + 0.9, bis: x.start + 5)
        case .ein, .aus, .haltOben, .haltUnten:
            // Beim Wechsel des Audiogeräts hält die Tonausgabe an: für den nächsten Atemzug neu aufbauen.
            if engine?.isRunning != true { baueTon() }
            if x.phase == .ein || x.phase == .aus, let ton = toene[x.phase == .ein], let spieler {
                spieler.scheduleBuffer(ton)
                if let f = JarvisSpielen(spieler) { log("fehler", "Atemgeräusch spielt nicht", ergebnis: f.localizedDescription, melden: false) }
            }
            // Ein Stichwort nur, wenn es mit etwas Luft in die Phase passt.
            let wort = x.phase.anzeige + "."
            var stichwort = 0.0
            if vorlesen, let l = laenge(wort), l <= x.dauer - 0.15 { stichwort = l; sprich(wort) }
            planeSatz(x, p, nach: stichwort)
        }
    }
    /// Entsteht der Abschluss noch, ein paar Sekunden auf ihn warten.
    private func verabschiede(ab: Double, bis: Double) {
        termine.append((ab, { [weak self] in
            guard let self else { return }
            if clip(Self.abschluss) != nil { sprich(Self.abschluss) } else if ab < bis { verabschiede(ab: ab + 0.3, bis: bis) }
        }))
    }
    /// Der Satz steht nach dem Stichwort mittig in der Phase; passt er nicht hinein, entfällt er. Fehlt sein Ton noch, erscheint er nur als Untertitel.
    private func planeSatz(_ x: Abschnitt, _ p: AtemProfil, nach stichwort: Double) {
        let alle = p.saetze(x.phase)
        guard !alle.isEmpty else { return }
        let text = alle[(x.zyklus - 1) % alle.count], l = laenge(text) ?? SprachClip.schaetze(text), frei = x.dauer - stichwort - l
        guard frei >= 0.3 else { return }
        let ab = x.start + stichwort + frei / 2
        termine.append((ab, { [weak self] in self?.satz = text; self?.sprich(text) }))
        termine.append((ab + l + min(0.4, frei / 2), { [weak self] in self?.satz = nil }))
    }

    // MARK: Steuern

    func pause() {
        if wartet != nil { warter?.cancel(); warter = nil; wartet = nil }
        guard profil != nil, !bereitet, !pausiert, !fertig else { return }
        pauseDurchGespraech = false
        pausiert = true; pauseSeit = Date(); spieler?.pause(); ansage.pause(); schlafErlauben()
    }
    /// Ein anderes Tool soll auf den Bildschirm: Die Bühne macht Platz, eine laufende Übung bleibt pausiert erhalten.
    func verlasse() {
        guard profil != nil else { return }
        if fertig || bereitet { beenden() } else { anhalten(); verlassen = true }
    }
    /// Per Sprache pausiert: bleibt es auch nach dem Gespräch.
    func anhalten() { pause(); pauseDurchGespraech = false }
    func weiter() {
        guard pausiert, let p = pauseSeit else { return }
        // Mitten im Gespräch („mach weiter“): sobald es zu Ende ist.
        if Stimme.belegt { pauseDurchGespraech = true; return }
        MentalSpieler.shared.pause()
        pauseDurchGespraech = false
        pausen += Date().timeIntervalSince(p); pauseSeit = nil; pausiert = false; verlassen = false
        wachHalten(); ansage.weiter()
        if let spieler, engine?.isRunning == true { _ = JarvisSpielen(spieler) }
    }
    func beenden() {
        lauf?.cancel(); lauf = nil; lader?.cancel(); lader = nil; warter?.cancel(); warter = nil; wartet = nil; verlassen = false
        ansage.stopp(); spieler?.stop(); engine?.stop(); engine = nil; spieler = nil; toene = [:]; clips = [:]; termine = []
        profil = nil; plan = []; pausiert = false; pauseSeit = nil; pauseDurchGespraech = false; bereitet = false; satz = nil
        schlafErlauben()
    }
    private func wachHalten() { if wach == nil { wach = ProcessInfo.processInfo.beginActivity(options: [.idleDisplaySleepDisabled, .userInitiated], reason: "Atemübung") } }
    private func schlafErlauben() { if let w = wach { ProcessInfo.processInfo.endActivity(w); wach = nil } }

    private func baueTon() {
        spieler?.stop(); engine?.stop(); spieler = nil; engine = nil
        guard let f = toene.values.first?.format else { return }
        let e = AVAudioEngine(), s = AVAudioPlayerNode()
        e.attach(s); e.connect(s, to: e.mainMixerNode, format: f)
        do { try e.start() } catch { log("fehler", "Atemgeräusch: Ton nicht verfügbar", ergebnis: error.localizedDescription, melden: false); return }
        engine = e; spieler = s; lautstaerke()
    }
    private func lautstaerke() { engine?.mainMixerNode.outputVolume = geraeusch ? Float(pegel * pegel) * 1.6 : 0 }
}

/// Atemgeräusch, zur Laufzeit erzeugt wie `atem/AtemKlang.kt`: rosa Rauschen durch wandernde Bandpässe mit weicher Hüllkurve.
enum AtemKlang {
    static let rate = 24_000.0

    private struct Bandpass {
        var x1 = 0.0, x2 = 0.0, y1 = 0.0, y2 = 0.0, b0 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0
        mutating func setze(_ f: Double, _ q: Double) {
            let w = 2 * Double.pi * f / AtemKlang.rate, alpha = sin(w) / (2 * q), a0 = 1 + alpha
            b0 = alpha / a0; b2 = -alpha / a0; a1 = -2 * cos(w) / a0; a2 = (1 - alpha) / a0
        }
        mutating func lauf(_ x: Double) -> Double {
            let y = b0 * x + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    static func ton(einatmen: Bool, sekunden: Double) -> [Float] {
        func glatt(_ x: Double) -> Double { let t = min(max(x, 0), 1); return t * t * (3 - 2 * t) }
        func strom(_ x: Double, _ a: Double, _ b: Double) -> Double { let g = a / (a + b); return min(max(pow(x, a) * pow(1 - x, b) / (pow(g, a) * pow(1 - g, b)), 0), 1) }
        func logLerp(_ a: Double, _ b: Double, _ t: Double) -> Double { exp(log(a) + (log(b) - log(a)) * t) }
        // Ein echter Atemzug klingt nach spätestens 30 Sekunden aus.
        let n = Int(min(max(sekunden, 0.1), 30) * rate)
        var koerper = Bandpass(), luft = Bandpass(), tief = Bandpass()
        var p0 = 0.0, p1 = 0.0, p2 = 0.0, flatter = 0.0, ziel = 0.0, spitze = 1e-9
        var roh = [Double](repeating: 0, count: n)
        for i in 0..<n {
            let x = Double(i) / Double(n)
            if i % 64 == 0 {
                if einatmen { koerper.setze(logLerp(520, 1350, glatt(x / 0.9)), 0.85); luft.setze(logLerp(2100, 3300, x), 1.4); tief.setze(320, 0.7) }
                else { koerper.setze(logLerp(1150, 430, glatt(x)), 0.7); luft.setze(logLerp(2600, 1700, x), 1.2); tief.setze(260, 0.6) }
            }
            if i % 2400 == 0 { ziel = Double.random(in: -1...1) }
            flatter += (ziel - flatter) * 0.0004
            let w = Double.random(in: -1...1)
            p0 = 0.99765 * p0 + w * 0.0990460; p1 = 0.96300 * p1 + w * 0.2965164; p2 = 0.57000 * p2 + w * 1.0526913
            let rosa = (p0 + p1 + p2 + w * 0.1848) * 0.25
            let huelle = einatmen ? strom(x, 1.6, 1.3) : strom(x, 1.25, 2.0)
            let mix = koerper.lauf(rosa) + luft.lauf(rosa) * (einatmen ? 0.38 : 0.22) + tief.lauf(rosa) * (einatmen ? 0.25 : 0.45)
            roh[i] = mix * huelle * (1 + 0.09 * flatter)
            spitze = max(spitze, abs(roh[i]))
        }
        let laut = (einatmen ? 0.30 : 0.27) / spitze
        return roh.map { Float($0 * laut) }
    }

    static func puffer(_ d: [Float]) -> AVAudioPCMBuffer? {
        guard let f = AVAudioFormat(standardFormatWithSampleRate: rate, channels: 1), let b = AVAudioPCMBuffer(pcmFormat: f, frameCapacity: AVAudioFrameCount(d.count)), let ziel = b.floatChannelData?[0] else { return nil }
        d.withUnsafeBufferPointer { ziel.update(from: $0.baseAddress!, count: d.count) }
        b.frameLength = AVAudioFrameCount(d.count)
        return b
    }
}
