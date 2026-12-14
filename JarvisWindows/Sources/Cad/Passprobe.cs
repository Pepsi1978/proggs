namespace JarvisWindows;

// Merkmale (Löcher, Bohrungen, Außenstufen) und gezielte Passproben (Port von cad/Passprobe.kt, alles in mm).
// Eine Passprobe ist ein eigener, kleinerer Bauplan mit festen Werten, abgeleitet aus dem Original: Durchmesser, Tiefen und
// Abstände der gewählten Merkmale bleiben 1:1, nur außen wird weggeschnitten. Netz, 3MF und Volumen kommen aus denselben
// Funktionen wie beim Original. Der Entwurf selbst wird nie verändert.

/// <summary>Ein Merkmal-Bereich eines Drehteils: Radius und z-Bereich (von unten gemessen).</summary>
public sealed class DrehBereich
{
    public DrehBereich(int id, double r, double z0, double z1) { Id = id; R = r; Z0 = z0; Z1 = z1; }
    public int Id { get; }
    public double R { get; }
    public double Z0 { get; }
    public double Z1 { get; }
}

public sealed class DrehBereiche
{
    public DrehBereiche(double hoehe, List<DrehBereich> stufen, List<DrehBereich> unten, List<DrehBereich> oben)
    {
        Hoehe = hoehe; Stufen = stufen; Unten = unten; Oben = oben;
    }
    public double Hoehe { get; }
    public List<DrehBereich> Stufen { get; }
    public List<DrehBereich> Unten { get; }
    public List<DrehBereich> Oben { get; }

    private const double EPS = CadGeometrie.EPS;

    /// <summary>Welches Merkmal eine Profilkante bildet (-1: Boden, Deckel, Absätze außen).</summary>
    public int Marke(ProfilSeg s)
    {
        var ra = s.A.R.V; var rb = s.B.R.V; var za = s.A.Z.V; var zb = s.B.Z.V;
        if (s.Senkrecht)
        {
            var zm = (za + zb) / 2;
            var liste = s.Aussen ? Stufen : Unten.Concat(Oben).ToList();
            return liste.FirstOrDefault(it => Math.Abs(it.R - ra) < 1e-6 && zm > it.Z0 - EPS && zm < it.Z1 + EPS)?.Id ?? -1;
        }
        if (s.Aussen) return -1;
        // Waagrechte Innenkante: Grund oder Absatz einer Bohrung gehört zur weiteren der beiden Bohrungen.
        var r = Math.Max(ra, rb);
        if (Unten.FirstOrDefault(it => Math.Abs(it.R - r) < 1e-6 && Math.Abs(it.Z1 - za) < 1e-6) is { } u) return u.Id;
        if (Oben.FirstOrDefault(it => Math.Abs(it.R - r) < 1e-6 && Math.Abs(it.Z0 - za) < 1e-6) is { } o) return o.Id;
        return -1;
    }

    public List<DrehBereich> Alle() => Stufen.Concat(Unten).Concat(Oben).ToList();

    public double InnenRadius(double z)
    {
        var treffer = Unten.Concat(Oben).Where(it => z > it.Z0 - EPS && z < it.Z1 + EPS).ToList();
        return treffer.Count == 0 ? 0.0 : treffer.Max(it => it.R);
    }
}

/// <summary>Unsichtbare Scheibe in einer Öffnung (z waagrecht): Wer gerade durch ein Loch blickt, trifft sonst nichts.</summary>
public sealed class Scheibe
{
    public Scheibe(double x, double y, double z, double r) { X = x; Y = y; Z = z; R = r; }
    public double X { get; }
    public double Y { get; }
    public double Z { get; }
    public double R { get; }
}

