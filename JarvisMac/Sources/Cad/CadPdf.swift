import Foundation

extension Cad {
    /// Kleiner eigener PDF-Schreiber (PDF 1.4, eine Seite) als Zeichenfläche für den ZeichnungMaler, wie am Handy und unter Windows.
    /// Vektoren: Linie (auch gestrichelt), Kreis (Bézier), Füllrechteck, Schraffur über einen Clip-Pfad; Text in Helvetica bzw.
    /// Helvetica-Bold mit WinAnsiEncoding (ä ö ü ß Ø – · „ “ echt). Zeichen außerhalb von WinAnsi wie ≈ ≤ ≥ → kommen aus der
    /// Standardschrift Symbol; was dort auch fehlt, wird „?“. Koordinaten wie auf dem Bildschirm (y nach unten, Text-y = Grundlinie), Einheit Punkt.
    final class CadPdf: CadZeichenflaeche {
        private let breite: Double
        private let hoehe: Double
        private var inhalt = ""

        init(_ breite: Double = 842, _ hoehe: Double = 595) { self.breite = breite; self.hoehe = hoehe }

        // MARK: Zeichenfläche

        func linie(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?) {
            inhalt += "q \(Self.rgb(farbe)) RG \(Self.z(breite)) w 1 J 1 j \(Self.strich(strich)) \(Self.z(x1)) \(Self.z(y(y1))) m \(Self.z(x2)) \(Self.z(y(y2))) l S Q\n"
        }

        func kreis(_ cx: Double, _ cy: Double, _ r: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?) {
            // Vier kubische Bézierbögen, Abweichung vom Kreis unter 0,03 %.
            let k = 0.5522847498307936
            let x = cx, yy = y(cy), kr = k * r
            func z(_ v: Double) -> String { Self.z(v) }
            inhalt += "q \(Self.rgb(farbe)) RG \(z(breite)) w 0 J \(Self.strich(strich)) " +
                "\(z(x + r)) \(z(yy)) m " +
                "\(z(x + r)) \(z(yy + kr)) \(z(x + kr)) \(z(yy + r)) \(z(x)) \(z(yy + r)) c " +
                "\(z(x - kr)) \(z(yy + r)) \(z(x - r)) \(z(yy + kr)) \(z(x - r)) \(z(yy)) c " +
                "\(z(x - r)) \(z(yy - kr)) \(z(x - kr)) \(z(yy - r)) \(z(x)) \(z(yy - r)) c " +
                "\(z(x + kr)) \(z(yy - r)) \(z(x + r)) \(z(yy - kr)) \(z(x + r)) \(z(yy)) c h S Q\n"
        }

        func schraffur(_ punkte: [SIMD2<Double>], _ farbe: UInt32, _ abstand: Double) {
            guard punkte.count >= 3 else { return }
            // Wie am Handy: Pfad als Clip, darin 45°-Linien im Abstand „abstand“.
            inhalt += "q \(Self.z(punkte[0].x)) \(Self.z(y(punkte[0].y))) m"
            for p in punkte.dropFirst() { inhalt += " \(Self.z(p.x)) \(Self.z(y(p.y))) l" }
            inhalt += " h W n\n"
            let minX = punkte.map(\.x).min()!, maxX = punkte.map(\.x).max()!
            let minY = punkte.map(\.y).min()!, maxY = punkte.map(\.y).max()!
            inhalt += "\(Self.rgb(farbe)) RG \(Self.z(max(0.8, abstand / 8))) w 0 J [] 0 d\n"
            if abstand > 0 {
                var x = minX - (maxY - minY)
                while x < maxX {
                    inhalt += "\(Self.z(x)) \(Self.z(y(maxY))) m \(Self.z(x + (maxY - minY))) \(Self.z(y(minY))) l\n"
                    x += abstand
                }
                inhalt += "S\n"
            }
            inhalt += "Q\n"
        }

        func flaeche(_ x: Double, _ yy: Double, _ w: Double, _ h: Double, _ farbe: UInt32) {
            inhalt += "q \(Self.rgb(farbe)) rg \(Self.z(x)) \(Self.z(y(yy + h))) \(Self.z(w)) \(Self.z(h)) re f Q\n"
        }

