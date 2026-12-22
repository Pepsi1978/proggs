import AppKit
import AVFoundation
import Observation
import SwiftUI
import WebKit

/// Fernwartung wie am Handy und in JarvisWindows (ab 1.0.61): Knopf über „Neue Session“, Auswahl der Rechner, Live-Bild mit Maus und Tastatur,
/// Vollbild; der Hostinger-Server öffnet seine Konsole. Protokoll und Bild: `FernVerbindung.swift`.
@MainActor @Observable final class Fernwartung {
    static let shared = Fernwartung()
    /// Die Zielreihe neben dem Knopf ist aufgeklappt.
    var offen = false
    /// Ergebnis der letzten Prüfung (fehlt ein Ziel: noch in Prüfung).
    private(set) var erreichbar: [String: Bool] = [:]
    @ObservationIgnored private var pruefung = 0
    /// Offene Fenster je Ziel: Die Dienste nehmen nur eine Live-Sitzung an, ein zweites Fenster würde das erste abhängen.
    @ObservationIgnored private var fenster: [String: FernwartungsFenster] = [:]

    /// Eine Live-Sitzung läuft gerade (für die Jarvis-Verteilung, `SprachSchleife.liveStatusSchreiben`).
    var verbunden: Bool { fenster.values.contains { ($0 as? FernFenster)?.aktiv == true } }

    func umschalten() {
        offen.toggle()
        if offen { pruefen() }
    }

    /// Alle Ziele gleichzeitig prüfen; jedes erscheint, sobald es geantwortet hat.
    func pruefen() {
        pruefung += 1
        let nr = pruefung
        erreichbar = [:]
        for z in Fernziel.alle {
            Task {
                let ok = await Self.bereit(z)
                if nr == pruefung { erreichbar[z.kennung] = ok }
            }
        }
    }

    /// Port offen allein reicht nicht: Die Weiterleitung nimmt auch ohne Dienst an und schließt dann sofort. Der Dienst selbst wartet still auf
    /// die Anmeldung. Im Tunnel geht gelegentlich ein Verbindungsversuch verloren, darum wird einmal nachgefasst.
    private static func bereit(_ z: Fernziel) async -> Bool {
        await withCheckedContinuation { fort in
            Thread.detachNewThread {
                let ok = [Int32(6000), 4000].contains { frist in
                    guard let s = try? FernSocket(z.adresse, z.port, wartezeitMs: frist) else { return false }
                    defer { s.schliessen() }
                    return z.konsole || s.kommtEtwas(ms: 800) != false
                }
                fort.resume(returning: ok)
            }
        }
    }

    /// Gemeinsamer Zugang der Fernsteuerungsdienste. Die Dienste lesen die Datei in ~/SK bei jeder Anmeldung, darum gilt sie zuerst (ein neuer
    /// Zugang wird übernommen); der Tresor ist nur der Rückfall, wenn die Datei fehlt.
    static func token() -> String {
        let datei = ((try? String(contentsOf: Pfade.sk("Jarvis/fernsteuerung-token.txt"), encoding: .utf8)) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let tresor = Tresor.lade(String.self, name: "fernsteuerung", klartext: Pfade.unterstuetzung.appendingPathComponent("fernsteuerung.txt")) ?? ""
        if !datei.isEmpty && datei != tresor { Tresor.sichere(datei, name: "fernsteuerung") }
        let t = datei.isEmpty ? tresor : datei
        if !t.isEmpty { Geheimnisse.setzen("fernsteuerung", [t]) }
        return t
    }

    /// Öffnet die Fernwartung zum Ziel (Server: Konsole); ist sie schon offen, kommt das Fenster nach vorn. Liefert einen Fehler oder nil.
    func oeffnen(_ z: Fernziel) -> String? {
        offen = false
        guard !Self.token().isEmpty else { return "Der Zugang zu \(z.dativ) fehlt (SK/Jarvis/fernsteuerung-token.txt)." }
        let f: FernwartungsFenster
        if let da = fenster[z.kennung] { f = da } else {
            f = z.konsole ? ServerKonsoleFenster(z) : FernFenster(z)
            f.beiSchluss = { [weak self] in self?.fenster[z.kennung] = nil; SprachSchleife.liveStatusSchreiben() }
            fenster[z.kennung] = f
        }
        if f.isMiniaturized { f.deminiaturize(nil) }
        NSApp.activate()
        f.makeKeyAndOrderFront(nil)
        f.gezeigt()
        return nil
    }
}

/// Eigenes Fenster je Rechner. `AppSteuerung` erkennt an der Klasse, dass das nicht Jarvis' Hauptfenster ist.
@MainActor class FernwartungsFenster: NSWindow, NSWindowDelegate {
    let ziel: Fernziel
    var beiSchluss: (() -> Void)?

