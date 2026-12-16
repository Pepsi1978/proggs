import Foundation

/// Kernprüfung des CAD-Ports mit den Beispielteilen aus PassprobeTest.kt (Android). Läuft nie beim App-Start,
/// nur über `tools/cad-selbsttest.sh` (baut die Dateien in Sources/Cad allein und ruft `ausfuehren` auf).
extension Cad {
    enum Selbsttest {
        static let platte = Entwurf(
            id: "probe", name: "Halteplatte",
            bauplan: .platte(Bauplan.Platte(l: "A", b: "B", h: "C", loecher: [Loch(d: "D", x: "E", y: MITTE), Loch(d: "F", x: "G", y: "H")])),
            masse: [
                Mass(buchstabe: "A", name: "Länge", wert: 80), Mass(buchstabe: "B", name: "Breite", wert: 40), Mass(buchstabe: "C", name: "Dicke", wert: 6),
                Mass(buchstabe: "D", name: "Loch 1", wert: 5), Mass(buchstabe: "E", name: "Lage 1", wert: 12),
                Mass(buchstabe: "F", name: "Loch 2", wert: 8), Mass(buchstabe: "G", name: "Lage 2 x", wert: 60), Mass(buchstabe: "H", name: "Lage 2 y", wert: 12),
            ]
        )

        static let hoelzchen = Entwurf(
            id: "dreh", name: "Lagerhülse",
            bauplan: .drehteil(Bauplan.Drehteil(stufen: [Stufe(d: "A", h: "B")], bohrungUnten: [Bohrung(d: "C", t: "D")], bohrungOben: [Bohrung(d: "E", t: "F")])),
            masse: [Mass(buchstabe: "A", name: "Außen", wert: 30), Mass(buchstabe: "B", name: "Höhe", wert: 40), Mass(buchstabe: "C", name: "Bohrung unten", wert: 10),
                    Mass(buchstabe: "D", name: "Tiefe unten", wert: 15), Mass(buchstabe: "E", name: "Bohrung oben", wert: 6), Mass(buchstabe: "F", name: "Tiefe oben", wert: 10)]
        )

        /// Dieselbe Halteplatte als Quell-JSON, wie Android sie in die Ablage legt (CadDateien.quelle).
        static let plattenQuelle = """
        {"format": "jarvis-cad-skill/1", "einheit": "mm", "name": "Halteplatte", "version": 3,
         "bauplan": {"typ": "platte", "l": "A", "b": "B", "h": "C", "loecher": [{"d": "D", "x": "E", "y": "mitte"}, {"d": "F", "x": "G", "y": "H"}]},
         "masse": [
          {"buchstabe": "A", "name": "Länge", "messhinweis": "", "wert": 80, "schaetzung": null, "schaetzart": "unbekannt", "festgelegt": false, "status": "gemessen"},
          {"buchstabe": "B", "name": "Breite", "wert": 40, "schaetzung": null, "status": "gemessen"},
          {"buchstabe": "C", "name": "Dicke", "wert": 6, "status": "gemessen"},
          {"buchstabe": "D", "name": "Loch 1", "wert": 5, "status": "gemessen"},
          {"buchstabe": "E", "name": "Lage 1", "wert": 12, "status": "gemessen"},
          {"buchstabe": "F", "name": "Loch 2", "wert": 8, "festgelegt": true, "status": "gemessen"},
          {"buchstabe": "G", "name": "Lage 2 x", "wert": "60", "status": "gemessen"},
          {"buchstabe": "H", "name": "Lage 2 y", "wert": 12, "status": "gemessen"}],
         "annahmen": []}
        """

