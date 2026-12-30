using System.Globalization;

namespace JarvisWindows;

/// <summary>Einstellungen von Jarvis am PC per Sprache lesen und ändern (Gegenstück zum EinstellungsKatalog der Handy-App).
/// Zugangsschlüssel, Passwörter und Server-Adressen gehören bewusst nicht hinein. Läuft auf dem Hauptfaden.</summary>
public static class WinEinstellungsKatalog
{
    /// <param name="Setzen">null = ok, sonst Fehlermeldung.</param>
    public sealed record Eintrag(string Kennung, string Bereich, string Titel, string Beschreibung, string Werte, Func<string> Lesen, Func<string, string?> Setzen);

    public static bool? Wahr(string s) => s.ToLowerInvariant() switch
    {
        "true" or "an" or "ein" or "ja" or "1" or "on" => true,
        "false" or "aus" or "nein" or "0" or "off" => false,
        _ => null,
    };

    private static Eintrag Stillezeit(string kennung, string titel, string beschreibung, Func<double> lies, Action<double> setze)
        => new(kennung, "Sprache", titel, beschreibung, "1 bis 15 Sekunden, auch mit Komma, z. B. 2,5", () => Einstellungen.StilleText(lies()), v =>
        {
            if (Einstellungen.StilleAus(v) is not { } s) return "Erlaubt: 1 bis 15 Sekunden, auch mit Komma";
            setze(s);
            return null;
        });

    private static string AnAus(bool b) => b ? "an" : "aus";

    private static string? Schalte(string v, Action<bool> setze)
    {
        if (Wahr(v) is not { } b) return "an oder aus";
        setze(b);
        return null;
    }

