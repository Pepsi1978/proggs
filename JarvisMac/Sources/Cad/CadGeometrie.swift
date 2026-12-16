import Foundation

/**
 * Geometrie aus dem Bauplan: Prüfung auf Widersprüche, Drehprofil, Dreiecksnetz und die Bemaßungen der technischen Ansichten.
 * Alles in mm. Port von CadGeometrie.kt; Formeln und Texte gleich.
 */
extension Cad {
    static let EPS = 1e-6

    /// Eine Zahl mit ihrem Rechenweg aus den Maßbuchstaben (für die parametrische OpenSCAD-Quelle).
    struct W {
        let v: Double
        let s: String
        static func + (a: W, o: W) -> W { o.s == "0" ? a : a.s == "0" ? o : W(v: a.v + o.v, s: "\(a.s) + \(o.s)") }
        static func - (a: W, o: W) -> W { o.s == "0" ? a : W(v: a.v - o.v, s: "\(a.klammer()) - \(o.klammer())") }
        func halb() -> W { W(v: v / 2, s: "\(klammer()) / 2") }
        func klammer() -> String { s.contains(" ") ? "(\(s))" : s }
        static let NULL = W(v: 0, s: "0")
    }

    struct Befund {
        let text: String
        var buchstaben: [String] = []
        init(_ text: String, _ buchstaben: [String] = []) { self.text = text; self.buchstaben = buchstaben }
    }

    /// Ergebnis der Prüfung: [widersprueche] verhindern Modell und Export, [fehlend] sind Maße ohne Mess- oder Schätzwert.
    struct Pruefung {
        let widersprueche: [Befund]
        let fehlend: [String]
        let ungemessen: [String]
        var baubar: Bool { widersprueche.isEmpty && fehlend.isEmpty }
        var exportbereit: Bool { baubar && ungemessen.isEmpty }
    }

    static func pruefen(_ e: Entwurf) -> Pruefung {
        guard let plan = e.bauplan else { return Pruefung(widersprueche: [], fehlend: [], ungemessen: []) }
        let benutzt = plan.buchstaben()
        let fehlend = benutzt.filter { e.mass($0)?.wirksam == nil }
        let ungemessen = benutzt.filter { e.mass($0)?.wert == nil }
        var w: [Befund] = []
        for b in benutzt where e.mass(b) == nil { w.append(Befund("Der Bauplan nutzt \(b), aber es gibt kein Maß \(b).", [b])) }
        w += formFehler(plan)
        if w.isEmpty {
            // Widersprüche, an denen ein Platzhalter beteiligt ist, sind keine: Dort fehlt nur der Wert.
            w += widersprueche(plan, vorschauWerte(e)).filter { b in !b.buchstaben.contains { fehlend.contains($0) } }
        }
        return Pruefung(widersprueche: w, fehlend: fehlend, ungemessen: ungemessen)
    }

    /// Mindestwandstärke in mm: dünner lässt sich nichts drucken, und eine Wand der Stärke null ergäbe eine kaputte Hülle.
    static let MIN_WAND = 0.4

    /// Platzhalter im falschen Feld oder leere Verweise: Der Bauplan ist dann nicht baubar.
    static func formFehler(_ plan: Bauplan) -> [Befund] {
        var w: [Befund] = []
        func buchstabe(_ r: String, _ feld: String) {
            if r.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || r == MITTE || r == DURCH { w.append(Befund("Bauplan: \(feld) braucht einen Maßbuchstaben, nicht „\(r)“.")) }
        }
        switch plan {
        case .drehteil(let p):
            if p.stufen.isEmpty { w.append(Befund("Das Drehteil hat keine Außenstufe.")) }
            for s in p.stufen { buchstabe(s.d, "Außendurchmesser"); buchstabe(s.h, "Stufenhöhe") }
            for (i, b) in p.bohrungUnten.enumerated() {
                buchstabe(b.d, "Bohrungsdurchmesser")
                if b.t == DURCH { if i != p.bohrungUnten.count - 1 { w.append(Befund("„durch“ geht nur als letzte Bohrung von unten.")) } } else { buchstabe(b.t, "Bohrungstiefe") }
            }
            for b in p.bohrungOben {
                buchstabe(b.d, "Bohrungsdurchmesser")
                if b.t == DURCH { w.append(Befund("„durch“ geht nur als letzte Bohrung von unten.")) } else { buchstabe(b.t, "Bohrungstiefe") }
            }
        case .freiform(let p):
            buchstabe(p.l, "Länge"); buchstabe(p.b, "Breite"); buchstabe(p.h, "Höhe")
            if w.isEmpty { w += freiformFehler(p) }
        case .platte(let p):
            buchstabe(p.l, "Länge"); buchstabe(p.b, "Breite"); buchstabe(p.h, "Höhe")
            for lo in p.loecher {
                buchstabe(lo.d, "Lochdurchmesser")
                if lo.x != MITTE { buchstabe(lo.x, "Lochlage x") }
                if lo.y != MITTE { buchstabe(lo.y, "Lochlage y") }
            }
        }
        return w
    }

    /// Platzhalter für Maße ohne Mess- und Schätzwert: Die Zeichnung zeigt dann schematisch, wo gemessen wird.
    static let PLATZHALTER = 10.0