        /// Unpersönliches Maus-Beispiel aus FreiformTest.kt: Bauplan, wie ihn Astra aus Fotos von oben, der Seite und von vorn liefert.
        static let mausUmriss: [P2] = (0..<28).map { i in
            let t = 2 * Double.pi * Double(i) / 28
            // hinten breiter (Handballen), vorn schmaler (Tasten)
            return P2(0.5 + 0.5 * cos(t), 0.5 + 0.5 * sin(t) * (0.82 + 0.18 * cos(t)))
        }
        static let mausSeite: [P2] = [P2(0, 0.42), P2(0.1, 0.62), P2(0.25, 0.82), P2(0.4, 0.95), P2(0.55, 1.0), P2(0.7, 0.96), P2(0.82, 0.84), P2(0.92, 0.62), P2(1.0, 0.35)]
        static let mausFront: [P2] = [P2(0, 0.28), P2(0.12, 0.62), P2(0.3, 0.88), P2(0.5, 1.0), P2(0.68, 0.9), P2(0.86, 0.6), P2(1.0, 0.22)]
        static func maus(_ l: Double? = 118) -> Entwurf {
            Entwurf(id: "maus", name: "Funkmaus",
                    bauplan: .freiform(Bauplan.Freiform(l: "A", b: "B", h: "C", umriss: mausUmriss, seite: mausSeite, front: mausFront)),
                    masse: [Mass(buchstabe: "A", name: "Gesamtlänge", wert: l, schaetzung: l == nil ? 120 : nil, schaetzart: .foto),
                            Mass(buchstabe: "B", name: "Gesamtbreite", wert: 62), Mass(buchstabe: "C", name: "Gesamthöhe", wert: 39)])
        }

        /// Jede gerichtete Kante genau einmal und mit Gegenkante: geschlossene, gleich orientierte Hülle.
        static func geschlossen(_ n: Netz) -> Bool {
            let (_, tris) = CadDateien.indiziert(n)
            var kanten: [Int64: Int] = [:]
            func k(_ a: Int, _ b: Int) -> Int64 { Int64(a) << 32 | Int64(b) }
            var i = 0
            while i < tris.count {
                for j in 0..<3 { let a = tris[i + j], b = tris[i + (j + 1) % 3]; kanten[k(a, b), default: 0] += 1 }
                i += 3
            }
            return kanten.allSatisfy { key, c in c == 1 && kanten[k(Int(key & 0xFFFF_FFFF), Int(key >> 32))] == 1 }
        }

