import AVFoundation
import Foundation

/// Liest die mentalen Sätze vor, wie `mentalitaet/MentalitaetSpieler.kt` am Handy: Endlosschleife über einen Reiter in seiner Reihenfolge oder zufällig über alle,
/// jeder Satz mit seinen Wiederholungen, dazwischen die eingestellte Pause. Änderungen an Sätzen und Einstellungen gelten ab dem nächsten Schritt.
@MainActor @Observable
final class MentalSpieler {
    static let shared = MentalSpieler()
    enum Quelle: Equatable { case reiter(Int64), zufall }
    enum Phase { case laedt, spricht, ruht }
    struct Schritt: Equatable { let satz: Int64; let text: String; let wiederholung: Int; let gesamt: Int }

    private(set) var quelle: Quelle?
    private(set) var phase = Phase.laedt
    private(set) var schritt: Schritt?
    private(set) var durchlauf = 1
    private(set) var pausiert = false
    /// Warum die Wiedergabe nicht begann oder von selbst endete.
    var hinweis = ""

    @ObservationIgnored private let ton = ClipSpieler()
    @ObservationIgnored private let probeTon = ClipSpieler()
    @ObservationIgnored private var zufall = MentalZufall()
    @ObservationIgnored private var beginn = Date()
    @ObservationIgnored private var lauf: Task<Void, Never>?
    @ObservationIgnored private var waechter: Task<Void, Never>?
    @ObservationIgnored private var pauseDurchGespraech = false
    @ObservationIgnored private var wach: NSObjectProtocol?

    private var saetze: [MentalSatz] { HandyTools.shared.mentalSaetze ?? [] }
    /// Liest, oder liest von selbst weiter, sobald das Gespräch zu Ende ist.
    var willLaufen: Bool { quelle != nil && (!pausiert || pauseDurchGespraech) }
    /// Ende des Sleep-Timers; nil = aus.
    var schlafEnde: Date? { quelle != nil && HandyTools.shared.mentalSleep ? beginn.addingTimeInterval(Double(HandyTools.shared.mentalSleepMinuten) * 60) : nil }

    func starten(_ q: Quelle) {
        beenden()
        zufall = MentalZufall()
        guard !plan(q).isEmpty else { hinweis = q == .zufall ? "Es gibt noch keine mentalen Sätze." : "In diesem Reiter sind noch keine Sätze."; return }
        AtemUebung.shared.beenden()
        probeTon.stopp()
        quelle = q; beginn = Date(); durchlauf = 1; phase = .laedt
        lautstaerkeAnwenden()
        // Per Sprache gestartet: Der erste Satz kommt, sobald das Gespräch zu Ende ist.
        if Stimme.belegt { pausiert = true; pauseDurchGespraech = true; ton.pause() }
        wachHalten(true)
        log("oberflaeche", "Mentalität: Vorlesen gestartet", wo: "Tools", ergebnis: q == .zufall ? "Zufall" : "Reiter")
        lauf = Task { [weak self] in await self?.schleife(q) }
        waechter = Task { [weak self] in await self?.wache() }
    }

    func pause() {
        guard quelle != nil else { return }
        // Auch wenn ein Gespräch schon anhält: Es bleibt danach still, bis Frank fortsetzt.
        pauseDurchGespraech = false
        guard !pausiert else { return }
        pausiert = true; ton.pause(); wachHalten(false)
    }
    func weiter() {
        guard quelle != nil, pausiert else { return }
        if Stimme.belegt { pauseDurchGespraech = true; return }
        // In der Pause abgelaufen: still enden, statt kurz weiterzulesen.
        if let e = schlafEnde, e <= Date() { beenden(); return }
        AtemUebung.shared.beenden()
        pauseDurchGespraech = false; pausiert = false
        wachHalten(true); ton.weiter()
    }
    func beenden() {
        lauf?.cancel(); lauf = nil; waechter?.cancel(); waechter = nil
        ton.stopp(); wachHalten(false)
        quelle = nil; schritt = nil; pausiert = false; pauseDurchGespraech = false; hinweis = ""
    }

    /// Prozent gehörrichtig: 50 klingt etwa halb so laut wie 100.
    func lautstaerkeAnwenden() {
        let p = Float(min(max(HandyTools.shared.mentalLautstaerke, 0), 100)) / 100
        ton.lautstaerke = p * p; probeTon.lautstaerke = p * p
    }
    func probe() async {
        lautstaerkeAnwenden()
        guard let b = await SprachClip.hole("So klingt das Vorlesen deiner mentalen Sätze bei dieser Lautstärke.", merken: true), quelle == nil || pausiert, !Stimme.belegt else { return }
        _ = await probeTon.spiele(b)
        probeTon.stopp()
    }

