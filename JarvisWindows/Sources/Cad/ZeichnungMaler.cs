using System.Globalization;
using System.Text;

namespace JarvisWindows;

/// <summary>
/// Zeichenfläche für den ZeichnungMaler (Bildschirm, PDF, SVG). Koordinaten mit y nach unten, Text-y ist die Grundlinie.
/// Farben als ARGB-int wie am Handy.
/// </summary>
public interface Zeichenflaeche
{
    void Linie(float x1, float y1, float x2, float y2, int farbe, float breite, float[]? strich = null);
    void Kreis(float cx, float cy, float r, int farbe, float breite, float[]? strich = null);
    void Schraffur(IReadOnlyList<(float X, float Y)> punkte, int farbe, float abstand);
    void Flaeche(float x, float y, float w, float h, int farbe);
    void Text(float x, float y, string text, float groesse, bool fett, int farbe);
    float TextBreite(string text, float groesse, bool fett);
}

/// <summary>Fläche eines Maßbuchstabens auf der Zeichnung (zum Antippen).</summary>
public sealed class Treffer
{
    public Treffer(string buchstabe, float x, float y, float w, float h) { Buchstabe = buchstabe; X = x; Y = y; W = w; H = h; }
    public string Buchstabe { get; }
    public float X { get; }
    public float Y { get; }
    public float W { get; }
    public float H { get; }
}

/// <summary>
/// Zeichnet eine technische Ansicht samt Maßlinien auf eine beliebige Fläche (Bildschirm, PDF, SVG). Alle drei Ausgaben nutzen
/// genau diesen Maler, damit Geometrie, Maßlinien und Buchstaben überall übereinstimmen.
/// </summary>
public static class ZeichnungMaler
{
    public const int PAPIER = unchecked((int)0xFFFFFFFF);
    public const int RAHMEN = unchecked((int)0xFFCBD5E1);
    public const int KANTE = unchecked((int)0xFF111827);
    public const int VERDECKT = unchecked((int)0xFF6B7280);
    public const int MITTE_FARBE = unchecked((int)0xFF94A3B8);
    public const int SCHRAFFUR = unchecked((int)0xFF94A3B8);
    public const int MASS = unchecked((int)0xFF1D4ED8);
    public const int AUSWAHL = unchecked((int)0xFFC026D3);
    public const int GEMESSEN = unchecked((int)0xFF166534);
    public const int GESCHAETZT = unchecked((int)0xFFC2410C);
    public const int OFFEN = unchecked((int)0xFFDC2626);
    private const int AUSWAHL_HINTERGRUND = unchecked((int)0xFFFCE7F3);

    public const string LEGENDE = "grün = gemessen oder festgelegt, orange ≈ geschätzt oder Vorschlag (nicht gemessen), rot ? = offen";

    public static int Farbe(MassStatus s) => s switch
    {
        MassStatus.Gemessen => GEMESSEN,
        MassStatus.Geschaetzt => GESCHAETZT,
        _ => OFFEN,
    };

    /// <summary>Beschriftung eines Maßes: „A Ø24“, geschätzt „A ≈Ø24“, offen „A ?“.</summary>
    public static (string Text, MassStatus Status) Beschriftung(Entwurf e, string b, bool durchmesser)
    {
        var m = e.Mass(b);
        var d = durchmesser ? "Ø" : "";
        return m?.Status switch
        {
            MassStatus.Gemessen => ($"{b} {d}{CadModell.Mm(m.Wert!.Value)}", MassStatus.Gemessen),
            MassStatus.Geschaetzt => ($"{b} ≈{d}{CadModell.Mm(m.Schaetzung!.Value)}", MassStatus.Geschaetzt),
            _ => ($"{b} ?", MassStatus.Fehlt),
        };
    }