public sealed class Merkmal
{
    public Merkmal(int id, string titel, List<string> buchstaben, List<Scheibe> scheiben, double[]? anker)
    {
        Id = id; Titel = titel; Buchstaben = buchstaben; Scheiben = scheiben; Anker = anker;
    }
    public int Id { get; }
    public string Titel { get; }
    /// <summary>Maßbuchstaben, die das Merkmal bestimmen (Durchmesser zuerst).</summary>
    public List<string> Buchstaben { get; }
    public List<Scheibe> Scheiben { get; }
    /// <summary>Mittelpunkt für die Auswahl per Nähe, wenn der Klick knapp danebengeht; null = nur direkt.</summary>
    public double[]? Anker { get; }
}

/// <summary>Eine fertig abgeleitete Passprobe. Alle Längen in mm.</summary>
public sealed class Passprobe
{
    public Passprobe(Geometrie geometrie, string name, string dateiname, List<Merkmal> merkmale, List<string> zeilen, List<string> schnitt,
        List<double[]> grenzlinien, double volumenOriginal, double volumenProbe)
    {
        Geometrie = geometrie; Name = name; Dateiname = dateiname; Merkmale = merkmale; Zeilen = zeilen; Schnitt = schnitt;
        Grenzlinien = grenzlinien; VolumenOriginal = volumenOriginal; VolumenProbe = volumenProbe;
    }
    public Geometrie Geometrie { get; }
    public string Name { get; }
    public string Dateiname { get; }
    public List<Merkmal> Merkmale { get; }
    /// <summary>Relevante Maße mit Buchstaben des Originals, gut lesbar.</summary>
    public List<string> Zeilen { get; }
    /// <summary>Wo geschnitten wird und was echte Kante bleibt.</summary>
    public List<string> Schnitt { get; }
    /// <summary>Schnittgrenzen im Koordinatensystem des Originals (Strecken je 6 Werte), für die Anzeige im Modell.</summary>
    public List<double[]> Grenzlinien { get; }
    public double VolumenOriginal { get; }
    public double VolumenProbe { get; }
    public double Anteil => VolumenProbe / VolumenOriginal;
}

public abstract class PassprobeErgebnis
{
    public sealed class Ok : PassprobeErgebnis
    {
        public Ok(Passprobe probe) { Probe = probe; }
        public Passprobe Probe { get; }
    }

    public sealed class Abgelehnt : PassprobeErgebnis
    {
        public Abgelehnt(string grund) { Grund = grund; }
        public string Grund { get; }
    }
}

/// <summary>Die Funktionen auf oberster Ebene aus Passprobe.kt. Aufruf qualifiziert: Passproben.Merkmale(g), Passproben.Passprobe(e, auswahl).</summary>
public static class Passproben
{
    /// <summary>Kennungen: Außenstufe i = i, Bohrung von unten j = 100 + j, Bohrung von oben k = 200 + k; Platte: Loch i = i.</summary>
    public const int ID_UNTEN = 100;
    public const int ID_OBEN = 200;
    /// <summary>Ab diesem Volumenanteil lohnt eine Passprobe nicht: dann ehrlich das ganze Teil empfehlen.</summary>
    public const double PROBE_HOECHSTANTEIL = 0.8;
    /// <summary>Schnittreste unter dieser Breite werden nicht abgeschnitten, sondern bleiben am Probestück (keine dünnen Splitter).</summary>
    public const double PROBE_SPLITTER = 2.0;

    private const double EPS = CadGeometrie.EPS;
    private const string MITTE = CadModell.MITTE;
    private const string DURCH = CadModell.DURCH;

    private static double Wert(IReadOnlyDictionary<string, double> v, string b) =>
        v.TryGetValue(b, out var x) ? x : throw new KeyNotFoundException($"Key {b} is missing in the map.");

    private static string Mm(double v) => CadModell.Mm(v);

    /// <summary>Kotlin substringBefore: ohne Treffer der ganze Text.</summary>
    private static string Vor(string s, string trenner) { var i = s.IndexOf(trenner, StringComparison.Ordinal); return i < 0 ? s : s[..i]; }