    /// Werte für Vorschau und Zeichnung: gemessen, sonst geschätzt, sonst [PLATZHALTER].
    static func vorschauWerte(_ e: Entwurf) -> [String: Double] {
        var w = e.werte
        for b in e.bauplan?.buchstaben() ?? [] where w[b] == nil { w[b] = PLATZHALTER }
        return w
    }

    /// Bauplan und Werte, aus denen sich widerspruchsfrei Geometrie bauen lässt.
    struct Geometrie {
        let plan: Bauplan
        let werte: [String: Double]
    }

    static func geometrie(_ e: Entwurf) -> Geometrie? {
        guard let plan = e.bauplan else { return nil }
        if plan.buchstaben().contains(where: { e.mass($0) == nil }) || !formFehler(plan).isEmpty { return nil }
        let werte = vorschauWerte(e)
        if widersprueche(plan, werte).isEmpty { return Geometrie(plan: plan, werte: werte) }
        // Passt der feste Platzhalter nicht zu den bekannten Maßen (Bohrung größer als ein kleines Teil), andere Größen versuchen.
        let fehlend = plan.buchstaben().filter { e.mass($0)?.wirksam == nil }
        if fehlend.isEmpty { return nil }
        let bekannt = e.werte.values.filter { $0 > 0 }.sorted()
        let basis = bekannt.isEmpty ? PLATZHALTER : bekannt[bekannt.count / 2]
        for faktor in [0.5, 0.25, 1.0, 0.1, 2.0, 0.05, 4.0] {
            var versuch = e.werte
            for b in fehlend { versuch[b] = basis * faktor }
            if widersprueche(plan, versuch).isEmpty { return Geometrie(plan: plan, werte: versuch) }
        }
        return nil
    }

    static func widersprueche(_ plan: Bauplan, _ v: [String: Double]) -> [Befund] {
        var w = formFehler(plan)
        if !w.isEmpty { return w }
        for b in plan.buchstaben() where v[b] == nil { w.append(Befund("Für \(b) fehlt ein Wert.", [b])) }
        for b in plan.buchstaben() { if let x = v[b], x <= 0 { w.append(Befund("Maß \(b) muss größer als 0 mm sein.", [b])) } }
        if !w.isEmpty { return w }
        switch plan {
        case .drehteil(let p): pruefeDrehteil(p, v, &w)
        case .platte(let p): pruefePlatte(p, v, &w)
        case .freiform(let p):
            if (v[p.h] ?? 0) < MIN_WAND { w.append(Befund("Die Höhe \(p.h) muss mindestens \(mm(MIN_WAND)) mm sein.", [p.h])) }
        }
        return w
    }

    /// Wie Kotlin `runningFold(0.0) { z, s -> z + … }`.
    static func laufend<T>(_ l: [T], _ wert: (T) -> Double) -> [Double] {
        var r = [0.0]
        for x in l { r.append(r[r.count - 1] + wert(x)) }
        return r
    }

    private static func pruefeDrehteil(_ p: Bauplan.Drehteil, _ v: [String: Double], _ w: inout [Befund]) {
        if p.stufen.isEmpty { w.append(Befund("Das Drehteil hat keine Außenstufe.")); return }
        let gesamt = p.stufen.reduce(0.0) { $0 + (v[$1.h] ?? 0) }
        let stufenGrenzen = laufend(p.stufen) { v[$0.h] ?? 0 }
        func aussenMin(_ z1: Double, _ z2: Double) -> (Double, String) {
            var best = (Double.greatestFiniteMagnitude, "")
            for (i, s) in p.stufen.enumerated() {
                let a = stufenGrenzen[i], b = stufenGrenzen[i + 1]
                if b > z1 + EPS && a < z2 - EPS { let r = (v[s.d] ?? 0) / 2; if r < best.0 { best = (r, s.d) } }
            }
            return best
        }
        // „durch“ von unten reicht bis zur Bohrung von oben (Durchgang mit Senkung), sonst bis ganz oben.
        let tiefeOben = p.bohrungOben.reduce(0.0) { $0 + (v[$1.t] ?? 0) }
        var befunde: [Befund] = []
        func bohrungen(_ liste: [Bohrung], _ vonUnten: Bool) -> Double {
            var tiefe = 0.0
            for b in liste {
                let t = b.t == DURCH ? gesamt - tiefeOben - tiefe : v[b.t] ?? 0
                let z1 = vonUnten ? tiefe : gesamt - tiefe - t
                let z2 = vonUnten ? tiefe + t : gesamt - tiefe
                let r = (v[b.d] ?? 0) / 2
                let (ra, buchstabe) = aussenMin(max(0, z1), min(gesamt, z2))
                if r > ra - MIN_WAND + EPS {
                    befunde.append(Befund("Bohrung \(b.d) (Ø \(mm(2 * r))) lässt zum Außenmaß \(buchstabe) (Ø \(mm(2 * ra))) keine Wand von mindestens \(mm(MIN_WAND)) mm.", [b.d, buchstabe]))
                }
                if b.t == DURCH && t <= EPS {
                    befunde.append(Befund("Die Bohrung von oben ist schon so tief wie das Teil; „durch“ von unten hat keine Länge mehr.", p.bohrungOben.map { $0.t } + p.stufen.map { $0.h }))
                }
                tiefe += t
            }
            return tiefe
        }
        let unten = bohrungen(p.bohrungUnten, true)
        let oben = bohrungen(p.bohrungOben, false)
        w += befunde
        if unten > gesamt + EPS {
            w.append(Befund("Die Bohrung von unten (\(mm(unten)) mm) ist tiefer als das Teil hoch ist (\(mm(gesamt)) mm).",
                            p.bohrungUnten.map { $0.t }.filter { $0 != DURCH } + p.stufen.map { $0.h }))
        }
        if oben > gesamt + EPS {
            w.append(Befund("Die Bohrung von oben (\(mm(oben)) mm) ist tiefer als das Teil hoch ist (\(mm(gesamt)) mm).",
                            p.bohrungOben.map { $0.t } + p.stufen.map { $0.h }))
        }
        if unten <= gesamt + EPS && oben <= gesamt + EPS && unten + oben > gesamt + EPS {
            w.append(Befund("Bohrungen von unten (\(mm(unten)) mm) und oben (\(mm(oben)) mm) sind zusammen tiefer als die Höhe (\(mm(gesamt)) mm). Gehen sie ineinander über, die Tiefen so angeben, dass sie zusammen genau die Höhe ergeben.",
                            (p.bohrungUnten + p.bohrungOben).map { $0.t }.filter { $0 != DURCH } + p.stufen.map { $0.h }))
        }
    }

