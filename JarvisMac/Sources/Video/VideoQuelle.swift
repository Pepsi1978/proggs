import AppKit
import AVFoundation
import UniformTypeIdentifiers

/// Was ein Video ist, ohne es zu laden: Dauer, Bildgröße (aufrecht), Bildrate, Tonspur.
struct VideoInfo: Codable, Hashable, Sendable {
    var dauerMs: Int64
    var breite: Int
    var hoehe: Int
    var fps: Double?
    var hatTon: Bool
    var mime: String
}

/// Ein Einzelbild mit seiner Zeit in Sekunden ab Videobeginn (die tatsächlich dekodierte Stelle).
struct VideoBild: Sendable { let sekunde: Double; let dataUrl: String; let bytes: Int }

/// Ein Tonabschnitt als WAV (mono, 16 kHz) ab start Sekunden.
struct VideoTon: Sendable { let start: Double; let ende: Double; let dataUrl: String; let bytes: Int }

/// Fehler beim Lesen oder Analysieren eines Videos, mit verständlicher Meldung. astraNichtVerfuegbar: Astra war schon für den
/// ersten Schritt nicht erreichbar oder nicht bestätigt; am Video wurde noch nichts gelesen (Handy `AstraNichtVerfuegbar`).
struct VideoFehler: LocalizedError {
    let text: String
    var astraNichtVerfuegbar = false
    var errorDescription: String? { text }
}

/// Liest ein Video direkt aus seiner Datei, abschnittsweise (Handy `video/VideoQuelle.kt`): Einzelbilder über AVAssetImageGenerator
/// (genaue Bildstelle), Ton über AVAssetReader (mono, 16 kHz). Die Datei wird nie ganz geladen oder kopiert; im Speicher liegt nur der
/// angefragte Abschnitt. Bordmittel von macOS, kein ffmpeg nötig.
enum VideoQuelle {
    static let tonRate = 16_000
    private static let bildKanteMax = 1024
    private static let jpegQualitaet = 0.7

    /// Endungen, die als Video gelten (wie Windows); ob der Mac sie dekodieren kann, prüft das Probebild beim Anhängen.
    static let endungen = [".mp4", ".m4v", ".mov", ".wmv", ".avi", ".mkv", ".webm", ".3gp", ".mts", ".m2ts"]

    static func istVideo(_ url: URL) -> Bool {
        let e = url.pathExtension.lowercased()
        if e.isEmpty { return false }
        if endungen.contains("." + e) { return true }
        return UTType(filenameExtension: e)?.conforms(to: .movie) ?? false
    }
    static func istVideo(pfad: String) -> Bool { istVideo(URL(fileURLWithPath: pfad)) }

    static func info(_ pfad: String) async throws -> VideoInfo {
        let oeffnen = "Das Video lässt sich nicht öffnen (Datei nicht mehr erreichbar oder Format unbekannt)."
        guard FileManager.default.isReadableFile(atPath: pfad) else { throw VideoFehler(text: oeffnen) }
        let asset = AVURLAsset(url: URL(fileURLWithPath: pfad))
        let dauer: CMTime
        let spuren: [AVAssetTrack]
        do {
            dauer = try await asset.load(.duration)
            spuren = try await asset.loadTracks(withMediaType: .video)
        } catch { throw VideoFehler(text: oeffnen) }
        guard let spur = spuren.first else { throw VideoFehler(text: "Die Datei enthält keine Videospur.") }
        let sek = dauer.seconds
        guard sek.isFinite, sek > 0 else { throw VideoFehler(text: "Die Länge des Videos lässt sich nicht lesen.") }
        let groesse = (try? await spur.load(.naturalSize)) ?? .zero
        let transform = (try? await spur.load(.preferredTransform)) ?? .identity
        let rate = (try? await spur.load(.nominalFrameRate)) ?? 0
        let r = CGRect(origin: .zero, size: groesse).applying(transform)
        let w = Int(abs(r.width).rounded()), h = Int(abs(r.height).rounded())
        guard w > 0, h > 0 else { throw VideoFehler(text: "Die Datei enthält keine Videospur.") }
        let ton = !((try? await asset.loadTracks(withMediaType: .audio)) ?? []).isEmpty
        // Probebild: Kann der Mac die Videospur nicht dekodieren, merkt Frank das gleich beim Anhängen.
        let gen = generator(asset, kante: 160, breite: w, hoehe: h)
        guard await einzelbild(gen, sekunde: 0, dauer: sek) != nil else {
            throw VideoFehler(text: "Dieses Videoformat kann der Mac nicht dekodieren.")
        }
        let mime = UTType(filenameExtension: URL(fileURLWithPath: pfad).pathExtension.lowercased())?.preferredMIMEType ?? ""
        return VideoInfo(dauerMs: Int64(sek * 1000), breite: w, hoehe: h, fps: rate > 0 ? Double(rate) : nil, hatTon: ton, mime: mime)
    }

