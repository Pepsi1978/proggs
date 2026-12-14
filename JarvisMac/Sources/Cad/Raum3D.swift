import Foundation

/**
 * Blick auf das 3D-Modell: Drehung, Zoom, Projektion auf den Bildschirm, Strahl für die Auswahl und Maßlinien im Raum. Port von Raum3D.kt.
 * Alle Plattformen rechnen mit genau diesen Formeln, damit Bild, Maßanzeige und Klicken übereinstimmen.
 *
 * Drehung R = Rx(nick) · Ry(gier) · Zhoch: Zhoch stellt die Teilachse z nach oben (Bildschirm-y), gier dreht um die Hochachse
 * des Teils, nick kippt um die waagrechte Bildschirmachse. Beide Winkel laufen frei über 360° (kein Anschlag am Pol).
 */
extension Cad {
    enum Raum3D {
        /// Senkrechter Öffnungswinkel der Kamera in Grad.
        static let SICHTWINKEL = 35.0
        static let NAH = 0.05
        static let FERN = 50.0
        static let GIER_START = -35.0
        static let NICK_START = 25.0
        static let ABSTAND_START = 2.6
        static let ABSTAND_MIN = 1.2
        static let ABSTAND_MAX = 8.0
        /// Grad je Pixel beim Ziehen.
        static let ZUG = 0.45
        /// Grad je Pfeiltaste bzw. Steuerkreuz-Druck.
        static let SCHRITT = 15.0
        /// Faktor je Zoom-Schritt (Plus/Minus, Mausrad).
        static let ZOOM_SCHRITT = 1.2

        /// Winkel auf 0 … 360 Grad.
        static func winkel(_ w: Double) -> Double { (w.truncatingRemainder(dividingBy: 360.0) + 360.0).truncatingRemainder(dividingBy: 360.0) }

        /// Steht das Teil kopfüber, läuft die waagrechte Drehung sonst spiegelverkehrt: Vorzeichen für gier (beim Gestenbeginn festhalten).
        static func gierRichtung(_ nick: Double) -> Double { cos(nick * Double.pi / 180) < 0 ? -1.0 : 1.0 }

        static func abstand(_ a: Double) -> Double { min(max(a, ABSTAND_MIN), ABSTAND_MAX) }

        /**
         * Zoomen um [faktor] (> 1 = näher). Liegt der bisherige Abstand außerhalb der üblichen Grenzen (nach 1:1), gilt er selbst als Grenze:
         * Der Blick springt nie, er kann nur zurück in den üblichen Bereich.
         */
        static func zoomen(_ alt: Double, _ faktor: Double) -> Double {
            min(max(alt / faktor, min(ABSTAND_MIN, alt)), max(ABSTAND_MAX, alt))
        }

        /**
         * Öffnungswinkel im Maßstab 1:1: sehr eng (fast parallele Projektion), damit Vorder- und Rückseite eines Teils nahezu gleich groß
         * erscheinen und 1:1 nicht nur in der Mittelebene stimmt (bei 3° weicht ein 30 mm hohes Teil oben um unter 2 % ab).
         */
        static let SICHTWINKEL_EINS = 3.0

        /// Gleich große Darstellung beim Verlassen von 1:1: Abstand mit normalem Öffnungswinkel.
        static func abstandNachEinsZuEins(_ a: Double) -> Double { a * tan(SICHTWINKEL_EINS * Double.pi / 360) / tan(SICHTWINKEL * Double.pi / 360) }

        /// Nahebene: im engen 1:1-Winkel dicht vor das Teil (Einheitsgröße, Halbdiagonale < 0,9), sonst fest. Gute Tiefenauflösung.
        static func nah(_ abstand: Double, _ sichtwinkel: Double) -> Double { sichtwinkel < SICHTWINKEL ? max(NAH, abstand - 1.5) : NAH }
        /// Fernebene: wandert mit, damit auch weit entfernte (sehr kleine) Teile nie abgeschnitten werden.
        static func fern(_ abstand: Double) -> Double { max(FERN, abstand + 2) }

        /// Normierung des Modells auf Einheitsgröße (1 / größte Kantenlänge der Netz-Grenzen).
        static func massstab(_ grenzen: [Float]) -> Double {
            // Wie am Handy erst in Float abziehen, dann nach Double.
            let groesst: Float = max(max(grenzen[3] - grenzen[0], grenzen[4] - grenzen[1]), grenzen[5] - grenzen[2])
            return 1.0 / max(Double(groesst), 1e-3)
        }

