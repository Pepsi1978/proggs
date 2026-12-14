namespace JarvisWindows;

/// <summary>
/// Freiform-Rekonstruktion (Port von cad/Freiform.kt, alles in mm): Sichtkörper aus drei Silhouetten.
/// Draufsicht-Umriss (x, y), Seitenkontur z(x) und Frontkontur z(y) werden auf Franks Gesamtmaße L × B × H skaliert;
/// ein Punkt gehört zum Körper, wenn er in allen drei Silhouetten liegt (z ≤ min(seite(x), front(y)), ebener Boden).
/// Der Körper wird als geschlossene Hülle aus Ringen um den Umriss-Schwerpunkt gebaut; der Umriss muss dazu sternförmig sein.
/// Die Bounding-Box ist danach genau L × B × H; Konturen und Rundungen bleiben geschätzt.
/// </summary>
public static class CadFreiform
{
    /// <summary>Was an einer Freiform gemessen und was geschätzt ist (Prüfung, Maßtabelle, Übergabe).</summary>
    public const string FREIFORM_HINWEIS = "Freiform: Nur die Gesamtmaße (Länge, Breite, Höhe) sind gemessen und verbindlich. Umriss, Konturen und Rundungen sind aus den Fotos geschätzt; der Körper folgt den Silhouetten aus Draufsicht, Seiten- und Frontansicht (Übergänge weich gerundet, ebener Boden) und ist auf die gemessenen Gesamtmaße skaliert, keine exakte Rekonstruktion. Verdeckte Teile (Unterseite, Hohlräume) sind nicht abgebildet. Kein STEP, nur 3MF/STL.";

    /// <summary>Winkelschritte um den Umriss und Ringe nach innen.</summary>
    public const int FREI_WINKEL = 144;
    public const int FREI_RINGE = 30;

    private static double Wert(IReadOnlyDictionary<string, double> v, string b) =>
        v.TryGetValue(b, out var x) ? x : throw new KeyNotFoundException($"Key {b} is missing in the map.");

    /// <summary>Prüft die Konturen; leere Liste = baubar.</summary>
    public static List<Befund> FreiformFehler(Bauplan.Freiform p)
    {
        var w = new List<Befund>();
        if (p.Umriss.Count < 3) w.Add(new Befund("Freiform: Der Umriss von oben braucht mindestens drei Punkte."));
        if (p.Seite.Count < 2) w.Add(new Befund("Freiform: Die Seitenkontur braucht mindestens zwei Punkte."));
        if (p.Front.Count < 2) w.Add(new Befund("Freiform: Die Frontkontur braucht mindestens zwei Punkte."));
        if (w.Count > 0) return w;
        var u = UmrissNormiert(p.Umriss);
        if (u == null) { w.Add(new Befund("Freiform: Der Umriss von oben hat keine Fläche.")); return w; }
        if (!Sternfoermig(u)) w.Add(new Befund("Freiform: Der Umriss von oben ist zu stark eingebuchtet (nicht von einem Mittelpunkt aus sichtbar). So eine Form lässt sich hier nicht sauber als geschlossener Körper rekonstruieren; bitte ein Foto genau von oben oder eine einfachere Kontur."));
        if (Profil(p.Seite) == null) w.Add(new Befund("Freiform: Die Seitenkontur ist keine Kurve von links nach rechts mit Höhe über null."));
        if (Profil(p.Front) == null) w.Add(new Befund("Freiform: Die Frontkontur ist keine Kurve von links nach rechts mit Höhe über null."));
        return w;
    }

