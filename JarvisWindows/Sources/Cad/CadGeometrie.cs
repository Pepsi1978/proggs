namespace JarvisWindows;

// Geometrie aus dem Bauplan (Port von CadGeometrie.kt): Prüfung auf Widersprüche, Drehprofil, Dreiecksnetz und die technischen Ansichten.
// Alles in mm. Vorschau, Zeichnung, STEP, 3MF/STL und OpenSCAD leiten sich aus genau diesen Daten ab.

/// <summary>Eine Zahl mit ihrem Rechenweg aus den Maßbuchstaben (für die parametrische OpenSCAD-Quelle).</summary>
public sealed record W
{
    public W(double v, string s) { V = v; S = s; }
    public double V { get; init; }
    public string S { get; init; }

    public static readonly W NULL = new(0.0, "0");

    public static W operator +(W a, W o) => o.S == "0" ? a : a.S == "0" ? o : new W(a.V + o.V, $"{a.S} + {o.S}");
    public static W operator -(W a, W o) => o.S == "0" ? a : new W(a.V - o.V, $"{a.Klammer()} - {o.Klammer()}");
    public W Halb() => new(V / 2, $"{Klammer()} / 2");
    public string Klammer() => S.Contains(' ') ? $"({S})" : S;
}

public sealed class Befund
{
    public Befund(string text, IReadOnlyList<string>? buchstaben = null) { Text = text; Buchstaben = buchstaben ?? Array.Empty<string>(); }
    public string Text { get; }
    public IReadOnlyList<string> Buchstaben { get; }
}

/// <summary>Ergebnis der Prüfung: Widersprueche verhindern Modell und Export, Fehlend sind Maße ohne Mess- oder Schätzwert.</summary>
public sealed class Pruefung
{
    public Pruefung(IReadOnlyList<Befund> widersprueche, IReadOnlyList<string> fehlend, IReadOnlyList<string> ungemessen)
    {
        Widersprueche = widersprueche; Fehlend = fehlend; Ungemessen = ungemessen;
    }
    public IReadOnlyList<Befund> Widersprueche { get; }
    public IReadOnlyList<string> Fehlend { get; }
    public IReadOnlyList<string> Ungemessen { get; }
    public bool Baubar => Widersprueche.Count == 0 && Fehlend.Count == 0;
    public bool Exportbereit => Baubar && Ungemessen.Count == 0;
}

/// <summary>Bauplan und Werte, aus denen sich widerspruchsfrei Geometrie bauen lässt.</summary>
public sealed class Geometrie
{
    public Geometrie(Bauplan plan, IReadOnlyDictionary<string, double> werte) { Plan = plan; Werte = werte; }
    public Bauplan Plan { get; }
    public IReadOnlyDictionary<string, double> Werte { get; }
}

public sealed record PP
{
    public PP(W r, W z) { R = r; Z = z; }
    public W R { get; init; }
    public W Z { get; init; }
}

/// <summary>Eine Kante des Halbschnitts (r ≥ 0, z nach oben); Aussen = Außenkontur samt Boden und Deckel, sonst Bohrung.</summary>
public sealed class ProfilSeg
{
    public ProfilSeg(PP a, PP b, bool aussen) { A = a; B = b; Aussen = aussen; }
    public PP A { get; }
    public PP B { get; }
    public bool Aussen { get; }
    public bool Achse => A.R.V < CadGeometrie.EPS && B.R.V < CadGeometrie.EPS;
    public bool Senkrecht => Math.Abs(A.R.V - B.R.V) < CadGeometrie.EPS;
}

/// <summary>
/// Dreiecke (je 9 Koordinaten) mit Normalen je Ecke, Außenseite gegen den Uhrzeigersinn. Merkmal nennt je Dreieck das Merkmal
/// (Loch, Bohrung, Außenstufe; -1 = keins) für Auswahl und Hervorhebung in der 3D-Ansicht; die Exporte lesen nur Pos.
/// </summary>
public sealed class Netz
{
    public Netz(float[] pos, float[] nor, int[]? merkmal = null)
    {
        Pos = pos; Nor = nor;
        Merkmal = merkmal ?? Enumerable.Repeat(-1, pos.Length / 9).ToArray();
    }
    public float[] Pos { get; }
    public float[] Nor { get; }
    public int[] Merkmal { get; }
    public int Dreiecke => Pos.Length / 9;

    public float[] Grenzen()
    {
        var g = new[] { float.MaxValue, float.MaxValue, float.MaxValue, -float.MaxValue, -float.MaxValue, -float.MaxValue };
        for (var i = 0; i < Pos.Length; i += 3)
            for (var k = 0; k <= 2; k++) { g[k] = Math.Min(g[k], Pos[i + k]); g[k + 3] = Math.Max(g[k + 3], Pos[i + k]); }
        return g;
    }
}

public enum Linienart { Kante, Verdeckt, Mitte }
public enum Seite { Oben, Unten, Links, Rechts }

public abstract record Element
{
    public sealed record Strecke : Element
    {
        public Strecke(double x1, double y1, double x2, double y2, Linienart art = Linienart.Kante) { X1 = x1; Y1 = y1; X2 = x2; Y2 = y2; Art = art; }
        public double X1 { get; init; }
        public double Y1 { get; init; }
        public double X2 { get; init; }
        public double Y2 { get; init; }
        public Linienart Art { get; init; }
    }

    public sealed record Kreis : Element
    {
        public Kreis(double cx, double cy, double r, Linienart art = Linienart.Kante) { Cx = cx; Cy = cy; R = r; Art = art; }
        public double Cx { get; init; }
        public double Cy { get; init; }
        public double R { get; init; }
        public Linienart Art { get; init; }
    }

    /// <summary>Geschnittenes Material (schraffiert).</summary>
    public sealed record Schnitt : Element
    {
        public Schnitt(IReadOnlyList<(double, double)> punkte) { Punkte = punkte; }
        public IReadOnlyList<(double, double)> Punkte { get; init; }
        public bool Equals(Schnitt? other) => other is not null && Punkte.SequenceEqual(other.Punkte);
        public override int GetHashCode() => CadJson.ListenHash(Punkte);
    }
}

