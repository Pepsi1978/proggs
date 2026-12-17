using System.IO;
using System.Text.Json;
using UpdateZentrale.Models;
using UpdateZentrale.Services;

namespace UpdateZentrale.Providers;

/// <summary>
/// KI-Modell-Updater: thin card over the shared logic <c>Werkzeuge/ki-modelle/ki_modelle.py</c> (the Mac center uses
/// the same file). Prüfen compares the models built into OpenLauncher/models.json (origin/main) with models.dev and
/// OpenRouter: a higher version of a family already in use (GPT Astra, Claude Opus, Gemini Argon, Kimi Pro …) is an
/// update. Aktualisieren claims it atomically for all computers (push into the ledger) and starts exactly one
/// OpenLauncher session (newest Opus from models.json, profile minimal, fast mode, effort high) that builds the new
/// model in everywhere -- Jarvis on the phone first -- and removes its predecessor of the same family.
///
/// Like the OpenCode session the run ends "pending": the next check confirms it once models.json on origin/main shows
/// the new model (fingerprint = hash of the watched slugs). The hidden logon check only reads (never writes the
/// ledger, never starts a session).
/// </summary>
public sealed class KiModelleAktualisierer : IAktualisierer
{
    public string Art => "kimodelle";

    internal static string Skript => Path.Combine(Pfade.RepoWurzel, "Werkzeuge", "ki-modelle", "ki_modelle.py");

    public static string Befehlsbeschreibung => "python Werkzeuge/ki-modelle/ki_modelle.py starten → OpenLauncher.exe --jarvis-auftrag <auftrag> "
                                                + "--profil minimal --modus schnell --modell <neuestes Opus> --effort high";

    private const string OhnePython = "Python nicht gefunden – über die UpdateZentrale oder winget installieren.";

    private static async Task<(BefehlErgebnis Lauf, JsonElement? Daten)> LaufAsync(string befehl, TimeSpan zeit, CancellationToken abbruch)
    {
        var json = Path.Combine(Path.GetTempPath(), "ki-modelle-" + Guid.NewGuid().ToString("N") + ".json");
        try
        {
            if (JarvisVerteilungAktualisierer.Python() is not { } python) return (new BefehlErgebnis(-1, OhnePython, false), null);
            var lauf = await Kommandozeile.AusfuehrenAsync(python, "-X utf8 \"" + Skript + "\" " + befehl, zeit, Pfade.RepoWurzel, abbruch,
                                                           zusatzUmgebung: new Dictionary<string, string> { ["KI_MODELLE_JSON"] = json });
            JsonElement? daten = null;
            if (File.Exists(json))
                using (var doc = JsonDocument.Parse(await File.ReadAllTextAsync(json, abbruch))) daten = doc.RootElement.Clone();
            return (lauf, daten);
        }
        finally
        {
            try { File.Delete(json); } catch (IOException) { }
        }
    }