    /// <summary>Umriss auf [0,1]² skaliert, gegen den Uhrzeigersinn; null ohne Fläche.</summary>
    internal static List<(double X, double Y)>? UmrissNormiert(IReadOnlyList<(double X, double Y)> roh)
    {
        var pts = new List<(double X, double Y)>();
        foreach (var q in roh) if (pts.Count == 0 || Math.Abs(pts[^1].X - q.X) + Math.Abs(pts[^1].Y - q.Y) > 1e-9) pts.Add(q);
        if (pts.Count > 2 && Math.Abs(pts[0].X - pts[^1].X) + Math.Abs(pts[0].Y - pts[^1].Y) < 1e-9) pts.RemoveAt(pts.Count - 1);
        if (pts.Count < 3) return null;
        var x0 = pts.Min(it => it.X); var x1 = pts.Max(it => it.X); var y0 = pts.Min(it => it.Y); var y1 = pts.Max(it => it.Y);
        if (x1 - x0 < 1e-9 || y1 - y0 < 1e-9) return null;
        var n = pts.Select(it => ((it.X - x0) / (x1 - x0), (it.Y - y0) / (y1 - y0))).ToList();
        if (Flaeche(n) < 0) n.Reverse();
        return Math.Abs(Flaeche(n)) < 1e-6 ? null : n;
    }

    private static double Flaeche(List<(double X, double Y)> p)
    {
        var a = 0.0;
        for (var i = 0; i < p.Count; i++) { var (x1, y1) = p[i]; var (x2, y2) = p[(i + 1) % p.Count]; a += x1 * y2 - x2 * y1; }
        return a / 2;
    }

    private static (double X, double Y) Schwerpunkt(List<(double X, double Y)> p)
    {
        double cx = 0.0, cy = 0.0, a = 0.0;
        for (var i = 0; i < p.Count; i++)
        {
            var (x1, y1) = p[i]; var (x2, y2) = p[(i + 1) % p.Count];
            var k = x1 * y2 - x2 * y1;
            a += k; cx += (x1 + x2) * k; cy += (y1 + y2) * k;
        }
        return (cx / (3 * a), cy / (3 * a));
    }

    /// <summary>Sternförmig um den Schwerpunkt: Die Winkel der Ecken laufen streng in eine Richtung einmal herum.</summary>
    internal static bool Sternfoermig(List<(double X, double Y)> p)
    {
        var (cx, cy) = Schwerpunkt(p);
        var summe = 0.0;
        for (var i = 0; i < p.Count; i++)
        {
            var a = Math.Atan2(p[i].Y - cy, p[i].X - cx); var b = Math.Atan2(p[(i + 1) % p.Count].Y - cy, p[(i + 1) % p.Count].X - cx);
            var d = b - a;
            while (d <= -Math.PI) d += 2 * Math.PI;
            while (d > Math.PI) d -= 2 * Math.PI;
            if (d <= 1e-9) return false;
            summe += d;
        }
        return Math.Abs(summe - 2 * Math.PI) < 1e-6;
    }

    /// <summary>Kontur als Funktion: x aufsteigend auf [0,1], Höhe auf Höchstwert 1 skaliert; null, wenn ungeeignet.</summary>
    internal static List<(double X, double Y)>? Profil(IReadOnlyList<(double X, double Y)> roh)
    {
        var p = roh.OrderBy(it => it.X).ToList();
        if (p.Count < 2) return null;
        var x0 = p[0].X; var x1 = p[^1].X;
        var zMax = p.Max(it => it.Y);
        if (x1 - x0 < 1e-9 || zMax <= 1e-9 || p.Any(it => it.Y < 0)) return null;
        return p.Select(it => ((it.X - x0) / (x1 - x0), it.Y / zMax)).ToList();
    }

    private static double ProfilWert(List<(double X, double Y)> prof, double t)
    {
        if (t <= prof[0].X) return prof[0].Y;
        for (var i = 1; i < prof.Count; i++)
        {
            var (xa, za) = prof[i - 1]; var (xb, zb) = prof[i];
            if (t <= xb) return xb - xa < 1e-12 ? zb : za + (zb - za) * (t - xa) / (xb - xa);
        }
        return prof[^1].Y;
    }

    /// <summary>Rundungsbreite des weichen Minimums (relativ zur Höhe).</summary>
    public const double FREI_RUNDUNG = 0.04;

    /// <summary>Weiches Minimum: höchstens min(a, b), am Übergang sanft gerundet statt mit Knick.</summary>
    internal static double WeichMin(double a, double b)
    {
        var m = Math.Min(a, b);
        return m - FREI_RUNDUNG * Math.Log(Math.Exp((m - a) / FREI_RUNDUNG) + Math.Exp((m - b) / FREI_RUNDUNG));
    }

