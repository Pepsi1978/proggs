import AppKit
import SceneKit
import SwiftUI
import simd

extension Cad {
    /**
     * Zustand der 3D-Ansicht außerhalb der Ansicht selbst: Blickwinkel, Zoom, Maßanzeige, Auswahl und Vollbild (wie `Blick` am Handy).
     * Vollbild ist nur ein zweiter Behälter für denselben Zustand; beim Zurückkehren bleibt alles erhalten.
     */
    @MainActor final class Blick: ObservableObject {
        @Published var gier = Raum3D.GIER_START
        @Published var nick = Raum3D.NICK_START
        @Published var abstand = Raum3D.ABSTAND_START
        @Published var masseAn = true
        @Published var auswahl: Set<Int> = []
        @Published var vollbild = false
        /// Maßstab 1:1 (nur Anzeige): Abstand folgt aus der Bildschirmgröße, nicht aus [abstand].
        @Published var einsZuEins = false
        /// Drahtmodell: Flächen durchsichtig, alle Modelllinien sichtbar, auch die hinteren.
        @Published var draht = false
        /// Bildschirm, auf dem die Hauptansicht liegt (Name), und dessen Punkte je mm ohne Kalibrierung.
        @Published var bildschirm = ""
        @Published var ptProMmRoh = 110.0 / 25.4
        /// Der zuletzt wirklich gezeigte Abstand: Zoomen im 1:1 macht von hier aus weiter, ohne Sprung.
        var zuletztAbstand = Raum3D.ABSTAND_START

        func zuruecksetzen() { gier = Raum3D.GIER_START; nick = Raum3D.NICK_START; abstand = Raum3D.ABSTAND_START }

        /// Abstand, mit dem gerade gezeichnet wird.
        func wirksamerAbstand(_ grenzen: [Float], _ hoehePt: Double, _ pxProMm: Double) -> Double {
            einsZuEins ? Raum3D.abstandEinsZuEins(grenzen, hoehePt, pxProMm) : abstand
        }

        /// Zoomen (> 1 = näher); im 1:1 vom gerade gezeigten Bild aus (gleich groß mit normalem Winkel), dann ist 1:1 aus.
        func zoomen(_ faktor: Double, _ einsZuEinsAbstand: Double) {
            if einsZuEins { abstand = Raum3D.abstandNachEinsZuEins(einsZuEinsAbstand); einsZuEins = false }
            abstand = Raum3D.zoomen(abstand, faktor)
        }
        func umschalten(_ id: Int) { if auswahl.contains(id) { auswahl.remove(id) } else { auswahl.insert(id) } }

        /// Steuerkreuz und Pfeiltasten: hoch = nick −15, runter = nick +15, links/rechts = gier ∓/±15 (kopfüber gespiegelt).
        func hoch() { nick = Raum3D.winkel(nick - Raum3D.SCHRITT) }
        func runter() { nick = Raum3D.winkel(nick + Raum3D.SCHRITT) }
        func links() { gier = Raum3D.winkel(gier - Raum3D.SCHRITT * Raum3D.gierRichtung(nick)) }
        func rechts() { gier = Raum3D.winkel(gier + Raum3D.SCHRITT * Raum3D.gierRichtung(nick)) }
        func naeher() { zoomen(Raum3D.ZOOM_SCHRITT, zuletztAbstand) }
        func weiter() { zoomen(1 / Raum3D.ZOOM_SCHRITT, zuletztAbstand) }

        func abbildung(_ netz: Netz, _ groesse: CGSize, _ pxProMm: Double) -> Abbildung {
            let g = netz.grenzen()
            return Abbildung(g, gier, nick, wirksamerAbstand(g, Double(groesse.height), pxProMm), Double(groesse.width), Double(groesse.height),
                             einsZuEins ? Raum3D.SICHTWINKEL_EINS : Raum3D.SICHTWINKEL)
        }
    }
}

/**
 * Bildschirmmaß für „Maßstab 1:1“: Punkte je Millimeter aus der echten Größe des Bildschirms (CGDisplayScreenSize) und seiner Breite
 * in Punkten, mal Franks Kalibrierfaktor, je Bildschirm (Name) gespeichert. Ohne Kalibrierung ist die Größe nur ungefähr.
 */
