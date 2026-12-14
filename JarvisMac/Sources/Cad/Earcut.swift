import Foundation

/**
 * Zerlegt ein Vieleck mit Löchern in Dreiecke (Ohrenschneiden mit Lochbrücken, nach dem bekannten Earcut-Verfahren von Mapbox,
 * ohne dessen Beschleunigungsraster). Für die Deckflächen einer Platte mit Bohrungen. Port von Earcut.kt.
 * [xy]: x0, y0, x1, y1 …; [loecher]: Startindex (Punktnummer) jedes Lochs. Rückgabe: Punktnummern je Dreieck.
 */
extension Cad {
    final class Earcut {
        private final class Knoten {
            let i: Int
            let x: Double
            let y: Double
            var prev: Knoten!
            var next: Knoten!
            var steiner = false
            init(_ i: Int, _ x: Double, _ y: Double) { self.i = i; self.x = x; self.y = y }
        }

        /// Alle angelegten Knoten: Am Ende werden die Ringverweise gelöst, sonst hielten sie sich gegenseitig fest.
        private var alle: [Knoten] = []

        static func dreiecke(_ xy: [Double], _ loecher: [Int]) -> [Int] {
            let e = Earcut()
            defer { for k in e.alle { k.prev = nil; k.next = nil } }
            return e.zerlegen(xy, loecher)
        }

        private func zerlegen(_ xy: [Double], _ loecher: [Int]) -> [Int] {
            let aussenEnde = !loecher.isEmpty ? loecher[0] * 2 : xy.count
            guard var aussen = liste(xy, 0, aussenEnde, true) else { return [] }
            var tris: [Int] = []
            if aussen.next === aussen.prev { return [] }
            if !loecher.isEmpty { aussen = loecherEinbinden(xy, loecher, aussen) }
            schneiden(aussen, &tris, 0)
            return tris
        }

        private func flaeche(_ xy: [Double], _ start: Int, _ ende: Int) -> Double {
            var s = 0.0
            var j = ende - 2
            var i = start
            while i < ende { s += (xy[j] - xy[i]) * (xy[i + 1] + xy[j + 1]); j = i; i += 2 }
            return s
        }

        private func liste(_ xy: [Double], _ start: Int, _ ende: Int, _ uhrzeiger: Bool) -> Knoten? {
            var last: Knoten? = nil
            if uhrzeiger == (flaeche(xy, start, ende) > 0) {
                var i = start; while i < ende { last = einfuegen(i / 2, xy[i], xy[i + 1], last); i += 2 }
            } else {
                var i = ende - 2; while i >= start { last = einfuegen(i / 2, xy[i], xy[i + 1], last); i -= 2 }
            }
            if let l = last, gleich(l, l.next) { entfernen(l); last = l.next }
            return last
        }

        private func filtern(_ start: Knoten, _ endeArg: Knoten? = nil) -> Knoten {
            var ende = endeArg ?? start
            var p = start
            var nochmal: Bool
            repeat {
                nochmal = false
                if !p.steiner && (gleich(p, p.next) || fl(p.prev, p, p.next) == 0.0) {
                    entfernen(p)
                    p = p.prev; ende = p
                    if p === p.next { break }
                    nochmal = true
                } else { p = p.next }
            } while nochmal || p !== ende
            return ende
        }

        private func schneiden(_ startOhr: Knoten?, _ tris: inout [Int], _ durchgang: Int) {
            guard var ohr = startOhr else { return }
            var stop = ohr
            while ohr.prev !== ohr.next {
                let prev = ohr.prev!, next = ohr.next!
                if istOhr(ohr) {
                    tris.append(prev.i); tris.append(ohr.i); tris.append(next.i)
                    entfernen(ohr)
                    ohr = next.next; stop = next.next
                    continue
                }
                ohr = next
                if ohr === stop {
                    switch durchgang {
                    case 0: schneiden(filtern(ohr), &tris, 1)
                    case 1: schneiden(schnitteHeilen(filtern(ohr), &tris), &tris, 2)
                    default: teilen(ohr, &tris)
                    }
                    break
                }
            }
        }

        private func istOhr(_ ohr: Knoten) -> Bool {
            let a = ohr.prev!, b = ohr, c = ohr.next!
            if fl(a, b, c) >= 0 { return false }
            var p = c.next!
            while p !== a {
                if imDreieck(a.x, a.y, b.x, b.y, c.x, c.y, p.x, p.y) && !(gleich(p, a) || gleich(p, c)) && fl(p.prev, p, p.next) >= 0 { return false }
                p = p.next
            }
            return true
        }

