import Foundation

/**
 * Freiform-Rekonstruktion (alles in mm): Sichtkörper aus drei Silhouetten. Port von Freiform.kt.
 * Draufsicht-Umriss (x, y), Seitenkontur z(x) und Frontkontur z(y) werden auf Franks Gesamtmaße L × B × H skaliert;
 * ein Punkt gehört zum Körper, wenn er in allen drei Silhouetten liegt (z ≤ min(seite(x), front(y)), ebener Boden).
 * Der Körper wird als geschlossene Hülle aus Ringen um den Umriss-Schwerpunkt gebaut; der Umriss muss dazu sternförmig sein.
 * Die Bounding-Box ist danach genau L × B × H; Konturen und Rundungen bleiben geschätzt.
 */
extension Cad {
    /// Was an einer Freiform gemessen und was geschätzt ist (Prüfung, Maßtabelle, Übergabe).
    static let FREIFORM_HINWEIS = "Freiform: Nur die Gesamtmaße (Länge, Breite, Höhe) sind gemessen und verbindlich. Umriss, Konturen und Rundungen sind aus den Fotos geschätzt; der Körper folgt den Silhouetten aus Draufsicht, Seiten- und Frontansicht (Übergänge weich gerundet, ebener Boden) und ist auf die gemessenen Gesamtmaße skaliert, keine exakte Rekonstruktion. Verdeckte Teile (Unterseite, Hohlräume) sind nicht abgebildet. Kein STEP, nur 3MF/STL."

    /// Winkelschritte um den Umriss und Ringe nach innen.
    static let FREI_WINKEL = 144
    static let FREI_RINGE = 30

    typealias P2 = SIMD2<Double>

    /// Prüft die Konturen; leere Liste = baubar.
    static func freiformFehler(_ p: Bauplan.Freiform) -> [Befund] {
        var w: [Befund] = []
        if p.umriss.count < 3 { w.append(Befund("Freiform: Der Umriss von oben braucht mindestens drei Punkte.")) }
        if p.seite.count < 2 { w.append(Befund("Freiform: Die Seitenkontur braucht mindestens zwei Punkte.")) }
        if p.front.count < 2 { w.append(Befund("Freiform: Die Frontkontur braucht mindestens zwei Punkte.")) }
        if !w.isEmpty { return w }
        guard let u = umrissNormiert(p.umriss) else { w.append(Befund("Freiform: Der Umriss von oben hat keine Fläche.")); return w }
        if !sternfoermig(u) { w.append(Befund("Freiform: Der Umriss von oben ist zu stark eingebuchtet (nicht von einem Mittelpunkt aus sichtbar). So eine Form lässt sich hier nicht sauber als geschlossener Körper rekonstruieren; bitte ein Foto genau von oben oder eine einfachere Kontur.")) }
        if profil(p.seite) == nil { w.append(Befund("Freiform: Die Seitenkontur ist keine Kurve von links nach rechts mit Höhe über null.")) }
        if profil(p.front) == nil { w.append(Befund("Freiform: Die Frontkontur ist keine Kurve von links nach rechts mit Höhe über null.")) }
        return w
    }

    /// Umriss auf [0,1]² skaliert, gegen den Uhrzeigersinn; nil ohne Fläche.
    static func umrissNormiert(_ roh: [P2]) -> [P2]? {
        var pts: [P2] = []
        for q in roh where pts.isEmpty || abs(pts[pts.count - 1].x - q.x) + abs(pts[pts.count - 1].y - q.y) > 1e-9 { pts.append(q) }
        if pts.count > 2 && abs(pts[0].x - pts[pts.count - 1].x) + abs(pts[0].y - pts[pts.count - 1].y) < 1e-9 { pts.removeLast() }
        if pts.count < 3 { return nil }
        let x0 = pts.map(\.x).min()!, x1 = pts.map(\.x).max()!, y0 = pts.map(\.y).min()!, y1 = pts.map(\.y).max()!
        if x1 - x0 < 1e-9 || y1 - y0 < 1e-9 { return nil }
        var n = pts.map { P2(($0.x - x0) / (x1 - x0), ($0.y - y0) / (y1 - y0)) }
        if flaeche(n) < 0 { n.reverse() }
        return abs(flaeche(n)) < 1e-6 ? nil : n
    }

    private static func flaeche(_ p: [P2]) -> Double {
        var a = 0.0
        for i in p.indices { let q1 = p[i], q2 = p[(i + 1) % p.count]; a += q1.x * q2.y - q2.x * q1.y }
        return a / 2
    }