/// <summary>
/// Maßlinie zwischen zwei Punkten der Ansicht. Waagrecht misst x-Abstand, sonst y-Abstand. Die Linie liegt außerhalb der Ansicht auf
/// Seite in Stufe Ebene (Abstand in Bildschirmeinheiten, nicht in mm); Durchmesser setzt „Ø“.
/// </summary>
public sealed record Bemassung
{
    public Bemassung(string buchstabe, double x1, double y1, double x2, double y2, bool waagrecht, Seite seite, int ebene, bool durchmesser = false)
    {
        Buchstabe = buchstabe; X1 = x1; Y1 = y1; X2 = x2; Y2 = y2; Waagrecht = waagrecht; Seite = seite; Ebene = ebene; Durchmesser = durchmesser;
    }
    public string Buchstabe { get; init; }
    public double X1 { get; init; }
    public double Y1 { get; init; }
    public double X2 { get; init; }
    public double Y2 { get; init; }
    public bool Waagrecht { get; init; }
    public Seite Seite { get; init; }
    public int Ebene { get; init; }
    public bool Durchmesser { get; init; }
}

public sealed class Ansicht
{
    private readonly Lazy<double[]> grenzen;

    public Ansicht(string titel, IReadOnlyList<Element> elemente, IReadOnlyList<Bemassung> masse)
    {
        Titel = titel; Elemente = elemente; Masse = masse;
        grenzen = new Lazy<double[]>(() =>
        {
            var g = new[] { double.MaxValue, double.MaxValue, -double.MaxValue, -double.MaxValue };
            void Dazu(double x, double y) { g[0] = Math.Min(g[0], x); g[1] = Math.Min(g[1], y); g[2] = Math.Max(g[2], x); g[3] = Math.Max(g[3], y); }
            foreach (var el in Elemente)
            {
                switch (el)
                {
                    case Element.Strecke s: Dazu(s.X1, s.Y1); Dazu(s.X2, s.Y2); break;
                    case Element.Kreis k: Dazu(k.Cx - k.R, k.Cy - k.R); Dazu(k.Cx + k.R, k.Cy + k.R); break;
                    case Element.Schnitt sch: foreach (var p in sch.Punkte) Dazu(p.Item1, p.Item2); break;
                }
            }
            return g;
        });
    }

    public string Titel { get; }
    public IReadOnlyList<Element> Elemente { get; }
    public IReadOnlyList<Bemassung> Masse { get; }

    /// <summary>Umriss der Geometrie in mm: minX, minY, maxX, maxY.</summary>
    public double[] Grenzen => grenzen.Value;

    public int Ebenen(Seite s)
    {
        var e = Masse.Where(m => m.Seite == s).ToList();
        return e.Count == 0 ? 0 : e.Max(m => m.Ebene + 1);
    }
}

/// <summary>Die Funktionen auf oberster Ebene aus CadGeometrie.kt. Aufruf qualifiziert: CadGeometrie.Geometrie(e), CadGeometrie.Netz(g).</summary>
public static class CadGeometrie
{
    public const double EPS = 1e-6;

    /// <summary>Mindestwandstärke in mm: dünner lässt sich nichts drucken, und eine Wand der Stärke null ergäbe eine kaputte Hülle.</summary>
    public const double MIN_WAND = 0.4;

    /// <summary>Platzhalter für Maße ohne Mess- und Schätzwert: Die Zeichnung zeigt dann schematisch, wo gemessen wird.</summary>
    public const double PLATZHALTER = 10.0;

    public const int KREIS_TEILE = 96;

    private const string MITTE = CadModell.MITTE;
    private const string DURCH = CadModell.DURCH;

    // Kotlin sumOf: der Reihe nach addiert (für gleiche Rundung).
    private static double Summe<T>(IEnumerable<T> liste, Func<T, double> wert)
    {
        var s = 0.0;
        foreach (var x in liste) s += wert(x);
        return s;
    }

    private static double Wert(IReadOnlyDictionary<string, double> v, string b) =>
        v.TryGetValue(b, out var x) ? x : throw new KeyNotFoundException($"Key {b} is missing in the map.");

    public static Pruefung Pruefen(Entwurf e)
    {
        var plan = e.Bauplan;
        if (plan == null) return new Pruefung(Array.Empty<Befund>(), Array.Empty<string>(), Array.Empty<string>());
        var benutzt = plan.Buchstaben();
        var fehlend = benutzt.Where(b => e.Mass(b)?.Wirksam == null).ToList();
        var ungemessen = benutzt.Where(b => e.Mass(b)?.Wert == null).ToList();
        var w = new List<Befund>();
        foreach (var b in benutzt.Where(b => e.Mass(b) == null)) w.Add(new Befund($"Der Bauplan nutzt {b}, aber es gibt kein Maß {b}.", new[] { b }));
        w.AddRange(FormFehler(plan));
        if (w.Count == 0)
        {
            // Widersprüche, an denen ein Platzhalter beteiligt ist, sind keine: Dort fehlt nur der Wert.
            w.AddRange(Widersprueche(plan, VorschauWerte(e)).Where(bf => !bf.Buchstaben.Any(fehlend.Contains)));
        }
        return new Pruefung(w, fehlend, ungemessen);
    }

    /// <summary>
    /// Platzhalter im falschen Feld oder leere Verweise (etwa „mitte“ als Durchmesser, „durch“ als Lochlage): Der Bauplan ist dann nicht
    /// baubar. Ohne diese Prüfung würden Geometrie und Export an einem fehlenden Wert abbrechen.
    /// </summary>
    public static List<Befund> FormFehler(Bauplan plan)
    {
        var w = new List<Befund>();
        void Buchstabe(string r, string feld) { if (string.IsNullOrWhiteSpace(r) || r == MITTE || r == DURCH) w.Add(new Befund($"Bauplan: {feld} braucht einen Maßbuchstaben, nicht „{r}“.")); }
        switch (plan)
        {
            case Bauplan.Drehteil p:
                if (p.Stufen.Count == 0) w.Add(new Befund("Das Drehteil hat keine Außenstufe."));
                foreach (var s in p.Stufen) { Buchstabe(s.D, "Außendurchmesser"); Buchstabe(s.H, "Stufenhöhe"); }
                for (var i = 0; i < p.BohrungUnten.Count; i++)
                {
                    var b = p.BohrungUnten[i];
                    Buchstabe(b.D, "Bohrungsdurchmesser");
                    if (b.T == DURCH) { if (i != p.BohrungUnten.Count - 1) w.Add(new Befund("„durch“ geht nur als letzte Bohrung von unten.")); }
                    else Buchstabe(b.T, "Bohrungstiefe");
                }
                foreach (var b in p.BohrungOben)
                {
                    Buchstabe(b.D, "Bohrungsdurchmesser");
                    if (b.T == DURCH) w.Add(new Befund("„durch“ geht nur als letzte Bohrung von unten.")); else Buchstabe(b.T, "Bohrungstiefe");
                }
                break;
            case Bauplan.Platte p:
                Buchstabe(p.L, "Länge"); Buchstabe(p.B, "Breite"); Buchstabe(p.H, "Höhe");
                foreach (var lo in p.Loecher)
                {
                    Buchstabe(lo.D, "Lochdurchmesser");
                    if (lo.X != MITTE) Buchstabe(lo.X, "Lochlage x");
                    if (lo.Y != MITTE) Buchstabe(lo.Y, "Lochlage y");
                }
                break;
            case Bauplan.Freiform p:
                Buchstabe(p.L, "Länge"); Buchstabe(p.B, "Breite"); Buchstabe(p.H, "Höhe");
                if (w.Count == 0) w.AddRange(CadFreiform.FreiformFehler(p));
                break;
        }
        return w;
    }