        func text(_ x: Double, _ yy: Double, _ text: String, _ groesse: Double, _ fett: Bool, _ farbe: UInt32) {
            guard !text.isEmpty else { return }
            inhalt += "BT \(Self.rgb(farbe)) rg 1 0 0 1 \(Self.z(x)) \(Self.z(y(yy))) Tm"
            for (symbol, bytes) in Self.laeufe(text) {
                inhalt += (symbol ? " /F3 " : fett ? " /F2 " : " /F1 ") + Self.z(groesse) + " Tf ("
                for c in bytes {
                    if c == 0x28 || c == 0x29 || c == 0x5C { inhalt += "\\" + String(UnicodeScalar(c)) }
                    else if c < 32 || c > 126 { inhalt += "\\" + String(format: "%03o", Int(c)) }
                    else { inhalt += String(UnicodeScalar(c)) }
                }
                inhalt += ") Tj"
            }
            inhalt += " ET\n"
        }

        func textBreite(_ text: String, _ groesse: Double, _ fett: Bool) -> Double {
            var summe = 0
            for (symbol, bytes) in Self.laeufe(text) {
                for c in bytes { summe += symbol ? Self.symbolBreite(c) : (fett ? Self.helveticaFett : Self.helvetica)[Int(c)] }
            }
            return Double(summe) * groesse / 1000
        }

        // MARK: Dokument

        /// Das fertige PDF (eine Seite).
        func dokument() -> Data {
            var aus = Data()
            var offsets: [Int] = []
            func schreib(_ s: String) { aus.append(Self.latin1(s)) }
            func objekt(_ koerper: String) { offsets.append(aus.count); schreib("\(offsets.count) 0 obj\n\(koerper)\nendobj\n") }

            schreib("%PDF-1.4\n%âãÏÓ\n")
            let strom = inhalt
            objekt("<< /Type /Catalog /Pages 2 0 R >>")
            objekt("<< /Type /Pages /Kids [3 0 R] /Count 1 >>")
            objekt("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 \(Self.z(breite)) \(Self.z(hoehe))] " +
                   "/Resources << /ProcSet [/PDF /Text] /Font << /F1 5 0 R /F2 6 0 R /F3 7 0 R >> >> /Contents 4 0 R >>")
            objekt("<< /Length \(Self.latin1(strom).count) >>\nstream\n\(strom)\nendstream")
            objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
            objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
            objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Symbol >>")
            objekt("<< /Producer (Jarvis CAD Skill) /Creator (Jarvis Mac OS) >>")
            let xref = aus.count
            var x = "xref\n0 \(offsets.count + 1)\n0000000000 65535 f \n"
            for o in offsets { x += String(format: "%010d", o) + " 00000 n \n" }
            x += "trailer\n<< /Size \(offsets.count + 1) /Root 1 0 R /Info \(offsets.count) 0 R >>\nstartxref\n\(xref)\n%%EOF\n"
            schreib(x)
            return aus
        }

        /// Die Seite wie CadExport.pdf am Handy (A4 quer): Titel, Legende, alle Ansichten mit Maßlinien im Raster, rechts die
        /// Buchstaben-Maßtabelle mit Status, darunter die Annahmen. e ist der Entwurf mit dem Stand der Version (e.mitVersion(v)),
        /// stand der Zeitpunkt der Version als „dd.MM.yyyy, HH:mm Uhr“.
        static func seite(_ e: Entwurf, _ g: Geometrie, _ v: CadVersion, _ stand: String) -> Data {
            let ansichten = Cad.ansichten(g)
            let bw = 842.0, bh = 595.0
            let f = CadPdf(bw, bh)
            f.flaeche(0, 0, bw, bh, ZeichnungMaler.PAPIER)
            f.text(24, 30, "\(e.name) – Version \(v.nr)", 16, true, ZeichnungMaler.KANTE)
            f.text(24, 46, "Maße in mm · Stand \(stand) · " + ZeichnungMaler.LEGENDE, 9, false, ZeichnungMaler.VERDECKT)
            let tabB = 230.0
            let spalten = ansichten.count > 2 ? 2 : max(ansichten.count, 1)
            let zeilen = (ansichten.count + spalten - 1) / spalten
            let zw = (bw - 48 - tabB - 12 - Double(spalten - 1) * 8) / Double(spalten)
            let zh = (bh - 64 - 20 - Double(zeilen - 1) * 8) / Double(max(1, zeilen))
            for (i, a) in ansichten.enumerated() {
                ZeichnungMaler.male(a, e, f, 24 + Double(i % spalten) * (zw + 8), 60 + Double(i / spalten) * (zh + 8), zw, zh, 0.8)
            }
            var y = 72.0
            let x = bw - 24 - tabB
            f.text(x, y, "Maßtabelle (mm)", 11, true, ZeichnungMaler.KANTE)
            let benutzt = e.benutzt
            for m in e.masse where benutzt.contains(m.buchstabe) {
                y += 15
                let wert: String
                switch m.status {
                case .gemessen: wert = mm(m.wert!) + " mm"
                case .geschaetzt: wert = "≈ " + mm(m.schaetzung!) + (m.schaetzart == .vorschlag ? " mm VORSCHLAG" : " mm GESCHÄTZT")
                case .fehlt: wert = "? OFFEN"
                }
                f.text(x, y, "\(m.buchstabe)  \(wert)", 9.5, true, ZeichnungMaler.farbe(m.status))
                y += 11
                f.text(x + 14, y, String(m.name.prefix(42)), 8, false, ZeichnungMaler.VERDECKT)
            }
            if !e.annahmen.isEmpty {
                y += 18; f.text(x, y, "Annahmen", 10, true, ZeichnungMaler.GESCHAETZT)
                for t in e.annahmen.prefix(8) {
                    for zl in zeilenUmbruch(t, 46) { y += 11; if y < bh - 12 { f.text(x, y, zl, 8, false, ZeichnungMaler.GESCHAETZT) } }
                }
            }
            return f.dokument()
        }