    private static func pruefePlatte(_ p: Bauplan.Platte, _ v: [String: Double], _ w: inout [Befund]) {
        guard let l = v[p.l], let b = v[p.b] else { return }
        let loecher: [(Loch, (Double, Double), Double)] = p.loecher.compactMap { lo in lochMitte(lo, l, b, v).map { (lo, $0, (v[lo.d] ?? 0) / 2) } }
        for (lo, m, r) in loecher {
            if m.0 - r < MIN_WAND - EPS || m.0 + r > l - MIN_WAND + EPS || m.1 - r < MIN_WAND - EPS || m.1 + r > b - MIN_WAND + EPS {
                let bs = [lo.d, lo.x != MITTE ? lo.x : nil, lo.y != MITTE ? lo.y : nil, p.l, p.b].compactMap { $0 }
                w.append(Befund("Loch \(lo.d) (Ø \(mm(2 * r))) lässt mit dieser Lage keinen Rand von mindestens \(mm(MIN_WAND)) mm.", bs))
            }
        }
        for i in loecher.indices {
            for j in (i + 1)..<max(i + 1, loecher.count) {
                let (a, ma, ra) = loecher[i]; let (c, mc, rc) = loecher[j]
                if hypot(ma.0 - mc.0, ma.1 - mc.1) < ra + rc + MIN_WAND - EPS {
                    w.append(Befund("Die Löcher \(a.d) und \(c.d) überschneiden sich oder lassen weniger als \(mm(MIN_WAND)) mm Steg.", [a.d, a.x, a.y, c.d, c.x, c.y].filter { $0 != MITTE }))
                }
            }
        }
    }

    static func lochMitte(_ lo: Loch, _ l: Double, _ b: Double, _ v: [String: Double]) -> (Double, Double)? {
        let x: Double
        if lo.x == MITTE { x = l / 2 } else { guard let vx = v[lo.x] else { return nil }; x = vx }
        let y: Double
        if lo.y == MITTE { y = b / 2 } else { guard let vy = v[lo.y] else { return nil }; y = vy }
        return (x, y)
    }

    // MARK: - Drehprofil

    struct PP { let r: W; let z: W }

    /// Eine Kante des Halbschnitts (r ≥ 0, z nach oben); [aussen] = Außenkontur samt Boden und Deckel, sonst Bohrung.
    struct ProfilSeg {
        let a: PP
        let b: PP
        let aussen: Bool
        var achse: Bool { a.r.v < EPS && b.r.v < EPS }
        var senkrecht: Bool { abs(a.r.v - b.r.v) < EPS }
    }

    /// Geschlossenes Halbschnitt-Profil gegen den Uhrzeigersinn (Material links), nur achsparallele Kanten.
    static func drehprofil(_ p: Bauplan.Drehteil, _ v: [String: Double]) -> [ProfilSeg] {
        func w(_ b: String) -> W { W(v: v[b]!, s: b) }
        let radien = p.stufen.map { w($0.d).halb() }
        var grenzen = [W.NULL]
        for s in p.stufen { grenzen.append(grenzen[grenzen.count - 1] + w(s.h)) }
        let hoehe = grenzen[grenzen.count - 1]
        var t = W.NULL
        var oben: [(W, W)] = []
        for b in p.bohrungOben { t = t + w(b.t); oben.append((w(b.d).halb(), t)) }
        let obenGesamt = t
        t = W.NULL
        // „durch“ von unten endet an der Bohrung von oben (bzw. oben am Teil).
        var unten: [(W, W)] = []
        for b in p.bohrungUnten { t = b.t == DURCH ? hoehe - obenGesamt : t + w(b.t); unten.append((w(b.d).halb(), t)) }
        let tiefeUnten = unten.last?.1 ?? W.NULL
        let tiefeOben = oben.last?.1 ?? W.NULL
        let verbunden = tiefeUnten.v + tiefeOben.v >= hoehe.v - EPS

        var pkt: [(PP, Bool)] = [] // Punkt + Art der Kante, die dort beginnt
        func add(_ r: W, _ z: W, _ aussen: Bool) { pkt.append((PP(r: r, z: z), aussen)) }
        let rStart = unten.first?.0 ?? (verbunden ? oben[oben.count - 1].0 : W.NULL)
        add(rStart, W.NULL, true)
        for (i, r) in radien.enumerated() {
            add(r, grenzen[i], true)
            add(r, grenzen[i + 1], true)
        }
        // Deckel: von außen nach innen bis zur oberen Bohrung bzw. Achse; danach innen
        let rDeckel = oben.first?.0 ?? (verbunden ? unten[unten.count - 1].0 : W.NULL)
        add(rDeckel, hoehe, false)
        for (i, (r, tiefe)) in oben.enumerated() {
            if i > 0 { add(r, hoehe - oben[i - 1].1, false) }
            add(r, hoehe - tiefe, false)
        }
        if !verbunden {
            add(W.NULL, hoehe - tiefeOben, false)
            add(W.NULL, tiefeUnten, false)
        }
        for i in unten.indices.reversed() {
            let (r, tiefe) = unten[i]
            add(r, tiefe, false)
            add(r, i > 0 ? unten[i - 1].1 : W.NULL, false)
        }
        return bereinigen(pkt)
    }

