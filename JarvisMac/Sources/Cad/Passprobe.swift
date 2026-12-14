import Foundation

/**
 * Merkmale (Löcher, Bohrungen, Außenstufen) und gezielte Passproben (alles in mm). Port von Passprobe.kt.
 * Eine Passprobe ist ein eigener, kleinerer Bauplan mit festen Werten, abgeleitet aus dem Original: Durchmesser, Tiefen und
 * Abstände der gewählten Merkmale bleiben 1:1, nur außen wird weggeschnitten. Netz, 3MF und Volumen kommen aus denselben
 * Funktionen wie beim Original. Der Entwurf selbst wird nie verändert.
 */
extension Cad {
    /// Ein Merkmal-Bereich eines Drehteils: Radius und z-Bereich (von unten gemessen).
    struct DrehBereich { let id: Int; let r: Double; let z0: Double; let z1: Double }

    /// Kennungen: Außenstufe i = i, Bohrung von unten j = 100 + j, Bohrung von oben k = 200 + k; Platte: Loch i = i.
    static let ID_UNTEN = 100
    static let ID_OBEN = 200

    struct DrehBereiche {
        let hoehe: Double
        let stufen: [DrehBereich]
        let unten: [DrehBereich]
        let oben: [DrehBereich]

        /// Welches Merkmal eine Profilkante bildet (-1: Boden, Deckel, Absätze außen).
        func marke(_ s: ProfilSeg) -> Int {
            let ra = s.a.r.v, rb = s.b.r.v, za = s.a.z.v, zb = s.b.z.v
            if s.senkrecht {
                let zm = (za + zb) / 2
                let liste = s.aussen ? stufen : unten + oben
                return liste.first { abs($0.r - ra) < 1e-6 && zm > $0.z0 - EPS && zm < $0.z1 + EPS }?.id ?? -1
            }
            if s.aussen { return -1 }
            // Waagrechte Innenkante: Grund oder Absatz einer Bohrung gehört zur weiteren der beiden Bohrungen.
            let r = max(ra, rb)
            if let u = unten.first(where: { abs($0.r - r) < 1e-6 && abs($0.z1 - za) < 1e-6 }) { return u.id }
            if let o = oben.first(where: { abs($0.r - r) < 1e-6 && abs($0.z0 - za) < 1e-6 }) { return o.id }
            return -1
        }

        func alle() -> [DrehBereich] { stufen + unten + oben }
        func innenRadius(_ z: Double) -> Double { (unten + oben).filter { z > $0.z0 - EPS && z < $0.z1 + EPS }.map { $0.r }.max() ?? 0 }
    }

    static func drehBereiche(_ p: Bauplan.Drehteil, _ v: [String: Double]) -> DrehBereiche {
        let grenzen = laufend(p.stufen) { v[$0.h]! }
        let hoehe = grenzen[grenzen.count - 1]
        let stufen = p.stufen.enumerated().map { (i, s) in DrehBereich(id: i, r: v[s.d]! / 2, z0: grenzen[i], z1: grenzen[i + 1]) }
        let obenGesamt = p.bohrungOben.reduce(0.0) { $0 + v[$1.t]! }
        var t = 0.0
        var unten: [DrehBereich] = []
        for (j, b) in p.bohrungUnten.enumerated() {
            let tiefe = b.t == DURCH ? hoehe - obenGesamt - t : v[b.t]!
            unten.append(DrehBereich(id: ID_UNTEN + j, r: v[b.d]! / 2, z0: t, z1: t + tiefe)); t += tiefe
        }
        t = 0.0
        var oben: [DrehBereich] = []
        for (k, b) in p.bohrungOben.enumerated() {
            let tiefe = v[b.t]!
            oben.append(DrehBereich(id: ID_OBEN + k, r: v[b.d]! / 2, z0: hoehe - t - tiefe, z1: hoehe - t)); t += tiefe
        }
        return DrehBereiche(hoehe: hoehe, stufen: stufen, unten: unten, oben: oben)
    }

    /// Unsichtbare Scheibe in einer Öffnung (z waagrecht): Wer gerade durch ein Loch blickt, trifft sonst nichts.
    struct Scheibe { let x: Double; let y: Double; let z: Double; let r: Double }

