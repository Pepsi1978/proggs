import AppKit
import SwiftUI

// MARK: - Einstieg aus der Ablage

/// CAD-Entwürfe aus der abgeglichenen Ablage: Android legt beim Exportieren einen Eintrag „CAD: <Name> V<n> (…)“ an,
/// darin die Quell-JSON `<Name>_V<n>_Quelle.json` (`format: jarvis-cad-skill/1`). Gelesen wird nur sie; die Ablage bleibt unverändert.
@MainActor enum CadAblage {
    static func istCadEintrag(_ e: AblageEintrag) -> Bool { e.titel.hasPrefix("CAD: ") }

    static func istJson(_ d: AblageDatei) -> Bool { d.endung.lowercased() == "json" || d.name.lowercased().hasSuffix(".json") }

    /// Die vermutliche Quelldatei eines CAD-Eintrags (für die Liste im Bereich „CAD“), ohne etwas zu laden.
    static func quellDatei(_ e: AblageEintrag) -> AblageDatei? {
        let json = e.dateien.filter(istJson)
        return json.first { $0.name.hasSuffix("_Quelle.json") } ?? json.first
    }

    /// Billige Vorauswahl: die geöffnete JSON-Datei selbst, bei „CAD: “-Einträgen alle JSON-Dateien des Eintrags (Quelle zuerst).
    static func kandidaten(_ el: AblageElement) -> [AblageDatei] {
        var l: [AblageDatei] = []
        if let d = el.datei, istJson(d) { l.append(d) }
        if istCadEintrag(el.eintrag) {
            let rest = el.eintrag.dateien.filter { istJson($0) && !l.contains($0) }
            l += rest.filter { $0.name.hasSuffix("_Quelle.json") } + rest.filter { !$0.name.hasSuffix("_Quelle.json") }
        }
        return l.filter { $0.groesse <= 2_000_000 }
    }

    /// Lädt die Kandidaten und gibt den ersten Entwurf mit passendem Format zurück; das Format wird erst nach dem Laden geprüft.
    static func entwurf(_ el: AblageElement) async throws -> Cad.Entwurf? {
        var letzterFehler: Error?
        for d in kandidaten(el) {
            do {
                let u = try await AblageAbgleich.shared.inhalt(d.sha)
                let daten = await Task.detached(priority: .userInitiated) { try? Data(contentsOf: u) }.value
                if let daten, let e = Cad.Entwurf.ausQuelle(daten, id: el.eintrag.id) { return e }
            } catch { letzterFehler = error }
        }
        if let letzterFehler { throw letzterFehler }
        return nil
    }

    /// Öffnet die 3D-Ansicht; liefert einen ehrlichen Grund, wenn das nicht geht.
    static func oeffnen(_ el: AblageElement) async -> String? {
        do {
            guard let e = try await entwurf(el) else { return "„\(el.eintrag.titel)“ enthält keine CAD-Quelle (jarvis-cad-skill/1)." }
            CadFenster.oeffnen(e)
            return nil
        } catch {
            return "Die CAD-Quelle ließ sich nicht vom Server holen: \(error.localizedDescription)"
        }
    }
}

// MARK: - Fenster

/// Jede CAD-Ansicht ist ein eigenes Fenster „CAD-Ansicht: <Name> V<n>“.
@MainActor enum CadFenster {
    /// Offene Fenster je Kennung (Ablage-Eintrag und Version): Zwei Teile gleichen Namens und gleicher Version bleiben getrennt.
    private static var offen: [String: NSWindow] = [:]
    private static var beobachter: [ObjectIdentifier: NSObjectProtocol] = [:]

    static func oeffnen(_ e: Cad.Entwurf) {
        let titel = "CAD-Ansicht: \(e.titel)"
        let kennung = "\(e.id)#\(e.version.map(String.init) ?? "-")"
        if let w = offen[kennung] { w.makeKeyAndOrderFront(nil); return }
        // Nie größer als der sichtbare Bildschirm (ohne Menüleiste und Dock) und dort mittig hinein.
        let sicht = (NSApp.keyWindow?.screen ?? NSScreen.main)?.visibleFrame.insetBy(dx: 16, dy: 16) ?? NSRect(x: 0, y: 0, width: 1040, height: 780)
        let rahmen = NSRect(x: 0, y: 0, width: min(1040, sicht.width), height: min(780, sicht.height))
        let w = NSWindow(contentRect: rahmen, styleMask: [.titled, .closable, .miniaturizable, .resizable], backing: .buffered, defer: false)
        w.title = titel
        w.isReleasedWhenClosed = false
        // Die Fenstergröße bestimmt das Fenster, nicht der Inhalt: sonst wüchse es mit langen Hinweisen über den Bildschirm hinaus.
        let inhalt = NSHostingController(rootView: CadFensterAnsicht(entwurf: e))
        inhalt.sizingOptions = []
        w.contentViewController = inhalt
        w.contentMinSize = NSSize(width: min(640, sicht.width), height: min(520, sicht.height))
        let fenster = w.frameRect(forContentRect: rahmen)
        let breite = min(fenster.width, sicht.width), hoehe = min(fenster.height, sicht.height)
        w.setFrame(NSRect(x: sicht.midX - breite / 2, y: sicht.midY - hoehe / 2, width: breite, height: hoehe), display: false)
        offen[kennung] = w
        beobachter[ObjectIdentifier(w)] = NotificationCenter.default.addObserver(forName: NSWindow.willCloseNotification, object: w, queue: .main) { _ in
            MainActor.assumeIsolated {
                if offen[kennung] === w { offen[kennung] = nil }
                if let b = beobachter.removeValue(forKey: ObjectIdentifier(w)) { NotificationCenter.default.removeObserver(b) }
            }
        }
        w.makeKeyAndOrderFront(nil)
        NSApp.activate()
        log("cad", "3D-Ansicht geöffnet: \(e.titel)", wo: "CAD-Ansicht")
    }
}

