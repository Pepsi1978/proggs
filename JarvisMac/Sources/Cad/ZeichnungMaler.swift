import Foundation

/// Zeichenfläche für den ZeichnungMaler (Bildschirm, PDF, SVG). Koordinaten mit y nach unten, Text-y ist die Grundlinie.
/// Farben als ARGB wie am Handy. Port von Jarvis/app/.../cad/ZeichnungMaler.kt (über JarvisWindows/Sources/Cad/ZeichnungMaler.cs).
protocol CadZeichenflaeche: AnyObject {
    func linie(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?)
    func kreis(_ cx: Double, _ cy: Double, _ r: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?)
    func schraffur(_ punkte: [SIMD2<Double>], _ farbe: UInt32, _ abstand: Double)
    func flaeche(_ x: Double, _ y: Double, _ w: Double, _ h: Double, _ farbe: UInt32)
    func text(_ x: Double, _ y: Double, _ text: String, _ groesse: Double, _ fett: Bool, _ farbe: UInt32)
    func textBreite(_ text: String, _ groesse: Double, _ fett: Bool) -> Double
}

extension Cad {
    /// Fläche eines Maßbuchstabens auf der Zeichnung (zum Anklicken).
    struct Treffer { let buchstabe: String; let x: Double; let y: Double; let w: Double; let h: Double }

    /// Zeichnet eine technische Ansicht samt Maßlinien auf eine beliebige Fläche (Bildschirm, PDF, SVG). Alle drei Ausgaben nutzen
    /// genau diesen Maler, damit Geometrie, Maßlinien und Buchstaben überall übereinstimmen.
    enum ZeichnungMaler {
        static let PAPIER: UInt32 = 0xFFFFFFFF
        static let RAHMEN: UInt32 = 0xFFCBD5E1
        static let KANTE: UInt32 = 0xFF111827
        static let VERDECKT: UInt32 = 0xFF6B7280
        static let MITTE_FARBE: UInt32 = 0xFF94A3B8
        static let SCHRAFFUR: UInt32 = 0xFF94A3B8
        static let MASS: UInt32 = 0xFF1D4ED8
        static let AUSWAHL: UInt32 = 0xFFC026D3
        static let GEMESSEN: UInt32 = 0xFF166534
        static let GESCHAETZT: UInt32 = 0xFFC2410C
        static let OFFEN: UInt32 = 0xFFDC2626
        private static let AUSWAHL_HINTERGRUND: UInt32 = 0xFFFCE7F3

        static let LEGENDE = "grün = gemessen oder festgelegt, orange ≈ geschätzt oder Vorschlag (nicht gemessen), rot ? = offen"

        static func farbe(_ s: MassStatus) -> UInt32 {
            switch s {
            case .gemessen: return GEMESSEN
            case .geschaetzt: return GESCHAETZT
            case .fehlt: return OFFEN
            }
        }

        /// Beschriftung eines Maßes: „A Ø24“, geschätzt „A ≈Ø24“, offen „A ?“.
        static func beschriftung(_ e: Entwurf, _ b: String, _ durchmesser: Bool) -> (text: String, status: MassStatus) {
            let d = durchmesser ? "Ø" : ""
            guard let m = e.mass(b) else { return ("\(b) ?", .fehlt) }
            switch m.status {
            case .gemessen: return ("\(b) \(d)\(mm(m.wert!))", .gemessen)
            case .geschaetzt: return ("\(b) ≈\(d)\(mm(m.schaetzung!))", .geschaetzt)
            case .fehlt: return ("\(b) ?", .fehlt)
            }
        }

