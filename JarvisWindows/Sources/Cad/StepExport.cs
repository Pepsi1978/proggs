using System.Globalization;
using System.Text;

namespace JarvisWindows;

/// <summary>
/// STEP AP214 (ISO 10303-21) mit echter Randflächen-Geometrie: Ebenen und Zylinder, Kreise und Geraden, geschlossene Hülle
/// (MANIFOLD_SOLID_BREP), Einheit Millimeter. Kein Dreiecksnetz. Vollkreise tragen eine Naht wie bei üblichen CAD-Kernen.
/// Der Text ist reines ASCII (Nicht-ASCII als \X2\…\X0\); als Datei wie am Handy in ISO-8859-1 schreiben.
/// </summary>
public static class StepExport
{
    public static string Schreiben(Geometrie g, string name, string zeitstempel)
    {
        var s = new Schreiber();
        var flaechen = g.Plan switch
        {
            Bauplan.Drehteil p => s.Drehteil(CadGeometrie.Drehprofil(p, g.Werte)),
            Bauplan.Platte p => s.Platte(p, g.Werte),
            // Freiformen bestehen aus einem Dreiecksnetz, nicht aus Ebenen und Zylindern: dafür gibt es kein STEP.
            Bauplan.Freiform => throw new ArgumentException("STEP gibt es für Freiformen nicht."),
            _ => throw new ArgumentException("Unbekannter Bauplan."),
        };
        return s.Datei(flaechen, name, zeitstempel);
    }

    private sealed class Schreiber
    {
        private readonly StringBuilder daten = new();
        private int n;
        private readonly Dictionary<string, int> richtungen = new();

        public int E(string text) { n++; daten.Append('#').Append(n).Append('=').Append(text).Append(";\n"); return n; }

        public int Pt(double x, double y, double z) => E($"CARTESIAN_POINT('',({R(x)},{R(y)},{R(z)}))");

        public int Dir(double x, double y, double z)
        {
            var k = $"{R(x)},{R(y)},{R(z)}";
            if (richtungen.TryGetValue(k, out var vorhanden)) return vorhanden;
            var neu = E($"DIRECTION('',({k}))");
            richtungen[k] = neu;
            return neu;
        }

        public int Ax(double[] o, double[] z, double[] x) => E($"AXIS2_PLACEMENT_3D('',#{Pt(o[0], o[1], o[2])},#{Dir(z[0], z[1], z[2])},#{Dir(x[0], x[1], x[2])})");

        public int Vertex(double x, double y, double z) => E($"VERTEX_POINT('',#{Pt(x, y, z)})");

        public int KreisKante(double mx, double my, double z, double rad, int v)
        {
            var c = E($"CIRCLE('',#{Ax(D(mx, my, z), Z, X)},{R(rad)})");
            return E($"EDGE_CURVE('',#{v},#{v},#{c},.T.)");
        }

        public int Gerade(double[] von, double[] bis, int va, int vb)
        {
            var dx = bis[0] - von[0]; var dy = bis[1] - von[1]; var dz = bis[2] - von[2];
            var l = double.Hypot(double.Hypot(dx, dy), dz);
            var vec = E($"VECTOR('',#{Dir(dx / l, dy / l, dz / l)},{R(l)})");
            var line = E($"LINE('',#{Pt(von[0], von[1], von[2])},#{vec})");
            return E($"EDGE_CURVE('',#{va},#{vb},#{line},.T.)");
        }

