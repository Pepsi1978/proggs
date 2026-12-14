using System.Buffers.Binary;
using System.IO.Compression;
using System.Text;

namespace JarvisWindows;

/// <summary>Druck- und Quelldateien aus derselben Geometrie wie Zeichnung und STEP.</summary>
public static class CadDateien
{
    /// <summary>3MF mit Einheit Millimeter; gemeinsame Ecken, damit Slicer eine geschlossene Hülle sehen.</summary>
    public static byte[] DreiMf(Netz netz, string name)
    {
        var (ecken, dreiecke) = Indiziert(netz);
        var xml = new StringBuilder();
        xml.Append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.Append("<model unit=\"millimeter\" xml:lang=\"de-DE\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n");
        xml.Append(" <metadata name=\"Title\">").Append(XmlText(name)).Append("</metadata>\n");
        xml.Append(" <metadata name=\"Application\">Jarvis CAD Skill</metadata>\n");
        xml.Append(" <resources>\n  <object id=\"1\" type=\"model\" name=\"").Append(XmlText(name)).Append("\">\n   <mesh>\n    <vertices>\n");
        for (var i = 0; i < ecken.Length; i += 3)
            xml.Append("     <vertex x=\"").Append(Z(ecken[i])).Append("\" y=\"").Append(Z(ecken[i + 1])).Append("\" z=\"").Append(Z(ecken[i + 2])).Append("\"/>\n");
        xml.Append("    </vertices>\n    <triangles>\n");
        for (var i = 0; i < dreiecke.Length; i += 3)
            xml.Append("     <triangle v1=\"").Append(dreiecke[i]).Append("\" v2=\"").Append(dreiecke[i + 1]).Append("\" v3=\"").Append(dreiecke[i + 2]).Append("\"/>\n");
        xml.Append("    </triangles>\n   </mesh>\n  </object>\n </resources>\n <build>\n  <item objectid=\"1\"/>\n </build>\n</model>\n");
        using var aus = new MemoryStream();
        using (var zip = new ZipArchive(aus, ZipArchiveMode.Create, leaveOpen: true))
        {
            void Eintrag(string pfad, string inhalt)
            {
                var e = zip.CreateEntry(pfad, CompressionLevel.Optimal);
                using var s = e.Open();
                var bytes = new UTF8Encoding(false).GetBytes(inhalt);
                s.Write(bytes, 0, bytes.Length);
            }
            Eintrag("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"model\" ContentType=\"application/vnd.ms-package.3dmanufacturing-3dmodel+xml\"/></Types>\n");
            Eintrag("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Target=\"/3D/3dmodel.model\" Id=\"rel0\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\"/></Relationships>\n");
            Eintrag("3D/3dmodel.model", xml.ToString());
        }
        return aus.ToArray();
    }

