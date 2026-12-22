import AVFoundation
import CoreMedia
import Darwin
import Foundation

// Fernwartung, Teil ohne Oberfläche: Ziele, TCP-Protokoll (wie Handy `fernsteuerung/FernVerbindung.kt` und Windows `Oberflaeche/Fernwartung.cs`)
// und das Dekodieren des H.264-Bildes. Am Mac ohne ffmpeg: AVFoundation zeigt die Bilder direkt an.
// Rahmen in beide Richtungen: [1 Byte Typ][4 Byte Länge, Big Endian][Nutzlast].

/// Rechner, die Jarvis fernbedienen kann, mit ihrer Adresse im eigenen Tunnel (WireGuard); wie Fernziel.kt am Handy.
struct Fernziel: Identifiable, Equatable, Sendable {
    let kennung: String
    let label: String
    let adresse: String
    var port: UInt16 = 47800
    let dativ: String
    /// Kein Bildschirm, sondern die Server-Konsole im Browserfenster.
    var konsole = false
    var id: String { kennung }

    static let server = Fernziel(kennung: "server", label: "Hostinger", adresse: "10.8.0.1", port: 8090, dativ: "dem Hostinger-Server", konsole: true)
    static let hp = Fernziel(kennung: "hp", label: "HP-Laptop", adresse: "10.8.0.2", dativ: "dem HP-Laptop")
    static let power = Fernziel(kennung: "power", label: "Power-PC", adresse: "10.8.0.9", dativ: "dem Power-PC")
    static let strix = Fernziel(kennung: "strix", label: "ROG Strix", adresse: "10.8.0.10", dativ: "dem ROG Strix")

    /// Alle Ziele außer diesem Mac selbst, Reihenfolge wie in JarvisWindows.
    static let alle = [server, hp, power, strix]

    static func aus(_ kennung: String?) -> Fernziel? {
        let k = (kennung ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if let genau = alle.first(where: { $0.kennung == k || $0.label.lowercased() == k }) { return genau }
        // Eindeutige Namen zuerst; „Laptop“ allein meint den HP erst ganz zum Schluss (der ROG Strix ist auch einer).
        let woerter: [(Fernziel, [String])] = [(strix, ["strix", "rog"]), (power, ["power"]), (server, ["hosting", "server", "konsole"]), (hp, ["hp"]), (hp, ["laptop"])]
        return woerter.first { $0.1.contains { k.contains($0) } }?.0
    }
}

struct FernFehler: LocalizedError {
    let text: String
    /// Die Gegenseite hat die Verbindung geschlossen (kein Netzfehler).
    var ende = false
    var errorDescription: String? { text }
}

/// Ein TCP-Socket mit blockierendem Lesen und Schreiben auf eigenen Fäden. `schliessen` geht von jedem Faden aus und weckt beide;
/// die Nummer des Sockets wird erst mit dem Objekt frei, damit kein Faden auf einem fremden Socket weiterliest.
final class FernSocket: @unchecked Sendable {
    private let fd: Int32