    /// <summary>Werte für Vorschau und Zeichnung: gemessen, sonst geschätzt, sonst PLATZHALTER.</summary>
    public static Dictionary<string, double> VorschauWerte(Entwurf e)
    {
        var w = e.Werte;
        if (e.Bauplan != null) foreach (var b in e.Bauplan.Buchstaben()) if (!w.ContainsKey(b)) w[b] = PLATZHALTER;
        return w;
    }

    /// <summary>Geometrie des Entwurfs; null, wenn sie sich nicht widerspruchsfrei bauen lässt.</summary>
    public static Geometrie? Geometrie(Entwurf e)
    {
        var plan = e.Bauplan;
        if (plan == null) return null;
        if (plan.Buchstaben().Any(b => e.Mass(b) == null) || FormFehler(plan).Count > 0) return null;
        var werte = VorschauWerte(e);
        if (Widersprueche(plan, werte).Count == 0) return new Geometrie(plan, werte);
        // Passt der feste Platzhalter nicht zu den bekannten Maßen (Bohrung größer als ein kleines Teil), andere Größen versuchen.
        var fehlend = plan.Buchstaben().Where(b => e.Mass(b)?.Wirksam == null).ToList();
        if (fehlend.Count == 0) return null;
        var bekannt = e.Werte.Values.Where(x => x > 0).OrderBy(x => x).ToList();
        var basis = bekannt.Count == 0 ? PLATZHALTER : bekannt[bekannt.Count / 2];
        foreach (var faktor in new[] { 0.5, 0.25, 1.0, 0.1, 2.0, 0.05, 4.0 })
        {
            var versuch = e.Werte;
            foreach (var b in fehlend) versuch[b] = basis * faktor;
            if (Widersprueche(plan, versuch).Count == 0) return new Geometrie(plan, versuch);
        }
        return null;
    }

    public static List<Befund> Widersprueche(Bauplan plan, IReadOnlyDictionary<string, double> v)
    {
        var w = FormFehler(plan);
        if (w.Count > 0) return w;
        foreach (var b in plan.Buchstaben().Where(b => !v.ContainsKey(b))) w.Add(new Befund($"Für {b} fehlt ein Wert.", new[] { b }));
        foreach (var b in plan.Buchstaben())
            if (v.TryGetValue(b, out var x) && x <= 0) w.Add(new Befund($"Maß {b} muss größer als 0 mm sein.", new[] { b }));
        if (w.Count > 0) return w;
        switch (plan)
        {
            case Bauplan.Drehteil p: PruefeDrehteil(p, v, w); break;
            case Bauplan.Platte p: PruefePlatte(p, v, w); break;
            case Bauplan.Freiform p:
                if ((v.TryGetValue(p.H, out var hf) ? hf : 0.0) < MIN_WAND) w.Add(new Befund($"Die Höhe {p.H} muss mindestens {CadModell.Mm(MIN_WAND)} mm sein.", new[] { p.H }));
                break;
        }
        return w;
    }

    private static double Oder0(IReadOnlyDictionary<string, double> v, string b) => v.TryGetValue(b, out var x) ? x : 0.0;

    private static void PruefeDrehteil(Bauplan.Drehteil p, IReadOnlyDictionary<string, double> v, List<Befund> w)
    {
        if (p.Stufen.Count == 0) { w.Add(new Befund("Das Drehteil hat keine Außenstufe.")); return; }
        var gesamt = Summe(p.Stufen, s => Oder0(v, s.H));
        var stufenGrenzen = new List<double> { 0.0 };
        foreach (var s in p.Stufen) stufenGrenzen.Add(stufenGrenzen[^1] + Oder0(v, s.H));

        (double, string) AussenMin(double z1, double z2)
        {
            var best = (double.MaxValue, "");
            for (var i = 0; i < p.Stufen.Count; i++)
            {
                var s = p.Stufen[i];
                var a = stufenGrenzen[i]; var b = stufenGrenzen[i + 1];
                if (b > z1 + EPS && a < z2 - EPS) { var r = Oder0(v, s.D) / 2; if (r < best.Item1) best = (r, s.D); }
            }
            return best;
        }

        // „durch“ von unten reicht bis zur Bohrung von oben (Durchgang mit Senkung), sonst bis ganz oben.
        var tiefeOben = Summe(p.BohrungOben, b => Oder0(v, b.T));

        double Bohrungen(IReadOnlyList<Bohrung> liste, bool vonUnten)
        {
            var tiefe = 0.0;
            foreach (var b in liste)
            {
                var t = b.T == DURCH ? gesamt - tiefeOben - tiefe : Oder0(v, b.T);
                var z1 = vonUnten ? tiefe : gesamt - tiefe - t;
                var z2 = vonUnten ? tiefe + t : gesamt - tiefe;
                var r = Oder0(v, b.D) / 2;
                var (ra, buchstabe) = AussenMin(Math.Max(0.0, z1), Math.Min(gesamt, z2));
                if (r > ra - MIN_WAND + EPS)
                    w.Add(new Befund($"Bohrung {b.D} (Ø {CadModell.Mm(2 * r)}) lässt zum Außenmaß {buchstabe} (Ø {CadModell.Mm(2 * ra)}) keine Wand von mindestens {CadModell.Mm(MIN_WAND)} mm.", new[] { b.D, buchstabe }));
                if (b.T == DURCH && t <= EPS)
                    w.Add(new Befund("Die Bohrung von oben ist schon so tief wie das Teil; „durch“ von unten hat keine Länge mehr.",
                        p.BohrungOben.Select(o => o.T).Concat(p.Stufen.Select(s => s.H)).ToList()));
                tiefe += t;
            }
            return tiefe;
        }

        var unten = Bohrungen(p.BohrungUnten, true);
        var oben = Bohrungen(p.BohrungOben, false);
        if (unten > gesamt + EPS)
            w.Add(new Befund($"Die Bohrung von unten ({CadModell.Mm(unten)} mm) ist tiefer als das Teil hoch ist ({CadModell.Mm(gesamt)} mm).",
                p.BohrungUnten.Select(b => b.T).Where(t => t != DURCH).Concat(p.Stufen.Select(s => s.H)).ToList()));
        if (oben > gesamt + EPS)
            w.Add(new Befund($"Die Bohrung von oben ({CadModell.Mm(oben)} mm) ist tiefer als das Teil hoch ist ({CadModell.Mm(gesamt)} mm).",
                p.BohrungOben.Select(b => b.T).Concat(p.Stufen.Select(s => s.H)).ToList()));
        if (unten <= gesamt + EPS && oben <= gesamt + EPS && unten + oben > gesamt + EPS)
            w.Add(new Befund($"Bohrungen von unten ({CadModell.Mm(unten)} mm) und oben ({CadModell.Mm(oben)} mm) sind zusammen tiefer als die Höhe ({CadModell.Mm(gesamt)} mm). Gehen sie ineinander über, die Tiefen so angeben, dass sie zusammen genau die Höhe ergeben.",
                p.BohrungUnten.Concat(p.BohrungOben).Select(b => b.T).Where(t => t != DURCH).Concat(p.Stufen.Select(s => s.H)).ToList()));
    }