        @discardableResult
        static func male(_ a: Ansicht, _ e: Entwurf, _ f: CadZeichenflaeche, _ bx: Double, _ by: Double, _ bw: Double, _ bh: Double, _ u: Double, auswahl: String? = nil) -> [Treffer] {
            var treffer: [Treffer] = []
            f.flaeche(bx, by, bw, bh, PAPIER)
            f.linie(bx, by, bx + bw, by, RAHMEN, u, nil); f.linie(bx + bw, by, bx + bw, by + bh, RAHMEN, u, nil)
            f.linie(bx + bw, by + bh, bx, by + bh, RAHMEN, u, nil); f.linie(bx, by + bh, bx, by, RAHMEN, u, nil)
            let rand = 10 * u, titel = 18 * u
            f.text(bx + rand, by + rand + 11 * u, a.titel, 12 * u, true, KANTE)
            let atb = 24 * u, alr = 50 * u
            let eo = Double(a.ebenen(.oben)), eu = Double(a.ebenen(.unten)), el = Double(a.ebenen(.links)), er = Double(a.ebenen(.rechts))
            let extraL = el > 0 ? el * alr + 28 * u : 6 * u
            let extraR = er > 0 ? er * alr + 28 * u : 6 * u
            let extraO = eo > 0 ? eo * atb + 10 * u : 6 * u
            let extraU = eu > 0 ? eu * atb + 10 * u : 6 * u
            let g = a.grenzen
            let gw = max(g[2] - g[0], 1e-3), gh = max(g[3] - g[1], 1e-3)
            let verfW = bw - 2 * rand - extraL - extraR
            let verfH = bh - 2 * rand - titel - extraO - extraU
            if verfW <= 4 || verfH <= 4 { return treffer }
            let s = min(verfW / gw, verfH / gh)
            let links = bx + rand + extraL + (verfW - gw * s) / 2
            let oben = by + rand + titel + extraO + (verfH - gh * s) / 2
            func sx(_ x: Double) -> Double { links + (x - g[0]) * s }
            func sy(_ y: Double) -> Double { oben + (g[3] - y) * s }
            let verdeckt = [6 * u, 4 * u]
            let mitte = [14 * u, 3 * u, 2 * u, 3 * u]

            for el in a.elemente { if case .schnitt(let p) = el { f.schraffur(p.map { SIMD2(sx($0.x), sy($0.y)) }, SCHRAFFUR, 6 * u) } }
            for el in a.elemente {
                switch el {
                case .strecke(let x1, let y1, let x2, let y2, let art):
                    switch art {
                    case .kante: f.linie(sx(x1), sy(y1), sx(x2), sy(y2), KANTE, 1.7 * u, nil)
                    case .verdeckt: f.linie(sx(x1), sy(y1), sx(x2), sy(y2), VERDECKT, 1.1 * u, verdeckt)
                    case .mitte: f.linie(sx(x1), sy(y1), sx(x2), sy(y2), MITTE_FARBE, 0.9 * u, mitte)
                    }
                case .kreis(let cx, let cy, let r, let art):
                    switch art {
                    case .kante: f.kreis(sx(cx), sy(cy), r * s, KANTE, 1.7 * u, nil)
                    case .verdeckt: f.kreis(sx(cx), sy(cy), r * s, VERDECKT, 1.1 * u, verdeckt)
                    case .mitte: f.kreis(sx(cx), sy(cy), r * s, MITTE_FARBE, 0.9 * u, mitte)
                    }
                case .schnitt: break
                }
            }

            let pfeil = 7 * u
            func pfeilSpitze(_ x: Double, _ y: Double, _ rx: Double, _ ry: Double, _ farbe: UInt32, _ breite: Double) {
                // Offene Pfeilspitze in Richtung (rx, ry), Spitze bei (x, y)
                let w = 0.42
                for sg in [-1.0, 1.0] {
                    let c = cos(w * sg), sn = sin(w * sg)
                    let dx = -(rx * c - ry * sn) * pfeil
                    let dy = -(rx * sn + ry * c) * pfeil
                    f.linie(x, y, x + dx, y + dy, farbe, breite, nil)
                }
            }
            for m in a.masse {
                let gewaehlt = auswahl != nil && m.buchstabe == auswahl
                let lf = gewaehlt ? AUSWAHL : MASS
                let lb = (gewaehlt ? 1.8 : 1) * u
                let (text, status) = beschriftung(e, m.buchstabe, m.durchmesser)
                let groesse = (gewaehlt ? 13.5 : 12) * u
                let tb = f.textBreite(text, groesse, true) + 8 * u
                let th = groesse + 6 * u
                let lx: Double, ly: Double
                if m.waagrecht {
                    let xa = min(sx(m.x1), sx(m.x2)), xb = max(sx(m.x1), sx(m.x2))
                    let yl = m.seite == .oben ? sy(g[3]) - Double(m.ebene + 1) * atb : sy(g[1]) + Double(m.ebene + 1) * atb
                    let vz = m.seite == .oben ? -1.0 : 1.0
                    for (px, py) in [(sx(m.x1), sy(m.y1)), (sx(m.x2), sy(m.y2))] { f.linie(px, py + vz * 2 * u, px, yl + vz * 4 * u, lf, 0.7 * u, nil) }
                    f.linie(xa, yl, xb, yl, lf, lb, nil)
                    if xb - xa > 2.6 * pfeil { pfeilSpitze(xa, yl, -1, 0, lf, lb); pfeilSpitze(xb, yl, 1, 0, lf, lb) }
                    else { pfeilSpitze(xa, yl, 1, 0, lf, lb); pfeilSpitze(xb, yl, -1, 0, lf, lb) }
                    lx = (xa + xb) / 2; ly = yl
                } else {
                    let ya = min(sy(m.y1), sy(m.y2)), yb = max(sy(m.y1), sy(m.y2))
                    let xl = m.seite == .links ? sx(g[0]) - Double(m.ebene + 1) * alr : sx(g[2]) + Double(m.ebene + 1) * alr
                    let vz = m.seite == .links ? -1.0 : 1.0
                    for (px, py) in [(sx(m.x1), sy(m.y1)), (sx(m.x2), sy(m.y2))] { f.linie(px + vz * 2 * u, py, xl + vz * 4 * u, py, lf, 0.7 * u, nil) }
                    f.linie(xl, ya, xl, yb, lf, lb, nil)
                    if yb - ya > 2.6 * pfeil { pfeilSpitze(xl, ya, 0, -1, lf, lb); pfeilSpitze(xl, yb, 0, 1, lf, lb) }
                    else { pfeilSpitze(xl, ya, 0, 1, lf, lb); pfeilSpitze(xl, yb, 0, -1, lf, lb) }
                    lx = xl; ly = (ya + yb) / 2
                }
                let rx = lx - tb / 2, ry = ly - th / 2
                f.flaeche(rx, ry, tb, th, gewaehlt ? AUSWAHL_HINTERGRUND : PAPIER)
                let rahmen = gewaehlt ? AUSWAHL : farbe(status)
                f.linie(rx, ry, rx + tb, ry, rahmen, 0.8 * u, nil); f.linie(rx + tb, ry, rx + tb, ry + th, rahmen, 0.8 * u, nil)
                f.linie(rx + tb, ry + th, rx, ry + th, rahmen, 0.8 * u, nil); f.linie(rx, ry + th, rx, ry, rahmen, 0.8 * u, nil)
                f.text(rx + 4 * u, ry + th - 4.5 * u, text, groesse, true, farbe(status))
                treffer.append(Treffer(buchstabe: m.buchstabe, x: rx, y: ry, w: tb, h: th))
            }
            return treffer
        }
    }