    /// Entfernt Kanten der Länge null und fasst gleich gerichtete Nachbarkanten zusammen.
    private static func bereinigen(_ roh: [(PP, Bool)]) -> [ProfilSeg] {
        var p = roh
        var geaendert = true
        func gleich(_ a: PP, _ b: PP) -> Bool { abs(a.r.v - b.r.v) < EPS && abs(a.z.v - b.z.v) < EPS }
        while geaendert && p.count > 2 {
            geaendert = false
            for i in p.indices {
                let n = (i + 1) % p.count
                if gleich(p[i].0, p[n].0) {
                    // Die Kante i hat Länge null: Punkt i fällt weg, die Kante davor endet nun in n.
                    p.remove(at: i); geaendert = true; break
                }
            }
            if geaendert { continue }
            for i in p.indices {
                let vor = p[(i - 1 + p.count) % p.count].0, hier = p[i].0, nach = p[(i + 1) % p.count].0
                let senkrecht = abs(vor.r.v - hier.r.v) < EPS && abs(hier.r.v - nach.r.v) < EPS
                let waagrecht = abs(vor.z.v - hier.z.v) < EPS && abs(hier.z.v - nach.z.v) < EPS
                if senkrecht || waagrecht {
                    let vi = (i - 1 + p.count) % p.count
                    p[vi] = (p[vi].0, p[vi].1 || p[i].1)
                    p.remove(at: i); geaendert = true; break
                }
            }
        }
        return p.indices.map { i in ProfilSeg(a: p[i].0, b: p[(i + 1) % p.count].0, aussen: p[i].1) }
    }

    // MARK: - Dreiecksnetz

    /// Dreiecke (je 9 Koordinaten) mit Normalen je Ecke, Außenseite gegen den Uhrzeigersinn. [merkmal] nennt je Dreieck das Merkmal
    /// (Loch, Bohrung, Außenstufe; -1 = keins) für Auswahl und Hervorhebung in der 3D-Ansicht; die Exporte lesen nur [pos].
    final class Netz: @unchecked Sendable {
        let pos: [Float]
        let nor: [Float]
        let merkmal: [Int]
        /// Einmal berechnet: Ansicht und Überlagerung fragen bei jedem Bild danach.
        private let grenzenFest: [Float]
        init(pos: [Float], nor: [Float], merkmal: [Int]? = nil) {
            self.pos = pos; self.nor = nor
            self.merkmal = merkmal ?? Array(repeating: -1, count: pos.count / 9)
            grenzenFest = Self.rechneGrenzen(pos)
        }
        var dreiecke: Int { pos.count / 9 }
        func grenzen() -> [Float] { grenzenFest }
        private static func rechneGrenzen(_ pos: [Float]) -> [Float] {
            var g: [Float] = [.greatestFiniteMagnitude, .greatestFiniteMagnitude, .greatestFiniteMagnitude,
                              -.greatestFiniteMagnitude, -.greatestFiniteMagnitude, -.greatestFiniteMagnitude]
            var i = 0
            while i < pos.count {
                for k in 0..<3 { g[k] = min(g[k], pos[i + k]); g[k + 3] = max(g[k + 3], pos[i + k]) }
                i += 3
            }
            return g
        }
    }

    private struct LageSchluessel: Hashable { let x: Int64; let y: Int64; let z: Int64 }