    /// Ein kleines Vorschaubild für die Anhangkachel (nil, wenn es nicht geht).
    static func vorschau(_ pfad: String, info: VideoInfo, kante: Int) async -> Data? {
        guard FileManager.default.isReadableFile(atPath: pfad) else { return nil }
        let asset = AVURLAsset(url: URL(fileURLWithPath: pfad))
        let gen = generator(asset, kante: kante, breite: info.breite, hoehe: info.hoehe)
        let dauer = Double(info.dauerMs) / 1000
        return await einzelbild(gen, sekunde: min(1.0, dauer / 2), dauer: dauer)?.daten
    }

    /// Bildgenerator für genaue Bildstellen (nächstes Bild, nicht das Schlüsselbild), aufrecht, längste Kante höchstens kante.
    private static func generator(_ asset: AVAsset, kante: Int, breite: Int, hoehe: Int) -> AVAssetImageGenerator {
        let gen = AVAssetImageGenerator(asset: asset)
        gen.appliesPreferredTrackTransform = true
        gen.requestedTimeToleranceBefore = .zero
        gen.requestedTimeToleranceAfter = .zero
        let k = Double(min(kante, bildKanteMax))
        let f = min(1.0, k / Double(max(1, max(breite, hoehe))))
        gen.maximumSize = CGSize(width: max(1, (Double(breite) * f).rounded()), height: max(1, (Double(hoehe) * f).rounded()))
        return gen
    }

    /// Ein Bild an genau dieser Stelle als JPEG samt der tatsächlich dekodierten Zeit.
    private static func einzelbild(_ gen: AVAssetImageGenerator, sekunde: Double, dauer: Double) async -> (daten: Data, sekunde: Double)? {
        var t = sekunde
        if t >= dauer { t = max(0, dauer - 0.001) }
        if t < 0 { t = 0 }
        do {
            let (bild, echt) = try await gen.image(at: CMTime(seconds: t, preferredTimescale: 600))
            let rep = NSBitmapImageRep(cgImage: bild)
            guard let jpg = rep.representation(using: .jpeg, properties: [.compressionFactor: jpegQualitaet]) else { return nil }
            let s = echt.seconds
            return (jpg, s.isFinite ? s : t)
        } catch { return nil }
    }

    /// Einzelbilder von start bis ausschließlich ende (Sekunden) mit proSekunde Bildern je Sekunde, längste Kante kante.
    /// fortschritt bekommt (fertig, gesamt).
    static func bilder(_ pfad: String, info: VideoInfo, start: Double, ende: Double, proSekunde: Double, kante: Int,
                       fortschritt: ((Int, Int) async -> Void)? = nil) async throws -> [VideoBild] {
        var zeiten: [Double] = []
        var i = 0
        while true {
            let t = start + Double(i) / proSekunde
            if t >= ende - 1e-6 { break }
            zeiten.append(t)
            i += 1
        }
        if zeiten.isEmpty { return [] }
        guard FileManager.default.isReadableFile(atPath: pfad) else {
            throw VideoFehler(text: "Das Video ist nicht mehr erreichbar (gelöscht, verschoben oder umbenannt). Bitte erneut anhängen.")
        }
        let asset = AVURLAsset(url: URL(fileURLWithPath: pfad))
        let gen = generator(asset, kante: min(max(kante, 160), bildKanteMax), breite: info.breite, hoehe: info.hoehe)
        let dauer = Double(info.dauerMs) / 1000
        var aus: [VideoBild] = []
        aus.reserveCapacity(zeiten.count)
        for (n, t) in zeiten.enumerated() {
            try Task.checkCancellation()
            if let b = await einzelbild(gen, sekunde: t, dauer: dauer) {
                aus.append(VideoBild(sekunde: b.sekunde, dataUrl: "data:image/jpeg;base64," + b.daten.base64EncodedString(), bytes: b.daten.count))
            }
            await fortschritt?(n + 1, zeiten.count)
        }
        return aus
    }