    private static void PruefePlatte(Bauplan.Platte p, IReadOnlyDictionary<string, double> v, List<Befund> w)
    {
        if (!v.TryGetValue(p.L, out var l)) return;
        if (!v.TryGetValue(p.B, out var b)) return;
        var loecher = new List<(Loch Lo, (double, double) M, double R)>();
        foreach (var lo in p.Loecher)
            if (LochMitte(lo, l, b, v) is { } m) loecher.Add((lo, m, Oder0(v, lo.D) / 2));
        foreach (var (lo, m, r) in loecher)
        {
            if (m.Item1 - r < MIN_WAND - EPS || m.Item1 + r > l - MIN_WAND + EPS || m.Item2 - r < MIN_WAND - EPS || m.Item2 + r > b - MIN_WAND + EPS)
            {
                var bs = new List<string> { lo.D };
                if (lo.X != MITTE) bs.Add(lo.X);
                if (lo.Y != MITTE) bs.Add(lo.Y);
                bs.Add(p.L); bs.Add(p.B);
                w.Add(new Befund($"Loch {lo.D} (Ø {CadModell.Mm(2 * r)}) lässt mit dieser Lage keinen Rand von mindestens {CadModell.Mm(MIN_WAND)} mm.", bs));
            }
        }
        for (var i = 0; i < loecher.Count; i++)
            for (var j = i + 1; j < loecher.Count; j++)
            {
                var (a, ma, ra) = loecher[i]; var (c, mc, rc) = loecher[j];
                if (double.Hypot(ma.Item1 - mc.Item1, ma.Item2 - mc.Item2) < ra + rc + MIN_WAND - EPS)
                    w.Add(new Befund($"Die Löcher {a.D} und {c.D} überschneiden sich oder lassen weniger als {CadModell.Mm(MIN_WAND)} mm Steg.",
                        new[] { a.D, a.X, a.Y, c.D, c.X, c.Y }.Where(x => x != MITTE).ToList()));
            }
    }

    internal static (double, double)? LochMitte(Loch lo, double l, double b, IReadOnlyDictionary<string, double> v)
    {
        double x, y;
        if (lo.X == MITTE) x = l / 2; else if (!v.TryGetValue(lo.X, out x)) return null;
        if (lo.Y == MITTE) y = b / 2; else if (!v.TryGetValue(lo.Y, out y)) return null;
        return (x, y);
    }

    // ------------------------------------------------------------------ Drehprofil

    /// <summary>
    /// Geschlossenes Halbschnitt-Profil gegen den Uhrzeigersinn (Material links), nur achsparallele Kanten.
    /// Voraussetzung: Pruefen ohne Befund.
    /// </summary>
    public static List<ProfilSeg> Drehprofil(Bauplan.Drehteil p, IReadOnlyDictionary<string, double> v)
    {
        W Wb(string b) => new(Wert(v, b), b);
        var radien = p.Stufen.Select(s => Wb(s.D).Halb()).ToList();
        var grenzen = new List<W> { W.NULL };
        foreach (var s in p.Stufen) grenzen.Add(grenzen[^1] + Wb(s.H));
        var hoehe = grenzen[^1];
        // Bohrungen von unten: (Radius, Tiefe kumuliert)
        var t = W.NULL;
        var oben = new List<(W R, W Tiefe)>();
        foreach (var b in p.BohrungOben) { t = t + Wb(b.T); oben.Add((Wb(b.D).Halb(), t)); }
        var obenGesamt = t;
        t = W.NULL;
        // „durch“ von unten endet an der Bohrung von oben (bzw. oben am Teil).
        var unten = new List<(W R, W Tiefe)>();
        foreach (var b in p.BohrungUnten) { t = b.T == DURCH ? hoehe - obenGesamt : t + Wb(b.T); unten.Add((Wb(b.D).Halb(), t)); }
        var tiefeUnten = unten.Count > 0 ? unten[^1].Tiefe : W.NULL;
        var tiefeOben = oben.Count > 0 ? oben[^1].Tiefe : W.NULL;
        var verbunden = tiefeUnten.V + tiefeOben.V >= hoehe.V - EPS;

        var pkt = new List<(PP P, bool Aussen)>(); // Punkt + Art der Kante, die dort beginnt
        void Add(W r, W z, bool aussen) => pkt.Add((new PP(r, z), aussen));
        var rStart = unten.Count > 0 ? unten[0].R : verbunden ? oben[^1].R : W.NULL;
        Add(rStart, W.NULL, true);
        for (var i = 0; i < radien.Count; i++)
        {
            Add(radien[i], grenzen[i], true);
            Add(radien[i], grenzen[i + 1], true);
        }
        // Deckel: von außen nach innen bis zur oberen Bohrung bzw. Achse; danach innen
        var rDeckel = oben.Count > 0 ? oben[0].R : verbunden ? unten[^1].R : W.NULL;
        Add(rDeckel, hoehe, false);
        for (var i = 0; i < oben.Count; i++)
        {
            var (r, tiefe) = oben[i];
            if (i > 0) Add(r, hoehe - oben[i - 1].Tiefe, false);
            Add(r, hoehe - tiefe, false);
        }
        if (!verbunden)
        {
            Add(W.NULL, hoehe - tiefeOben, false);
            Add(W.NULL, tiefeUnten, false);
        }
        for (var i = unten.Count - 1; i >= 0; i--)
        {
            var (r, tiefe) = unten[i];
            Add(r, tiefe, false);
            Add(r, i > 0 ? unten[i - 1].Tiefe : W.NULL, false);
        }
        return Bereinigen(pkt);
    }