    private func wachHalten(_ an: Bool) {
        if an, wach == nil { wach = ProcessInfo.processInfo.beginActivity(options: .userInitiated, reason: "Mentale Sätze") }
        if !an, let w = wach { ProcessInfo.processInfo.endActivity(w); wach = nil }
    }

    /// Per Sprache genannte Minuten zählen ab jetzt, nicht ab dem Vorlesestart (wie am Handy).
    func sleepAbJetzt() { if quelle != nil { beginn = Date() } }

    /// Sprachgespräche gehen vor, und der Sleep-Timer beendet still. Schalter und Dauer gelten auch mitten in der Wiedergabe.
    private func wache() async {
        var war = (an: HandyTools.shared.mentalSleep, minuten: HandyTools.shared.mentalSleepMinuten)
        while !Task.isCancelled {
            if !pausiert, Stimme.belegt { pause(); pauseDurchGespraech = true } else if pausiert, pauseDurchGespraech, !Stimme.belegt { weiter() }
            let ist = (an: HandyTools.shared.mentalSleep, minuten: HandyTools.shared.mentalSleepMinuten)
            // Er zählt ab Vorlesestart. Gerade erst eingeschaltet oder verkürzt und schon überschritten: Dann zählt er ab jetzt, statt sofort abzubrechen.
            if ist != war, let e = schlafEnde, e <= Date() { beginn = Date() }
            war = ist
            if let e = schlafEnde, e <= Date() { log("oberflaeche", "Mentalität: Sleep-Timer abgelaufen", wo: "Tools"); beenden(); return }
            try? await Task.sleep(for: .milliseconds(200))
        }
    }

    private func schleife(_ q: Quelle) async {
        var letzter: Schritt?, letzterPlan: [Schritt] = []
        var vorab: (schritt: Schritt, ton: Task<AVAudioPCMBuffer?, Never>)?
        defer { vorab?.ton.cancel() }
        while !Task.isCancelled {
            let (jetzt, stelle, neu) = ziel(q, nach: letzter, letzterPlan)
            guard jetzt.indices.contains(stelle) else { beenden(); hinweis = "Es gibt hier keine Sätze mehr, das Vorlesen ist beendet."; return }
            let s = jetzt[stelle]
            if neu {
                durchlauf += 1
                if q == .zufall { zufall.beginnt(saetze, mit: s.satz) }
                // Am Handy inzwischen Geändertes kommt so spätestens nach einigen Durchläufen an.
                if Date().timeIntervalSince(HandyTools.shared.datenStand) > 300 { Task { await HandyTools.shared.ladeDaten() } }
            }
            schritt = s; phase = .laedt
            // Vorbereitet gilt nur, was noch genau so an der Reihe ist.
            if let v = vorab, v.schritt.satz != s.satz || v.schritt.wiederholung != s.wiederholung || v.schritt.text != s.text { v.ton.cancel(); vorab = nil }
            var b = await (vorab?.ton ?? Task { await SprachClip.hole(s.text) }).value
            vorab = nil
            // Kopfhörer gewechselt oder Ton gerade nicht verfügbar: denselben Satz noch einmal, aber nicht endlos.
            for versuch in 1... {
                if Task.isCancelled { return }
                if b == nil { phase = .laedt; b = await SprachClip.hole(s.text) }
                if Task.isCancelled { return }
                if let b {
                    phase = .spricht
                    let danach = ziel(q, nach: s, jetzt)
                    if vorab == nil, danach.plan.indices.contains(danach.stelle) { let n = danach.plan[danach.stelle]; vorab = (n, Task { await SprachClip.hole(n.text) }) }
                    if await ton.spiele(b) { break }
                    if Task.isCancelled { return }
                }
                guard versuch < 4 else {
                    beenden(); hinweis = "Die Stimme oder die Tonausgabe ist gerade nicht verfügbar, das Vorlesen ist beendet."
                    log("fehler", "Mentalität: Vorlesen abgebrochen, kein Ton", wo: "Tools", melden: false); return
                }
                try? await Task.sleep(for: .seconds(versuch))
            }
            letzter = s; letzterPlan = zufallsPlan(q) ?? jetzt
            phase = .ruht
            var gewartet = 0.0
            while !Task.isCancelled, gewartet < Double(HandyTools.shared.mentalPause) {
                let t = Date()
                try? await Task.sleep(for: .milliseconds(100))
                if !pausiert { gewartet += Date().timeIntervalSince(t) }
            }
        }
    }