    init(_ adresse: String, _ port: UInt16, wartezeitMs: Int32) throws {
        let nr = socket(AF_INET, SOCK_STREAM, 0)
        guard nr >= 0 else { throw FernFehler(text: Self.grund(errno)) }
        fd = nr
        func option(_ ebene: Int32, _ name: Int32, _ wert: Int32) { var w = wert; setsockopt(nr, ebene, name, &w, socklen_t(MemoryLayout<Int32>.size)) }
        option(SOL_SOCKET, SO_NOSIGPIPE, 1)
        option(IPPROTO_TCP, TCP_NODELAY, 1)
        option(SOL_SOCKET, SO_RCVBUF, 1 << 20)
        // Reißt der Tunnel ohne Abschied ab, blieben Lesen und Bild sonst minutenlang stehen: Das Lebenszeichen alle 3 s bleibt unquittiert.
        option(IPPROTO_TCP, TCP_RXT_CONNDROPTIME, 15)
        // Stockt der Tunnel, bricht das Senden nach 5 s ab und beendet die Sitzung, statt den Faden zu blockieren.
        var frist = timeval(tv_sec: 5, tv_usec: 0)
        setsockopt(nr, SOL_SOCKET, SO_SNDTIMEO, &frist, socklen_t(MemoryLayout<timeval>.size))

        var ziel = sockaddr_in()
        ziel.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        ziel.sin_family = sa_family_t(AF_INET)
        ziel.sin_port = port.bigEndian
        guard inet_pton(AF_INET, adresse, &ziel.sin_addr) == 1 else { throw FernFehler(text: "Ungültige Adresse \(adresse)") }
        let flaggen = fcntl(nr, F_GETFL, 0)
        _ = fcntl(nr, F_SETFL, flaggen | O_NONBLOCK)
        let r = withUnsafePointer(to: &ziel) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { connect(nr, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) } }
        if r != 0 {
            guard errno == EINPROGRESS else { throw FernFehler(text: Self.grund(errno)) }
            var p = pollfd(fd: nr, events: Int16(POLLOUT), revents: 0)
            let bis = DispatchTime.now().uptimeNanoseconds + UInt64(wartezeitMs) * 1_000_000
            var n: Int32 = 0
            repeat {
                let jetzt = DispatchTime.now().uptimeNanoseconds
                n = jetzt >= bis ? 0 : poll(&p, 1, Int32((bis - jetzt) / 1_000_000) + 1)
            } while n < 0 && errno == EINTR
            guard n > 0 else { throw FernFehler(text: "keine Antwort innerhalb von \(wartezeitMs) ms") }
            var fehler: Int32 = 0
            var laenge = socklen_t(MemoryLayout<Int32>.size)
            getsockopt(nr, SOL_SOCKET, SO_ERROR, &fehler, &laenge)
            guard fehler == 0 else { throw FernFehler(text: Self.grund(fehler)) }
        }
        _ = fcntl(nr, F_SETFL, flaggen)
    }

    deinit { close(fd) }

    private static func grund(_ nr: Int32) -> String { String(cString: strerror(nr)) }

    func schliessen() { shutdown(fd, SHUT_RDWR) }

    /// Kommt innerhalb der Frist etwas an? true = Daten, false = Verbindung zu, nil = still.
    func kommtEtwas(ms: Int32) -> Bool? {
        var p = pollfd(fd: fd, events: Int16(POLLIN), revents: 0)
        guard poll(&p, 1, ms) > 0 else { return nil }
        var b: UInt8 = 0
        return recv(fd, &b, 1, MSG_PEEK) > 0
    }

    func lies(_ n: Int) throws -> Data {
        var d = Data(count: n)
        var da = 0
        while da < n {
            let r = d.withUnsafeMutableBytes { recv(fd, $0.baseAddress! + da, n - da, 0) }
            if r == 0 { throw FernFehler(text: "Verbindung beendet", ende: true) }
            if r < 0 { if errno == EINTR { continue }; throw FernFehler(text: Self.grund(errno)) }
            da += r
        }
        return d
    }

    func schreib(_ d: Data) throws {
        var weg = 0
        while weg < d.count {
            let r = d.withUnsafeBytes { send(fd, $0.baseAddress! + weg, d.count - weg, 0) }
            if r < 0 { if errno == EINTR { continue }; throw FernFehler(text: Self.grund(errno)) }
            weg += r
        }
    }
}

/// Eine Live-Sitzung: liest auf einem Faden, schreibt auf einem zweiten in fester Reihenfolge (Tippen, runter/hoch) und hält sie mit einem
/// Lebenszeichen offen (ohne es beendet der Dienst die Sitzung nach 12 s). Alle Rückrufe kommen vom Lesefaden.
final class FernVerbindung: @unchecked Sendable {
    enum Ereignis {
        case verbunden
        case info(breite: Int, hoehe: Int, ok: Bool)
        case bild(Data)
        case gesperrt(Bool)
        case meldung(String)
        /// Ende der Sitzung; `verbunden` = die Verbindung kam zustande, `angemeldet` = der Dienst hat danach geantwortet. Kommt nie nach `stopp`.
        case ende(grund: String, vonDort: Bool, verbunden: Bool, angemeldet: Bool)
    }