    public static List<Treffer> Male(Ansicht a, Entwurf e, Zeichenflaeche f, float bx, float by, float bw, float bh, float u, string? auswahl = null)
    {
        var treffer = new List<Treffer>();
        f.Flaeche(bx, by, bw, bh, PAPIER);
        f.Linie(bx, by, bx + bw, by, RAHMEN, 1f * u); f.Linie(bx + bw, by, bx + bw, by + bh, RAHMEN, 1f * u);
        f.Linie(bx + bw, by + bh, bx, by + bh, RAHMEN, 1f * u); f.Linie(bx, by + bh, bx, by, RAHMEN, 1f * u);
        var rand = 10f * u; var titel = 18f * u;
        f.Text(bx + rand, by + rand + 11f * u, a.Titel, 12f * u, true, KANTE);
        var atb = 24f * u; var alr = 50f * u;
        var eo = a.Ebenen(Seite.Oben); var eu = a.Ebenen(Seite.Unten); var el = a.Ebenen(Seite.Links); var er = a.Ebenen(Seite.Rechts);
        var extraL = el > 0 ? el * alr + 28f * u : 6f * u;
        var extraR = er > 0 ? er * alr + 28f * u : 6f * u;
        var extraO = eo > 0 ? eo * atb + 10f * u : 6f * u;
        var extraU = eu > 0 ? eu * atb + 10f * u : 6f * u;
        var g = a.Grenzen;
        var gw = Math.Max(g[2] - g[0], 1e-3); var gh = Math.Max(g[3] - g[1], 1e-3);
        var verfW = bw - 2 * rand - extraL - extraR;
        var verfH = bh - 2 * rand - titel - extraO - extraU;
        if (verfW <= 4 || verfH <= 4) return treffer;
        var s = (float)Math.Min(verfW / gw, verfH / gh);
        var links = bx + rand + extraL + (verfW - (float)(gw * s)) / 2;
        var oben = by + rand + titel + extraO + (verfH - (float)(gh * s)) / 2;
        float Sx(double x) => links + (float)((x - g[0]) * s);
        float Sy(double y) => oben + (float)((g[3] - y) * s);
        var verdeckt = new[] { 6f * u, 4f * u };
        var mitte = new[] { 14f * u, 3f * u, 2f * u, 3f * u };

        foreach (var sch in a.Elemente.OfType<Element.Schnitt>())
            f.Schraffur(sch.Punkte.Select(p => (Sx(p.Item1), Sy(p.Item2))).ToList(), SCHRAFFUR, 6f * u);
        foreach (var el2 in a.Elemente)
        {
            switch (el2)
            {
                case Element.Strecke st:
                    switch (st.Art)
                    {
                        case Linienart.Kante: f.Linie(Sx(st.X1), Sy(st.Y1), Sx(st.X2), Sy(st.Y2), KANTE, 1.7f * u); break;
                        case Linienart.Verdeckt: f.Linie(Sx(st.X1), Sy(st.Y1), Sx(st.X2), Sy(st.Y2), VERDECKT, 1.1f * u, verdeckt); break;
                        case Linienart.Mitte: f.Linie(Sx(st.X1), Sy(st.Y1), Sx(st.X2), Sy(st.Y2), MITTE_FARBE, 0.9f * u, mitte); break;
                    }
                    break;
                case Element.Kreis k:
                    switch (k.Art)
                    {
                        case Linienart.Kante: f.Kreis(Sx(k.Cx), Sy(k.Cy), (float)(k.R * s), KANTE, 1.7f * u); break;
                        case Linienart.Verdeckt: f.Kreis(Sx(k.Cx), Sy(k.Cy), (float)(k.R * s), VERDECKT, 1.1f * u, verdeckt); break;
                        case Linienart.Mitte: f.Kreis(Sx(k.Cx), Sy(k.Cy), (float)(k.R * s), MITTE_FARBE, 0.9f * u, mitte); break;
                    }
                    break;
                case Element.Schnitt:
                    break;
            }
        }

        var pfeil = 7f * u;
        void PfeilSpitze(float x, float y, float richtungX, float richtungY, int farbe, float breite)
        {
            // Offene Pfeilspitze in Richtung (richtungX, richtungY), Spitze bei (x, y)
            const float w = 0.42f;
            foreach (var sg in new[] { -1f, 1f })
            {
                var c = (float)Math.Cos(w * sg); var sn = (float)Math.Sin(w * sg);
                var dx = -(richtungX * c - richtungY * sn) * pfeil;
                var dy = -(richtungX * sn + richtungY * c) * pfeil;
                f.Linie(x, y, x + dx, y + dy, farbe, breite);
            }
        }
        foreach (var m in a.Masse)
        {
            var gewaehlt = auswahl != null && m.Buchstabe == auswahl;
            var lf = gewaehlt ? AUSWAHL : MASS;
            var lb = (gewaehlt ? 1.8f : 1f) * u;
            var (text, status) = Beschriftung(e, m.Buchstabe, m.Durchmesser);
            var groesse = (gewaehlt ? 13.5f : 12f) * u;
            var tb = f.TextBreite(text, groesse, true) + 8f * u;
            var th = groesse + 6f * u;
            float lx, ly;
            if (m.Waagrecht)
            {
                var xa = Math.Min(Sx(m.X1), Sx(m.X2)); var xb = Math.Max(Sx(m.X1), Sx(m.X2));
                var yl = m.Seite == Seite.Oben ? Sy(g[3]) - (m.Ebene + 1) * atb : Sy(g[1]) + (m.Ebene + 1) * atb;
                var vz = m.Seite == Seite.Oben ? -1f : 1f;
                foreach (var (px, py) in new[] { (Sx(m.X1), Sy(m.Y1)), (Sx(m.X2), Sy(m.Y2)) }) f.Linie(px, py + vz * 2f * u, px, yl + vz * 4f * u, lf, 0.7f * u);
                f.Linie(xa, yl, xb, yl, lf, lb);
                if (xb - xa > 2.6f * pfeil) { PfeilSpitze(xa, yl, -1f, 0f, lf, lb); PfeilSpitze(xb, yl, 1f, 0f, lf, lb); }
                else { PfeilSpitze(xa, yl, 1f, 0f, lf, lb); PfeilSpitze(xb, yl, -1f, 0f, lf, lb); }
                lx = (xa + xb) / 2; ly = yl;
            }
            else
            {
                var ya = Math.Min(Sy(m.Y1), Sy(m.Y2)); var yb = Math.Max(Sy(m.Y1), Sy(m.Y2));
                var xl = m.Seite == Seite.Links ? Sx(g[0]) - (m.Ebene + 1) * alr : Sx(g[2]) + (m.Ebene + 1) * alr;
                var vz = m.Seite == Seite.Links ? -1f : 1f;
                foreach (var (px, py) in new[] { (Sx(m.X1), Sy(m.Y1)), (Sx(m.X2), Sy(m.Y2)) }) f.Linie(px + vz * 2f * u, py, xl + vz * 4f * u, py, lf, 0.7f * u);
                f.Linie(xl, ya, xl, yb, lf, lb);
                if (yb - ya > 2.6f * pfeil) { PfeilSpitze(xl, ya, 0f, -1f, lf, lb); PfeilSpitze(xl, yb, 0f, 1f, lf, lb); }
                else { PfeilSpitze(xl, ya, 0f, 1f, lf, lb); PfeilSpitze(xl, yb, 0f, -1f, lf, lb); }
                lx = xl; ly = (ya + yb) / 2;
            }
            var rx = lx - tb / 2; var ry = ly - th / 2;
            f.Flaeche(rx, ry, tb, th, gewaehlt ? AUSWAHL_HINTERGRUND : PAPIER);
            var rahmen = gewaehlt ? AUSWAHL : Farbe(status);
            f.Linie(rx, ry, rx + tb, ry, rahmen, 0.8f * u); f.Linie(rx + tb, ry, rx + tb, ry + th, rahmen, 0.8f * u);
            f.Linie(rx + tb, ry + th, rx, ry + th, rahmen, 0.8f * u); f.Linie(rx, ry + th, rx, ry, rahmen, 0.8f * u);
            f.Text(rx + 4f * u, ry + th - 4.5f * u, text, groesse, true, Farbe(status));
            treffer.Add(new Treffer(m.Buchstabe, rx, ry, tb, th));
        }
        return treffer;
    }
}

