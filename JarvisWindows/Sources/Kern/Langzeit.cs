using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>Ein Eintrag des Langzeitgedächtnisses aus dem Zwischenspeicher. Geaendert = letzte inhaltliche Änderung (Kategorien zählen nicht), Fassung = technischer Stand.</summary>
public sealed class GedaechtnisEintrag
{
    private static readonly Regex AppKennung = new(@"\s*·\s*EntropieReductor:\w+\s*·\s*\S+\s*$", RegexOptions.Compiled);

    public required string Id { get; init; }
    public required string Titel { get; init; }
    public required IReadOnlyList<string> Kategorien { get; init; }
    public required DateTime Angelegt { get; init; }
    public required DateTime Geaendert { get; init; }
    public required string Fassung { get; init; }
    public required int Aenderungen { get; init; }
    public required string Text { get; init; }
    private string? heu;
    /// <summary>Alles Durchsuchbare in Kleinbuchstaben.</summary>
    public string Heu => heu ??= Langzeit.Schluessel(Titel + " " + string.Join(" ", Kategorien) + " " + Text);
    /// <summary>Ohne die technische Kennung, die Entropie Reductor an seine Einträge hängt.</summary>
    public string Anzeige => AnzeigeTitel(Titel);
    public static string AnzeigeTitel(string titel) { var t = AppKennung.Replace(titel, ""); return t.Length == 0 ? titel : t; }

    public static GedaechtnisEintrag? Aus(JSONObjekt j)
    {
        if (j.Text("id") is not { Length: > 0 } id) return null;
        var angelegt = Cortex.Zeit(j.Text("angelegt")) ?? DateTime.MinValue;
        return new GedaechtnisEintrag
        {
            Id = id, Titel = j.Text("titel") ?? "", Kategorien = j.Texte("kategorien"), Angelegt = angelegt, Geaendert = Cortex.Zeit(j.Text("geaendert")) ?? angelegt,
            Fassung = j.Text("fassung") ?? "", Aenderungen = (int)(j.Ganz("aenderungen") ?? 0), Text = j.Text("text") ?? "",
        };
    }
}

/// <summary>Eine Kategorie im Spektrum: Pfad ist der volle Name („KI/KI-Arbeitsweise“), Name der letzte Teil.</summary>
public sealed record SpektrumTeil(string Pfad, string Name, int Anzahl, DateTime Neueste);

/// <summary>Zählen, Ordnen und Filtern für das Gedächtnis-Spektrum; auf allen Plattformen dieselben Regeln.</summary>
public static class Langzeit
{
    public const string OhneKategorie = "Ohne Kategorie";
    public const string Aktualitaet = "aktualitaet", Menge = "menge", Alphabet = "alphabet";
    public static readonly (string Wert, string Titel)[] Sortierungen = { (Aktualitaet, "Aktualität"), (Menge, "Menge"), (Alphabet, "Alphabet") };
    private static readonly CompareInfo Deutsch = CultureInfo.GetCultureInfo("de-DE").CompareInfo;

