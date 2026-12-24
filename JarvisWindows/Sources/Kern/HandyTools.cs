using System.Text.RegularExpressions;

namespace JarvisWindows;

public enum VeraenderungStand { Aktuell, Offen, Erledigt }
public sealed record Veraenderung(string Id, string Titel, string Seit, string ErledigtAm, string Beschreibung, VeraenderungStand Stand);
public sealed record EntscheidungEintrag(string Id, string Satz, string Reiter, string Datum, string Begruendung, bool Sicher = true);

public sealed record MentalSatz(string Id, string Text, int Wiederholungen, string Reiter);
public sealed record MentalReiter(string Id, string Name);

/// <summary>Ein Atemmuster vom Handy (Tools → Atemübungen), Zeiten in Zehntelsekunden. Sätze: je Zeile einer, sie wechseln sich von Zug zu Zug ab.</summary>
public sealed record AtemProfil(string Id, string Name, int Ein, int Halt1, int Aus, int Halt2, int Zyklen, uint Farbe, bool Vorlesen, bool Geraeusch, bool Intro, bool Outro, bool SaetzeAn,
    string SatzEin, string SatzAus, string SatzHalt1, string SatzHalt2)
{
    public double Dauer => (Ein + Halt1 + Aus + Halt2) * (double)Zyklen / 10;
    public static string Sekunden(int z) => z % 10 == 0 ? $"{z / 10}" : $"{z / 10},{z % 10}";
    public static string DauerText(double s) { var g = (int)Math.Round(s); return g >= 3600 ? $"{g / 3600}:{g / 60 % 60:00}:{g % 60:00}" : $"{g / 60}:{g % 60:00}"; }
    public string Muster => $"{Sekunden(Ein)} s ein" + (Halt1 > 0 ? $" · {Sekunden(Halt1)} s halten" : "") + $" · {Sekunden(Aus)} s aus" + (Halt2 > 0 ? $" · {Sekunden(Halt2)} s halten" : "");

    public List<string> Saetze(AtemPhase p)
        => (p switch { AtemPhase.Ein => SatzEin, AtemPhase.HaltOben => Halt1 > 0 ? SatzHalt1 : "", AtemPhase.Aus => SatzAus, AtemPhase.HaltUnten => Halt2 > 0 ? SatzHalt2 : "", _ => "" })
            .Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries).ToList();

    public static AtemProfil Lies(JSONObjekt o) => new(HandyTools.Kennung(o, "id"), o.Text("name") ?? "", (int)(o.Ganz("ein") ?? 40), (int)(o.Ganz("halt1") ?? 0), (int)(o.Ganz("aus") ?? 60), (int)(o.Ganz("halt2") ?? 0),
        Math.Max(1, (int)(o.Ganz("zyklen") ?? 10)), unchecked((uint)(o.Ganz("farbe") ?? 0xFF3DDC97L)), o.Wahr("vorlesen") ?? true, o.Wahr("geraeusch") ?? true, o.Wahr("intro") ?? true, o.Wahr("outro") ?? true, o.Wahr("saetzeAn") ?? false,
        o.Text("satzEin") ?? "", o.Text("satzAus") ?? "", o.Text("satzHalt1") ?? "", o.Text("satzHalt2") ?? "");
}

/// <summary>Die Tools des Handys am PC (Veränderungen, Entscheidungen, Atemprofile, mentale Sätze). Maßgeblich ist der Bestand am Handy: Gelesen und geändert wird über dieselben
/// Werkzeuge, die auch die Sprache nutzt; der PC hält nur den zuletzt gelesenen Stand im Speicher.</summary>
public sealed class HandyTools : Beobachtbar
{
    public static HandyTools Shared { get; } = new();

