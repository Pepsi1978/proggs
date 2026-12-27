using System.IO;
using System.Text.Json;
using UpdateZentrale.Models;
using UpdateZentrale.Services;

namespace UpdateZentrale.Providers;

/// <summary>
/// macOS-UpdateZentrale-Portierer: thin card over the shared logic <c>Werkzeuge/updatezentrale-portierer/portierer.py</c>,
/// direction mac-nach-windows (the Mac center runs the same script as windows-nach-mac). Prüfen counts the commits since
/// the last sync that changed only <c>UpdaterZentrale-macOS/</c> (not built in lockstep, no port marker); Aktualisieren
/// claims the direction atomically (push into the ledger, base commit recorded) and starts one OpenLauncher session
/// (newest Opus from models.json, profile minimal, fast mode, effort high) that ports every portable new function to the
/// Windows center and finishes with the standard review (two agents, at most 20 findings).
///
/// Same card semantics as <see cref="UzOptimiererAktualisierer"/>: the fingerprint carries the claim, a running session
/// reads as "aktuell", the hidden logon check only reads.
/// </summary>
public sealed class UzPortiererAktualisierer : IAktualisierer
{
    public string Art => "uzportierer";

    internal const string Richtung = "mac-nach-windows";

    internal static string Skript => Path.Combine(Pfade.RepoWurzel, "Werkzeuge", "updatezentrale-portierer", "portierer.py");

    public static string Befehlsbeschreibung => "python Werkzeuge/updatezentrale-portierer/portierer.py starten --richtung " + Richtung
                                                + " → OpenLauncher.exe --jarvis-auftrag <auftrag> --profil minimal --modus schnell --modell <neuestes Opus> --effort high";

    private const string OhnePython = "Python nicht gefunden – über die UpdateZentrale oder winget installieren.";

    private static async Task<(BefehlErgebnis Lauf, JsonElement? Daten)> LaufAsync(string befehl, TimeSpan zeit, CancellationToken abbruch)
    {
        var json = Path.Combine(Path.GetTempPath(), "uzportierer-" + Guid.NewGuid().ToString("N") + ".json");
        try
        {
            if (JarvisVerteilungAktualisierer.Python() is not { } python) return (new BefehlErgebnis(-1, OhnePython, false), null);
            var lauf = await Kommandozeile.AusfuehrenAsync(python, "-X utf8 \"" + Skript + "\" " + befehl + " --richtung " + Richtung, zeit,
                                                           Pfade.RepoWurzel, abbruch,
                                                           zusatzUmgebung: new Dictionary<string, string> { ["UZPORT_JSON"] = json });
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
            var e = Einordnen(daten, lauf);
            return e.Zustand is UpdateZustand.Aktuell or UpdateZustand.Fehler ? e : new PruefErgebnis(UpdateZustand.Abgebrochen, Meldung: text, Protokoll: lauf.Ausgabe);
        }

        var auftrag = g.GetProperty("auftrag").GetString()!;
        var modell = g.GetProperty("modell").GetString()!;
        var name = g.TryGetProperty("name", out var n) ? n.GetString() ?? "macOS-UpdateZentrale-Portierer" : "macOS-UpdateZentrale-Portierer";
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
            Meldung: "OpenLauncher-Sitzung gestartet (" + modell + ", minimal, Schnellmodus, Effort " + Feld(g, "effort", ErsatzEffort) + "): portiert die neuen, portierbaren "
                     + "Funktionen der macOS-UpdaterZentrale in die Windows-UpdateZentrale, danach Standard-Review (zwei Agenten, höchstens 20 Befunde). "
                     + "Danach meldet sie sich als erledigt, und die Karte ist aktuell, bis am Mac wieder etwas Neues dazukommt.",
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
    private const string ErsatzEffort = "high";

    private static string Feld(JsonElement gestartet, string name, string ersatz)
        => gestartet.TryGetProperty(name, out var w) ? w.GetString() ?? ersatz : ersatz;

    private static string Text(JsonElement? daten, string feld)
        => daten is { } d && d.TryGetProperty(feld, out var w) && w.ValueKind == JsonValueKind.String ? w.GetString() ?? "" : "";

    /// <summary>"Installed" is the last synced source commit; open changes and last sync stand in the message.</summary>
    internal static PruefErgebnis Einordnen(JsonElement? daten, BefehlErgebnis lauf)
    {
        if (daten is not { } d || !d.TryGetProperty("zustand", out var z))
        {
            var letzte = lauf.Ausgabe.Split('\n').Select(s => s.Trim()).LastOrDefault(s => s.Length > 0) ?? "";
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "macOS-UpdateZentrale-Portierer ohne Ergebnis: " + letzte, Protokoll: lauf.Ausgabe);
        }
        var zustand = z.GetString() switch
        {
            "aktuell" or "laeuft" or "blockiert" => UpdateZustand.Aktuell,
            "faellig" => UpdateZustand.UpdateVerfuegbar,
            "gestartet" => UpdateZustand.Fertig,
            "fehler" => UpdateZustand.Fehler,
            _ => UpdateZustand.Unbekannt
        };
        return new PruefErgebnis(zustand, Text(d, "eingebaut"), "", Text(d, "text"), lauf.Ausgabe);
    }
}