        /// Führt alle Prüfungen aus, schreibt die 3MF der Passprobe nach [dreiMf] (für `unzip -t`) und meldet, ob alles stimmt.
        static func ausfuehren(dreiMf: URL?) -> Bool {
            var ok = true
            func pruef(_ wahr: Bool, _ text: String) { print((wahr ? "OK    " : "FEHLER ") + text); if !wahr { ok = false } }
            func nah(_ a: Double, _ b: Double, _ eps: Double = 1e-9) -> Bool { abs(a - b) <= eps }

            // 1. Lochplatte: Probe Loch 2 kleiner, maßgleich, geschlossen
            let g = geometrie(platte)!
            let m = merkmale(g)
            pruef(m.count == 2, "Halteplatte hat 2 Merkmale (\(m.count))")
            if case .ok(let p) = passprobe(platte, [1]), case .platte(let plan) = p.geometrie.plan {
                let w = p.geometrie.werte
                pruef(plan.loecher.count == 1, "Probe enthält 1 Loch (\(plan.loecher.count))")
                pruef(nah(w[plan.loecher[0].d]!, 8), "Lochdurchmesser 8 mm (\(w[plan.loecher[0].d]!))")
                pruef(nah(w[plan.h]!, 6), "Dicke 6 mm (\(w[plan.h]!))")
                pruef(nah(w[plan.l]!, 16) && nah(w[plan.b]!, 16), "Fenster 16 × 16 mm (\(w[plan.l]!) × \(w[plan.b]!))")
                pruef(nah(w[plan.loecher[0].x]!, 8), "Loch mittig bei x = 8 mm (\(w[plan.loecher[0].x]!))")
                let soll = 16.0 * 16 * 6 - Double.pi * 16 * 6
                pruef(nah(p.volumenProbe, soll, 1e-6), "Volumen \(p.volumenProbe) mm³ = 16·16·6 − π·16·6 = \(soll)")
                pruef(p.anteil < 0.15, "Anteil \(Int((p.anteil * 100).rounded())) % < 15 %")
                let n = netz(p.geometrie)
                pruef(geschlossen(n), "Probenetz geschlossen (\(n.dreiecke) Dreiecke)")
                let datei = CadDateien.dreiMf(n, p.name)
                let text = String(decoding: datei, as: UTF8.self)
                pruef(text.contains("unit=\"millimeter\""), "3MF enthält unit=\"millimeter\" (\(datei.count) Byte)")
                pruef(p.dateiname == "passprobe-halteplatte-loch2.3mf", "Dateiname \(p.dateiname)")
                if let dreiMf { do { try datei.write(to: dreiMf) } catch { pruef(false, "3MF schreiben: \(error)") } }
            } else { pruef(false, "Passprobe Loch 2 abgelehnt") }
            pruef(geschlossen(netz(g)), "Originalnetz Halteplatte geschlossen")

            // 2. Beide Löcher behalten ihren Abstand
            if case .ok(let p) = passprobe(platte, [0, 1]), case .platte(let plan) = p.geometrie.plan {
                let w = p.geometrie.werte
                pruef(nah(w[plan.loecher[1].x]! - w[plan.loecher[0].x]!, 48), "Abstand x 48 mm")
                pruef(nah(w[plan.loecher[1].y]! - w[plan.loecher[0].y]!, -8), "Abstand y −8 mm")
                pruef(geschlossen(netz(p.geometrie)), "Probenetz beider Löcher geschlossen")
            } else { pruef(false, "Passprobe beider Löcher abgelehnt") }

            // 3. Schätzungen ergeben keine Probe
            var geschaetzt = platte
            geschaetzt.masse = platte.masse.map { var x = $0; if x.buchstabe == "F" { x.wert = nil; x.schaetzung = 8 }; return x }
            if case .abgelehnt(let grund) = passprobe(geschaetzt, [1]) { pruef(true, "Schätzung abgelehnt: \(grund)") } else { pruef(false, "Schätzung nicht abgelehnt") }

            // 4. Drehteil: Bohrung von unten als Ring
            let gd = geometrie(hoelzchen)!
            let nd = netz(gd)
            pruef(nd.merkmal.contains(ID_UNTEN) && nd.merkmal.contains(ID_OBEN) && nd.merkmal.contains(0), "Drehnetz trägt Merkmale 0, 100, 200")
            pruef(geschlossen(nd), "Drehnetz geschlossen (\(nd.dreiecke) Dreiecke)")
            if case .ok(let p) = passprobe(hoelzchen, [ID_UNTEN]), case .drehteil(let plan) = p.geometrie.plan {
                let w = p.geometrie.werte
                pruef(nah(w[plan.bohrungUnten[0].d]!, 10) && nah(w[plan.bohrungUnten[0].t]!, 15), "Bohrung Ø10 × 15 mm unverändert")
                pruef(nah(w[plan.stufen[0].h]!, 20) && nah(w[plan.stufen[0].d]!, 20), "Band 0–20 mm, außen Ø20 (\(w[plan.stufen[0].h]!), Ø\(w[plan.stufen[0].d]!))")
                let soll = Double.pi * (100.0 * 20 - 25.0 * 15)
                pruef(nah(p.volumenProbe, soll, 1e-6), "Volumen \(p.volumenProbe) mm³ = π(100·20 − 25·15) = \(soll)")
                pruef(geschlossen(netz(p.geometrie)), "Probenetz Drehteil geschlossen")
            } else { pruef(false, "Passprobe Bohrung von unten abgelehnt") }

            // 5. Blick dreht frei, Strahl trifft das Loch
            let r = Raum3D.drehung(123, 200)
            pruef((0..<3).allSatisfy { i in nah(r[i * 3] * r[i * 3] + r[i * 3 + 1] * r[i * 3 + 1] + r[i * 3 + 2] * r[i * 3 + 2], 1, 1e-12) }, "Drehmatrix orthonormal")
            pruef(nah(Raum3D.winkel(370), 10, 1e-12) && nah(Raum3D.winkel(-10), 350, 1e-12), "winkel(370) = 10, winkel(−10) = 350")
            pruef(Raum3D.gierRichtung(180) == -1, "gierRichtung(180) = −1")
            let n = netz(g)
            let abb = Abbildung(n.grenzen(), 0, 90, 2.6, 1000, 800)
            let pkt = abb.bild(60, 12, 6)!
            let id = treffer(n, m, abb, pkt[0], pkt[1], 20)
            pruef(id == 1, "Strahl von oben trifft Loch 2 (Merkmal \(id), Bildpunkt \(Int(pkt[0]))/\(Int(pkt[1])))")
            let (o, d) = abb.strahl(pkt[0], pkt[1])
            let t = (6.0 - o[2]) / d[2]
            pruef(nah(o[0] + t * d[0], 60, 1e-6) && nah(o[1] + t * d[1], 12, 1e-6), "Strahl trifft z = 6 bei (60, 12)")

            // 6. Maßlinien nennen jeden Buchstaben einmal
            let l = masslinien3D(g)
            pruef(Set(l.map { $0.buchstabe }).count == l.count, "Maßlinien eindeutig (\(l.count))")
            pruef(Set(["A", "B", "C", "D", "E", "F", "G", "H"]).isSubset(of: Set(l.map { $0.buchstabe })), "Maßlinien enthalten A bis H")
            let tf = massText(geschaetzt, l.first { $0.buchstabe == "F" }!)
            pruef(tf.text.contains("≈"), "Geschätztes Maß mit ≈ (\(tf.text))")

            // 7. Lesen aus der Quell-JSON
            if let e = Entwurf.ausQuelle(Data(plattenQuelle.utf8)) {
                pruef(e.titel == "Halteplatte V3", "Quelle gelesen: \(e.titel)")
                pruef(e.mass("G")?.wert == 60 && e.mass("F")?.festgelegt == true, "Wert aus Text und festgelegt-Flag gelesen")
                pruef(pruefen(e).exportbereit, "Quelle exportbereit")
                if case .ok(let p) = passprobe(e, [1]) { pruef(p.zeilen.contains { $0.contains("8 mm festgelegt") }, "Wortwahl „festgelegt“ je Maß") } else { pruef(false, "Passprobe aus Quelle abgelehnt") }
            } else { pruef(false, "Quell-JSON nicht gelesen") }
            pruef(Entwurf.ausQuelle(Data("{\"format\": \"anders\"}".utf8)) == nil, "Fremdes JSON abgelehnt")

            // 9. Freiform (FreiformTest.kt): Maus geschlossen, genau die Gesamtmaße
            let ms = maus()
            pruef(pruefen(ms).exportbereit, "Maus exportbereit")
            if let gm = geometrie(ms) {
                let nm = netz(gm)
                pruef(geschlossen(nm), "Mausnetz geschlossen (\(nm.dreiecke) Dreiecke)")
                let b = nm.grenzen()
                let ml = Double(b[3] - b[0]), mb = Double(b[4] - b[1]), mh = Double(b[5] - b[2])
                pruef(nah(ml, 118, 1e-3) && nah(mb, 62, 1e-3) && nah(mh, 39, 1e-3), "Grenzen \(ml) × \(mb) × \(mh) mm = 118 × 62 × 39")
                pruef(nah(Double(b[2]), 0, 1e-6), "Boden bei z = 0")
                let vm = volumen(gm)
                pruef(vm > 0.3 * 118 * 62 * 39 && vm < 118 * 62 * 39, "Mausvolumen \(Int(vm)) mm³ plausibel")
                let dm = drahtlinien(gm, nm)
                pruef(!dm.isEmpty, "Drahtlinien Maus: \(dm.count / 6)")
                pruef(ansichten(gm).count == 3, "3 Ansichten")
                pruef(Set(["A", "B", "C"]).isSubset(of: Set(masslinien3D(gm).map(\.buchstabe))), "Maßlinien A, B, C")
                if case .abgelehnt = passprobe(ms, [0]) { pruef(true, "Passprobe Freiform abgelehnt") } else { pruef(false, "Passprobe Freiform nicht abgelehnt") }
                // 1:1: 10 mm in der Mittelebene = 10 · pxProMm
                let pxProMm = 420 / 25.4
                let abb11 = Abbildung(b, 0, 90, Raum3D.abstandEinsZuEins(b, 2000, pxProMm), 1600, 2000, Raum3D.SICHTWINKEL_EINS)
                let mm0 = abb11.mitte
                let pa = abb11.bild(mm0[0] - 5, mm0[1], mm0[2])!, pb = abb11.bild(mm0[0] + 5, mm0[1], mm0[2])!
                let strecke = hypot(pb[0] - pa[0], pb[1] - pa[1])
                pruef(nah(strecke, 10 * pxProMm, 1e-6), "1:1: 10 mm = \(strecke) px = 10 · pxProMm")
            } else { pruef(false, "Maus nicht baubar") }
            let pm = pruefen(maus(nil))
            pruef(!pm.exportbereit && pm.ungemessen == ["A"], "Geschätzte Gesamtlänge sperrt (ungemessen \(pm.ungemessen))")
            let stern: [P2] = (0..<20).map { i in let t = 2 * Double.pi * Double(i) / 20; let r = i % 2 == 0 ? 1.0 : 0.15; return P2(0.5 + 0.5 * r * cos(t), 0.5 + 0.5 * r * sin(t)) }
            let haken: [P2] = [P2(0, 0), P2(1, 0), P2(1, 0.2), P2(0.2, 0.2), P2(0.2, 0.8), P2(1, 0.8), P2(1, 1), P2(0, 1)]
            var hakenMaus = maus()
            hakenMaus.bauplan = .freiform(Bauplan.Freiform(l: "A", b: "B", h: "C", umriss: haken, seite: mausSeite, front: mausFront))
            pruef(!pruefen(hakenMaus).widersprueche.isEmpty && geometrie(hakenMaus) == nil, "Haken-Umriss ehrlich abgelehnt")
            pruef(sternfoermig(umrissNormiert(stern)!), "Stern ist sternförmig")
            let freiJson = "{\"format\": \"jarvis-cad-skill/1\", \"name\": \"Funkmaus\", \"version\": 1, \"bauplan\": {\"typ\": \"freiform\", \"l\": \"A\", \"b\": \"B\", \"h\": \"C\", \"umriss\": [[0,0],[1,0],{\"x\": 1, \"y\": 1},[0,1]], \"seite\": [[0,1],[1,1]], \"front\": [[0,1],[1,\"0.5\"]]}, \"masse\": []}"
            if let ef = Entwurf.ausQuelle(Data(freiJson.utf8)), case .freiform(let fp) = ef.bauplan {
                pruef(fp.umriss.count == 4 && fp.front[1] == P2(1, 0.5), "Freiform aus Quell-JSON gelesen (Punkte als Liste und Objekt)")
            } else { pruef(false, "Freiform aus Quell-JSON nicht gelesen") }
            pruef(!drahtlinien(g, netz(g)).isEmpty, "Knickkanten der Halteplatte: \(drahtlinien(g, netz(g)).count / 6)")

            // 10. Review-Korrekturen (ReviewFixTest in FreiformTest.kt)
            pruef(nah(Raum3D.zoomen(20, 1.2), 20 / 1.2, 1e-12) && nah(Raum3D.zoomen(0.5, 1 / 1.2), 0.5 * 1.2, 1e-12) && nah(Raum3D.zoomen(1.3, 2), Raum3D.ABSTAND_MIN, 1e-12),
                  "Zoomen nach 1:1 springt nicht")
            if let gm = geometrie(maus()) {
                let gr = netz(gm).grenzen()
                let px = 420 / 25.4
                let abbV = Abbildung(gr, 0, 0, Raum3D.abstandEinsZuEins(gr, 2000, px), 1600, 2000, Raum3D.SICHTWINKEL_EINS)
                var werte: [Double] = []
                for y in [0.0, 62.0] {
                    if let a = abbV.bild(50, y, 20), let b = abbV.bild(60, y, 20) { werte.append(hypot(b[0] - a[0], b[1] - a[1])) }
                }
                pruef(werte.count == 2 && werte.allSatisfy { abs($0 - 10 * px) <= 10 * px * 0.02 },
                      "1:1 vorn und hinten unter 2 % (\(werte.map { String(format: "%.2f", $0) }.joined(separator: " / ")) px, Soll \(String(format: "%.2f", 10 * px)))")
            }
            let kl = Entwurf(id: "t", name: "Platte", bauplan: .platte(Bauplan.Platte(l: "A", b: "B", h: "C", loecher: [Loch(d: "D", x: "E", y: "F")])),
                             masse: [Mass(buchstabe: "A", name: "", wert: 100), Mass(buchstabe: "B", name: "", wert: 60), Mass(buchstabe: "C", name: "", wert: 5),
                                     Mass(buchstabe: "D", name: "", wert: 3), Mass(buchstabe: "E", name: "", wert: 30), Mass(buchstabe: "F", name: "", wert: 30)])
            if let gk = geometrie(kl) {
                let nk = netz(gk)
                let abbK = Abbildung(nk.grenzen(), 0, 90, 2.6, 1000, 800)
                let pk = abbK.bild(30, 30, 5)!
                let idK = treffer(nk, merkmale(gk), abbK, pk[0] + 12, pk[1], 28)
                pruef(idK == 0, "Klick 12 pt neben kleines Loch wählt es (Merkmal \(idK))")
            } else { pruef(false, "Kleine Lochplatte nicht baubar") }
            let stufen = Entwurf(id: "s", name: "Stufen",
                                 bauplan: .drehteil(Bauplan.Drehteil(stufen: [Stufe(d: "A", h: "B"), Stufe(d: "C", h: "D"), Stufe(d: "E", h: "F")], bohrungUnten: [], bohrungOben: [])),
                                 masse: [Mass(buchstabe: "A", name: "", wert: 30), Mass(buchstabe: "B", name: "", wert: 10), Mass(buchstabe: "C", name: "", wert: 20),
                                         Mass(buchstabe: "D", name: "", wert: 9.95), Mass(buchstabe: "E", name: "", wert: 24), Mass(buchstabe: "F", name: "", wert: 30.05)])
            if case .ok(let ps) = passprobe(stufen, [0]), case .drehteil(let plan) = ps.geometrie.plan {
                let hoehen = plan.stufen.map { ps.geometrie.werte[$0.h]! }
                pruef(hoehen.allSatisfy { $0 >= PROBE_SPLITTER - 1e-9 }, "Kein Splitter am Bandrand (Stufenhöhen \(hoehen.map { mm($0) }.joined(separator: ", ")) mm)")
            } else { pruef(false, "Passprobe Stufe 1 abgelehnt") }

            // 11. CadKernTest.kt (CAD Skill): Volumen, STEP, Sperren, Widersprüche, Astra, Versionen, Platzhalter
            func teil(_ plan: Bauplan, _ werte: [(String, Double?)]) -> Entwurf {
                Entwurf(id: "t", name: "Prüfteil", bauplan: plan, masse: werte.map { (b, v) in Mass(buchstabe: b, name: "Maß \(b)", wert: v, schaetzung: v == nil ? 5.0 : nil) })
            }
            let kappe = Bauplan.drehteil(Bauplan.Drehteil(stufen: [Stufe(d: "A", h: "B")], bohrungUnten: [Bohrung(d: "C", t: "D")], bohrungOben: []))
            let k1 = teil(kappe, [("A", 24), ("B", 12), ("C", 20), ("D", 10)])
            pruef(pruefen(k1).exportbereit, "Kappe exportbereit")
            if let gk = geometrie(k1) {
                pruef(nah(volumen(gk), Double.pi * (144.0 * 12 - 100.0 * 10), 1e-6), "Kappe hat das rechnerische Volumen")
                let step = (try? StepExport.schreiben(gk, "Kappe", "2026-12-12T00:00:00")) ?? ""
                pruef(step.contains("SI_UNIT(.MILLI.,.METRE.)") && step.contains("CYLINDRICAL_SURFACE") && step.contains("MANIFOLD_SOLID_BREP"), "STEP mit mm, Zylinder und Volumenkörper")
                pruef(step.contains("CIRCLE('',#") && step.contains(",12.)") , "STEP-Zahlen mit Dezimalpunkt")
                let pdf = CadPdf.seite(k1, gk, CadVersion(nr: 1, zeit: 0, anlass: "x", bauplan: k1.bauplan, masse: k1.masse, annahmen: []), "12.12.2026, 00:00 Uhr")
                pruef(pdf.starts(with: Data("%PDF-1.4".utf8)) && String(decoding: pdf.suffix(6), as: UTF8.self).contains("%%EOF"), "PDF der Zeichnung (\(pdf.count) Byte)")
                let svg = ZeichnungsBlatt.svg(k1, gk, 1, "12.12.2026, 00:00 Uhr")
                pruef(svg.hasPrefix("<?xml") && svg.contains("Ø24") && svg.contains("<polygon"), "SVG mit Durchmesser und Schnitt")
                let nk = netz(gk)
                let stl = CadDateien.stl(nk, "Kappe")
                pruef(stl.count == 84 + 50 * nk.dreiecke, "STL-Größe \(stl.count) Byte")
                pruef(CadDateien.scad(k1, gk).contains("rotate_extrude()"), "OpenSCAD mit rotate_extrude")
                pruef(ansichten(gk).count == 3 && ansichten(gk).allSatisfy { !$0.elemente.isEmpty }, "3 Ansichten mit Zeichenelementen")
            } else { pruef(false, "Kappe nicht baubar") }
            let k2 = teil(kappe, [("A", 24), ("B", 12), ("C", 20), ("D", nil)])
            pruef(!pruefen(k2).exportbereit && pruefen(k2).ungemessen == ["D"] && geometrie(k2) != nil, "Geschätzte Maße sperren CAD-Dateien, nicht die Vorschau")
            let k3 = teil(kappe, [("A", 10), ("B", 12), ("C", 12), ("D", 5)])
            pruef(pruefen(k3).widersprueche.contains { $0.buchstaben.contains("C") } && geometrie(k3) == nil, "Bohrung größer als Außenmaß ist Widerspruch")
            let lp = teil(.platte(Bauplan.Platte(l: "A", b: "B", h: "C", loecher: [Loch(d: "D", x: "E", y: MITTE)])), [("A", 60), ("B", 20), ("C", 5), ("D", 4), ("E", 10)])
            if let gl = geometrie(lp) {
                pruef(nah(volumen(gl), 6000.0 - Double.pi * 4 * 5, 1e-6) && geschlossen(netz(gl)), "Lochplatte: Volumen und geschlossenes Netz")
                pruef(((try? StepExport.schreiben(gl, "Platte", "x")) ?? "").contains("PLANE"), "STEP der Platte")
            } else { pruef(false, "Lochplatte nicht baubar") }
            var alt = teil(kappe, [("A", 24), ("B", 12), ("C", 20), ("D", nil)])
            alt.vergeben = ["A", "B", "C", "D", "X"]
            let antwort = """
            {"name":"Kappe","erkannt":"Kappe","bauplan":{"typ":"drehteil","stufen":[{"d":"A","h":"B"}],"bohrung_unten":[{"d":"C","t":"D"}],"bohrung_oben":[]},
            "masse":[{"buchstabe":"A","name":"Außen","schaetzung":34,"art":"foto"},{"buchstabe":"B","name":"Höhe","schaetzung":12,"art":"foto"},
            {"buchstabe":"C","name":"Innen","schaetzung":20,"art":"foto"},{"buchstabe":"D","name":"Tiefe","schaetzung":9,"art":"annahme"},
            {"buchstabe":"X","name":"Fase","schaetzung":1,"art":"annahme"}],"annahmen":["Boden geschlossen"],"fragen":[]}
            """
            if let erg = try? CadAstra.uebernehmen(alt, antwort) {
                pruef(erg.entwurf.mass("A")?.wert == 24 && erg.entwurf.mass("D")?.schaetzung == 9, "Astra behält Messwerte, übernimmt Schätzungen")
                pruef(erg.entwurf.mass("X") == nil && erg.entwurf.masse.contains { $0.name == "Fase" && $0.buchstabe == "E" }, "Früher vergebener Buchstabe wird umgelegt (X → E)")
                pruef(erg.hinweise.contains { $0.hasPrefix("A:") } && erg.planNeu, "Abweichung gemessen/Foto gemeldet, Bauplan übernommen")
            } else { pruef(false, "Astra-Antwort nicht übernommen") }
            pruef((try? CadAstra.uebernehmen(alt, "kein json")) == nil, "Unlesbare Astra-Antwort abgelehnt")
            let (e1, v1) = k1.versionSichern("x", jetzt: 1)
            let (e2, v2) = e1.versionSichern("y", jetzt: 2)
            var e3 = e2
            e3.masse = e2.masse.map { var m = $0; if m.buchstabe == "D" { m.wert = 11 }; return m }
            let (_, v3) = e3.versionSichern("z", jetzt: 3)
            pruef(v1 == v2 && v3.nr == 2, "Version nur bei Änderung neu (V\(v1.nr), V\(v2.nr), V\(v3.nr))")
            let durchPlan = Bauplan.drehteil(Bauplan.Drehteil(stufen: [Stufe(d: "A", h: "B")], bohrungUnten: [Bohrung(d: "C", t: DURCH)], bohrungOben: [Bohrung(d: "E", t: "F")]))
            let dm = teil(durchPlan, [("A", 20), ("B", 10), ("C", 5), ("E", 10), ("F", 3)])
            pruef(pruefen(dm).exportbereit && geometrie(dm).map { nah(volumen($0), Double.pi * (100.0 * 10 - 6.25 * 7 - 25.0 * 3), 1e-6) } == true, "Durchgang mit Senkung baubar, richtiges Volumen")
            let falsch = teil(.platte(Bauplan.Platte(l: "A", b: "B", h: "C", loecher: [Loch(d: "D", x: DURCH, y: MITTE)])), [("A", 60), ("B", 20), ("C", 5), ("D", 4)])
            pruef(!pruefen(falsch).widersprueche.isEmpty && geometrie(falsch) == nil, "Platzhalter im falschen Feld sperrt statt abzustürzen")
            var ph = teil(kappe, [("A", 8), ("B", 12), ("C", nil), ("D", 5)])
            ph.masse = ph.masse.map { var m = $0; if m.buchstabe == "C" { m.schaetzung = nil }; return m }
            pruef(pruefen(ph).widersprueche.isEmpty && geometrie(ph) != nil, "Platzhalter erzeugt keinen Scheinwiderspruch")
            // Speicherformat: hin und zurück ohne Verlust
            var voll = e2
            voll.fotos = ["foto_1.jpg"]; voll.fragen = [AstraFrage(text: "Wie tief?", art: "mass")]; voll.verlauf = [Verlaufseintrag(rolle: "frank", text: "Hallo", zeit: 5)]
            voll.erkannt = "Kappe"; voll.idee = "Idee"; voll.ausIdee = true; voll.vergeben = ["A", "Z"]
            let zurueck = jsonObjekt(jsonText(voll.json())).flatMap { Entwurf.aus($0) }
            pruef(zurueck == voll, "Entwurf übersteht Speichern und Laden")
            pruef(naechsterBuchstabe(Set((0..<26).map { String(UnicodeScalar(UInt8(65 + $0))) })) == "AA", "Nach Z kommt AA")
            pruef(fest(12, 3) == "12.000" && fest(0.125, 2) == "0.13" && StepExport.r(12) == "12." && StepExport.r(-0.0000000000001) == "0.", "Festkomma und STEP-Zahlen")

            // 8. Zahlenformat wie am Handy
            pruef(mm(24.5) == "24,5" && mm(80) == "80" && mm(0.125) == "0,13" && mm(-0.001) == "0", "mm(): 24,5 · 80 · 0,13 · 0")
            pruef(CadDateien.zahl(12.0) == "12" && CadDateien.zahl(1.23456) == "1.235", "3MF-Zahlen: 12 · 1.235")
            return ok
        }
    }
}
