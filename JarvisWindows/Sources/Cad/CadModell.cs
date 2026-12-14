using System.Globalization;

namespace JarvisWindows;

// Datenmodell des CAD Skills (Port von Jarvis/app/.../cad/CadModell.kt, ohne Oberfläche): ein Entwurf mit Fotos, einem parametrischen
// Bauplan und der Maßliste. Jedes Maß trägt einen festen Buchstaben, der sich nach der Vergabe nie mehr ändert.
// Messwerte (Mass.Wert) sind verbindlich; Schätzungen aus Fotos und Annahmen stehen getrennt und gekennzeichnet daneben.
// JSON-Schlüssel wie am Handy, damit Entwürfe austauschbar sind.

/// <summary>Woher eine Schätzung stammt (enum class Schaetzart mit Kennung und Titel).</summary>
public sealed class Schaetzart
{
    public static readonly Schaetzart Foto = new("foto", "aus Fotos geschätzt");
    public static readonly Schaetzart Annahme = new("annahme", "Annahme, auf den Fotos nicht sichtbar");
    /// <summary>Bei einer beschriebenen Objektidee: Astras Vorschlag, nie gemessen.</summary>
    public static readonly Schaetzart Vorschlag = new("vorschlag", "Vorschlag (Entwurf)");
    public static readonly Schaetzart Unbekannt = new("unbekannt", "unbekannt");

    public static IReadOnlyList<Schaetzart> Entries { get; } = new[] { Foto, Annahme, Vorschlag, Unbekannt };

    public string Kennung { get; }
    public string Titel { get; }

    private Schaetzart(string kennung, string titel) { Kennung = kennung; Titel = titel; }

    public static Schaetzart Aus(string? s)
    {
        var k = s?.Trim().ToLowerInvariant();
        return Entries.FirstOrDefault(x => x.Kennung == k) ?? Unbekannt;
    }

    public override string ToString() => Kennung;
}

public enum MassStatus { Gemessen, Geschaetzt, Fehlt }

public sealed record Mass
{
    public Mass(string buchstabe, string name, string messhinweis = "", double? wert = null, double? schaetzung = null, Schaetzart? schaetzart = null, bool festgelegt = false)
    {
        Buchstabe = buchstabe; Name = name; Messhinweis = messhinweis; Wert = wert; Schaetzung = schaetzung;
        Schaetzart = schaetzart ?? Schaetzart.Unbekannt; Festgelegt = festgelegt;
    }

    public string Buchstabe { get; init; }
    public string Name { get; init; }
    /// <summary>Zwischen welchen Punkten gemessen wird, in einem Satz.</summary>
    public string Messhinweis { get; init; }
    /// <summary>Franks Messwert in mm, verbindlich.</summary>
    public double? Wert { get; init; }
    /// <summary>Schätzung von Astra in mm; nur Vorschau, nie verbindlich.</summary>
    public double? Schaetzung { get; init; }
    public Schaetzart Schaetzart { get; init; }
    /// <summary>Der Wert ist von Frank festgelegt (Objektidee oder übernommener Vorschlag), nicht nachgemessen.</summary>
    public bool Festgelegt { get; init; }

    public double? Wirksam => Wert ?? Schaetzung;

    public MassStatus Status => Wert != null ? MassStatus.Gemessen : Schaetzung != null ? MassStatus.Geschaetzt : MassStatus.Fehlt;

    public JSONObjekt Json() => new()
    {
        ["buchstabe"] = Buchstabe, ["name"] = Name, ["messhinweis"] = Messhinweis,
        ["wert"] = Wert, ["schaetzung"] = Schaetzung,
        ["schaetzart"] = Schaetzart.Kennung, ["festgelegt"] = Festgelegt,
    };

    public static Mass Aus(JSONObjekt o) => new(
        buchstabe: CadJson.OptString(o, "buchstabe").Trim().ToUpperInvariant(),
        name: CadJson.OptString(o, "name"),
        messhinweis: CadJson.OptString(o, "messhinweis"),
        wert: CadJson.Zahl(o, "wert"),
        schaetzung: CadJson.Zahl(o, "schaetzung"),
        schaetzart: Schaetzart.Aus(CadJson.OptString(o, "schaetzart")),
        festgelegt: CadJson.OptBool(o, "festgelegt"));
}