    struct Merkmal {
        let id: Int
        let titel: String
        /// Maßbuchstaben, die das Merkmal bestimmen (Durchmesser zuerst).
        let buchstaben: [String]
        let scheiben: [Scheibe]
        /// Mittelpunkt für die Auswahl per Nähe, wenn der Klick knapp danebengeht; nil = nur direkt.
        let anker: [Double]?
    }

    static func merkmale(_ g: Geometrie) -> [Merkmal] {
        switch g.plan {
        case .freiform:
            return []
        case .platte(let p):
            let l = g.werte[p.l]!, b = g.werte[p.b]!, h = g.werte[p.h]!
            return p.loecher.enumerated().map { (i, lo) in
                let (x, y) = lochMitte(lo, l, b, g.werte)!
                let r = g.werte[lo.d]! / 2
                return Merkmal(id: i, titel: "Loch \(i + 1) (Ø \(lo.d))", buchstaben: [lo.d, lo.x, lo.y].filter { $0 != MITTE },
                               scheiben: [Scheibe(x: x, y: y, z: 0, r: r), Scheibe(x: x, y: y, z: h, r: r)], anker: [x, y, h])
            }
        case .drehteil(let p):
            let db = drehBereiche(p, g.werte)
            var liste: [Merkmal] = []
            for (j, bo) in p.bohrungUnten.enumerated() {
                let ber = db.unten[j]
                liste.append(Merkmal(id: ber.id, titel: "Bohrung von unten \(j + 1) (Ø \(bo.d))", buchstaben: [bo.d, bo.t].filter { $0 != DURCH },
                                     scheiben: j == 0 ? [Scheibe(x: 0, y: 0, z: 0, r: ber.r)] : [], anker: [0, 0, ber.z0]))
            }
            for (k, bo) in p.bohrungOben.enumerated() {
                let ber = db.oben[k]
                liste.append(Merkmal(id: ber.id, titel: "Bohrung von oben \(k + 1) (Ø \(bo.d))", buchstaben: [bo.d, bo.t],
                                     scheiben: k == 0 ? [Scheibe(x: 0, y: 0, z: db.hoehe, r: ber.r)] : [], anker: [0, 0, ber.z1]))
            }
            for (i, s) in p.stufen.enumerated() {
                liste.append(Merkmal(id: i, titel: "Außenstufe \(i + 1) (Ø \(s.d))", buchstaben: [s.d, s.h], scheiben: [], anker: nil))
            }
            return liste
        }
    }

    /// Eine fertig abgeleitete Passprobe. Alle Längen in mm.
    struct Passprobe {
        let geometrie: Geometrie
        let name: String
        let dateiname: String
        let merkmale: [Merkmal]
        /// Relevante Maße mit Buchstaben des Originals, gut lesbar.
        let zeilen: [String]
        /// Wo geschnitten wird und was echte Kante bleibt.
        let schnitt: [String]
        /// Schnittgrenzen im Koordinatensystem des Originals (Strecken je 6 Werte), für die Anzeige im Modell.
        let grenzlinien: [[Double]]
        let volumenOriginal: Double
        let volumenProbe: Double
        var anteil: Double { volumenProbe / volumenOriginal }
    }

    enum PassprobeErgebnis {
        case ok(Passprobe)
        case abgelehnt(String)
    }

    /// Ab diesem Volumenanteil lohnt eine Passprobe nicht: dann ehrlich das ganze Teil empfehlen.
    static let PROBE_HOECHSTANTEIL = 0.8
    /// Schnittreste unter dieser Breite werden nicht abgeschnitten, sondern bleiben am Probestück (keine dünnen Splitter).
    static let PROBE_SPLITTER = 2.0

    /// Material rund um ein Merkmal: halber Durchmesser, mindestens 4 mm, höchstens 10 mm.
    static func probeRand(_ d: Double) -> Double { min(max(d / 2, 4.0), 10.0) }