    /// <summary>Entfernt Kanten der Länge null und fasst gleich gerichtete Nachbarkanten zusammen.</summary>
    private static List<ProfilSeg> Bereinigen(List<(PP P, bool Aussen)> roh)
    {
        var p = roh.ToList();
        var geaendert = true;
        static bool Gleich(PP a, PP b) => Math.Abs(a.R.V - b.R.V) < EPS && Math.Abs(a.Z.V - b.Z.V) < EPS;
        while (geaendert && p.Count > 2)
        {
            geaendert = false;
            for (var i = 0; i < p.Count; i++)
            {
                var n = (i + 1) % p.Count;
                if (Gleich(p[i].P, p[n].P))
                {
                    // Die Kante i hat Länge null: Punkt i fällt weg, die Kante davor endet nun in n.
                    p.RemoveAt(i); geaendert = true; break;
                }
            }
            if (geaendert) continue;
            for (var i = 0; i < p.Count; i++)
            {
                var vor = p[(i - 1 + p.Count) % p.Count].P; var hier = p[i].P; var nach = p[(i + 1) % p.Count].P;
                var senkrecht = Math.Abs(vor.R.V - hier.R.V) < EPS && Math.Abs(hier.R.V - nach.R.V) < EPS;
                var waagrecht = Math.Abs(vor.Z.V - hier.Z.V) < EPS && Math.Abs(hier.Z.V - nach.Z.V) < EPS;
                if (senkrecht || waagrecht)
                {
                    var vi = (i - 1 + p.Count) % p.Count;
                    p[vi] = (p[vi].P, p[vi].Aussen || p[i].Aussen);
                    p.RemoveAt(i); geaendert = true; break;
                }
            }
        }
        var segs = new List<ProfilSeg>(p.Count);
        for (var i = 0; i < p.Count; i++) segs.Add(new ProfilSeg(p[i].P, p[(i + 1) % p.Count].P, p[i].Aussen));
        return segs;
    }

    // ------------------------------------------------------------------ Dreiecksnetz

    private sealed class NetzBau
    {
        private readonly List<float> p = new();
        private readonly List<float> n = new();
        private readonly List<int> m = new();
        /// <summary>Merkmal der nächsten Dreiecke.</summary>
        public int Marke = -1;

        public void Tri(double[] a, double[] b, double[] c, double[] na, double[] nb, double[] nc)
        {
            var ux = b[0] - a[0]; var uy = b[1] - a[1]; var uz = b[2] - a[2];
            var vx = c[0] - a[0]; var vy = c[1] - a[1]; var vz = c[2] - a[2];
            var fl = double.Hypot(double.Hypot(uy * vz - uz * vy, uz * vx - ux * vz), ux * vy - uy * vx);
            if (fl < 1e-12) return;
            foreach (var q in new[] { a, b, c }) foreach (var x in q) p.Add((float)x);
            foreach (var q in new[] { na, nb, nc }) foreach (var x in q) n.Add((float)x);
            m.Add(Marke);
        }

        public void Tri(double[] a, double[] b, double[] c, double[] nn) => Tri(a, b, c, nn, nn, nn);

        public Netz Netz() => new(p.ToArray(), n.ToArray(), m.ToArray());
    }

    public static Netz Netz(Geometrie g) => g.Plan switch
    {
        Bauplan.Drehteil plan => Drehnetz(Drehprofil(plan, g.Werte), Passproben.DrehBereiche(plan, g.Werte).Marke),
        Bauplan.Platte plan => Plattennetz(plan, g.Werte),
        Bauplan.Freiform plan => Freinetz(plan, g.Werte),
        _ => throw new ArgumentException("Unbekannter Bauplan."),
    };

    private static Netz Freinetz(Bauplan.Freiform plan, IReadOnlyDictionary<string, double> v)
    {
        var bau = new NetzBau();
        var r = CadFreiform.Raster(plan, v);
        var glatt = CadFreiform.Normalen(r);
        // Punkte der Deckfläche (z > 0 und Lage im Raster) bekommen die gemittelte Normale, Wand und Boden ihre Flächennormale.
        var lage = new Dictionary<(long, long, long), double[]>();
        static long Rund(double x) => (long)Math.Floor(x * 1e6 + 0.5);
        static (long, long, long) Schluessel(double[] p) => (Rund(p[0]), Rund(p[1]), Rund(p[2]));
        for (var k = 0; k < r.X.Length; k++)
            for (var i = 0; i < CadFreiform.FREI_WINKEL; i++) lage[Schluessel(new[] { r.X[k][i], r.Y[k][i], r.Z[k][i] })] = glatt.N[k][i];
        lage[Schluessel(new[] { r.Mx, r.My, r.Mz })] = glatt.Mitte;
        CadFreiform.NetzDreiecke(r, (a, b, c) =>
        {
            // Flächennormale je Dreieck (die Rundungen entstehen aus dem feinen Raster)
            var ux = b[0] - a[0]; var uy = b[1] - a[1]; var uz = b[2] - a[2]; var vx = c[0] - a[0]; var vy = c[1] - a[1]; var vz = c[2] - a[2];
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx;
            var l = Math.Max(Math.Sqrt(nx * nx + ny * ny + nz * nz), 1e-12);
            var flach = new[] { nx / l, ny / l, nz / l };
            // Deckfläche: Normale zeigt nach oben (Wand waagrecht, Boden nach unten).
            if (flach[2] > 0.05)
                bau.Tri(a, b, c, lage.GetValueOrDefault(Schluessel(a)) ?? flach, lage.GetValueOrDefault(Schluessel(b)) ?? flach, lage.GetValueOrDefault(Schluessel(c)) ?? flach);
            else bau.Tri(a, b, c, flach);
        });
        return bau.Netz();
    }

