namespace JarvisWindows;

/// <summary>
/// Suche in den Erinnerungen, wie ErinnerungSuche.kt am Handy. Gleichnamige sind normal (jede Hausmüll-Abholung heißt „Mülltonne rausstellen“):
/// Beim Lesen sind mehrere Treffer eine Auskunft, nur beim Ändern muss genau eine gemeint sein. Beide Antworten nennen je Treffer Datum und id.
/// </summary>
public static class ErinnerungSuche
{
    private const int Hoechstens = 40;

    public static string Kopf(Erinnerung e) => $"{e.DatumAnzeige()}: {e.Zeile} [id {e.Id}]" + (e.Wecker ? " (Wecker)" : "")
        + (e.Ort != null && e.OrtAusgeloest > 0 ? $" (zuletzt ausgelöst {ErinnerungZeit.ZeitText(e.OrtAusgeloest)})" : "") + (e.Erledigt != 0 ? " (erledigt)" : "");

    /// <summary>Wortteil in Listenzeile, Kurzfassung oder Inhalt; das Nächste zuerst, dann ohne Termin, dann Vergangenes und Erledigtes (Jüngstes zuerst).</summary>
    public static List<Erinnerung> Treffer(IEnumerable<Erinnerung> alle, string suche, long jetzt)
    {
        var wort = suche.Trim().ToLowerInvariant();
        if (wort.Length == 0) return new List<Erinnerung>();
        var passend = alle.Where(x => x.Zeile.ToLowerInvariant().Contains(wort) || x.Kurz.ToLowerInvariant().Contains(wort) || x.Text.ToLowerInvariant().Contains(wort)).ToList();
        bool Offen(Erinnerung e) => e.Erledigt == 0 && (e.Termin() ?? long.MaxValue) >= jetzt;
        return passend.Where(Offen).OrderBy(e => e.Termin() ?? long.MaxValue)
            .Concat(passend.Where(e => !Offen(e)).OrderByDescending(e => e.Termin() ?? 0)).ToList();
    }

    public static string Keine(string suche) => $"Keine Erinnerung passt zu „{suche.Trim()}“.";

    /// <summary>Antwort beim Lesen, wenn mehrere passen.</summary>
    public static string Auswahl(string suche, List<Erinnerung> treffer) =>
        $"{treffer.Count} Erinnerungen passen zu „{suche.Trim()}“:\n" + Liste(treffer) + "\nEine davon vollständig: mit ihrer id erneut lesen.";

    /// <summary>Antwort beim Ändern, wenn mehrere passen.</summary>
    public static string Rueckfrage(string suche, List<Erinnerung> treffer) =>
        $"Nichts geändert: Mehrere Erinnerungen passen zu „{suche.Trim()}“:\n" + Liste(treffer) +
        "\nRufe das Werkzeug mit der id der gemeinten erneut auf; ist unklar, welche, frag Frank nach dem Datum.";

    /// <summary>Stehen Datum und Zeile mehrfach da, unterscheidet zusätzlich die Kurzfassung.</summary>
    private static string Liste(List<Erinnerung> treffer)
    {
        var anzahl = treffer.GroupBy(e => (e.DatumAnzeige(), e.Zeile)).ToDictionary(g => g.Key, g => g.Count());
        return string.Join("\n", treffer.Take(Hoechstens).Select(e => "- " + Kopf(e) + (anzahl[(e.DatumAnzeige(), e.Zeile)] > 1 && e.Kurz != e.Zeile ? $" — {e.Kurz}" : "")))
            + (treffer.Count > Hoechstens ? $"\n… und {treffer.Count - Hoechstens} weitere, bitte genauer suchen." : "");
    }
}