        private func schnitteHeilen(_ startArg: Knoten, _ tris: inout [Int]) -> Knoten {
            var start = startArg
            var p = start
            repeat {
                let a = p.prev!, b = p.next.next!
                if !gleich(a, b) && schneidet(a, p, p.next, b) && lokalInnen(a, b) && lokalInnen(b, a) {
                    tris.append(a.i); tris.append(p.i); tris.append(b.i)
                    entfernen(p); entfernen(p.next)
                    p = b; start = b
                }
                p = p.next
            } while p !== start
            return filtern(p)
        }

        private func teilen(_ start: Knoten, _ tris: inout [Int]) {
            var a = start
            repeat {
                var b = a.next.next!
                while b !== a.prev {
                    if a.i != b.i && gueltigeDiagonale(a, b) {
                        var c = trennen(a, b)
                        a = filtern(a, a.next)
                        c = filtern(c, c.next)
                        schneiden(a, &tris, 0)
                        schneiden(c, &tris, 0)
                        return
                    }
                    b = b.next
                }
                a = a.next
            } while a !== start
        }

        private func loecherEinbinden(_ xy: [Double], _ loecher: [Int], _ aussenArg: Knoten) -> Knoten {
            var aussen = aussenArg
            var warteschlange: [Knoten] = []
            for k in loecher.indices {
                let start = loecher[k] * 2
                let ende = k < loecher.count - 1 ? loecher[k + 1] * 2 : xy.count
                guard let l = liste(xy, start, ende, false) else { continue }
                if l === l.next { l.steiner = true }
                warteschlange.append(linkester(l))
            }
            // stabil nach x sortiert wie Kotlin sortBy
            warteschlange = warteschlange.enumerated().sorted { a, b in a.element.x != b.element.x ? a.element.x < b.element.x : a.offset < b.offset }.map { $0.element }
            for loch in warteschlange { aussen = lochEinbinden(loch, aussen) }
            return aussen
        }

        private func lochEinbinden(_ loch: Knoten, _ aussen: Knoten) -> Knoten {
            guard let bruecke = bruecke(loch, aussen) else { return aussen }
            let rueck = trennen(bruecke, loch)
            _ = filtern(rueck, rueck.next)
            return filtern(bruecke, bruecke.next)
        }

        private func bruecke(_ loch: Knoten, _ aussen: Knoten) -> Knoten? {
            var p = aussen
            let hx = loch.x, hy = loch.y
            var qx = -Double.infinity
            var m: Knoten? = nil
            repeat {
                if hy <= p.y && hy >= p.next.y && p.next.y != p.y {
                    let x = p.x + (hy - p.y) * (p.next.x - p.x) / (p.next.y - p.y)
                    if x <= hx && x > qx {
                        qx = x
                        m = p.x < p.next.x ? p : p.next
                        if x == hx { return m }
                    }
                }
                p = p.next
            } while p !== aussen
            guard var mm = m else { return nil }
            let stop = mm
            let mx = mm.x, my = mm.y
            var tanMin = Double.infinity
            p = mm
            repeat {
                if hx >= p.x && p.x >= mx && hx != p.x &&
                    imDreieck(hy < my ? hx : qx, hy, mx, my, hy < my ? qx : hx, hy, p.x, p.y) {
                    let tan = abs(hy - p.y) / (hx - p.x)
                    if lokalInnen(p, loch) && (tan < tanMin || (tan == tanMin && (p.x > mm.x || (p.x == mm.x && sektorInSektor(mm, p))))) {
                        mm = p; tanMin = tan
                    }
                }
                p = p.next
            } while p !== stop
            return mm
        }

        private func sektorInSektor(_ m: Knoten, _ p: Knoten) -> Bool { fl(m.prev, m, p.prev) < 0 && fl(p.next, m, m.next) < 0 }

        private func linkester(_ start: Knoten) -> Knoten {
            var p = start, l = start
            repeat { if p.x < l.x || (p.x == l.x && p.y < l.y) { l = p }; p = p.next } while p !== start
            return l
        }