/// <summary>Ein Abschnitt eines Drehteils: Außendurchmesser D über die Höhe H, von unten nach oben gestapelt.</summary>
public sealed record Stufe
{
    public Stufe(string d, string h) { D = d; H = h; }
    public string D { get; init; }
    public string H { get; init; }
}

/// <summary>Eine Bohrung entlang der Achse: Durchmesser D, Tiefe T ab der vorigen Bohrungsstufe; T = „durch“ geht durch das ganze Teil.</summary>
public sealed record Bohrung
{
    public Bohrung(string d, string t) { D = d; T = t; }
    public string D { get; init; }
    public string T { get; init; }
}

/// <summary>Ein senkrechtes Durchgangsloch in einer Platte: Durchmesser und Mittelpunkt ab linker (X) und vorderer (Y) Kante.</summary>
public sealed record Loch
{
    public Loch(string d, string x, string y) { D = d; X = x; Y = y; }
    public string D { get; init; }
    public string X { get; init; }
    public string Y { get; init; }
}

public abstract record Bauplan
{
    public abstract string Typ { get; }
    public abstract List<string> Buchstaben();
    public abstract JSONObjekt Json();

    /// <summary>Drehteil (Abdeckkappe, Abstandshalter, Hülse, Stopfen): koaxiale Stufen außen, Bohrungen von unten und oben.</summary>
    public sealed record Drehteil : Bauplan
    {
        public Drehteil(IReadOnlyList<Stufe> stufen, IReadOnlyList<Bohrung> bohrungUnten, IReadOnlyList<Bohrung> bohrungOben)
        {
            Stufen = stufen; BohrungUnten = bohrungUnten; BohrungOben = bohrungOben;
        }

        public IReadOnlyList<Stufe> Stufen { get; init; }
        public IReadOnlyList<Bohrung> BohrungUnten { get; init; }
        public IReadOnlyList<Bohrung> BohrungOben { get; init; }

        public override string Typ => "drehteil";

        public override List<string> Buchstaben()
        {
            var alle = new List<string>();
            foreach (var s in Stufen) { alle.Add(s.D); alle.Add(s.H); }
            foreach (var b in BohrungUnten.Concat(BohrungOben)) { alle.Add(b.D); alle.Add(b.T); }
            return alle.Where(x => x != CadModell.DURCH && x != CadModell.MITTE).Distinct().ToList();
        }

        public override JSONObjekt Json() => new()
        {
            ["typ"] = Typ,
            ["stufen"] = Stufen.Select(s => (object?)new JSONObjekt { ["d"] = s.D, ["h"] = s.H }).ToList(),
            ["bohrung_unten"] = BohrungUnten.Select(b => (object?)new JSONObjekt { ["d"] = b.D, ["t"] = b.T }).ToList(),
            ["bohrung_oben"] = BohrungOben.Select(b => (object?)new JSONObjekt { ["d"] = b.D, ["t"] = b.T }).ToList(),
        };

        // Wie die Kotlin-data-class: Listen werden nach Inhalt verglichen, nicht nach Instanz.
        public bool Equals(Drehteil? other) => other is not null && Stufen.SequenceEqual(other.Stufen)
            && BohrungUnten.SequenceEqual(other.BohrungUnten) && BohrungOben.SequenceEqual(other.BohrungOben);

        public override int GetHashCode() => HashCode.Combine(Typ, CadJson.ListenHash(Stufen), CadJson.ListenHash(BohrungUnten), CadJson.ListenHash(BohrungOben));
    }

    /// <summary>Quaderförmige Platte oder Klotz (Länge x, Breite y, Höhe z) mit senkrechten Durchgangslöchern.</summary>
    public sealed record Platte : Bauplan
    {
        public Platte(string l, string b, string h, IReadOnlyList<Loch> loecher) { L = l; B = b; H = h; Loecher = loecher; }

        public string L { get; init; }
        public string B { get; init; }
        public string H { get; init; }
        public IReadOnlyList<Loch> Loecher { get; init; }

        public override string Typ => "platte";

        public override List<string> Buchstaben()
        {
            var alle = new List<string> { L, B, H };
            foreach (var lo in Loecher) { alle.Add(lo.D); alle.Add(lo.X); alle.Add(lo.Y); }
            return alle.Where(x => x != CadModell.MITTE && x != CadModell.DURCH).Distinct().ToList();
        }

        public override JSONObjekt Json() => new()
        {
            ["typ"] = Typ, ["l"] = L, ["b"] = B, ["h"] = H,
            ["loecher"] = Loecher.Select(lo => (object?)new JSONObjekt { ["d"] = lo.D, ["x"] = lo.X, ["y"] = lo.Y }).ToList(),
        };