    /// <summary>Das fertige Raster der Freiform: Punkte je Ring und Winkel (Ring 0 = Rand), Mittelpunkt, Höhen.</summary>
    public sealed class FreiRaster
    {
        public FreiRaster(double[][] x, double[][] y, double[][] z, double mx, double my, double mz) { X = x; Y = y; Z = z; Mx = mx; My = my; Mz = mz; }
        public double[][] X { get; }
        public double[][] Y { get; }
        public double[][] Z { get; }
        public double Mx { get; }
        public double My { get; }
        public double Mz { get; }
    }

    public static FreiRaster Raster(Bauplan.Freiform p, IReadOnlyDictionary<string, double> v)
    {
        var l = Wert(v, p.L); var b = Wert(v, p.B); var h = Wert(v, p.H);
        var u = UmrissNormiert(p.Umriss) ?? throw new NullReferenceException();
        var seite = Profil(p.Seite) ?? throw new NullReferenceException(); var front = Profil(p.Front) ?? throw new NullReferenceException();
        var (cx, cy) = Schwerpunkt(u);
        // Randpunkte: Strahl vom Schwerpunkt unter gleichmäßigen Winkeln schneidet den Umriss genau einmal.
        var rand = new double[FREI_WINKEL][];
        for (var i = 0; i < FREI_WINKEL; i++)
        {
            var t = 2 * Math.PI * i / FREI_WINKEL;
            var dx = Math.Cos(t); var dy = Math.Sin(t);
            var best = double.MaxValue;
            for (var k = 0; k < u.Count; k++)
            {
                var (ax, ay) = u[k]; var (bx, by) = u[(k + 1) % u.Count];
                var ex = bx - ax; var ey = by - ay;
                var det = dx * (-ey) - dy * (-ex);
                if (Math.Abs(det) < 1e-14) continue;
                var rx = ax - cx; var ry = ay - cy;
                var s = (rx * (-ey) - ry * (-ex)) / det;
                var q = (dx * ry - dy * rx) / det;
                if (s > 0 && q >= -1e-9 && q <= 1 + 1e-9 && s < best) best = s;
            }
            rand[i] = new[] { cx + best * dx, cy + best * dy };
        }
        // Die Randpunkte treffen die Ecken nicht genau: auf [0,1]² nachskalieren, damit L × B exakt stimmen.
        var rx0 = rand.Min(it => it[0]); var rx1 = rand.Max(it => it[0]); var ry0 = rand.Min(it => it[1]); var ry1 = rand.Max(it => it[1]);
        double Nx(double q) => (q - rx0) / (rx1 - rx0);
        double Ny(double q) => (q - ry0) / (ry1 - ry0);
        var mxN = Nx(cx); var myN = Ny(cy);
        // Weiches Minimum statt hartem Grat: immer ≤ min(seite, front), bleibt also innerhalb beider Silhouetten (danach wieder auf H skaliert).
        double Hoehe(double xn, double yn) => WeichMin(ProfilWert(seite, xn), ProfilWert(front, yn));
        const int ringe = FREI_RINGE;
        var xs = new double[ringe][]; var ys = new double[ringe][]; var zs = new double[ringe][];
        for (var k = 0; k < ringe; k++)
        {
            xs[k] = new double[FREI_WINKEL]; ys[k] = new double[FREI_WINKEL]; zs[k] = new double[FREI_WINKEL];
            // Dichter am Rand, wo die Rundung stärker ist.
            var s = Math.Cos(Math.PI / 2 * k / ringe);
            for (var i = 0; i < FREI_WINKEL; i++)
            {
                var xn = mxN + s * (Nx(rand[i][0]) - mxN); var yn = myN + s * (Ny(rand[i][1]) - myN);
                xs[k][i] = xn; ys[k][i] = yn; zs[k][i] = Hoehe(xn, yn);
            }
        }
        var mzN = Hoehe(mxN, myN);
        var zMax = Math.Max(mzN, zs.Max(it => it.Max()));
        for (var k = 0; k < ringe; k++)
            for (var i = 0; i < FREI_WINKEL; i++)
            {
                xs[k][i] *= l; ys[k][i] *= b; zs[k][i] = Math.Max(CadGeometrie.MIN_WAND, zs[k][i] / zMax * h);
            }
        return new FreiRaster(xs, ys, zs, mxN * l, myN * b, Math.Max(CadGeometrie.MIN_WAND, mzN / zMax * h));
    }

