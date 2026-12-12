package de.frank.jarvis.cad

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Zerlegt ein Vieleck mit Löchern in Dreiecke (Ohrenschneiden mit Lochbrücken, nach dem bekannten Earcut-Verfahren von Mapbox,
 * ohne dessen Beschleunigungsraster). Für die Deckflächen einer Platte mit Bohrungen.
 * [xy]: x0, y0, x1, y1 …; [loecher]: Startindex (Punktnummer) jedes Lochs. Rückgabe: Punktnummern je Dreieck.
 */
object Earcut {
    private class Knoten(val i: Int, val x: Double, val y: Double) {
        lateinit var prev: Knoten
        lateinit var next: Knoten
        var steiner = false
    }

    fun dreiecke(xy: DoubleArray, loecher: IntArray): IntArray {
        val aussenEnde = if (loecher.isNotEmpty()) loecher[0] * 2 else xy.size
        var aussen = liste(xy, 0, aussenEnde, true) ?: return IntArray(0)
        val tris = ArrayList<Int>()
        if (aussen.next === aussen.prev) return IntArray(0)
        if (loecher.isNotEmpty()) aussen = loecherEinbinden(xy, loecher, aussen)
        schneiden(aussen, tris, 0)
        return tris.toIntArray()
    }

    private fun flaeche(xy: DoubleArray, start: Int, ende: Int): Double {
        var s = 0.0
        var j = ende - 2
        var i = start
        while (i < ende) { s += (xy[j] - xy[i]) * (xy[i + 1] + xy[j + 1]); j = i; i += 2 }
        return s
    }

    private fun liste(xy: DoubleArray, start: Int, ende: Int, uhrzeiger: Boolean): Knoten? {
        var last: Knoten? = null
        if (uhrzeiger == (flaeche(xy, start, ende) > 0)) {
            var i = start; while (i < ende) { last = einfuegen(i / 2, xy[i], xy[i + 1], last); i += 2 }
        } else {
            var i = ende - 2; while (i >= start) { last = einfuegen(i / 2, xy[i], xy[i + 1], last); i -= 2 }
        }
        if (last != null && gleich(last, last.next)) { entfernen(last); last = last.next }
        return last
    }

    private fun filtern(start: Knoten, endeArg: Knoten? = null): Knoten {
        var ende = endeArg ?: start
        var p = start
        var nochmal: Boolean
        do {
            nochmal = false
            if (!p.steiner && (gleich(p, p.next) || a(p.prev, p, p.next) == 0.0)) {
                entfernen(p)
                p = p.prev; ende = p
                if (p === p.next) break
                nochmal = true
            } else p = p.next
        } while (nochmal || p !== ende)
        return ende
    }

    private fun schneiden(startOhr: Knoten?, tris: MutableList<Int>, durchgang: Int) {
        var ohr = startOhr ?: return
        var stop = ohr
        while (ohr.prev !== ohr.next) {
            val prev = ohr.prev; val next = ohr.next
            if (istOhr(ohr)) {
                tris += prev.i; tris += ohr.i; tris += next.i
                entfernen(ohr)
                ohr = next.next; stop = next.next
                continue
            }
            ohr = next
            if (ohr === stop) {
                when (durchgang) {
                    0 -> schneiden(filtern(ohr), tris, 1)
                    1 -> schneiden(schnitteHeilen(filtern(ohr), tris), tris, 2)
                    else -> teilen(ohr, tris)
                }
                break
            }
        }
    }

    private fun istOhr(ohr: Knoten): Boolean {
        val a = ohr.prev; val b = ohr; val c = ohr.next
        if (a(a, b, c) >= 0) return false
        var p = c.next
        while (p !== a) {
            if (imDreieck(a.x, a.y, b.x, b.y, c.x, c.y, p.x, p.y) && !(gleich(p, a) || gleich(p, c)) && a(p.prev, p, p.next) >= 0) return false
            p = p.next
        }
        return true
    }

