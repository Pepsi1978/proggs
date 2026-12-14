namespace JarvisWindows;

/// <summary>
/// Blick auf das 3D-Modell (Port von cad/Raum3D.kt, ohne WPF): Drehung, Zoom, Projektion auf den Bildschirm, Strahl für die Auswahl und
/// Maßlinien im Raum. Alle Plattformen rechnen mit genau diesen Formeln, damit Bild, Maßanzeige und Anklicken übereinstimmen.
///
/// Drehung R = Rx(nick) · Ry(gier) · Zhoch: Zhoch stellt die Teilachse z nach oben (Bildschirm-y), gier dreht um die Hochachse
/// des Teils, nick kippt um die waagrechte Bildschirmachse. Beide Winkel laufen frei über 360° (kein Anschlag am Pol).
/// </summary>
public static class Raum3D
{
    /// <summary>Senkrechter Öffnungswinkel der Kamera in Grad.</summary>
    public const double SICHTWINKEL = 35.0;
    public const double NAH = 0.05;
    public const double FERN = 50.0;
    public const double GIER_START = -35.0;
    public const double NICK_START = 25.0;
    public const double ABSTAND_START = 2.6;
    public const double ABSTAND_MIN = 1.2;
    public const double ABSTAND_MAX = 8.0;
    /// <summary>Grad je Pixel beim Ziehen.</summary>
    public const double ZUG = 0.45;
    /// <summary>Grad je Pfeiltaste bzw. Steuerkreuz-Druck.</summary>
    public const double SCHRITT = 15.0;
    /// <summary>Faktor je Zoom-Schritt (Plus/Minus, Mausrad).</summary>
    public const double ZOOM_SCHRITT = 1.2;

    /// <summary>Winkel auf 0 … 360 Grad.</summary>
    public static double Winkel(double w) => ((w % 360.0) + 360.0) % 360.0;

    /// <summary>Steht das Teil kopfüber, läuft die waagrechte Drehung sonst spiegelverkehrt: Vorzeichen für gier (beim Gestenbeginn festhalten).</summary>
    public static double GierRichtung(double nick) => Math.Cos(nick * Math.PI / 180) < 0 ? -1.0 : 1.0;

    public static double Abstand(double a) => Math.Clamp(a, ABSTAND_MIN, ABSTAND_MAX);

    /// <summary>
    /// Zoomen um faktor (&gt; 1 = näher). Liegt der bisherige Abstand außerhalb der üblichen Grenzen (nach 1:1), gilt er selbst als Grenze:
    /// Der Blick springt nie, er kann nur zurück in den üblichen Bereich.
    /// </summary>
    public static double Zoomen(double alt, double faktor) => Math.Clamp(alt / faktor, Math.Min(ABSTAND_MIN, alt), Math.Max(ABSTAND_MAX, alt));

    /// <summary>
    /// Öffnungswinkel im Maßstab 1:1: sehr eng (fast parallele Projektion), damit Vorder- und Rückseite eines Teils nahezu gleich groß
    /// erscheinen und 1:1 nicht nur in der Mittelebene stimmt (bei 3° weicht ein 30 mm hohes Teil oben um unter 2 % ab).
    /// </summary>
    public const double SICHTWINKEL_EINS = 3.0;

    /// <summary>Gleich große Darstellung beim Verlassen von 1:1: Abstand mit normalem Öffnungswinkel.</summary>
    public static double AbstandNachEinsZuEins(double a) => a * Math.Tan(SICHTWINKEL_EINS * Math.PI / 360) / Math.Tan(SICHTWINKEL * Math.PI / 360);

    /// <summary>Nahebene: im engen 1:1-Winkel dicht vor das Teil (Einheitsgröße, Halbdiagonale &lt; 0,9), sonst fest. Gute Tiefenauflösung.</summary>
    public static double Nah(double abstand, double sichtwinkel) => sichtwinkel < SICHTWINKEL ? Math.Max(NAH, abstand - 1.5) : NAH;
    /// <summary>Fernebene: wandert mit, damit auch weit entfernte (sehr kleine) Teile nie abgeschnitten werden.</summary>
    public static double Fern(double abstand) => Math.Max(FERN, abstand + 2);