/// <summary>SVG-Ausgabe für den ZeichnungMaler.</summary>
public sealed class SvgFlaeche : Zeichenflaeche
{
    public StringBuilder Inhalt { get; } = new();
    private int muster;

    private static string C(int farbe) => "#" + (farbe & 0xFFFFFF).ToString("X6", CultureInfo.InvariantCulture);
    private static string N(float v) => CadZahl.Fest(v, 2);
    private static string Strich(float[]? s) => s == null ? "" : $" stroke-dasharray=\"{string.Join(",", s.Select(N))}\"";

    public void Linie(float x1, float y1, float x2, float y2, int farbe, float breite, float[]? strich = null) =>
        Inhalt.Append($"<line x1=\"{N(x1)}\" y1=\"{N(y1)}\" x2=\"{N(x2)}\" y2=\"{N(y2)}\" stroke=\"{C(farbe)}\" stroke-width=\"{N(breite)}\"{Strich(strich)} stroke-linecap=\"round\"/>\n");

    public void Kreis(float cx, float cy, float r, int farbe, float breite, float[]? strich = null) =>
        Inhalt.Append($"<circle cx=\"{N(cx)}\" cy=\"{N(cy)}\" r=\"{N(r)}\" fill=\"none\" stroke=\"{C(farbe)}\" stroke-width=\"{N(breite)}\"{Strich(strich)}/>\n");