    public static string Schluessel(string s) => string.Join(' ', s.Normalize(NormalizationForm.FormC).ToLowerInvariant().Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
    public static string Kopf(string kategorie) { var i = kategorie.IndexOf('/'); return (i < 0 ? kategorie : kategorie[..i]).Trim(); }
    public static string Name(string pfad) { var n = pfad[(pfad.LastIndexOf('/') + 1)..].Trim(); return n.Length == 0 ? pfad : char.ToUpper(n[0], CultureInfo.GetCultureInfo("de-DE")) + n[1..]; }

    /// <summary>Steht der Eintrag unter diesem Pfad, genau oder in einer Unterkategorie?</summary>
    public static bool Unter(GedaechtnisEintrag e, string pfad)
    {
        var p = Schluessel(pfad);
        if (e.Kategorien.Count == 0) return p == Schluessel(OhneKategorie);
        return e.Kategorien.Any(k => { var s = Schluessel(k); return s == p || s.StartsWith(p + "/", StringComparison.Ordinal); });
    }

    /// <summary>Alle Kategorien unter [pfad] (leer = die Hauptteile), jeder Eintrag je Kategorie einmal, in der gewünschten Reihenfolge.</summary>
    public static List<SpektrumTeil> Teile(IEnumerable<GedaechtnisEintrag> eintraege, string pfad, string sortierung)
    {
        var p = Schluessel(pfad);
        var zahl = new Dictionary<string, (string Pfad, int Anzahl, DateTime Neueste)>();
        foreach (var e in eintraege)
        {
            var ziele = new Dictionary<string, string>();
            if (e.Kategorien.Count == 0) { if (p.Length == 0) ziele[Schluessel(OhneKategorie)] = OhneKategorie; }
            else
                foreach (var k in e.Kategorien)
                {
                    if (p.Length == 0) { var kopf = Kopf(k); if (kopf.Length > 0) ziele.TryAdd(Schluessel(kopf), kopf); continue; }
                    if (!Schluessel(k).StartsWith(p + "/", StringComparison.Ordinal)) continue;
                    var teile = k.Split('/');
                    var tiefe = pfad.Split('/').Length;
                    if (teile.Length <= tiefe || teile[tiefe].Trim().Length == 0) continue;
                    var voll = string.Join("/", teile.Take(tiefe + 1).Select(t => t.Trim()));
                    ziele.TryAdd(Schluessel(voll), voll);
                }
            foreach (var (s, name) in ziele)
                zahl[s] = zahl.TryGetValue(s, out var z) ? (z.Pfad, z.Anzahl + 1, e.Geaendert > z.Neueste ? e.Geaendert : z.Neueste) : (name, 1, e.Geaendert);
        }
        var alle = zahl.Values.Select(z => new SpektrumTeil(z.Pfad, Name(z.Pfad), z.Anzahl, z.Neueste)).ToList();
        int NachName(SpektrumTeil a, SpektrumTeil b) => Deutsch.Compare(a.Name, b.Name, CompareOptions.IgnoreCase);
        alle.Sort((a, b) => sortierung switch
        {
            Menge => a.Anzahl != b.Anzahl ? b.Anzahl.CompareTo(a.Anzahl) : NachName(a, b),
            Alphabet => NachName(a, b),
            _ => a.Neueste != b.Neueste ? b.Neueste.CompareTo(a.Neueste) : NachName(a, b),
        });
        return alle;
    }

    /// <summary>Alle Wörter müssen in Titel, Kategorien oder Text vorkommen.</summary>
    public static bool Passt(GedaechtnisEintrag e, string[] worte) => worte.All(w => e.Heu.Contains(w, StringComparison.Ordinal));
    public static string[] Worte(string suche) => Schluessel(suche).Split(' ', StringSplitOptions.RemoveEmptyEntries);

    /// <summary>„heute, 10:43“, sonst „23.12.2026, 11:40“.</summary>
    public static string ZeitText(DateTime? z) => z is not { } t || t == DateTime.MinValue ? "unbekannt" : t.Date == DateTime.Today ? $"heute, {t:HH:mm}" : t.Date == DateTime.Today.AddDays(-1) ? $"gestern, {t:HH:mm}" : t.ToString("dd.MM.yyyy, HH:mm");
}

/// <summary>Der ganze Bestand des Langzeitgedächtnisses als Kopie auf der Platte: Der Bereich ist sofort da, aufgefrischt wird im Hintergrund.
/// Ohne Änderung antwortet der Server auf die Marke in Millisekunden. Nur auf dem Hauptfaden ändern.</summary>
public sealed class LangzeitSpeicher : Beobachtbar
{
    public static LangzeitSpeicher Shared { get; } = new();
    private static string Datei => Path.Combine(Pfade.Unterstuetzung, "langzeitgedaechtnis.json");

    private string marke = "";
    private Task? lauf;
    private bool nochmal, gelesen;
    private int sichtbar;
    private System.Windows.Threading.DispatcherTimer? takt;

    private IReadOnlyList<GedaechtnisEintrag> _eintraege = Array.Empty<GedaechtnisEintrag>();
    /// <summary>Die neuesten zuerst.</summary>
    public IReadOnlyList<GedaechtnisEintrag> Eintraege { get => _eintraege; private set => Setze(ref _eintraege, value); }
    private DateTime? _zeit;
    /// <summary>Wann der Server diesen Stand zuletzt bestätigt hat; null = noch nie etwas geladen.</summary>
    public DateTime? Zeit { get => _zeit; private set => Setze(ref _zeit, value); }
    private string? _fehler;
    /// <summary>Warum die letzte Auffrischung scheiterte; null = der gezeigte Stand ist aktuell.</summary>
    public string? Fehler { get => _fehler; private set => Setze(ref _fehler, value); }