    private let ziel: Fernziel
    private let token: String
    private let ereignis: (Ereignis) -> Void
    private let sperre = NSCondition()
    private var schlange: [Data] = []
    private var socket: FernSocket?
    private var beendet = false
    private var puls: DispatchSourceTimer?
    /// Warum das Senden scheiterte: Das Lesen sähe danach nur ein gewöhnliches Ende und nennte die Gegenseite als Ursache.
    private var sendeFehler: String?

    init(_ ziel: Fernziel, token: String, ereignis: @escaping (Ereignis) -> Void) {
        self.ziel = ziel
        self.token = token
        self.ereignis = ereignis
    }

    func start() { faden("Fernwartung-Lesen") { $0.lauf() } }

    /// Von der Oberfläche beendet: ohne Ende-Ereignis.
    func stopp() {
        sperre.lock()
        beendet = true
        let s = socket
        sperre.broadcast()
        sperre.unlock()
        s?.schliessen()
    }

    private func faden(_ name: String, _ arbeit: @escaping (FernVerbindung) -> Void) {
        let t = Thread { arbeit(self) }
        t.name = name
        t.qualityOfService = .userInteractive
        t.start()
    }

    private var istBeendet: Bool { sperre.withLock { beendet } }

    private func lauf() {
        var verbunden = false, angemeldet = false
        do {
            let s = try FernSocket(ziel.adresse, ziel.port, wartezeitMs: 8000)
            // Während des Verbindens geschlossen: gleich wieder auflegen, sonst hielte drüben eine Sitzung ohne Fenster.
            let weiter = sperre.withLock { () -> Bool in guard !beendet else { return false }; socket = s; return true }
            guard weiter else { s.schliessen(); return }
            verbunden = true
            faden("Fernwartung-Schreiben") { $0.schreiben(s) }
            senden(["token": token], typ: 0x10)
            senden(["t": "schluesselbild"])
            // Eigener Takt statt eines Timers am Hauptfaden: Ein offenes Menü oder langes Ziehen hielte ihn an und beendete die Sitzung.
            let takt = DispatchSource.makeTimerSource(queue: .global(qos: .userInitiated))
            takt.schedule(deadline: .now() + 3, repeating: 3)
            takt.setEventHandler { [weak self] in self?.senden(["t": "puls"]) }
            puls = takt
            takt.resume()
            ereignis(.verbunden)
            while !istBeendet {
                let kopf = [UInt8](try s.lies(5))
                let n = Int(kopf[1]) << 24 | Int(kopf[2]) << 16 | Int(kopf[3]) << 8 | Int(kopf[4])
                guard n <= 20_000_000 else { throw FernFehler(text: "Rahmen zu groß: \(n)") }
                let daten = n > 0 ? try s.lies(n) : Data()
                if kopf[0] == 0x02 { ereignis(.bild(daten)); continue }
                // Ein unlesbarer Zustand oder eine Meldung beendet die Sitzung nicht.
                guard let j = (try? JSONSerialization.jsonObject(with: daten)) as? [String: Any] else { continue }
                switch kopf[0] {
                case 0x01:
                    angemeldet = true
                    ereignis(.info(breite: (j["w"] as? NSNumber)?.intValue ?? 0, hoehe: (j["h"] as? NSNumber)?.intValue ?? 0, ok: j["ok"] as? Bool ?? true))
                case 0x03:
                    angemeldet = true
                    ereignis(.gesperrt(j["gesperrt"] as? Bool ?? false))
                case 0x04:
                    if let t = j["meldung"] as? String, !t.isEmpty { ereignis(.meldung(t)) }
                default: break
                }
            }
        } catch {
            if !istBeendet {
                let gesendet = sperre.withLock { sendeFehler }
                ereignis(.ende(grund: gesendet ?? error.localizedDescription, vonDort: gesendet == nil && (error as? FernFehler)?.ende == true, verbunden: verbunden, angemeldet: angemeldet))
            }
        }
        // Sonst hielte drüben eine tote Sitzung den Rechner wach und sperrte das Handy aus.
        puls?.cancel()
        stopp()
    }