    public static DrehBereiche DrehBereiche(Bauplan.Drehteil p, IReadOnlyDictionary<string, double> v)
    {
        var grenzen = new List<double> { 0.0 };
        foreach (var s in p.Stufen) grenzen.Add(grenzen[^1] + Wert(v, s.H));
        var hoehe = grenzen[^1];
        var stufen = p.Stufen.Select((s, i) => new DrehBereich(i, Wert(v, s.D) / 2, grenzen[i], grenzen[i + 1])).ToList();
        var obenGesamt = p.BohrungOben.Sum(b => Wert(v, b.T));
        var t = 0.0;
        var unten = new List<DrehBereich>();
        for (var j = 0; j < p.BohrungUnten.Count; j++)
        {
            var b = p.BohrungUnten[j];
            var tiefe = b.T == DURCH ? hoehe - obenGesamt - t : Wert(v, b.T);
            unten.Add(new DrehBereich(ID_UNTEN + j, Wert(v, b.D) / 2, t, t + tiefe));
            t += tiefe;
        }
        t = 0.0;
        var oben = new List<DrehBereich>();
        for (var k = 0; k < p.BohrungOben.Count; k++)
        {
            var b = p.BohrungOben[k];
            var tiefe = Wert(v, b.T);
            oben.Add(new DrehBereich(ID_OBEN + k, Wert(v, b.D) / 2, hoehe - t - tiefe, hoehe - t));
            t += tiefe;
        }
        return new DrehBereiche(hoehe, stufen, unten, oben);
    }

    public static List<Merkmal> Merkmale(Geometrie g)
    {
        switch (g.Plan)
        {
            case Bauplan.Platte p:
                {
                    var l = Wert(g.Werte, p.L); var b = Wert(g.Werte, p.B); var h = Wert(g.Werte, p.H);
                    var liste = new List<Merkmal>();
                    for (var i = 0; i < p.Loecher.Count; i++)
                    {
                        var lo = p.Loecher[i];
                        var (x, y) = CadGeometrie.LochMitte(lo, l, b, g.Werte) ?? throw new NullReferenceException();
                        var r = Wert(g.Werte, lo.D) / 2;
                        liste.Add(new Merkmal(i, $"Loch {i + 1} (Ø {lo.D})", new[] { lo.D, lo.X, lo.Y }.Where(it => it != MITTE).ToList(),
                            new List<Scheibe> { new(x, y, 0.0, r), new(x, y, h, r) }, new[] { x, y, h }));
                    }
                    return liste;
                }
            case Bauplan.Drehteil p:
                {
                    var db = DrehBereiche(p, g.Werte);
                    var liste = new List<Merkmal>();
                    for (var j = 0; j < p.BohrungUnten.Count; j++)
                    {
                        var bo = p.BohrungUnten[j];
                        var ber = db.Unten[j];
                        liste.Add(new Merkmal(ber.Id, $"Bohrung von unten {j + 1} (Ø {bo.D})", new[] { bo.D, bo.T }.Where(it => it != DURCH).ToList(),
                            j == 0 ? new List<Scheibe> { new(0.0, 0.0, 0.0, ber.R) } : new List<Scheibe>(), new[] { 0.0, 0.0, ber.Z0 }));
                    }
                    for (var k = 0; k < p.BohrungOben.Count; k++)
                    {
                        var bo = p.BohrungOben[k];
                        var ber = db.Oben[k];
                        liste.Add(new Merkmal(ber.Id, $"Bohrung von oben {k + 1} (Ø {bo.D})", new List<string> { bo.D, bo.T },
                            k == 0 ? new List<Scheibe> { new(0.0, 0.0, db.Hoehe, ber.R) } : new List<Scheibe>(), new[] { 0.0, 0.0, ber.Z1 }));
                    }
                    for (var i = 0; i < p.Stufen.Count; i++)
                    {
                        var s = p.Stufen[i];
                        liste.Add(new Merkmal(i, $"Außenstufe {i + 1} (Ø {s.D})", new List<string> { s.D, s.H }, new List<Scheibe>(), null));
                    }
                    return liste;
                }
            case Bauplan.Freiform:
                return new List<Merkmal>();
            default:
                throw new ArgumentException("Unbekannter Bauplan.");
        }
    }