    static func passprobe(_ e: Entwurf, _ auswahl: Set<Int>) -> PassprobeErgebnis {
        if auswahl.isEmpty { return .abgelehnt("Bitte zuerst ein Loch, eine Bohrung oder eine Außenstufe im Modell antippen.") }
        let pr = pruefen(e)
        if !pr.exportbereit {
            var teile = pr.widersprueche.map { $0.text }
            if !pr.ungemessen.isEmpty { teile.append((e.ausIdee ? "noch festzulegen: " : "noch zu messen: ") + pr.ungemessen.joined(separator: ", ")) }
            let offen = teile.joined(separator: "; ")
            return .abgelehnt("Eine Passprobe braucht echte Maße: Alle Maße müssen \(e.ausIdee ? "festgelegt" : "gemessen") und widerspruchsfrei sein (\(offen)). Mit Schätzungen entstünde eine falsche Probe.")
        }
        guard let g = geometrie(e) else { return .abgelehnt("Das Modell lässt sich nicht bauen.") }
        let alle = merkmale(g)
        let gewaehlt = alle.filter { auswahl.contains($0.id) }
        if gewaehlt.count != auswahl.count { return .abgelehnt("Die Auswahl passt nicht mehr zum Modell. Bitte neu antippen.") }
        let erg: PassprobeErgebnis
        switch g.plan {
        case .platte(let p): erg = plattenProbe(e, p, g.werte, gewaehlt)
        case .drehteil(let p): erg = drehProbe(e, p, g.werte, gewaehlt)
        case .freiform: erg = .abgelehnt("Eine Freiform hat keine Bohrungen oder Stufen, die sich als Passprobe herauslösen lassen.")
        }
        guard case .ok(let probe) = erg else { return erg }
        // Sicherheitsnetz: Der Probeplan muss für sich widerspruchsfrei sein.
        if let w = widersprueche(probe.geometrie.plan, probe.geometrie.werte).first {
            return .abgelehnt("Dieses Merkmal lässt sich nicht sauber als Probestück herauslösen (\(w.text)).")
        }
        if probe.anteil > PROBE_HOECHSTANTEIL {
            return .abgelehnt("Das Probestück wäre fast so groß wie das ganze Teil (\(Int(probe.anteil * 100)) % des Volumens). Hier spart eine Passprobe kaum Material; drucke besser das Teil selbst.")
        }
        return erg
    }

    private static func wort(_ e: Entwurf, _ b: String) -> String { e.mass(b).map { e.wertWort($0) } ?? "gemessen" }

    private struct L { let nr: Int; let lo: Loch; let x: Double; let y: Double; let r: Double }