    private static func schwerpunkt(_ p: [P2]) -> P2 {
        var cx = 0.0, cy = 0.0, a = 0.0
        for i in p.indices {
            let q1 = p[i], q2 = p[(i + 1) % p.count]
            let k = q1.x * q2.y - q2.x * q1.y
            a += k; cx += (q1.x + q2.x) * k; cy += (q1.y + q2.y) * k
        }
        return P2(cx / (3 * a), cy / (3 * a))
    }

    /// Sternförmig um den Schwerpunkt: Die Winkel der Ecken laufen streng in eine Richtung einmal herum.
    static func sternfoermig(_ p: [P2]) -> Bool {
        let c = schwerpunkt(p)
        var summe = 0.0
        for i in p.indices {
            let a = atan2(p[i].y - c.y, p[i].x - c.x), b = atan2(p[(i + 1) % p.count].y - c.y, p[(i + 1) % p.count].x - c.x)
            var d = b - a
            while d <= -Double.pi { d += 2 * Double.pi }
            while d > Double.pi { d -= 2 * Double.pi }
            if d <= 1e-9 { return false }
            summe += d
        }
        return abs(summe - 2 * Double.pi) < 1e-6
    }

    /// Kontur als Funktion: x aufsteigend auf [0,1], Höhe auf Höchstwert 1 skaliert; nil, wenn ungeeignet.
    static func profil(_ roh: [P2]) -> [P2]? {
        // stabil nach x sortiert wie Kotlin sortedBy
        let p = roh.enumerated().sorted { a, b in a.element.x != b.element.x ? a.element.x < b.element.x : a.offset < b.offset }.map(\.element)
        if p.count < 2 { return nil }
        let x0 = p[0].x, x1 = p[p.count - 1].x
        let zMax = p.map(\.y).max()!
        if x1 - x0 < 1e-9 || zMax <= 1e-9 || p.contains(where: { $0.y < 0 }) { return nil }
        return p.map { P2(($0.x - x0) / (x1 - x0), $0.y / zMax) }
    }

    private static func wert(_ prof: [P2], _ t: Double) -> Double {
        if t <= prof[0].x { return prof[0].y }
        for i in 1..<prof.count {
            let a = prof[i - 1], b = prof[i]
            if t <= b.x { return b.x - a.x < 1e-12 ? b.y : a.y + (b.y - a.y) * (t - a.x) / (b.x - a.x) }
        }
        return prof[prof.count - 1].y
    }

    /// Rundungsbreite des weichen Minimums (relativ zur Höhe).
    static let FREI_RUNDUNG = 0.04

    /// Weiches Minimum: höchstens min(a, b), am Übergang sanft gerundet statt mit Knick.
    static func weichMin(_ a: Double, _ b: Double) -> Double {
        let m = min(a, b)
        return m - FREI_RUNDUNG * log(exp((m - a) / FREI_RUNDUNG) + exp((m - b) / FREI_RUNDUNG))
    }

    /// Das fertige Raster der Freiform: Punkte je Ring und Winkel (Ring 0 = Rand), Mittelpunkt, Höhen.
    struct FreiRaster {
        var x: [[Double]]
        var y: [[Double]]
        var z: [[Double]]
        let mx: Double
        let my: Double
        let mz: Double
    }