        private static func zeilenUmbruch(_ t: String, _ breite: Int) -> [String] {
            var z: [String] = []
            var akt = ""
            for w in t.split(separator: " ", omittingEmptySubsequences: false).map(String.init) {
                let probe = (akt + " " + w).trimmingCharacters(in: .whitespaces)
                if probe.count > breite { z.append(akt); akt = w } else { akt = probe }
            }
            if !akt.isEmpty { z.append(akt) }
            return z
        }

        // MARK: Hilfen

        private func y(_ y: Double) -> Double { hoehe - y }

        private static func z(_ v: Double) -> String {
            guard v.isFinite else { return "0" }
            let s = gerundet(v, 3)
            return s == "-0" ? "0" : s
        }

        private static func rgb(_ farbe: UInt32) -> String {
            "\(z(Double((farbe >> 16) & 0xFF) / 255)) \(z(Double((farbe >> 8) & 0xFF) / 255)) \(z(Double(farbe & 0xFF) / 255))"
        }

        private static func strich(_ s: [Double]?) -> String {
            guard let s, !s.isEmpty else { return "[] 0 d" }
            return "[" + s.map { z($0) }.joined(separator: " ") + "] 0 d"
        }

        private static func latin1(_ s: String) -> Data {
            Data(s.unicodeScalars.map { $0.value <= 0xFF ? UInt8($0.value) : UInt8(ascii: "?") })
        }

        /// Text in Läufe zerlegen: WinAnsi-Bytes (Helvetica) oder Symbol-Bytes (≈ ≤ ≥ …).
        private static func laeufe(_ text: String) -> [(Bool, [UInt8])] {
            var l: [(Bool, [UInt8])] = []
            func dazu(_ symbol: Bool, _ b: UInt8) {
                if l.isEmpty || l[l.count - 1].0 != symbol { l.append((symbol, [])) }
                l[l.count - 1].1.append(b)
            }
            for c in text.unicodeScalars {
                if let w = winAnsi(c) { dazu(false, w) }
                else if let s = symbolCode(c) { dazu(true, s) }
                else { dazu(false, UInt8(ascii: "?")) }
            }
            return l
        }

        private static func winAnsi(_ c: Unicode.Scalar) -> UInt8? {
            let v = c.value
            if v >= 0x20 && v <= 0x7E { return UInt8(v) }
            if v >= 0xA0 && v <= 0xFF { return UInt8(v) }
            if c == "\t" || c == "\n" || c == "\r" { return UInt8(ascii: " ") }
            let tabelle: [Character: UInt8] = [
                "€": 0x80, "‚": 0x82, "ƒ": 0x83, "„": 0x84, "…": 0x85, "†": 0x86, "‡": 0x87, "ˆ": 0x88, "‰": 0x89,
                "Š": 0x8A, "‹": 0x8B, "Œ": 0x8C, "Ž": 0x8E, "‘": 0x91, "’": 0x92, "“": 0x93, "”": 0x94, "•": 0x95,
                "–": 0x96, "—": 0x97, "˜": 0x98, "™": 0x99, "š": 0x9A, "›": 0x9B, "œ": 0x9C, "ž": 0x9E, "Ÿ": 0x9F,
            ]
            return tabelle[Character(c)]
        }