    /// SVG-Ausgabe für den ZeichnungMaler.
    final class SvgFlaeche: CadZeichenflaeche {
        private(set) var inhalt = ""
        private var muster = 0

        private static func c(_ farbe: UInt32) -> String { String(format: "#%06X", Int(farbe & 0xFFFFFF)) }
        private static func n(_ v: Double) -> String { fest(v, 2) }
        private static func strich(_ s: [Double]?) -> String { s.map { " stroke-dasharray=\"\($0.map(n).joined(separator: ","))\"" } ?? "" }

        func linie(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?) {
            inhalt += "<line x1=\"\(Self.n(x1))\" y1=\"\(Self.n(y1))\" x2=\"\(Self.n(x2))\" y2=\"\(Self.n(y2))\" stroke=\"\(Self.c(farbe))\" stroke-width=\"\(Self.n(breite))\"\(Self.strich(strich)) stroke-linecap=\"round\"/>\n"
        }

        func kreis(_ cx: Double, _ cy: Double, _ r: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?) {
            inhalt += "<circle cx=\"\(Self.n(cx))\" cy=\"\(Self.n(cy))\" r=\"\(Self.n(r))\" fill=\"none\" stroke=\"\(Self.c(farbe))\" stroke-width=\"\(Self.n(breite))\"\(Self.strich(strich))/>\n"
        }