    public static IReadOnlyList<Eintrag> Alle
    {
        get
        {
            var e = Einstellungen.Shared;
            var v = VorleseEinstellungen.Shared;
            var d = DesignStand.Shared;
            var tk = TranskriptionsEinstellungen.Shared;
            return new List<Eintrag>
            {
                new("modell", "Jarvis' Kopf", "Modell", "Welches Modell am PC denkt.", string.Join(" | ", ModellWahl.Alle.Select(m => m.Id)), () => e.Modell, w =>
                {
                    if (ModellWahl.Alle.FirstOrDefault(m => m.Id == w || m.Name.Equals(w, StringComparison.OrdinalIgnoreCase)) is not { } m) return "Unbekanntes Modell";
                    e.Modell = m.Id;
                    return null;
                }),
                new("denkstufe", "Jarvis' Kopf", "Denkstufe", "Wie gründlich das Modell nachdenkt.", "low | medium | high | xhigh | max", () => e.Effort, w =>
                {
                    if (!new[] { "low", "medium", "high", "xhigh", "max" }.Contains(w)) return "Erlaubt: low, medium, high, xhigh, max";
                    e.Effort = w;
                    return null;
                }),
                new("sprach_denkstufe", "Jarvis' Kopf", "Denkstufe beim Sprechen", "Wie gründlich das Modell bei gesprochenen Fragen nachdenkt; niedriger heißt schnellere Antwort.", "low | medium | high | xhigh | max", () => e.SprachEffort, w =>
                {
                    if (!new[] { "low", "medium", "high", "xhigh", "max" }.Contains(w)) return "Erlaubt: low, medium, high, xhigh, max";
                    e.SprachEffort = w;
                    return null;
                }),
                new("schrittlimit", "Jarvis' Kopf", "Schrittlimit", "Werkzeugschritte je Anfrage, 0 = unbegrenzt.", "0–200", () => e.SchrittLimit.ToString(), w =>
                {
                    if (!int.TryParse(w, out var n) || n is < 0 or > 200) return "Zahl 0–200";
                    e.SchrittLimit = n;
                    return null;
                }),
                new("helfer_automatik", "Eigene Tools", "Helfer selbst bauen lassen", "Aus = Pause: Jarvis beauftragt keine neuen Helfer, vorhandene laufen weiter.", "an | aus", () => AnAus(e.HelferAutomatik), w => Schalte(w, b => e.HelferAutomatik = b)),
                new("recherche_modell", "Eigene Tools", "Recherche-Modell", "Modell für gründliche Recherchen beim Helferbau; keine kleinen Modelle.", string.Join(" | ", ModellWahl.FuerRecherche.Select(m => m.Id)), () => e.RechercheModell, w =>
                {
                    if (ModellWahl.FuerRecherche.FirstOrDefault(m => m.Id == w || m.Name.Equals(w, StringComparison.OrdinalIgnoreCase)) is not { } m) return "Für Recherchen nicht wählbar";
                    e.RechercheModell = m.Id;
                    return null;
                }),
                new("recherche_effort", "Eigene Tools", "Recherche-Effort", "Wie gründlich die Recherche-Agenten denken.", "medium | high | xhigh | max", () => e.RechercheEffort, w =>
                {
                    if (!new[] { "medium", "high", "xhigh", "max" }.Contains(w)) return "Erlaubt: medium, high, xhigh, max";
                    e.RechercheEffort = w;
                    return null;
                }),
                new("lernen", "Jarvis' Kopf", "Lernen am PC", "Neue Angaben aus ruhenden PC-Gesprächen ins gemeinsame Gedächtnis.", "an | aus", () => AnAus(e.LernenAn), w => Schalte(w, b => e.LernenAn = b)),
                new("cortex_an", "Langzeitgedächtnis", "Bei jeder Frage mitsuchen", "Bei jeder Frage nebenher in Franks Vektordatenbank Cortex (Second Brain) nach Passendem suchen.", "an | aus", () => AnAus(e.CortexAn), w => Schalte(w, b => e.CortexAn = b)),
                new("cortex_lernen", "Langzeitgedächtnis", "Aus Gesprächen merken", "Was dauerhaft über Frank gilt, landet nach einem Gespräch von selbst in Cortex; Überholtes wird ersetzt.", "an | aus", () => AnAus(e.CortexLernen), w => Schalte(w, b => e.CortexLernen = b)),
                new("cortex_technik", "Langzeitgedächtnis", "Programmierwissen einbeziehen", "Auch Programmier-Almanache und Best Practices aus Cortex.", "an | aus", () => AnAus(e.CortexTechnik), w => Schalte(w, b => e.CortexTechnik = b)),
                new("cortex_strenge", "Langzeitgedächtnis", "Wie genau es passen muss", "streng = nur klare Treffer, grosszuegig = auch entfernt Verwandtes.", "streng | normal | grosszuegig", () => e.CortexStrenge, w =>
                {
                    foreach (var (wert, name) in Cortex.Strengen)
                        if (string.Equals(w, wert, StringComparison.OrdinalIgnoreCase) || string.Equals(w, name, StringComparison.OrdinalIgnoreCase)) { e.CortexStrenge = wert; return null; }
                    return "Erlaubt: streng, normal, grosszuegig";
                }),
                new("cortex_anzahl", "Langzeitgedächtnis", "Einträge je Frage", "So viele Einträge aus Cortex fließen höchstens ein.", "1–30", () => e.CortexAnzahl.ToString(), w =>
                {
                    if (!int.TryParse(w, out var n) || n is < 1 or > 30) return "Zahl 1–30";
                    e.CortexAnzahl = n;
                    return null;
                }),
                new("cortex_warten", "Langzeitgedächtnis", "Höchste Wartezeit", "So viele Millisekunden wartet eine Antwort höchstens auf die Suche in Cortex.", "300–5000", () => e.CortexWarten.ToString(), w =>
                {
                    if (!int.TryParse(w, out var n) || n is < 300 or > 5000) return "Zahl 300–5000 (Millisekunden)";
                    e.CortexWarten = n;
                    return null;
                }),
                new("vorlesen", "Stimme", "Antworten vorlesen", "Im Sprachgespräch die Antworten vorlesen.", "an | aus", () => AnAus(e.Vorlesen), w => Schalte(w, b => e.Vorlesen = b)),
                new("vorlese_anbieter", "Stimme", "Vorlese-Anbieter", "Wer vorliest.", string.Join(" | ", VorleseAnbieter.AllCases.Select(a => a.RawValue)), () => v.Anbieter.RawValue, w =>
                {
                    foreach (var a in VorleseAnbieter.AllCases)
                        if (a.RawValue == w || a.Titel.Contains(w, StringComparison.OrdinalIgnoreCase)) { v.Anbieter = a; return null; }
                    return "Unbekannter Anbieter";
                }),
                new("tempo", "Stimme", "Sprechtempo", "Tempo des gewählten Vorlese-Anbieters.", $"{VorleseEinstellungen.TempoMin.ToString(CultureInfo.InvariantCulture)}–{VorleseEinstellungen.TempoMax.ToString(CultureInfo.InvariantCulture)}",
                    () => v.Tempo(v.Anbieter).ToString("0.00", CultureInfo.InvariantCulture), w =>
                {
                    if (!double.TryParse(w.Replace(',', '.'), NumberStyles.Float, CultureInfo.InvariantCulture, out var x) || x < VorleseEinstellungen.TempoMin || x > VorleseEinstellungen.TempoMax) return "Zahl außerhalb des Bereichs";
                    v.SetzeTempo(x, fuer: v.Anbieter);
                    return null;
                }),
                new("stimme", "Stimme", "Stimme", "Stimme des gewählten Vorlese-Anbieters.", string.Join(" | ", v.StimmenListe(v.Anbieter).Take(40).Select(s => s.Id)), () => v.Stimme(v.Anbieter), w =>
                {
                    if (v.StimmenListe(v.Anbieter).FirstOrDefault(s => s.Id == w || s.Name.Contains(w, StringComparison.OrdinalIgnoreCase)) is not { } s) return "Unbekannte Stimme";
                    v.SetzeStimme(s.Id, fuer: v.Anbieter);
                    return null;
                }),
                new("weckwort_an", "Sprache", "Weckwort", "Auf das Weckwort lauschen.", "an | aus", () => AnAus(e.WeckwortAn), w => Schalte(w, b =>
                {
                    e.WeckwortAn = b;
                    if (b) Weckwort.Shared.Starten(); else Weckwort.Shared.Stoppen();
                })),
                Stillezeit("weckwort_stille_app", "Stillezeit in der App", "Nach so viel Stille seit Franks letztem Wort schließt das Mikrofon, wenn das Gespräch bei Jarvis vorn begann und er noch vorn ist, per Weckwort, Strg+Alt+J oder Live-Knopf. Sagt Frank nur „die Stillezeit“, ist diese gemeint.", () => e.StilleInAppSek, s => e.StilleInAppSek = s),
                Stillezeit("weckwort_stille_aussen", "Stillezeit außerhalb der App", "Nach so viel Stille seit Franks letztem Wort schließt das Mikrofon in allen anderen Fällen (Gespräch im Hintergrund begonnen, Jarvis nicht mehr vorn oder Bildschirm gesperrt), per Weckwort, Strg+Alt+J oder Live-Knopf.", () => e.StilleAussenSek, s => e.StilleAussenSek = s),
                new("weckwort", "Sprache", "Weckwort-Phrase", "z. B. „Hey Jarvis“ oder „Okay Computer“.", "Text", () => e.Weckwort, w =>
                {
                    if (w.Length == 0) return "Leer geht nicht";
                    e.Weckwort = w;
                    Weckwort.Shared.Stoppen();
                    if (e.WeckwortAn) Weckwort.Shared.Starten();
                    return null;
                }),
                new("transkription", "Sprache", "Transkription", "Welche Spracherkennung das Diktat nutzt.", "parakeet | groq | windows", () => e.Transkription, w =>
                {
                    var t = w.ToLowerInvariant();
                    if (!new[] { "windows", "groq", "parakeet" }.Contains(t)) return "Erlaubt: parakeet, groq, windows";
                    e.Transkription = t;
                    return null;
                }),
                new("parakeet_woerterbuch_an", "Sprache", "Parakeet-Wörterbuch", "Eigene Begriffe bei der Offline-Transkription mit Parakeet bevorzugen.", "an | aus", () => AnAus(tk.ParakeetWoerterbuchAn), w => Schalte(w, b => tk.ParakeetWoerterbuchAn = b)),
                new("parakeet_begriffe", "Sprache", "Parakeet-Begriffe", "Begriffe des Parakeet-Wörterbuchs. Ersetzt die ganze Liste.", "Begriffe durch Komma oder Zeilenumbruch getrennt, höchstens 100", () => tk.ParakeetWoerterbuch, w =>
                {
                    tk.ParakeetWoerterbuch = w;
                    return null;
                }),
                new("tastenkuerzel", "Sprache", "Globale Tastenkürzel", "Strg+Alt+J sprechen, Strg+Alt+K Fenster.", "an | aus", () => AnAus(e.GlobalesKuerzel), w => Schalte(w, b =>
                {
                    e.GlobalesKuerzel = b;
                    if (b) AppSteuerung.Shared.KuerzelRegistrieren(); else AppSteuerung.Shared.KuerzelAbmelden();
                })),
                new("zentrale_reihenfolge", "Zentrale & Bereiche", "Reihenfolge der Zentrale", "Reihenfolge der Karten in der Zentrale (per Drag & Drop oder hier); „zuruecksetzen“ stellt die Werks-Reihenfolge her.",
                    string.Join(", ", BereicheEinstellungen.ZentraleKarten.Select(k => k.Id)) + " (mit Komma) oder zuruecksetzen",
                    () => string.Join(", ", ZentraleAnsicht.Reihenfolge(BereicheEinstellungen.ZentraleKarten.Select(k => k.Id))), w =>
                {
                    if (w.Trim().ToLowerInvariant() is "zuruecksetzen" or "zurücksetzen" or "werk") { e.ZentraleReihenfolge = ""; return null; }
                    var ids = w.Split(',', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries).Select(x => x.ToLowerInvariant()).ToList();
                    var fremd = ids.Where(x => BereicheEinstellungen.ZentraleKarten.All(k => k.Id != x)).ToList();
                    if (fremd.Count > 0) return "Unbekannte Karte: " + string.Join(", ", fremd) + ". Erlaubt: " + string.Join(", ", BereicheEinstellungen.ZentraleKarten.Select(k => k.Id));
                    e.ZentraleReihenfolge = string.Join(",", ids.Distinct());
                    return null;
                }),
                new("zentrale_ausgeblendet", "Zentrale & Bereiche", "Ausgeblendete Karten der Zentrale", "Diese Karten erscheinen nicht in der Zentrale; leer bzw. „keine“ zeigt alle.",
                    string.Join(", ", BereicheEinstellungen.ZentraleKarten.Select(k => k.Id)) + " (mit Komma) oder keine", () => e.ZentraleAusgeblendet.Length == 0 ? "keine" : e.ZentraleAusgeblendet, w =>
                {
                    var ids = w.Trim().ToLowerInvariant() is "keine" or "" ? new List<string>() : w.Split(',', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries).Select(x => x.ToLowerInvariant()).ToList();
                    var fremd = ids.Where(x => BereicheEinstellungen.ZentraleKarten.All(k => k.Id != x)).ToList();
                    if (fremd.Count > 0) return "Unbekannte Karte: " + string.Join(", ", fremd);
                    e.ZentraleAusgeblendet = string.Join(",", ids.Distinct());
                    return null;
                }),
                new("listen_abgleich", "Zentrale & Bereiche", "Listen mit Handy und Tablet abgleichen", "Die Listen (eigener Reiter) gleichen sich mit Handy und Tablet ab; aus = nur die Kopie am Laptop.", "an | aus",
                    () => AnAus(e.ListenAbgleichAn), w => Schalte(w, b => { e.ListenAbgleichAn = b; ListenSpeicher.Shared.JetztAbgleichen(); })),
                new("biomarker_zeitraum", "Zentrale & Bereiche", "Biomarker-Zeitraum", "Vergleich und Verlauf im Biomarker-Bereich in Tagen.", "7 | 30 | 90", () => e.BiomarkerTage.ToString(), w =>
                {
                    if (!int.TryParse(w.Trim(), out var t) || t is not (7 or 30 or 90)) return "Erlaubt: 7, 30 oder 90";
                    e.BiomarkerTage = t;
                    Ui.Starte(() => BioDaten.Shared.Laden(tage: t));
                    return null;
                }),
                new("biomarker_beim_start", "Zentrale & Bereiche", "Biomarker beim Öffnen der Zentrale lesen", "Liest die Biomarker vom Handy, wenn die Zentrale aufgeht (höchstens alle fünf Minuten, nie direkt bei den Quellen).", "an | aus",
                    () => AnAus(e.BiomarkerBeimStart), w => Schalte(w, b => e.BiomarkerBeimStart = b)),
                new("solar_beim_start", "Zentrale & Bereiche", "Solarbatterie beim Start lesen", "Liest die Solarbatterie einmal je App-Start, sobald die Zentrale aufgeht.", "an | aus",
                    () => AnAus(e.SolarBeimStart), w => Schalte(w, b => e.SolarBeimStart = b)),
                new("solar_takt", "Zentrale & Bereiche", "Solarbatterie regelmäßig lesen", "Zusätzlich alle so vielen Minuten, solange Jarvis läuft; 0 = nur beim Start und per Knopf.", "0 | 5 | 15 | 30 | 60", () => e.SolarTaktMinuten.ToString(), w =>
                {
                    if (!int.TryParse(w.Trim(), out var m) || m is not (0 or 5 or 15 or 30 or 60)) return "Erlaubt: 0, 5, 15, 30 oder 60";
                    e.SolarTaktMinuten = m;
                    return null;
                }),
                new("meldung_fehler_an", "Benachrichtigungen", "Fehlerbenachrichtigungen", "Mitteilung, wenn in Jarvis hier am PC ein Fehler auftritt. Aus = keine Mitteilung; Logbuch und Aktivität erfassen Fehler weiter.", "an | aus",
                    () => AnAus(FehlerMelder.An), w => Schalte(w, b => FehlerMelder.An = b)),
                new("darstellung", "Darstellung", "Darstellung", "Hell, dunkel oder automatisch nach Sonnenauf- und -untergang in Berlin.", "hell | automatik | dunkel", () => d.Modus.ToString().ToLowerInvariant(), w =>
                {
                    switch (w.ToLowerInvariant())
                    {
                        case "hell": d.Modus = DesignModus.Hell; return null;
                        case "automatik": d.Modus = DesignModus.Automatik; return null;
                        case "dunkel": d.Modus = DesignModus.Dunkel; return null;
                        default: return "hell, automatik oder dunkel";
                    }
                }),
                new("antwort_design", "UI", "Antwortdesign",
                    "Klassisch zeigt Antworten im Chat als Text wie bisher. Dynamisch (Google A2UI) baut nach jeder längeren Antwort, getippt wie gesprochen, eine eigene Oberfläche mit farbigen Karten, großen Kennzahlen, Fortschrittsbalken und -ringen, Kreis- und Verlaufsdiagrammen, Tabellen, Bildern und Vergleichen; der vollständige Text bleibt aufklappbar. Die Sprachausgabe bleibt in beiden Designs gleich. Umschalten wirkt sofort, auch auf alte Antworten mit Layout.",
                    "klassisch | dynamisch", () => e.AntwortDesign, w =>
                {
                    var t = w.Trim().ToLowerInvariant();
                    if (new[] { "dynamisch", "dynamisch (google a2ui)", "a2ui", "google a2ui", "dynamisches design" }.Contains(t)) { e.AntwortDesign = "dynamisch"; return null; }
                    if (new[] { "klassisch", "klassisches design", "text", "jarvis klassisch" }.Contains(t)) { e.AntwortDesign = "klassisch"; return null; }
                    return "klassisch oder dynamisch";
                }),
                // Bewusst nicht per Werkzeug änderbar: sonst könnte das Modell eine ausgeschaltete Sperre selbst aufheben.
                new("vollzugriff", "PC", "Vollzugriff", "Jarvis darf am PC alles ohne Rückfrage.", "nur lesen", () => AnAus(e.Vollzugriff), _ => "Den Vollzugriff schaltet nur Frank selbst um (Einstellungen → Windows & Rechte)."),
            };
        }
    }
}