    init(_ z: Fernziel, groesse: NSSize) {
        ziel = z
        super.init(contentRect: NSRect(origin: .zero, size: groesse), styleMask: [.titled, .closable, .miniaturizable, .resizable], backing: .buffered, defer: false)
        title = "Fernwartung – \(z.label)"
        backgroundColor = .black
        isReleasedWhenClosed = false
        tabbingMode = .disallowed
        collectionBehavior = [.fullScreenPrimary]
        contentMinSize = NSSize(width: 480, height: 320)
        delegate = self
        center()
    }

    /// Nach dem Zeigen: beim ersten Mal verbinden, nach einem Abbruch neu.
    func gezeigt() {}
    func geschlossen() {}
    func windowWillClose(_ notification: Notification) { geschlossen(); beiSchluss?() }
}

// MARK: - Live-Bild

@MainActor final class FernFenster: FernwartungsFenster {
    private let flaeche: FernFlaeche
    private let leiste = FernLeisteStand()
    private var verbindung: FernVerbindung?
    /// Zählt je Verbindungsversuch: Späte Ereignisse einer alten Verbindung zählen nicht.
    private var nummer = 0
    private var bildDa = false
    private var gesperrt = false
    var aktiv: Bool { verbindung != nil }
    private var sperrText: String { "\(ziel.label) ist gesperrt oder zeigt eine Sicherheitsabfrage. Bitte am Gerät selbst entsperren oder bestätigen." }

    init(_ z: Fernziel) {
        flaeche = FernFlaeche(leiste)
        super.init(z, groesse: NSSize(width: 1280, height: 800))
        contentView = flaeche
        acceptsMouseMovedEvents = true
        flaeche.senden = { [weak self] j, verwerfbar in self?.verbindung?.senden(j, verwerfbar: verwerfbar) }
        flaeche.einfuegen = { [weak self] in self?.zwischenablageTippen() }
        leiste.label = z.label
        leiste.einfuegen = { [weak self] in self?.zwischenablageTippen() }
        leiste.entf = { [weak self] in self?.verbindung?.senden(["t": "taste", "k": "entf", "m": ["ctrl", "alt"]]) }
        leiste.vollbildUmschalten = { [weak self] in self?.toggleFullScreen(nil) }
        leiste.schliessen = { [weak self] in self?.close() }
        initialFirstResponder = flaeche
    }

    override func gezeigt() {
        makeFirstResponder(flaeche)
        if verbindung == nil { verbinden() }
    }

    override func geschlossen() {
        nummer += 1
        verbindung?.stopp()
        verbindung = nil
    }