    /// <summary>Material rund um ein Merkmal: halber Durchmesser, mindestens 4 mm, höchstens 10 mm.</summary>
    public static double ProbeRand(double d) => Math.Clamp(d / 2, 4.0, 10.0);

    public static PassprobeErgebnis Passprobe(Entwurf e, IReadOnlySet<int> auswahl)
    {
        if (auswahl.Count == 0) return new PassprobeErgebnis.Abgelehnt("Bitte zuerst ein Loch, eine Bohrung oder eine Außenstufe im Modell antippen.");
        var pr = CadGeometrie.Pruefen(e);
        if (!pr.Exportbereit)
        {
            var teile = pr.Widersprueche.Select(w => w.Text).ToList();
            if (pr.Ungemessen.Count > 0) teile.Add((e.AusIdee ? "noch festzulegen: " : "noch zu messen: ") + string.Join(", ", pr.Ungemessen));
            var offen = string.Join("; ", teile);
            return new PassprobeErgebnis.Abgelehnt($"Eine Passprobe braucht echte Maße: Alle Maße müssen {(e.AusIdee ? "festgelegt" : "gemessen")} und widerspruchsfrei sein ({offen}). Mit Schätzungen entstünde eine falsche Probe.");
        }
        var g = CadGeometrie.Geometrie(e);
        if (g == null) return new PassprobeErgebnis.Abgelehnt("Das Modell lässt sich nicht bauen.");
        var alle = Merkmale(g);
        var gewaehlt = alle.Where(it => auswahl.Contains(it.Id)).ToList();
        if (gewaehlt.Count != auswahl.Count) return new PassprobeErgebnis.Abgelehnt("Die Auswahl passt nicht mehr zum Modell. Bitte neu antippen.");
        var erg = g.Plan switch
        {
            Bauplan.Platte p => PlattenProbe(e, p, g.Werte, gewaehlt),
            Bauplan.Drehteil p => DrehProbe(e, p, g.Werte, gewaehlt),
            Bauplan.Freiform => new PassprobeErgebnis.Abgelehnt("Eine Freiform hat keine Bohrungen oder Stufen, die sich als Passprobe herauslösen lassen."),
            _ => throw new ArgumentException("Unbekannter Bauplan."),
        };
        if (erg is not PassprobeErgebnis.Ok ok) return erg;
        var probe = ok.Probe;
        // Sicherheitsnetz: Der Probeplan muss für sich widerspruchsfrei sein.
        if (CadGeometrie.Widersprueche(probe.Geometrie.Plan, probe.Geometrie.Werte).FirstOrDefault() is { } w1)
            return new PassprobeErgebnis.Abgelehnt($"Dieses Merkmal lässt sich nicht sauber als Probestück herauslösen ({w1.Text}).");
        if (probe.Anteil > PROBE_HOECHSTANTEIL) return new PassprobeErgebnis.Abgelehnt(
            $"Das Probestück wäre fast so groß wie das ganze Teil ({(int)(probe.Anteil * 100)} % des Volumens). Hier spart eine Passprobe kaum Material; drucke besser das Teil selbst.");
        return erg;
    }

    private static string Wort(Entwurf e, string b) => e.Mass(b) is { } m ? e.WertWort(m) : "gemessen";

    private sealed class L
    {
        public L(int nr, Loch lo, double x, double y, double r) { Nr = nr; Lo = lo; X = x; Y = y; R = r; }
        public int Nr { get; }
        public Loch Lo { get; }
        public double X { get; }
        public double Y { get; }
        public double R { get; }
    }