    private static Netz Drehnetz(List<ProfilSeg> profil, Func<ProfilSeg, int> marke)
    {
        var bau = new NetzBau();
        var c = new double[KREIS_TEILE + 1];
        var s = new double[KREIS_TEILE + 1];
        for (var i = 0; i <= KREIS_TEILE; i++)
        {
            c[i] = Math.Cos(2 * Math.PI * (i % KREIS_TEILE) / KREIS_TEILE);
            s[i] = Math.Sin(2 * Math.PI * (i % KREIS_TEILE) / KREIS_TEILE);
        }
        foreach (var seg in profil.Where(x => !x.Achse))
        {
            var ra = seg.A.R.V; var za = seg.A.Z.V; var rb = seg.B.R.V; var zb = seg.B.Z.V;
            var dr = rb - ra; var dz = zb - za; var l = double.Hypot(dr, dz);
            var nr = dz / l; var nz = -dr / l;
            bau.Marke = marke(seg);
            for (var i = 0; i < KREIS_TEILE; i++)
            {
                double[] a0 = { ra * c[i], ra * s[i], za }, a1 = { ra * c[i + 1], ra * s[i + 1], za };
                double[] b0 = { rb * c[i], rb * s[i], zb }, b1 = { rb * c[i + 1], rb * s[i + 1], zb };
                double[] n0 = { nr * c[i], nr * s[i], nz }, n1 = { nr * c[i + 1], nr * s[i + 1], nz };
                bau.Tri(a0, a1, b1, n0, n1, n1);
                bau.Tri(a0, b1, b0, n0, n1, n0);
            }
        }
        return bau.Netz();
    }

    private static Netz Plattennetz(Bauplan.Platte p, IReadOnlyDictionary<string, double> v)
    {
        var l = Wert(v, p.L); var b = Wert(v, p.B); var h = Wert(v, p.H);
        var bau = new NetzBau();
        var n = KREIS_TEILE / 2;
        var kreise = new List<((double X, double Y, double R) M, List<double[]> Pts)>();
        foreach (var lo in p.Loecher)
        {
            var (x, y) = LochMitte(lo, l, b, v) ?? throw new NullReferenceException();
            var r = Wert(v, lo.D) / 2;
            // Im Uhrzeigersinn (Loch im gegen den Uhrzeigersinn laufenden Außenrand)
            var pts = new List<double[]>(n);
            for (var k = 0; k < n; k++) { var t = -2 * Math.PI * k / n; pts.Add(new[] { x + r * Math.Cos(t), y + r * Math.Sin(t) }); }
            kreise.Add(((x, y, r), pts));
        }
        var daten = new List<double>();
        foreach (var (px, py) in new[] { (0.0, 0.0), (l, 0.0), (l, b), (0.0, b) }) { daten.Add(px); daten.Add(py); }
        var lochStart = new List<int>();
        foreach (var (_, pts) in kreise) { lochStart.Add(daten.Count / 2); foreach (var q in pts) { daten.Add(q[0]); daten.Add(q[1]); } }
        var xy = daten.ToArray();
        var tris = Earcut.Dreiecke(xy, lochStart.ToArray());
        double[] Pt(int k, double z) => new[] { xy[2 * k], xy[2 * k + 1], z };
        for (var i = 0; i < tris.Length; i += 3)
        {
            int i0 = tris[i], i1 = tris[i + 1], i2 = tris[i + 2];
            var f = (xy[2 * i1] - xy[2 * i0]) * (xy[2 * i2 + 1] - xy[2 * i0 + 1]) - (xy[2 * i1 + 1] - xy[2 * i0 + 1]) * (xy[2 * i2] - xy[2 * i0]);
            if (f < 0) (i1, i2) = (i2, i1);
            bau.Tri(Pt(i0, h), Pt(i1, h), Pt(i2, h), new[] { 0.0, 0.0, 1.0 });
            bau.Tri(Pt(i0, 0.0), Pt(i2, 0.0), Pt(i1, 0.0), new[] { 0.0, 0.0, -1.0 });
        }
        foreach (var (ecken, nn) in PlattenSeiten(l, b, h))
        {
            bau.Tri(ecken[0], ecken[1], ecken[2], nn); bau.Tri(ecken[0], ecken[2], ecken[3], nn);
        }
        for (var lochNr = 0; lochNr < kreise.Count; lochNr++)
        {
            var (m, pts) = kreise[lochNr];
            bau.Marke = lochNr;
            for (var k = 0; k < pts.Count; k++)
            {
                // Wand: Punkte laufen im Uhrzeigersinn; Normale zeigt in das Loch.
                var a = pts[k]; var c = pts[(k + 1) % pts.Count];
                var na = new[] { (m.X - a[0]) / m.R, (m.Y - a[1]) / m.R, 0.0 };
                var nc = new[] { (m.X - c[0]) / m.R, (m.Y - c[1]) / m.R, 0.0 };
                var a0 = new[] { a[0], a[1], 0.0 }; var a1 = new[] { a[0], a[1], h };
                var c0 = new[] { c[0], c[1], 0.0 }; var c1 = new[] { c[0], c[1], h };
                bau.Tri(a0, c1, a1, na, nc, na);
                bau.Tri(a0, c0, c1, na, nc, nc);
            }
        }
        return bau.Netz();
    }

    /// <summary>Die vier Seitenflächen einer Platte, Ecken gegen den Uhrzeigersinn von außen gesehen, mit Außennormale.</summary>
    internal static List<(List<double[]> Ecken, double[] Normale)> PlattenSeiten(double l, double b, double h)
    {
        static double[] P(double x, double y, double z) => new[] { x, y, z };
        return new List<(List<double[]>, double[])>
        {
            (new List<double[]> { P(0.0, 0.0, 0.0), P(l, 0.0, 0.0), P(l, 0.0, h), P(0.0, 0.0, h) }, P(0.0, -1.0, 0.0)),
            (new List<double[]> { P(0.0, b, 0.0), P(0.0, b, h), P(l, b, h), P(l, b, 0.0) }, P(0.0, 1.0, 0.0)),
            (new List<double[]> { P(0.0, 0.0, 0.0), P(0.0, 0.0, h), P(0.0, b, h), P(0.0, b, 0.0) }, P(-1.0, 0.0, 0.0)),
            (new List<double[]> { P(l, 0.0, 0.0), P(l, b, 0.0), P(l, b, h), P(l, 0.0, h) }, P(1.0, 0.0, 0.0)),
        };
    }

    // ------------------------------------------------------------------ Technische Ansichten