        private static func symbolCode(_ c: Unicode.Scalar) -> UInt8? {
            let tabelle: [Character: UInt8] = [
                "≈": 0xBB, "≤": 0xA3, "≥": 0xB3, "≠": 0xB9, "→": 0xAE, "←": 0xAC, "∅": 0xC6, "−": 0x2D,
                "∞": 0xA5, "√": 0xD6, "Δ": 0x44, "π": 0x70, "μ": 0x6D, "Ω": 0x57, "α": 0x61, "β": 0x62,
            ]
            return tabelle[Character(c)]
        }

        private static func symbolBreite(_ b: UInt8) -> Int {
            switch b {
            case 0xBB, 0xA3, 0xB3, 0xB9, 0x2D, 0xD6, 0x70: return 549
            case 0xAE, 0xAC: return 987
            case 0xC6: return 823
            case 0xA5: return 713
            case 0x44: return 612
            case 0x6D: return 576
            case 0x57: return 768
            case 0x61: return 631
            case 0x62: return 549
            default: return 500
            }
        }

        // Breiten (1/1000 em) der Standardschriften für WinAnsi 0–255 (Adobe-AFM Helvetica, Helvetica-Bold).
        private static let helvetica = tabelle(
            "278 278 355 556 556 889 667 191 333 333 389 584 278 333 278 278 556 556 556 556 556 556 556 556 556 556 278 278 584 584 584 556 " +
            "1015 667 667 722 722 667 611 778 722 278 500 667 556 833 722 778 667 778 722 667 611 722 667 944 667 667 611 278 278 278 469 556 " +
            "333 556 556 500 556 556 278 556 556 222 222 500 222 833 556 556 556 556 333 500 278 556 500 722 500 500 500 334 260 334 584 0 " +
            "556 0 222 556 333 1000 556 556 333 1000 667 333 1000 0 611 0 0 222 222 333 333 350 556 1000 333 1000 500 333 944 0 500 667 " +
            "278 333 556 556 556 556 260 556 333 737 370 556 584 333 737 333 400 584 333 333 333 556 537 278 333 333 365 556 834 834 834 611 " +
            "667 667 667 667 667 667 1000 722 667 667 667 667 278 278 278 278 722 722 778 778 778 778 778 584 778 722 722 722 722 667 667 611 " +
            "556 556 556 556 556 556 889 500 556 556 556 556 278 278 278 278 556 556 556 556 556 556 556 584 611 556 556 556 556 500 556 500")

        private static let helveticaFett = tabelle(
            "278 333 474 556 556 889 722 238 333 333 389 584 278 333 278 278 556 556 556 556 556 556 556 556 556 556 333 333 584 584 584 611 " +
            "975 722 722 722 722 667 611 778 722 278 556 722 611 833 722 778 667 778 722 667 611 722 667 944 667 667 611 333 278 333 584 556 " +
            "333 556 611 556 611 556 333 611 611 278 278 556 278 889 611 611 611 611 389 556 333 611 556 778 556 556 500 389 280 389 584 0 " +
            "556 0 278 556 500 1000 556 556 333 1000 667 333 1000 0 611 0 0 278 278 500 500 350 556 1000 333 1000 556 333 944 0 500 667 " +
            "278 333 556 556 556 556 280 556 333 737 370 556 584 333 737 333 400 584 333 333 333 611 556 278 333 333 365 556 834 834 834 611 " +
            "722 722 722 722 722 722 1000 722 667 667 667 667 278 278 278 278 722 722 778 778 778 778 778 584 778 722 722 722 722 667 667 611 " +
            "556 556 556 556 556 556 889 556 556 556 556 556 278 278 278 278 611 611 611 611 611 611 611 584 611 611 611 611 611 556 611 556")

        /// Tabelle ab Code 32 (224 Werte); 0–31 bekommen die Breite des Leerzeichens.
        private static func tabelle(_ ab32: String) -> [Int] {
            let werte = ab32.split(separator: " ").compactMap { Int($0) }
            precondition(werte.count == 224, "Breitentabelle hat \(werte.count) statt 224 Werte.")
            return [Int](repeating: werte[0], count: 32) + werte
        }
    }
}