    /// <summary>Normierung des Modells auf Einheitsgröße (1 / größte Kantenlänge der Netz-Grenzen).</summary>
    public static double Massstab(float[] grenzen)
    {
        // Wie in Kotlin: Kantenlängen in float, dann nach double.
        var gross = Math.Max(Math.Max((float)(grenzen[3] - grenzen[0]), (float)(grenzen[4] - grenzen[1])), (float)(grenzen[5] - grenzen[2]));
        return 1.0 / Math.Max((double)gross, 1e-3);
    }

    /// <summary>
    /// Maßstab 1:1: Kameraabstand, bei dem 1 mm in der Ebene durch die Modellmitte pxProMm Bildpunkte groß ist.
    /// Nicht begrenzt: Ist das Teil größer als die Anzeige, ragt es hinaus (Ausschnitt), statt verkleinert zu werden.
    /// Nur Anzeige: Export und Geometrie bleiben unberührt.
    /// </summary>
    public static double AbstandEinsZuEins(float[] grenzen, double hoehePx, double pxProMm)
    {
        var f = 1.0 / Math.Tan(SICHTWINKEL_EINS * Math.PI / 360);
        return Math.Max(NAH * 4, hoehePx / 2 * f * Massstab(grenzen) / pxProMm);
    }

    /// <summary>Liegen alle Ecken der Netz-Grenzen im Bild? (Sonst zeigt 1:1 nur einen Ausschnitt.)</summary>
    public static bool PasstGanz(Abbildung abb, float[] g)
    {
        for (var i = 0; i <= 7; i++)
        {
            if (abb.Bild((i & 1) == 0 ? g[0] : g[3], (i & 2) == 0 ? g[1] : g[4], (i & 4) == 0 ? g[2] : g[5]) is not { } p) return false;
            if (p[0] < 0 || p[1] < 0 || p[0] > abb.Breite || p[1] > abb.Hoehe) return false;
        }
        return true;
    }

    /// <summary>3×3-Drehmatrix zeilenweise.</summary>
    public static double[] Drehung(double gier, double nick)
    {
        var g = gier * Math.PI / 180; var n = nick * Math.PI / 180;
        var cg = Math.Cos(g); var sg = Math.Sin(g); var cn = Math.Cos(n); var sn = Math.Sin(n);
        // Ry(g) · Zhoch, Zhoch: (x, y, z) → (x, z, -y)
        var a = new[]
        {
            cg, -sg, 0.0,
            0.0, 0.0, 1.0,
            -sg, -cg, 0.0,
        };
        // Rx(n) · a
        return new[]
        {
            a[0], a[1], a[2],
            cn * a[3] - sn * a[6], cn * a[4] - sn * a[7], cn * a[5] - sn * a[8],
            sn * a[3] + cn * a[6], sn * a[4] + cn * a[7], sn * a[5] + cn * a[8],
        };
    }

    /// <summary>
    /// Welches Merkmal liegt unter dem Bildpunkt? Zuerst das vorderste Dreieck mit Merkmal; trifft der Strahl gar nichts (Blick durch ein Loch),
    /// die nächste Öffnungsscheibe; sonst das Merkmal, dessen Mittelpunkt höchstens toleranz Pixel entfernt liegt. -1 = keins.
    /// </summary>
    public static int Treffer(Netz netz, List<Merkmal> merkmale, Abbildung abb, double px, double py, double toleranz)
    {
        var (o, d) = abb.Strahl(px, py);
        var best = double.MaxValue;
        var bestId = -1;
        var p = netz.Pos;
        for (var t = 0; t < netz.Dreiecke; t++)
        {
            var i = t * 9;
            var tt = DreieckStrahl(o, d, p[i], p[i + 1], p[i + 2], p[i + 3], p[i + 4], p[i + 5], p[i + 6], p[i + 7], p[i + 8]);
            if (tt is { } w && w < best) { best = w; bestId = t < netz.Merkmal.Length ? netz.Merkmal[t] : -1; }
        }
        if (bestId >= 0) return bestId;
        // Blick durch eine Öffnung: Scheiben nur, wenn der Strahl gar nichts trifft.
        var bestS = double.MaxValue;
        if (best == double.MaxValue) foreach (var m in merkmale)
        {
            foreach (var s in m.Scheiben)
            {
                if (Math.Abs(d[2]) > 1e-12)
                {
                    var t = (s.Z - o[2]) / d[2];
                    if (t > 0 && t < bestS && double.Hypot(o[0] + t * d[0] - s.X, o[1] + t * d[1] - s.Y) <= s.R) { bestS = t; bestId = m.Id; }
                }
            }
        }
        if (bestId >= 0) return bestId;
        // Knapp daneben (etwa auf die Fläche neben einem kleinen Loch): das nächste Merkmal innerhalb der Toleranz.
        var bestA = toleranz;
        foreach (var m in merkmale)
        {
            if (m.Anker is not { } a) continue;
            if (abb.Bild(a[0], a[1], a[2]) is not { } b) continue;
            var dist = double.Hypot(b[0] - px, b[1] - py);
            if (dist <= bestA) { bestA = dist; bestId = m.Id; }
        }
        return bestId;
    }