    private func schreiben(_ s: FernSocket) {
        while true {
            sperre.lock()
            while schlange.isEmpty && !beendet { sperre.wait() }
            if beendet { sperre.unlock(); return }
            let d = schlange.removeFirst()
            sperre.unlock()
            // Senden stockt (Zeitlimit) oder die Verbindung ist zu: Das Lesen endet mit und meldet es.
            do { try s.schreib(d) } catch {
                sperre.withLock { sendeFehler = error.localizedDescription }
                s.schliessen()
                return
            }
        }
    }

    /// `verwerfbar`: Mausbewegungen fallen bei Rückstau (Tunnel stockt) weg, Klicks und Tasten bleiben.
    func senden(_ j: [String: Any], typ: UInt8 = 0x11, verwerfbar: Bool = false) {
        guard let nutz = try? JSONSerialization.data(withJSONObject: j) else { return }
        var d = Data([typ])
        withUnsafeBytes(of: UInt32(nutz.count).bigEndian) { d.append(contentsOf: $0) }
        d.append(nutz)
        sperre.lock()
        defer { sperre.unlock() }
        guard socket != nil, !beendet, !(verwerfbar && schlange.count > 20) else { return }
        schlange.append(d)
        sperre.signal()
    }
}

/// H.264 (Annex B, SPS und PPS vor jedem Schlüsselbild) → AVFoundation. Beginnt erst mit einem Schlüsselbild; nach einem Fehler frisch und mit
/// einem neuen. Wird nur vom Lesefaden der Verbindung benutzt.
final class FernDekoder: @unchecked Sendable {
    private let anzeige: AVSampleBufferVideoRenderer
    private let schluesselbildHolen: () -> Void
    private let aufgegeben: (String) -> Void
    private var format: CMVideoFormatDescription?
    private var sps = Data(), pps = Data()
    private var wartetAufSchluessel = true
    private var fehlstarts = 0
    private var aus = false

    init(_ anzeige: AVSampleBufferVideoRenderer, schluesselbildHolen: @escaping () -> Void, aufgegeben: @escaping (String) -> Void) {
        self.anzeige = anzeige
        self.schluesselbildHolen = schluesselbildHolen
        self.aufgegeben = aufgegeben
    }

    /// Zeigt ein Bild; true, wenn es angenommen wurde.
    func bild(_ d: Data) -> Bool {
        guard !aus else { return false }
        let teile = Self.nalEinheiten(d)
        let schluessel = teile.contains { d[$0.lowerBound] & 0x1F == 5 }
        if anzeige.status == .failed || anzeige.requiresFlushToResumeDecoding {
            neustart(anzeige.error?.localizedDescription ?? "Anzeige unterbrochen", zaehlt: anzeige.status == .failed)
        } else if anzeige.status == .rendering { fehlstarts = 0 }
        guard !aus, !wartetAufSchluessel || schluessel else { return false }
        if schluessel, let s = teile.first(where: { d[$0.lowerBound] & 0x1F == 7 }), let p = teile.first(where: { d[$0.lowerBound] & 0x1F == 8 }),
           format == nil || d[s] != sps || d[p] != pps {
            sps = Data(d[s]); pps = Data(d[p])
            format = Self.beschreibung(sps, pps)
        }
        guard let format else { wartetAufSchluessel = true; return false }
        guard let probe = Self.probe(d, teile, format) else { neustart("Bild nicht lesbar", zaehlt: true); return false }
        wartetAufSchluessel = false
        anzeige.enqueue(probe)
        return true
    }