    private fun schnitteHeilen(startArg: Knoten, tris: MutableList<Int>): Knoten {
        var start = startArg
        var p = start
        do {
            val a = p.prev; val b = p.next.next
            if (!gleich(a, b) && schneidet(a, p, p.next, b) && lokalInnen(a, b) && lokalInnen(b, a)) {
                tris += a.i; tris += p.i; tris += b.i
                entfernen(p); entfernen(p.next)
                p = b; start = b
            }
            p = p.next
        } while (p !== start)
        return filtern(p)
    }

    private fun teilen(start: Knoten, tris: MutableList<Int>) {
        var a = start
        do {
            var b = a.next.next
            while (b !== a.prev) {
                if (a.i != b.i && gueltigeDiagonale(a, b)) {
                    var c = trennen(a, b)
                    a = filtern(a, a.next)
                    c = filtern(c, c.next)
                    schneiden(a, tris, 0)
                    schneiden(c, tris, 0)
                    return
                }
                b = b.next
            }
            a = a.next
        } while (a !== start)
    }

    private fun loecherEinbinden(xy: DoubleArray, loecher: IntArray, aussenArg: Knoten): Knoten {
        var aussen = aussenArg
        val warteschlange = ArrayList<Knoten>()
        for (k in loecher.indices) {
            val start = loecher[k] * 2
            val ende = if (k < loecher.size - 1) loecher[k + 1] * 2 else xy.size
            val l = liste(xy, start, ende, false) ?: continue
            if (l === l.next) l.steiner = true
            warteschlange += linkester(l)
        }
        warteschlange.sortBy { it.x }
        for (loch in warteschlange) aussen = lochEinbinden(loch, aussen)
        return aussen
    }

    private fun lochEinbinden(loch: Knoten, aussen: Knoten): Knoten {
        val bruecke = bruecke(loch, aussen) ?: return aussen
        val rueck = trennen(bruecke, loch)
        filtern(rueck, rueck.next)
        return filtern(bruecke, bruecke.next)
    }

    private fun bruecke(loch: Knoten, aussen: Knoten): Knoten? {
        var p = aussen
        val hx = loch.x; val hy = loch.y
        var qx = Double.NEGATIVE_INFINITY
        var m: Knoten? = null
        do {
            if (hy <= p.y && hy >= p.next.y && p.next.y != p.y) {
                val x = p.x + (hy - p.y) * (p.next.x - p.x) / (p.next.y - p.y)
                if (x <= hx && x > qx) {
                    qx = x
                    m = if (p.x < p.next.x) p else p.next
                    if (x == hx) return m
                }
            }
            p = p.next
        } while (p !== aussen)
        if (m == null) return null
        val stop = m
        val mx = m.x; val my = m.y
        var tanMin = Double.POSITIVE_INFINITY
        p = m
        do {
            if (hx >= p.x && p.x >= mx && hx != p.x &&
                imDreieck(if (hy < my) hx else qx, hy, mx, my, if (hy < my) qx else hx, hy, p.x, p.y)
            ) {
                val tan = abs(hy - p.y) / (hx - p.x)
                if (lokalInnen(p, loch) && (tan < tanMin || (tan == tanMin && (p.x > m!!.x || (p.x == m.x && sektorInSektor(m, p)))))) {
                    m = p; tanMin = tan
                }
            }
            p = p.next
        } while (p !== stop)
        return m
    }

    private fun sektorInSektor(m: Knoten, p: Knoten) = a(m.prev, m, p.prev) < 0 && a(p.next, m, m.next) < 0

    private fun linkester(start: Knoten): Knoten {
        var p = start; var l = start
        do { if (p.x < l.x || (p.x == l.x && p.y < l.y)) l = p; p = p.next } while (p !== start)
        return l
    }