    public IReadOnlyList<Veraenderung>? Veraenderungen { get; private set; }
    public IReadOnlyList<string> Reiter { get; private set; } = Array.Empty<string>();
    public IReadOnlyList<EntscheidungEintrag>? Entscheidungen { get; private set; }
    public IReadOnlyList<AtemProfil>? Profile { get; private set; }
    public IReadOnlyList<MentalReiter> MentalReiter { get; private set; } = Array.Empty<MentalReiter>();
    /// <summary>Alle mentalen Sätze in ihrer Reihenfolge; Reiter = Kennung.</summary>
    public IReadOnlyList<MentalSatz>? Saetze { get; private set; }
    // Dieselben Einstellungen wie am Handy (mentalitaet_*).
    public int MentalPause { get; private set; } = 5;
    public int MentalLautstaerke { get; private set; } = 50;
    public bool MentalSleep { get; private set; }
    public int MentalSleepMinuten { get; private set; } = 30;
    public string Fehler { get; private set; } = "";
    public bool Arbeitet { get; private set; }
    /// <summary>Ergebnis der letzten Änderung in einem Satz, für die offene Seite.</summary>
    public string Meldung { get; private set; } = "";
    public bool MeldungGut { get; private set; }
    /// <summary>Meldet sich nach jeder Änderung am Stand; die offene Seite baut sich dann neu.</summary>
    public int Stand { get; private set; }
    private void Neu() { Stand++; Melde(nameof(Stand)); }
    public void MeldungWeg() { Meldung = ""; }

    // MARK: Lesen

    public Task VeraenderungenLaden() => Haupt.Auf(async () =>
    {
        if (await Lies("veraenderungen_lesen", new JSONObjekt { ["erledigte"] = true }) is { } t)
        {
            if (VeraenderungenAus(t) is { } l) Veraenderungen = l; else Fehler = "Das Handy hat die Veränderungen in unbekannter Form geliefert.";
        }
        Neu();
    });

    public Task EntscheidungenLaden() => Haupt.Auf(async () =>
    {
        if (await Lies("entscheidungen_lesen", new JSONObjekt()) is { } t)
        {
            if (EntscheidungenAus(t) is { } l) { Reiter = l.Reiter; Entscheidungen = l.Liste; } else Fehler = "Das Handy hat die Entscheidungen in unbekannter Form geliefert.";
        }
        Neu();
    });

    /// <summary>Atemprofile und mentale Sätze vollständig, über das Rechner-Werkzeug des Handys.</summary>
    public Task RechnerDatenLaden() => Haupt.Auf(async () =>
    {
        var (e, struktur, _) = await McpKlient.Shared.RufeMitStruktur("rechner_tools", new JSONObjekt(), 30);
        if (struktur?.Obj("mentalitaet") is { } m && struktur.Liste("atem") != null)
        {
            Fehler = "";
            Profile = struktur.Objekte("atem").Select(AtemProfil.Lies).Where(p => p.Name.Length > 0 && p.Ein > 0 && p.Aus > 0).ToList();
            MentalReiter = m.Objekte("reiter").Select(r => new MentalReiter(Kennung(r, "id"), r.Text("name") ?? "")).ToList();
            Saetze = m.Objekte("saetze").Select(x => new MentalSatz(Kennung(x, "id"), x.Text("text") ?? "", (int)(x.Ganz("wiederholungen") ?? 1), Kennung(x, "reiter"))).ToList();
            // Eine gerade hier verstellte Zahl ist neuer als die Antwort des Handys.
            if (wartend.Count == 0)
            {
                MentalPause = (int)(m.Ganz("pause_sekunden") ?? 5); MentalLautstaerke = (int)(m.Ganz("lautstaerke") ?? 50);
                MentalSleep = m.Wahr("sleep_timer") ?? false; MentalSleepMinuten = (int)(m.Ganz("sleep_minuten") ?? 30);
                MentalSpieler.Shared.LautstaerkeAnwenden();
            }
        }
        else Fehler = !e.Fehler || e.Text.Contains("rechner_tools gibt es nicht") ? "Jarvis am Handy ist dafür noch zu alt. Bitte dort aktualisieren." : "Das Handy ist gerade nicht erreichbar.";
        Neu();
    });