    static func freiRaster(_ p: Bauplan.Freiform, _ v: [String: Double]) -> FreiRaster {
        let l = v[p.l]!, b = v[p.b]!, h = v[p.h]!
        let u = umrissNormiert(p.umriss)!
        let seite = profil(p.seite)!, front = profil(p.front)!
        let c = schwerpunkt(u)
        let cx = c.x, cy = c.y
        let nW = FREI_WINKEL
        // Randpunkte: Strahl vom Schwerpunkt unter gleichmäßigen Winkeln schneidet den Umriss genau einmal.
        let rand: [P2] = (0..<nW).map { i in
            let t = 2 * Double.pi * Double(i) / Double(nW)
            let dx = cos(t), dy = sin(t)
            var best = Double.greatestFiniteMagnitude
            for k in u.indices {
                let a = u[k], bb = u[(k + 1) % u.count]
                let ex = bb.x - a.x, ey = bb.y - a.y
                let det = dx * (-ey) - dy * (-ex)
                if abs(det) < 1e-14 { continue }
                let rx = a.x - cx, ry = a.y - cy
                let s = (rx * (-ey) - ry * (-ex)) / det
                let q = (dx * ry - dy * rx) / det
                if s > 0 && q >= -1e-9 && q <= 1 + 1e-9 && s < best { best = s }
            }
            return P2(cx + best * dx, cy + best * dy)
        }
        // Die Randpunkte treffen die Ecken nicht genau: auf [0,1]² nachskalieren, damit L × B exakt stimmen.
        let rx0 = rand.map(\.x).min()!, rx1 = rand.map(\.x).max()!, ry0 = rand.map(\.y).min()!, ry1 = rand.map(\.y).max()!
        func nx(_ q: Double) -> Double { (q - rx0) / (rx1 - rx0) }
        func ny(_ q: Double) -> Double { (q - ry0) / (ry1 - ry0) }
        let mxN = nx(cx), myN = ny(cy)
        // Weiches Minimum statt hartem Grat: immer ≤ min(seite, front), bleibt also innerhalb beider Silhouetten (danach wieder auf H skaliert).
        func hoehe(_ xn: Double, _ yn: Double) -> Double { weichMin(wert(seite, xn), wert(front, yn)) }
        let ringe = FREI_RINGE
        var xs = [[Double]](repeating: [Double](repeating: 0, count: nW), count: ringe)
        var ys = xs, zs = xs
        for k in 0..<ringe {
            // Dichter am Rand, wo die Rundung stärker ist.
            let s = cos(Double.pi / 2 * Double(k) / Double(ringe))
            for i in 0..<nW {
                let xn = mxN + s * (nx(rand[i].x) - mxN), yn = myN + s * (ny(rand[i].y) - myN)
                xs[k][i] = xn; ys[k][i] = yn; zs[k][i] = hoehe(xn, yn)
            }
        }
        let mzN = hoehe(mxN, myN)
        let zMax = max(mzN, zs.map { $0.max()! }.max()!)
        for k in 0..<ringe {
            for i in 0..<nW {
                xs[k][i] *= l; ys[k][i] *= b; zs[k][i] = max(MIN_WAND, zs[k][i] / zMax * h)
            }
        }
        return FreiRaster(x: xs, y: ys, z: zs, mx: mxN * l, my: myN * b, mz: max(MIN_WAND, mzN / zMax * h))
    }

    /**
     * Gemittelte Normalen der Deckfläche je Rasterpunkt (Ring k, Winkel i) und am Mittelpunkt: Die Rundungen wirken glatt statt facettiert.
     * Nur für die Darstellung; Geometrie und Export sind unberührt.
     */
    struct FreiNormalen { let n: [[[Double]]]; let mitte: [Double] }