/// Vollbild: ein zweites Fenster im macOS-Vollbild mit demselben Blick. Esc oder das Symbol schließt es; inline steht solange ein Platzhalter.
@MainActor final class CadVollbild: NSObject, NSWindowDelegate {
    private var fenster: NSWindow?
    private var tasten: Any?
    private weak var blick: Cad.Blick?

    func oeffnen(_ inhalt: some View, blick: Cad.Blick, titel: String) {
        guard fenster == nil else { return }
        self.blick = blick
        let rahmen = NSScreen.main?.frame ?? NSRect(x: 0, y: 0, width: 1440, height: 900)
        let w = NSWindow(contentRect: rahmen, styleMask: [.titled, .closable, .resizable, .fullSizeContentView], backing: .buffered, defer: false)
        w.title = titel
        w.isReleasedWhenClosed = false
        w.collectionBehavior = [.fullScreenPrimary]
        let hosting = NSHostingController(rootView: inhalt)
        // Größe bestimmt das Fenster (Bildschirm), nie der Inhalt.
        hosting.sizingOptions = []
        w.contentViewController = hosting
        w.setFrame(rahmen, display: false)
        w.delegate = self
        fenster = w
        w.makeKeyAndOrderFront(nil)
        w.toggleFullScreen(nil)
        // Esc schließt, auch wenn gerade ein Knopf und nicht die 3D-Fläche den Fokus hat.
        tasten = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { [weak self] e in
            guard let self, e.keyCode == 53, e.window === self.fenster, self.fenster?.attachedSheet == nil else { return e }
            self.blick?.vollbild = false
            return nil
        }
    }

    func schliessen() {
        guard let w = fenster else { return }
        fenster = nil
        if let tasten { NSEvent.removeMonitor(tasten) }
        tasten = nil
        w.delegate = nil
        w.close()
    }

    /// Über den grünen Knopf oder das Menü verlassen: dann auch das Vollbild-Fenster schließen, sonst bliebe ein Doppel.
    func windowDidExitFullScreen(_ notification: Notification) { blick?.vollbild = false }

    func windowWillClose(_ notification: Notification) {
        if let tasten { NSEvent.removeMonitor(tasten) }
        tasten = nil
        fenster = nil
        blick?.vollbild = false
    }
}

// MARK: - Inhalt des CAD-Fensters

struct CadFensterAnsicht: View {
    let entwurf: Cad.Entwurf
    private let geo: Cad.Geometrie?
    private let pruefung: Cad.Pruefung
    @StateObject private var blick = Cad.Blick()
    @State private var daten: CadDaten?
    @State private var vollbild = CadVollbild()
    @State private var hinweisOffen = false
    /// Sichtbarer Grund, wenn der Aufbau nichts Zeigbares ergibt oder ungewöhnlich lange dauert: nie stilles leeres Raster.
    @State private var aufbauMeldung: String?