    public async Task<PruefErgebnis> PruefenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        if (!File.Exists(Skript)) return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Skript fehlt: " + Skript);
        // Hidden logon check: `status` only reads; `pruefen` also books finished or stuck claims into the ledger.
        var (lauf, daten) = await LaufAsync(App.FensterSichtbar ? "pruefen" : "status", TimeSpan.FromMinutes(4), abbruch);
        protokoll.Report(lauf.Ausgabe);
        return Einordnen(daten, lauf);
    }

    public async Task<PruefErgebnis> AktualisierenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        if (!App.FensterSichtbar)
            return new PruefErgebnis(UpdateZustand.Abgebrochen, Meldung: "Im versteckten Start wird keine Sitzung gestartet.");
        var (lauf, daten) = await LaufAsync(Laufart.StartBefehl, TimeSpan.FromMinutes(9), abbruch);
        protokoll.Report(lauf.Ausgabe);
        if (daten is not { } d || !d.TryGetProperty("gestartet", out var g) || g.ValueKind != JsonValueKind.Object)
        {
            var e = Einordnen(daten, lauf);
            // Nothing to start (already current, a session runs elsewhere, blocked): no error, nothing to hand over.
            return e.Zustand == UpdateZustand.Fehler ? e : e with { Zustand = e.Zustand == UpdateZustand.Aktuell ? UpdateZustand.Aktuell : UpdateZustand.Abgebrochen };
        }
        var text = g.TryGetProperty("text", out var t) ? t.GetString() ?? "" : "";
        if (!g.GetProperty("ok").GetBoolean())
            return new PruefErgebnis(UpdateZustand.Abgebrochen, Meldung: text, Protokoll: lauf.Ausgabe);

        var auftrag = g.GetProperty("auftrag").GetString()!;
        var modell = g.GetProperty("modell").GetString()!;
        var schluessel = string.Join(",", g.GetProperty("schluessel").EnumerateArray().Select(s => s.GetString()));
        var name = g.GetProperty("name").GetString() ?? "UpdateZentrale: KI-Modelle";
        if (!File.Exists(OpenCodeSitzungAktualisierer.LauncherExe))
        {
            await LaufAsync("freigeben --schluessel " + schluessel + " --grund \"OpenLauncher fehlt\"", TimeSpan.FromMinutes(2), CancellationToken.None);
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "OpenLauncher nicht gefunden: " + OpenCodeSitzungAktualisierer.LauncherExe);
        }

        var args = Argumente(auftrag, name, modell, g);
        protokoll.Report("OpenLauncher.exe " + args);
        var code = await OpenCodeSitzungAktualisierer.LauncherStartenAsync(args, Path.GetDirectoryName(auftrag)!, protokoll, abbruch);
        if (code is null)
            return new PruefErgebnis(UpdateZustand.Fertig, Meldung: "Der OpenLauncher hat sich nach zwei Minuten nicht zurückgemeldet – die Sitzung "
                                                                    + "läuft vermutlich. Die Karte bestätigt das Update, sobald models.json das neue Modell zeigt.",
                                     ErstNachNeustart: true);
        if (code != 0)
        {
            await LaufAsync("freigeben --schluessel " + schluessel + " --grund \"OpenLauncher-Code " + code + "\"", TimeSpan.FromMinutes(2), CancellationToken.None);
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Der OpenLauncher konnte die Sitzung nicht starten (Code " + code + ") – Anspruch zurückgegeben.");
        }
        protokoll.Report("Sitzung gestartet, Auftrag: " + auftrag);
        return new PruefErgebnis(UpdateZustand.Fertig, InstallierteVersion: Text(daten, "eingebaut"),
            Meldung: "OpenLauncher-Sitzung gestartet (" + modell + ", minimal, Schnellmodus, high): " + text.Replace("Beansprucht: ", "")
                     + " wird überall eingebaut, Jarvis auf dem Handy zuerst. Die Karte bestätigt es, sobald models.json das neue Modell zeigt.",
            Protokoll: lauf.Ausgabe, ErstNachNeustart: true);
    }

    public async Task<string> FingerabdruckAsync(ProgrammEintrag eintrag, CancellationToken abbruch)
    {
        var (_, daten) = await LaufAsync("fingerabdruck", TimeSpan.FromMinutes(1), abbruch);
        return Text(daten, "fingerabdruck");
    }

    internal static string Argumente(string auftrag, string name, string modell, JsonElement gestartet)
    {
        string Feld(string n, string ersatz) => gestartet.TryGetProperty(n, out var w) ? w.GetString() ?? ersatz : ersatz;
        return "--jarvis-auftrag \"" + auftrag + "\" --name \"" + name.Replace("\"", "'") + "\" --profil " + Feld("profil", "minimal")
               + " --modus " + Feld("modus", "schnell") + " --modell \"" + modell + "\" --effort " + Feld("effort", "high")
               + " --ordner \"" + Pfade.RepoWurzel + "\"";
    }

    private static string Text(JsonElement? daten, string feld)
        => daten is { } d && d.TryGetProperty(feld, out var w) && w.ValueKind == JsonValueKind.String ? w.GetString() ?? "" : "";

    /// <summary>
    /// The card never shows an "available version": a pending run is confirmed by the fingerprint alone, and a version
    /// text here would be compared against that hash (UpdateKette.StagedUrteil). The new models stand in the message.
    /// </summary>
    internal static PruefErgebnis Einordnen(JsonElement? daten, BefehlErgebnis lauf)
    {
        if (daten is not { } d || !d.TryGetProperty("zustand", out var z))
        {
            var letzte = lauf.Ausgabe.Split('\n').Select(s => s.Trim()).LastOrDefault(s => s.Length > 0) ?? "";
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "KI-Modelle ohne Ergebnis: " + letzte, Protokoll: lauf.Ausgabe);
        }
        var zustand = z.GetString() switch
        {
            "aktuell" => UpdateZustand.Aktuell,
            "neu" => UpdateZustand.UpdateVerfuegbar,
            "gestartet" => UpdateZustand.Fertig,
            // A session runs (here or on another computer) or a model waits/is blocked: something newer exists, the
            // reason is on the card; Aktualisieren then only reports it and starts nothing.
            "laeuft" or "blockiert" => UpdateZustand.UpdateVerfuegbar,
            "fehler" => UpdateZustand.Fehler,
            _ => UpdateZustand.Unbekannt
        };
        return new PruefErgebnis(zustand, Text(d, "eingebaut"), "", Text(d, "text"), lauf.Ausgabe, OhneEinbau: OhneEinbauLesen(d));
    }

    private static IReadOnlyList<OhneEinbau> OhneEinbauLesen(JsonElement daten)
    {
        var ergebnis = new List<OhneEinbau>();
        if (!daten.TryGetProperty("nichtUebernommen", out var liste) || liste.ValueKind != JsonValueKind.Array) return ergebnis;
        foreach (var e in liste.EnumerateArray())
        {
            if (!DateTimeOffset.TryParse(Text(e, "zeit"), System.Globalization.CultureInfo.InvariantCulture,
                                         System.Globalization.DateTimeStyles.None, out var zeit)) continue;
            var status = Text(e, "status");
            var was = status switch { "spaeter" => "noch nicht nutzbar", "uebersprungen" => "übersprungen", _ => "Fehler" };
            ergebnis.Add(new OhneEinbau(zeit, Text(e, "name") + ": " + was + " – " + Text(e, "grund"), was == "Fehler"));
        }
        return ergebnis;
    }
}