    public static List<Ansicht> Ansichten(Geometrie g) => g.Plan switch
    {
        Bauplan.Drehteil plan => DrehteilAnsichten(plan, g.Werte),
        Bauplan.Platte plan => PlattenAnsichten(plan, g.Werte),
        Bauplan.Freiform plan => CadFreiform.Ansichten(plan, g.Werte),
        _ => throw new ArgumentException("Unbekannter Bauplan."),
    };

    private static List<Ansicht> DrehteilAnsichten(Bauplan.Drehteil p, IReadOnlyDictionary<string, double> v)
    {
        var profil = Drehprofil(p, v);
        var hoehe = Summe(p.Stufen, s => Wert(v, s.H));
        var rMax = p.Stufen.Max(s => Wert(v, s.D)) / 2;
        var ueber = Math.Max(1.5, 0.06 * Math.Max(hoehe, 2 * rMax));
        var mitte = new Element.Strecke(0.0, -ueber, 0.0, hoehe + ueber, Linienart.Mitte);

        // Vorderansicht: Außenkontur sichtbar, Bohrungen verdeckt
        List<Element> Kontur(bool verdecktInnen)
        {
            var l = new List<Element>();
            foreach (var s in profil.Where(x => !x.Achse))
            {
                var art = s.Aussen || !verdecktInnen ? Linienart.Kante : Linienart.Verdeckt;
                if (s.Senkrecht)
                {
                    var r = s.A.R.V;
                    l.Add(new Element.Strecke(r, s.A.Z.V, r, s.B.Z.V, art)); l.Add(new Element.Strecke(-r, s.A.Z.V, -r, s.B.Z.V, art));
                }
                else
                {
                    var r = Math.Max(s.A.R.V, s.B.R.V); var z = s.A.Z.V;
                    if (verdecktInnen) l.Add(new Element.Strecke(-r, z, r, z, art));
                    else
                    {
                        var r0 = Math.Min(s.A.R.V, s.B.R.V);
                        l.Add(new Element.Strecke(r0, z, r, z, art)); l.Add(new Element.Strecke(-r, z, -r0, z, art));
                    }
                }
            }
            l.Add(mitte);
            return l;
        }

        var grenzen = new List<double> { 0.0 };
        foreach (var s in p.Stufen) grenzen.Add(grenzen[^1] + Wert(v, s.H));
        var durchmesser = p.Stufen.Select((s, i) => (B: s.D, R: Wert(v, s.D) / 2, Z: grenzen[i])).DistinctBy(x => x.B)
            .OrderBy(x => x.R).ToList();
        var aussenMasse = new List<Bemassung>();
        for (var k = 0; k < durchmesser.Count; k++)
        {
            var (b, r, z) = durchmesser[k];
            aussenMasse.Add(new Bemassung(b, -r, z, r, z, true, Seite.Unten, k, durchmesser: true));
        }
        for (var i = 0; i < p.Stufen.Count; i++)
        {
            var s = p.Stufen[i];
            var r = Wert(v, s.D) / 2;
            aussenMasse.Add(new Bemassung(s.H, r, grenzen[i], r, grenzen[i + 1], false, Seite.Rechts, 0));
        }
        var liste = new List<Ansicht> { new("Vorderansicht", Kontur(true), aussenMasse) };

        var bohrungen = p.BohrungUnten.Count > 0 || p.BohrungOben.Count > 0;
        if (bohrungen)
        {
            var schnittR = profil.Select(s => (s.A.R.V, s.A.Z.V)).ToList();
            var schnittL = profil.Select(s => (-s.A.R.V, s.A.Z.V)).ToList();
            var innen = new List<Bemassung>();
            var t = 0.0;
            var ebeneU = 0;
            for (var i = 0; i < p.BohrungUnten.Count; i++)
            {
                var b = p.BohrungUnten[i];
                var r = Wert(v, b.D) / 2;
                var tiefe = b.T == DURCH ? hoehe - t - Summe(p.BohrungOben, o => Wert(v, o.T)) : Wert(v, b.T);
                innen.Add(new Bemassung(b.D, -r, t, r, t, true, Seite.Unten, ebeneU++, durchmesser: true));
                if (b.T != DURCH) innen.Add(new Bemassung(b.T, -r, t, -r, t + tiefe, false, Seite.Links, i));
                t += tiefe;
            }
            t = 0.0;
            var ebeneO = 0;
            for (var i = 0; i < p.BohrungOben.Count; i++)
            {
                var b = p.BohrungOben[i];
                var r = Wert(v, b.D) / 2;
                var tiefe = Wert(v, b.T);
                innen.Add(new Bemassung(b.D, -r, hoehe - t, r, hoehe - t, true, Seite.Oben, ebeneO++, durchmesser: true));
                innen.Add(new Bemassung(b.T, -r, hoehe - t, -r, hoehe - t - tiefe, false, Seite.Links, p.BohrungUnten.Count + i));
                t += tiefe;
            }
            for (var i = 0; i < p.Stufen.Count; i++)
            {
                var s = p.Stufen[i];
                var r = Wert(v, s.D) / 2;
                innen.Add(new Bemassung(s.H, r, grenzen[i], r, grenzen[i + 1], false, Seite.Rechts, 0));
            }
            var elemente = new List<Element> { new Element.Schnitt(schnittR), new Element.Schnitt(schnittL) };
            elemente.AddRange(Kontur(false));
            liste.Add(new Ansicht("Schnitt A–A (Mitte)", elemente, innen));
        }

        // Draufsicht: Kreise um die Achse
        var kreise = new List<Element>();
        for (var i = 0; i < p.Stufen.Count; i++)
        {
            var r = Wert(v, p.Stufen[i].D) / 2;
            var verdeckt = p.Stufen.Skip(i + 1).Any(x => Wert(v, x.D) / 2 > r + EPS);
            kreise.Add(new Element.Kreis(0.0, 0.0, r, verdeckt ? Linienart.Verdeckt : Linienart.Kante));
        }
        double? obenMin = p.BohrungOben.Count == 0 ? null : p.BohrungOben.Min(x => Wert(v, x.D) / 2);
        foreach (var b in p.BohrungOben) kreise.Add(new Element.Kreis(0.0, 0.0, Wert(v, b.D) / 2));
        var tiefeO = Summe(p.BohrungOben, x => Wert(v, x.T));
        var tiefeU = p.BohrungUnten.Any(x => x.T == DURCH) ? hoehe - tiefeO : Summe(p.BohrungUnten, x => Wert(v, x.T));
        var durch = tiefeU + tiefeO >= hoehe - EPS;
        foreach (var b in p.BohrungUnten)
        {
            var r = Wert(v, b.D) / 2;
            var sichtbar = durch && (obenMin == null || r <= obenMin + EPS) && p.BohrungUnten.All(o => Wert(v, o.D) / 2 >= r - EPS);
            kreise.Add(new Element.Kreis(0.0, 0.0, r, sichtbar ? Linienart.Kante : Linienart.Verdeckt));
        }
        var mm = rMax * 1.12;
        kreise.Add(new Element.Strecke(-mm, 0.0, mm, 0.0, Linienart.Mitte)); kreise.Add(new Element.Strecke(0.0, -mm, 0.0, mm, Linienart.Mitte));
        var draufMasse = new List<Bemassung>();
        for (var k = 0; k < durchmesser.Count; k++)
        {
            var (b, r, _) = durchmesser[k];
            draufMasse.Add(new Bemassung(b, -r, 0.0, r, 0.0, true, Seite.Unten, k, durchmesser: true));
        }
        if (p.BohrungOben.Count > 0)
        {
            var b = p.BohrungOben[0];
            var r = Wert(v, b.D) / 2;
            draufMasse.Add(new Bemassung(b.D, -r, 0.0, r, 0.0, true, Seite.Oben, 0, durchmesser: true));
        }
        liste.Add(new Ansicht("Draufsicht", kreise, draufMasse));
        return liste;
    }