        public bool Equals(Platte? other) => other is not null && L == other.L && B == other.B && H == other.H && Loecher.SequenceEqual(other.Loecher);

        public override int GetHashCode() => HashCode.Combine(Typ, L, B, H, CadJson.ListenHash(Loecher));
    }

    /// <summary>
    /// Freiform (Maus, Griff, organische Teile): aus mehreren Perspektiven rekonstruierte Außenform. L, B, H sind Franks
    /// Gesamtmaße (Länge x, Breite y, Höhe z) und verbindlich; Umriss (Draufsicht), Seite (Oberkante von der Seite, x→z) und
    /// Front (Oberkante von vorn, y→z) sind aus Fotos geschätzte Konturen, relativ (werden auf die Gesamtmaße skaliert).
    /// Der Körper ist die Schnittmenge der drei Silhouetten (Sichtkörper) mit ebenem Boden.
    /// </summary>
    public sealed record Freiform : Bauplan
    {
        public Freiform(string l, string b, string h, IReadOnlyList<(double X, double Y)> umriss, IReadOnlyList<(double X, double Y)> seite, IReadOnlyList<(double X, double Y)> front)
        {
            L = l; B = b; H = h; Umriss = umriss; Seite = seite; Front = front;
        }

        public string L { get; init; }
        public string B { get; init; }
        public string H { get; init; }
        public IReadOnlyList<(double X, double Y)> Umriss { get; init; }
        public IReadOnlyList<(double X, double Y)> Seite { get; init; }
        public IReadOnlyList<(double X, double Y)> Front { get; init; }

        public override string Typ => "freiform";

        public override List<string> Buchstaben() => new List<string> { L, B, H }.Where(x => x != CadModell.MITTE && x != CadModell.DURCH).Distinct().ToList();

        public override JSONObjekt Json() => new()
        {
            ["typ"] = Typ, ["l"] = L, ["b"] = B, ["h"] = H,
            ["umriss"] = PunkteJson(Umriss), ["seite"] = PunkteJson(Seite), ["front"] = PunkteJson(Front),
        };

        public bool Equals(Freiform? other) => other is not null && L == other.L && B == other.B && H == other.H
            && Umriss.SequenceEqual(other.Umriss) && Seite.SequenceEqual(other.Seite) && Front.SequenceEqual(other.Front);

        public override int GetHashCode() => HashCode.Combine(Typ, L, B, H, CadJson.ListenHash(Umriss), CadJson.ListenHash(Seite), CadJson.ListenHash(Front));
    }

    private static List<object?> PunkteJson(IReadOnlyList<(double X, double Y)> p) => p.Select(q => (object?)new List<object?> { q.X, q.Y }).ToList();

    /// <summary>Wie JSONArray.optDouble: Zahl oder Zahlentext, sonst NaN.</summary>
    private static double Dbl(object? v) => v switch
    {
        long l => l,
        int i => i,
        double d => d,
        float f => f,
        decimal m => (double)m,
        string s => CadZahl.JavaDouble(s) ?? double.NaN,
        _ => double.NaN,
    };

    private static List<(double X, double Y)> Punkte(JSONObjekt o, string k)
    {
        var liste = new List<(double X, double Y)>();
        if (CadJson.OptListe(o, k) is not { } a) return liste;
        foreach (var eintrag in a)
        {
            object? x, y;
            if (eintrag is System.Collections.IList e) { x = e.Count > 0 ? e[0] : null; y = e.Count > 1 ? e[1] : null; }
            else if (eintrag is JSONObjekt q)
            {
                q.TryGetValue("x", out var qx); q.TryGetValue("y", out var qy); q.TryGetValue("z", out var qz);
                x = qx ?? qy; y = qz ?? qy;
            }
            else continue;
            var dx = Dbl(x); var dy = Dbl(y);
            if (double.IsFinite(dx) && double.IsFinite(dy)) liste.Add((dx, dy));
        }
        return liste;
    }