    /// <summary>Möller–Trumbore, beidseitig; Abstand t entlang des Strahls oder null.</summary>
    private static double? DreieckStrahl(double[] o, double[] d, double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz)
    {
        var e1x = bx - ax; var e1y = by - ay; var e1z = bz - az;
        var e2x = cx - ax; var e2y = cy - ay; var e2z = cz - az;
        var px = d[1] * e2z - d[2] * e2y; var py = d[2] * e2x - d[0] * e2z; var pz = d[0] * e2y - d[1] * e2x;
        var det = e1x * px + e1y * py + e1z * pz;
        if (Math.Abs(det) < 1e-14) return null;
        var inv = 1 / det;
        var tx = o[0] - ax; var ty = o[1] - ay; var tz = o[2] - az;
        var u = (tx * px + ty * py + tz * pz) * inv;
        if (u < 0 || u > 1) return null;
        var qx = ty * e1z - tz * e1y; var qy = tz * e1x - tx * e1z; var qz = tx * e1y - ty * e1x;
        var v = (d[0] * qx + d[1] * qy + d[2] * qz) * inv;
        if (v < 0 || u + v > 1) return null;
        var t = (e2x * qx + e2y * qy + e2z * qz) * inv;
        return t > 1e-9 ? t : null;
    }

    /// <summary>
    /// Die Maßlinien der technischen Ansichten, in den Raum gelegt (jeder Buchstabe einmal): Sie liegen direkt auf den gemessenen Kanten.
    /// Drehteil: Vorder- und Schnittansicht (x, y) → (x, 0, y), Draufsicht (x, y) → (x, y, Höhe). Platte: Draufsicht → (x, y, Höhe),
    /// Vorderansicht (x, y) → (x, 0, y), Seitenansicht (x, y) → (Länge, x, y).
    /// </summary>
    public static List<Masslinie3D> Masslinien3D(Geometrie g)
    {
        var ans = CadGeometrie.Ansichten(g);
        List<Func<double, double, double[]>> abbildungen;
        switch (g.Plan)
        {
            case Bauplan.Drehteil p:
                {
                    var h = p.Stufen.Sum(s => g.Werte[s.H]);
                    abbildungen = ans.Select(a => a.Titel == "Draufsicht"
                        ? new Func<double, double, double[]>((x, y) => new[] { x, y, h })
                        : (x, y) => new[] { x, 0.0, y }).ToList();
                    break;
                }
            case Bauplan.Platte p:
                {
                    var l = g.Werte[p.L]; var h = g.Werte[p.H];
                    abbildungen = new List<Func<double, double, double[]>> { (x, y) => new[] { x, y, h }, (x, y) => new[] { x, 0.0, y }, (x, y) => new[] { l, x, y } };
                    break;
                }
            case Bauplan.Freiform p:
                {
                    // Länge und Breite am Boden, Höhe an der Ecke vorn rechts (die Freiform berührt die Box nur stellenweise).
                    var l = g.Werte[p.L];
                    abbildungen = new List<Func<double, double, double[]>> { (x, y) => new[] { x, y, 0.0 }, (x, y) => new[] { x, 0.0, y }, (x, y) => new[] { l, x, y } };
                    break;
                }
            default:
                throw new ArgumentException("Unbekannter Bauplan.");
        }
        var gesehen = new HashSet<string>();
        var liste = new List<Masslinie3D>();
        for (var i = 0; i < ans.Count; i++)
        {
            if (i >= abbildungen.Count) continue;
            var zu = abbildungen[i];
            foreach (var m in ans[i].Masse)
            {
                if (!gesehen.Add(m.Buchstabe)) continue;
                // Waagrecht misst den x-Abstand, senkrecht den y-Abstand: die Linie liegt auf Höhe bzw. Lage des zweiten Punkts.
                var (p1, p2) = m.Waagrecht ? (zu(m.X1, m.Y2), zu(m.X2, m.Y2)) : (zu(m.X2, m.Y1), zu(m.X2, m.Y2));
                liste.Add(new Masslinie3D(m.Buchstabe, p1, p2, m.Durchmesser));
            }
        }
        return liste;
    }