    private func neustart(_ grund: String, zaehlt: Bool) {
        anzeige.flush()
        wartetAufSchluessel = true
        if zaehlt {
            fehlstarts += 1
            guard fehlstarts <= 3 else { aus = true; aufgegeben(grund); return }
        }
        schluesselbildHolen()
    }

    /// Bereiche der NAL-Einheiten ohne Startcode; versteht 3 und 4 Byte lange Startcodes.
    static func nalEinheiten(_ d: Data) -> [Range<Int>] {
        var anfaenge: [(code: Int, nal: Int)] = []
        d.withUnsafeBytes { (b: UnsafeRawBufferPointer) in
            var i = 0
            while i + 3 <= b.count {
                // Steht an der dritten Stelle etwas Größeres als 1, beginnt frühestens danach ein Startcode.
                if b[i + 2] > 1 { i += 3; continue }
                if b[i] == 0, b[i + 1] == 0, b[i + 2] == 1 {
                    anfaenge.append((i > 0 && b[i - 1] == 0 ? i - 1 : i, i + 3))
                    i += 3
                } else { i += 1 }
            }
        }
        return anfaenge.indices.compactMap { k in
            let von = anfaenge[k].nal, bis = k + 1 < anfaenge.count ? anfaenge[k + 1].code : d.count
            return von < bis ? (d.startIndex + von)..<(d.startIndex + bis) : nil
        }
    }

    private static func beschreibung(_ sps: Data, _ pps: Data) -> CMVideoFormatDescription? {
        var f: CMVideoFormatDescription?
        sps.withUnsafeBytes { s in
            pps.withUnsafeBytes { p in
                let zeiger = [s.bindMemory(to: UInt8.self).baseAddress!, p.bindMemory(to: UInt8.self).baseAddress!]
                _ = CMVideoFormatDescriptionCreateFromH264ParameterSets(allocator: nil, parameterSetCount: 2, parameterSetPointers: zeiger,
                                                                        parameterSetSizes: [sps.count, pps.count], nalUnitHeaderLength: 4, formatDescriptionOut: &f)
            }
        }
        return f
    }

    /// Startcodes durch Längen ersetzen (AVCC), sofort anzeigen statt nach Zeitplan.
    private static func probe(_ d: Data, _ teile: [Range<Int>], _ format: CMVideoFormatDescription) -> CMSampleBuffer? {
        var avcc = Data(capacity: d.count + 16)
        for t in teile where ![6, 7, 8, 9].contains(d[t.lowerBound] & 0x1F) {
            withUnsafeBytes(of: UInt32(t.count).bigEndian) { avcc.append(contentsOf: $0) }
            avcc.append(d[t])
        }
        guard !avcc.isEmpty else { return nil }
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: avcc.count, blockAllocator: nil, customBlockSource: nil,
                                                 offsetToData: 0, dataLength: avcc.count, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block) == noErr, let block,
              avcc.withUnsafeBytes({ CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block, offsetIntoDestination: 0, dataLength: avcc.count) }) == noErr
        else { return nil }
        var probe: CMSampleBuffer?
        var groesse = avcc.count
        var zeit = CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: CMClockGetTime(CMClockGetHostTimeClock()), decodeTimeStamp: .invalid)
        guard CMSampleBufferCreateReady(allocator: nil, dataBuffer: block, formatDescription: format, sampleCount: 1, sampleTimingEntryCount: 1, sampleTimingArray: &zeit,
                                        sampleSizeEntryCount: 1, sampleSizeArray: &groesse, sampleBufferOut: &probe) == noErr, let probe else { return nil }
        if let anhang = CMSampleBufferGetSampleAttachmentsArray(probe, createIfNecessary: true) as? [NSMutableDictionary] {
            anhang.first?[kCMSampleAttachmentKey_DisplayImmediately] = true
        }
        return probe
    }
}