    /// <summary>Liest einen Bauplan; wirft ArgumentException mit einem verständlichen Grund, wenn er nicht passt.</summary>
    public static Bauplan Aus(JSONObjekt o)
    {
        static string Ref(JSONObjekt q, string k)
        {
            // Wie Kotlin opt(k)?.toString(): fehlt der Schlüssel, bleibt es leer; JSON-null wird zu „null“.
            if (!q.TryGetValue(k, out var v)) return "";
            var t = CadJson.JavaText(v).Trim();
            if (string.Equals(t, CadModell.MITTE, StringComparison.OrdinalIgnoreCase)) return CadModell.MITTE;
            if (string.Equals(t, CadModell.DURCH, StringComparison.OrdinalIgnoreCase)) return CadModell.DURCH;
            return t.ToUpperInvariant();
        }

        switch (CadJson.OptString(o, "typ").ToLowerInvariant())
        {
            case "drehteil":
            case "rotation":
                {
                    var stufen = CadJson.Objekte(o, "stufen").Select(s => new Stufe(Ref(s, "d"), Ref(s, "h"))).ToList();
                    if (stufen.Count == 0) throw new ArgumentException("Der Bauplan nennt keine Außenstufe.");
                    return new Drehteil(
                        stufen,
                        CadJson.Objekte(o, "bohrung_unten").Select(b => new Bohrung(Ref(b, "d"), Ref(b, "t"))).ToList(),
                        CadJson.Objekte(o, "bohrung_oben").Select(b => new Bohrung(Ref(b, "d"), Ref(b, "t"))).ToList());
                }
            case "platte":
            case "quader":
                return new Platte(Ref(o, "l"), Ref(o, "b"), Ref(o, "h"),
                    CadJson.Objekte(o, "loecher").Select(lo => new Loch(Ref(lo, "d"), Ref(lo, "x"), Ref(lo, "y"))).ToList());
            case "freiform":
            case "frei":
                return new Freiform(Ref(o, "l"), Ref(o, "b"), Ref(o, "h"), Punkte(o, "umriss"), Punkte(o, "seite"), Punkte(o, "front"));
            default:
                throw new ArgumentException($"Unbekannter Bauplan-Typ „{CadJson.OptString(o, "typ")}“.");
        }
    }
}

public sealed record AstraFrage
{
    public AstraFrage(string text, string art = "info") { Text = text; Art = art; }
    public string Text { get; init; }
    public string Art { get; init; }
}

public sealed record Verlaufseintrag
{
    public Verlaufseintrag(string rolle, string text, long zeit) { Rolle = rolle; Text = text; Zeit = zeit; }
    public string Rolle { get; init; }
    public string Text { get; init; }
    public long Zeit { get; init; }
}

/// <summary>Fester Stand eines Entwurfs: alles, was Zeichnung, Maßtabelle und Dateien bestimmt.</summary>
public sealed record CadVersion
{
    public CadVersion(int nr, long zeit, string anlass, Bauplan? bauplan, IReadOnlyList<Mass> masse, IReadOnlyList<string> annahmen)
    {
        Nr = nr; Zeit = zeit; Anlass = anlass; Bauplan = bauplan; Masse = masse; Annahmen = annahmen;
    }

    public int Nr { get; init; }
    public long Zeit { get; init; }
    public string Anlass { get; init; }
    public Bauplan? Bauplan { get; init; }
    public IReadOnlyList<Mass> Masse { get; init; }
    public IReadOnlyList<string> Annahmen { get; init; }

    public JSONObjekt Json() => new()
    {
        ["nr"] = Nr, ["zeit"] = Zeit, ["anlass"] = Anlass,
        ["bauplan"] = Bauplan?.Json(),
        ["masse"] = Masse.Select(m => (object?)m.Json()).ToList(),
        ["annahmen"] = Annahmen.ToList(),
    };

    public static CadVersion Aus(JSONObjekt o)
    {
        Bauplan? plan = null;
        if (CadJson.OptObj(o, "bauplan") is { } bp) { try { plan = Bauplan.Aus(bp); } catch (Exception) { plan = null; } }
        return new CadVersion(CadJson.OptInt(o, "nr"), CadJson.OptLong(o, "zeit"), CadJson.OptString(o, "anlass"), plan,
            CadJson.Objekte(o, "masse").Select(Mass.Aus).ToList(), CadJson.Strings(o, "annahmen"));
    }

    public bool Equals(CadVersion? other) => other is not null && Nr == other.Nr && Zeit == other.Zeit && Anlass == other.Anlass
        && Equals(Bauplan, other.Bauplan) && Masse.SequenceEqual(other.Masse) && Annahmen.SequenceEqual(other.Annahmen);

    public override int GetHashCode() => HashCode.Combine(Nr, Zeit, Anlass, Bauplan, CadJson.ListenHash(Masse), CadJson.ListenHash(Annahmen));
}

