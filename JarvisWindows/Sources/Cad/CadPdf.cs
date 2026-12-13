using System.Globalization;
using System.Text;

namespace JarvisWindows;

/// <summary>
/// Kleiner eigener PDF-Schreiber (PDF 1.4, eine Seite) als Zeichenfläche für den ZeichnungMaler. Vektoren: Linie (auch gestrichelt),
/// Kreis (Bézier), Füllrechteck, Schraffur über einen Clip-Pfad; Text in Helvetica bzw. Helvetica-Bold mit WinAnsiEncoding
/// (ä ö ü ß Ø – · „ “ echt). Zeichen außerhalb von WinAnsi wie ≈ ≤ ≥ → kommen aus der Standardschrift Symbol; was dort auch fehlt, wird „?“.
/// Koordinaten wie auf dem Bildschirm (y nach unten, Text-y = Grundlinie), Einheit Punkt.
/// </summary>
public sealed class CadPdf : Zeichenflaeche
{
    private readonly float breite;
    private readonly float hoehe;
    private readonly StringBuilder inhalt = new();

    public CadPdf(float breite = 842f, float hoehe = 595f) { this.breite = breite; this.hoehe = hoehe; }

    // ------------------------------------------------------------------ Zeichenfläche

    public void Linie(float x1, float y1, float x2, float y2, int farbe, float breite, float[]? strich = null)
    {
        inhalt.Append("q ").Append(Rgb(farbe)).Append(" RG ").Append(Z(breite)).Append(" w 1 J 1 j ").Append(Strich(strich)).Append(' ')
            .Append(Z(x1)).Append(' ').Append(Z(Y(y1))).Append(" m ").Append(Z(x2)).Append(' ').Append(Z(Y(y2))).Append(" l S Q\n");
    }

    public void Kreis(float cx, float cy, float r, int farbe, float breite, float[]? strich = null)
    {
        // Vier kubische Bézierbögen, Abweichung vom Kreis unter 0,03 %.
        const double k = 0.5522847498307936;
        double x = cx, y = Y(cy), kr = k * r;
        inhalt.Append("q ").Append(Rgb(farbe)).Append(" RG ").Append(Z(breite)).Append(" w 0 J ").Append(Strich(strich)).Append(' ')
            .Append(Z(x + r)).Append(' ').Append(Z(y)).Append(" m ")
            .Append(Z(x + r)).Append(' ').Append(Z(y + kr)).Append(' ').Append(Z(x + kr)).Append(' ').Append(Z(y + r)).Append(' ').Append(Z(x)).Append(' ').Append(Z(y + r)).Append(" c ")
            .Append(Z(x - kr)).Append(' ').Append(Z(y + r)).Append(' ').Append(Z(x - r)).Append(' ').Append(Z(y + kr)).Append(' ').Append(Z(x - r)).Append(' ').Append(Z(y)).Append(" c ")
            .Append(Z(x - r)).Append(' ').Append(Z(y - kr)).Append(' ').Append(Z(x - kr)).Append(' ').Append(Z(y - r)).Append(' ').Append(Z(x)).Append(' ').Append(Z(y - r)).Append(" c ")
            .Append(Z(x + kr)).Append(' ').Append(Z(y - r)).Append(' ').Append(Z(x + r)).Append(' ').Append(Z(y - kr)).Append(' ').Append(Z(x + r)).Append(' ').Append(Z(y)).Append(" c h S Q\n");
    }