    /// <summary>Kennungen kommen als Zahl oder Text; große Zahlen dürfen nicht über double laufen.</summary>
    public static string Kennung(JSONObjekt o, string k) => o.TryGetValue(k, out var v) ? Convert.ToString(v, System.Globalization.CultureInfo.InvariantCulture) ?? "" : "";

    private readonly Dictionary<string, string> wartend = new();
    private CancellationTokenSource? wartUhr;

    /// <summary>Verstellt eine Mentalität-Einstellung: hier sofort, am Handy nach kurzer Ruhe in einem Aufruf.</summary>
    public void MentalStellen(int? pause = null, int? lautstaerke = null, bool? sleep = null, int? minuten = null)
    {
        if (pause is { } p) wartend["mentalitaet_pause_sekunden"] = (MentalPause = Math.Clamp(p, 3, 30)).ToString();
        if (lautstaerke is { } l) { wartend["mentalitaet_lautstaerke"] = (MentalLautstaerke = Math.Clamp(l, 0, 100)).ToString(); MentalSpieler.Shared.LautstaerkeAnwenden(); }
        if (sleep is { } s) wartend["mentalitaet_sleep_timer"] = (MentalSleep = s) ? "an" : "aus";
        if (minuten is { } m) wartend["mentalitaet_sleep_minuten"] = (MentalSleepMinuten = Math.Clamp(m, 1, 120)).ToString();
        Neu();
        wartUhr?.Cancel();
        var c = wartUhr = new CancellationTokenSource();
        Ui.Starte(async () =>
        {
            try { await Task.Delay(700, c.Token); } catch (OperationCanceledException) { return; }
            var jetzt = wartend.ToDictionary(x => x.Key, x => x.Value);
            var r = await McpKlient.Shared.Rufe("einstellungen", new JSONObjekt { ["aktion"] = "aendern", ["aenderungen"] = jetzt.Select(x => $"{x.Key}={x.Value}").ToList() }, 30);
            foreach (var x in jetzt) if (wartend.GetValueOrDefault(x.Key) == x.Value) wartend.Remove(x.Key);
            if (r.Fehler) { Fehler = "Die Einstellung gilt hier, am Handy ist sie noch nicht angekommen."; Neu(); }
        });
    }

    private async Task<string?> Lies(string werkzeug, JSONObjekt args)
    {
        var r = await McpKlient.Shared.Rufe(werkzeug, args, 30);
        if (r.Fehler) { Fehler = "Das Handy ist gerade nicht erreichbar."; return null; }
        Fehler = "";
        return OhneAnhang(r.Text);
    }

    // MARK: Ändern

    /// <summary>Führt eine Änderung am Handy aus und lädt danach neu. Was Frank hier klickt, ist sein Ja: Fragt der Löschschutz des Handys zurück,
    /// geht sein Code nach der Mindestpause mit denselben Angaben mit.</summary>
    public Task<bool> Aendere(string werkzeug, JSONObjekt args, Func<Task> danach, string? erfolg = null) => Haupt.Auf(async () =>
    {
        if (Arbeitet) return false;
        Arbeitet = true; Meldung = ""; Neu();
        var gut = false;
        try
        {
            var r = await McpKlient.Shared.Rufe(werkzeug, args, 60);
            if (LoeschCode(r.Text) is { } code)
            {
                await Task.Delay(4500);
                r = await McpKlient.Shared.Rufe(werkzeug, new JSONObjekt(args) { ["loeschen_bestaetigt"] = code }, 60);
            }
            var text = OhneAnhang(r.Text);
            gut = !r.Fehler && !text.StartsWith("RÜCKFRAGE", StringComparison.Ordinal) && !text.StartsWith("Nichts", StringComparison.OrdinalIgnoreCase);
            Meldung = gut && erfolg != null ? erfolg : FuerFrank(text);
            MeldungGut = gut;
        }
        finally { Arbeitet = false; }
        await danach();
        return gut;
    });

