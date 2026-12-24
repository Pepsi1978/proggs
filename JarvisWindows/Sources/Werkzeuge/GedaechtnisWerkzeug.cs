using System.Globalization;

namespace JarvisWindows;

/// <summary>Der Bereich „Langzeitgedächtnis“ per Sprache: öffnen, sortieren, Kategorie wählen, suchen, Eintrag zeigen. Ändern, einordnen und löschen bleiben bei den
/// Handy-Werkzeugen langzeitgedaechtnis_* mit ihrem Löschschutz; danach frischt sich die Ansicht selbst auf.</summary>
public static class GedaechtnisWerkzeuge
{
    private static JSONObjekt Feld(string typ, string beschreibung, params string[] werte)
    {
        var f = new JSONObjekt { ["type"] = typ, ["description"] = beschreibung };
        if (werte.Length > 0) f["enum"] = werte.ToList();
        return f;
    }

    public static readonly IReadOnlyList<LokalesWerkzeug> Alle = new[]
    {
        new LokalesWerkzeug(new WerkzeugDefinition(
            "windows_gedaechtnis_ansicht",
            "PC: zeigt Franks Langzeitgedächtnis (Cortex) hier auf dem Bildschirm: Gedächtnis-Spektrum, Kategorien, alle Einträge, ein einzelner Eintrag mit Zeitstrahl, offene Fragen, letzte Änderungen. " +
            "Nur die Ansicht; zum Beantworten einer Frage dazu langzeitgedaechtnis_suchen, zum Ändern, Einordnen oder Löschen die übrigen langzeitgedaechtnis_*-Werkzeuge. Ohne Angaben öffnet es alle Einträge, die neuesten oben. " +
            "Beispiele: „Zeig mir mein Langzeitgedächtnis“, „Sortier das Gedächtnis nach Menge“ → sortierung menge, „Zeig mir alles unter 3D-Druck“ → kategorie, „Wieder alle Einträge“ → zuruecksetzen, " +
            "„Öffne den Eintrag über Manus Katzen“ → eintrag, „Was will Cortex noch wissen?“ → reiter fragen, „Mach die Kategorien größer“ → zoom.",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["sortierung"] = Feld("string", "aktualitaet = neueste zuerst, menge = größte Kategorien zuerst, alphabet", Langzeit.Aktualitaet, Langzeit.Menge, Langzeit.Alphabet),
                    ["kategorie"] = Feld("string", "Nur diese Kategorie zeigen, auch Unterkategorie („KI/KI-Arbeitsweise“)"),
                    ["suche"] = Feld("string", "Nur Einträge, in denen alle diese Wörter vorkommen"),
                    ["eintrag"] = Feld("string", "Titel des Eintrags, der ganz geöffnet werden soll"),
                    ["reiter"] = Feld("string", "eintraege, fragen (was Cortex wissen will) oder verlauf (zuletzt geändert)", "eintraege", "fragen", "verlauf"),
                    ["zoom"] = Feld("number", "Größe der Kategorienliste, 1,0 bis 1,35"),
                    ["zuruecksetzen"] = Feld("boolean", "true = Auswahl, Suche und Sortierung zurück auf alle Einträge nach Aktualität"),
                },
            }),
            a => Haupt.Auf(() => Zeige(a))),
    };

    private static async Task<WerkzeugErgebnis> Zeige(JSONObjekt a)
    {
        var stand = LangzeitStand.Shared;
        var speicher = LangzeitSpeicher.Shared;
        string T(string k) => (a.Text(k) ?? "").Trim();
        AppSteuerung.Shared.FensterZeigen();
        AppSteuerung.Shared.Bereich = Bereich.Langzeit;
        await speicher.Auffrischen();
        if (speicher.Zeit == null) return new WerkzeugErgebnis($"Der Bereich ist offen, aber Cortex ist gerade nicht erreichbar: {speicher.Fehler ?? "keine Verbindung"}.", true);
        // Ohne Angaben alle Einträge, die neuesten oben, statt der Auswahl von vorhin; nur sortiert oder gezoomt zeigt die Liste, nicht einen offenen Eintrag.
        var gezielt = new[] { "sortierung", "kategorie", "suche", "eintrag", "reiter" }.Any(k => T(k).Length > 0) || a.Zahl("zoom") != null;
        if (a.Wahr("zuruecksetzen") == true || !gezielt) stand.Zuruecksetzen();
        else if (T("reiter").Length == 0 && T("eintrag").Length == 0) { stand.Reiter = "eintraege"; stand.Eintrag = null; }
        if (Langzeit.Sortierungen.Any(s => s.Wert == T("sortierung"))) stand.Sortierung = T("sortierung");
        if (a.Zahl("zoom") is { } z) stand.Zoom = z;
        if (T("reiter") is "eintraege" or "fragen" or "verlauf") { stand.Reiter = T("reiter"); if (stand.Reiter == "eintraege") stand.Eintrag = null; }
        if (T("kategorie").Length > 0)
        {
            if (Finde(T("kategorie"), speicher.Eintraege) is not { } pfad)
                return new WerkzeugErgebnis($"Eine Kategorie „{T("kategorie")}“ gibt es nicht. Vorhanden: {string.Join(", ", Langzeit.Teile(speicher.Eintraege, "", Langzeit.Alphabet).Select(t => t.Name))}.", true);
            stand.Reiter = "eintraege"; stand.Eintrag = null; stand.Pfad = pfad;
            if (T("suche").Length == 0) stand.Suche = "";
        }
        if (T("suche").Length > 0) { stand.Reiter = "eintraege"; stand.Eintrag = null; stand.Suche = T("suche"); if (T("kategorie").Length == 0) stand.Pfad = ""; }
        if (T("eintrag").Length > 0)
        {
            var gesucht = Langzeit.Schluessel(T("eintrag"));
            var treffer = speicher.Eintraege.Where(e => Langzeit.Schluessel(e.Titel) == gesucht || Langzeit.Schluessel(e.Anzeige) == gesucht).ToList();
            if (treffer.Count == 0) treffer = speicher.Eintraege.Where(e => Langzeit.Worte(T("eintrag")).All(w => Langzeit.Schluessel(e.Titel).Contains(w))).ToList();
            if (treffer.Count == 0) return new WerkzeugErgebnis($"Einen Eintrag mit dem Titel „{T("eintrag")}“ gibt es nicht. Nach dem Inhalt suchen: suche.", true);
            if (treffer.Count > 1) return new WerkzeugErgebnis("Mehrere Einträge passen, bitte den genauen Titel nehmen: " + string.Join("; ", treffer.Take(12).Select(e => e.Anzeige)) + ".", true);
            stand.Reiter = "eintraege"; stand.Eintrag = treffer[0].Id;
            return new WerkzeugErgebnis($"Offen am Bildschirm: „{treffer[0].Anzeige}“, angelegt {Langzeit.ZeitText(treffer[0].Angelegt)}, Inhalt vom {Langzeit.ZeitText(treffer[0].Geaendert)}.");
        }
        if (stand.Reiter == "fragen") { await speicher.PflegeLaden(); return new WerkzeugErgebnis($"Offen am Bildschirm: Fragen des Langzeitgedächtnisses, {speicher.Fragen?.Count ?? 0} offen."); }
        if (stand.Reiter == "verlauf") return new WerkzeugErgebnis("Offen am Bildschirm: was sich im Langzeitgedächtnis zuletzt geändert hat.");
        var worte = Langzeit.Worte(stand.Suche);
        var l = speicher.Eintraege.Where(e => (stand.Pfad.Length == 0 || Langzeit.Unter(e, stand.Pfad)) && Langzeit.Passt(e, worte)).ToList();
        return new WerkzeugErgebnis($"Offen am Bildschirm: Langzeitgedächtnis mit {speicher.Eintraege.Count.ToString("N0", CultureInfo.GetCultureInfo("de-DE"))} Einträgen, sortiert nach {Langzeit.Sortierungen.First(s => s.Wert == stand.Sortierung).Titel}" +
            (stand.Pfad.Length > 0 ? $", Kategorie {stand.Pfad}" : "") + (worte.Length > 0 ? $", Suche „{stand.Suche}“" : "") + (stand.Pfad.Length + worte.Length > 0 ? $": {l.Count} {(l.Count == 1 ? "Eintrag" : "Einträge")}" : "") +
            (speicher.Fehler != null ? $". Achtung, Stand {Langzeit.ZeitText(speicher.Zeit)}: Cortex ist gerade nicht erreichbar" : "") + ".");
    }

    /// <summary>Die gemeinte Kategorie: genau, als letzter Teil („KI-Arbeitsweise“) oder fast gleich („Katze“ → „Katzen“).</summary>
    private static string? Finde(string name, IEnumerable<GedaechtnisEintrag> eintraege)
    {
        var n = Langzeit.Schluessel(name);
        var alle = eintraege.SelectMany(e => e.Kategorien).SelectMany(k => new[] { k, Langzeit.Kopf(k) }).Append(Langzeit.OhneKategorie).Where(k => k.Length > 0).DistinctBy(Langzeit.Schluessel).OrderBy(k => k.Length).ToList();
        static int Gemeinsam(string a, string b) { var i = 0; while (i < a.Length && i < b.Length && a[i] == b[i]) i++; return i; }
        bool Nah(string v) => n.Length >= 4 && v.Length >= 4 && Math.Abs(n.Length - v.Length) <= 2 && Gemeinsam(n, v) >= Math.Max(4, Math.Min(n.Length, v.Length) - 1);
        return alle.FirstOrDefault(k => Langzeit.Schluessel(k) == n) ?? alle.FirstOrDefault(k => Langzeit.Schluessel(k[(k.LastIndexOf('/') + 1)..]) == n) ?? alle.FirstOrDefault(k => Nah(Langzeit.Schluessel(k)));
    }
}