    /// <summary>Beschriftung einer Maßlinie: nur echte Werte als Zahl; Schätzungen mit ≈, fehlende Werte als „?“ (nie der Platzhalter).</summary>
    public static MassText MassText(Entwurf e, Masslinie3D l)
    {
        var m = e.Mass(l.Buchstabe);
        var oe = l.Durchmesser ? "Ø" : "";
        return m?.Status switch
        {
            MassStatus.Gemessen => new MassText($"{l.Buchstabe} {oe}{CadModell.Mm(m.Wert!.Value)}", MassStatus.Gemessen),
            MassStatus.Geschaetzt => new MassText($"{l.Buchstabe} ≈{oe}{CadModell.Mm(m.Schaetzung!.Value)}", MassStatus.Geschaetzt),
            _ => new MassText($"{l.Buchstabe} ?", MassStatus.Fehlt),
        };
    }
}

/// <summary>
/// Abbildung für einen Blick: Modell (mm) → Sichtraum (Einheitsgröße, Kamera bei z = abstand) → Bildpunkte (x nach rechts, y nach unten).
/// grenzen = Netz-Grenzen (minX, minY, minZ, maxX, maxY, maxZ).
/// </summary>
public sealed class Abbildung
{
    private readonly double f;
    private readonly double seiten;

    public Abbildung(float[] grenzen, double gier, double nick, double abstand, double breite, double hoehe, double sichtwinkel = Raum3D.SICHTWINKEL)
    {
        Gier = gier; Nick = nick; Abstand = abstand; Breite = breite; Hoehe = hoehe; Sichtwinkel = sichtwinkel;
        // Wie in Kotlin: erst in float addieren bzw. subtrahieren, dann nach double.
        Mitte = new[] { (double)(float)(grenzen[0] + grenzen[3]) / 2.0, (double)(float)(grenzen[1] + grenzen[4]) / 2.0, (double)(float)(grenzen[2] + grenzen[5]) / 2.0 };
        Massstab = Raum3D.Massstab(grenzen);
        R = Raum3D.Drehung(gier, nick);
        f = 1.0 / Math.Tan(sichtwinkel * Math.PI / 360);
        seiten = hoehe > 0 ? breite / hoehe : 1.0;
    }

    public double Gier { get; }
    public double Nick { get; }
    public double Abstand { get; }
    public double Breite { get; }
    public double Hoehe { get; }
    /// <summary>Senkrechter Öffnungswinkel in Grad (35°, im 1:1 SICHTWINKEL_EINS).</summary>
    public double Sichtwinkel { get; }
    public double[] Mitte { get; }
    public double Massstab { get; }
    public double[] R { get; }

    /// <summary>Punkt im Sichtraum (vor der Kamera-Verschiebung).</summary>
    public double[] Sicht(double x, double y, double z)
    {
        var r = R;
        var a = (x - Mitte[0]) * Massstab; var b = (y - Mitte[1]) * Massstab; var c = (z - Mitte[2]) * Massstab;
        return new[] { r[0] * a + r[1] * b + r[2] * c, r[3] * a + r[4] * b + r[5] * c, r[6] * a + r[7] * b + r[8] * c };
    }