        /**
         * Maßstab 1:1: Kameraabstand, bei dem 1 mm in der Ebene durch die Modellmitte [pxProMm] Bildpunkte groß ist.
         * Nicht begrenzt: Ist das Teil größer als die Anzeige, ragt es hinaus (Ausschnitt), statt verkleinert zu werden.
         * Nur Anzeige: Export und Geometrie bleiben unberührt.
         */
        static func abstandEinsZuEins(_ grenzen: [Float], _ hoehePx: Double, _ pxProMm: Double) -> Double {
            let f = 1.0 / tan(SICHTWINKEL_EINS * Double.pi / 360)
            return max(NAH * 4, hoehePx / 2 * f * massstab(grenzen) / pxProMm)
        }

        /// Liegen alle Ecken der Netz-Grenzen im Bild? (Sonst zeigt 1:1 nur einen Ausschnitt.)
        static func passtGanz(_ abb: Abbildung, _ g: [Float]) -> Bool {
            for i in 0...7 {
                guard let p = abb.bild(Double(i & 1 == 0 ? g[0] : g[3]), Double(i & 2 == 0 ? g[1] : g[4]), Double(i & 4 == 0 ? g[2] : g[5])) else { return false }
                if p[0] < 0 || p[1] < 0 || p[0] > abb.breite || p[1] > abb.hoehe { return false }
            }
            return true
        }

        /// 3×3-Drehmatrix zeilenweise.
        static func drehung(_ gier: Double, _ nick: Double) -> [Double] {
            let g = gier * Double.pi / 180, n = nick * Double.pi / 180
            let cg = cos(g), sg = sin(g), cn = cos(n), sn = sin(n)
            // Ry(g) · Zhoch, Zhoch: (x, y, z) → (x, z, -y)
            let a: [Double] = [
                cg, -sg, 0.0,
                0.0, 0.0, 1.0,
                -sg, -cg, 0.0,
            ]
            // Rx(n) · a
            let z1: [Double] = [a[0], a[1], a[2]]
            let z2: [Double] = [cn * a[3] - sn * a[6], cn * a[4] - sn * a[7], cn * a[5] - sn * a[8]]
            let z3: [Double] = [sn * a[3] + cn * a[6], sn * a[4] + cn * a[7], sn * a[5] + cn * a[8]]
            return z1 + z2 + z3
        }
    }

    /**
     * Abbildung für einen Blick: Modell (mm) → Sichtraum (Einheitsgröße, Kamera bei z = abstand) → Bildpunkte (x nach rechts, y nach unten).
     * [grenzen] = Netz-Grenzen (minX, minY, minZ, maxX, maxY, maxZ).
     */
    struct Abbildung {
        let gier: Double
        let nick: Double
        let abstand: Double
        let breite: Double
        let hoehe: Double
        let sichtwinkel: Double
        let mitte: [Double]
        let massstab: Double
        let r: [Double]
        private let f: Double
        private let seiten: Double

        init(_ grenzen: [Float], _ gier: Double, _ nick: Double, _ abstand: Double, _ breite: Double, _ hoehe: Double,
             _ sichtwinkel: Double = Raum3D.SICHTWINKEL) {
            self.gier = gier; self.nick = nick; self.abstand = abstand; self.breite = breite; self.hoehe = hoehe; self.sichtwinkel = sichtwinkel
            // Wie am Handy erst in Float addieren bzw. abziehen, dann nach Double.
            mitte = [Double(grenzen[0] + grenzen[3]) / 2.0, Double(grenzen[1] + grenzen[4]) / 2.0, Double(grenzen[2] + grenzen[5]) / 2.0]
            massstab = Raum3D.massstab(grenzen)
            r = Raum3D.drehung(gier, nick)
            f = 1.0 / tan(sichtwinkel * Double.pi / 360)
            seiten = hoehe > 0 ? breite / hoehe : 1.0
        }

        /// Punkt im Sichtraum (vor der Kamera-Verschiebung).
        func sicht(_ x: Double, _ y: Double, _ z: Double) -> [Double] {
            let a = (x - mitte[0]) * massstab, b = (y - mitte[1]) * massstab, c = (z - mitte[2]) * massstab
            return [r[0] * a + r[1] * b + r[2] * c, r[3] * a + r[4] * b + r[5] * c, r[6] * a + r[7] * b + r[8] * c]
        }