    // MARK: Reihenfolge

    private func plan(_ q: Quelle) -> [Schritt] {
        switch q {
        case .reiter(let id): return Self.schritte(saetze.filter { $0.reiter == id })
        case .zufall: return zufall.plan(saetze)
        }
    }
    private func zufallsPlan(_ q: Quelle) -> [Schritt]? { q == .zufall ? zufall.plan(saetze) : nil }

    private func ziel(_ q: Quelle, nach letzter: Schritt?, _ letzterPlan: [Schritt]) -> (plan: [Schritt], stelle: Int, neu: Bool) {
        let p = plan(q), (i, neu) = Self.naechster(p, letzterPlan, letzter)
        return neu && q == .zufall ? (zufall.naechsterPlan(saetze), 0, true) : (p, i, neu)
    }

    /// Zwei Sätze A (2) und B (3) ergeben A 1/2, A 2/2, B 1/3, B 2/3, B 3/3.
    nonisolated static func schritte(_ saetze: [MentalSatz]) -> [Schritt] {
        saetze.flatMap { s -> [Schritt] in
            let text = s.text.trimmingCharacters(in: .whitespacesAndNewlines)
            return text.isEmpty ? [] : (1...s.wiederholungen).map { Schritt(satz: s.id, text: text, wiederholung: $0, gesamt: s.wiederholungen) }
        }
    }
    /// Der Schritt nach `letzter` im jetzigen Plan: die nächste Wiederholung, sonst der folgende Satz, am Ende ein neuer Durchlauf.
    /// Ist der letzte Satz gelöscht, geht es beim nächsten noch vorhandenen aus der alten Reihenfolge weiter.
    nonisolated static func naechster(_ plan: [Schritt], _ letzterPlan: [Schritt], _ letzter: Schritt?) -> (Int, Bool) {
        guard let l = letzter, !plan.isEmpty else { return (0, false) }
        if let i = plan.firstIndex(where: { $0.satz == l.satz && $0.wiederholung == l.wiederholung + 1 }) { return (i, false) }
        if let i = plan.lastIndex(where: { $0.satz == l.satz }) { return i + 1 < plan.count ? (i + 1, false) : (0, true) }
        let alt = letzterPlan.lastIndex { $0.satz == l.satz } ?? -1
        for s in letzterPlan.dropFirst(alt + 1) { if let i = plan.firstIndex(where: { $0.satz == s.satz }) { return (i, false) } }
        return (0, true)
    }
}

/// Zufall über alle Reiter: Jeder Durchlauf ist eine neue Folge, jeder Satz genau einmal. Die nächste Folge steht vor dem Ende der laufenden fest und beginnt nie
/// mit deren letztem Satz. Neue Sätze kommen hinten an, gelöschte fallen weg.
struct MentalZufall {
    private var folge: [Int64]?
    private var naechste: [Int64]?

    private func da(_ s: [MentalSatz]) -> [Int64: MentalSatz] {
        Dictionary(s.filter { !$0.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
    }
    mutating func plan(_ saetze: [MentalSatz]) -> [MentalSpieler.Schritt] {
        let vorhanden = da(saetze)
        var f = (folge ?? vorhanden.keys.shuffled()).filter { vorhanden[$0] != nil }
        f += Set(vorhanden.keys).subtracting(f).shuffled()
        folge = f
        return MentalSpieler.schritte(f.compactMap { vorhanden[$0] })
    }
    mutating func naechsterPlan(_ saetze: [MentalSatz]) -> [MentalSpieler.Schritt] {
        _ = plan(saetze)
        let vorhanden = da(saetze), letzte = folge?.last
        if let n = naechste, Set(n) == Set(vorhanden.keys), n.count < 2 || n.first != letzte { return MentalSpieler.schritte(n.compactMap { vorhanden[$0] }) }
        var n = vorhanden.keys.shuffled()
        if n.count >= 2, n[0] == letzte { n.swapAt(0, Int.random(in: 1..<n.count)) }
        naechste = n
        return MentalSpieler.schritte(n.compactMap { vorhanden[$0] })
    }
    /// Der nächste Durchlauf beginnt wirklich, mit dem Satz, der vorbereitet wurde.
    mutating func beginnt(_ saetze: [MentalSatz], mit erster: Int64) {
        _ = naechsterPlan(saetze)
        guard let n = naechste else { return }
        folge = [erster] + n.filter { $0 != erster }
        naechste = nil
    }
}