public sealed record Entwurf
{
    public Entwurf(
        string id,
        string name = "Neues Teil",
        long? erstellt = null,
        long? geaendert = null,
        IReadOnlyList<string>? fotos = null,
        Bauplan? bauplan = null,
        IReadOnlyList<Mass>? masse = null,
        string erkannt = "",
        IReadOnlyList<string>? annahmen = null,
        IReadOnlyList<AstraFrage>? fragen = null,
        string nichtAbbildbar = "",
        IReadOnlySet<string>? vergeben = null,
        IReadOnlyList<Verlaufseintrag>? verlauf = null,
        IReadOnlyList<CadVersion>? versionen = null,
        bool ausIdee = false,
        string idee = "")
    {
        Id = id;
        Name = name;
        Erstellt = erstellt ?? DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        Geaendert = geaendert ?? Erstellt;
        Fotos = fotos ?? Array.Empty<string>();
        Bauplan = bauplan;
        Masse = masse ?? Array.Empty<Mass>();
        Erkannt = erkannt;
        Annahmen = annahmen ?? Array.Empty<string>();
        Fragen = fragen ?? Array.Empty<AstraFrage>();
        NichtAbbildbar = nichtAbbildbar;
        Vergeben = vergeben ?? new HashSet<string>();
        Verlauf = verlauf ?? Array.Empty<Verlaufseintrag>();
        Versionen = versionen ?? Array.Empty<CadVersion>();
        AusIdee = ausIdee;
        Idee = idee;
    }

    public string Id { get; init; }
    public string Name { get; init; }
    public long Erstellt { get; init; }
    public long Geaendert { get; init; }
    /// <summary>Dateinamen im Fotoordner des Entwurfs, in Aufnahmereihenfolge.</summary>
    public IReadOnlyList<string> Fotos { get; init; }
    public Bauplan? Bauplan { get; init; }
    public IReadOnlyList<Mass> Masse { get; init; }
    public string Erkannt { get; init; }
    public IReadOnlyList<string> Annahmen { get; init; }
    public IReadOnlyList<AstraFrage> Fragen { get; init; }
    /// <summary>Was Astra nicht abbilden kann (organische Form o. Ä.); leer, wenn der Bauplan passt.</summary>
    public string NichtAbbildbar { get; init; }
    /// <summary>Buchstaben, die einmal vergeben waren: werden nie für ein anderes Maß wiederverwendet.</summary>
    public IReadOnlySet<string> Vergeben { get; init; }
    public IReadOnlyList<Verlaufseintrag> Verlauf { get; init; }
    public IReadOnlyList<CadVersion> Versionen { get; init; }
    /// <summary>Entwurf aus einer beschriebenen Objektidee (ohne Fotos begonnen): Werte sind festgelegt, nicht gemessen.</summary>
    public bool AusIdee { get; init; }
    public string Idee { get; init; }

    /// <summary>Wie ein von Frank eingetragener Wert heißt: „gemessen“ bei Fotos, „festgelegt“ bei Idee oder übernommenem Vorschlag.</summary>
    public string WertWort(Mass m) => AusIdee || m.Festgelegt ? "festgelegt" : "gemessen";

    /// <summary>Dieser Entwurf mit dem Stand einer Version (für Anzeige, Export und Übergabe genau dieser Version).</summary>
    public Entwurf MitVersion(CadVersion v) => this with { Bauplan = v.Bauplan, Masse = v.Masse, Annahmen = v.Annahmen };

    /// <summary>Gleicht der Arbeitsstand der letzten Version?</summary>
    public CadVersion? LetzteVersionGleich()
    {
        var v = Versionen.LastOrDefault();
        return v != null && Equals(v.Bauplan, Bauplan) && v.Masse.SequenceEqual(Masse) && v.Annahmen.SequenceEqual(Annahmen) ? v : null;
    }

    /// <summary>Sichert den Arbeitsstand als neue Version, sofern er sich von der letzten unterscheidet; liefert Entwurf und Version.</summary>
    public (Entwurf Entwurf, CadVersion Version) VersionSichern(string anlass, long? jetzt = null)
    {
        var zeit = jetzt ?? DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        if (LetzteVersionGleich() is { } gleich) return (this, gleich);
        var v = new CadVersion((Versionen.Count == 0 ? 0 : Versionen.Max(x => x.Nr)) + 1, zeit, anlass, Bauplan, Masse, Annahmen);
        return (this with { Versionen = Versionen.Append(v).ToList(), Geaendert = zeit }, v);
    }