    static func freiNormalen(_ r: FreiRaster) -> FreiNormalen {
        let w = FREI_WINKEL, ringe = r.x.count
        var acc = [[[Double]]](repeating: [[Double]](repeating: [0, 0, 0], count: w), count: ringe)
        var mitte = [0.0, 0.0, 0.0]
        func p(_ k: Int, _ i: Int) -> [Double] { k >= ringe ? [r.mx, r.my, r.mz] : [r.x[k][i % w], r.y[k][i % w], r.z[k][i % w]] }
        func dazu(_ ziel: inout [Double], _ a: [Double], _ b: [Double], _ c: [Double]) {
            let ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2]
            ziel[0] += uy * vz - uz * vy; ziel[1] += uz * vx - ux * vz; ziel[2] += ux * vy - uy * vx
        }
        for i in 0..<w {
            for k in 0..<ringe {
                let j = (i + 1) % w
                let a = p(k, i), b = p(k, i + 1)
                let c = p(k + 1, i + 1), d = p(k + 1, i)
                var n = [0.0, 0.0, 0.0]
                if k < ringe - 1 { dazu(&n, a, b, c); dazu(&n, a, c, d) } else { dazu(&n, a, b, c) }
                for q in 0..<3 { acc[k][i][q] += n[q]; acc[k][j][q] += n[q] }
                if k < ringe - 1 { for q in 0..<3 { acc[k + 1][i][q] += n[q]; acc[k + 1][j][q] += n[q] } } else { for q in 0..<3 { mitte[q] += n[q] } }
            }
        }
        func norm(_ v: [Double]) -> [Double] { let l = max(sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]), 1e-12); return [v[0] / l, v[1] / l, v[2] / l] }
        return FreiNormalen(n: (0..<ringe).map { k in (0..<w).map { i in norm(acc[k][i]) } }, mitte: norm(mitte))
    }

    /// Geschlossene Hülle: Deckfläche aus Ringen, Wand am Rand, ebener Boden. Außenseite gegen den Uhrzeigersinn.
    static func freiNetzDreiecke(_ r: FreiRaster, _ tri: ([Double], [Double], [Double]) -> Void) {
        let n = FREI_WINKEL, ringe = r.x.count
        func o(_ k: Int, _ i: Int) -> [Double] { [r.x[k][i % n], r.y[k][i % n], r.z[k][i % n]] }
        func u(_ k: Int, _ i: Int) -> [Double] { [r.x[k][i % n], r.y[k][i % n], 0.0] }
        let mo = [r.mx, r.my, r.mz], mu = [r.mx, r.my, 0.0]
        for i in 0..<n {
            // Deckfläche: Ring k (außen) zu k+1 (innen), von oben gegen den Uhrzeigersinn.
            for k in 0..<(ringe - 1) {
                tri(o(k, i), o(k, i + 1), o(k + 1, i + 1)); tri(o(k, i), o(k + 1, i + 1), o(k + 1, i))
            }
            tri(o(ringe - 1, i), o(ringe - 1, i + 1), mo)
            // Wand am Rand
            tri(u(0, i), u(0, i + 1), o(0, i + 1)); tri(u(0, i), o(0, i + 1), o(0, i))
            // Boden: von unten gesehen gegen den Uhrzeigersinn
            for k in 0..<(ringe - 1) {
                tri(u(k, i), u(k + 1, i + 1), u(k, i + 1)); tri(u(k, i), u(k + 1, i), u(k + 1, i + 1))
            }
            tri(u(ringe - 1, i), mu, u(ringe - 1, i + 1))
        }
    }

    /// Ansichten der Freiform: Draufsicht (Umriss), Vorder- und Seitenansicht (Silhouette der Oberkante).
    static func freiformAnsichten(_ p: Bauplan.Freiform, _ v: [String: Double]) -> [Ansicht] {
        let r = freiRaster(p, v)
        let l = v[p.l]!, b = v[p.b]!, h = v[p.h]!
        let n = FREI_WINKEL
        let drauf: [Element] = (0..<n).map { i in .strecke(r.x[0][i], r.y[0][i], r.x[0][(i + 1) % n], r.y[0][(i + 1) % n]) }
        func silhouette(_ achse: (Int, Int) -> Double, _ laenge: Double) -> [Element] {
            let teile = 72
            var hoch = [Double](repeating: 0, count: teile + 1)
            for k in r.x.indices {
                for i in 0..<n {
                    let t = min(max(Int(achse(k, i) / laenge * Double(teile)), 0), teile)
                    hoch[t] = max(hoch[t], r.z[k][i])
                }
            }
            // Lücken (kein Rasterpunkt in einem Abschnitt) mit dem Nachbarn füllen
            for t in 1...teile where hoch[t] == 0 { hoch[t] = hoch[t - 1] }
            var liste: [Element] = []
            for t in 0..<teile { liste.append(.strecke(laenge * Double(t) / Double(teile), hoch[t], laenge * Double(t + 1) / Double(teile), hoch[t + 1])) }
            liste.append(.strecke(0, 0, laenge, 0))
            liste.append(.strecke(0, 0, 0, hoch[0])); liste.append(.strecke(laenge, 0, laenge, hoch[teile]))
            return liste
        }
        return [
            Ansicht(titel: "Draufsicht", elemente: drauf, masse: [Bemassung(p.l, 0, 0, l, 0, true, .unten, 0), Bemassung(p.b, l, 0, l, b, false, .rechts, 0)]),
            Ansicht(titel: "Vorderansicht", elemente: silhouette({ k, i in r.x[k][i] }, l), masse: [Bemassung(p.l, 0, 0, l, 0, true, .unten, 0), Bemassung(p.h, l, 0, l, h, false, .rechts, 0)]),
            Ansicht(titel: "Seitenansicht (von rechts)", elemente: silhouette({ k, i in r.y[k][i] }, b), masse: [Bemassung(p.b, 0, 0, b, 0, true, .unten, 0), Bemassung(p.h, b, 0, b, h, false, .rechts, 0)]),
        ]
    }

    /// Volumen einer geschlossenen Hülle (Divergenzsatz), in mm³.
    static func netzVolumen(_ n: Netz) -> Double {
        var v = 0.0
        let p = n.pos
        for t in 0..<n.dreiecke {
            let o = t * 9
            let ax = Double(p[o]), ay = Double(p[o + 1]), az = Double(p[o + 2])
            let bx = Double(p[o + 3]), by = Double(p[o + 4]), bz = Double(p[o + 5])
            let cx = Double(p[o + 6]), cy = Double(p[o + 7]), cz = Double(p[o + 8])
            let s1 = ax * (by * cz - bz * cy)
            let s2 = ay * (bx * cz - bz * cx)
            let s3 = az * (bx * cy - by * cx)
            v += s1 - s2 + s3
        }
        return abs(v) / 6
    }

    private struct EckSchluessel: Hashable, Comparable {
        let x: Int64, y: Int64, z: Int64
        static func < (a: EckSchluessel, b: EckSchluessel) -> Bool { (a.x, a.y, a.z) < (b.x, b.y, b.z) }
    }
    private struct KantenSchluessel: Hashable { let a: EckSchluessel; let b: EckSchluessel }

    /**
     * Linien fürs Drahtmodell (je 6 Werte: Anfang und Ende in mm), vorn wie hinten. Freiform: Rand oben und unten, jeder dritte Ring,
     * jeder sechste Längsschnitt. Sonst die Kanten, an denen sich die Flächen um mehr als 30° knicken (Stufen, Lochränder, Quaderkanten).
     */
    static func drahtlinien(_ g: Geometrie, _ n: Netz) -> [Float] {
        var liste: [Float] = []
        func add(_ a: [Double], _ b: [Double]) { for x in a { liste.append(Float(x)) }; for x in b { liste.append(Float(x)) } }
        if case .freiform(let plan) = g.plan {
            let r = freiRaster(plan, g.werte)
            let w = FREI_WINKEL
            for i in 0..<w {
                let j = (i + 1) % w
                add([r.x[0][i], r.y[0][i], 0], [r.x[0][j], r.y[0][j], 0])
                for k in stride(from: 0, to: r.x.count, by: 3) { add([r.x[k][i], r.y[k][i], r.z[k][i]], [r.x[k][j], r.y[k][j], r.z[k][j]]) }
                if i % 6 == 0 {
                    add([r.x[0][i], r.y[0][i], 0], [r.x[0][i], r.y[0][i], r.z[0][i]])
                    for k in 0..<(r.x.count - 1) { add([r.x[k][i], r.y[k][i], r.z[k][i]], [r.x[k + 1][i], r.y[k + 1][i], r.z[k + 1][i]]) }
                    let k = r.x.count - 1
                    add([r.x[k][i], r.y[k][i], r.z[k][i]], [r.mx, r.my, r.mz])
                }
            }
            return liste
        }
        // Knickkanten aus dem Netz: Kante → Normalen der anliegenden Dreiecke
        let p = n.pos
        // Wie Java Math.round (halb aufwärts)
        func key(_ i: Int) -> EckSchluessel {
            func r(_ f: Float) -> Int64 { Int64((Double(f) * 1e3 + 0.5).rounded(.down)) }
            return EckSchluessel(x: r(p[i]), y: r(p[i + 1]), z: r(p[i + 2]))
        }
        var kanten: [KantenSchluessel: [SIMD3<Float>]] = [:]
        var enden: [KantenSchluessel: (Int, Int)] = [:]
        var reihenfolge: [KantenSchluessel] = []
        for t in 0..<n.dreiecke {
            let o = t * 9
            let ux = p[o + 3] - p[o], uy = p[o + 4] - p[o + 1], uz = p[o + 5] - p[o + 2]
            let vx = p[o + 6] - p[o], vy = p[o + 7] - p[o + 1], vz = p[o + 8] - p[o + 2]
            var nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx
            let l = (nx * nx + ny * ny + nz * nz).squareRoot()
            if !(l > 0) { continue }
            nx /= l; ny /= l; nz /= l
            for k in 0..<3 {
                let a = o + k * 3, c = o + ((k + 1) % 3) * 3
                let ka = key(a), kc = key(c)
                let s = ka < kc ? KantenSchluessel(a: ka, b: kc) : KantenSchluessel(a: kc, b: ka)
                if kanten[s] == nil { kanten[s] = []; enden[s] = (a, c); reihenfolge.append(s) }
                kanten[s]!.append(SIMD3(nx, ny, nz))
            }
        }
        let grenze = Float(cos(30.0 * Double.pi / 180))
        for s in reihenfolge {
            let normalen = kanten[s]!
            let knick = normalen.count != 2 || simd_dot3(normalen[0], normalen[1]) < grenze
            if knick { let (a, c) = enden[s]!; for q in 0..<3 { liste.append(p[a + q]) }; for q in 0..<3 { liste.append(p[c + q]) } }
        }
        return liste
    }

    private static func simd_dot3(_ a: SIMD3<Float>, _ b: SIMD3<Float>) -> Float { a.x * b.x + a.y * b.y + a.z * b.z }
}