    init(entwurf: Cad.Entwurf) {
        self.entwurf = entwurf
        geo = Cad.geometrie(entwurf)
        pruefung = Cad.pruefen(entwurf)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            // Kopf und Status kompakt; die 3D-Fläche nimmt die restliche Höhe.
            VStack(alignment: .leading, spacing: 8) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(entwurf.titel).font(.jarvis(18, .bold)).lineLimit(1)
                    Text("Maße in mm · aus der Ablage, nur Ansicht: der Entwurf bleibt unverändert").font(.jarvis(11)).foregroundStyle(Farbe.text3).lineLimit(1)
                }
                statuszeile
            }
            .fixedSize(horizontal: false, vertical: true)
            if let geo {
                if blick.vollbild {
                    VStack(spacing: 10) {
                        Image(systemName: "arrow.up.left.and.arrow.down.right").font(.system(size: 26)).foregroundStyle(Farbe.text3)
                        Text("Die 3D-Ansicht ist im Vollbild geöffnet.").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                        KapselKnopf(symbol: "arrow.down.right.and.arrow.up.left", titel: "Vollbild verlassen") { blick.vollbild = false }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Farbe.glas(0.04)))
                } else {
                    CadModell3D(entwurf: entwurf, geo: geo, daten: daten, blick: blick, meldung: aufbauMeldung)
                        .frame(minHeight: 320, maxHeight: .infinity)
                        .layoutPriority(1)
                }
            } else {
                Text("Das Modell lässt sich nicht bauen" + (pruefung.widersprueche.isEmpty ? "." : ": " + pruefung.widersprueche.map(\.text).joined(separator: " ")))
                    .font(.jarvis(14)).foregroundStyle(Farbe.warnung)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .padding(18)
        .background(Farbe.grund2)
        .task {
            guard let geo else { return }
            // Einmal abseits des Hauptfadens: Netz, Drahtlinien, Merkmale, Maßlinien. Beim Drehen wird nichts davon neu gebaut.
            let wache = Task { @MainActor in
                try? await Task.sleep(for: .seconds(15))
                if !Task.isCancelled && daten == nil { aufbauMeldung = "Der Aufbau des Modells dauert ungewöhnlich lange." }
            }
            let beginn = Date()
            let d = await Task.detached(priority: .userInitiated) { CadDaten(geo) }.value
            wache.cancel()
            if d.netz.dreiecke == 0 {
                aufbauMeldung = "Das Modell ergab keine Flächen; aus diesem Bauplan lässt sich hier nichts anzeigen."
                log("cad", "3D-Aufbau ohne Flächen: \(entwurf.titel)", wo: "CAD-Ansicht", fehler: "0 Dreiecke")
            } else {
                aufbauMeldung = nil
                log("cad", "3D-Aufbau: \(entwurf.titel), \(d.netz.dreiecke) Dreiecke", wo: "CAD-Ansicht", dauerMs: Int(Date().timeIntervalSince(beginn) * 1000))
            }
            daten = d
        }
        .onChange(of: blick.vollbild) { _, an in
            if an && daten == nil { blick.vollbild = false; return }
            if an, let geo {
                vollbild.oeffnen(CadModell3D(entwurf: entwurf, geo: geo, daten: daten, blick: blick, imVollbild: true).padding(10).background(Farbe.grund2),
                                 blick: blick, titel: "CAD-Ansicht: \(entwurf.titel)")
            } else { vollbild.schliessen() }
        }
        .onDisappear { vollbild.schliessen() }
    }

    /// Aus pruefen(): Widersprüche, offene und ungemessene Maße (dann ist die Passprobe gesperrt), sonst alles gut.
    @ViewBuilder private var statuszeile: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(Array(pruefung.widersprueche.prefix(2).enumerated()), id: \.offset) { _, b in
                zeile("exclamationmark.triangle.fill", "Widerspruch: \(b.text)", Farbe.rot)
            }
            if pruefung.widersprueche.count > 2 {
                Text("… und \(pruefung.widersprueche.count - 2) weitere Widersprüche").font(.jarvis(12)).foregroundStyle(Farbe.text2)
                    .help(pruefung.widersprueche.dropFirst(2).map(\.text).joined(separator: "\n"))
            }
            if !pruefung.fehlend.isEmpty {
                zeile("questionmark.circle.fill", "Ohne Wert: \(pruefung.fehlend.joined(separator: ", ")) – die Ansicht zeigt dort nur einen Platzhalter.", Farbe.rot)
            }
            if !pruefung.ungemessen.isEmpty {
                zeile("ruler", "Noch nicht gemessen: \(pruefung.ungemessen.joined(separator: ", ")). Die Passprobe ist gesperrt, bis alle Maße gemessen sind.", Farbe.warnung)
            }
            if pruefung.widersprueche.isEmpty && pruefung.fehlend.isEmpty && pruefung.ungemessen.isEmpty && entwurf.bauplan != nil {
                zeile("checkmark.seal.fill", "Alle Maße gemessen und widerspruchsfrei.", Farbe.gruen)
            }
            if entwurf.bauplan == nil { zeile("exclamationmark.triangle.fill", "Der Entwurf hat noch keinen Bauplan.", Farbe.warnung) }
            if case .freiform = entwurf.bauplan {
                // Höchstens drei Zeilen, ganz per „mehr“ oder als Tooltip.
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Image(systemName: "info.circle.fill").foregroundStyle(Farbe.haupt)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(Cad.FREIFORM_HINWEIS).font(.jarvis(12)).foregroundStyle(Farbe.haupt)
                            .lineLimit(hinweisOffen ? nil : 3).fixedSize(horizontal: false, vertical: true)
                        Button(hinweisOffen ? "weniger" : "mehr") { hinweisOffen.toggle() }
                            .buttonStyle(.plain).font(.jarvis(11, .semibold)).foregroundStyle(Farbe.blau)
                    }
                }
                .help(Cad.FREIFORM_HINWEIS)
            }
        }
    }

    private func zeile(_ symbol: String, _ text: String, _ farbe: Color) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Image(systemName: symbol).foregroundStyle(farbe)
            Text(text).font(.jarvis(12)).foregroundStyle(Farbe.text).lineLimit(3).fixedSize(horizontal: false, vertical: true)
        }
        .help(text)
    }
}