    public Mass? Mass(string b) => Masse.FirstOrDefault(m => m.Buchstabe == b);

    public Dictionary<string, double> Werte
    {
        get
        {
            var w = new Dictionary<string, double>();
            foreach (var m in Masse) if (m.Wirksam is double x) w[m.Buchstabe] = x;
            return w;
        }
    }

    public List<string> Benutzt => Bauplan?.Buchstaben() ?? new List<string>();

    public JSONObjekt Json() => new()
    {
        ["format"] = 1, ["id"] = Id, ["name"] = Name, ["erstellt"] = Erstellt, ["geaendert"] = Geaendert,
        ["fotos"] = Fotos.ToList(),
        ["bauplan"] = Bauplan?.Json(),
        ["masse"] = Masse.Select(m => (object?)m.Json()).ToList(),
        ["erkannt"] = Erkannt,
        ["annahmen"] = Annahmen.ToList(),
        ["fragen"] = Fragen.Select(f => (object?)new JSONObjekt { ["text"] = f.Text, ["art"] = f.Art }).ToList(),
        ["nicht_abbildbar"] = NichtAbbildbar,
        ["vergeben"] = Vergeben.OrderBy(x => x, StringComparer.Ordinal).ToList(),
        ["verlauf"] = Verlauf.Select(v => (object?)new JSONObjekt { ["rolle"] = v.Rolle, ["text"] = v.Text, ["zeit"] = v.Zeit }).ToList(),
        ["versionen"] = Versionen.Select(v => (object?)v.Json()).ToList(),
        ["aus_idee"] = AusIdee, ["idee"] = Idee,
    };

    public static Entwurf Aus(JSONObjekt o)
    {
        // Wie getString("id"): ohne id kein Entwurf.
        if (!o.TryGetValue("id", out var idWert)) throw new ArgumentException("No value for id");
        Bauplan? plan = null;
        if (CadJson.OptObj(o, "bauplan") is { } bp) { try { plan = Bauplan.Aus(bp); } catch (Exception) { plan = null; } }
        return new Entwurf(
            id: CadJson.JavaText(idWert),
            name: CadJson.OptString(o, "name", "Teil"),
            erstellt: CadJson.OptLong(o, "erstellt"),
            geaendert: CadJson.OptLong(o, "geaendert"),
            fotos: CadJson.Strings(o, "fotos"),
            bauplan: plan,
            masse: CadJson.Objekte(o, "masse").Select(global::JarvisWindows.Mass.Aus).ToList(),
            erkannt: CadJson.OptString(o, "erkannt"),
            annahmen: CadJson.Strings(o, "annahmen"),
            fragen: CadJson.Objekte(o, "fragen").Select(f => new AstraFrage(CadJson.OptString(f, "text"), CadJson.OptString(f, "art", "info"))).ToList(),
            nichtAbbildbar: CadJson.OptString(o, "nicht_abbildbar"),
            vergeben: CadJson.Strings(o, "vergeben").ToHashSet(),
            verlauf: CadJson.Objekte(o, "verlauf").Select(v => new Verlaufseintrag(CadJson.OptString(v, "rolle"), CadJson.OptString(v, "text"), CadJson.OptLong(v, "zeit"))).ToList(),
            versionen: CadJson.Objekte(o, "versionen").Select(CadVersion.Aus).ToList(),
            ausIdee: CadJson.OptBool(o, "aus_idee"),
            idee: CadJson.OptString(o, "idee"));
    }

    public bool Equals(Entwurf? other) => other is not null && Id == other.Id && Name == other.Name && Erstellt == other.Erstellt
        && Geaendert == other.Geaendert && Fotos.SequenceEqual(other.Fotos) && Equals(Bauplan, other.Bauplan) && Masse.SequenceEqual(other.Masse)
        && Erkannt == other.Erkannt && Annahmen.SequenceEqual(other.Annahmen) && Fragen.SequenceEqual(other.Fragen)
        && NichtAbbildbar == other.NichtAbbildbar && Vergeben.SetEquals(other.Vergeben) && Verlauf.SequenceEqual(other.Verlauf)
        && Versionen.SequenceEqual(other.Versionen) && AusIdee == other.AusIdee && Idee == other.Idee;

    public override int GetHashCode() => HashCode.Combine(Id, Name, Erstellt, Geaendert, Bauplan, CadJson.ListenHash(Masse), Erkannt, Idee);
}

