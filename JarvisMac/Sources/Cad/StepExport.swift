import Foundation

/// STEP AP214 (ISO 10303-21) mit echter Randflächen-Geometrie: Ebenen und Zylinder, Kreise und Geraden, geschlossene Hülle
/// (MANIFOLD_SOLID_BREP), Einheit Millimeter. Kein Dreiecksnetz. Vollkreise tragen eine Naht wie bei üblichen CAD-Kernen.
/// Der Text ist reines ASCII (Nicht-ASCII als \X2\…\X0\); als Datei wie am Handy in ISO-8859-1 schreiben.
/// Port von Jarvis/app/.../cad/StepExport.kt (über JarvisWindows/Sources/Cad/StepExport.cs).
extension Cad {
    enum StepExport {
        struct Fehler: LocalizedError { let text: String; var errorDescription: String? { text } }

        static func schreiben(_ g: Geometrie, _ name: String, _ zeitstempel: String) throws -> String {
            let s = Schreiber()
            let flaechen: [Int]
            switch g.plan {
            case .drehteil(let p): flaechen = s.drehteil(drehprofil(p, g.werte))
            case .platte(let p): flaechen = s.platte(p, g.werte)
            // Freiformen bestehen aus einem Dreiecksnetz, nicht aus Ebenen und Zylindern: dafür gibt es kein STEP.
            case .freiform: throw Fehler(text: "STEP gibt es für Freiformen nicht.")
            }
            return s.datei(flaechen, name, zeitstempel)
        }

        private static let X = [1.0, 0.0, 0.0]
        private static let Y = [0.0, 1.0, 0.0]
        private static let Z = [0.0, 0.0, 1.0]
        private static func d(_ x: Double, _ y: Double, _ z: Double) -> [Double] { [x, y, z] }

        /// STEP-Zahl: immer mit Dezimalpunkt.
        static func r(_ x: Double) -> String {
            let v = abs(x) < 1e-12 ? 0.0 : x
            var t = Substring(fest(v, 9))
            while t.last == "0" { t.removeLast() }
            return String(t)
        }

        /// STEP-Zeichenkette: Hochkomma verdoppelt, Nicht-ASCII als \X2\…\X0\.
        static func text(_ s: String) -> String {
            var b = ""
            for c in s.utf16 {
                if c == 0x27 { b += "''" }
                else if c == 0x5C { b += "\\\\" }
                else if c >= 32 && c <= 126 { b += String(UnicodeScalar(UInt8(c))) }
                else { b += "\\X2\\" + String(format: "%04X", Int(c)) + "\\X0\\" }
            }
            return b
        }

        private final class Schreiber {
            private var daten = ""
            private var n = 0
            private var richtungen: [String: Int] = [:]

            @discardableResult
            func e(_ text: String) -> Int { n += 1; daten += "#\(n)=\(text);\n"; return n }

            func pt(_ x: Double, _ y: Double, _ z: Double) -> Int { e("CARTESIAN_POINT('',(\(r(x)),\(r(y)),\(r(z))))") }

            func dir(_ x: Double, _ y: Double, _ z: Double) -> Int {
                let k = "\(r(x)),\(r(y)),\(r(z))"
                if let v = richtungen[k] { return v }
                let neu = e("DIRECTION('',(\(k)))")
                richtungen[k] = neu
                return neu
            }

            func ax(_ o: [Double], _ z: [Double], _ x: [Double]) -> Int {
                let p = pt(o[0], o[1], o[2]), dz = dir(z[0], z[1], z[2]), dx = dir(x[0], x[1], x[2])
                return e("AXIS2_PLACEMENT_3D('',#\(p),#\(dz),#\(dx))")
            }

            func vertex(_ x: Double, _ y: Double, _ z: Double) -> Int { let p = pt(x, y, z); return e("VERTEX_POINT('',#\(p))") }

            func kreisKante(_ mx: Double, _ my: Double, _ z: Double, _ rad: Double, _ v: Int) -> Int {
                let a = ax(d(mx, my, z), Z, X)
                let c = e("CIRCLE('',#\(a),\(r(rad)))")
                return e("EDGE_CURVE('',#\(v),#\(v),#\(c),.T.)")
            }

            func gerade(_ von: [Double], _ bis: [Double], _ va: Int, _ vb: Int) -> Int {
                let dx = bis[0] - von[0], dy = bis[1] - von[1], dz = bis[2] - von[2]
                let l = hypot(hypot(dx, dy), dz)
                let richtung = dir(dx / l, dy / l, dz / l)
                let vec = e("VECTOR('',#\(richtung),\(r(l)))")
                let p = pt(von[0], von[1], von[2])
                let line = e("LINE('',#\(p),#\(vec))")
                return e("EDGE_CURVE('',#\(va),#\(vb),#\(line),.T.)")
            }