// MARK: - Die 3D-Ansicht mit Schaltern, Steuerkreuz und Auswahl

/// Was aus der Geometrie einmal abgeleitet wird (abseits des Hauptfadens).
final class CadDaten: @unchecked Sendable {
    let netz: Cad.Netz
    let draht: [Float]
    let merkmale: [Cad.Merkmal]
    let linien: [Cad.Masslinie3D]
    init(_ geo: Cad.Geometrie) {
        netz = Cad.netz(geo)
        draht = Cad.drahtlinien(geo, netz)
        merkmale = Cad.merkmale(geo)
        linien = Cad.masslinien3D(geo)
    }
}

/// Wie CadModell3D am Handy: inline und im Vollbild zeigt sie denselben Blick, dieselben Maße, Schalter und dieselbe Auswahl.
struct CadModell3D: View {
    let entwurf: Cad.Entwurf
    let geo: Cad.Geometrie
    let daten: CadDaten?
    @ObservedObject var blick: Cad.Blick
    var imVollbild = false
    /// Aufbaufehler oder -hinweis, mittig über der Fläche.
    var meldung: String? = nil
    @ObservedObject private var kalibrierung = CadKalibrierung.shared
    @State private var probe: CadProbeAnzeige?
    @State private var kalibrieren = false

    var body: some View {
        let px = kalibrierung.pxProMm(blick)
        GeometryReader { geo3 in
            ZStack {
                CadZeichenbrett()
                CadModellFlaeche(netz: daten?.netz, blick: blick, tippen: { x, y, groesse in
                    guard let d = daten else { return }
                    let id = Cad.treffer(d.netz, d.merkmale, blick.abbildung(d.netz, groesse, px), x, y, 28)
                    if id >= 0 { blick.umschalten(id) }
                }, esc: imVollbild ? { blick.vollbild = false } : nil, pxProMm: px)
                if let d = daten, blick.masseAn || blick.draht {
                    CadUeberlagerung(entwurf: entwurf, daten: d, blick: blick, pxProMm: px).allowsHitTesting(false)
                }
                if daten == nil || meldung != nil {
                    VStack(spacing: 8) {
                        if daten == nil { ProgressView().controlSize(.small) }
                        if daten == nil { Text("Modell wird aufgebaut …").font(.jarvis(13)).foregroundStyle(Farbe.text2) }
                        if let meldung { Text(meldung).font(.jarvis(13)).foregroundStyle(Farbe.warnung).multilineTextAlignment(.center).frame(maxWidth: 360) }
                    }
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 12).fill(.regularMaterial))
                }
                // Schalter oben links (je einzeln an/aus), Vollbild oben rechts, Steuerkreuz unten rechts, Auswahl unten links.
                VStack {
                    HStack(alignment: .top) {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack(spacing: 8) {
                                CadSchalter(titel: "Maße", symbol: "ruler", an: blick.masseAn) { blick.masseAn.toggle() }
                                CadSchalter(titel: "1:1", symbol: "aspectratio", an: blick.einsZuEins) { blick.einsZuEins.toggle() }
                                CadSchalter(titel: "Draht", symbol: "cube.transparent", an: blick.draht) { blick.draht.toggle() }
                            }
                            if blick.einsZuEins { massstabZeile(px, geo3.size) }
                        }
                        Spacer()
                        RundKnopf(symbol: imVollbild ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right",
                                  hilfe: imVollbild ? "Vollbild verlassen (Esc)" : "Vollbild", groesse: 36) { blick.vollbild.toggle() }
                    }
                    Spacer()
                    HStack(alignment: .bottom) {
                        if !blick.auswahl.isEmpty { auswahlLeiste }
                        Spacer()
                        CadSteuerkreuz(blick: blick)
                    }
                }
                .padding(10)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .sheet(item: $probe) { p in CadPassprobeDialog(ergebnis: p.ergebnis, original: daten?.netz) { probe = nil } }
        .sheet(isPresented: $kalibrieren) { CadKalibrierDialog(blick: blick) { kalibrieren = false } }
    }

    /// „≈ 1:1, ungefähr (nicht kalibriert)“ bzw. „Maßstab 1:1 (kalibriert)“, „ · Ausschnitt“, wenn das Teil nicht ganz ins Bild passt.
    private func massstabZeile(_ px: Double, _ groesse: CGSize) -> some View {
        let kalibriert = kalibrierung.kalibriert(blick.bildschirm)
        let ausschnitt = daten.map { !Cad.Raum3D.passtGanz(blick.abbildung($0.netz, groesse, px), $0.netz.grenzen()) } ?? false
        return HStack(spacing: 8) {
            Text((kalibriert ? "Maßstab 1:1 (kalibriert)" : "≈ 1:1, ungefähr (nicht kalibriert)") + (ausschnitt ? " · Ausschnitt" : ""))
                .font(.jarvis(12)).foregroundStyle(Farbe.text)
            Button("Kalibrieren") { kalibrieren = true }
                .buttonStyle(.plain).font(.jarvis(12, .semibold)).foregroundStyle(Farbe.blau)
        }
        .padding(.horizontal, 10).padding(.vertical, 5)
        .background(RoundedRectangle(cornerRadius: 10).fill(.regularMaterial))
    }

    private var auswahlLeiste: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text((daten?.merkmale ?? []).filter { blick.auswahl.contains($0.id) }.map(\.titel).joined(separator: ", "))
                .font(.jarvis(13, .medium)).foregroundStyle(Farbe.text).lineLimit(2)
            HStack(spacing: 8) {
                KapselKnopf(symbol: "scissors", titel: "Passprobe …", hervorgehoben: true) {
                    probe = CadProbeAnzeige(ergebnis: Cad.passprobe(entwurf, blick.auswahl))
                }
                KapselKnopf(symbol: "xmark", titel: "Auswahl aufheben") { blick.auswahl = [] }
            }
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14).fill(.regularMaterial))
        .frame(maxWidth: 460, alignment: .leading)
    }
}