@MainActor final class CadKalibrierung: ObservableObject {
    static let shared = CadKalibrierung()
    private static let schluessel = "cad.kalibrierung"
    @Published private(set) var faktoren: [String: Double] = (UserDefaults.standard.dictionary(forKey: schluessel) as? [String: Double]) ?? [:]

    func faktor(_ bildschirm: String) -> Double { faktoren[bildschirm] ?? 1.0 }
    func kalibriert(_ bildschirm: String) -> Bool { faktoren[bildschirm] != nil }
    func pxProMm(_ blick: Cad.Blick) -> Double { blick.ptProMmRoh * faktor(blick.bildschirm) }

    func speichern(_ bildschirm: String, _ f: Double) {
        faktoren[bildschirm] = f
        UserDefaults.standard.set(faktoren, forKey: Self.schluessel)
        log("cad", "Bildschirmmaß kalibriert: \(bildschirm) × \(f)", wo: "CAD-Ansicht")
    }

    func zuruecksetzen(_ bildschirm: String) {
        faktoren[bildschirm] = nil
        UserDefaults.standard.set(faktoren, forKey: Self.schluessel)
    }

    /// Name und Punkte je mm eines Bildschirms (ohne Kalibrierung).
    static func messen(_ screen: NSScreen) -> (String, Double) {
        let nummer = (screen.deviceDescription[NSDeviceDescriptionKey("NSScreenNumber")] as? NSNumber)?.uint32Value ?? CGMainDisplayID()
        let mm = CGDisplayScreenSize(nummer)
        let pt = mm.width > 1 ? Double(screen.frame.width / mm.width) : 110.0 / 25.4
        return (screen.localizedName, pt)
    }
}

/// Farben wie im GL-Shader von Vorschau3D.kt (Modell, gewählte Merkmale, Zeichenbrett).
enum CadFarben {
    static let modell = NSColor(srgbRed: 0x5C / 255.0, green: 0x9E / 255.0, blue: 0xF2 / 255.0, alpha: 1)
    static let gewaehlt = NSColor(srgbRed: 0xFA / 255.0, green: 0x8C / 255.0, blue: 0x1F / 255.0, alpha: 1)
    static let gemessen = Color(red: 0x2E / 255.0, green: 0x9E / 255.0, blue: 0x5B / 255.0)
    static let geschaetzt = Color(red: 0xE0 / 255.0, green: 0x8A / 255.0, blue: 0x1E / 255.0)
    static let offen = Color(red: 0xD6 / 255.0, green: 0x45 / 255.0, blue: 0x45 / 255.0)
    static let schnitt = offen

    /// Zeichenbrett: Grund, feines und kräftiges Raster (uGrund, uFein, uGrob im Shader).
    static func brett(dunkel: Bool) -> (Color, Color, Color) {
        dunkel
            ? (Color(red: 0.09, green: 0.10, blue: 0.13), Color(red: 0.12, green: 0.135, blue: 0.17), Color(red: 0.16, green: 0.18, blue: 0.23))
            : (Color(red: 0.95, green: 0.96, blue: 0.97), Color(red: 0.90, green: 0.915, blue: 0.935), Color(red: 0.83, green: 0.855, blue: 0.89))
    }
}

/**
 * SceneKit-Fläche ohne eigene Kamerasteuerung: Die Modellmatrix kommt aus derselben [Cad.Abbildung] wie Maßanzeige und Auswahl
 * (Sichtraum = R · s · (p − mitte)), die Kamera steht unverdreht bei (0, 0, abstand) mit 35° senkrechtem Öffnungswinkel.
 * Ziehen dreht frei über 360°, Pinch und Scrollrad zoomen, ein Klick ohne Ziehen (unter 4 pt) meldet die Stelle (y nach unten).
 */
final class CadSzenenAnsicht: SCNView {
    var blick: Cad.Blick?
    var tippen: ((Double, Double, CGSize) -> Void)?
    var esc: (() -> Void)?
    /// Punkte je mm für den Maßstab 1:1 (mit Kalibrierung).
    var pxProMm = 110.0 / 25.4
    private var draht = false
    private var bildschirmBeobachter: NSObjectProtocol?
    private let modell = SCNNode()
    private let kamera = SCNNode()
    private var netz: Cad.Netz?
    private var kennungen: [Int] = []
    private var auswahl: Set<Int> = []
    private var start = CGPoint.zero
    private var letzt = CGPoint.zero
    private var gezogen = false
    private var richtung = 1.0

