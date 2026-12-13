namespace JarvisWindows;

/// <summary>
/// Zerlegt ein Vieleck mit Löchern in Dreiecke (Ohrenschneiden mit Lochbrücken, nach dem bekannten Earcut-Verfahren von Mapbox,
/// ohne dessen Beschleunigungsraster). Für die Deckflächen einer Platte mit Bohrungen.
/// xy: x0, y0, x1, y1 …; loecher: Startindex (Punktnummer) jedes Lochs. Rückgabe: Punktnummern je Dreieck.
/// </summary>
public static class Earcut
{
    private sealed class Knoten
    {
        public Knoten(int i, double x, double y) { I = i; X = x; Y = y; }
        public readonly int I;
        public readonly double X;
        public readonly double Y;
        public Knoten Prev = null!;
        public Knoten Next = null!;
        public bool Steiner;
    }

    public static int[] Dreiecke(double[] xy, int[] loecher)
    {
        var aussenEnde = loecher.Length > 0 ? loecher[0] * 2 : xy.Length;
        var aussen = Liste(xy, 0, aussenEnde, true);
        if (aussen == null) return Array.Empty<int>();
        var tris = new List<int>();
        if (ReferenceEquals(aussen.Next, aussen.Prev)) return Array.Empty<int>();
        if (loecher.Length > 0) aussen = LoecherEinbinden(xy, loecher, aussen);
        Schneiden(aussen, tris, 0);
        return tris.ToArray();
    }

    private static double Flaeche(double[] xy, int start, int ende)
    {
        var s = 0.0;
        var j = ende - 2;
        var i = start;
        while (i < ende) { s += (xy[j] - xy[i]) * (xy[i + 1] + xy[j + 1]); j = i; i += 2; }
        return s;
    }

    private static Knoten? Liste(double[] xy, int start, int ende, bool uhrzeiger)
    {
        Knoten? last = null;
        if (uhrzeiger == (Flaeche(xy, start, ende) > 0))
        {
            var i = start; while (i < ende) { last = Einfuegen(i / 2, xy[i], xy[i + 1], last); i += 2; }
        }
        else
        {
            var i = ende - 2; while (i >= start) { last = Einfuegen(i / 2, xy[i], xy[i + 1], last); i -= 2; }
        }
        if (last != null && Gleich(last, last.Next)) { Entfernen(last); last = last.Next; }
        return last;
    }

    private static Knoten Filtern(Knoten start, Knoten? endeArg = null)
    {
        var ende = endeArg ?? start;
        var p = start;
        bool nochmal;
        do
        {
            nochmal = false;
            if (!p.Steiner && (Gleich(p, p.Next) || A(p.Prev, p, p.Next) == 0.0))
            {
                Entfernen(p);
                p = p.Prev; ende = p;
                if (ReferenceEquals(p, p.Next)) break;
                nochmal = true;
            }
            else p = p.Next;
        } while (nochmal || !ReferenceEquals(p, ende));
        return ende;
    }

    private static void Schneiden(Knoten? startOhr, List<int> tris, int durchgang)
    {
        if (startOhr == null) return;
        var ohr = startOhr;
        var stop = ohr;
        while (!ReferenceEquals(ohr.Prev, ohr.Next))
        {
            var prev = ohr.Prev; var next = ohr.Next;
            if (IstOhr(ohr))
            {
                tris.Add(prev.I); tris.Add(ohr.I); tris.Add(next.I);
                Entfernen(ohr);
                ohr = next.Next; stop = next.Next;
                continue;
            }
            ohr = next;
            if (ReferenceEquals(ohr, stop))
            {
                switch (durchgang)
                {
                    case 0: Schneiden(Filtern(ohr), tris, 1); break;
                    case 1: Schneiden(SchnitteHeilen(Filtern(ohr), tris), tris, 2); break;
                    default: Teilen(ohr, tris); break;
                }
                break;
            }
        }
    }

    private static bool IstOhr(Knoten ohr)
    {
        var a = ohr.Prev; var b = ohr; var c = ohr.Next;
        if (A(a, b, c) >= 0) return false;
        var p = c.Next;
        while (!ReferenceEquals(p, a))
        {
            if (ImDreieck(a.X, a.Y, b.X, b.Y, c.X, c.Y, p.X, p.Y) && !(Gleich(p, a) || Gleich(p, c)) && A(p.Prev, p, p.Next) >= 0) return false;
            p = p.Next;
        }
        return true;
    }