/// <summary>Die Funktionen auf oberster Ebene aus CadModell.kt.</summary>
public static class CadModell
{
    /// <summary>Verweis auf ein Maß: ein Buchstabe oder „mitte“ (nur bei Lochpositionen: mittig zwischen den Kanten).</summary>
    public const string MITTE = "mitte";
    public const string DURCH = "durch";

    /// <summary>Nächster freie Buchstabe: A … Z, danach AA, AB …; nie einer aus vergeben.</summary>
    public static string NaechsterBuchstabe(IReadOnlySet<string> vergeben)
    {
        var i = 0;
        while (true)
        {
            var b = BuchstabeNr(i);
            if (!vergeben.Contains(b)) return b;
            i++;
        }
    }

    private static string BuchstabeNr(int i) => i < 26 ? ((char)('A' + i)).ToString() : BuchstabeNr(i / 26 - 1) + (char)('A' + i % 26);

    /// <summary>mm-Zahl in deutscher Schreibweise: höchstens zwei Nachkommastellen, ohne überflüssige Nullen.</summary>
    public static string Mm(double v)
    {
        var s = CadZahl.Fest(v, 2).TrimEnd('0').TrimEnd('.');
        return (s == "-0" ? "0" : s).Replace('.', ',');
    }

    /// <summary>Liest eine mm-Eingabe („24,5“, „24.5 mm“); null bei leer oder ungültig.</summary>
    public static double? MmLesen(string text)
    {
        var t = text.Trim().ToLowerInvariant();
        if (t.EndsWith("mm", StringComparison.Ordinal)) t = t[..^2];
        t = t.Trim().Replace(',', '.');
        if (t.Length == 0) return null;
        return CadZahl.JavaDouble(t) is double d && double.IsFinite(d) ? d : null;
    }
}

/// <summary>Zahlenformat wie Javas String.format(Locale.ROOT, "%.Nf"): kürzeste Dezimaldarstellung, dann kaufmännisch gerundet.</summary>
public static class CadZahl
{
    public static string Fest(double v, int stellen)
    {
        if (double.IsNaN(v)) return "NaN";
        if (double.IsInfinity(v)) return v > 0 ? "Infinity" : "-Infinity";
        var negativ = double.IsNegative(v);
        var a = Math.Abs(v);
        string s;
        if (a < 1e27 && decimal.TryParse(a.ToString("R", CultureInfo.InvariantCulture), NumberStyles.Float, CultureInfo.InvariantCulture, out var d))
            s = Math.Round(d, stellen, MidpointRounding.AwayFromZero).ToString("F" + stellen, CultureInfo.InvariantCulture);
        else
            s = a.ToString("F" + stellen, CultureInfo.InvariantCulture);
        return negativ ? "-" + s : s;
    }

    /// <summary>Wie Kotlin toDoubleOrNull bzw. Double.valueOf: Dezimalpunkt, Exponent erlaubt, sonst null.</summary>
    public static double? JavaDouble(string s)
    {
        var t = s.Trim();
        if (t.Length == 0) return null;
        // Java erlaubt ein abschließendes d/D/f/F.
        if (t.Length > 1 && "dDfF".Contains(t[^1]) && (char.IsDigit(t[^2]) || t[^2] == '.')) t = t[..^1];
        return double.TryParse(t, NumberStyles.Float, CultureInfo.InvariantCulture, out var d) ? d : null;
    }

    /// <summary>Wie Javas Double.toString für übliche Größen („24.0“, „24.5“).</summary>
    public static string JavaText(double d)
    {
        if (double.IsNaN(d)) return "NaN";
        if (double.IsInfinity(d)) return d > 0 ? "Infinity" : "-Infinity";
        var a = Math.Abs(d);
        if (a >= 1e-3 && a < 1e7 || d == 0)
        {
            var r = d.ToString("R", CultureInfo.InvariantCulture);
            if (!r.Contains('.') && !r.Contains('E')) r += ".0";
            return double.IsNegative(d) && d == 0 ? "-0.0" : r;
        }
        // Wissenschaftlich wie Java: Mantisse mit mindestens einer Nachkommastelle, „E“ ohne Pluszeichen.
        var e = d.ToString("0.0################E0", CultureInfo.InvariantCulture);
        return e;
    }
}