    private static func plattenProbe(_ e: Entwurf, _ p: Bauplan.Platte, _ v: [String: Double], _ gewaehlt: [Merkmal]) -> PassprobeErgebnis {
        let l = v[p.l]!, b = v[p.b]!, h = v[p.h]!
        let loecher: [L] = p.loecher.enumerated().map { (i, lo) in let (x, y) = lochMitte(lo, l, b, v)!; return L(nr: i, lo: lo, x: x, y: y, r: v[lo.d]! / 2) }
        var drin: [L] = gewaehlt.map { loecher[$0.id] }
        func fenster() -> [Double] {
            var x0 = drin.map { $0.x - $0.r - probeRand(2 * $0.r) }.min()!, x1 = drin.map { $0.x + $0.r + probeRand(2 * $0.r) }.max()!
            var y0 = drin.map { $0.y - $0.r - probeRand(2 * $0.r) }.min()!, y1 = drin.map { $0.y + $0.r + probeRand(2 * $0.r) }.max()!
            if x0 < PROBE_SPLITTER { x0 = 0 }; if l - x1 < PROBE_SPLITTER { x1 = l }
            if y0 < PROBE_SPLITTER { y0 = 0 }; if b - y1 < PROBE_SPLITTER { y1 = b }
            return [x0, y0, max(x0, min(l, x1)), max(y0, min(b, y1))]
        }
        // Nachbarlöcher, die das Fenster anschneiden würden, kommen ganz hinein (ihre Lage zu den gewählten bleibt so erhalten).
        var f = fenster()
        var runden = 0
        while true {
            let angeschnitten = loecher.filter { lo in !drin.contains { $0.nr == lo.nr } }.filter { lo in
                lo.x + lo.r > f[0] - MIN_WAND && lo.x - lo.r < f[2] + MIN_WAND && lo.y + lo.r > f[1] - MIN_WAND && lo.y - lo.r < f[3] + MIN_WAND
            }
            if angeschnitten.isEmpty { break }
            drin += angeschnitten
            f = fenster()
            runden += 1
            if runden > loecher.count + 1 { return .abgelehnt("Die Löcher liegen so dicht, dass sich kein sauberes Probestück abgrenzen lässt.") }
        }
        drin = drin.enumerated().sorted { a, c in a.element.nr != c.element.nr ? a.element.nr < c.element.nr : a.offset < c.offset }.map { $0.element }
        let x0 = f[0], y0 = f[1], x1 = f[2], y1 = f[3]
        let pl = x1 - x0, pb = y1 - y0
        var werte: [String: Double] = ["p_l": pl, "p_b": pb, "p_h": h]
        var probeLoecher: [Loch] = []
        for (k, lo) in drin.enumerated() {
            werte["p_d\(k)"] = 2 * lo.r; werte["p_x\(k)"] = lo.x - x0; werte["p_y\(k)"] = lo.y - y0
            probeLoecher.append(Loch(d: "p_d\(k)", x: "p_x\(k)", y: "p_y\(k)"))
        }
        let plan = Bauplan.platte(Bauplan.Platte(l: "p_l", b: "p_b", h: "p_h", loecher: probeLoecher))
        let geo = Geometrie(plan: plan, werte: werte)
        var zeilen: [String] = []
        zeilen.append("Probestück \(mm(pl)) × \(mm(pb)) mm, Dicke \(p.h) = \(mm(h)) mm wie im Original (Maßstab 1:1, Einheit mm).")
        for lo in drin {
            let extra = gewaehlt.contains { $0.id == lo.nr } ? "" : " (liegt mit im Fenster)"
            zeilen.append("Loch \(lo.nr + 1)\(extra): Ø \(lo.lo.d) = \(mm(2 * lo.r)) mm \(wort(e, lo.lo.d)), Mitte \(mm(lo.x - x0)) mm ab linker und \(mm(lo.y - y0)) mm ab vorderer Probekante.")
        }
        for i in drin.indices {
            for j in (i + 1)..<max(i + 1, drin.count) {
                let a = drin[i], c = drin[j]
                zeilen.append("Abstand Loch \(a.nr + 1) → Loch \(c.nr + 1): \(mm(abs(c.x - a.x))) mm in x, \(mm(abs(c.y - a.y))) mm in y (wie im Original).")
            }
        }
        var schnitt: [String] = []
        func kante(_ name: String, _ echt: Bool, _ wo: String) { schnitt.append("\(name): " + (echt ? "echte Außenkante des Teils" : "Schnittkante bei \(wo)")) }
        kante("Links", x0 <= EPS, "x = \(mm(x0)) mm"); kante("Rechts", x1 >= l - EPS, "x = \(mm(x1)) mm")
        kante("Vorne", y0 <= EPS, "y = \(mm(y0)) mm"); kante("Hinten", y1 >= b - EPS, "y = \(mm(y1)) mm")
        let linien = quader(x0, y0, 0, x1, y1, h)
        let name = "\(e.name) – Passprobe " + gewaehlt.map { "Loch \($0.id + 1)" }.joined(separator: "+")
        return .ok(Passprobe(geometrie: geo, name: name, dateiname: dateiname(e.name, gewaehlt.map { "loch\($0.id + 1)" }), merkmale: gewaehlt,
                             zeilen: zeilen, schnitt: schnitt, grenzlinien: linien,
                             volumenOriginal: volumen(Geometrie(plan: .platte(p), werte: v)), volumenProbe: volumen(geo)))
    }

    private struct Abschnitt { var z0: Double; var z1: Double; let ra: Double; let ri: Double }

    /// Kotlin `substringBefore(" (")`.
    static func vorKlammer(_ s: String) -> String { s.range(of: " (").map { String(s[..<$0.lowerBound]) } ?? s }