        public int Schleife(IReadOnlyList<(int Kante, bool Vor)> kanten)
        {
            var oe = new List<int>();
            foreach (var (k, vor) in kanten) oe.Add(E($"ORIENTED_EDGE('',*,*,#{k},{(vor ? ".T." : ".F.")})"));
            return E($"EDGE_LOOP('',({string.Join(",", oe.Select(x => "#" + x))}))");
        }

        public int Flaeche(int aussen, IReadOnlyList<int> innen, int flaeche, bool gleich)
        {
            var grenzen = new List<int> { E($"FACE_OUTER_BOUND('',#{aussen},.T.)") };
            foreach (var i in innen) grenzen.Add(E($"FACE_BOUND('',#{i},.T.)"));
            return E($"ADVANCED_FACE('',({string.Join(",", grenzen.Select(x => "#" + x))}),#{flaeche},{(gleich ? ".T." : ".F.")})");
        }

        public int Ebene(double[] o, double[] normale, double[] x) => E($"PLANE('',#{Ax(o, normale, x)})");

        public int Zylinder(double mx, double my, double rad) => E($"CYLINDRICAL_SURFACE('',#{Ax(D(mx, my, 0.0), Z, X)},{R(rad)})");

        /// <summary>Drehteil: jede Profilkante wird eine Ebene (Ring/Scheibe) oder ein Zylinder; jede Ecke mit r > 0 ein Vollkreis.</summary>
        public List<int> Drehteil(List<ProfilSeg> profil)
        {
            var kreise = new Dictionary<int, int>();     // Profilecke -> Kreiskante
            var ecken = new Dictionary<int, int>();      // Profilecke -> Vertex
            for (var i = 0; i < profil.Count; i++)
            {
                var s = profil[i];
                if (s.A.R.V > CadGeometrie.EPS)
                {
                    var v = Vertex(s.A.R.V, 0.0, s.A.Z.V);
                    ecken[i] = v;
                    kreise[i] = KreisKante(0.0, 0.0, s.A.Z.V, s.A.R.V, v);
                }
            }
            var n = profil.Count;
            var flaechen = new List<int>();
            for (var i = 0; i < profil.Count; i++)
            {
                var s = profil[i];
                if (s.Achse) continue;
                var j = (i + 1) % n;
                if (s.Senkrecht)
                {
                    var rad = s.A.R.V;
                    var hoch = s.B.Z.V > s.A.Z.V;
                    var unten = hoch ? i : j;
                    var oben = hoch ? j : i;
                    var zu = Math.Min(s.A.Z.V, s.B.Z.V); var zo = Math.Max(s.A.Z.V, s.B.Z.V);
                    var naht = Gerade(D(rad, 0.0, zu), D(rad, 0.0, zo), Hole(ecken, unten), Hole(ecken, oben));
                    var ku = Hole(kreise, unten); var ko = Hole(kreise, oben);
                    var loop = hoch ? Schleife(new[] { (ku, true), (naht, true), (ko, false), (naht, false) })
                        : Schleife(new[] { (naht, true), (ko, true), (naht, false), (ku, false) });
                    flaechen.Add(Flaeche(loop, Array.Empty<int>(), Zylinder(0.0, 0.0, rad), hoch));
                }
                else
                {
                    var z = s.A.Z.V;
                    var nachAussen = s.B.R.V > s.A.R.V;
                    var nz = nachAussen ? -1.0 : 1.0;
                    var aussenEcke = s.A.R.V > s.B.R.V ? i : j;
                    var innenEcke = s.A.R.V > s.B.R.V ? j : i;
                    var aussen = Schleife(new[] { (Hole(kreise, aussenEcke), nz > 0) });
                    var innen = kreise.TryGetValue(innenEcke, out var ik) ? new List<int> { Schleife(new[] { (ik, nz < 0) }) } : new List<int>();
                    flaechen.Add(Flaeche(aussen, innen, Ebene(D(0.0, 0.0, z), D(0.0, 0.0, nz), X), true));
                }
            }
            return flaechen;
        }

        /// <summary>Platte: sechs Ebenen, Löcher als Zylinder mit Kreisen in Deck- und Bodenfläche.</summary>
        public List<int> Platte(Bauplan.Platte p, IReadOnlyDictionary<string, double> v)
        {
            double Wert(string b) => v.TryGetValue(b, out var x) ? x : throw new KeyNotFoundException($"Key {b} is missing in the map.");
            var l = Wert(p.L); var b = Wert(p.B); var h = Wert(p.H);
            double[] Ecke(int k) => D((k & 1) != 0 ? l : 0.0, (k & 2) != 0 ? b : 0.0, (k & 4) != 0 ? h : 0.0);
            var vtx = new int[8];
            for (var i = 0; i < 8; i++) { var c = Ecke(i); vtx[i] = Vertex(c[0], c[1], c[2]); }
            var kanten = new Dictionary<(int, int), int>();
            (int, bool) Kante(int a, int c)
            {
                var key = a < c ? (a, c) : (c, a);
                if (!kanten.TryGetValue(key, out var k)) { k = Gerade(Ecke(key.Item1), Ecke(key.Item2), vtx[key.Item1], vtx[key.Item2]); kanten[key] = k; }
                return (k, a < c);
            }
            int Ring(int[] idx)
            {
                var liste = new List<(int, bool)>();
                for (var i = 0; i < idx.Length; i++) liste.Add(Kante(idx[i], idx[(i + 1) % idx.Length]));
                return Schleife(liste);
            }
            var loecher = new List<(int Ku, int Ko, int Wand)>();
            foreach (var lo in p.Loecher)
            {
                var (x, y) = CadGeometrie.LochMitte(lo, l, b, v) ?? throw new NullReferenceException();
                var rad = Wert(lo.D) / 2;
                var vu = Vertex(x + rad, y, 0.0); var vo = Vertex(x + rad, y, h);
                var ku = KreisKante(x, y, 0.0, rad, vu); var ko = KreisKante(x, y, h, rad, vo);
                var naht = Gerade(D(x + rad, y, 0.0), D(x + rad, y, h), vu, vo);
                var wand = Flaeche(Schleife(new[] { (naht, true), (ko, true), (naht, false), (ku, false) }), Array.Empty<int>(), Zylinder(x, y, rad), false);
                loecher.Add((ku, ko, wand));
            }
            var flaechen = new List<int>();
            flaechen.Add(Flaeche(Ring(new[] { 0, 2, 3, 1 }), loecher.Select(lo => Schleife(new[] { (lo.Ku, true) })).ToList(), Ebene(D(0.0, 0.0, 0.0), D(0.0, 0.0, -1.0), X), true));
            flaechen.Add(Flaeche(Ring(new[] { 4, 5, 7, 6 }), loecher.Select(lo => Schleife(new[] { (lo.Ko, false) })).ToList(), Ebene(D(0.0, 0.0, h), Z, X), true));
            flaechen.Add(Flaeche(Ring(new[] { 0, 1, 5, 4 }), Array.Empty<int>(), Ebene(D(0.0, 0.0, 0.0), D(0.0, -1.0, 0.0), X), true));
            flaechen.Add(Flaeche(Ring(new[] { 2, 6, 7, 3 }), Array.Empty<int>(), Ebene(D(0.0, b, 0.0), D(0.0, 1.0, 0.0), X), true));
            flaechen.Add(Flaeche(Ring(new[] { 0, 4, 6, 2 }), Array.Empty<int>(), Ebene(D(0.0, 0.0, 0.0), D(-1.0, 0.0, 0.0), Y), true));
            flaechen.Add(Flaeche(Ring(new[] { 1, 3, 7, 5 }), Array.Empty<int>(), Ebene(D(l, 0.0, 0.0), D(1.0, 0.0, 0.0), Y), true));
            foreach (var lo in loecher) flaechen.Add(lo.Wand);
            return flaechen;
        }

        public string Datei(List<int> flaechen, string name, string zeit)
        {
            var huelle = E($"CLOSED_SHELL('',({string.Join(",", flaechen.Select(x => "#" + x))}))");
            var koerper = E($"MANIFOLD_SOLID_BREP('{Text(name)}',#{huelle})");
            var mm = E("(LENGTH_UNIT() NAMED_UNIT(*) SI_UNIT(.MILLI.,.METRE.))");
            var rad = E("(NAMED_UNIT(*) PLANE_ANGLE_UNIT() SI_UNIT($,.RADIAN.))");
            var sr = E("(NAMED_UNIT(*) SI_UNIT($,.STERADIAN.) SOLID_ANGLE_UNIT())");
            var gen = E($"UNCERTAINTY_MEASURE_WITH_UNIT(LENGTH_MEASURE(1.E-06),#{mm},'distance_accuracy_value','Genauigkeit')");
            var ctx = E($"(GEOMETRIC_REPRESENTATION_CONTEXT(3) GLOBAL_UNCERTAINTY_ASSIGNED_CONTEXT((#{gen})) " +
                $"GLOBAL_UNIT_ASSIGNED_CONTEXT((#{mm},#{rad},#{sr})) REPRESENTATION_CONTEXT('Context3D','3D-Kontext, Millimeter'))");
            var ursprung = Ax(D(0.0, 0.0, 0.0), Z, X);
            var darst = E($"ADVANCED_BREP_SHAPE_REPRESENTATION('{Text(name)}',(#{ursprung},#{koerper}),#{ctx})");
            var appCtx = E("APPLICATION_CONTEXT('core data for automotive mechanical design processes')");
            E($"APPLICATION_PROTOCOL_DEFINITION('international standard','automotive_design',2000,#{appCtx})");
            var prodCtx = E($"PRODUCT_CONTEXT('',#{appCtx},'mechanical')");
            var produkt = E($"PRODUCT('{Text(name)}','{Text(name)}','CAD Skill (Jarvis)',(#{prodCtx}))");
            E($"PRODUCT_RELATED_PRODUCT_CATEGORY('part',$,(#{produkt}))");
            var form = E($"PRODUCT_DEFINITION_FORMATION('','',#{produkt})");
            var defCtx = E($"PRODUCT_DEFINITION_CONTEXT('part definition',#{appCtx},'design')");
            var def = E($"PRODUCT_DEFINITION('design','',#{form},#{defCtx})");
            var shape = E($"PRODUCT_DEFINITION_SHAPE('','',#{def})");
            E($"SHAPE_DEFINITION_REPRESENTATION(#{shape},#{darst})");
            return "ISO-10303-21;\nHEADER;\n" +
                $"FILE_DESCRIPTION(('CAD Skill - {Text(name)} - Masse in mm'),'2;1');\n" +
                $"FILE_NAME('{Text(name)}.step','{zeit}',('Jarvis'),(''),'Jarvis CAD Skill','Jarvis','');\n" +
                "FILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));\nENDSEC;\nDATA;\n" +
                daten + "ENDSEC;\nEND-ISO-10303-21;\n";
        }

        private static int Hole(Dictionary<int, int> d, int k) => d.TryGetValue(k, out var v) ? v : throw new KeyNotFoundException($"Key {k} is missing in the map.");
    }

    private static readonly double[] X = { 1.0, 0.0, 0.0 };
    private static readonly double[] Y = { 0.0, 1.0, 0.0 };
    private static readonly double[] Z = { 0.0, 0.0, 1.0 };
    private static double[] D(double x, double y, double z) => new[] { x, y, z };

    /// <summary>STEP-Zahl: immer mit Dezimalpunkt.</summary>
    private static string R(double x)
    {
        var v = Math.Abs(x) < 1e-12 ? 0.0 : x;
        return CadZahl.Fest(v, 9).TrimEnd('0');
    }

    /// <summary>STEP-Zeichenkette: Hochkomma verdoppelt, Nicht-ASCII als \X2\…\X0\.</summary>
    public static string Text(string s)
    {
        var b = new StringBuilder();
        foreach (var c in s)
        {
            if (c == '\'') b.Append("''");
            else if (c == '\\') b.Append("\\\\");
            else if (c >= 32 && c <= 126) b.Append(c);
            else b.Append("\\X2\\").Append(((int)c).ToString("X4", CultureInfo.InvariantCulture)).Append("\\X0\\");
        }
        return b.ToString();
    }
}