    public void Schraffur(IReadOnlyList<(float X, float Y)> punkte, int farbe, float abstand)
    {
        if (punkte.Count < 3) return;
        // Wie am Handy: Pfad als Clip, darin 45°-Linien im Abstand „abstand“.
        inhalt.Append("q ").Append(Z(punkte[0].X)).Append(' ').Append(Z(Y(punkte[0].Y))).Append(" m");
        for (var i = 1; i < punkte.Count; i++) inhalt.Append(' ').Append(Z(punkte[i].X)).Append(' ').Append(Z(Y(punkte[i].Y))).Append(" l");
        inhalt.Append(" h W n\n");
        var minX = punkte.Min(p => p.X); var maxX = punkte.Max(p => p.X);
        var minY = punkte.Min(p => p.Y); var maxY = punkte.Max(p => p.Y);
        inhalt.Append(Rgb(farbe)).Append(" RG ").Append(Z(Math.Max(0.8f, abstand / 8))).Append(" w 0 J [] 0 d\n");
        if (abstand > 0)
        {
            var x = minX - (maxY - minY);
            while (x < maxX)
            {
                inhalt.Append(Z(x)).Append(' ').Append(Z(Y(maxY))).Append(" m ").Append(Z(x + (maxY - minY))).Append(' ').Append(Z(Y(minY))).Append(" l\n");
                x += abstand;
            }
            inhalt.Append("S\n");
        }
        inhalt.Append("Q\n");
    }

    public void Flaeche(float x, float y, float w, float h, int farbe)
    {
        inhalt.Append("q ").Append(Rgb(farbe)).Append(" rg ").Append(Z(x)).Append(' ').Append(Z(Y(y + h))).Append(' ').Append(Z(w)).Append(' ').Append(Z(h)).Append(" re f Q\n");
    }

    public void Text(float x, float y, string text, float groesse, bool fett, int farbe)
    {
        if (text.Length == 0) return;
        inhalt.Append("BT ").Append(Rgb(farbe)).Append(" rg 1 0 0 1 ").Append(Z(x)).Append(' ').Append(Z(Y(y))).Append(" Tm");
        foreach (var (symbol, bytes) in Laeufe(text))
        {
            inhalt.Append(symbol ? " /F3 " : fett ? " /F2 " : " /F1 ").Append(Z(groesse)).Append(" Tf (");
            foreach (var c in bytes)
            {
                if (c == '(' || c == ')' || c == '\\') inhalt.Append('\\').Append((char)c);
                else if (c < 32 || c > 126) inhalt.Append('\\').Append(Convert.ToString(c, 8).PadLeft(3, '0'));
                else inhalt.Append((char)c);
            }
            inhalt.Append(") Tj");
        }
        inhalt.Append(" ET\n");
    }

    public float TextBreite(string text, float groesse, bool fett)
    {
        var summe = 0;
        foreach (var (symbol, bytes) in Laeufe(text))
            foreach (var c in bytes) summe += symbol ? SymbolBreite(c) : (fett ? HelveticaFett : Helvetica)[c];
        return summe * groesse / 1000f;
    }

    // ------------------------------------------------------------------ Dokument