    private static func drehProbe(_ e: Entwurf, _ p: Bauplan.Drehteil, _ v: [String: Double], _ gewaehlt: [Merkmal]) -> PassprobeErgebnis {
        let db = drehBereiche(p, v)
        let hoehe = db.hoehe
        let bereiche = gewaehlt.map { m in db.alle().first { $0.id == m.id }! }
        let nurBohrungen = bereiche.allSatisfy { $0.id >= ID_UNTEN }
        // z-Band: gewählte Bereiche plus Rand, Reste unter PROBE_SPLITTER bleiben dran.
        let rand = probeRand(2 * bereiche.map { $0.r }.max()!)
        var z0 = max(0, bereiche.map { $0.z0 }.min()! - rand)
        var z1 = min(hoehe, bereiche.map { $0.z1 }.max()! + rand)
        if z0 < PROBE_SPLITTER { z0 = 0 }
        if hoehe - z1 < PROBE_SPLITTER { z1 = hoehe }
        // Liegt eine Stufen- oder Bohrungskante knapp innerhalb des Bands, wandert die Schnittebene auf sie: sonst bliebe ein Absatz,
        // dünner als PROBE_SPLITTER, der sich nicht drucken lässt (der Rand um das Merkmal ist ≥ 4 mm, bleibt also ≥ 2 mm).
        let kanten = db.alle().flatMap { [$0.z0, $0.z1] }
        if let k = kanten.filter({ $0 > z0 + EPS && $0 < z0 + PROBE_SPLITTER }).max() { z0 = k }
        if let k = kanten.filter({ $0 < z1 - EPS && $0 > z1 - PROBE_SPLITTER }).min() { z1 = k }
        let band = z1 - z0
        if band <= EPS { return .abgelehnt("Dieser Bereich hat keine Höhe.") }

        // Bei reinen Bohrungen wird außen abgedreht: weitester Bohrungsradius im Band plus Rand (Schnittfläche).
        let roh = ([z0, z1] + db.alle().flatMap { [$0.z0, $0.z1] }.filter { $0 > z0 + EPS && $0 < z1 - EPS }).sorted()
        var schnittpunkte: [Double] = []
        for z in roh where schnittpunkte.isEmpty || z - schnittpunkte[schnittpunkte.count - 1] > 1e-9 { schnittpunkte.append(z) }
        let mitten = (0..<(schnittpunkte.count - 1)).map { (schnittpunkte[$0] + schnittpunkte[$0 + 1]) / 2 }
        let rInnenMax = mitten.map { db.innenRadius($0) }.max()!
        let rSchnitt = nurBohrungen ? rInnenMax + probeRand(2 * rInnenMax) : Double.greatestFiniteMagnitude
        var abgedreht = false
        let abschnitte: [Abschnitt] = (0..<(schnittpunkte.count - 1)).map { i in
            let a = schnittpunkte[i], c = schnittpunkte[i + 1], zm = (a + c) / 2
            let raOrig = db.stufen.first { zm > $0.z0 - EPS && zm < $0.z1 + EPS }!.r
            let ra: Double
            if raOrig > rSchnitt + EPS { abgedreht = true; ra = rSchnitt } else { ra = raOrig }
            return Abschnitt(z0: a, z1: c, ra: ra, ri: db.innenRadius(zm))
        }
        // Stufen außen und Bohrungen innen als neuer Bauplan, gleiche Nachbarn zusammengefasst.
        func zusammen(_ gleich: (Abschnitt, Abschnitt) -> Bool) -> [Abschnitt] {
            var acc: [Abschnitt] = []
            for s in abschnitte {
                if let letzt = acc.last, gleich(letzt, s) { acc[acc.count - 1].z1 = s.z1 } else { acc.append(s) }
            }
            return acc
        }
        var werte: [String: Double] = [:]
        var stufen: [Stufe] = []
        for (k, s) in zusammen({ abs($0.ra - $1.ra) < 1e-9 }).enumerated() {
            werte["p_sd\(k)"] = 2 * s.ra; werte["p_sh\(k)"] = s.z1 - s.z0; stufen.append(Stufe(d: "p_sd\(k)", h: "p_sh\(k)"))
        }
        let innen = zusammen({ abs($0.ri - $1.ri) < 1e-9 })
        // Von unten: alle Bohrungsabschnitte ab dem Bandboden bis zum ersten massiven; von oben entsprechend von der Bandoberkante.
        let vonUnten = Array(innen.prefix { $0.ri > EPS })
        let vonOben = vonUnten.count == innen.count ? [] : Array(innen.reversed().prefix { $0.ri > EPS })
        var unten: [Bohrung] = []
        for (j, s) in vonUnten.enumerated() { werte["p_ud\(j)"] = 2 * s.ri; werte["p_ut\(j)"] = s.z1 - s.z0; unten.append(Bohrung(d: "p_ud\(j)", t: "p_ut\(j)")) }
        var oben: [Bohrung] = []
        for (j, s) in vonOben.enumerated() { werte["p_od\(j)"] = 2 * s.ri; werte["p_ot\(j)"] = s.z1 - s.z0; oben.append(Bohrung(d: "p_od\(j)", t: "p_ot\(j)")) }
        let plan = Bauplan.drehteil(Bauplan.Drehteil(stufen: stufen, bohrungUnten: unten, bohrungOben: oben))
        let geo = Geometrie(plan: plan, werte: werte)

        var zeilen: [String] = []
        zeilen.append("Probestück: Höhe \(mm(band)) mm (Original z \(mm(z0)) bis \(mm(z1)) mm von unten), Maßstab 1:1, Einheit mm.")
        for m in gewaehlt {
            let ber = bereiche.first { $0.id == m.id }!
            let d = m.buchstaben[0]
            let tiefe: String
            if m.id >= ID_OBEN {
                let t = p.bohrungOben[m.id - ID_OBEN].t
                tiefe = "Tiefe \(t) = \(mm(ber.z1 - ber.z0)) mm \(wort(e, t))"
            } else if m.id >= ID_UNTEN {
                let t = p.bohrungUnten[m.id - ID_UNTEN].t
                tiefe = t == DURCH ? "durchgehend, \(mm(ber.z1 - ber.z0)) mm lang" : "Tiefe \(t) = \(mm(ber.z1 - ber.z0)) mm \(wort(e, t))"
            } else {
                let h = p.stufen[m.id].h
                tiefe = "Höhe \(h) = \(mm(ber.z1 - ber.z0)) mm \(wort(e, h))"
            }
            zeilen.append("\(vorKlammer(m.titel)): Ø \(d) = \(mm(2 * ber.r)) mm \(wort(e, d)), \(tiefe) – unverändert.")
        }
        var schnitt: [String] = []
        schnitt.append(z0 <= EPS ? "Unten: echte Unterseite des Teils" : "Unten: Schnittebene bei z = \(mm(z0)) mm")
        schnitt.append(z1 >= hoehe - EPS ? "Oben: echte Oberseite des Teils" : "Oben: Schnittebene bei z = \(mm(z1)) mm")
        schnitt.append(abgedreht ? "Außen: auf Ø \(mm(2 * rSchnitt)) mm abgedreht (Schnittfläche, nicht das Außenmaß des Teils)" : "Außen: Außenkontur wie im Original")
        let rZeige = abschnitte.map { $0.ra }.max()!
        let linien = [z0, z1].flatMap { kreisLinien(rZeige, $0) }
        let name = "\(e.name) – Passprobe " + gewaehlt.map { vorKlammer($0.titel) }.joined(separator: "+")
        let teile = gewaehlt.map { m -> String in
            if m.id >= ID_OBEN { return "oben\(m.id - ID_OBEN + 1)" }
            if m.id >= ID_UNTEN { return "unten\(m.id - ID_UNTEN + 1)" }
            return "stufe\(m.id + 1)"
        }
        return .ok(Passprobe(geometrie: geo, name: name, dateiname: dateiname(e.name, teile), merkmale: gewaehlt, zeilen: zeilen, schnitt: schnitt,
                             grenzlinien: linien, volumenOriginal: volumen(Geometrie(plan: .drehteil(p), werte: v)), volumenProbe: volumen(geo)))
    }