    private static PassprobeErgebnis PlattenProbe(Entwurf e, Bauplan.Platte p, IReadOnlyDictionary<string, double> v, List<Merkmal> gewaehlt)
    {
        var l = Wert(v, p.L); var b = Wert(v, p.B); var h = Wert(v, p.H);
        var loecher = p.Loecher.Select((lo, i) =>
        {
            var (x, y) = CadGeometrie.LochMitte(lo, l, b, v) ?? throw new NullReferenceException();
            return new L(i, lo, x, y, Wert(v, lo.D) / 2);
        }).ToList();
        var drin = gewaehlt.Select(m => loecher[m.Id]).ToList();
        double[] Fenster()
        {
            var x0 = drin.Min(it => it.X - it.R - ProbeRand(2 * it.R)); var x1 = drin.Max(it => it.X + it.R + ProbeRand(2 * it.R));
            var y0 = drin.Min(it => it.Y - it.R - ProbeRand(2 * it.R)); var y1 = drin.Max(it => it.Y + it.R + ProbeRand(2 * it.R));
            if (x0 < PROBE_SPLITTER) x0 = 0.0; if (l - x1 < PROBE_SPLITTER) x1 = l;
            if (y0 < PROBE_SPLITTER) y0 = 0.0; if (b - y1 < PROBE_SPLITTER) y1 = b;
            return new[] { x0, y0, Math.Max(x0, Math.Min(l, x1)), Math.Max(y0, Math.Min(b, y1)) };
        }
        // Nachbarlöcher, die das Fenster anschneiden würden, kommen ganz hinein (ihre Lage zu den gewählten bleibt so erhalten).
        var f = Fenster();
        var runden = 0;
        while (true)
        {
            var angeschnitten = loecher.Where(lo => !drin.Contains(lo)).Where(lo =>
            {
                var beruehrt = lo.X + lo.R > f[0] - CadGeometrie.MIN_WAND && lo.X - lo.R < f[2] + CadGeometrie.MIN_WAND
                    && lo.Y + lo.R > f[1] - CadGeometrie.MIN_WAND && lo.Y - lo.R < f[3] + CadGeometrie.MIN_WAND;
                return beruehrt;
            }).ToList();
            if (angeschnitten.Count == 0) break;
            drin.AddRange(angeschnitten);
            f = Fenster();
            if (++runden > loecher.Count + 1) return new PassprobeErgebnis.Abgelehnt("Die Löcher liegen so dicht, dass sich kein sauberes Probestück abgrenzen lässt.");
        }
        drin = drin.OrderBy(it => it.Nr).ToList();
        double fx0 = f[0], fy0 = f[1], fx1 = f[2], fy1 = f[3];
        var pl = fx1 - fx0; var pb = fy1 - fy0;
        var werte = new Dictionary<string, double> { ["p_l"] = pl, ["p_b"] = pb, ["p_h"] = h };
        var probeLoecher = drin.Select((lo, k) =>
        {
            werte[$"p_d{k}"] = 2 * lo.R; werte[$"p_x{k}"] = lo.X - fx0; werte[$"p_y{k}"] = lo.Y - fy0;
            return new Loch($"p_d{k}", $"p_x{k}", $"p_y{k}");
        }).ToList();
        var plan = new Bauplan.Platte("p_l", "p_b", "p_h", probeLoecher);
        var geo = new Geometrie(plan, werte);
        var zeilen = new List<string>
        {
            $"Probestück {Mm(pl)} × {Mm(pb)} mm, Dicke {p.H} = {Mm(h)} mm wie im Original (Maßstab 1:1, Einheit mm).",
        };
        foreach (var lo in drin)
        {
            var extra = gewaehlt.All(it => it.Id != lo.Nr) ? " (liegt mit im Fenster)" : "";
            zeilen.Add($"Loch {lo.Nr + 1}{extra}: Ø {lo.Lo.D} = {Mm(2 * lo.R)} mm {Wort(e, lo.Lo.D)}, Mitte {Mm(lo.X - fx0)} mm ab linker und {Mm(lo.Y - fy0)} mm ab vorderer Probekante.");
        }
        for (var i = 0; i < drin.Count; i++)
            for (var j = i + 1; j < drin.Count; j++)
            {
                var a = drin[i]; var c = drin[j];
                zeilen.Add($"Abstand Loch {a.Nr + 1} → Loch {c.Nr + 1}: {Mm(Math.Abs(c.X - a.X))} mm in x, {Mm(Math.Abs(c.Y - a.Y))} mm in y (wie im Original).");
            }
        var schnitt = new List<string>();
        void Kante(string name, bool echt, string wo) => schnitt.Add($"{name}: " + (echt ? "echte Außenkante des Teils" : $"Schnittkante bei {wo}"));
        Kante("Links", fx0 <= EPS, $"x = {Mm(fx0)} mm"); Kante("Rechts", fx1 >= l - EPS, $"x = {Mm(fx1)} mm");
        Kante("Vorne", fy0 <= EPS, $"y = {Mm(fy0)} mm"); Kante("Hinten", fy1 >= b - EPS, $"y = {Mm(fy1)} mm");
        var linien = Quader(fx0, fy0, 0.0, fx1, fy1, h);
        var name = $"{e.Name} – Passprobe " + string.Join("+", gewaehlt.Select(it => $"Loch {it.Id + 1}"));
        return new PassprobeErgebnis.Ok(new Passprobe(geo, name, Dateiname(e.Name, gewaehlt.Select(it => $"loch{it.Id + 1}").ToList()), gewaehlt, zeilen, schnitt, linien,
            CadGeometrie.Volumen(new Geometrie(p, v)), CadGeometrie.Volumen(geo)));
    }