    /// <summary>
    /// Gemittelte Normalen der Deckfläche je Rasterpunkt (Ring k, Winkel i) und am Mittelpunkt: Die Rundungen wirken glatt statt facettiert.
    /// Nur für die Darstellung; Geometrie und Export sind unberührt.
    /// </summary>
    internal sealed class FreiNormalen
    {
        public FreiNormalen(double[][][] n, double[] mitte) { N = n; Mitte = mitte; }
        public double[][][] N { get; }
        public double[] Mitte { get; }
    }

    internal static FreiNormalen Normalen(FreiRaster r)
    {
        const int w = FREI_WINKEL;
        var ringe = r.X.Length;
        var acc = new double[ringe][][];
        for (var k = 0; k < ringe; k++) { acc[k] = new double[w][]; for (var i = 0; i < w; i++) acc[k][i] = new double[3]; }
        var mitte = new double[3];
        double[] P(int k, int i) => k >= ringe ? new[] { r.Mx, r.My, r.Mz } : new[] { r.X[k][i % w], r.Y[k][i % w], r.Z[k][i % w] };
        static void Dazu(double[] ziel, double[] a, double[] b, double[] c)
        {
            var ux = b[0] - a[0]; var uy = b[1] - a[1]; var uz = b[2] - a[2]; var vx = c[0] - a[0]; var vy = c[1] - a[1]; var vz = c[2] - a[2];
            ziel[0] += uy * vz - uz * vy; ziel[1] += uz * vx - ux * vz; ziel[2] += ux * vy - uy * vx;
        }
        for (var i = 0; i < w; i++)
            for (var k = 0; k < ringe; k++)
            {
                var j = (i + 1) % w;
                var a = P(k, i); var b = P(k, i + 1);
                var c = P(k + 1, i + 1); var d = P(k + 1, i);
                var n = new double[3];
                if (k < ringe - 1) { Dazu(n, a, b, c); Dazu(n, a, c, d); } else Dazu(n, a, b, c);
                for (var q = 0; q <= 2; q++) { acc[k][i][q] += n[q]; acc[k][j][q] += n[q]; }
                if (k < ringe - 1) for (var q = 0; q <= 2; q++) { acc[k + 1][i][q] += n[q]; acc[k + 1][j][q] += n[q]; }
                else for (var q = 0; q <= 2; q++) mitte[q] += n[q];
            }
        static double[] Norm(double[] v) { var l = Math.Max(Math.Sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]), 1e-12); return new[] { v[0] / l, v[1] / l, v[2] / l }; }
        return new FreiNormalen(acc.Select(ring => ring.Select(Norm).ToArray()).ToArray(), Norm(mitte));
    }

    /// <summary>Geschlossene Hülle: Deckfläche aus Ringen, Wand am Rand, ebener Boden. Außenseite gegen den Uhrzeigersinn.</summary>
    internal static void NetzDreiecke(FreiRaster r, Action<double[], double[], double[]> tri)
    {
        const int n = FREI_WINKEL;
        var ringe = r.X.Length;
        double[] O(int k, int i) => new[] { r.X[k][i % n], r.Y[k][i % n], r.Z[k][i % n] };
        double[] U(int k, int i) => new[] { r.X[k][i % n], r.Y[k][i % n], 0.0 };
        var mo = new[] { r.Mx, r.My, r.Mz }; var mu = new[] { r.Mx, r.My, 0.0 };
        for (var i = 0; i < n; i++)
        {
            // Deckfläche: Ring k (außen) zu k+1 (innen), von oben gegen den Uhrzeigersinn.
            for (var k = 0; k < ringe - 1; k++)
            {
                tri(O(k, i), O(k, i + 1), O(k + 1, i + 1)); tri(O(k, i), O(k + 1, i + 1), O(k + 1, i));
            }
            tri(O(ringe - 1, i), O(ringe - 1, i + 1), mo);
            // Wand am Rand
            tri(U(0, i), U(0, i + 1), O(0, i + 1)); tri(U(0, i), O(0, i + 1), O(0, i));
            // Boden: von unten gesehen gegen den Uhrzeigersinn
            for (var k = 0; k < ringe - 1; k++)
            {
                tri(U(k, i), U(k + 1, i + 1), U(k, i + 1)); tri(U(k, i), U(k + 1, i), U(k + 1, i + 1));
            }
            tri(U(ringe - 1, i), mu, U(ringe - 1, i + 1));
        }
    }

    /// <summary>Ansichten der Freiform: Draufsicht (Umriss), Vorder- und Seitenansicht (Silhouette der Oberkante).</summary>
    internal static List<Ansicht> Ansichten(Bauplan.Freiform p, IReadOnlyDictionary<string, double> v)
    {
        var r = Raster(p, v);
        var l = Wert(v, p.L); var b = Wert(v, p.B); var h = Wert(v, p.H);
        const int n = FREI_WINKEL;
        var drauf = Enumerable.Range(0, n).Select(i => (Element)new Element.Strecke(r.X[0][i], r.Y[0][i], r.X[0][(i + 1) % n], r.Y[0][(i + 1) % n])).ToList();
        List<Element> Silhouette(Func<int, int, double> achse, double laenge)
        {
            const int teile = 72;
            var hoch = new double[teile + 1];
            for (var k = 0; k < r.X.Length; k++)
                for (var i = 0; i < n; i++)
                {
                    var t = Math.Clamp((int)(achse(k, i) / laenge * teile), 0, teile);
                    hoch[t] = Math.Max(hoch[t], r.Z[k][i]);
                }
            // Lücken (kein Rasterpunkt in einem Abschnitt) mit dem Nachbarn füllen
            for (var t = 1; t <= teile; t++) if (hoch[t] == 0.0) hoch[t] = hoch[t - 1];
            var liste = new List<Element>();
            for (var t = 0; t < teile; t++) liste.Add(new Element.Strecke(laenge * t / teile, hoch[t], laenge * (t + 1) / teile, hoch[t + 1]));
            liste.Add(new Element.Strecke(0.0, 0.0, laenge, 0.0));
            liste.Add(new Element.Strecke(0.0, 0.0, 0.0, hoch[0])); liste.Add(new Element.Strecke(laenge, 0.0, laenge, hoch[teile]));
            return liste;
        }
        return new List<Ansicht>
        {
            new("Draufsicht", drauf, new[] { new Bemassung(p.L, 0.0, 0.0, l, 0.0, true, Seite.Unten, 0), new Bemassung(p.B, l, 0.0, l, b, false, Seite.Rechts, 0) }),
            new("Vorderansicht", Silhouette((k, i) => r.X[k][i], l), new[] { new Bemassung(p.L, 0.0, 0.0, l, 0.0, true, Seite.Unten, 0), new Bemassung(p.H, l, 0.0, l, h, false, Seite.Rechts, 0) }),
            new("Seitenansicht (von rechts)", Silhouette((k, i) => r.Y[k][i], b), new[] { new Bemassung(p.B, 0.0, 0.0, b, 0.0, true, Seite.Unten, 0), new Bemassung(p.H, b, 0.0, b, h, false, Seite.Rechts, 0) }),
        };
    }

    /// <summary>Volumen einer geschlossenen Hülle (Divergenzsatz), in mm³.</summary>
    public static double NetzVolumen(Netz n)
    {
        var v = 0.0;
        var p = n.Pos;
        for (var t = 0; t < n.Dreiecke; t++)
        {
            var o = t * 9;
            double ax = p[o], ay = p[o + 1], az = p[o + 2];
            double bx = p[o + 3], by = p[o + 4], bz = p[o + 5];
            double cx = p[o + 6], cy = p[o + 7], cz = p[o + 8];
            v += ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx);
        }
        return Math.Abs(v) / 6;
    }

    /// <summary>
    /// Linien fürs Drahtmodell (je 6 Werte: Anfang und Ende in mm), vorn wie hinten. Freiform: Rand oben und unten, jeder dritte Ring,
    /// jeder sechste Längsschnitt. Sonst die Kanten, an denen sich die Flächen um mehr als 30° knicken (Stufen, Lochränder, Quaderkanten).
    /// </summary>
    public static float[] Drahtlinien(Geometrie g, Netz n)
    {
        var liste = new List<float>();
        void Add(double[] a, double[] b) { foreach (var x in a) liste.Add((float)x); foreach (var x in b) liste.Add((float)x); }
        if (g.Plan is Bauplan.Freiform plan)
        {
            var r = Raster(plan, g.Werte);
            const int w = FREI_WINKEL;
            for (var i = 0; i < w; i++)
            {
                var j = (i + 1) % w;
                Add(new[] { r.X[0][i], r.Y[0][i], 0.0 }, new[] { r.X[0][j], r.Y[0][j], 0.0 });
                for (var k = 0; k < r.X.Length; k += 3) Add(new[] { r.X[k][i], r.Y[k][i], r.Z[k][i] }, new[] { r.X[k][j], r.Y[k][j], r.Z[k][j] });
                if (i % 6 == 0)
                {
                    Add(new[] { r.X[0][i], r.Y[0][i], 0.0 }, new[] { r.X[0][i], r.Y[0][i], r.Z[0][i] });
                    for (var k = 0; k < r.X.Length - 1; k++) Add(new[] { r.X[k][i], r.Y[k][i], r.Z[k][i] }, new[] { r.X[k + 1][i], r.Y[k + 1][i], r.Z[k + 1][i] });
                    var kk = r.X.Length - 1;
                    Add(new[] { r.X[kk][i], r.Y[kk][i], r.Z[kk][i] }, new[] { r.Mx, r.My, r.Mz });
                }
            }
            return liste.ToArray();
        }
        // Knickkanten aus dem Netz: Kante → Normalen der anliegenden Dreiecke
        var p = n.Pos;
        (long, long, long) Key(int i) => (Rund(p[i]), Rund(p[i + 1]), Rund(p[i + 2]));
        static long Rund(float x) => (long)Math.Floor((double)x * 1e3 + 0.5);
        static string Text((long, long, long) k) => $"({k.Item1}, {k.Item2}, {k.Item3})";
        var kanten = new Dictionary<((long, long, long), (long, long, long)), List<float[]>>();
        var enden = new Dictionary<((long, long, long), (long, long, long)), (int, int)>();
        var reihenfolge = new List<((long, long, long), (long, long, long))>();
        for (var t = 0; t < n.Dreiecke; t++)
        {
            var o = t * 9;
            var ux = p[o + 3] - p[o]; var uy = p[o + 4] - p[o + 1]; var uz = p[o + 5] - p[o + 2];
            var vx = p[o + 6] - p[o]; var vy = p[o + 7] - p[o + 1]; var vz = p[o + 8] - p[o + 2];
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx;
            var l = MathF.Sqrt(nx * nx + ny * ny + nz * nz);
            if (!(l > 0f)) continue;
            nx /= l; ny /= l; nz /= l;
            for (var k = 0; k <= 2; k++)
            {
                var a = o + k * 3; var c = o + ((k + 1) % 3) * 3;
                var ka = Key(a); var kc = Key(c);
                var schluessel = string.CompareOrdinal(Text(ka), Text(kc)) < 0 ? (ka, kc) : (kc, ka);
                if (!kanten.TryGetValue(schluessel, out var normalen)) { kanten[schluessel] = normalen = new List<float[]>(); reihenfolge.Add(schluessel); }
                normalen.Add(new[] { nx, ny, nz });
                enden.TryAdd(schluessel, (a, c));
            }
        }
        var grenze = (float)Math.Cos(30.0 * Math.PI / 180);
        foreach (var k in reihenfolge)
        {
            var normalen = kanten[k];
            var knick = normalen.Count != 2 || (normalen[0][0] * normalen[1][0] + normalen[0][1] * normalen[1][1] + normalen[0][2] * normalen[1][2]) < grenze;
            if (knick) { var (a, c) = enden[k]; for (var q = 0; q <= 2; q++) liste.Add(p[a + q]); for (var q = 0; q <= 2; q++) liste.Add(p[c + q]); }
        }
        return liste.ToArray();
    }
}