    private static func dateiname(_ teil: String, _ merkmale: [String]) -> String {
        let roh = String(teil.lowercased().map { c -> Character in c.isLetter || c.isNumber ? c : "-" })
        var basis = ""
        for c in roh where !(c == "-" && basis.last == "-") { basis.append(c) }
        while basis.first == "-" { basis.removeFirst() }
        while basis.last == "-" { basis.removeLast() }
        if basis.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { basis = "teil" }
        return "passprobe-\(String(basis.prefix(40)))-\(merkmale.joined(separator: "-")).3mf"
    }

    /// Die zwölf Kanten eines Quaders als Strecken.
    static func quader(_ x0: Double, _ y0: Double, _ z0: Double, _ x1: Double, _ y1: Double, _ z1: Double) -> [[Double]] {
        let e: [[Double]] = [
            [x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0],
            [x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1],
        ]
        let paare: [(Int, Int)] = [(0, 1), (1, 2), (2, 3), (3, 0), (4, 5), (5, 6), (6, 7), (7, 4), (0, 4), (1, 5), (2, 6), (3, 7)]
        return paare.map { e[$0.0] + e[$0.1] }
    }

    /// Kreis um die z-Achse als Strecken (48 Teile).
    static func kreisLinien(_ r: Double, _ z: Double, _ teile: Int = 48) -> [[Double]] {
        (0..<teile).map { i in
            let a = 2 * Double.pi * Double(i) / Double(teile), c = 2 * Double.pi * Double(i + 1) / Double(teile)
            return [r * cos(a), r * sin(a), z, r * cos(c), r * sin(c), z]
        }
    }
}