    private final class NetzBau {
        var p: [Float] = []
        var n: [Float] = []
        var m: [Int] = []
        /// Merkmal der nächsten Dreiecke.
        var marke = -1
        func tri(_ a: [Double], _ b: [Double], _ c: [Double], _ na: [Double], _ nb: [Double], _ nc: [Double]) {
            let ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2]
            let vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2]
            let fl = hypot(hypot(uy * vz - uz * vy, uz * vx - ux * vz), ux * vy - uy * vx)
            if fl < 1e-12 { return }
            for q in [a, b, c] { for x in q { p.append(Float(x)) } }
            for q in [na, nb, nc] { for x in q { n.append(Float(x)) } }
            m.append(marke)
        }
        func tri(_ a: [Double], _ b: [Double], _ c: [Double], _ nn: [Double]) { tri(a, b, c, nn, nn, nn) }
        func netz() -> Netz { Netz(pos: p, nor: n, merkmal: m) }
    }

    static let KREIS_TEILE = 96

    static func netz(_ g: Geometrie) -> Netz {
        switch g.plan {
        case .drehteil(let plan):
            let b = drehBereiche(plan, g.werte)
            return drehnetz(drehprofil(plan, g.werte)) { b.marke($0) }
        case .platte(let plan):
            return plattennetz(plan, g.werte)
        case .freiform(let plan):
            let bau = NetzBau()
            let r = freiRaster(plan, g.werte)
            let glatt = freiNormalen(r)
            // Punkte der Deckfläche (z > 0 und Lage im Raster) bekommen die gemittelte Normale, Wand und Boden ihre Flächennormale.
            var lage: [LageSchluessel: [Double]] = [:]
            func schluessel(_ p: [Double]) -> LageSchluessel {
                func q(_ v: Double) -> Int64 { Int64((v * 1e6 + 0.5).rounded(.down)) } // wie Java Math.round
                return LageSchluessel(x: q(p[0]), y: q(p[1]), z: q(p[2]))
            }
            for k in r.x.indices { for i in 0..<FREI_WINKEL { lage[schluessel([r.x[k][i], r.y[k][i], r.z[k][i]])] = glatt.n[k][i] } }
            lage[schluessel([r.mx, r.my, r.mz])] = glatt.mitte
            freiNetzDreiecke(r) { a, b, c in
                let ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2]
                let nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx
                let l = max(sqrt(nx * nx + ny * ny + nz * nz), 1e-12)
                let flach = [nx / l, ny / l, nz / l]
                // Deckfläche: Normale zeigt nach oben (Wand waagrecht, Boden nach unten).
                if flach[2] > 0.05 {
                    bau.tri(a, b, c, lage[schluessel(a)] ?? flach, lage[schluessel(b)] ?? flach, lage[schluessel(c)] ?? flach)
                } else { bau.tri(a, b, c, flach) }
            }
            return bau.netz()
        }
    }

    private static func drehnetz(_ profil: [ProfilSeg], _ marke: (ProfilSeg) -> Int) -> Netz {
        let bau = NetzBau()
        let k = KREIS_TEILE
        let c = (0...k).map { cos(2 * Double.pi * Double($0 % k) / Double(k)) }
        let s = (0...k).map { sin(2 * Double.pi * Double($0 % k) / Double(k)) }
        for seg in profil where !seg.achse {
            let ra = seg.a.r.v, za = seg.a.z.v, rb = seg.b.r.v, zb = seg.b.z.v
            let dr = rb - ra, dz = zb - za, l = hypot(dr, dz)
            let nr = dz / l, nz = -dr / l
            bau.marke = marke(seg)
            for i in 0..<k {
                let a0 = [ra * c[i], ra * s[i], za], a1 = [ra * c[i + 1], ra * s[i + 1], za]
                let b0 = [rb * c[i], rb * s[i], zb], b1 = [rb * c[i + 1], rb * s[i + 1], zb]
                let n0 = [nr * c[i], nr * s[i], nz], n1 = [nr * c[i + 1], nr * s[i + 1], nz]
                bau.tri(a0, a1, b1, n0, n1, n1)
                bau.tri(a0, b1, b0, n0, n1, n0)
            }
        }
        return bau.netz()
    }

    private static func plattennetz(_ p: Bauplan.Platte, _ v: [String: Double]) -> Netz {
        let l = v[p.l]!, b = v[p.b]!, h = v[p.h]!
        let bau = NetzBau()
        let n = KREIS_TEILE / 2
        let kreise: [((Double, Double, Double), [[Double]])] = p.loecher.map { lo in
            let (x, y) = lochMitte(lo, l, b, v)!
            let r = v[lo.d]! / 2
            // Im Uhrzeigersinn (Loch im gegen den Uhrzeigersinn laufenden Außenrand)
            let pts: [[Double]] = (0..<n).map { k in let t = -2 * Double.pi * Double(k) / Double(n); return [x + r * cos(t), y + r * sin(t)] }
            return ((x, y, r), pts)
        }
        var daten: [Double] = []
        for e in [(0.0, 0.0), (l, 0.0), (l, b), (0.0, b)] { daten.append(e.0); daten.append(e.1) }
        var lochStart: [Int] = []
        for (_, pts) in kreise { lochStart.append(daten.count / 2); for q in pts { daten.append(q[0]); daten.append(q[1]) } }
        let xy = daten
        let tris = Earcut.dreiecke(xy, lochStart)
        func pt(_ k: Int, _ z: Double) -> [Double] { [xy[2 * k], xy[2 * k + 1], z] }
        var i = 0
        while i + 2 < tris.count {
            let i0 = tris[i]
            var i1 = tris[i + 1], i2 = tris[i + 2]
            let f = (xy[2 * i1] - xy[2 * i0]) * (xy[2 * i2 + 1] - xy[2 * i0 + 1]) - (xy[2 * i1 + 1] - xy[2 * i0 + 1]) * (xy[2 * i2] - xy[2 * i0])
            if f < 0 { let tmp = i1; i1 = i2; i2 = tmp }
            bau.tri(pt(i0, h), pt(i1, h), pt(i2, h), [0, 0, 1])
            bau.tri(pt(i0, 0), pt(i2, 0), pt(i1, 0), [0, 0, -1])
            i += 3
        }
        for (ecken, nn) in plattenSeiten(l, b, h) {
            bau.tri(ecken[0], ecken[1], ecken[2], nn); bau.tri(ecken[0], ecken[2], ecken[3], nn)
        }
        for (lochNr, (m, pts)) in kreise.enumerated() {
            bau.marke = lochNr
            for k in pts.indices {
                // Wand: Punkte laufen im Uhrzeigersinn; Normale zeigt in das Loch.
                let a = pts[k], c = pts[(k + 1) % pts.count]
                let na = [(m.0 - a[0]) / m.2, (m.1 - a[1]) / m.2, 0.0]
                let nc = [(m.0 - c[0]) / m.2, (m.1 - c[1]) / m.2, 0.0]
                let a0 = [a[0], a[1], 0.0], a1 = [a[0], a[1], h]
                let c0 = [c[0], c[1], 0.0], c1 = [c[0], c[1], h]
                bau.tri(a0, c1, a1, na, nc, na)
                bau.tri(a0, c0, c1, na, nc, nc)
            }
        }
        return bau.netz()
    }

    /// Die vier Seitenflächen einer Platte, Ecken gegen den Uhrzeigersinn von außen gesehen, mit Außennormale.
    static func plattenSeiten(_ l: Double, _ b: Double, _ h: Double) -> [([[Double]], [Double])] {
        func p(_ x: Double, _ y: Double, _ z: Double) -> [Double] { [x, y, z] }
        return [
            ([p(0, 0, 0), p(l, 0, 0), p(l, 0, h), p(0, 0, h)], p(0, -1, 0)),
            ([p(0, b, 0), p(0, b, h), p(l, b, h), p(l, b, 0)], p(0, 1, 0)),
            ([p(0, 0, 0), p(0, 0, h), p(0, b, h), p(0, b, 0)], p(-1, 0, 0)),
            ([p(l, 0, 0), p(l, b, 0), p(l, b, h), p(l, 0, h)], p(1, 0, 0)),
        ]
    }

    // MARK: - Technische Ansichten (Zeichnung am Bildschirm, PDF, SVG und Maßanzeige im 3D-Modell)

    enum Linienart { case kante, verdeckt, mitte }
    enum Seite { case oben, unten, links, rechts }

    enum Element {
        case strecke(Double, Double, Double, Double, Linienart = .kante)
        case kreis(Double, Double, Double, Linienart = .kante)
        /// Geschnittenes Material (schraffiert).
        case schnitt([SIMD2<Double>])
    }

    /// Maßlinie zwischen zwei Punkten der Ansicht. Waagrecht ([waagrecht]) misst x-Abstand, sonst y-Abstand. Die Linie liegt außerhalb
    /// der Ansicht auf [seite] in Stufe [ebene] (Abstand in Bildschirmeinheiten, nicht in mm); [durchmesser] setzt „Ø“.
    struct Bemassung {
        let buchstabe: String
        let x1: Double, y1: Double, x2: Double, y2: Double
        let waagrecht: Bool
        let seite: Seite
        let ebene: Int
        var durchmesser = false
        init(_ buchstabe: String, _ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ waagrecht: Bool, _ seite: Seite, _ ebene: Int, durchmesser: Bool = false) {
            self.buchstabe = buchstabe; self.x1 = x1; self.y1 = y1; self.x2 = x2; self.y2 = y2
            self.waagrecht = waagrecht; self.seite = seite; self.ebene = ebene; self.durchmesser = durchmesser
        }
    }

    struct Ansicht {
        let titel: String
        let elemente: [Element]
        let masse: [Bemassung]
        /// Umriss der Geometrie in mm: minX, minY, maxX, maxY.
        let grenzen: [Double]

        init(titel: String, elemente: [Element], masse: [Bemassung]) {
            self.titel = titel; self.elemente = elemente; self.masse = masse
            var g = [Double.greatestFiniteMagnitude, .greatestFiniteMagnitude, -Double.greatestFiniteMagnitude, -Double.greatestFiniteMagnitude]
            func dazu(_ x: Double, _ y: Double) { g[0] = min(g[0], x); g[1] = min(g[1], y); g[2] = max(g[2], x); g[3] = max(g[3], y) }
            for el in elemente {
                switch el {
                case .strecke(let x1, let y1, let x2, let y2, _): dazu(x1, y1); dazu(x2, y2)
                case .kreis(let cx, let cy, let r, _): dazu(cx - r, cy - r); dazu(cx + r, cy + r)
                case .schnitt(let p): for q in p { dazu(q.x, q.y) }
                }
            }
            grenzen = g
        }

        func ebenen(_ s: Seite) -> Int {
            let e = masse.filter { $0.seite == s }
            return e.isEmpty ? 0 : (e.map { $0.ebene + 1 }.max() ?? 0)
        }
    }

    static func ansichten(_ g: Geometrie) -> [Ansicht] {
        switch g.plan {
        case .drehteil(let p): return drehteilAnsichten(p, g.werte)
        case .platte(let p): return plattenAnsichten(p, g.werte)
        case .freiform(let p): return freiformAnsichten(p, g.werte)
        }
    }

    private static func drehteilAnsichten(_ p: Bauplan.Drehteil, _ v: [String: Double]) -> [Ansicht] {
        let profil = drehprofil(p, v)
        let hoehe = p.stufen.reduce(0.0) { $0 + v[$1.h]! }
        let rMax = (p.stufen.map { v[$0.d]! }.max() ?? 0) / 2
        let ueber = max(1.5, 0.06 * max(hoehe, 2 * rMax))
        let mitte = Element.strecke(0, -ueber, 0, hoehe + ueber, .mitte)

        // Vorderansicht: Außenkontur sichtbar, Bohrungen verdeckt
        func kontur(_ verdecktInnen: Bool) -> [Element] {
            var l: [Element] = []
            for s in profil where !s.achse {
                let art: Linienart = s.aussen || !verdecktInnen ? .kante : .verdeckt
                if s.senkrecht {
                    let r = s.a.r.v
                    l.append(.strecke(r, s.a.z.v, r, s.b.z.v, art)); l.append(.strecke(-r, s.a.z.v, -r, s.b.z.v, art))
                } else {
                    let r = max(s.a.r.v, s.b.r.v), z = s.a.z.v
                    if verdecktInnen { l.append(.strecke(-r, z, r, z, art)) } else {
                        let r0 = min(s.a.r.v, s.b.r.v)
                        l.append(.strecke(r0, z, r, z, art)); l.append(.strecke(-r, z, -r0, z, art))
                    }
                }
            }
            l.append(mitte)
            return l
        }

        let grenzen = laufend(p.stufen) { v[$0.h]! }
        // distinctBy(Buchstabe), dann stabil nach Radius sortiert
        var gesehen = Set<String>()
        let roh: [(String, Double, Double)] = p.stufen.enumerated().map { (i, s) in (s.d, v[s.d]! / 2, grenzen[i]) }.filter { gesehen.insert($0.0).inserted }
        let durchmesser = roh.enumerated().sorted { a, b in a.element.1 != b.element.1 ? a.element.1 < b.element.1 : a.offset < b.offset }.map { $0.element }
        var aussenMasse: [Bemassung] = []
        for (k, (b, r, z)) in durchmesser.enumerated() { aussenMasse.append(Bemassung(b, -r, z, r, z, true, .unten, k, durchmesser: true)) }
        for (i, s) in p.stufen.enumerated() {
            let r = v[s.d]! / 2
            aussenMasse.append(Bemassung(s.h, r, grenzen[i], r, grenzen[i + 1], false, .rechts, 0))
        }
        var liste = [Ansicht(titel: "Vorderansicht", elemente: kontur(true), masse: aussenMasse)]

        let bohrungen = !p.bohrungUnten.isEmpty || !p.bohrungOben.isEmpty
        if bohrungen {
            let schnittR = profil.map { SIMD2($0.a.r.v, $0.a.z.v) }
            let schnittL = profil.map { SIMD2(-$0.a.r.v, $0.a.z.v) }
            var innen: [Bemassung] = []
            var t = 0.0
            var ebeneU = 0
            let obenSumme = p.bohrungOben.reduce(0.0) { $0 + v[$1.t]! }
            for (i, b) in p.bohrungUnten.enumerated() {
                let r = v[b.d]! / 2
                let tiefe = b.t == DURCH ? hoehe - t - obenSumme : v[b.t]!
                innen.append(Bemassung(b.d, -r, t, r, t, true, .unten, ebeneU, durchmesser: true)); ebeneU += 1
                if b.t != DURCH { innen.append(Bemassung(b.t, -r, t, -r, t + tiefe, false, .links, i)) }
                t += tiefe
            }
            t = 0.0
            var ebeneO = 0
            for (i, b) in p.bohrungOben.enumerated() {
                let r = v[b.d]! / 2
                let tiefe = v[b.t]!
                innen.append(Bemassung(b.d, -r, hoehe - t, r, hoehe - t, true, .oben, ebeneO, durchmesser: true)); ebeneO += 1
                innen.append(Bemassung(b.t, -r, hoehe - t, -r, hoehe - t - tiefe, false, .links, p.bohrungUnten.count + i))
                t += tiefe
            }
            for (i, s) in p.stufen.enumerated() {
                let r = v[s.d]! / 2
                innen.append(Bemassung(s.h, r, grenzen[i], r, grenzen[i + 1], false, .rechts, 0))
            }
            liste.append(Ansicht(titel: "Schnitt A–A (Mitte)", elemente: [.schnitt(schnittR), .schnitt(schnittL)] + kontur(false), masse: innen))
        }

        // Draufsicht: Kreise um die Achse
        var kreise: [Element] = []
        for (i, s) in p.stufen.enumerated() {
            let r = v[s.d]! / 2
            let verdeckt = p.stufen.dropFirst(i + 1).contains { v[$0.d]! / 2 > r + EPS }
            kreise.append(.kreis(0, 0, r, verdeckt ? .verdeckt : .kante))
        }
        let obenMin = p.bohrungOben.map { v[$0.d]! / 2 }.min()
        for b in p.bohrungOben { kreise.append(.kreis(0, 0, v[b.d]! / 2)) }
        let tiefeO = p.bohrungOben.reduce(0.0) { $0 + v[$1.t]! }
        let tiefeU = p.bohrungUnten.contains { $0.t == DURCH } ? hoehe - tiefeO : p.bohrungUnten.reduce(0.0) { $0 + v[$1.t]! }
        let durch = tiefeU + tiefeO >= hoehe - EPS
        for b in p.bohrungUnten {
            let r = v[b.d]! / 2
            let sichtbar = durch && (obenMin == nil || r <= obenMin! + EPS) && p.bohrungUnten.allSatisfy { v[$0.d]! / 2 >= r - EPS }
            kreise.append(.kreis(0, 0, r, sichtbar ? .kante : .verdeckt))
        }
        let mm = rMax * 1.12
        kreise.append(.strecke(-mm, 0, mm, 0, .mitte)); kreise.append(.strecke(0, -mm, 0, mm, .mitte))
        var draufMasse: [Bemassung] = []
        for (k, (b, r, _)) in durchmesser.enumerated() { draufMasse.append(Bemassung(b, -r, 0, r, 0, true, .unten, k, durchmesser: true)) }
        if let b = p.bohrungOben.first { let r = v[b.d]! / 2; draufMasse.append(Bemassung(b.d, -r, 0, r, 0, true, .oben, 0, durchmesser: true)) }
        liste.append(Ansicht(titel: "Draufsicht", elemente: kreise, masse: draufMasse))
        return liste
    }

    private static func rechteck(_ w: Double, _ hh: Double) -> [Element] {
        [.strecke(0, 0, w, 0), .strecke(w, 0, w, hh), .strecke(w, hh, 0, hh), .strecke(0, hh, 0, 0)]
    }

    private static func plattenAnsichten(_ p: Bauplan.Platte, _ v: [String: Double]) -> [Ansicht] {
        let l = v[p.l]!, b = v[p.b]!, h = v[p.h]!
        let loecher: [(Loch, (Double, Double), Double)] = p.loecher.map { lo in (lo, lochMitte(lo, l, b, v)!, v[lo.d]! / 2) }
        let ueber = max(1.0, 0.04 * max(l, b))
        var drauf = rechteck(l, b)
        for (_, m, r) in loecher {
            drauf.append(.kreis(m.0, m.1, r))
            drauf.append(.strecke(m.0 - r - ueber, m.1, m.0 + r + ueber, m.1, .mitte))
            drauf.append(.strecke(m.0, m.1 - r - ueber, m.0, m.1 + r + ueber, .mitte))
        }
        var draufMasse: [Bemassung] = []
        draufMasse.append(Bemassung(p.l, 0, 0, l, 0, true, .unten, 0))
        draufMasse.append(Bemassung(p.b, l, 0, l, b, false, .rechts, 0))
        var oben = 0, links = 0
        var gD = Set<String>(), gX = Set<String>(), gY = Set<String>()
        for (lo, m, r) in loecher where gD.insert(lo.d).inserted {
            draufMasse.append(Bemassung(lo.d, m.0 - r, m.1, m.0 + r, m.1, true, .oben, oben, durchmesser: true)); oben += 1
        }
        for (lo, m, _) in loecher where lo.x != MITTE && gX.insert(lo.x).inserted {
            draufMasse.append(Bemassung(lo.x, 0, b, m.0, m.1, true, .oben, oben)); oben += 1
        }
        for (lo, m, _) in loecher where lo.y != MITTE && gY.insert(lo.y).inserted {
            draufMasse.append(Bemassung(lo.y, 0, 0, m.0, m.1, false, .links, links)); links += 1
        }
        var vorne = rechteck(l, h)
        for (_, m, r) in loecher {
            vorne.append(.strecke(m.0 - r, 0, m.0 - r, h, .verdeckt))
            vorne.append(.strecke(m.0 + r, 0, m.0 + r, h, .verdeckt))
            vorne.append(.strecke(m.0, -ueber, m.0, h + ueber, .mitte))
        }
        var seite = rechteck(b, h)
        for (_, m, r) in loecher {
            seite.append(.strecke(m.1 - r, 0, m.1 - r, h, .verdeckt))
            seite.append(.strecke(m.1 + r, 0, m.1 + r, h, .verdeckt))
            seite.append(.strecke(m.1, -ueber, m.1, h + ueber, .mitte))
        }
        return [
            Ansicht(titel: "Draufsicht", elemente: drauf, masse: draufMasse),
            Ansicht(titel: "Vorderansicht", elemente: vorne, masse: [Bemassung(p.l, 0, 0, l, 0, true, .unten, 0), Bemassung(p.h, l, 0, l, h, false, .rechts, 0)]),
            Ansicht(titel: "Seitenansicht (von rechts)", elemente: seite, masse: [Bemassung(p.b, 0, 0, b, 0, true, .unten, 0), Bemassung(p.h, b, 0, b, h, false, .rechts, 0)]),
        ]
    }

    /// Volumen in mm³ (zur Kontrolle der Exporte).
    static func volumen(_ g: Geometrie) -> Double {
        let v = g.werte
        switch g.plan {
        case .drehteil(let plan):
            // ∮ r² dz über die geschlossene Kurve = Volumen/π mit Vorzeichen
            var a = 0.0
            for s in drehprofil(plan, v) { a += (s.a.r.v * s.a.r.v) * (s.b.z.v - s.a.z.v) }
            return abs(a) * Double.pi
        case .platte(let plan):
            let l = v[plan.l]!, b = v[plan.b]!, h = v[plan.h]!
            return l * b * h - plan.loecher.reduce(0.0) { s, lo in let r = v[lo.d]! / 2; return s + Double.pi * r * r * h }
        case .freiform:
            return netzVolumen(netz(g))
        }
    }
}