        /// Bildpunkt in Pixeln; nil, wenn der Punkt hinter der Kamera liegt.
        func bild(_ x: Double, _ y: Double, _ z: Double) -> [Double]? {
            let s = sicht(x, y, z)
            let tiefe = abstand - s[2]
            if tiefe < Raum3D.nah(abstand, sichtwinkel) { return nil }
            let nx = f / seiten * s[0] / tiefe, ny = f * s[1] / tiefe
            return [(nx + 1) / 2 * breite, (1 - ny) / 2 * hoehe]
        }

        /// Sehstrahl durch einen Bildpunkt im Modellraum (mm): Ursprung und Richtung.
        func strahl(_ px: Double, _ py: Double) -> ([Double], [Double]) {
            let nx = px / breite * 2 - 1, ny = 1 - py / hoehe * 2
            let d = [nx * seiten / f, ny / f, -1.0]
            let o = [0.0, 0.0, abstand]
            // Rücktransformation: R ist orthonormal, also R^T
            func zurueck(_ v: [Double]) -> [Double] {
                [r[0] * v[0] + r[3] * v[1] + r[6] * v[2], r[1] * v[0] + r[4] * v[1] + r[7] * v[2], r[2] * v[0] + r[5] * v[1] + r[8] * v[2]]
            }
            let oz = zurueck(o), dz = zurueck(d)
            let om = [oz[0] / massstab + mitte[0], oz[1] / massstab + mitte[1], oz[2] / massstab + mitte[2]]
            let dm = [dz[0] / massstab, dz[1] / massstab, dz[2] / massstab]
            return (om, dm)
        }

        /// Modellmatrix (spaltenweise 4×4, wie OpenGL): Sichtraum = R · s · (p − mitte).
        func glModell() -> [Float] {
            let s = massstab
            let t = (0..<3).map { i in -(r[i * 3] * mitte[0] + r[i * 3 + 1] * mitte[1] + r[i * 3 + 2] * mitte[2]) * s }
            return [
                Float(r[0] * s), Float(r[3] * s), Float(r[6] * s), 0,
                Float(r[1] * s), Float(r[4] * s), Float(r[7] * s), 0,
                Float(r[2] * s), Float(r[5] * s), Float(r[8] * s), 0,
                Float(t[0]), Float(t[1]), Float(t[2]), 1,
            ]
        }
    }

    /**
     * Welches Merkmal liegt unter dem Bildpunkt? Zuerst das vorderste Dreieck mit Merkmal; trifft der Strahl gar nichts (Blick durch ein Loch),
     * die nächste Öffnungsscheibe; sonst das Merkmal, dessen Mittelpunkt höchstens [toleranz] Pixel entfernt liegt. -1 = keins.
     */
    static func treffer(_ netz: Netz, _ merkmale: [Merkmal], _ abb: Abbildung, _ px: Double, _ py: Double, _ toleranz: Double) -> Int {
        let (o, d) = abb.strahl(px, py)
        var best = Double.greatestFiniteMagnitude
        var bestId = -1
        let p = netz.pos
        for t in 0..<netz.dreiecke {
            let i = t * 9
            if let tt = dreieckStrahl(o, d, Double(p[i]), Double(p[i + 1]), Double(p[i + 2]), Double(p[i + 3]), Double(p[i + 4]), Double(p[i + 5]),
                                      Double(p[i + 6]), Double(p[i + 7]), Double(p[i + 8])), tt < best {
                best = tt; bestId = t < netz.merkmal.count ? netz.merkmal[t] : -1
            }
        }
        if bestId >= 0 { return bestId }
        // Blick durch eine Öffnung: Scheiben nur, wenn der Strahl gar nichts trifft.
        var bestS = Double.greatestFiniteMagnitude
        for m in merkmale where best == Double.greatestFiniteMagnitude {
            for s in m.scheiben where abs(d[2]) > 1e-12 {
                let t = (s.z - o[2]) / d[2]
                if t > 0 && t < bestS && hypot(o[0] + t * d[0] - s.x, o[1] + t * d[1] - s.y) <= s.r { bestS = t; bestId = m.id }
            }
        }
        if bestId >= 0 { return bestId }
        // Knapp daneben (etwa auf die Fläche neben einem kleinen Loch): das nächste Merkmal innerhalb der Toleranz.
        var bestA = toleranz
        for m in merkmale {
            guard let a = m.anker, let b = abb.bild(a[0], a[1], a[2]) else { continue }
            let dist = hypot(b[0] - px, b[1] - py)
            if dist <= bestA { bestA = dist; bestId = m.id }
        }
        return bestId
    }