    /// <summary>Binäres STL (Einheit laut Kopfzeile mm; STL selbst kennt keine Einheit).</summary>
    public static byte[] Stl(Netz netz, string name)
    {
        var n = netz.Dreiecke;
        var buf = new byte[84 + 50 * n];
        var gefiltert = new string(name.Where(c => c >= 32 && c <= 126).ToArray());
        var kopf = Encoding.ASCII.GetBytes($"Jarvis CAD Skill: {gefiltert} - Einheit mm");
        Array.Copy(kopf, buf, Math.Min(80, kopf.Length));
        BinaryPrimitives.WriteInt32LittleEndian(buf.AsSpan(80), n);
        var p = netz.Pos;
        var pos = 84;
        void F(float f) { BinaryPrimitives.WriteSingleLittleEndian(buf.AsSpan(pos), f); pos += 4; }
        for (var t = 0; t < n; t++)
        {
            var o = t * 9;
            float ux = p[o + 3] - p[o], uy = p[o + 4] - p[o + 1], uz = p[o + 5] - p[o + 2];
            float vx = p[o + 6] - p[o], vy = p[o + 7] - p[o + 1], vz = p[o + 8] - p[o + 2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            // kotlin.math.sqrt(Float) = (float)Math.sqrt(double)
            var l = (float)Math.Sqrt(nx * nx + ny * ny + nz * nz);
            if (!(l > 0f)) l = 1f;
            nx /= l; ny /= l; nz /= l;
            F(nx); F(ny); F(nz);
            for (var k = 0; k < 9; k++) F(p[o + k]);
            pos += 2; // Attribut-Bytes: 0
        }
        return buf;
    }

    /// <summary>Gemeinsame Ecken (auf 0,1 µm gerundet) und Dreiecke als Indizes.</summary>
    public static (double[] Ecken, int[] Dreiecke) Indiziert(Netz netz)
    {
        var index = new Dictionary<(long, long, long), int>();
        var ecken = new List<double>();
        var tris = new int[netz.Dreiecke * 3];
        for (var i = 0; i < netz.Dreiecke * 3; i++)
        {
            double x = netz.Pos[i * 3], y = netz.Pos[i * 3 + 1], zz = netz.Pos[i * 3 + 2];
            // kotlin.math.round = halb auf gerade (wie Math.Round ohne Modus)
            var key = ((long)Math.Round(x * 1e4), (long)Math.Round(y * 1e4), (long)Math.Round(zz * 1e4));
            if (!index.TryGetValue(key, out var k))
            {
                ecken.Add(x); ecken.Add(y); ecken.Add(zz);
                k = ecken.Count / 3 - 1;
                index[key] = k;
            }
            tris[i] = k;
        }
        return (ecken.ToArray(), tris);
    }

    /// <summary>OpenSCAD-Quelle: Maße als Variablen, Geometrie als Formel daraus (parametrisch weiterbearbeitbar).</summary>
    public static string Scad(Entwurf e, Geometrie g)
    {
        var b = new StringBuilder();
        b.Append("// CAD Skill (Jarvis): ").Append(e.Name).Append("\n// Alle Maße in mm. Werte hier ändern, die Geometrie folgt.\n");
        foreach (var bu in g.Plan.Buchstaben())
        {
            var m = e.Mass(bu);
            var wert = g.Werte.TryGetValue(bu, out var x) ? x : throw new KeyNotFoundException($"Key {bu} is missing in the map.");
            b.Append(bu).Append(" = ").Append(Zahl(wert)).Append(";  // ").Append(m?.Name ?? "")
                .Append(" (").Append(StatusText(e, m)).Append(")\n");
        }
        b.Append("$fn = 128;\n\n");
        switch (g.Plan)
        {
            case Bauplan.Drehteil p:
                {
                    var prof = CadGeometrie.Drehprofil(p, g.Werte);
                    b.Append("rotate_extrude()\n  polygon([\n");
                    foreach (var s in prof) b.Append("    [").Append(s.A.R.S).Append(", ").Append(s.A.Z.S).Append("],\n");
                    b.Append("  ]);\n");
                    break;
                }
            case Bauplan.Platte p:
                b.Append("difference() {\n  cube([").Append(p.L).Append(", ").Append(p.B).Append(", ").Append(p.H).Append("]);\n");
                foreach (var lo in p.Loecher)
                {
                    var x = lo.X == CadModell.MITTE ? $"{p.L} / 2" : lo.X;
                    var y = lo.Y == CadModell.MITTE ? $"{p.B} / 2" : lo.Y;
                    b.Append("  translate([").Append(x).Append(", ").Append(y).Append(", -1]) cylinder(d = ").Append(lo.D).Append(", h = ").Append(p.H).Append(" + 2);\n");
                }
                b.Append("}\n");
                break;
            case Bauplan.Freiform p:
                {
                    // Feste Hülle aus der Rekonstruktion (nicht parametrisch); OpenSCAD erwartet Flächen im Uhrzeigersinn von außen.
                    var (ecken, tris) = Indiziert(CadGeometrie.Netz(g));
                    b.Append("// Freiform: Konturen aus Fotos geschätzt, Gesamtmaße ").Append(p.L).Append(" × ").Append(p.B).Append(" × ").Append(p.H).Append(" verbindlich.\npolyhedron(points = [\n");
                    for (var i = 0; i < ecken.Length; i += 3) b.Append("  [").Append(Zahl(ecken[i])).Append(", ").Append(Zahl(ecken[i + 1])).Append(", ").Append(Zahl(ecken[i + 2])).Append("],\n");
                    b.Append("], faces = [\n");
                    for (var i = 0; i < tris.Length; i += 3) b.Append("  [").Append(tris[i]).Append(", ").Append(tris[i + 2]).Append(", ").Append(tris[i + 1]).Append("],\n");
                    b.Append("]);\n");
                    break;
                }
        }
        return b.ToString();
    }

    public static string StatusText(Entwurf e, Mass? m) => m?.Status switch
    {
        MassStatus.Gemessen => e.WertWort(m),
        MassStatus.Geschaetzt => (m.Schaetzart == Schaetzart.Vorschlag ? "VORSCHLAG (Entwurf)" : "GESCHÄTZT, " + m.Schaetzart.Titel) + ", nicht gemessen",
        _ => $"OFFEN, Platzhalter {Zahl(CadGeometrie.PLATZHALTER)} mm",
    };

    /// <summary>Buchstaben-Maßtabelle (Markdown), offene und geschätzte Maße eindeutig gekennzeichnet.</summary>
    public static string Masstabelle(Entwurf e, int? version)
    {
        var b = new StringBuilder();
        b.Append("# ").Append(e.Name).Append(version != null ? $" – Version {version}" : "").Append("\n\n");
        b.Append("Alle Maße in Millimeter (mm). Gemessene oder festgelegte Werte sind verbindlich; GESCHÄTZT, VORSCHLAG und OFFEN sind nicht gemessen.\n\n");
        b.Append("| Maß | Bedeutung | Wert (mm) | Status | Messpunkte |\n|---|---|---|---|---|\n");
        var benutzt = e.Benutzt;
        foreach (var m in e.Masse.Where(x => benutzt.Contains(x.Buchstabe)))
        {
            var wert = m.Status switch
            {
                MassStatus.Gemessen => CadModell.Mm(m.Wert!.Value),
                MassStatus.Geschaetzt => "≈ " + CadModell.Mm(m.Schaetzung!.Value),
                _ => "?",
            };
            b.Append("| ").Append(m.Buchstabe).Append(" | ").Append(Zelle(m.Name)).Append(" | ").Append(wert).Append(" | ")
                .Append(Zelle(StatusText(e, m))).Append(" | ").Append(Zelle(m.Messhinweis)).Append(" |\n");
        }
        if (e.Bauplan is Bauplan.Freiform) b.Append('\n').Append(CadFreiform.FREIFORM_HINWEIS).Append('\n');
        var pr = CadGeometrie.Pruefen(e);
        if (pr.Widersprueche.Count > 0) { b.Append("\nWidersprüche:\n"); foreach (var w in pr.Widersprueche) b.Append("- ").Append(w.Text).Append('\n'); }
        if (e.Annahmen.Count > 0) { b.Append("\nAnnahmen (nicht gemessen):\n"); foreach (var a in e.Annahmen) b.Append("- ").Append(a).Append('\n'); }
        return b.ToString();
    }

    /// <summary>Parametrische Quelle als JSON: Bauplan, Maße mit Status, Annahmen (eingerückt wie toString(2)).</summary>
    public static string Quelle(Entwurf e, int? version)
    {
        var benutzt = e.Benutzt;
        var o = new JSONObjekt
        {
            ["format"] = "jarvis-cad-skill/1", ["einheit"] = "mm", ["name"] = e.Name, ["version"] = version,
            ["bauplan"] = e.Bauplan?.Json(),
            ["masse"] = e.Masse.Where(m => benutzt.Contains(m.Buchstabe)).Select(m =>
            {
                var j = m.Json();
                j["status"] = m.Status.ToString().ToLowerInvariant();
                return (object?)j;
            }).ToList(),
            ["annahmen"] = e.Annahmen.ToList(),
        };
        return JSON.Text(o, schoen: true);
    }

    private static string Zelle(string s) => s.Replace('|', '/').Replace('\n', ' ');

    public static string Zahl(double v) => CadZahl.Fest(v, 3).TrimEnd('0').TrimEnd('.');

    private static string Z(double v) => Zahl(v);

    private static string XmlText(string s) => s.Replace("&", "&amp;").Replace("<", "&lt;").Replace(">", "&gt;").Replace("\"", "&quot;");
}