public static partial class WinWerkzeuge
{
    public static readonly IReadOnlyList<LokalesWerkzeug> Weitere = new[]
    {
        new LokalesWerkzeug(new WerkzeugDefinition(
            "windows_einstellungen",
            "Auch die Darstellung (Kennung darstellung: hell, automatik, dunkel) und das Antwortdesign (Kennung antwort_design, Bereich UI: klassisch oder dynamisch nach Google A2UI). Jarvis am PC: eigene Einstellungen lesen (aktion lesen, optional bereich) oder ändern (aktion aendern mit kennung und wert): Modell, Denkstufe, Schrittlimit, Lernen, Vorlesen, Tempo, Stimme, Weckwort, Transkription, Parakeet-Wörterbuch, Tastenkürzel, Zentrale (Reihenfolge, ausgeblendete Karten), Listen-Abgleich, Biomarker (Zeitraum, beim Start), Solarbatterie (beim Start, Takt), Vollzugriff. Für die Einstellungen des Handys bleibt das Werkzeug einstellungen.",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["aktion"] = new JSONObjekt { ["type"] = "string", ["enum"] = new List<string> { "lesen", "aendern" } },
                    ["bereich"] = new JSONObjekt { ["type"] = "string", ["description"] = "optional: nur dieser Bereich" },
                    ["kennung"] = new JSONObjekt { ["type"] = "string" },
                    ["wert"] = new JSONObjekt { ["type"] = "string" },
                },
                ["required"] = new List<string> { "aktion" },
            }),
            a => Task.FromResult(Haupt.Wert(() =>
            {
                var katalog = WinEinstellungsKatalog.Alle;
                if (a.Text("aktion") == "aendern")
                {
                    var k = a.Text("kennung") ?? "";
                    if (katalog.FirstOrDefault(x => x.Kennung == k) is not { } e) return new WerkzeugErgebnis($"Unbekannte Kennung {k}", Fehler: true);
                    if (e.Setzen((a.Text("wert") ?? "").Trim()) is { } f) return new WerkzeugErgebnis($"{e.Titel}: {f}. Mögliche Werte: {e.Werte}", Fehler: true);
                    return new WerkzeugErgebnis($"{e.Titel} steht jetzt auf {e.Lesen()}.");
                }
                var b = (a.Text("bereich") ?? "").ToLowerInvariant();
                return new WerkzeugErgebnis(string.Join("\n", katalog.Where(x => b.Length == 0 || x.Bereich.ToLowerInvariant().Contains(b))
                    .Select(x => $"{x.Kennung} [{x.Bereich}] {x.Titel} = {x.Lesen()}{(x.Beschreibung.Length == 0 ? "" : " – " + x.Beschreibung)} (Werte: {x.Werte})")));
            }))),
        new LokalesWerkzeug(new WerkzeugDefinition(
            "windows_funktionen_lesen",
            "Jarvis am PC: Übersicht, was die PC-Version kann, dazu die Reiter der Handy-App, die Zusammenarbeit mit dem CLI und die Regeln für ChatGPT Live (nur bei Bedarf, z. B. „Kannst du am PC …?“). Für die vollständigen Funktionen des Handys funktionen_lesen.",
            new JSONObjekt { ["type"] = "object", ["properties"] = new JSONObjekt() }),
            _ => Task.FromResult(new WerkzeugErgebnis(Pfade.Mitgeliefert("funktionen") + "\n\n" + Pfade.Mitgeliefert("jarvis-wissen")))),
    };

    public static IEnumerable<LokalesWerkzeug> AlleLokal => Alle.Concat(Weitere).Concat(WinDialoge.Werkzeuge).Concat(RepoWerkzeuge.Alle).Concat(AgentenKanal.Werkzeuge).Concat(HelferWerkzeuge.Alle).Concat(GedaechtnisWerkzeuge.Alle).Concat(ToolsWerkzeuge.Alle).Concat(FehlerUebergabe.Werkzeuge).Concat(SunoWerkzeuge.Alle).Concat(NadelSuche.Alle).Concat(CadWerkzeuge.Alle);
}