    private static List<Ansicht> PlattenAnsichten(Bauplan.Platte p, IReadOnlyDictionary<string, double> v)
    {
        var l = Wert(v, p.L); var b = Wert(v, p.B); var h = Wert(v, p.H);
        var loecher = p.Loecher.Select(lo => (Lo: lo, M: LochMitte(lo, l, b, v) ?? throw new NullReferenceException(), R: Wert(v, lo.D) / 2)).ToList();
        var ueber = Math.Max(1.0, 0.04 * Math.Max(l, b));
        static List<Element> Rechteck(double w, double hh) => new()
        {
            new Element.Strecke(0.0, 0.0, w, 0.0), new Element.Strecke(w, 0.0, w, hh), new Element.Strecke(w, hh, 0.0, hh), new Element.Strecke(0.0, hh, 0.0, 0.0),
        };
        var drauf = Rechteck(l, b);
        foreach (var (_, m, r) in loecher)
        {
            drauf.Add(new Element.Kreis(m.Item1, m.Item2, r));
            drauf.Add(new Element.Strecke(m.Item1 - r - ueber, m.Item2, m.Item1 + r + ueber, m.Item2, Linienart.Mitte));
            drauf.Add(new Element.Strecke(m.Item1, m.Item2 - r - ueber, m.Item1, m.Item2 + r + ueber, Linienart.Mitte));
        }
        var draufMasse = new List<Bemassung>
        {
            new(p.L, 0.0, 0.0, l, 0.0, true, Seite.Unten, 0),
            new(p.B, l, 0.0, l, b, false, Seite.Rechts, 0),
        };
        var oben = 0; var links = 0;
        foreach (var (lo, m, r) in loecher.DistinctBy(x => x.Lo.D))
            draufMasse.Add(new Bemassung(lo.D, m.Item1 - r, m.Item2, m.Item1 + r, m.Item2, true, Seite.Oben, oben++, durchmesser: true));
        foreach (var (lo, m, _) in loecher.Where(x => x.Lo.X != MITTE).DistinctBy(x => x.Lo.X))
            draufMasse.Add(new Bemassung(lo.X, 0.0, b, m.Item1, m.Item2, true, Seite.Oben, oben++));
        foreach (var (lo, m, _) in loecher.Where(x => x.Lo.Y != MITTE).DistinctBy(x => x.Lo.Y))
            draufMasse.Add(new Bemassung(lo.Y, 0.0, 0.0, m.Item1, m.Item2, false, Seite.Links, links++));
        var vorne = Rechteck(l, h);
        foreach (var (_, m, r) in loecher)
        {
            vorne.Add(new Element.Strecke(m.Item1 - r, 0.0, m.Item1 - r, h, Linienart.Verdeckt));
            vorne.Add(new Element.Strecke(m.Item1 + r, 0.0, m.Item1 + r, h, Linienart.Verdeckt));
            vorne.Add(new Element.Strecke(m.Item1, -ueber, m.Item1, h + ueber, Linienart.Mitte));
        }
        var seite = Rechteck(b, h);
        foreach (var (_, m, r) in loecher)
        {
            seite.Add(new Element.Strecke(m.Item2 - r, 0.0, m.Item2 - r, h, Linienart.Verdeckt));
            seite.Add(new Element.Strecke(m.Item2 + r, 0.0, m.Item2 + r, h, Linienart.Verdeckt));
            seite.Add(new Element.Strecke(m.Item2, -ueber, m.Item2, h + ueber, Linienart.Mitte));
        }
        return new List<Ansicht>
        {
            new("Draufsicht", drauf, draufMasse),
            new("Vorderansicht", vorne, new[] { new Bemassung(p.L, 0.0, 0.0, l, 0.0, true, Seite.Unten, 0), new Bemassung(p.H, l, 0.0, l, h, false, Seite.Rechts, 0) }),
            new("Seitenansicht (von rechts)", seite, new[] { new Bemassung(p.B, 0.0, 0.0, b, 0.0, true, Seite.Unten, 0), new Bemassung(p.H, b, 0.0, b, h, false, Seite.Rechts, 0) }),
        };
    }

    /// <summary>Volumen in mm³ (zur Kontrolle der Exporte).</summary>
    public static double Volumen(Geometrie g)
    {
        var v = g.Werte;
        switch (g.Plan)
        {
            case Bauplan.Drehteil plan:
                {
                    // ∮ r² dz über die geschlossene Kurve = Volumen/π mit Vorzeichen
                    var prof = Drehprofil(plan, v);
                    var a = 0.0;
                    foreach (var s in prof) a += (s.A.R.V * s.A.R.V) * (s.B.Z.V - s.A.Z.V);
                    return Math.Abs(a) * Math.PI;
                }
            case Bauplan.Platte plan:
                {
                    var l = Wert(v, plan.L); var b = Wert(v, plan.B); var h = Wert(v, plan.H);
                    return l * b * h - Summe(plan.Loecher, lo => { var r = Wert(v, lo.D) / 2; return Math.PI * r * r * h; });
                }
            case Bauplan.Freiform:
                return CadFreiform.NetzVolumen(Netz(g));
            default:
                throw new ArgumentException("Unbekannter Bauplan.");
        }
    }
}