    private static Knoten SchnitteHeilen(Knoten startArg, List<int> tris)
    {
        var start = startArg;
        var p = start;
        do
        {
            var a = p.Prev; var b = p.Next.Next;
            if (!Gleich(a, b) && Schneidet(a, p, p.Next, b) && LokalInnen(a, b) && LokalInnen(b, a))
            {
                tris.Add(a.I); tris.Add(p.I); tris.Add(b.I);
                Entfernen(p); Entfernen(p.Next);
                p = b; start = b;
            }
            p = p.Next;
        } while (!ReferenceEquals(p, start));
        return Filtern(p);
    }

    private static void Teilen(Knoten start, List<int> tris)
    {
        var a = start;
        do
        {
            var b = a.Next.Next;
            while (!ReferenceEquals(b, a.Prev))
            {
                if (a.I != b.I && GueltigeDiagonale(a, b))
                {
                    var c = Trennen(a, b);
                    a = Filtern(a, a.Next);
                    c = Filtern(c, c.Next);
                    Schneiden(a, tris, 0);
                    Schneiden(c, tris, 0);
                    return;
                }
                b = b.Next;
            }
            a = a.Next;
        } while (!ReferenceEquals(a, start));
    }

    private static Knoten LoecherEinbinden(double[] xy, int[] loecher, Knoten aussenArg)
    {
        var aussen = aussenArg;
        var warteschlange = new List<Knoten>();
        for (var k = 0; k < loecher.Length; k++)
        {
            var start = loecher[k] * 2;
            var ende = k < loecher.Length - 1 ? loecher[k + 1] * 2 : xy.Length;
            var l = Liste(xy, start, ende, false);
            if (l == null) continue;
            if (ReferenceEquals(l, l.Next)) l.Steiner = true;
            warteschlange.Add(Linkester(l));
        }
        // Stabil sortieren wie Kotlin sortBy.
        foreach (var loch in warteschlange.OrderBy(k => k.X).ToList()) aussen = LochEinbinden(loch, aussen);
        return aussen;
    }

    private static Knoten LochEinbinden(Knoten loch, Knoten aussen)
    {
        var bruecke = Bruecke(loch, aussen);
        if (bruecke == null) return aussen;
        var rueck = Trennen(bruecke, loch);
        Filtern(rueck, rueck.Next);
        return Filtern(bruecke, bruecke.Next);
    }

    private static Knoten? Bruecke(Knoten loch, Knoten aussen)
    {
        var p = aussen;
        var hx = loch.X; var hy = loch.Y;
        var qx = double.NegativeInfinity;
        Knoten? m = null;
        do
        {
            if (hy <= p.Y && hy >= p.Next.Y && p.Next.Y != p.Y)
            {
                var x = p.X + (hy - p.Y) * (p.Next.X - p.X) / (p.Next.Y - p.Y);
                if (x <= hx && x > qx)
                {
                    qx = x;
                    m = p.X < p.Next.X ? p : p.Next;
                    if (x == hx) return m;
                }
            }
            p = p.Next;
        } while (!ReferenceEquals(p, aussen));
        if (m == null) return null;
        var stop = m;
        var mx = m.X; var my = m.Y;
        var tanMin = double.PositiveInfinity;
        p = m;
        do
        {
            if (hx >= p.X && p.X >= mx && hx != p.X &&
                ImDreieck(hy < my ? hx : qx, hy, mx, my, hy < my ? qx : hx, hy, p.X, p.Y))
            {
                var tan = Math.Abs(hy - p.Y) / (hx - p.X);
                if (LokalInnen(p, loch) && (tan < tanMin || (tan == tanMin && (p.X > m.X || (p.X == m.X && SektorInSektor(m, p))))))
                {
                    m = p; tanMin = tan;
                }
            }
            p = p.Next;
        } while (!ReferenceEquals(p, stop));
        return m;
    }

    private static bool SektorInSektor(Knoten m, Knoten p) => A(m.Prev, m, p.Prev) < 0 && A(p.Next, m, m.Next) < 0;

    private static Knoten Linkester(Knoten start)
    {
        var p = start; var l = start;
        do { if (p.X < l.X || (p.X == l.X && p.Y < l.Y)) l = p; p = p.Next; } while (!ReferenceEquals(p, start));
        return l;
    }