    init() {
        super.init(frame: .zero, options: nil)
        let szene = SCNScene()
        szene.background.contents = NSColor.clear
        scene = szene
        backgroundColor = .clear
        allowsCameraControl = false
        antialiasingMode = .multisampling4X
        let cam = SCNCamera()
        cam.fieldOfView = Cad.Raum3D.SICHTWINKEL
        cam.projectionDirection = .vertical
        cam.zNear = Cad.Raum3D.NAH
        cam.zFar = Cad.Raum3D.FERN
        cam.automaticallyAdjustsZRange = false
        kamera.camera = cam
        kamera.simdPosition = SIMD3(0, 0, Float(Cad.Raum3D.ABSTAND_START))
        szene.rootNode.addChildNode(kamera)
        pointOfView = kamera
        szene.rootNode.addChildNode(modell)
        // Licht im Sichtraum wie im Shader: 0,28 Grundlicht + 0,62 von (0,35; 0,55; 0,75) + 0,12 von (−0,4; −0,2; 0,5).
        let grund = SCNLight(); grund.type = .ambient; grund.color = NSColor(srgbRed: 0.28, green: 0.28, blue: 0.28, alpha: 1)
        let gn = SCNNode(); gn.light = grund; szene.rootNode.addChildNode(gn)
        for (richtung, staerke) in [(SIMD3<Float>(0.35, 0.55, 0.75), CGFloat(0.62)), (SIMD3<Float>(-0.4, -0.2, 0.5), CGFloat(0.12))] {
            let l = SCNLight(); l.type = .directional; l.color = NSColor(srgbRed: staerke, green: staerke, blue: staerke, alpha: 1)
            let n = SCNNode(); n.light = l
            n.simdPosition = simd_normalize(richtung) * 10
            n.simdLook(at: .zero)
            szene.rootNode.addChildNode(n)
        }
        setAccessibilityLabel("Drehbare 3D-Ansicht des Teils")
    }

    required init?(coder: NSCoder) { fatalError("nicht benutzt") }

    override var acceptsFirstResponder: Bool { true }