    private func verbinden() {
        nummer += 1
        let nr = nummer
        bildDa = false
        gesperrt = false
        flaeche.neuVerbinden = nil
        flaeche.zeige("Verbinde mit \(ziel.dativ) …")
        let anzeige = flaeche.anzeige.sampleBufferRenderer
        anzeige.flush(removingDisplayedImage: true, completionHandler: nil)
        // Verbindung und Dekoder kennen sich gegenseitig nur über diese Kiste; benutzt wird sie allein vom Lesefaden.
        final class Kiste: @unchecked Sendable { weak var v: FernVerbindung?; var dekoder: FernDekoder?; var groesse = (0, 0); var bildDa = false; var gesperrt = false }
        let k = Kiste()
        let v = FernVerbindung(ziel, token: Fernwartung.token()) { [weak self] e in
            func oben(_ f: @escaping @MainActor (FernFenster) -> Void) {
                DispatchQueue.main.async { MainActor.assumeIsolated { if let self, self.nummer == nr { f(self) } } }
            }
            switch e {
            case .bild(let d):
                guard k.dekoder?.bild(d) == true, !k.bildDa, !k.gesperrt else { return }
                k.bildDa = true
                oben { $0.bildDa = true; $0.flaeche.zeige(nil) }
            case .info(let w, let h, let ok):
                // Das nächste Bild blendet den Hinweis wieder aus.
                if !ok { k.bildDa = false }
                if w > 0, h > 0, w <= 8192, h <= 8192, k.dekoder == nil || k.groesse != (w, h) {
                    k.groesse = (w, h)
                    k.dekoder = FernDekoder(anzeige, schluesselbildHolen: { k.v?.senden(["t": "schluesselbild"]) }) { grund in
                        log("fernwartung", "Dekoder aufgegeben", wo: "Fernwartung", ergebnis: grund)
                        oben { $0.flaeche.zeige("Das Bild lässt sich nicht dekodieren (\(grund)). Fenster schließen und neu öffnen.") }
                    }
                }
                oben { f in
                    if w > 0, h > 0 { f.flaeche.bildGroesse = CGSize(width: w, height: h) }
                    if !ok, !f.gesperrt { f.bildDa = false; f.flaeche.zeige("\(f.ziel.label): Bildschirm aus oder nicht aufnehmbar – wird geweckt …") }
                }
            case .gesperrt(let g):
                // Gesperrt kommt kein Bild mehr, das letzte bliebe wie ein Hänger stehen; das erste neue blendet den Hinweis aus.
                k.gesperrt = g
                if g { k.bildDa = false }
                oben { f in
                    f.gesperrt = g
                    f.title = "Fernwartung – \(f.ziel.label)" + (g ? " (gesperrt)" : "")
                    if g { f.bildDa = false; f.flaeche.zeige(f.sperrText) }
                }
            case .meldung(let t): oben { $0.melde(t) }
            case .verbunden: oben { log("fernwartung", "Fernwartung zu \($0.ziel.label) verbunden", wo: "Fernwartung") }
            case .ende(let grund, let vonDort, let verbunden, let angemeldet): oben { $0.beendet(grund, vonDort, verbunden, angemeldet) }
            }
        }
        k.v = v
        verbindung = v
        v.start()
        SprachSchleife.liveStatusSchreiben()
    }

    private func beendet(_ grund: String, _ vonDort: Bool, _ verbunden: Bool, _ angemeldet: Bool) {
        // Kein Fehlereintrag: Das Fenster zeigt den Grund schon, eine zusätzliche Fehlermitteilung störte nur.
        log("fernwartung", "Fernwartung zu \(ziel.label) beendet", wo: "Fernwartung", ergebnis: grund)
        verbindung = nil
        SprachSchleife.liveStatusSchreiben()
        bildDa = false
        flaeche.zeige((!verbunden ? "\(ziel.label) ist nicht erreichbar (Tunnel, Rechner aus oder Fernsteuerungsdienst aus)."
            : vonDort && !angemeldet ? "\(ziel.label) hat die Anmeldung abgelehnt oder die Verbindung sofort beendet (Zugang in SK/Jarvis/fernsteuerung-token.txt prüfen)."
            : vonDort ? "\(ziel.label) hat die Verbindung beendet."
            : "Verbindung zu \(ziel.dativ) unterbrochen: \(grund)") + "\nEin Klick verbindet neu.")
        flaeche.neuVerbinden = { [weak self] in
            if self?.verbindung == nil { self?.verbinden() }
        }
    }

    /// Kurze Meldung über dem Bild; verschwindet nach 4 s, aber nur, wenn inzwischen nichts anderes (etwa ein Verbindungsfehler) dort steht.
    private func melde(_ t: String) {
        flaeche.zeige(t)
        Task {
            try? await Task.sleep(for: .seconds(4))
            if verbindung != nil, flaeche.hinweis == t, bildDa || gesperrt { flaeche.zeige(gesperrt ? sperrText : nil) }
        }
    }

    /// Höchstens so viele Zeichen auf einmal: Größere Texte sprengen den Rahmen der Dienste oder tippen minutenlang.
    private static let maxEinfuegen = 10_000