    public void Schraffur(IReadOnlyList<(float X, float Y)> punkte, int farbe, float abstand)
    {
        var id = $"schraffur{muster++}";
        Inhalt.Append($"<defs><pattern id=\"{id}\" patternUnits=\"userSpaceOnUse\" width=\"{N(abstand)}\" height=\"{N(abstand)}\" patternTransform=\"rotate(45)\">" +
            $"<line x1=\"0\" y1=\"0\" x2=\"0\" y2=\"{N(abstand)}\" stroke=\"{C(farbe)}\" stroke-width=\"0.8\"/></pattern></defs>\n");
        Inhalt.Append($"<polygon points=\"{string.Join(" ", punkte.Select(p => $"{N(p.X)},{N(p.Y)}"))}\" fill=\"url(#{id})\" stroke=\"none\"/>\n");
    }

    public void Flaeche(float x, float y, float w, float h, int farbe) =>
        Inhalt.Append($"<rect x=\"{N(x)}\" y=\"{N(y)}\" width=\"{N(w)}\" height=\"{N(h)}\" fill=\"{C(farbe)}\"/>\n");

    public void Text(float x, float y, string text, float groesse, bool fett, int farbe)
    {
        var t = text.Replace("&", "&amp;").Replace("<", "&lt;").Replace(">", "&gt;");
        Inhalt.Append($"<text x=\"{N(x)}\" y=\"{N(y)}\" font-family=\"Helvetica, Arial, sans-serif\" font-size=\"{N(groesse)}\"" +
            (fett ? " font-weight=\"bold\"" : "") + $" fill=\"{C(farbe)}\">{t}</text>\n");
    }

    public float TextBreite(string text, float groesse, bool fett) => text.Length * groesse * (fett ? 0.6f : 0.55f);
}

public static class ZeichnungsBlatt
{
    /// <summary>Ein Blatt mit allen Ansichten, Kopf und Maßtabelle; Maße in mm.</summary>
    public static string Svg(Entwurf e, Geometrie g, int? version, string stand)
    {
        var ansichten = CadGeometrie.Ansichten(g);
        const int spalten = 2;
        const float zw = 460f, zh = 340f, rand = 20f;
        var zeilen = (ansichten.Count + spalten - 1) / spalten;
        var benutzt = e.Benutzt;
        var tabelle = e.Masse.Where(m => benutzt.Contains(m.Buchstabe)).ToList();
        var tabH = 40f + 18f * (tabelle.Count + e.Annahmen.Count + 2);
        var breite = rand * 2 + spalten * zw + (spalten - 1) * 12f;
        var hoehe = rand * 2 + 50f + zeilen * (zh + 12f) + tabH;
        var f = new SvgFlaeche();
        f.Flaeche(0f, 0f, breite, hoehe, ZeichnungMaler.PAPIER);
        f.Text(rand, rand + 18f, e.Name + (version != null ? $" – Version {version}" : ""), 20f, true, ZeichnungMaler.KANTE);
        f.Text(rand, rand + 38f, $"Maße in mm · Stand {stand} · " + ZeichnungMaler.LEGENDE, 12f, false, ZeichnungMaler.VERDECKT);
        for (var i = 0; i < ansichten.Count; i++)
        {
            var x = rand + (i % spalten) * (zw + 12f); var y0 = rand + 50f + (i / spalten) * (zh + 12f);
            ZeichnungMaler.Male(ansichten[i], e, f, x, y0, zw, zh, 1f);
        }
        var y = rand + 50f + zeilen * (zh + 12f) + 20f;
        f.Text(rand, y, "Maßtabelle (mm)", 14f, true, ZeichnungMaler.KANTE);
        foreach (var m in tabelle)
        {
            y += 18f;
            var wert = m.Status switch
            {
                MassStatus.Gemessen => CadModell.Mm(m.Wert!.Value) + " mm",
                MassStatus.Geschaetzt => "≈ " + CadModell.Mm(m.Schaetzung!.Value) + " mm",
                _ => "?",
            } + " – " + CadDateien.StatusText(e, m);
            f.Text(rand, y, $"{m.Buchstabe}  {m.Name}: {wert}", 12f, false, ZeichnungMaler.Farbe(m.Status));
        }
        foreach (var an in e.Annahmen) { y += 18f; f.Text(rand, y, $"Annahme: {an}", 12f, false, ZeichnungMaler.GESCHAETZT); }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" " +
            $"width=\"{(int)breite}\" height=\"{(int)hoehe}\" viewBox=\"0 0 {(int)breite} {(int)hoehe}\">\n" + f.Inhalt + "</svg>\n";
    }
}