/// Kalibrierung des Bildschirmmaßes: Eine Bankkarte (85,6 mm) oder ein Lineal anlegen und die Linie gleich lang stellen.
struct CadKalibrierDialog: View {
    @ObservedObject var blick: Cad.Blick
    let schliessen: () -> Void
    @State private var faktor: Double

    init(blick: Cad.Blick, schliessen: @escaping () -> Void) {
        self.blick = blick
        self.schliessen = schliessen
        _faktor = State(initialValue: CadKalibrierung.shared.faktor(blick.bildschirm))
    }

    /// Größte Breite des Blatts: die Breite des Bildschirms, auf dem das Fenster liegt (abzüglich Rand).
    private var platz: Double { Double(NSApp.keyWindow?.screen?.visibleFrame.width ?? NSScreen.main?.visibleFrame.width ?? 1200) * 0.9 - 40 }

    var body: some View {
        // Passt die Kartenbreite nicht (auch bei Faktor 1,25), dient die Kartenhöhe als Referenz.
        let bezug = 85.6 * blick.ptProMmRoh * 1.25 <= platz * 0.95 ? 85.6 : 53.98
        let laenge = bezug * blick.ptProMmRoh * faktor
        let farbe = CadFarben.geschaetzt
        VStack(alignment: .leading, spacing: 12) {
            Text("Bildschirmmaß kalibrieren").font(.jarvis(18, .semibold))
            Text(bezug > 60 ? "Lege eine Bankkarte (85,6 mm breit) oder ein Lineal an die Linie und ziehe den Regler, bis die Linie genau 85,6 mm lang ist."
                 : "Lege eine Bankkarte hochkant (53,98 mm hoch) oder ein Lineal an die Linie und ziehe den Regler, bis die Linie genau 53,98 mm lang ist.")
                .font(.jarvis(13)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true)
            Text("Bildschirm: \(blick.bildschirm)").font(.jarvis(11)).foregroundStyle(Farbe.text3)
            Canvas { c, groesse in
                let y = groesse.height / 2
                var p = Path()
                p.move(to: CGPoint(x: 1, y: y)); p.addLine(to: CGPoint(x: 1 + laenge, y: y))
                c.stroke(p, with: .color(farbe), lineWidth: 3)
                var e = Path()
                e.move(to: CGPoint(x: 1, y: y - 14)); e.addLine(to: CGPoint(x: 1, y: y + 14))
                e.move(to: CGPoint(x: 1 + laenge, y: y - 14)); e.addLine(to: CGPoint(x: 1 + laenge, y: y + 14))
                c.stroke(e, with: .color(farbe), lineWidth: 2)
            }
            .frame(height: 56)
            Slider(value: $faktor, in: 0.8...1.25)
            Text("Korrektur: \(Cad.mm((faktor - 1) * 100)) %").font(.jarvis(12)).foregroundStyle(Farbe.text3)
            HStack(spacing: 8) {
                Spacer()
                KapselKnopf(symbol: "arrow.counterclockwise", titel: "Zurücksetzen") { CadKalibrierung.shared.zuruecksetzen(blick.bildschirm); schliessen() }
                KapselKnopf(symbol: "xmark", titel: "Abbrechen") { schliessen() }
                KapselKnopf(symbol: "checkmark", titel: "Übernehmen", hervorgehoben: true) { CadKalibrierung.shared.speichern(blick.bildschirm, faktor); schliessen() }
            }
        }
        .padding(20)
        .frame(width: min(max(560, 85.6 * blick.ptProMmRoh * 1.25 + 60), max(560, platz)))
        .background(Farbe.grund2)
    }
}

struct CadProbeAnzeige: Identifiable {
    let id = UUID()
    let ergebnis: Cad.PassprobeErgebnis
}