    /// Der Ton von start bis ende (Sekunden) als WAV, mono, 16 kHz, 16 Bit. Dekodiert nur diesen Abschnitt; was fehlt, bleibt gefüllt.
    /// nil, wenn das Video keine Tonspur hat.
    static func ton(_ pfad: String, start: Double, ende: Double) async throws -> VideoTon? {
        let weg = "Das Video ist nicht mehr erreichbar oder hat keine lesbare Tonspur. Bitte erneut anhängen."
        guard FileManager.default.isReadableFile(atPath: pfad) else { throw VideoFehler(text: weg) }
        let asset = AVURLAsset(url: URL(fileURLWithPath: pfad))
        let spuren: [AVAssetTrack]
        do { spuren = try await asset.loadTracks(withMediaType: .audio) } catch { throw VideoFehler(text: weg) }
        guard let spur = spuren.first else { return nil }
        let leser: AVAssetReader
        do { leser = try AVAssetReader(asset: asset) } catch { throw VideoFehler(text: weg) }
        let anfang = max(0, start)
        leser.timeRange = CMTimeRange(start: CMTime(seconds: anfang, preferredTimescale: 48_000),
                                      end: CMTime(seconds: max(anfang, ende), preferredTimescale: 48_000))
        let ausgabe = AVAssetReaderTrackOutput(track: spur, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVSampleRateKey: tonRate,
            AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 16,
            AVLinearPCMIsFloatKey: false,
            AVLinearPCMIsBigEndianKey: false,
            AVLinearPCMIsNonInterleaved: false,
        ])
        ausgabe.alwaysCopiesSampleData = false
        guard leser.canAdd(ausgabe) else { throw VideoFehler(text: "Die Tonspur kann der Mac nicht dekodieren.") }
        leser.add(ausgabe)
        guard leser.startReading() else { throw VideoFehler(text: "Die Tonspur lässt sich an dieser Stelle nicht lesen.") }
        defer { if leser.status == .reading { leser.cancelReading() } }

        let anzahl = max(1, Int((ende - start) * Double(tonRate)))
        var pcm = [Int16](repeating: 0, count: anzahl)
        var k = 0
        while k < anzahl, let puffer = ausgabe.copyNextSampleBuffer() {
            try Task.checkCancellation()
            guard let block = CMSampleBufferGetDataBuffer(puffer) else { continue }
            let laenge = CMBlockBufferGetDataLength(block)
            var roh = [Int16](repeating: 0, count: laenge / 2)
            let status = roh.withUnsafeMutableBytes { CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: laenge - laenge % 2, destination: $0.baseAddress!) }
            guard status == kCMBlockBufferNoErr else { continue }
            // Ein Puffer kann vor dem gewünschten Start beginnen: den Vorlauf überspringen, damit die Zeiten stimmen.
            let pts = CMSampleBufferGetPresentationTimeStamp(puffer).seconds
            var ab = 0
            if pts.isFinite, pts < anfang { ab = min(roh.count, Int(((anfang - pts) * Double(tonRate)).rounded())) }
            for j in ab..<roh.count where k < anzahl { pcm[k] = roh[j]; k += 1 }
        }
        if leser.status == .failed && k == 0 { throw VideoFehler(text: "Die Tonspur kann der Mac nicht dekodieren.") }
        // Fehlt am Ende etwas (Tonspur kürzer als das Bild): mit dem letzten Wert füllen, damit kein Knacken entsteht.
        if k > 0 { for j in k..<anzahl { pcm[j] = pcm[k - 1] } }
        let wav = wav(pcm)
        return VideoTon(start: start, ende: ende, dataUrl: "data:audio/wav;base64," + wav.base64EncodedString(), bytes: wav.count)
    }

    private static func wav(_ pcm: [Int16]) -> Data {
        let daten = pcm.count * 2
        var d = Data(capacity: 44 + daten)
        func u32(_ v: UInt32) { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        func u16(_ v: UInt16) { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        d.append(contentsOf: Array("RIFF".utf8)); u32(UInt32(36 + daten)); d.append(contentsOf: Array("WAVE".utf8))
        d.append(contentsOf: Array("fmt ".utf8)); u32(16); u16(1); u16(1); u32(UInt32(tonRate)); u32(UInt32(tonRate * 2)); u16(2); u16(16)
        d.append(contentsOf: Array("data".utf8)); u32(UInt32(daten))
        pcm.withUnsafeBufferPointer { p in
            for s in p { withUnsafeBytes(of: s.littleEndian) { d.append(contentsOf: $0) } }
        }
        return d
    }

    /// Sekunden als „m:ss“ bzw. „h:mm:ss“, mit Zehnteln, wenn genau.
    static func zeit(_ s: Double, genau: Bool = false) -> String {
        let ganz = max(0, s.isFinite ? s : 0)
        let sek = Int64(ganz)
        let h = sek / 3600, m = sek % 3600 / 60, rest = sek % 60
        let zehntel = genau ? "," + String(min(9, max(0, Int((ganz - Double(sek)) * 10)))) : ""
        return h > 0 ? String(format: "%lld:%02lld:%02lld", h, m, rest) + zehntel : String(format: "%lld:%02lld", m, rest) + zehntel
    }

    /// Zahl mit deutschem Komma und fester Nachkommazahl (wie "%.1f".format im Original, auf dem deutschen Handy).
    static func zahl(_ v: Double, _ stellen: Int) -> String {
        String(format: "%.\(stellen)f", locale: Locale(identifier: "de_DE"), v)
    }
}
