using System.IO;
using System.Text.Json;
using UpdateZentrale.Models;
using UpdateZentrale.Services;

namespace UpdateZentrale.Providers;

/// <summary>
/// UpdateZentrale-Optimierer: thin card over the shared logic <c>Werkzeuge/updatezentrale-optimierer/optimierer.py</c>
/// (the Mac center uses the same file). Every 8 days, on exactly one computer (Power-PC, HP laptop or Mac), a session
/// audits the UpdateZentrale itself (Windows and Mac, every card and provider, the big updates like Jarvis, OpenLauncher
/// and the center itself) for logic errors, bugs and bottlenecks, and improves it at equal quality. Prüfen reads the ledger on origin/main (last run, next due date);
/// Aktualisieren claims the run atomically (push into the ledger) and starts one OpenLauncher session (newest Opus
/// from models.json, profile minimal, fast mode, effort xhigh) with the prompt from auftrag-vorlage.md.
///
/// The button's job is the claim plus the session start, and that is what the chain verifies right away: the
/// fingerprint also carries the claim, so it moves the moment the week is claimed, and a running session (here or
/// elsewhere) reads as "aktuell" -- there is nothing left to do. No staged/pending state: a pending run would be judged
/// "nicht verifiziert" after 7 days, exactly when the card is due again. The hidden logon check only reads.
/// </summary>
public sealed class UzOptimiererAktualisierer : IAktualisierer
{
    public string Art => "uzoptimierer";

    internal static string Skript => Path.Combine(Pfade.RepoWurzel, "Werkzeuge", "updatezentrale-optimierer", "optimierer.py");

    public static string Befehlsbeschreibung => "python Werkzeuge/updatezentrale-optimierer/optimierer.py starten → OpenLauncher.exe "
                                                + "--jarvis-auftrag <auftrag> --profil minimal --modus schnell --modell <neuestes Opus> --effort xhigh";

    private const string OhnePython = "Python nicht gefunden – über die UpdateZentrale oder winget installieren.";

    private static async Task<(BefehlErgebnis Lauf, JsonElement? Daten)> LaufAsync(string befehl, TimeSpan zeit, CancellationToken abbruch)
    {
        var json = Path.Combine(Path.GetTempPath(), "uzoptimierer-" + Guid.NewGuid().ToString("N") + ".json");
        try
        {
            if (JarvisVerteilungAktualisierer.Python() is not { } python) return (new BefehlErgebnis(-1, OhnePython, false), null);
            var lauf = await Kommandozeile.AusfuehrenAsync(python, "-X utf8 \"" + Skript + "\" " + befehl, zeit, Pfade.RepoWurzel, abbruch,
                                                           zusatzUmgebung: new Dictionary<string, string> { ["UZOPT_JSON"] = json });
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
        var (lauf, daten) = await LaufAsync("status", TimeSpan.FromMinutes(3), abbruch);
        protokoll.Report(lauf.Ausgabe);
        return Einordnen(daten, lauf);
    }

    public async Task<PruefErgebnis> AktualisierenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        if (!App.FensterSichtbar)
            return new PruefErgebnis(UpdateZustand.Abgebrochen, Meldung: "Im versteckten Start wird keine Sitzung gestartet.");
        // The script bounds itself to just under 10 minutes (fetch 60 s, push 90 s, three rounds).
        var (lauf, daten) = await LaufAsync(Laufart.StartBefehl, TimeSpan.FromMinutes(11), abbruch);
        protokoll.Report(lauf.Ausgabe);
        if (daten is not { } d || !d.TryGetProperty("gestartet", out var g) || g.ValueKind != JsonValueKind.Object)
        {
            var e = Einordnen(daten, lauf);
            return e.Zustand == UpdateZustand.Fehler ? e : e with { Zustand = e.Zustand == UpdateZustand.Aktuell ? UpdateZustand.Aktuell : UpdateZustand.Abgebrochen };
        }
        var text = g.TryGetProperty("text", out var t) ? t.GetString() ?? "" : "";
        if (!g.TryGetProperty("ok", out var ok) || ok.ValueKind != JsonValueKind.True)
        {
            // Not due, running elsewhere or paused: nothing was claimed. "aktuell" stays a calm card, the rest is a
            // cancelled run with the reason on the card.
            var e = Einordnen(daten, lauf);
            return e.Zustand is UpdateZustand.Aktuell or UpdateZustand.Fehler ? e : new PruefErgebnis(UpdateZustand.Abgebrochen, Meldung: text, Protokoll: lauf.Ausgabe);
        }

        var auftrag = g.GetProperty("auftrag").GetString()!;
        var modell = g.GetProperty("modell").GetString()!;
        var name = g.TryGetProperty("name", out var n) ? n.GetString() ?? "UpdateZentrale-Optimierer" : "UpdateZentrale-Optimierer";
        if (!File.Exists(OpenCodeSitzungAktualisierer.LauncherExe))
        {
            await LaufAsync("freigeben --grund \"OpenLauncher fehlt\"", TimeSpan.FromMinutes(11), CancellationToken.None);
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "OpenLauncher nicht gefunden: " + OpenCodeSitzungAktualisierer.LauncherExe);
        }