    private sealed record Abschnitt(double Z0, double Z1, double Ra, double Ri);

    /// <summary>Gleiche Nachbarn zusammenfassen (Kotlin fold mit copy(z1 = …)).</summary>
    private static List<Abschnitt> Zusammen(IEnumerable<Abschnitt> liste, Func<Abschnitt, double> wert)
    {
        var acc = new List<Abschnitt>();
        foreach (var s in liste)
        {
            if (acc.Count > 0 && Math.Abs(wert(acc[^1]) - wert(s)) < 1e-9) acc[^1] = acc[^1] with { Z1 = s.Z1 };
            else acc.Add(s);
        }
        return acc;
    }

    private static PassprobeErgebnis DrehProbe(Entwurf e, Bauplan.Drehteil p, IReadOnlyDictionary<string, double> v, List<Merkmal> gewaehlt)
    {
        var db = DrehBereiche(p, v);
        var hoehe = db.Hoehe;
        var bereiche = gewaehlt.Select(m => db.Alle().First(it => it.Id == m.Id)).ToList();
        var nurBohrungen = bereiche.All(it => it.Id >= ID_UNTEN);
        // z-Band: gewählte Bereiche plus Rand, Reste unter PROBE_SPLITTER bleiben dran.
        var rand = ProbeRand(2 * bereiche.Max(it => it.R));
        var z0 = Math.Max(0.0, bereiche.Min(it => it.Z0) - rand);
        var z1 = Math.Min(hoehe, bereiche.Max(it => it.Z1) + rand);
        if (z0 < PROBE_SPLITTER) z0 = 0.0;
        if (hoehe - z1 < PROBE_SPLITTER) z1 = hoehe;
        // Liegt eine Stufen- oder Bohrungskante knapp innerhalb des Bands, wandert die Schnittebene auf sie: sonst bliebe ein Absatz,
        // dünner als PROBE_SPLITTER, der sich nicht drucken lässt (der Rand um das Merkmal ist ≥ 4 mm, bleibt also ≥ 2 mm).
        var kanten = db.Alle().SelectMany(it => new[] { it.Z0, it.Z1 }).ToList();
        var k0 = z0; var k1 = z1;
        var unten0 = kanten.Where(it => it > k0 + EPS && it < k0 + PROBE_SPLITTER).ToList();
        if (unten0.Count > 0) z0 = unten0.Max();
        var oben1 = kanten.Where(it => it < k1 - EPS && it > k1 - PROBE_SPLITTER).ToList();
        if (oben1.Count > 0) z1 = oben1.Min();
        var band = z1 - z0;
        if (band <= EPS) return new PassprobeErgebnis.Abgelehnt("Dieser Bereich hat keine Höhe.");

        // Bei reinen Bohrungen wird außen abgedreht: weitester Bohrungsradius im Band plus Rand (Schnittfläche).
        var bz0 = z0; var bz1 = z1;
        var roh = new List<double> { z0, z1 };
        roh.AddRange(db.Alle().SelectMany(it => new[] { it.Z0, it.Z1 }).Where(z => z > bz0 + EPS && z < bz1 - EPS));
        roh.Sort();
        var schnittpunkte = new List<double>();
        foreach (var z in roh) if (schnittpunkte.Count == 0 || z - schnittpunkte[^1] > 1e-9) schnittpunkte.Add(z);
        var rInnenMax = Enumerable.Range(0, schnittpunkte.Count - 1).Max(i => db.InnenRadius((schnittpunkte[i] + schnittpunkte[i + 1]) / 2));
        var rSchnitt = nurBohrungen ? rInnenMax + ProbeRand(2 * rInnenMax) : double.MaxValue;
        var abgedreht = false;
        var abschnitte = Enumerable.Range(0, schnittpunkte.Count - 1).Select(i =>
        {
            var a = schnittpunkte[i]; var c = schnittpunkte[i + 1]; var zm = (a + c) / 2;
            var raOrig = db.Stufen.First(it => zm > it.Z0 - EPS && zm < it.Z1 + EPS).R;
            double ra;
            if (raOrig > rSchnitt + EPS) { abgedreht = true; ra = rSchnitt; } else ra = raOrig;
            return new Abschnitt(a, c, ra, db.InnenRadius(zm));
        }).ToList();
        // Stufen außen und Bohrungen innen als neuer Bauplan, gleiche Nachbarn zusammengefasst.
        var werte = new Dictionary<string, double>();
        var stufen = new List<Stufe>();
        var k = 0;
        foreach (var s in Zusammen(abschnitte, it => it.Ra))
        {
            werte[$"p_sd{k}"] = 2 * s.Ra; werte[$"p_sh{k}"] = s.Z1 - s.Z0; stufen.Add(new Stufe($"p_sd{k}", $"p_sh{k}")); k++;
        }
        var innen = Zusammen(abschnitte, it => it.Ri);
        // Von unten: alle Bohrungsabschnitte ab dem Bandboden bis zum ersten massiven; von oben entsprechend von der Bandoberkante.
        var vonUnten = innen.TakeWhile(it => it.Ri > EPS).ToList();
        var vonOben = vonUnten.Count == innen.Count ? new List<Abschnitt>() : Enumerable.Reverse(innen).TakeWhile(it => it.Ri > EPS).ToList();
        var unten = vonUnten.Select((s, j) => { werte[$"p_ud{j}"] = 2 * s.Ri; werte[$"p_ut{j}"] = s.Z1 - s.Z0; return new Bohrung($"p_ud{j}", $"p_ut{j}"); }).ToList();
        var oben = vonOben.Select((s, j) => { werte[$"p_od{j}"] = 2 * s.Ri; werte[$"p_ot{j}"] = s.Z1 - s.Z0; return new Bohrung($"p_od{j}", $"p_ot{j}"); }).ToList();
        var plan = new Bauplan.Drehteil(stufen, unten, oben);
        var geo = new Geometrie(plan, werte);

        var zeilen = new List<string> { $"Probestück: Höhe {Mm(band)} mm (Original z {Mm(z0)} bis {Mm(z1)} mm von unten), Maßstab 1:1, Einheit mm." };
        foreach (var m in gewaehlt)
        {
            var ber = bereiche.First(it => it.Id == m.Id);
            var d = m.Buchstaben[0];
            string tiefe;
            if (m.Id >= ID_OBEN) { var t = p.BohrungOben[m.Id - ID_OBEN].T; tiefe = $"Tiefe {t} = {Mm(ber.Z1 - ber.Z0)} mm {Wort(e, t)}"; }
            else if (m.Id >= ID_UNTEN) { var t = p.BohrungUnten[m.Id - ID_UNTEN].T; tiefe = t == DURCH ? $"durchgehend, {Mm(ber.Z1 - ber.Z0)} mm lang" : $"Tiefe {t} = {Mm(ber.Z1 - ber.Z0)} mm {Wort(e, t)}"; }
            else { var hh = p.Stufen[m.Id].H; tiefe = $"Höhe {hh} = {Mm(ber.Z1 - ber.Z0)} mm {Wort(e, hh)}"; }
            zeilen.Add($"{Vor(m.Titel, " (")}: Ø {d} = {Mm(2 * ber.R)} mm {Wort(e, d)}, {tiefe} – unverändert.");
        }
        var schnitt = new List<string>
        {
            z0 <= EPS ? "Unten: echte Unterseite des Teils" : $"Unten: Schnittebene bei z = {Mm(z0)} mm",
            z1 >= hoehe - EPS ? "Oben: echte Oberseite des Teils" : $"Oben: Schnittebene bei z = {Mm(z1)} mm",
            abgedreht ? $"Außen: auf Ø {Mm(2 * rSchnitt)} mm abgedreht (Schnittfläche, nicht das Außenmaß des Teils)" : "Außen: Außenkontur wie im Original",
        };
        var rZeige = abschnitte.Max(it => it.Ra);
        var linien = new List<double[]>();
        foreach (var z in new[] { z0, z1 }) linien.AddRange(KreisLinien(rZeige, z));
        var name = $"{e.Name} – Passprobe " + string.Join("+", gewaehlt.Select(it => Vor(it.Titel, " (")));
        var teile = gewaehlt.Select(m => m.Id >= ID_OBEN ? $"oben{m.Id - ID_OBEN + 1}" : m.Id >= ID_UNTEN ? $"unten{m.Id - ID_UNTEN + 1}" : $"stufe{m.Id + 1}").ToList();
        return new PassprobeErgebnis.Ok(new Passprobe(geo, name, Dateiname(e.Name, teile), gewaehlt, zeilen, schnitt, linien,
            CadGeometrie.Volumen(new Geometrie(p, v)), CadGeometrie.Volumen(geo)));
    }

    private static string Dateiname(string teil, List<string> merkmale)
    {
        var zeichen = teil.ToLowerInvariant().Select(c => char.IsLetterOrDigit(c) ? c : '-').ToArray();
        var basis = System.Text.RegularExpressions.Regex.Replace(new string(zeichen), "-+", "-").Trim('-');
        if (string.IsNullOrWhiteSpace(basis)) basis = "teil";
        if (basis.Length > 40) basis = basis[..40];
        return $"passprobe-{basis}-{string.Join("-", merkmale)}.3mf";
    }

    /// <summary>Die zwölf Kanten eines Quaders als Strecken.</summary>
    public static List<double[]> Quader(double x0, double y0, double z0, double x1, double y1, double z1)
    {
        var e = new[]
        {
            new[] { x0, y0, z0 }, new[] { x1, y0, z0 }, new[] { x1, y1, z0 }, new[] { x0, y1, z0 },
            new[] { x0, y0, z1 }, new[] { x1, y0, z1 }, new[] { x1, y1, z1 }, new[] { x0, y1, z1 },
        };
        var paare = new (int, int)[] { (0, 1), (1, 2), (2, 3), (3, 0), (4, 5), (5, 6), (6, 7), (7, 4), (0, 4), (1, 5), (2, 6), (3, 7) };
        return paare.Select(pa => e[pa.Item1].Concat(e[pa.Item2]).ToArray()).ToList();
    }

    /// <summary>Kreis um die z-Achse als Strecken (48 Teile).</summary>
    public static List<double[]> KreisLinien(double r, double z, int teile = 48) => Enumerable.Range(0, teile).Select(i =>
    {
        var a = 2 * Math.PI * i / teile; var c = 2 * Math.PI * (i + 1) / teile;
        return new[] { r * Math.Cos(a), r * Math.Sin(a), z, r * Math.Cos(c), r * Math.Sin(c), z };
    }).ToList();
}