/// Kleiner Ein/Aus-Schalter über der 3D-Fläche.
struct CadSchalter: View {
    let titel: String
    let symbol: String
    let an: Bool
    let aktion: () -> Void
    var body: some View {
        Button(action: aktion) {
            HStack(spacing: 6) {
                Image(systemName: symbol).font(.system(size: 12, weight: .semibold))
                Text(titel).font(.jarvis(12, .semibold))
            }
            .foregroundStyle(an ? Color.black : Farbe.text)
            .padding(.horizontal, 12).padding(.vertical, 7)
            .background(Capsule().fill(an ? AnyShapeStyle(Farbe.akzent) : AnyShapeStyle(.regularMaterial)))
            .overlay(Capsule().strokeBorder(Farbe.glas(0.12)))
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityValue(an ? "an" : "aus")
    }
}

/// Steuerkreuz in +-Anordnung (je 15°, Dauerdruck wiederholt), darunter Zoom und „Ansicht zurücksetzen“.
struct CadSteuerkreuz: View {
    @ObservedObject var blick: Cad.Blick
    var body: some View {
        VStack(spacing: 4) {
            CadWiederholKnopf(symbol: "chevron.up", hilfe: "Nach oben kippen (15°)") { blick.hoch() }
            HStack(spacing: 4) {
                CadWiederholKnopf(symbol: "chevron.left", hilfe: "Nach links drehen (15°)") { blick.links() }
                Color.clear.frame(width: 32, height: 32)
                CadWiederholKnopf(symbol: "chevron.right", hilfe: "Nach rechts drehen (15°)") { blick.rechts() }
            }
            CadWiederholKnopf(symbol: "chevron.down", hilfe: "Nach unten kippen (15°)") { blick.runter() }
            // Darunter Zoom und Zurücksetzen in einer Zeile: bleibt auch bei kleiner 3D-Fläche ganz sichtbar.
            HStack(spacing: 6) {
                CadWiederholKnopf(symbol: "minus", hilfe: "Verkleinern") { blick.weiter() }
                CadWiederholKnopf(symbol: "plus", hilfe: "Vergrößern") { blick.naeher() }
                Button { blick.zuruecksetzen() } label: {
                    Label("Ansicht zurücksetzen", systemImage: "scope").font(.jarvis(11, .semibold)).foregroundStyle(Farbe.text)
                        .padding(.horizontal, 10).padding(.vertical, 7)
                        .background(Capsule().fill(.regularMaterial))
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .fixedSize()
            }
            .padding(.top, 6)
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: 16).fill(.ultraThinMaterial))
    }
}

/// Knopf, der bei gedrückter Maustaste nach kurzer Pause wiederholt.
struct CadWiederholKnopf: View {
    let symbol: String
    let hilfe: String
    let aktion: () -> Void
    @State private var lauf: Task<Void, Never>?
    @State private var schwebt = false

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 13, weight: .bold))
            .foregroundStyle(Farbe.text)
            .frame(width: 32, height: 32)
            .background(Circle().fill(lauf != nil ? Farbe.haupt.opacity(0.5) : Farbe.glas(schwebt ? 0.22 : 0.12)))
            .overlay(Circle().strokeBorder(Farbe.glas(0.14)))
            .contentShape(Circle())
            .onHover { schwebt = $0 }
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    guard lauf == nil else { return }
                    aktion()
                    lauf = Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(400))
                        while !Task.isCancelled {
                            aktion()
                            try? await Task.sleep(for: .milliseconds(110))
                        }
                    }
                }
                .onEnded { _ in lauf?.cancel(); lauf = nil })
            .onDisappear { lauf?.cancel(); lauf = nil }
            .help(hilfe)
            .accessibilityLabel(hilfe)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { aktion() }
    }
}

/// Überlagerung in Bildpunkten mit derselben Abbildung wie das Modell: Drahtlinien (vorn wie hinten, ein Pfad je Bild) und Maßlinien
/// (grün gemessen, orange ≈ geschätzt, rot „?“ offen). Zeichnet nur bei Änderungen des Blicks neu.
struct CadUeberlagerung: View {
    let entwurf: Cad.Entwurf
    let daten: CadDaten
    @ObservedObject var blick: Cad.Blick
    let pxProMm: Double