    private static bool GueltigeDiagonale(Knoten a, Knoten b) =>
        a.Next.I != b.I && a.Prev.I != b.I && !SchneidetVieleck(a, b) &&
        ((LokalInnen(a, b) && LokalInnen(b, a) && MitteInnen(a, b) && (A(a.Prev, a, b.Prev) != 0.0 || A(a, b.Prev, b) != 0.0)) ||
         (Gleich(a, b) && A(a.Prev, a, a.Next) > 0 && A(b.Prev, b, b.Next) > 0));

    private static double A(Knoten p, Knoten q, Knoten r) => (q.Y - p.Y) * (r.X - q.X) - (q.X - p.X) * (r.Y - q.Y);
    private static bool Gleich(Knoten p, Knoten q) => p.X == q.X && p.Y == q.Y;
    private static int Vz(double x) => x > 0 ? 1 : x < 0 ? -1 : 0;

    private static bool Schneidet(Knoten p1, Knoten q1, Knoten p2, Knoten q2)
    {
        var o1 = Vz(A(p1, q1, p2)); var o2 = Vz(A(p1, q1, q2)); var o3 = Vz(A(p2, q2, p1)); var o4 = Vz(A(p2, q2, q1));
        if (o1 != o2 && o3 != o4) return true;
        if (o1 == 0 && AufStrecke(p1, p2, q1)) return true;
        if (o2 == 0 && AufStrecke(p1, q2, q1)) return true;
        if (o3 == 0 && AufStrecke(p2, p1, q2)) return true;
        if (o4 == 0 && AufStrecke(p2, q1, q2)) return true;
        return false;
    }

    private static bool AufStrecke(Knoten p, Knoten q, Knoten r) =>
        q.X <= Math.Max(p.X, r.X) && q.X >= Math.Min(p.X, r.X) && q.Y <= Math.Max(p.Y, r.Y) && q.Y >= Math.Min(p.Y, r.Y);

    private static bool SchneidetVieleck(Knoten a, Knoten b)
    {
        var p = a;
        do
        {
            if (p.I != a.I && p.Next.I != a.I && p.I != b.I && p.Next.I != b.I && Schneidet(p, p.Next, a, b)) return true;
            p = p.Next;
        } while (!ReferenceEquals(p, a));
        return false;
    }

    private static bool LokalInnen(Knoten a, Knoten b) =>
        A(a.Prev, a, a.Next) < 0
            ? A(a, b, a.Next) >= 0 && A(a, a.Prev, b) >= 0
            : A(a, b, a.Prev) < 0 || A(a, a.Next, b) < 0;

    private static bool MitteInnen(Knoten a, Knoten b)
    {
        var p = a;
        var innen = false;
        var px = (a.X + b.X) / 2; var py = (a.Y + b.Y) / 2;
        do
        {
            if (((p.Y > py) != (p.Next.Y > py)) && p.Next.Y != p.Y && (px < (p.Next.X - p.X) * (py - p.Y) / (p.Next.Y - p.Y) + p.X)) innen = !innen;
            p = p.Next;
        } while (!ReferenceEquals(p, a));
        return innen;
    }

    private static Knoten Trennen(Knoten a, Knoten b)
    {
        var a2 = new Knoten(a.I, a.X, a.Y); var b2 = new Knoten(b.I, b.X, b.Y);
        var an = a.Next; var bp = b.Prev;
        a.Next = b; b.Prev = a;
        a2.Next = an; an.Prev = a2;
        b2.Next = a2; a2.Prev = b2;
        bp.Next = b2; b2.Prev = bp;
        return b2;
    }

    private static Knoten Einfuegen(int i, double x, double y, Knoten? last)
    {
        var p = new Knoten(i, x, y);
        if (last == null) { p.Prev = p; p.Next = p; }
        else { p.Next = last.Next; p.Prev = last; last.Next.Prev = p; last.Next = p; }
        return p;
    }

    private static void Entfernen(Knoten p) { p.Next.Prev = p.Prev; p.Prev.Next = p.Next; }

    private static bool ImDreieck(double ax, double ay, double bx, double by, double cx, double cy, double px, double py) =>
        (cx - px) * (ay - py) >= (ax - px) * (cy - py) &&
        (ax - px) * (by - py) >= (bx - px) * (ay - py) &&
        (bx - px) * (cy - py) >= (cx - px) * (by - py);
}