    // MARK: Texte des Handys lesen (ohne Oberfläche, einzeln prüfbar)

    private static readonly string[] Anhaenge =
    {
        "\n\n(Falls in diesem Gespräch", "\n\nGESAMTBILD FEHLT", "\n\nVORGANG FERTIG", "\n\nINZWISCHEN FERTIG", "\n\nNEU IN FRANKS APPS", "\n\nFRANKS REGELN (", "\n\nFRANKS ZIELE (",
        "\n\nWAS JARVIS ÜBER FRANK WEISS (", "\n\nFRANKS PROGRAMMIERREGELN (", "\n\nFRANKS ANTWORT-STIL (", "\n\nFRANKS ENTSCHEIDUNGEN (", "\n\nSYMBIOSE CHATGPT LIVE",
    };

    /// <summary>Das Handy hängt an Ergebnisse Hinweise für Modelle an; in der Oberfläche und in Franks Texten haben sie nichts zu suchen.</summary>
    public static string OhneAnhang(string t)
    {
        var bis = t.Length;
        foreach (var a in Anhaenge) { var i = t.IndexOf(a, StringComparison.Ordinal); if (i >= 0 && i < bis) bis = i; }
        return t[..bis].Trim();
    }

    public static string? LoeschCode(string t)
        => t.StartsWith("RÜCKFRAGE NÖTIG", StringComparison.Ordinal) && Regex.Match(t, "loeschen_bestaetigt:? \"([A-Z0-9]{6})\"") is { Success: true } m ? m.Groups[1].Value : null;

    /// <summary>Anweisungen an ein Modell („Sag Frank …“) und Kennungen weglassen.</summary>
    public static string FuerFrank(string t)
        => Regex.Replace(Regex.Replace(t, @"\s?(Bestätige (es )?Frank|Sag Frank|Nenne Frank|Frag Frank|Lies Frank|BESTÄTIGE)[\s\S]*$", ""), @"\s?\[(satz_)?id \d+[^\]]*\]", "").Trim();

    private static readonly Regex VZeile = new(@"^- (.+?) \(seit (\d\d\.\d\d\.\d{4})(?:, erledigt (\d\d\.\d\d\.\d{4}))?\)(?:: ([\s\S]*?))? \[id (\d+)\]\s*$", RegexOptions.Multiline);

    public static List<Veraenderung>? VeraenderungenAus(string t)
    {
        t = t.Replace("\r", "");
        var o = t.IndexOf("\n\nOFFEN (", StringComparison.Ordinal);
        var e = o < 0 ? -1 : t.IndexOf("\n\nERLEDIGT:", o, StringComparison.Ordinal);
        if (!t.StartsWith("AKTUELL", StringComparison.Ordinal) || o < 0 || e < 0) return null;
        IEnumerable<Veraenderung> Teil(string s, VeraenderungStand stand) => VZeile.Matches(s)
            .Select(m => new Veraenderung(m.Groups[5].Value, m.Groups[1].Value, m.Groups[2].Value, m.Groups[3].Value, m.Groups[4].Value.Trim(), stand));
        var l = Teil(t[..o], VeraenderungStand.Aktuell).Concat(Teil(t[o..e], VeraenderungStand.Offen)).Concat(Teil(t[e..], VeraenderungStand.Erledigt)).ToList();
        // Lieber nichts zeigen als etwas verschlucken: Jede Kennung muss einem Eintrag gehören.
        return l.Count == Regex.Matches(t, @" \[id \d+\]\s*$", RegexOptions.Multiline).Count ? l : null;
    }

    // Ende eines Entscheidungssatzes samt Angaben; danach folgt die Begründung bis zum nächsten Eintrag.
    private static readonly Regex EMarke = new(@"“ \[id (\d+), Reiter „([^\n]*?)“, ([^\]\n]*)\] — ");
    private const string EAnfang = "- „", EGrund = "Begründung: ", EOhne = "ohne Begründung";