    var body: some View {
        let texte = blick.masseAn ? daten.linien.map { Cad.massText(entwurf, $0) } : []
        // Werte vor dem Canvas lesen: so zeichnet jede Blickänderung genau einmal neu.
        let grenzen = daten.netz.grenzen(), gier = blick.gier, nick = blick.nick, draht = blick.draht
        let einsZuEins = blick.einsZuEins, abstand = blick.abstand, px = pxProMm
        let drahtFarbe = DesignStand.shared.dunkel
            ? Color(red: 0x8A / 255.0, green: 0xDF / 255.0, blue: 0xFF / 255.0)
            : Color(red: 0x1E / 255.0, green: 0x5F / 255.0, blue: 0xB8 / 255.0)
        let linien = daten.linien, l = daten.draht
        Canvas { c, groesse in
            let h = Double(groesse.height)
            let a = einsZuEins ? Cad.Raum3D.abstandEinsZuEins(grenzen, h, px) : abstand
            let abb = Cad.Abbildung(grenzen, gier, nick, a, Double(groesse.width), h, einsZuEins ? Cad.Raum3D.SICHTWINKEL_EINS : Cad.Raum3D.SICHTWINKEL)
            if draht {
                var pfad = Path()
                var i = 0
                while i + 5 < l.count {
                    if let p = abb.bild(Double(l[i]), Double(l[i + 1]), Double(l[i + 2])), let q = abb.bild(Double(l[i + 3]), Double(l[i + 4]), Double(l[i + 5])) {
                        pfad.move(to: CGPoint(x: p[0], y: p[1])); pfad.addLine(to: CGPoint(x: q[0], y: q[1]))
                    }
                    i += 6
                }
                c.stroke(pfad, with: .color(drahtFarbe), lineWidth: 1.2)
            }
            // Erst alle Linien mit Endpunkten, dann alle Beschriftungen: Endpunkte überdecken nie einen Wert.
            var punkte: [(CGPoint, CGPoint, Color, Cad.MassText, Bool)] = []
            for (ml, t) in zip(linien, texte) {
                guard let a = abb.bild(ml.a[0], ml.a[1], ml.a[2]), let b = abb.bild(ml.b[0], ml.b[1], ml.b[2]) else { continue }
                let farbe: Color
                switch t.status {
                case .gemessen: farbe = CadFarben.gemessen
                case .geschaetzt: farbe = CadFarben.geschaetzt
                case .fehlt: farbe = CadFarben.offen
                }
                let pa = CGPoint(x: a[0], y: a[1]), pb = CGPoint(x: b[0], y: b[1])
                var p = Path(); p.move(to: pa); p.addLine(to: pb)
                c.stroke(p, with: .color(farbe), lineWidth: 2)
                c.fill(Path(ellipseIn: CGRect(x: pa.x - 3, y: pa.y - 3, width: 6, height: 6)), with: .color(farbe))
                c.fill(Path(ellipseIn: CGRect(x: pb.x - 3, y: pb.y - 3, width: 6, height: 6)), with: .color(farbe))
                punkte.append((pa, pb, farbe, t, ml.durchmesser))
            }
            for (pa, pb, farbe, t, durchmesser) in punkte {
                let text = c.resolve(Text(t.text).font(.system(size: 13, weight: .bold)).foregroundColor(.white))
                let w = text.measure(in: CGSize(width: 400, height: 40)).width
                let hh: CGFloat = 20, pad: CGFloat = 6
                // Kurze Linien und Durchmesser (Beschriftung läge über der Bohrung): Wert seitlich neben die Linie, nach oben.
                let dx = pb.x - pa.x, dy = pb.y - pa.y
                let laenge = hypot(dx, dy)
                var nx: CGFloat = 0, ny: CGFloat = -1
                if laenge > 1 { nx = -dy / laenge; ny = dx / laenge; if ny > 0 { nx = -nx; ny = -ny } }
                let versatz: CGFloat = durchmesser || laenge < w + 2 * pad + 12 ? hh * 0.5 + 6 + abs(nx) * (w / 2 + pad) : 0
                let mitte = CGPoint(x: (pa.x + pb.x) / 2 + nx * versatz, y: (pa.y + pb.y) / 2 + ny * versatz)
                c.fill(Path(roundedRect: CGRect(x: mitte.x - w / 2 - pad, y: mitte.y - hh / 2, width: w + 2 * pad, height: hh), cornerRadius: hh / 2), with: .color(farbe))
                c.draw(text, at: mitte, anchor: .center)
            }
        }
    }
}

// MARK: - Passprobe