            func schleife(_ kanten: [(Int, Bool)]) -> Int {
                let oe = kanten.map { (k, vor) in e("ORIENTED_EDGE('',*,*,#\(k),\(vor ? ".T." : ".F."))") }
                return e("EDGE_LOOP('',(\(oe.map { "#\($0)" }.joined(separator: ","))))")
            }

            func flaeche(_ aussen: Int, _ innen: [Int], _ flaeche: Int, _ gleich: Bool) -> Int {
                var grenzen = [e("FACE_OUTER_BOUND('',#\(aussen),.T.)")]
                for i in innen { grenzen.append(e("FACE_BOUND('',#\(i),.T.)")) }
                return e("ADVANCED_FACE('',(\(grenzen.map { "#\($0)" }.joined(separator: ","))),#\(flaeche),\(gleich ? ".T." : ".F."))")
            }

            func ebene(_ o: [Double], _ normale: [Double], _ x: [Double]) -> Int { let a = ax(o, normale, x); return e("PLANE('',#\(a))") }

            func zylinder(_ mx: Double, _ my: Double, _ rad: Double) -> Int { let a = ax(d(mx, my, 0), Z, X); return e("CYLINDRICAL_SURFACE('',#\(a),\(r(rad)))") }

            /// Drehteil: jede Profilkante wird eine Ebene (Ring/Scheibe) oder ein Zylinder; jede Ecke mit r > 0 ein Vollkreis.
            func drehteil(_ profil: [ProfilSeg]) -> [Int] {
                var kreise: [Int: Int] = [:]     // Profilecke -> Kreiskante
                var ecken: [Int: Int] = [:]      // Profilecke -> Vertex
                for (i, s) in profil.enumerated() where s.a.r.v > EPS {
                    let v = vertex(s.a.r.v, 0, s.a.z.v)
                    ecken[i] = v
                    kreise[i] = kreisKante(0, 0, s.a.z.v, s.a.r.v, v)
                }
                let n = profil.count
                var flaechen: [Int] = []
                for (i, s) in profil.enumerated() {
                    if s.achse { continue }
                    let j = (i + 1) % n
                    if s.senkrecht {
                        let rad = s.a.r.v
                        let hoch = s.b.z.v > s.a.z.v
                        let unten = hoch ? i : j
                        let oben = hoch ? j : i
                        let zu = min(s.a.z.v, s.b.z.v), zo = max(s.a.z.v, s.b.z.v)
                        let naht = gerade(d(rad, 0, zu), d(rad, 0, zo), ecken[unten]!, ecken[oben]!)
                        let ku = kreise[unten]!, ko = kreise[oben]!
                        let loop = hoch ? schleife([(ku, true), (naht, true), (ko, false), (naht, false)])
                            : schleife([(naht, true), (ko, true), (naht, false), (ku, false)])
                        flaechen.append(flaeche(loop, [], zylinder(0, 0, rad), hoch))
                    } else {
                        let z = s.a.z.v
                        let nachAussen = s.b.r.v > s.a.r.v
                        let nz = nachAussen ? -1.0 : 1.0
                        let aussenEcke = s.a.r.v > s.b.r.v ? i : j
                        let innenEcke = s.a.r.v > s.b.r.v ? j : i
                        let aussen = schleife([(kreise[aussenEcke]!, nz > 0)])
                        let innen = kreise[innenEcke].map { [schleife([($0, nz < 0)])] } ?? []
                        flaechen.append(flaeche(aussen, innen, ebene(d(0, 0, z), d(0, 0, nz), X), true))
                    }
                }
                return flaechen
            }

            /// Platte: sechs Ebenen, Löcher als Zylinder mit Kreisen in Deck- und Bodenfläche.
            func platte(_ p: Bauplan.Platte, _ v: [String: Double]) -> [Int] {
                let l = v[p.l]!, b = v[p.b]!, h = v[p.h]!
                func ecke(_ k: Int) -> [Double] { d(k & 1 != 0 ? l : 0, k & 2 != 0 ? b : 0, k & 4 != 0 ? h : 0) }
                var vtx = [Int](repeating: 0, count: 8)
                for i in 0..<8 { let c = ecke(i); vtx[i] = vertex(c[0], c[1], c[2]) }
                struct Paar: Hashable { let a: Int; let b: Int }
                var kanten: [Paar: Int] = [:]
                func kante(_ a: Int, _ c: Int) -> (Int, Bool) {
                    let key = a < c ? Paar(a: a, b: c) : Paar(a: c, b: a)
                    let k: Int
                    if let vorhanden = kanten[key] { k = vorhanden } else { k = gerade(ecke(key.a), ecke(key.b), vtx[key.a], vtx[key.b]); kanten[key] = k }
                    return (k, a < c)
                }
                func ring(_ idx: [Int]) -> Int { schleife(idx.indices.map { i in kante(idx[i], idx[(i + 1) % idx.count]) }) }
                var loecher: [(ku: Int, ko: Int, wand: Int)] = []
                for lo in p.loecher {
                    let (x, y) = lochMitte(lo, l, b, v)!
                    let rad = v[lo.d]! / 2
                    let vu = vertex(x + rad, y, 0), vo = vertex(x + rad, y, h)
                    let ku = kreisKante(x, y, 0, rad, vu), ko = kreisKante(x, y, h, rad, vo)
                    let naht = gerade(d(x + rad, y, 0), d(x + rad, y, h), vu, vo)
                    let wand = flaeche(schleife([(naht, true), (ko, true), (naht, false), (ku, false)]), [], zylinder(x, y, rad), false)
                    loecher.append((ku, ko, wand))
                }
                var flaechen: [Int] = []
                flaechen.append(flaeche(ring([0, 2, 3, 1]), loecher.map { schleife([($0.ku, true)]) }, ebene(d(0, 0, 0), d(0, 0, -1), X), true))
                flaechen.append(flaeche(ring([4, 5, 7, 6]), loecher.map { schleife([($0.ko, false)]) }, ebene(d(0, 0, h), Z, X), true))
                flaechen.append(flaeche(ring([0, 1, 5, 4]), [], ebene(d(0, 0, 0), d(0, -1, 0), X), true))
                flaechen.append(flaeche(ring([2, 6, 7, 3]), [], ebene(d(0, b, 0), d(0, 1, 0), X), true))
                flaechen.append(flaeche(ring([0, 4, 6, 2]), [], ebene(d(0, 0, 0), d(-1, 0, 0), Y), true))
                flaechen.append(flaeche(ring([1, 3, 7, 5]), [], ebene(d(l, 0, 0), d(1, 0, 0), Y), true))
                for lo in loecher { flaechen.append(lo.wand) }
                return flaechen
            }

            func datei(_ flaechen: [Int], _ name: String, _ zeit: String) -> String {
                let huelle = e("CLOSED_SHELL('',(\(flaechen.map { "#\($0)" }.joined(separator: ","))))")
                let koerper = e("MANIFOLD_SOLID_BREP('\(text(name))',#\(huelle))")
                let mm = e("(LENGTH_UNIT() NAMED_UNIT(*) SI_UNIT(.MILLI.,.METRE.))")
                let rad = e("(NAMED_UNIT(*) PLANE_ANGLE_UNIT() SI_UNIT($,.RADIAN.))")
                let sr = e("(NAMED_UNIT(*) SI_UNIT($,.STERADIAN.) SOLID_ANGLE_UNIT())")
                let gen = e("UNCERTAINTY_MEASURE_WITH_UNIT(LENGTH_MEASURE(1.E-06),#\(mm),'distance_accuracy_value','Genauigkeit')")
                let ctx = e("(GEOMETRIC_REPRESENTATION_CONTEXT(3) GLOBAL_UNCERTAINTY_ASSIGNED_CONTEXT((#\(gen))) " +
                            "GLOBAL_UNIT_ASSIGNED_CONTEXT((#\(mm),#\(rad),#\(sr))) REPRESENTATION_CONTEXT('Context3D','3D-Kontext, Millimeter'))")
                let ursprung = ax(d(0, 0, 0), Z, X)
                let darst = e("ADVANCED_BREP_SHAPE_REPRESENTATION('\(text(name))',(#\(ursprung),#\(koerper)),#\(ctx))")
                let appCtx = e("APPLICATION_CONTEXT('core data for automotive mechanical design processes')")
                e("APPLICATION_PROTOCOL_DEFINITION('international standard','automotive_design',2000,#\(appCtx))")
                let prodCtx = e("PRODUCT_CONTEXT('',#\(appCtx),'mechanical')")
                let produkt = e("PRODUCT('\(text(name))','\(text(name))','CAD Skill (Jarvis)',(#\(prodCtx)))")
                e("PRODUCT_RELATED_PRODUCT_CATEGORY('part',$,(#\(produkt)))")
                let form = e("PRODUCT_DEFINITION_FORMATION('','',#\(produkt))")
                let defCtx = e("PRODUCT_DEFINITION_CONTEXT('part definition',#\(appCtx),'design')")
                let def = e("PRODUCT_DEFINITION('design','',#\(form),#\(defCtx))")
                let shape = e("PRODUCT_DEFINITION_SHAPE('','',#\(def))")
                e("SHAPE_DEFINITION_REPRESENTATION(#\(shape),#\(darst))")
                return "ISO-10303-21;\nHEADER;\n" +
                    "FILE_DESCRIPTION(('CAD Skill - \(text(name)) - Masse in mm'),'2;1');\n" +
                    "FILE_NAME('\(text(name)).step','\(zeit)',('Jarvis'),(''),'Jarvis CAD Skill','Jarvis','');\n" +
                    "FILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));\nENDSEC;\nDATA;\n" +
                    daten + "ENDSEC;\nEND-ISO-10303-21;\n"
            }
        }
    }
}