    private IReadOnlyList<Cortex.Frage>? _fragen;
    public IReadOnlyList<Cortex.Frage>? Fragen { get => _fragen; private set => Setze(ref _fragen, value); }
    private IReadOnlyList<Cortex.Aenderung>? _verlauf;
    public IReadOnlyList<Cortex.Aenderung>? Verlauf { get => _verlauf; private set => Setze(ref _verlauf, value); }
    private Cortex.Pflegestand? _pflege;
    public Cortex.Pflegestand? Pflege { get => _pflege; private set => Setze(ref _pflege, value); }
    private string? _pflegeFehler;
    public string? PflegeFehler { get => _pflegeFehler; private set => Setze(ref _pflegeFehler, value); }

    public GedaechtnisEintrag? Finde(string id) => Eintraege.FirstOrDefault(e => e.Id == id);

    /// <summary>Beim Programmstart: die Kopie lesen und einige Sekunden später im Hintergrund auffrischen, nie während eines Sprachgesprächs.</summary>
    public void Hochfahren() => Ui.Starte(async () =>
    {
        await Task.Delay(TimeSpan.FromSeconds(12));
        await Lesen();
        while (SprachSchleife.Shared.Zustand != SprachZustand.Aus) await Task.Delay(TimeSpan.FromSeconds(20));
        await Auffrischen();
        await PflegeLaden();
    });

    private async Task Lesen()
    {
        if (gelesen) return;
        gelesen = true;
        var (m, z, liste) = await Task.Run(() =>
        {
            try
            {
                if (File.Exists(Datei) && JSON.Objekt(File.ReadAllBytes(Datei)) is { } j)
                    return (j.Text("marke") ?? "", Cortex.Zeit(j.Text("zeit")), Baue(j.Objekte("eintraege")));
            }
            catch (Exception ex) { Log("gedaechtnis", "Kopie des Langzeitgedächtnisses nicht lesbar", wo: "Cortex", ergebnis: ex.Message); }
            return ("", (DateTime?)null, new List<GedaechtnisEintrag>());
        });
        if (Zeit != null || z == null) return;                 // der Server war schneller, oder es gibt keine Kopie
        marke = m;
        Eintraege = liste;
        Zeit = z;
    }

    /// <summary>Unveränderte Einträge behalten ihr Objekt: Die Liste baut dann nur neu, was sich geändert hat, und bleibt an ihrer Stelle stehen.</summary>
    private static List<GedaechtnisEintrag> Baue(IEnumerable<JSONObjekt> roh, IReadOnlyList<GedaechtnisEintrag>? bisher = null)
    {
        var alt = (bisher ?? Array.Empty<GedaechtnisEintrag>()).ToDictionary(e => e.Id);
        return roh.Select(GedaechtnisEintrag.Aus).OfType<GedaechtnisEintrag>().DistinctBy(e => e.Id)
            .Select(e => alt.TryGetValue(e.Id, out var a) && a.Fassung == e.Fassung && a.Geaendert == e.Geaendert && a.Aenderungen == e.Aenderungen && a.Text == e.Text && a.Kategorien.SequenceEqual(e.Kategorien) ? a : e)
            .OrderByDescending(e => e.Geaendert).ToList();
    }

    /// <summary>Fragt den Server nach Neuem. Läuft schon ein Abruf, folgt danach noch einer: Nach einer eigenen Änderung zählt nur ein Stand, der sie kennt.</summary>
    public Task Auffrischen()
    {
        if (lauf is { IsCompleted: false }) { nochmal = true; return lauf; }
        return lauf = Laufen();
    }

    private async Task Laufen()
    {
        await Lesen();
        do
        {
            nochmal = false;
            try
            {
                var (neu, roh) = await Cortex.Bestand(marke);
                if (roh != null)
                {
                    var jetzt = DateTime.UtcNow;
                    var bisher = Eintraege;
                    var liste = await Task.Run(() =>
                    {
                        var l = Baue(roh, bisher);
                        try
                        {
                            var temp = Datei + ".neu";
                            File.WriteAllBytes(temp, JSON.Daten(new JSONObjekt { ["marke"] = neu, ["zeit"] = jetzt.ToString("yyyy-MM-ddTHH:mm:ssZ"), ["eintraege"] = roh }));
                            File.Move(temp, Datei, true);
                        }
                        catch (Exception ex) { Log("gedaechtnis", "Kopie des Langzeitgedächtnisses nicht gespeichert", wo: "Cortex", ergebnis: ex.Message); }
                        return l;
                    });
                    marke = neu;
                    Eintraege = liste;
                }
                Zeit = DateTime.Now;
                Fehler = null;
            }
            catch (Exception ex) { Fehler = ex.Message; }
        } while (nochmal);
    }