    /// <summary>Bildpunkt in Pixeln; null, wenn der Punkt hinter der Kamera liegt.</summary>
    public double[]? Bild(double x, double y, double z)
    {
        var s = Sicht(x, y, z);
        var tiefe = Abstand - s[2];
        if (tiefe < Raum3D.Nah(Abstand, Sichtwinkel)) return null;
        var nx = f / seiten * s[0] / tiefe; var ny = f * s[1] / tiefe;
        return new[] { (nx + 1) / 2 * Breite, (1 - ny) / 2 * Hoehe };
    }

    /// <summary>Sehstrahl durch einen Bildpunkt im Modellraum (mm): Ursprung und Richtung.</summary>
    public (double[] O, double[] D) Strahl(double px, double py)
    {
        var r = R;
        var nx = px / Breite * 2 - 1; var ny = 1 - py / Hoehe * 2;
        var d = new[] { nx * seiten / f, ny / f, -1.0 };
        var o = new[] { 0.0, 0.0, Abstand };
        // Rücktransformation: R ist orthonormal, also R^T
        double[] Zurueck(double[] v) => new[] { r[0] * v[0] + r[3] * v[1] + r[6] * v[2], r[1] * v[0] + r[4] * v[1] + r[7] * v[2], r[2] * v[0] + r[5] * v[1] + r[8] * v[2] };
        var oz = Zurueck(o);
        var om = new[] { oz[0] / Massstab + Mitte[0], oz[1] / Massstab + Mitte[1], oz[2] / Massstab + Mitte[2] };
        var dz = Zurueck(d);
        var dm = new[] { dz[0] / Massstab, dz[1] / Massstab, dz[2] / Massstab };
        return (om, dm);
    }

    /// <summary>
    /// Modellmatrix (4×4, 16 Werte): Sichtraum = R · s · (p − mitte). Reihenfolge wie OpenGL spaltenweise; das ist genau die
    /// Zeilenreihenfolge von WPF-Matrix3D (Zeilenvektoren, p' = p · M), also direkt als M11, M12, … , OffsetX, OffsetY, OffsetZ, M44 nutzbar.
    /// </summary>
    public double[] Modell()
    {
        var r = R; var s = Massstab; var m = Mitte;
        var t = new double[3];
        for (var i = 0; i < 3; i++) t[i] = -(r[i * 3] * m[0] + r[i * 3 + 1] * m[1] + r[i * 3 + 2] * m[2]) * s;
        return new[]
        {
            r[0] * s, r[3] * s, r[6] * s, 0.0,
            r[1] * s, r[4] * s, r[7] * s, 0.0,
            r[2] * s, r[5] * s, r[8] * s, 0.0,
            t[0], t[1], t[2], 1.0,
        };
    }

    /// <summary>Modellmatrix für OpenGL (spaltenweise 4×4) wie am Handy.</summary>
    public float[] GlModell() => Modell().Select(x => (float)x).ToArray();

    /// <summary>Nur die Drehung (für die Normalen), spaltenweise 4×4.</summary>
    public float[] GlDrehung()
    {
        var r = R;
        return new[]
        {
            (float)r[0], (float)r[3], (float)r[6], 0f,
            (float)r[1], (float)r[4], (float)r[7], 0f,
            (float)r[2], (float)r[5], (float)r[8], 0f,
            0f, 0f, 0f, 1f,
        };
    }
}

/// <summary>Eine Maßlinie im Raum (mm) mit dem Buchstaben des Maßes.</summary>
public sealed class Masslinie3D
{
    public Masslinie3D(string buchstabe, double[] a, double[] b, bool durchmesser) { Buchstabe = buchstabe; A = a; B = b; Durchmesser = durchmesser; }
    public string Buchstabe { get; }
    public double[] A { get; }
    public double[] B { get; }
    public bool Durchmesser { get; }
}

/// <summary>Beschriftung einer Maßlinie mit ihrem Status (gemessen, geschätzt, offen).</summary>
public sealed class MassText
{
    public MassText(string text, MassStatus status) { Text = text; Status = status; }
    public string Text { get; }
    public MassStatus Status { get; }
}