/// <summary>Lesen wie org.json am Handy (optString, optLong, optBoolean …), damit Entwürfe gleich gelesen werden.</summary>
internal static class CadJson
{
    public static string JavaText(object? v) => v switch
    {
        null => "null",
        string s => s,
        bool b => b ? "true" : "false",
        long l => l.ToString(CultureInfo.InvariantCulture),
        int i => i.ToString(CultureInfo.InvariantCulture),
        double d => CadZahl.JavaText(d),
        float f => CadZahl.JavaText(f),
        JSONObjekt or System.Collections.IList => JSON.Text(v),
        _ => v.ToString() ?? "",
    };

    public static string OptString(JSONObjekt o, string k, string fallback = "") => o.TryGetValue(k, out var v) ? JavaText(v) : fallback;

    public static bool OptBool(JSONObjekt o, string k, bool fallback = false)
    {
        if (!o.TryGetValue(k, out var v)) return fallback;
        return v switch
        {
            bool b => b,
            string s when string.Equals(s, "true", StringComparison.OrdinalIgnoreCase) => true,
            string s when string.Equals(s, "false", StringComparison.OrdinalIgnoreCase) => false,
            _ => fallback,
        };
    }

    public static double OptDouble(JSONObjekt o, string k)
    {
        if (!o.TryGetValue(k, out var v)) return double.NaN;
        return v switch
        {
            long l => l,
            int i => i,
            double d => d,
            float f => f,
            string s => CadZahl.JavaDouble(s) ?? double.NaN,
            _ => double.NaN,
        };
    }

    public static long OptLong(JSONObjekt o, string k, long fallback = 0)
    {
        if (!o.TryGetValue(k, out var v)) return fallback;
        return v switch
        {
            long l => l,
            int i => i,
            double d => AlsLong(d),
            float f => AlsLong(f),
            string s => CadZahl.JavaDouble(s) is double d ? AlsLong(d) : fallback,
            _ => fallback,
        };
    }

    public static int OptInt(JSONObjekt o, string k, int fallback = 0)
    {
        if (!o.TryGetValue(k, out var v)) return fallback;
        return v switch
        {
            long l => unchecked((int)l),
            int i => i,
            double d => AlsInt(d),
            float f => AlsInt(f),
            string s => CadZahl.JavaDouble(s) is double d ? AlsInt(d) : fallback,
            _ => fallback,
        };
    }

    // Javas (long)/(int) auf double: abschneiden, NaN wird 0, außerhalb des Bereichs der Grenzwert.
    private static long AlsLong(double d) => double.IsNaN(d) ? 0 : d >= long.MaxValue ? long.MaxValue : d <= long.MinValue ? long.MinValue : (long)d;
    private static int AlsInt(double d) => double.IsNaN(d) ? 0 : d >= int.MaxValue ? int.MaxValue : d <= int.MinValue ? int.MinValue : (int)d;

    public static JSONObjekt? OptObj(JSONObjekt o, string k) => o.TryGetValue(k, out var v) ? v as JSONObjekt : null;

    public static System.Collections.IList? OptListe(JSONObjekt o, string k) => o.TryGetValue(k, out var v) ? v as System.Collections.IList : null;

    /// <summary>JSONArray.objekte(): nur die Objekte der Liste.</summary>
    public static List<JSONObjekt> Objekte(JSONObjekt o, string k) => OptListe(o, k)?.OfType<JSONObjekt>().ToList() ?? new List<JSONObjekt>();

    /// <summary>JSONArray.strings(): jeder Eintrag als Text (wie optString), leere fallen weg.</summary>
    public static List<string> Strings(JSONObjekt o, string k)
    {
        var l = OptListe(o, k);
        if (l == null) return new List<string>();
        var r = new List<string>();
        foreach (var x in l) { var s = JavaText(x); if (!string.IsNullOrWhiteSpace(s)) r.Add(s); }
        return r;
    }

    /// <summary>JSONObject.zahl(): fehlt oder null → null; Zahl → Zahl; sonst Text wie eine mm-Eingabe lesen.</summary>
    public static double? Zahl(JSONObjekt o, string k)
    {
        if (!o.TryGetValue(k, out var v) || v == null) return null;
        var d = OptDouble(o, k);
        if (double.IsFinite(d)) return d;
        return CadModell.MmLesen(OptString(o, k));
    }

    public static int ListenHash<T>(IEnumerable<T> liste)
    {
        var h = new HashCode();
        foreach (var x in liste) h.Add(x);
        return h.ToHashCode();
    }
}