    /// <summary>Satz und Begründung dürfen beide über viele Zeilen gehen. Wo der nächste Eintrag beginnt, ist nur dann nicht sicher, wenn eine Begründung selbst Zeilen mit „- „…“ enthält:
    /// Diese Einträge sind dann nicht `Sicher` und lassen sich hier nur ansehen, damit nie Text des einen beim anderen gespeichert wird.</summary>
    public static (List<string> Reiter, List<EntscheidungEintrag> Liste)? EntscheidungenAus(string t)
    {
        t = t.Replace("\r", "");
        var kopf = t.Split('\n')[0];
        var ab = kopf.IndexOf("Reiter: „", StringComparison.Ordinal);
        if (ab < 0) return null;
        var reiter = Regex.Matches(kopf[ab..], @"„(.*?)“(?=, „|\.|$)").Select(m => m.Groups[1].Value).ToList();
        var marken = EMarke.Matches(t).ToList();
        var liste = new List<EntscheidungEintrag>();
        var pos = kopf.Length;                                  // Ende des vorigen Eintrags, soweit es feststeht
        for (var i = 0; i < marken.Count; i++)
        {
            var m = marken[i];
            var anfaenge = new List<int>();
            for (var x = t.IndexOf("\n" + EAnfang, pos, m.Index - pos, StringComparison.Ordinal); x >= 0; x = x + 1 < m.Index ? t.IndexOf("\n" + EAnfang, x + 1, m.Index - x - 1, StringComparison.Ordinal) : -1) anfaenge.Add(x);
            if (anfaenge.Count == 0) return null;
            // Nach der Kopfzeile und nach „ohne Begründung“ beginnt der Eintrag sofort; nach einer Begründung am ehesten bei der letzten passenden Zeile.
            var fest = anfaenge[0] == pos;
            var anfang = fest ? pos : anfaenge[^1];
            var sicher = fest || anfaenge.Count == 1;
            if (i > 0)
            {
                var grund = t[(marken[i - 1].Index + marken[i - 1].Length)..anfang].Trim();
                liste[^1] = liste[^1] with { Begruendung = grund.StartsWith(EGrund, StringComparison.Ordinal) ? grund[EGrund.Length..] : "", Sicher = liste[^1].Sicher && sicher };
            }
            var satz = t[(anfang + 1 + EAnfang.Length)..m.Index];
            liste.Add(new EntscheidungEintrag(m.Groups[1].Value, satz == "(noch ohne Satz)" ? "" : satz, m.Groups[2].Value, m.Groups[3].Value, "", sicher));
            pos = m.Index + m.Length;
            if (string.CompareOrdinal(t, pos, EOhne, 0, EOhne.Length) == 0) pos += EOhne.Length; else pos = Math.Min(t.Length, pos + EGrund.Length);
        }
        if (marken.Count > 0)
        {
            var rest = t[(marken[^1].Index + marken[^1].Length)..].Trim();
            liste[^1] = liste[^1] with { Begruendung = rest.StartsWith(EGrund, StringComparison.Ordinal) ? rest[EGrund.Length..] : "" };
        }
        return (reiter, liste);
    }
}

/// <summary>Was im Bereich „Tools“ gerade offen ist; "" = Übersicht.</summary>
public sealed class ToolsStand : Beobachtbar
{
    public const string VeraenderungenTool = "veraenderungen", EntscheidungenTool = "entscheidungen", AtemTool = "atemuebungen", MentalTool = "mentalitaet";
    public static ToolsStand Shared { get; } = new();
    private string _tool = "";
    public string Tool { get => _tool; set => Setze(ref _tool, value); }
    /// <summary>Zählt hoch, wenn Jarvis ein Tool öffnet: Auch die schon offene Seite beginnt dann oben, statt eine alte Auswahl zu zeigen.</summary>
    public int Frisch { get; private set; }
    public void Oeffne(string tool) { Tool = tool; Frisch++; Melde(nameof(Frisch)); }
}