    private func zwischenablageTippen() {
        guard let v = verbindung, let roh = NSPasteboard.general.string(forType: .string), !roh.isEmpty else { return }
        let t = roh.replacingOccurrences(of: "\r\n", with: "\n")
        guard t.count <= Self.maxEinfuegen else {
            melde("Die Zwischenablage ist zu lang (\(t.count.formatted()) Zeichen, höchstens \(Self.maxEinfuegen.formatted())). Nichts eingetippt.")
            return
        }
        v.senden(["t": "text", "s": t])
    }

    // MARK: Fenster

    /// Verliert das Fenster mitten im Ziehen den Fokus, bliebe die Taste drüben sonst gedrückt.
    func windowDidResignKey(_ notification: Notification) { flaeche.tasteLoslassen() }
    func windowDidEnterFullScreen(_ notification: Notification) { leiste.vollbild = true; flaeche.leisteZeigen(false) }
    func windowDidExitFullScreen(_ notification: Notification) { leiste.vollbild = false; flaeche.leisteZeigen(true) }
}

@MainActor @Observable final class FernLeisteStand {
    var label = ""
    var vollbild = false
    @ObservationIgnored var einfuegen: () -> Void = {}
    @ObservationIgnored var entf: () -> Void = {}
    @ObservationIgnored var vollbildUmschalten: () -> Void = {}
    @ObservationIgnored var schliessen: () -> Void = {}
}

/// Knöpfe über dem Live-Bild; wie in JarvisWindows in jedem Design dunkel, sie liegen auf einem fremden Bildschirm.
private struct FernLeiste: View {
    let stand: FernLeisteStand

    private func knopf(_ titel: String, _ hilfe: String = "", _ aktion: @escaping () -> Void) -> some View {
        Button(action: aktion) {
            Text(titel).font(.jarvis(12, .semibold)).foregroundStyle(.white).lineLimit(1)
                .padding(.horizontal, 10).padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 8).fill(Color.white.opacity(0.24)))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain).focusable(false).help(hilfe)
    }

    var body: some View {
        HStack(spacing: 8) {
            Text(stand.label).font(.jarvis(13, .semibold)).foregroundStyle(.white)
            knopf("Text einfügen", "Tippt den Text aus der Zwischenablage dieses Rechners drüben ein (auch ⇧⌘V)") { stand.einfuegen() }
            knopf("Strg+Alt+Entf") { stand.entf() }
            knopf(stand.vollbild ? "Vollbild beenden (⌃⌘F)" : "Vollbild (⌃⌘F)") { stand.vollbildUmschalten() }
            knopf("Schließen") { stand.schliessen() }
        }
        .fixedSize()
        .padding(.horizontal, 14).padding(.vertical, 5)
        .background(UnevenRoundedRectangle(bottomLeadingRadius: 12, bottomTrailingRadius: 12).fill(Color(white: 0.1).opacity(0.84)))
    }
}

/// Bildfläche mit Maus und Tastatur. ⌘ und ⌃ werden drüben zu Strg, ⌥ mit Sondertasten zu Alt; Zeichen (auch @ und Umlaute) gehen als Text.
@MainActor final class FernFlaeche: NSView, @preconcurrency NSTextInputClient {
    let anzeige = AVSampleBufferDisplayLayer()
    var senden: ([String: Any], Bool) -> Void = { _, _ in }
    var einfuegen: () -> Void = {}
    /// Gesetzt, solange die Verbindung weg ist: Der nächste Klick stellt sie wieder her, statt drüben zu klicken.
    var neuVerbinden: (() -> Void)?
    var bildGroesse = CGSize(width: 16, height: 9) { didSet { needsLayout = true } }
    private(set) var hinweis: String?

    private let status = NSTextField(wrappingLabelWithString: "")
    private let leiste: NSHostingView<FernLeiste>
    private let stand: FernLeisteStand
    private var gedrueckt = false
    private var letzterPunkt = (x: 0.5, y: 0.5)
    private var letzteBewegung: TimeInterval = 0
    private var rad = CGVector.zero
    private var radGeplant = false
    private var vorlaeufig = ""