    private fun gueltigeDiagonale(a: Knoten, b: Knoten): Boolean =
        a.next.i != b.i && a.prev.i != b.i && !schneidetVieleck(a, b) &&
            ((lokalInnen(a, b) && lokalInnen(b, a) && mitteInnen(a, b) && (a(a.prev, a, b.prev) != 0.0 || a(a, b.prev, b) != 0.0)) ||
                (gleich(a, b) && a(a.prev, a, a.next) > 0 && a(b.prev, b, b.next) > 0))

    private fun a(p: Knoten, q: Knoten, r: Knoten) = (q.y - p.y) * (r.x - q.x) - (q.x - p.x) * (r.y - q.y)
    private fun gleich(p: Knoten, q: Knoten) = p.x == q.x && p.y == q.y
    private fun vz(x: Double) = if (x > 0) 1 else if (x < 0) -1 else 0

    private fun schneidet(p1: Knoten, q1: Knoten, p2: Knoten, q2: Knoten): Boolean {
        val o1 = vz(a(p1, q1, p2)); val o2 = vz(a(p1, q1, q2)); val o3 = vz(a(p2, q2, p1)); val o4 = vz(a(p2, q2, q1))
        if (o1 != o2 && o3 != o4) return true
        if (o1 == 0 && aufStrecke(p1, p2, q1)) return true
        if (o2 == 0 && aufStrecke(p1, q2, q1)) return true
        if (o3 == 0 && aufStrecke(p2, p1, q2)) return true
        if (o4 == 0 && aufStrecke(p2, q1, q2)) return true
        return false
    }

    private fun aufStrecke(p: Knoten, q: Knoten, r: Knoten) =
        q.x <= max(p.x, r.x) && q.x >= min(p.x, r.x) && q.y <= max(p.y, r.y) && q.y >= min(p.y, r.y)

    private fun schneidetVieleck(a: Knoten, b: Knoten): Boolean {
        var p = a
        do {
            if (p.i != a.i && p.next.i != a.i && p.i != b.i && p.next.i != b.i && schneidet(p, p.next, a, b)) return true
            p = p.next
        } while (p !== a)
        return false
    }

    private fun lokalInnen(a: Knoten, b: Knoten) =
        if (a(a.prev, a, a.next) < 0) a(a, b, a.next) >= 0 && a(a, a.prev, b) >= 0
        else a(a, b, a.prev) < 0 || a(a, a.next, b) < 0

    private fun mitteInnen(a: Knoten, b: Knoten): Boolean {
        var p = a
        var innen = false
        val px = (a.x + b.x) / 2; val py = (a.y + b.y) / 2
        do {
            if (((p.y > py) != (p.next.y > py)) && p.next.y != p.y && (px < (p.next.x - p.x) * (py - p.y) / (p.next.y - p.y) + p.x)) innen = !innen
            p = p.next
        } while (p !== a)
        return innen
    }

    private fun trennen(a: Knoten, b: Knoten): Knoten {
        val a2 = Knoten(a.i, a.x, a.y); val b2 = Knoten(b.i, b.x, b.y)
        val an = a.next; val bp = b.prev
        a.next = b; b.prev = a
        a2.next = an; an.prev = a2
        b2.next = a2; a2.prev = b2
        bp.next = b2; b2.prev = bp
        return b2
    }

    private fun einfuegen(i: Int, x: Double, y: Double, last: Knoten?): Knoten {
        val p = Knoten(i, x, y)
        if (last == null) { p.prev = p; p.next = p }
        else { p.next = last.next; p.prev = last; last.next.prev = p; last.next = p }
        return p
    }

    private fun entfernen(p: Knoten) { p.next.prev = p.prev; p.prev.next = p.next }

    private fun imDreieck(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, px: Double, py: Double) =
        (cx - px) * (ay - py) >= (ax - px) * (cy - py) &&
            (ax - px) * (by - py) >= (bx - px) * (ay - py) &&
            (bx - px) * (cy - py) >= (cx - px) * (by - py)
}