        private func gueltigeDiagonale(_ a: Knoten, _ b: Knoten) -> Bool {
            guard a.next.i != b.i && a.prev.i != b.i && !schneidetVieleck(a, b) else { return false }
            let innen = lokalInnen(a, b) && lokalInnen(b, a) && mitteInnen(a, b) && (fl(a.prev, a, b.prev) != 0.0 || fl(a, b.prev, b) != 0.0)
            let gleichPunkt = gleich(a, b) && fl(a.prev, a, a.next) > 0 && fl(b.prev, b, b.next) > 0
            return innen || gleichPunkt
        }

        /// Kotlin `a(p, q, r)`: doppelte Dreiecksfläche mit Vorzeichen (umbenannt, weil Swift lokale `a` sonst verwechselt).
        private func fl(_ p: Knoten, _ q: Knoten, _ r: Knoten) -> Double { (q.y - p.y) * (r.x - q.x) - (q.x - p.x) * (r.y - q.y) }
        private func gleich(_ p: Knoten, _ q: Knoten) -> Bool { p.x == q.x && p.y == q.y }
        private func vz(_ x: Double) -> Int { x > 0 ? 1 : x < 0 ? -1 : 0 }

        private func schneidet(_ p1: Knoten, _ q1: Knoten, _ p2: Knoten, _ q2: Knoten) -> Bool {
            let o1 = vz(fl(p1, q1, p2)), o2 = vz(fl(p1, q1, q2)), o3 = vz(fl(p2, q2, p1)), o4 = vz(fl(p2, q2, q1))
            if o1 != o2 && o3 != o4 { return true }
            if o1 == 0 && aufStrecke(p1, p2, q1) { return true }
            if o2 == 0 && aufStrecke(p1, q2, q1) { return true }
            if o3 == 0 && aufStrecke(p2, p1, q2) { return true }
            if o4 == 0 && aufStrecke(p2, q1, q2) { return true }
            return false
        }

        private func aufStrecke(_ p: Knoten, _ q: Knoten, _ r: Knoten) -> Bool {
            q.x <= max(p.x, r.x) && q.x >= min(p.x, r.x) && q.y <= max(p.y, r.y) && q.y >= min(p.y, r.y)
        }

        private func schneidetVieleck(_ a: Knoten, _ b: Knoten) -> Bool {
            var p = a
            repeat {
                if p.i != a.i && p.next.i != a.i && p.i != b.i && p.next.i != b.i && schneidet(p, p.next, a, b) { return true }
                p = p.next
            } while p !== a
            return false
        }

        private func lokalInnen(_ a: Knoten, _ b: Knoten) -> Bool {
            if fl(a.prev, a, a.next) < 0 { return fl(a, b, a.next) >= 0 && fl(a, a.prev, b) >= 0 }
            return fl(a, b, a.prev) < 0 || fl(a, a.next, b) < 0
        }

        private func mitteInnen(_ a: Knoten, _ b: Knoten) -> Bool {
            var p = a
            var innen = false
            let px = (a.x + b.x) / 2, py = (a.y + b.y) / 2
            repeat {
                if ((p.y > py) != (p.next.y > py)) && p.next.y != p.y && (px < (p.next.x - p.x) * (py - p.y) / (p.next.y - p.y) + p.x) { innen.toggle() }
                p = p.next
            } while p !== a
            return innen
        }

        private func trennen(_ a: Knoten, _ b: Knoten) -> Knoten {
            let a2 = Knoten(a.i, a.x, a.y), b2 = Knoten(b.i, b.x, b.y)
            alle.append(a2); alle.append(b2)
            let an = a.next!, bp = b.prev!
            a.next = b; b.prev = a
            a2.next = an; an.prev = a2
            b2.next = a2; a2.prev = b2
            bp.next = b2; b2.prev = bp
            return b2
        }

        private func einfuegen(_ i: Int, _ x: Double, _ y: Double, _ last: Knoten?) -> Knoten {
            let p = Knoten(i, x, y)
            alle.append(p)
            if let last {
                p.next = last.next; p.prev = last; last.next.prev = p; last.next = p
            } else { p.prev = p; p.next = p }
            return p
        }

        private func entfernen(_ p: Knoten) { p.next.prev = p.prev; p.prev.next = p.next }

        private func imDreieck(_ ax: Double, _ ay: Double, _ bx: Double, _ by: Double, _ cx: Double, _ cy: Double, _ px: Double, _ py: Double) -> Bool {
            (cx - px) * (ay - py) >= (ax - px) * (cy - py) &&
                (ax - px) * (by - py) >= (bx - px) * (ay - py) &&
                (bx - px) * (cy - py) >= (cx - px) * (by - py)
        }
    }
}