    init(_ stand: FernLeisteStand) {
        self.stand = stand
        leiste = NSHostingView(rootView: FernLeiste(stand: stand))
        super.init(frame: NSRect(x: 0, y: 0, width: 1280, height: 800))
        wantsLayer = true
        layer?.backgroundColor = NSColor.black.cgColor
        anzeige.videoGravity = .resizeAspect
        layer?.addSublayer(anzeige)
        status.alignment = .center
        status.font = .systemFont(ofSize: 15, weight: .medium)
        status.textColor = .white
        status.isSelectable = false
        // Lesbar auch über einem hellen Bild.
        let schatten = NSShadow()
        schatten.shadowColor = .black
        schatten.shadowBlurRadius = 6
        status.shadow = schatten
        addSubview(status)
        addSubview(leiste)
    }

    required init?(coder: NSCoder) { fatalError("nur im Code") }

    // MARK: Aussehen

    func zeige(_ t: String?) {
        hinweis = t
        status.stringValue = t ?? ""
        status.isHidden = t == nil
        needsLayout = true
    }

    func leisteZeigen(_ an: Bool) {
        guard leiste.isHidden == an else { return }
        leiste.isHidden = !an
        needsLayout = true
    }

    /// Wo das Bild liegt (mittig, unverzerrt); darauf beziehen sich die Mauspunkte.
    private var bildFlaeche: CGRect { AVMakeRect(aspectRatio: bildGroesse, insideRect: bounds) }

    override func layout() {
        super.layout()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        anzeige.frame = bildFlaeche
        CATransaction.commit()
        let breite = min(bounds.width - 40, 720)
        let h = status.sizeThatFits(NSSize(width: breite, height: .greatestFiniteMagnitude)).height
        status.frame = NSRect(x: (bounds.width - breite) / 2, y: (bounds.height - h) / 2, width: breite, height: h)
        let l = leiste.fittingSize
        // Im Vollbild klappt macOS oben Menü- und Titelleiste auf; die eigene Leiste steht dann darunter.
        leiste.frame = NSRect(x: (bounds.width - l.width) / 2, y: bounds.height - l.height - (stand.vollbild ? 64 : 0), width: l.width, height: l.height)
    }

    override func hitTest(_ point: NSPoint) -> NSView? {
        let v = super.hitTest(point)
        return v === status ? self : v
    }

    // MARK: Maus

    override var acceptsFirstResponder: Bool { true }

    override func updateTrackingAreas() {
        super.updateTrackingAreas()
        trackingAreas.forEach(removeTrackingArea)
        addTrackingArea(NSTrackingArea(rect: .zero, options: [.mouseMoved, .activeInKeyWindow, .inVisibleRect], owner: self))
    }

    private func punkt(_ e: NSEvent) -> (x: Double, y: Double) {
        let p = convert(e.locationInWindow, from: nil), r = bildFlaeche
        func anteil(_ w: CGFloat) -> Double { (min(max(Double(w), 0), 0.9999) * 10_000).rounded(.down) / 10_000 }
        return (anteil((p.x - r.minX) / max(r.width, 1)), anteil((r.maxY - p.y) / max(r.height, 1)))
    }

    private func maus(_ t: String, _ p: (x: Double, y: Double), _ mehr: [String: Any] = [:], verwerfbar: Bool = false) {
        letzterPunkt = p
        senden(["t": t, "x": p.x, "y": p.y].merging(mehr) { _, neu in neu }, verwerfbar)
    }

    override func mouseDown(with e: NSEvent) {
        window?.makeFirstResponder(self)
        if let neuVerbinden { neuVerbinden(); return }
        // ⌃-Klick ist am Mac der Rechtsklick.
        if e.modifierFlags.contains(.control) { maus("rechtsklick", punkt(e)); return }
        // Der erste Klick eines Doppelklicks kam schon als runter und hoch.
        if e.clickCount == 2 { maus("klick", punkt(e), ["doppel": true]); return }
        gedrueckt = true
        maus("runter", punkt(e))
    }

    override func mouseUp(with e: NSEvent) {
        guard gedrueckt else { return }
        gedrueckt = false
        maus("hoch", punkt(e))
    }

    override func rightMouseDown(with e: NSEvent) {}
    override func rightMouseUp(with e: NSEvent) { maus("rechtsklick", punkt(e)) }
    override func mouseDragged(with e: NSEvent) { bewegt(e) }
    override func rightMouseDragged(with e: NSEvent) { bewegt(e) }