/// Vorschau der Passprobe: wo geschnitten wird, relevante Maße, Volumen; erst nach Bestätigung entsteht die 3MF-Datei. Kein Druckstart.
struct CadPassprobeDialog: View {
    let ergebnis: Cad.PassprobeErgebnis
    let original: Cad.Netz?
    let schliessen: () -> Void
    @State private var probeNetz: Cad.Netz?
    @State private var datei: URL?
    @State private var fehler: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Passprobe").font(.jarvis(20, .bold))
            switch ergebnis {
            case .abgelehnt(let grund):
                Text(grund).font(.jarvis(14)).foregroundStyle(Farbe.text).fixedSize(horizontal: false, vertical: true)
                Spacer()
                HStack { Spacer(); KapselKnopf(symbol: "xmark", titel: "Schließen", hervorgehoben: true) { schliessen() } }
            case .ok(let p):
                ScrollView {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(p.name).font(.jarvis(13)).foregroundStyle(Farbe.text2)
                        HStack(spacing: 10) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("Original mit Schnittgrenzen").font(.jarvis(12)).foregroundStyle(Farbe.text3)
                                CadKleinesModell(netz: original, grenzlinien: p.grenzlinien)
                            }
                            VStack(alignment: .leading, spacing: 4) {
                                Text("Probestück").font(.jarvis(12)).foregroundStyle(Farbe.text3)
                                CadKleinesModell(netz: probeNetz, grenzlinien: [])
                            }
                        }
                        .frame(height: 220)
                        ForEach(Array(p.zeilen.enumerated()), id: \.offset) { _, z in Text("• \(z)").font(.jarvis(13)).fixedSize(horizontal: false, vertical: true) }
                        Text("Schnittgrenzen").font(.jarvis(14, .semibold)).padding(.top, 4)
                        ForEach(Array(p.schnitt.enumerated()), id: \.offset) { _, z in Text("• \(z)").font(.jarvis(13)) }
                        Text("Volumen: Original \(Cad.mm(p.volumenOriginal / 1000)) cm³, Probestück \(Cad.mm(p.volumenProbe / 1000)) cm³ (\(Int((p.anteil * 100 + 0.5).rounded(.down))) %).")
                            .font(.jarvis(13))
                        Text("Der Entwurf bleibt unverändert. Es wird nichts gedruckt; die 3MF-Datei (Einheit mm, Maßstab 1:1) öffnest du selbst im Slicer.")
                            .font(.jarvis(12)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true)
                        if let fehler { Text(fehler).font(.jarvis(13)).foregroundStyle(Farbe.rot) }
                        if let datei { Text("Gespeichert: \(datei.lastPathComponent)").font(.jarvis(13)).foregroundStyle(Farbe.gruen) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                HStack(spacing: 8) {
                    Spacer()
                    if let datei {
                        KapselKnopf(symbol: "folder", titel: "Im Finder zeigen") { NSWorkspace.shared.activateFileViewerSelecting([datei]) }
                        KapselKnopf(symbol: "cube", titel: "Im Slicer öffnen") {
                            if !NSWorkspace.shared.open(datei) { fehler = "Kein Programm für 3MF gefunden. Im Finder zeigen und die Datei selbst im Slicer öffnen." }
                        }
                        KapselKnopf(symbol: "checkmark", titel: "Fertig", hervorgehoben: true) { schliessen() }
                    } else {
                        KapselKnopf(symbol: "xmark", titel: "Abbrechen") { schliessen() }
                        KapselKnopf(symbol: "square.and.arrow.down", titel: "3MF erzeugen", hervorgehoben: true) { speichern(p) }
                    }
                }
                .task { probeNetz = await Task.detached(priority: .userInitiated) { Cad.netz(p.geometrie) }.value }
            }
        }
        .padding(20)
        .frame(width: 860, height: 700)
        .background(Farbe.grund2)
    }

    private func speichern(_ p: Cad.Passprobe) {
        let panel = NSSavePanel()
        panel.nameFieldStringValue = p.dateiname
        panel.canCreateDirectories = true
        guard panel.runModal() == .OK, let ziel = panel.url else { return }
        let geo = p.geometrie, name = p.name
        Task {
            do {
                try await Task.detached(priority: .userInitiated) {
                    try Cad.CadDateien.dreiMf(Cad.netz(geo), name).write(to: ziel, options: .atomic)
                }.value
                datei = ziel; fehler = nil
                log("cad", "Passprobe als 3MF gespeichert: \(ziel.lastPathComponent)", wo: "CAD-Ansicht")
            } catch {
                fehler = "Speichern fehlgeschlagen: \(error.localizedDescription)"
            }
        }
    }
}

/// Kleine eigene 3D-Ansicht im Passprobe-Dialog (eigener Blick), optional mit gestrichelten roten Schnittgrenzen.
struct CadKleinesModell: View {
    let netz: Cad.Netz?
    let grenzlinien: [[Double]]
    @StateObject private var blick = Cad.Blick()

    var body: some View {
        ZStack {
            CadZeichenbrett()
            CadModellFlaeche(netz: netz, blick: blick)
            if let n = netz, !grenzlinien.isEmpty {
                let grenzen = n.grenzen(), gier = blick.gier, nick = blick.nick, abstand = blick.abstand
                Canvas { c, groesse in
                    let abb = Cad.Abbildung(grenzen, gier, nick, abstand, Double(groesse.width), Double(groesse.height))
                    var pfad = Path()
                    for s in grenzlinien {
                        guard let a = abb.bild(s[0], s[1], s[2]), let b = abb.bild(s[3], s[4], s[5]) else { continue }
                        pfad.move(to: CGPoint(x: a[0], y: a[1])); pfad.addLine(to: CGPoint(x: b[0], y: b[1]))
                    }
                    c.stroke(pfad, with: .color(CadFarben.schnitt), style: StrokeStyle(lineWidth: 2, dash: [8, 5]))
                }
                .allowsHitTesting(false)
            }
            if netz == nil { ProgressView().controlSize(.small) }
        }
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