    /// <summary>Das fertige PDF (eine Seite).</summary>
    public byte[] Dokument()
    {
        var latin = Encoding.Latin1;
        using var aus = new MemoryStream();
        var offsets = new List<long>();
        void Schreib(string s) { var b = latin.GetBytes(s); aus.Write(b, 0, b.Length); }
        void Objekt(string koerper) { offsets.Add(aus.Position); Schreib($"{offsets.Count} 0 obj\n{koerper}\nendobj\n"); }

        Schreib("%PDF-1.4\n%âãÏÓ\n");
        var strom = inhalt.ToString();
        Objekt("<< /Type /Catalog /Pages 2 0 R >>");
        Objekt("<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
        Objekt($"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {Z(breite)} {Z(hoehe)}] " +
            "/Resources << /ProcSet [/PDF /Text] /Font << /F1 5 0 R /F2 6 0 R /F3 7 0 R >> >> /Contents 4 0 R >>");
        Objekt($"<< /Length {latin.GetByteCount(strom)} >>\nstream\n{strom}\nendstream");
        Objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
        Objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
        Objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Symbol >>");
        Objekt("<< /Producer (Jarvis CAD Skill) /Creator (Jarvis Windows) >>");
        var xref = aus.Position;
        var x = new StringBuilder();
        x.Append("xref\n0 ").Append(offsets.Count + 1).Append('\n').Append("0000000000 65535 f \n");
        foreach (var o in offsets) x.Append(o.ToString("D10", CultureInfo.InvariantCulture)).Append(" 00000 n \n");
        x.Append("trailer\n<< /Size ").Append(offsets.Count + 1).Append(" /Root 1 0 R /Info ").Append(offsets.Count).Append(" 0 R >>\nstartxref\n").Append(xref).Append("\n%%EOF\n");
        Schreib(x.ToString());
        return aus.ToArray();
    }

    /// <summary>
    /// Die Seite wie CadExport.pdf am Handy (A4 quer): Titel, Legende, alle Ansichten mit Maßlinien im Raster, rechts die
    /// Buchstaben-Maßtabelle mit Status, darunter die Annahmen. e ist der Entwurf mit dem Stand der Version (e.MitVersion(v)),
    /// stand der Zeitpunkt der Version als „dd.MM.yyyy, HH:mm Uhr“.
    /// </summary>
    public static byte[] Seite(Entwurf e, Geometrie g, CadVersion v, string stand)
    {
        var ansichten = CadGeometrie.Ansichten(g);
        const int bw = 842, bh = 595;
        var f = new CadPdf(bw, bh);
        f.Flaeche(0f, 0f, bw, bh, ZeichnungMaler.PAPIER);
        f.Text(24f, 30f, $"{e.Name} – Version {v.Nr}", 16f, true, ZeichnungMaler.KANTE);
        f.Text(24f, 46f, $"Maße in mm · Stand {stand} · " + ZeichnungMaler.LEGENDE, 9f, false, ZeichnungMaler.VERDECKT);
        const float tabB = 230f;
        var spalten = ansichten.Count > 2 ? 2 : Math.Max(ansichten.Count, 1);
        var zeilen = (ansichten.Count + spalten - 1) / spalten;
        var zw = (bw - 48f - tabB - 12f - (spalten - 1) * 8f) / spalten;
        var zh = (bh - 64f - 20f - (zeilen - 1) * 8f) / Math.Max(1, zeilen);
        for (var i = 0; i < ansichten.Count; i++)
            ZeichnungMaler.Male(ansichten[i], e, f, 24f + (i % spalten) * (zw + 8f), 60f + (i / spalten) * (zh + 8f), zw, zh, 0.8f);
        var y = 72f;
        var x = bw - 24f - tabB;
        f.Text(x, y, "Maßtabelle (mm)", 11f, true, ZeichnungMaler.KANTE);
        var benutzt = e.Benutzt;
        foreach (var m in e.Masse.Where(m => benutzt.Contains(m.Buchstabe)))
        {
            y += 15f;
            var wert = m.Status switch
            {
                MassStatus.Gemessen => CadModell.Mm(m.Wert!.Value) + " mm",
                MassStatus.Geschaetzt => "≈ " + CadModell.Mm(m.Schaetzung!.Value) + (m.Schaetzart == Schaetzart.Vorschlag ? " mm VORSCHLAG" : " mm GESCHÄTZT"),
                _ => "? OFFEN",
            };
            f.Text(x, y, $"{m.Buchstabe}  {wert}", 9.5f, true, ZeichnungMaler.Farbe(m.Status));
            y += 11f;
            f.Text(x + 14f, y, m.Name.Length > 42 ? m.Name[..42] : m.Name, 8f, false, ZeichnungMaler.VERDECKT);
        }
        if (e.Annahmen.Count > 0)
        {
            y += 18f; f.Text(x, y, "Annahmen", 10f, true, ZeichnungMaler.GESCHAETZT);
            foreach (var t in e.Annahmen.Take(8))
                foreach (var z in Zeilen(t, 46)) { y += 11f; if (y < bh - 12) f.Text(x, y, z, 8f, false, ZeichnungMaler.GESCHAETZT); }
        }
        return f.Dokument();
    }

    private static List<string> Zeilen(string t, int breite)
    {
        var z = new List<string>(); var akt = "";
        foreach (var w in t.Split(' '))
        {
            if ((akt + " " + w).Trim().Length > breite) { z.Add(akt); akt = w; } else akt = (akt + " " + w).Trim();
        }
        if (akt.Length > 0) z.Add(akt);
        return z;
    }

    // ------------------------------------------------------------------ Hilfen

    private float Y(float y) => hoehe - y;

    private static string Z(double v)
    {
        if (!double.IsFinite(v)) return "0";
        var s = Math.Round(v, 3).ToString("0.###", CultureInfo.InvariantCulture);
        return s == "-0" ? "0" : s;
    }

    private static string Rgb(int farbe) =>
        $"{Z(((farbe >> 16) & 0xFF) / 255.0)} {Z(((farbe >> 8) & 0xFF) / 255.0)} {Z((farbe & 0xFF) / 255.0)}";

    private static string Strich(float[]? s) =>
        s == null || s.Length == 0 ? "[] 0 d" : "[" + string.Join(" ", s.Select(v => Z(v))) + "] 0 d";

    /// <summary>Text in Läufe zerlegen: WinAnsi-Bytes (Helvetica) oder Symbol-Bytes (≈ ≤ ≥ …).</summary>
    private static List<(bool Symbol, List<byte> Bytes)> Laeufe(string text)
    {
        var laeufe = new List<(bool, List<byte>)>();
        void Dazu(bool symbol, byte b)
        {
            if (laeufe.Count == 0 || laeufe[^1].Item1 != symbol) laeufe.Add((symbol, new List<byte>()));
            laeufe[^1].Item2.Add(b);
        }
        for (var i = 0; i < text.Length; i++)
        {
            var c = text[i];
            if (char.IsHighSurrogate(c) && i + 1 < text.Length && char.IsLowSurrogate(text[i + 1])) { i++; Dazu(false, (byte)'?'); continue; }
            if (WinAnsi(c) is byte w) Dazu(false, w);
            else if (SymbolCode(c) is byte s) Dazu(true, s);
            else Dazu(false, (byte)'?');
        }
        return laeufe;
    }

    private static byte? WinAnsi(char c)
    {
        if (c >= 0x20 && c <= 0x7E) return (byte)c;
        if (c >= 0xA0 && c <= 0xFF) return (byte)c;
        if (c == '\t' || c == '\n' || c == '\r') return (byte)' ';
        return c switch
        {
            '€' => 0x80, '‚' => 0x82, 'ƒ' => 0x83, '„' => 0x84, '…' => 0x85, '†' => 0x86, '‡' => 0x87, 'ˆ' => 0x88, '‰' => 0x89,
            'Š' => 0x8A, '‹' => 0x8B, 'Œ' => 0x8C, 'Ž' => 0x8E, '‘' => 0x91, '’' => 0x92, '“' => 0x93, '”' => 0x94, '•' => 0x95,
            '–' => 0x96, '—' => 0x97, '˜' => 0x98, '™' => 0x99, 'š' => 0x9A, '›' => 0x9B, 'œ' => 0x9C, 'ž' => 0x9E, 'Ÿ' => 0x9F,
            _ => null,
        };
    }

    private static byte? SymbolCode(char c) => c switch
    {
        '≈' => 0xBB, '≤' => 0xA3, '≥' => 0xB3, '≠' => 0xB9, '→' => 0xAE, '←' => 0xAC, '∅' => 0xC6, '−' => 0x2D,
        '∞' => 0xA5, '√' => 0xD6, 'Δ' => 0x44, 'π' => 0x70, 'μ' => 0x6D, 'Ω' => 0x57, 'α' => 0x61, 'β' => 0x62,
        _ => null,
    };

    private static int SymbolBreite(byte b) => b switch
    {
        0xBB => 549, 0xA3 => 549, 0xB3 => 549, 0xB9 => 549, 0xAE => 987, 0xAC => 987, 0xC6 => 823, 0x2D => 549,
        0xA5 => 713, 0xD6 => 549, 0x44 => 612, 0x70 => 549, 0x6D => 576, 0x57 => 768, 0x61 => 631, 0x62 => 549,
        _ => 500,
    };

    // Breiten (1/1000 em) der Standardschriften für WinAnsi 0–255 (Adobe-AFM Helvetica, Helvetica-Bold).
    private static readonly int[] Helvetica = Tabelle(
        "278 278 355 556 556 889 667 191 333 333 389 584 278 333 278 278 556 556 556 556 556 556 556 556 556 556 278 278 584 584 584 556 " +
        "1015 667 667 722 722 667 611 778 722 278 500 667 556 833 722 778 667 778 722 667 611 722 667 944 667 667 611 278 278 278 469 556 " +
        "333 556 556 500 556 556 278 556 556 222 222 500 222 833 556 556 556 556 333 500 278 556 500 722 500 500 500 334 260 334 584 0 " +
        "556 0 222 556 333 1000 556 556 333 1000 667 333 1000 0 611 0 0 222 222 333 333 350 556 1000 333 1000 500 333 944 0 500 667 " +
        "278 333 556 556 556 556 260 556 333 737 370 556 584 333 737 333 400 584 333 333 333 556 537 278 333 333 365 556 834 834 834 611 " +
        "667 667 667 667 667 667 1000 722 667 667 667 667 278 278 278 278 722 722 778 778 778 778 778 584 778 722 722 722 722 667 667 611 " +
        "556 556 556 556 556 556 889 500 556 556 556 556 278 278 278 278 556 556 556 556 556 556 556 584 611 556 556 556 556 500 556 500");

    private static readonly int[] HelveticaFett = Tabelle(
        "278 333 474 556 556 889 722 238 333 333 389 584 278 333 278 278 556 556 556 556 556 556 556 556 556 556 333 333 584 584 584 611 " +
        "975 722 722 722 722 667 611 778 722 278 556 722 611 833 722 778 667 778 722 667 611 722 667 944 667 667 611 333 278 333 584 556 " +
        "333 556 611 556 611 556 333 611 611 278 278 556 278 889 611 611 611 611 389 556 333 611 556 778 556 556 500 389 280 389 584 0 " +
        "556 0 278 556 500 1000 556 556 333 1000 667 333 1000 0 611 0 0 278 278 500 500 350 556 1000 333 1000 556 333 944 0 500 667 " +
        "278 333 556 556 556 556 280 556 333 737 370 556 584 333 737 333 400 584 333 333 333 611 556 278 333 333 365 556 834 834 834 611 " +
        "722 722 722 722 722 722 1000 722 667 667 667 667 278 278 278 278 722 722 778 778 778 778 778 584 778 722 722 722 722 667 667 611 " +
        "556 556 556 556 556 556 889 556 556 556 556 556 278 278 278 278 611 611 611 611 611 611 611 584 611 611 611 611 611 556 611 556");

    /// <summary>Tabelle ab Code 32 (224 Werte); 0–31 bekommen die Breite des Leerzeichens.</summary>
    private static int[] Tabelle(string ab32)
    {
        var werte = ab32.Split(' ', StringSplitOptions.RemoveEmptyEntries).Select(s => int.Parse(s, CultureInfo.InvariantCulture)).ToArray();
        if (werte.Length != 224) throw new InvalidOperationException($"Breitentabelle hat {werte.Length} statt 224 Werte.");
        var t = new int[256];
        for (var i = 0; i < 32; i++) t[i] = werte[0];
        Array.Copy(werte, 0, t, 32, 224);
        return t;
    }
}