    override func mouseMoved(with e: NSEvent) {
        if stand.vollbild {
            // Die Leiste erscheint, wenn die Maus oben an den Rand fährt, und bleibt, solange sie dort ist.
            let abstand = bounds.height - convert(e.locationInWindow, from: nil).y
            leisteZeigen(abstand < 6 || (!leiste.isHidden && abstand < 120))
        }
        bewegt(e)
    }

    private func bewegt(_ e: NSEvent) {
        guard e.timestamp - letzteBewegung >= 0.025 else { return }
        letzteBewegung = e.timestamp
        maus(gedrueckt ? "ziehen" : "bewegen", punkt(e), verwerfbar: true)
    }

    func tasteLoslassen() {
        guard gedrueckt else { return }
        gedrueckt = false
        maus("hoch", letzterPunkt)
    }

    /// Positiv = Inhalt nach unten bzw. rechts, wie der Finger am Handy. Trackpads liefern viele kleine Schritte: gesammelt höchstens 40-mal je Sekunde.
    override func scrollWheel(with e: NSEvent) {
        let f: CGFloat = e.hasPreciseScrollingDeltas ? 1 : 50   // eine Rastung einer Maus = etwa 50 Bildpunkte
        func weg(_ d: CGFloat) -> CGFloat { e.hasPreciseScrollingDeltas ? d : min(max(d, -3), 3) * f }
        rad.dx += weg(e.scrollingDeltaX)
        rad.dy += weg(e.scrollingDeltaY)
        letzterPunkt = punkt(e)
        guard !radGeplant else { return }
        radGeplant = true
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.025) { [weak self] in
            MainActor.assumeIsolated {
                guard let self else { return }
                self.radGeplant = false
                let dx = self.rad.dx.rounded(.towardZero), dy = self.rad.dy.rounded(.towardZero)
                guard dx != 0 || dy != 0 else { return }
                self.rad.dx -= dx
                self.rad.dy -= dy
                self.maus("scrollen", self.letzterPunkt, ["dx": Int(dx), "dy": Int(dy)])
            }
        }
    }

    // MARK: Tastatur

    private static let sondertasten: [UInt16: String] = [
        36: "enter", 76: "enter", 48: "tab", 51: "zurueck", 53: "esc", 117: "entf", 123: "links", 124: "rechts", 126: "hoch", 125: "runter",
        115: "pos1", 119: "ende", 116: "bildhoch", 121: "bildrunter", 122: "f1", 120: "f2", 99: "f3", 118: "f4", 96: "f5", 97: "f6",
        98: "f7", 100: "f8", 101: "f9", 109: "f10", 103: "f11", 111: "f12",
    ]

    /// Diese Kürzel bleiben am Mac (App beenden, ausblenden, minimieren, Fenster wechseln).
    private static let lokal: Set<String> = ["q", "h", "m", "<", "`"]

    override func performKeyEquivalent(with e: NSEvent) -> Bool {
        guard window?.firstResponder === self, e.type == .keyDown else { return super.performKeyEquivalent(with: e) }
        let m = e.modifierFlags.intersection([.command, .control, .option, .shift])
        let z = (e.charactersIgnoringModifiers ?? "").lowercased()
        if m == [.command, .control], z == "f" { window?.toggleFullScreen(nil); return true }
        if m == [.command, .shift], z == "v" { einfuegen(); return true }
        guard m.contains(.command), !(m.isSubset(of: [.command, .option]) && Self.lokal.contains(z)) else { return super.performKeyEquivalent(with: e) }
        return taste(e, m)
    }

    override func keyDown(with e: NSEvent) {
        // Während ein Akzent wartet (´ und dann e), gehört jede Taste der Eingabemethode.
        if !hasMarkedText(), taste(e, e.modifierFlags.intersection([.command, .control, .option, .shift])) { return }
        // Gehaltene Buchstaben wiederholen sich drüben; über die Eingabemethode öffnete macOS stattdessen seine Akzentauswahl.
        if e.isARepeat, !hasMarkedText(), let z = e.characters, !z.isEmpty { insertText(z, replacementRange: NSRange(location: NSNotFound, length: 0)) } else { interpretKeyEvents([e]) }
    }

    /// Sondertasten und Kürzel als Taste senden; false = normales Zeichen, kommt als Text.
    private func taste(_ e: NSEvent, _ m: NSEvent.ModifierFlags) -> Bool {
        var mods: [String] = []
        if m.contains(.command) || m.contains(.control) { mods.append("ctrl") }
        if m.contains(.option) { mods.append("alt") }
        if m.contains(.shift) { mods.append("shift") }
        if let name = Self.sondertasten[e.keyCode] {
            senden(["t": "taste", "k": name, "m": mods], false)
            return true
        }
        guard m.contains(.command) || m.contains(.control) else { return false }
        // Das Zeichen ohne jede Zusatztaste: Strg+Umschalt+1 bleibt die 1, nicht das „!“.
        guard let z = e.characters(byApplyingModifiers: [])?.lowercased(), z.count == 1, let c = z.unicodeScalars.first, c.value >= 32, !(0xF700...0xF8FF).contains(c.value) else { return true }
        senden(["t": "taste", "k": z == " " ? "leer" : z == "," ? "komma" : z, "m": mods], false)
        return true
    }

    // MARK: NSTextInputClient (Akzente, Umlaute, Emoji-Auswahl, Diktat)

    private static func text(_ s: Any) -> String { (s as? NSAttributedString)?.string ?? s as? String ?? "" }

    func insertText(_ string: Any, replacementRange: NSRange) {
        vorlaeufig = ""
        let t = Self.text(string)
        if !t.isEmpty { senden(["t": "text", "s": t], false) }
    }

    func setMarkedText(_ string: Any, selectedRange: NSRange, replacementRange: NSRange) { vorlaeufig = Self.text(string) }
    func unmarkText() { vorlaeufig = "" }
    func hasMarkedText() -> Bool { !vorlaeufig.isEmpty }
    func markedRange() -> NSRange { vorlaeufig.isEmpty ? NSRange(location: NSNotFound, length: 0) : NSRange(location: 0, length: (vorlaeufig as NSString).length) }
    func selectedRange() -> NSRange { NSRange(location: 0, length: 0) }
    func validAttributesForMarkedText() -> [NSAttributedString.Key] { [] }
    func attributedSubstring(forProposedRange range: NSRange, actualRange: NSRangePointer?) -> NSAttributedString? { nil }
    func characterIndex(for point: NSPoint) -> Int { NSNotFound }
    func firstRect(forCharacterRange range: NSRange, actualRange: NSRangePointer?) -> NSRect { window?.convertToScreen(convert(bounds, to: nil)) ?? .zero }
    /// Sondertasten sind schon gesendet; ohne das hier piepste macOS.
    override func doCommand(by selector: Selector) {}
}

