import AVFoundation
import CryptoKit
import Foundation

extension Stimme {
    /// Gespräch, vorgelesene Antwort oder Aufnahme: Atemübung und mentale Sätze ruhen so lange.
    static var belegt: Bool { SprachSchleife.shared.zustand != .aus || shared.spricht || Diktat.shared.aktiv }
}

/// Einzelne Ansagen als fertiger Ton in Jarvis' gewählter Stimme (samt Rückfallkette, zuletzt die Systemstimme). So steht ihre Länge vor dem Abspielen fest,
/// und sie lassen sich anhalten und eigens in der Lautstärke regeln.
@MainActor enum SprachClip {
    nonisolated static let format = AVAudioFormat(standardFormatWithSampleRate: 24_000, channels: 1)!

    static func dauer(_ b: AVAudioPCMBuffer) -> Double { Double(b.frameLength) / b.format.sampleRate }
    /// Ungefähre Sprechdauer, solange der Ton noch fehlt.
    static func schaetze(_ text: String) -> Double { Double(text.count) / 14.5 + 0.35 }

    /// `merken` legt den Ton je Stimme und Tempo auf der Platte ab, für feste Ansagen, die pünktlich kommen müssen.
    static func hole(_ text: String, merken: Bool = false) async -> AVAudioPCMBuffer? {
        let sauber = SprechText.fuerStimme(text)
        guard !sauber.isEmpty else { return nil }
        let stand = VorleseEinstellungen.shared.stand(sonderStimme: nil)
        let datei = merken ? ablage(sauber, stand) : nil
        if let datei, let ton = lies(datei) { return ton }
        if stand.anbieter != .system {
            let stuecke = SprechText.stuecke(sauber)
            let ergebnis = await Task.detached { () -> (AVAudioPCMBuffer, Bool)? in
                var teile: [AVAudioPCMBuffer] = [], eigene = true
                for s in stuecke {
                    guard let (ton, anbieter) = try? await VorleseSynthese.synthetisiere(s, stand),
                          let b = VorleseSynthese.puffer(ton, format: format, strecken: anbieter.istGemini ? stand.tempo(anbieter) : 1) else { return nil }
                    teile.append(b); eigene = eigene && anbieter == stand.anbieter
                }
                return verbinde(teile).map { ($0, eigene) }
            }.value
            if Task.isCancelled { return nil }
            if let (ton, eigene) = ergebnis {
                // Eine Ersatzstimme nicht aufheben: Beim nächsten Mal soll wieder die gewählte sprechen.
                if eigene, let datei { schreibe(ton, datei) }
                return ton
            }
        }
        let ton = await systemTon(sauber, tempo: stand.tempo(.system))
        if stand.anbieter == .system, let ton, let datei { schreibe(ton, datei) }
        return ton
    }

    nonisolated private static func verbinde(_ teile: [AVAudioPCMBuffer]) -> AVAudioPCMBuffer? {
        guard teile.count > 1 else { return teile.first }
        let n = teile.reduce(0) { $0 + $1.frameLength }
        guard let aus = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: n), let ziel = aus.floatChannelData?[0] else { return nil }
        for t in teile {
            guard let q = t.floatChannelData?[0] else { return nil }
            ziel.advanced(by: Int(aus.frameLength)).update(from: q, count: Int(t.frameLength))
            aus.frameLength += t.frameLength
        }
        return aus
    }

    /// Die Systemstimme schreibt in eine Datei statt zu sprechen.
    private static func systemTon(_ text: String, tempo: Double) async -> AVAudioPCMBuffer? {
        let datei = FileManager.default.temporaryDirectory.appendingPathComponent("jarvis-ansage-\(UUID().uuidString).caf")
        defer { try? FileManager.default.removeItem(at: datei) }
        let u = AVSpeechUtterance(string: text)
        u.voice = Stimme.besteDeutscheStimme()
        u.rate = Float(min(max(Double(AVSpeechUtteranceDefaultSpeechRate) * tempo, 0.3), 0.65))
        let sprecher = AVSpeechSynthesizer(), schreiber = Schreiber(datei)
        sprecher.delegate = schreiber
        await withCheckedContinuation { (k: CheckedContinuation<Void, Never>) in
            schreiber.fertig = k
            sprecher.write(u) { b in if let b = b as? AVAudioPCMBuffer, b.frameLength > 0 { schreiber.nimm(b) } }
            // Meldet sich die Systemstimme nie, darf niemand ewig warten.
            DispatchQueue.global().asyncAfter(deadline: .now() + 20) { schreiber.nimm(nil) }
        }
        withExtendedLifetime(sprecher) {}
        guard let daten = try? Data(contentsOf: datei) else { return nil }
        return await Task.detached { VorleseSynthese.puffer(VorleseTon(daten: daten, endung: "caf"), format: format, strecken: 1) }.value
    }

    private final class Schreiber: NSObject, AVSpeechSynthesizerDelegate, @unchecked Sendable {
        private let ziel: URL, sperre = NSLock()
        private var datei: AVAudioFile?
        var fertig: CheckedContinuation<Void, Never>?
        init(_ ziel: URL) { self.ziel = ziel }
        func speechSynthesizer(_ s: AVSpeechSynthesizer, didFinish u: AVSpeechUtterance) { nimm(nil) }
        func speechSynthesizer(_ s: AVSpeechSynthesizer, didCancel u: AVSpeechUtterance) { nimm(nil) }
        /// nil ist das Ende.
        func nimm(_ b: AVAudioPCMBuffer?) {
            sperre.lock(); defer { sperre.unlock() }
            guard fertig != nil else { return }
            if let b {
                if datei == nil { datei = try? AVAudioFile(forWriting: ziel, settings: b.format.settings, commonFormat: b.format.commonFormat, interleaved: b.format.isInterleaved) }
                if (try? datei?.write(from: b)) != nil { return }
            }
            datei = nil // schließt die Datei
            let k = fertig; fertig = nil; k?.resume()
        }
    }

    // MARK: Ablage

    private static let ordner = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("de.frank.jarvis.ansagen", isDirectory: true)

    private static func ablage(_ text: String, _ s: VorleseStand) -> URL {
        let kennung = "\(s.anbieter.rawValue)|\(s.stimme(s.anbieter))|\(s.tempo(s.anbieter))|\(text)"
        return ordner.appendingPathComponent(SHA256.hash(data: Data(kennung.utf8)).prefix(16).map { String(format: "%02x", $0) }.joined() + ".caf")
    }
    private static func lies(_ u: URL) -> AVAudioPCMBuffer? {
        guard let f = try? AVAudioFile(forReading: u), f.processingFormat == format else { return nil }
        return VorleseSynthese.ganz(f)
    }
    private static func schreibe(_ b: AVAudioPCMBuffer, _ u: URL) {
        try? FileManager.default.createDirectory(at: ordner, withIntermediateDirectories: true)
        // Erst fertig schreiben, dann an seinen Platz: Ein Abbruch hinterlässt keine halbe Ansage.
        let halb = u.deletingPathExtension().appendingPathExtension("neu.caf")
        do {
            try AVAudioFile(forWriting: halb, settings: b.format.settings).write(from: b)
            try? FileManager.default.removeItem(at: u)
            try FileManager.default.moveItem(at: halb, to: u)
        } catch { try? FileManager.default.removeItem(at: halb) }
    }
}