    /// <summary>Fragen, Verlauf und Pflegestand; bleibt bei einem Fehler beim letzten Stand.</summary>
    public async Task PflegeLaden()
    {
        try
        {
            var (f, v, p) = (Cortex.Fragen(), Cortex.Verlauf(), Cortex.Pflege());
            await Task.WhenAll(f, v, p);
            Fragen = f.Result; Verlauf = v.Result; Pflege = p.Result;
            PflegeFehler = null;
        }
        catch (Exception ex) { PflegeFehler = ex.Message; }
    }

    public void FrageWeg(string id) => Fragen = Fragen?.Where(f => f.Id != id).ToList();

    /// <summary>Ein Handy-Werkzeug hat ins Langzeitgedächtnis geschrieben: gleich nachziehen, solange der Bereich offen ist sonst beim Öffnen.</summary>
    public void NachHandyAenderung() => Haupt.Post(() => { if (sichtbar > 0) Ui.Starte(async () => { await Auffrischen(); await PflegeLaden(); }); });

    /// <summary>Der Bereich ist offen: sofort und dann alle 15 Sekunden nachfragen (ohne Neues antwortet der Server mit „gleich“). Während eines Sprachgesprächs ruht das.</summary>
    public void Geoeffnet()
    {
        if (++sichtbar > 1) return;
        Ui.Starte(async () => { await Auffrischen(); await PflegeLaden(); });
        takt ??= new System.Windows.Threading.DispatcherTimer(TimeSpan.FromSeconds(15), System.Windows.Threading.DispatcherPriority.Background,
            (_, _) => { if (SprachSchleife.Shared.Zustand == SprachZustand.Aus && HauptFenster.Aktuell is { IsVisible: true, WindowState: not System.Windows.WindowState.Minimized }) Ui.Starte(Auffrischen); }, Haupt.D!);
        takt.Start();
    }

    public void Geschlossen() { if (--sichtbar <= 0) { sichtbar = 0; takt?.Stop(); } }
}

/// <summary>Was der Bereich „Langzeitgedächtnis“ gerade zeigt. Liegt außerhalb der Ansicht, damit ein Wechsel Hell/Dunkel nichts verliert und Jarvis es per Sprache stellen kann.</summary>
public sealed class LangzeitStand : Beobachtbar
{
    public static LangzeitStand Shared { get; } = new();
    public const double ZoomMin = 1.0, ZoomMax = 1.35;

    private string _reiter = "eintraege";
    /// <summary>eintraege, fragen oder verlauf.</summary>
    public string Reiter { get => _reiter; set => Setze(ref _reiter, value); }
    private string _sortierung = Langzeit.Aktualitaet;
    public string Sortierung { get => _sortierung; set => Setze(ref _sortierung, value); }
    private string _pfad = "";
    /// <summary>Gewählte Kategorie („KI“ oder „KI/KI-Arbeitsweise“), leer = alle.</summary>
    public string Pfad { get => _pfad; set => Setze(ref _pfad, value); }
    private string _suche = "";
    public string Suche { get => _suche; set => Setze(ref _suche, value); }
    private string? _eintrag;
    /// <summary>Kennung des geöffneten Eintrags.</summary>
    public string? Eintrag { get => _eintrag; set => Setze(ref _eintrag, value); }
    private double _zoom = 1.0;
    public double Zoom { get => _zoom; set => Setze(ref _zoom, Math.Round(Math.Clamp(value, ZoomMin, ZoomMax), 2)); }

    private string _meldung = "";
    /// <summary>Ergebnis einer Änderung, deren Eintrag nicht mehr offen ist (gelöscht oder schon verlassen); steht über dem Inhalt.</summary>
    public string Meldung { get => _meldung; set => Setze(ref _meldung, value); }

    /// <summary>Jedes Öffnen beginnt bei allen Einträgen nach Aktualität. Entwürfe bleiben.</summary>
    public void Zuruecksetzen() { Reiter = "eintraege"; Sortierung = Langzeit.Aktualitaet; Pfad = ""; Suche = ""; Eintrag = null; Meldung = ""; }

    /// <summary>Angefangene Änderungen je Eintrag, solange Jarvis läuft. Grundlage = Fassung, auf der der Entwurf beruht, Vorlage = ihr Text.</summary>
    public sealed record Entwurf(string Titel, string Text, string Grundlage, string Vorlage);
    public Dictionary<string, Entwurf> Entwuerfe { get; } = new();
}