// MARK: - Server-Konsole

/// Die Server-Konsole (OpenLauncherServer/web) wie ServerKonsoleActivity.kt: Anmeldung per POST mit dem Fernsteuerungs-Zugang, danach gilt ein Cookie.
@MainActor final class ServerKonsoleFenster: FernwartungsFenster, WKNavigationDelegate, WKUIDelegate {
    private let web = WKWebView(frame: .zero, configuration: WKWebViewConfiguration())
    private var geladen = false

    init(_ z: Fernziel) {
        super.init(z, groesse: NSSize(width: 1200, height: 820))
        web.navigationDelegate = self
        web.uiDelegate = self
        contentView = web
    }

    override func gezeigt() {
        makeFirstResponder(web)
        guard !geladen else { return }
        geladen = true
        var a = URLRequest(url: URL(string: "http://\(ziel.adresse):\(ziel.port)/anmelden")!, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        a.httpMethod = "POST"
        a.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        a.httpBody = Data(("token=" + (Fernwartung.token().addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")).utf8)
        web.load(a)
        log("fernwartung", "Server-Konsole geöffnet", wo: "Fernwartung")
    }

    override func geschlossen() { web.stopLoading() }

    /// Nur die Konsole selbst bleibt hier; Anmeldeseiten der Anbieter öffnet der Browser.
    private func eigene(_ url: URL?) -> Bool { url?.host() == ziel.adresse && url?.port == Int(ziel.port) }

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction) async -> WKNavigationActionPolicy {
        guard let url = navigationAction.request.url, ["http", "https"].contains(url.scheme ?? ""), navigationAction.targetFrame?.isMainFrame != false, !eigene(url) else { return .allow }
        NSWorkspace.shared.open(url)
        return .cancel
    }

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = navigationAction.request.url { if eigene(url) { web.load(navigationAction.request) } else { NSWorkspace.shared.open(url) } }
        return nil
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        // Abgebrochen, weil der Browser die Adresse übernommen hat oder eine neue Seite lädt: kein Fehler.
        let e = error as NSError
        guard e.code != NSURLErrorCancelled, e.code != 102 else { return }
        geladen = false
        log("fernwartung", "Server-Konsole nicht erreichbar", wo: "Fernwartung", ergebnis: error.localizedDescription)
        web.loadHTMLString("<body style='background:#10131A;color:#fff;font:15px -apple-system;padding:40px'>Die Server-Konsole lässt sich nicht öffnen: "
            + error.localizedDescription.replacingOccurrences(of: "<", with: "&lt;") + "<br><br>Fenster schließen und neu öffnen.</body>", baseURL: nil)
    }

    // Ohne diese Antworten zeigte WebKit Rückfragen der Seite gar nicht und nähme überall „Abbrechen“ an.
    private func frage(_ text: String, abbrechen: Bool, feld: NSTextField? = nil) async -> Bool {
        let a = NSAlert()
        a.messageText = "Server-Konsole"
        a.informativeText = text
        a.addButton(withTitle: "OK")
        if abbrechen { a.addButton(withTitle: "Abbrechen") }
        a.accessoryView = feld
        return await a.beginSheetModal(for: self) == .alertFirstButtonReturn
    }

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo) async { _ = await frage(message, abbrechen: false) }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo) async -> Bool { await frage(message, abbrechen: true) }

    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?, initiatedByFrame frame: WKFrameInfo) async -> String? {
        let feld = NSTextField(string: defaultText ?? "")
        feld.frame = NSRect(x: 0, y: 0, width: 280, height: 24)
        return await frage(prompt, abbrechen: true, feld: feld) ? feld.stringValue : nil
    }

    func webView(_ webView: WKWebView, runOpenPanelWith parameters: WKOpenPanelParameters, initiatedByFrame frame: WKFrameInfo) async -> [URL]? {
        let p = NSOpenPanel()
        p.allowsMultipleSelection = parameters.allowsMultipleSelection
        p.canChooseDirectories = parameters.allowsDirectories
        return await p.beginSheetModal(for: self) == .OK ? p.urls : nil
    }
}