        var args = Argumente(auftrag, name, modell, g);
        protokoll.Report("OpenLauncher.exe " + args);
        var code = await OpenCodeSitzungAktualisierer.LauncherStartenAsync(args, Path.GetDirectoryName(auftrag)!, protokoll, abbruch);
        if (code is null)
            return new PruefErgebnis(UpdateZustand.Fertig, Meldung: "Der OpenLauncher hat sich nach zwei Minuten nicht zurückgemeldet – die Sitzung "
                                                                    + "läuft vermutlich. Die Karte zeigt, auf welchem Rechner sie läuft.");
        if (code != 0)
        {
            await LaufAsync("freigeben --grund \"OpenLauncher-Code " + code + "\"", TimeSpan.FromMinutes(11), CancellationToken.None);
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Der OpenLauncher konnte die Sitzung nicht starten (Code " + code + ") – Anspruch zurückgegeben.");
        }
        protokoll.Report("Sitzung gestartet, Auftrag: " + auftrag);
        return new PruefErgebnis(UpdateZustand.Fertig, InstallierteVersion: Text(daten, "eingebaut"),
            Meldung: "OpenLauncher-Sitzung gestartet (" + modell + ", minimal, Schnellmodus, Effort " + Feld(g, "effort", ErsatzEffort) + "): prüft die UpdateZentrale auf "
                     + "Fehler, Logikfehler und Flaschenhälse und verbessert sie, danach Standard-Review (zwei Agenten, höchstens 20 Befunde). "
                     + "Danach meldet sie sich als erledigt, und die Karte ist 8 Tage lang aktuell.",
            Protokoll: lauf.Ausgabe);
    }

    public async Task<string> FingerabdruckAsync(ProgrammEintrag eintrag, CancellationToken abbruch)
    {
        var (_, daten) = await LaufAsync("status --ohne-holen", TimeSpan.FromMinutes(2), abbruch);
        return Text(daten, "fingerabdruck");
    }

    internal static string Argumente(string auftrag, string name, string modell, JsonElement gestartet)
    {
        return "--jarvis-auftrag \"" + auftrag + "\" --name \"" + name.Replace("\"", "'") + "\" --profil " + Feld(gestartet, "profil", "minimal")
               + " --modus " + Feld(gestartet, "modus", "schnell") + " --modell \"" + modell + "\" --effort " + Feld(gestartet, "effort", ErsatzEffort)
               + " --ordner \"" + Pfade.RepoWurzel + "\"";
    }

    /// <summary>konfig.json decides the effort; this only counts when the script does not name one.</summary>
    private const string ErsatzEffort = "xhigh";

    private static string Feld(JsonElement gestartet, string name, string ersatz)
        => gestartet.TryGetProperty(name, out var w) ? w.GetString() ?? ersatz : ersatz;

    private static string Text(JsonElement? daten, string feld)
        => daten is { } d && d.TryGetProperty(feld, out var w) && w.ValueKind == JsonValueKind.String ? w.GetString() ?? "" : "";

    /// <summary>
    /// The card never shows an "available version" (it would be compared against the fingerprint, see
    /// UpdateKette.StagedUrteil). "Installed" is the date of the last consolidation; last and next run stand in the message.
    /// </summary>
    internal static PruefErgebnis Einordnen(JsonElement? daten, BefehlErgebnis lauf)
    {
        if (daten is not { } d || !d.TryGetProperty("zustand", out var z))
        {
            var letzte = lauf.Ausgabe.Split('\n').Select(s => s.Trim()).LastOrDefault(s => s.Length > 0) ?? "";
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "UpdateZentrale-Optimierer ohne Ergebnis: " + letzte, Protokoll: lauf.Ausgabe);
        }
        var zustand = z.GetString() switch
        {
            // Running here or on another computer, or paused after failed starts (retried by itself after the pause):
            // nothing to do, the card text says where, since when, or until when. Never "Fehler"/"Unbekannt", which count
            // as a failed check (automatic Claude handover, a stopped batch continuation).
            "aktuell" or "laeuft" or "blockiert" => UpdateZustand.Aktuell,
            "faellig" => UpdateZustand.UpdateVerfuegbar,
            "gestartet" => UpdateZustand.Fertig,
            "fehler" => UpdateZustand.Fehler,
            _ => UpdateZustand.Unbekannt
        };
        return new PruefErgebnis(zustand, Text(d, "eingebaut"), "", Text(d, "text"), lauf.Ausgabe);
    }
}