    /// Möller–Trumbore, beidseitig; Abstand t entlang des Strahls oder nil.
    private static func dreieckStrahl(_ o: [Double], _ d: [Double], _ ax: Double, _ ay: Double, _ az: Double, _ bx: Double, _ by: Double, _ bz: Double,
                                      _ cx: Double, _ cy: Double, _ cz: Double) -> Double? {
        let e1x = bx - ax, e1y = by - ay, e1z = bz - az
        let e2x = cx - ax, e2y = cy - ay, e2z = cz - az
        let px = d[1] * e2z - d[2] * e2y, py = d[2] * e2x - d[0] * e2z, pz = d[0] * e2y - d[1] * e2x
        let det = e1x * px + e1y * py + e1z * pz
        if abs(det) < 1e-14 { return nil }
        let inv = 1 / det
        let tx = o[0] - ax, ty = o[1] - ay, tz = o[2] - az
        let u = (tx * px + ty * py + tz * pz) * inv
        if u < 0 || u > 1 { return nil }
        let qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x
        let v = (d[0] * qx + d[1] * qy + d[2] * qz) * inv
        if v < 0 || u + v > 1 { return nil }
        let t = (e2x * qx + e2y * qy + e2z * qz) * inv
        return t > 1e-9 ? t : nil
    }

    /// Eine Maßlinie im Raum (mm) mit dem Buchstaben des Maßes.
    struct Masslinie3D { let buchstabe: String; let a: [Double]; let b: [Double]; let durchmesser: Bool }

    /**
     * Die Maßlinien der technischen Ansichten, in den Raum gelegt (jeder Buchstabe einmal): Sie liegen direkt auf den gemessenen Kanten.
     * Drehteil: Vorder- und Schnittansicht (x, y) → (x, 0, y), Draufsicht (x, y) → (x, y, Höhe). Platte: Draufsicht → (x, y, Höhe),
     * Vorderansicht (x, y) → (x, 0, y), Seitenansicht (x, y) → (Länge, x, y).
     */
    static func masslinien3D(_ g: Geometrie) -> [Masslinie3D] {
        let ans = ansichten(g)
        let abbildungen: [(Double, Double) -> [Double]]
        switch g.plan {
        case .drehteil(let p):
            let h = p.stufen.reduce(0.0) { $0 + g.werte[$1.h]! }
            abbildungen = ans.map { a in a.titel == "Draufsicht" ? { x, y in [x, y, h] } : { x, y in [x, 0, y] } }
        case .platte(let p):
            let l = g.werte[p.l]!, h = g.werte[p.h]!
            abbildungen = [{ x, y in [x, y, h] }, { x, y in [x, 0, y] }, { x, y in [l, x, y] }]
        case .freiform(let p):
            // Länge und Breite am Boden, Höhe an der Ecke vorn rechts (die Freiform berührt die Box nur stellenweise).
            let l = g.werte[p.l]!
            abbildungen = [{ x, y in [x, y, 0] }, { x, y in [x, 0, y] }, { x, y in [l, x, y] }]
        }
        var gesehen = Set<String>()
        var liste: [Masslinie3D] = []
        for (i, a) in ans.enumerated() {
            guard i < abbildungen.count else { continue }
            let zu = abbildungen[i]
            for m in a.masse {
                if !gesehen.insert(m.buchstabe).inserted { continue }
                // Waagrecht misst den x-Abstand, senkrecht den y-Abstand: die Linie liegt auf Höhe bzw. Lage des zweiten Punkts.
                let p1 = m.waagrecht ? zu(m.x1, m.y2) : zu(m.x2, m.y1)
                let p2 = zu(m.x2, m.y2)
                liste.append(Masslinie3D(buchstabe: m.buchstabe, a: p1, b: p2, durchmesser: m.durchmesser))
            }
        }
        return liste
    }

    /// Beschriftung einer Maßlinie: nur echte Werte als Zahl; Schätzungen mit ≈, fehlende Werte als „?“ (nie der Platzhalter).
    struct MassText { let text: String; let status: MassStatus }

    static func massText(_ e: Entwurf, _ l: Masslinie3D) -> MassText {
        let m = e.mass(l.buchstabe)
        let ø = l.durchmesser ? "Ø" : ""
        switch m?.status {
        case .gemessen: return MassText(text: "\(l.buchstabe) \(ø)\(mm(m!.wert!))", status: .gemessen)
        case .geschaetzt: return MassText(text: "\(l.buchstabe) ≈\(ø)\(mm(m!.schaetzung!))", status: .geschaetzt)
        default: return MassText(text: "\(l.buchstabe) ?", status: .fehlt)
        }
    }
}