// MARK: - Knopf

/// Fernwartung über „Neue Session“: klappt links die Rechner auf; nicht erreichbare sind gedimmt.
struct FernwartungsKnopf: View {
    @State private var f = Fernwartung.shared
    @State private var fehler: String?

    private func zielKnopf(_ z: Fernziel) -> some View {
        let an = f.erreichbar[z.kennung]
        let dunkel = DesignStand.shared.dunkel
        return SchwebeKapsel(text: an == nil ? z.label + " …" : z.label, weiss: an == true || dunkel) { fehler = f.oeffnen(z) }
            .opacity(an == false ? 0.45 : an == nil && dunkel ? 0.7 : 1)
            .help(an == true ? "Fernwartung zu \(z.dativ) öffnen" : an == false ? "\(z.label) ist gerade nicht erreichbar" : "Wird geprüft …")
    }

    var body: some View {
        SchwebeKnopf(symbol: "macbook", hilfe: "Fernwartung: einen anderen Rechner bedienen", leuchtet: f.offen) { f.umschalten() }
            .overlay(alignment: .trailing) {
                if f.offen {
                    HStack(spacing: 8) { ForEach(Fernziel.alle) { zielKnopf($0) } }
                        .fixedSize()
                        .offset(x: -46)
                }
            }
            .alert("Fernwartung", isPresented: Binding(get: { fehler != nil }, set: { if !$0 { fehler = nil } })) {
                Button("OK", role: .cancel) {}
            } message: { Text(fehler ?? "") }
    }
}