    /// Hauptansicht: Pfeiltasten und +/− gehen sofort, ohne erst in die Fläche zu klicken; sie meldet auch den Bildschirm für 1:1.
    var fokusBeimStart = false
    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        if let b = bildschirmBeobachter { NotificationCenter.default.removeObserver(b); bildschirmBeobachter = nil }
        guard fokusBeimStart, let w = window else { return }
        DispatchQueue.main.async { [weak self] in if let self { w.makeFirstResponder(self); self.bildschirmMelden() } }
        bildschirmBeobachter = NotificationCenter.default.addObserver(forName: NSWindow.didChangeScreenNotification, object: w, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.bildschirmMelden() }
        }
    }

    /// Fensterwechsel auf einen anderen Bildschirm: Maß für 1:1 neu (nur bei Änderung, damit nichts unnötig neu zeichnet).
    private func bildschirmMelden() {
        guard let blick, let screen = window?.screen else { return }
        let (name, pt) = CadKalibrierung.messen(screen)
        if blick.bildschirm != name { blick.bildschirm = name }
        if abs(blick.ptProMmRoh - pt) > 1e-9 { blick.ptProMmRoh = pt }
    }

    /// 1:1 hängt von der Höhe ab: bei Größenänderung neu setzen.
    override func setFrameSize(_ neu: NSSize) {
        super.setFrameSize(neu)
        blickAnwenden()
    }

    /// Neues Netz (in mm): ein Geometrie-Element je Merkmal, damit ein Auswahlwechsel nur die Materialien tauscht.
    func setzeNetz(_ n: Cad.Netz?) {
        guard n !== netz else { return }
        netz = n
        modell.geometry = nil
        guard let n, n.dreiecke > 0 else { return }
        var ecken: [SCNVector3] = []
        var normalen: [SCNVector3] = []
        ecken.reserveCapacity(n.dreiecke * 3)
        normalen.reserveCapacity(n.dreiecke * 3)
        for i in 0..<(n.dreiecke * 3) {
            ecken.append(SCNVector3(CGFloat(n.pos[i * 3]), CGFloat(n.pos[i * 3 + 1]), CGFloat(n.pos[i * 3 + 2])))
            normalen.append(SCNVector3(CGFloat(n.nor[i * 3]), CGFloat(n.nor[i * 3 + 1]), CGFloat(n.nor[i * 3 + 2])))
        }
        var gruppen: [Int: [UInt32]] = [:]
        for t in 0..<n.dreiecke {
            let id = t < n.merkmal.count ? n.merkmal[t] : -1
            gruppen[id, default: []] += [UInt32(t * 3), UInt32(t * 3 + 1), UInt32(t * 3 + 2)]
        }
        kennungen = gruppen.keys.sorted()
        let elemente = kennungen.map { SCNGeometryElement(indices: gruppen[$0]!, primitiveType: .triangles) }
        let geo = SCNGeometry(sources: [SCNGeometrySource(vertices: ecken), SCNGeometrySource(normals: normalen)], elements: elemente)
        modell.geometry = geo
        auswahl = []
        materialien()
        blickAnwenden()
    }

    func setzeAuswahl(_ a: Set<Int>) {
        guard a != auswahl else { return }
        auswahl = a
        materialien()
    }

    /// Drahtmodell: Flächen nur als zarter Schleier (Deckkraft 0,16), ohne Tiefe zu schreiben; die Linien zeichnet die Überlagerung.
    func setzeDraht(_ an: Bool) {
        guard an != draht else { return }
        draht = an
        materialien()
    }

    private func materialien() {
        guard let geo = modell.geometry else { return }
        geo.materials = kennungen.map { id in
            let m = SCNMaterial()
            m.lightingModel = .lambert
            m.diffuse.contents = id >= 0 && auswahl.contains(id) ? CadFarben.gewaehlt : CadFarben.modell
            m.isDoubleSided = true
            m.transparency = draht ? 0.16 : 1
            m.writesToDepthBuffer = !draht
            m.blendMode = .alpha
            return m
        }
    }

    /// Modellmatrix aus Abbildung.glModell (spaltenweise, wie OpenGL) und Kamera bei (0, 0, abstand).
    func blickAnwenden() {
        guard let blick, let netz else { return }
        let abb = blick.abbildung(netz, bounds.size, pxProMm)
        blick.zuletztAbstand = abb.abstand
        // Kamera passend zur Abbildung: im 1:1 enger Winkel, Nah- und Fernebene wandern mit (kleine Teile verschwinden nie).
        if let cam = kamera.camera {
            if cam.fieldOfView != abb.sichtwinkel { cam.fieldOfView = abb.sichtwinkel }
            cam.zNear = Cad.Raum3D.nah(abb.abstand, abb.sichtwinkel)
            cam.zFar = Cad.Raum3D.fern(abb.abstand)
        }
        let g = abb.glModell()
        modell.simdTransform = simd_float4x4(columns: (SIMD4(g[0], g[1], g[2], g[3]), SIMD4(g[4], g[5], g[6], g[7]),
                                                       SIMD4(g[8], g[9], g[10], g[11]), SIMD4(g[12], g[13], g[14], g[15])))
        kamera.simdPosition = SIMD3(0, 0, Float(abb.abstand))
    }

    // MARK: Bedienung

    /// Bildpunkt mit y nach unten, in Punkten (wie Abbildung.bild).
    private func punkt(_ e: NSEvent) -> CGPoint {
        let p = convert(e.locationInWindow, from: nil)
        return CGPoint(x: p.x, y: bounds.height - p.y)
    }

    override func mouseDown(with e: NSEvent) {
        window?.makeFirstResponder(self)
        start = punkt(e); letzt = start; gezogen = false
        // Kopfüber dreht die Waagrechte spiegelverkehrt; die Richtung gilt für den ganzen Zug.
        richtung = Cad.Raum3D.gierRichtung(blick?.nick ?? 0)
    }

    override func mouseDragged(with e: NSEvent) {
        guard let blick else { return }
        let p = punkt(e)
        if !gezogen && hypot(p.x - start.x, p.y - start.y) >= 4 { gezogen = true }
        if gezogen {
            blick.gier = Cad.Raum3D.winkel(blick.gier + richtung * Double(p.x - letzt.x) * Cad.Raum3D.ZUG)
            blick.nick = Cad.Raum3D.winkel(blick.nick + Double(p.y - letzt.y) * Cad.Raum3D.ZUG)
        }
        letzt = p
    }

    override func mouseUp(with e: NSEvent) {
        let p = punkt(e)
        if !gezogen && hypot(p.x - start.x, p.y - start.y) < 4 { tippen?(Double(p.x), Double(p.y), bounds.size) }
    }

    override func scrollWheel(with e: NSEvent) {
        guard let blick, e.scrollingDeltaY != 0 else { return }
        if e.hasPreciseScrollingDeltas {
            // Trackpad: viele kleine Schritte, darum stufenlos (etwa 1,2 je 10 Punkte).
            blick.zoomen(pow(Cad.Raum3D.ZOOM_SCHRITT, Double(e.scrollingDeltaY) / 10), blick.zuletztAbstand)
        } else if e.scrollingDeltaY > 0 { blick.naeher() } else { blick.weiter() }
    }

    override func magnify(with e: NSEvent) {
        guard let blick else { return }
        let f = 1 + Double(e.magnification)
        if f > 0.01 { blick.zoomen(f, blick.zuletztAbstand) }
    }

    override func keyDown(with e: NSEvent) {
        guard let blick else { super.keyDown(with: e); return }
        switch e.keyCode {
        case 126: blick.hoch()
        case 125: blick.runter()
        case 123: blick.links()
        case 124: blick.rechts()
        case 53: if let esc { esc() } else { super.keyDown(with: e) }
        default:
            switch e.charactersIgnoringModifiers {
            case "+", "=": blick.naeher()
            case "-", "−", "_": blick.weiter()
            default: super.keyDown(with: e)
            }
        }
    }
}