/// Spielt fertige Ansagen, pausierbar und mit eigener Lautstärke, getrennt von Jarvis' Antworten.
@MainActor final class ClipSpieler {
    private var engine: AVAudioEngine?
    private var knoten: AVAudioPlayerNode?
    /// Laufende Nummer der Ausgabe und die letzte, die ganz zu hören war.
    private var nummer = 0
    private var gespielt = 0
    private(set) var pausiert = false
    var lautstaerke: Float = 1 { didSet { knoten?.volume = lautstaerke } }

    /// Kehrt zurück, wenn der Ton zu Ende ist. Falsch: gestoppt oder die Tonausgabe ist ausgefallen (etwa beim Wechsel des Kopfhörers).
    func spiele(_ ton: AVAudioPCMBuffer) async -> Bool {
        nummer += 1
        let meine = nummer
        guard let k = bereit() else { return false }
        k.stop()
        k.scheduleBuffer(ton, completionCallbackType: .dataPlayedBack) { [weak self] _ in
            Task { @MainActor in if let self { self.gespielt = max(self.gespielt, meine) } }
        }
        if !pausiert { await los(k) }
        while nummer == meine, gespielt < meine {
            if Task.isCancelled { stopp(); return false }
            if !pausiert, engine?.isRunning != true { verwerfen(); return false }
            try? await Task.sleep(for: .milliseconds(40))
        }
        return nummer == meine
    }
    func pause() {
        guard !pausiert else { return }
        pausiert = true; knoten?.pause(); engine?.pause()
    }
    func weiter() {
        guard pausiert else { return }
        pausiert = false
        guard let e = engine, let k = knoten else { return }
        do { try e.start() } catch { verwerfen(); return }
        if gespielt < nummer { Task { await los(k) } }
    }
    /// Beendet die Ausgabe; eine Pause gilt danach nicht mehr.
    func stopp() { nummer += 1; gespielt = nummer; pausiert = false; verwerfen() }

    private func los(_ k: AVAudioPlayerNode) async {
        // play() kann ohne Tonlauf lange warten und dann eine Ausnahme werfen: nicht auf dem Hauptfaden (wie in Stimme).
        if let f = await Task.detached(operation: { JarvisSpielen(k) }).value, k === knoten {
            log("fehler", "Ansage spielt nicht", ergebnis: f.localizedDescription, melden: false); verwerfen()
        }
    }
    private func bereit() -> AVAudioPlayerNode? {
        if let knoten, let engine, pausiert || engine.isRunning { return knoten }
        let e = AVAudioEngine(), k = AVAudioPlayerNode()
        e.attach(k); e.connect(k, to: e.mainMixerNode, format: SprachClip.format)
        if !pausiert { do { try e.start() } catch { log("fehler", "Ansage: Ton nicht verfügbar", ergebnis: error.localizedDescription, melden: false); return nil } }
        k.volume = lautstaerke
        engine = e; knoten = k
        return k
    }
    private func verwerfen() { knoten?.stop(); engine?.stop(); engine = nil; knoten = nil }
}