        func schraffur(_ punkte: [SIMD2<Double>], _ farbe: UInt32, _ abstand: Double) {
            let id = "schraffur\(muster)"
            muster += 1
            inhalt += "<defs><pattern id=\"\(id)\" patternUnits=\"userSpaceOnUse\" width=\"\(Self.n(abstand))\" height=\"\(Self.n(abstand))\" patternTransform=\"rotate(45)\">" +
                "<line x1=\"0\" y1=\"0\" x2=\"0\" y2=\"\(Self.n(abstand))\" stroke=\"\(Self.c(farbe))\" stroke-width=\"0.8\"/></pattern></defs>\n"
            inhalt += "<polygon points=\"\(punkte.map { "\(Self.n($0.x)),\(Self.n($0.y))" }.joined(separator: " "))\" fill=\"url(#\(id))\" stroke=\"none\"/>\n"
        }

        func flaeche(_ x: Double, _ y: Double, _ w: Double, _ h: Double, _ farbe: UInt32) {
            inhalt += "<rect x=\"\(Self.n(x))\" y=\"\(Self.n(y))\" width=\"\(Self.n(w))\" height=\"\(Self.n(h))\" fill=\"\(Self.c(farbe))\"/>\n"
        }

        func text(_ x: Double, _ y: Double, _ text: String, _ groesse: Double, _ fett: Bool, _ farbe: UInt32) {
            let t = text.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;").replacingOccurrences(of: ">", with: "&gt;")
            inhalt += "<text x=\"\(Self.n(x))\" y=\"\(Self.n(y))\" font-family=\"Helvetica, Arial, sans-serif\" font-size=\"\(Self.n(groesse))\"" +
                (fett ? " font-weight=\"bold\"" : "") + " fill=\"\(Self.c(farbe))\">\(t)</text>\n"
        }

        func textBreite(_ text: String, _ groesse: Double, _ fett: Bool) -> Double { Double(text.count) * groesse * (fett ? 0.6 : 0.55) }
    }

    enum ZeichnungsBlatt {
        /// Ein Blatt mit allen Ansichten, Kopf und Maßtabelle; Maße in mm.
        static func svg(_ e: Entwurf, _ g: Geometrie, _ version: Int?, _ stand: String) -> String {
            let ansichten = Cad.ansichten(g)
            let spalten = 2
            let zw = 460.0, zh = 340.0, rand = 20.0
            let zeilen = (ansichten.count + spalten - 1) / spalten
            let benutzt = e.benutzt
            let tabelle = e.masse.filter { benutzt.contains($0.buchstabe) }
            let tabH = 40 + 18 * Double(tabelle.count + e.annahmen.count + 2)
            let breite = rand * 2 + Double(spalten) * zw + Double(spalten - 1) * 12
            let hoehe = rand * 2 + 50 + Double(zeilen) * (zh + 12) + tabH
            let f = SvgFlaeche()
            f.flaeche(0, 0, breite, hoehe, ZeichnungMaler.PAPIER)
            f.text(rand, rand + 18, e.name + (version.map { " – Version \($0)" } ?? ""), 20, true, ZeichnungMaler.KANTE)
            f.text(rand, rand + 38, "Maße in mm · Stand \(stand) · " + ZeichnungMaler.LEGENDE, 12, false, ZeichnungMaler.VERDECKT)
            for (i, a) in ansichten.enumerated() {
                let x = rand + Double(i % spalten) * (zw + 12), y0 = rand + 50 + Double(i / spalten) * (zh + 12)
                ZeichnungMaler.male(a, e, f, x, y0, zw, zh, 1)
            }
            var y = rand + 50 + Double(zeilen) * (zh + 12) + 20
            f.text(rand, y, "Maßtabelle (mm)", 14, true, ZeichnungMaler.KANTE)
            for m in tabelle {
                y += 18
                let wert: String
                switch m.status {
                case .gemessen: wert = mm(m.wert!) + " mm"
                case .geschaetzt: wert = "≈ " + mm(m.schaetzung!) + " mm"
                case .fehlt: wert = "?"
                }
                f.text(rand, y, "\(m.buchstabe)  \(m.name): \(wert) – \(CadDateien.statusText(e, m))", 12, false, ZeichnungMaler.farbe(m.status))
            }
            for an in e.annahmen { y += 18; f.text(rand, y, "Annahme: \(an)", 12, false, ZeichnungMaler.GESCHAETZT) }
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" " +
                "width=\"\(Int(breite))\" height=\"\(Int(hoehe))\" viewBox=\"0 0 \(Int(breite)) \(Int(hoehe))\">\n" + f.inhalt + "</svg>\n"
        }
    }
}