/// SwiftUI-Hülle der SceneKit-Fläche; jede Änderung des Blicks setzt nur die Matrix neu.
struct CadModellFlaeche: NSViewRepresentable {
    let netz: Cad.Netz?
    @ObservedObject var blick: Cad.Blick
    var tippen: ((Double, Double, CGSize) -> Void)? = nil
    var esc: (() -> Void)? = nil
    var pxProMm = 110.0 / 25.4

    func makeNSView(context: Context) -> CadSzenenAnsicht {
        let v = CadSzenenAnsicht()
        v.blick = blick
        v.fokusBeimStart = tippen != nil
        return v
    }

    func updateNSView(_ v: CadSzenenAnsicht, context: Context) {
        v.blick = blick
        v.tippen = tippen
        v.esc = esc
        v.pxProMm = pxProMm
        v.setzeNetz(netz)
        v.setzeAuswahl(blick.auswahl)
        v.setzeDraht(blick.draht)
        v.blickAnwenden()
    }
}

/// Ruhiges Zeichenbrett: feine Linien alle 12 pt, kräftiger alle 60 pt.
struct CadZeichenbrett: View {
    var body: some View {
        let (grund, fein, grob) = CadFarben.brett(dunkel: DesignStand.shared.dunkel)
        Canvas { c, groesse in
            c.fill(Path(CGRect(origin: .zero, size: groesse)), with: .color(grund))
            var feinPfad = Path(), grobPfad = Path()
            var x: CGFloat = 0
            var i = 0
            while x <= groesse.width {
                var p = Path(); p.move(to: CGPoint(x: x, y: 0)); p.addLine(to: CGPoint(x: x, y: groesse.height))
                if i % 5 == 0 { grobPfad.addPath(p) } else { feinPfad.addPath(p) }
                x += 12; i += 1
            }
            var y: CGFloat = 0
            i = 0
            while y <= groesse.height {
                var p = Path(); p.move(to: CGPoint(x: 0, y: y)); p.addLine(to: CGPoint(x: groesse.width, y: y))
                if i % 5 == 0 { grobPfad.addPath(p) } else { feinPfad.addPath(p) }
                y += 12; i += 1
            }
            c.stroke(feinPfad, with: .color(fein), lineWidth: 1)
            c.stroke(grobPfad, with: .color(grob), lineWidth: 1.5)
        }
    }
}
