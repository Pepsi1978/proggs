using System.IO;
using System.Reflection;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Windows.Threading;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.ViewModels;

namespace UpdateZentrale.Services;

/// <summary>
/// Remote control from Jarvis (port of the macOS UpdaterZentrale 1.0.54–1.0.70, <c>Services/Fernsteuerung.swift</c>).
/// File based with the same contract as on the Mac, so a bridge reaches the running single instance:
/// <list type="bullet">
/// <item>The bridge drops one <c>fern\auftraege\&lt;kennung&gt;.json</c> per order (<c>{"kennung","art"}</c>, art = pruefen,
/// unkritisch, kritisch, einzeln with the program's <c>id</c>, or manuell with a tool's <c>id</c>, even without an open update,
/// and <c>bestaetigt</c> after Frank's yes, macOS 1.0.100/1.0.101). The app reads the folder every second, runs each
/// kennung at most once and deletes the file.</item>
/// <item>The app writes <c>fern\stand.json</c>: check and install state, open updates in two groups (CLI-critical per
/// <see cref="ProgrammEintrag.IstCliKritisch"/>), open windows on the PC (local approval), needed restarts and the remote
/// operation with its result. Plus <c>werkzeuge</c>: every card of the catalog for the tab „Manuelle Updates“, each with its
/// obstacle and last result. Short texts only, no logs and no credentials; failures still go to Claude Code by themselves.</item>
/// </list>
/// The app itself prevents double runs: while a remote operation or any other run (<see cref="Laufkoordination"/>) is
/// going on, a new install order is refused. A check order during a running check attaches to it. Success is reported only
/// after the run, from the cards' reports (fingerprint checked: "Erfolgreich").
/// The folder lives under <see cref="Pfade.BenutzerOrdner"/> (%LOCALAPPDATA%\UpdateZentrale\fern). Runs on the UI thread only.
/// </summary>
public sealed class Fernsteuerung
{
    public static Fernsteuerung Instanz { get; } = new();

    private static readonly string Ordner = Path.Combine(Pfade.BenutzerOrdner, "fern");

    /// <summary>
    /// How a CLI session sees that the center is working. Not by a last "plan" line in sammellaeufe.jsonl: on the Mac 8 of
    /// 65 runs ended without their closing line (app closed), and every later session would have waited two hours for them.
    /// </summary>
    internal static string BeschaeftigtRegel => "Er läuft nur, solange " + Path.Combine(Ordner, "stand.json")
        + " \"laeuft\": true (außer bei \"art\": \"pruefung\") oder \"fortsetzung\": true zeigt und die \"zeit\" darin (Unix-Sekunden) höchstens 60 s alt ist.";
    private static string AuftraegeOrdner => Path.Combine(Ordner, "auftraege");
    private static string StandDatei => Path.Combine(Ordner, "stand.json");
    private static string VorgangDatei => Path.Combine(Ordner, "vorgang.json");

    private HauptViewModel? _modell;
    private DispatcherTimer? _takt;
    /// <summary>The running or last remote operation (survives a restart of the app, e.g. after the self-update).</summary>
    private JsonObject? _vorgang;
    private JsonObject? _abgewiesen;
    private List<string> _erledigt = new();
    private bool _fortsetzungOffen;
    private string _zuletztGeschrieben = "";
    private DateTime _zuletztZeit = DateTime.MinValue;

    private Fernsteuerung() { }

    /// <summary>Starts once, when the window is shown for the first time (never from the hidden logon check).</summary>
    public void Starten(HauptViewModel modell)
    {
        if (_modell is not null) return;
        _modell = modell;
        try
        {
            Directory.CreateDirectory(AuftraegeOrdner);
            if (File.Exists(VorgangDatei) && JsonNode.Parse(File.ReadAllText(VorgangDatei)) is JsonObject alt)
            {
                _erledigt = (alt["erledigt"] as JsonArray)?.Select(k => k?.GetValue<string>() ?? "").Where(k => k.Length > 0).ToList() ?? new();
                var v = alt["vorgang"]?.DeepClone() as JsonObject;
                if (Text(v, "phase") == "laeuft")
                {
                    // The app ended in the middle of the operation: only after a self-update does it continue it.
                    if ((v!["ids"] as JsonArray)?.Count > 0) _fortsetzungOffen = true;
                    else
                    {
                        v!["phase"] = "unklar";
                        v["text"] = "Die UpdateZentrale wurde während des Vorgangs neu gestartet. Bitte neu prüfen.";
                        v["ende"] = Jetzt;
                    }
                }
                _vorgang = v;
            }
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "fern", Schwere.Warnung);
        }

        // DispatcherTimer: also ticks while a yes/no window is open on the PC (the message box pumps the dispatcher).
        _takt = new DispatcherTimer(DispatcherPriority.Background) { Interval = TimeSpan.FromSeconds(1) };
        _takt.Tick += (_, _) => Tick();
        _takt.Start();
        Tick();
    }

    /// <summary>Writes the state at once (a window opened or closed).</summary>
    public void SofortMelden()
    {
        try { StandSchreiben(erzwingen: true); }
        catch (Exception diagAusnahme) { Diagnose.Gefangen(diagAusnahme, "fern", Schwere.Debug); }
    }

    private void Tick()
    {
        // An exception in a DispatcherTimer would reach the app's crash box every second: everything stays in here.
        try
        {
            AuftraegeLesen();
            if (_fortsetzungOffen && _modell is { ErstePruefungFertig: true, Belegt: false })
            {
                _fortsetzungOffen = false;
                Abschliessen(nachNeustart: true);
            }
            StandSchreiben(erzwingen: false);
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "fern", Schwere.Warnung);
        }
    }

    // ---------------- Aufträge ----------------

    /// <summary>Reads one order file: kennung, art, (for "einzeln"/"manuell") the program id and (for "manuell") Frank's
    /// confirmation; null when unusable.</summary>
    internal static (string Kennung, string Art, string Id, bool Bestaetigt)? AuftragLesen(string json)
    {
        try
        {
            if (JsonNode.Parse(json) is not JsonObject a) return null;
            var kennung = Text(a, "kennung");
            var art = Text(a, "art");
            if (kennung.Length == 0 || art.Length == 0) return null;
            var bestaetigt = a["bestaetigt"] is JsonValue w && w.TryGetValue<bool>(out var ja) && ja;
            return (kennung, art, Text(a, "id"), bestaetigt);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private void AuftraegeLesen()
    {
        if (!Directory.Exists(AuftraegeOrdner)) return;
        foreach (var pfad in Directory.GetFiles(AuftraegeOrdner, "*.json").OrderBy(p => p, StringComparer.Ordinal))
        {
            string inhalt;
            try
            {
                inhalt = File.ReadAllText(pfad);
                File.Delete(pfad);
            }
            catch (IOException)
            {
                continue;   // the bridge is still writing it (or it is locked): read again in the next tick
            }
            catch (UnauthorizedAccessException)
            {
                continue;
            }
            if (AuftragLesen(inhalt) is not { } a || _erledigt.Contains(a.Kennung)) continue;
            _erledigt.Add(a.Kennung);
            if (_erledigt.Count > 50) _erledigt = _erledigt.TakeLast(50).ToList();
            Diagnose.Ereignis(Schwere.Info, "fern", "fern.auftrag", "Auftrag aus Jarvis: " + a.Art + " (" + a.Kennung + ")");
            _ = AusfuehrenSicherAsync(a.Kennung, a.Art, a.Id, a.Bestaetigt);
        }
    }

    private async Task AusfuehrenSicherAsync(string kennung, string art, string id, bool bestaetigt)
    {
        try
        {
            await AusfuehrenAsync(kennung, art, id, bestaetigt);
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "fern", "Auftrag aus Jarvis: " + art);
            if (VorgangLaeuft && Text(_vorgang, "kennung") == kennung)
                Setzen(new() { ["phase"] = "fehler", ["text"] = "Unerwarteter Fehler am PC: " + ex.Message, ["ende"] = Jetzt });
        }
    }

    private bool VorgangLaeuft => Text(_vorgang, "phase") == "laeuft";

    private void Abweisen(string kennung, string art, string text, string id = "")
    {
        _abgewiesen = new JsonObject { ["kennung"] = kennung, ["art"] = art, ["text"] = text, ["zeit"] = Jetzt };
        if (id.Length > 0) _abgewiesen["id"] = id;
        Diagnose.Ereignis(Schwere.Warnung, "fern", "fern.abgewiesen", text);
        Sichern();
        StandSchreiben(erzwingen: true);
    }

    private void Beginnen(string kennung, string art, string text)
    {
        _vorgang = new JsonObject { ["kennung"] = kennung, ["art"] = art, ["phase"] = "laeuft", ["text"] = text, ["beginn"] = Jetzt };
        Sichern();
        StandSchreiben(erzwingen: true);
    }

    private void Setzen(Dictionary<string, JsonNode?> werte)
    {
        if (_vorgang is null) return;
        foreach (var (k, v) in werte) _vorgang[k] = v;
        Sichern();
        StandSchreiben(erzwingen: true);
    }

    /// <summary>Waits until no run holds the ownership and the first check is through (at most <paramref name="sekunden"/>).</summary>
    private async Task<bool> FreiAsync(double sekunden)
    {
        var ende = DateTime.Now.AddSeconds(sekunden);
        while (DateTime.Now < ende)
        {
            if (_modell is { Belegt: false, ErstePruefungFertig: true }) return true;
            await Task.Delay(1000);
        }
        return false;
    }

    private async Task AusfuehrenAsync(string kennung, string art, string id, bool bestaetigt)
    {
        if (_modell is not { } modell) return;
        switch (art)
        {
            case "pruefen":
            {
                if (VorgangLaeuft && Text(_vorgang, "art") == "pruefen")
                {
                    // Attaches to the running check; the kennung is in the state so the relay sees the order arrived.
                    Setzen(new() { ["angehaengt"] = kennung });
                    return;
                }
                if (VorgangLaeuft || modell.LaufArt == "installation")
                {
                    Abweisen(kennung, art, "Am PC läuft gerade eine Installation – geprüft wird danach von selbst.");
                    return;
                }
                var anhaengen = modell.LaufArt == "pruefung" || !modell.ErstePruefungFertig;
                Beginnen(kennung, art, modell.Belegt && !anhaengen ? "Wartet auf das Ende des laufenden Vorgangs am PC …" : "Prüft alle Programme …");
                var vorher = modell.PruefungEnde;
                // A check already running (e.g. the first check after the start) is the fresh one; if another operation
                // (one card's update) holds the ownership, its end is awaited first.
                if (!await FreiAsync(900))
                {
                    Setzen(new() { ["phase"] = "fehler", ["text"] = "Am PC lief nach 15 Minuten noch ein anderer Vorgang – nicht geprüft.", ["ende"] = Jetzt });
                    return;
                }
                if (!anhaengen || modell.PruefungEnde == vorher)
                {
                    Setzen(new() { ["text"] = "Prüft alle Programme …" });
                    await modell.AllePruefenFernAsync();
                }
                if (modell.PruefungEnde is null || modell.PruefungEnde == vorher)
                {
                    Setzen(new() { ["phase"] = "fehler", ["text"] = "Die Prüfung kam am PC nicht zustande: " + modell.KopfStatus, ["ende"] = Jetzt });
                    return;
                }
                Setzen(new() { ["phase"] = "fertig", ["text"] = modell.KopfStatus, ["ende"] = Jetzt });
                return;
            }
            case "unkritisch" or "kritisch":
            {
                var kritisch = art == "kritisch";
                if (VorgangLaeuft || modell.LaufArt == "installation")
                {
                    Abweisen(kennung, art, "Am PC läuft bereits ein Vorgang – es wird nichts doppelt installiert.");
                    return;
                }
                Beginnen(kennung, art, WarteText(modell));
                if (!await FreiAsync(900))
                {
                    Setzen(new() { ["phase"] = "fehler", ["text"] = "Am PC lief nach 15 Minuten immer noch ein anderer Vorgang – nichts installiert.", ["ende"] = Jetzt });
                    return;
                }
                var plan = modell.FernPlan(kritisch);
                if (plan.Count == 0)
                {
                    Setzen(new()
                    {
                        ["phase"] = "fertig", ["ids"] = new JsonArray(), ["ergebnisse"] = new JsonArray(),
                        ["text"] = kritisch ? "Kein CLI-kritisches Update offen." : "Kein unkritisches Update offen.", ["ende"] = Jetzt
                    });
                    return;
                }
                Setzen(new()
                {
                    ["ids"] = Liste(plan.Select(s => s.Programm.Eintrag.Id)),
                    ["text"] = "Installiert " + plan.Count + " Update" + (plan.Count == 1 ? "" : "s") + " …"
                });
                await modell.FernInstallierenAsync(plan, kritisch);
                Abschliessen();
                return;
            }
            case "einzeln":
            {
                // Only this one program, never the whole group; the same protection against double runs as the batch buttons.
                if (VorgangLaeuft || modell.LaufArt == "installation")
                {
                    Abweisen(kennung, art, "Am PC läuft bereits ein Vorgang – es wird nichts doppelt installiert.", id);
                    return;
                }
                var name = modell.Programme.FirstOrDefault(p => p.Eintrag.Id.Equals(id, StringComparison.OrdinalIgnoreCase))?.Name ?? id;
                Beginnen(kennung, art, WarteText(modell));
                Setzen(new() { ["id"] = id, ["name"] = name });
                if (!await FreiAsync(900))
                {
                    Setzen(new() { ["phase"] = "abgewiesen", ["text"] = "Am PC lief nach 15 Minuten immer noch ein anderer Vorgang – nichts installiert.", ["ende"] = Jetzt });
                    return;
                }
                var e = modell.FernEinzelPlan(id);
                if (e.Grund is not null)
                {
                    Setzen(new() { ["phase"] = e.Phase, ["ids"] = new JsonArray(), ["ergebnisse"] = new JsonArray(), ["text"] = e.Grund, ["ende"] = Jetzt });
                    return;
                }
                Setzen(new()
                {
                    ["ids"] = Liste(e.Plan.Select(s => s.Programm.Eintrag.Id)), ["kritisch"] = e.Kritisch, ["text"] = "Installiert " + e.Name + " …"
                });
                await modell.FernInstallierenAsync(e.Plan, e.Kritisch);
                Abschliessen();
                return;
            }
            case "manuell":
            {
                // One tool by hand, even without a detected update; the same batch run and protection as "einzeln". Frank's
                // yes came on the phone, questions during the run (yes/no of the scripts, running programs) stay on the PC.
                if (VorgangLaeuft || modell.LaufArt == "installation")
                {
                    Abweisen(kennung, art, "Am PC läuft bereits ein Vorgang – es wird nichts doppelt gestartet.", id);
                    return;
                }
                var name = modell.Programme.FirstOrDefault(p => p.Eintrag.Id.Equals(id, StringComparison.OrdinalIgnoreCase))?.Name ?? id;
                Beginnen(kennung, art, WarteText(modell));
                Setzen(new() { ["id"] = id, ["name"] = name });
                if (!await FreiAsync(900))
                {
                    Setzen(new() { ["phase"] = "abgewiesen", ["text"] = "Am PC lief nach 15 Minuten immer noch ein anderer Vorgang – nichts gestartet.", ["ende"] = Jetzt });
                    return;
                }
                var m = modell.FernManuellPlan(id);
                if (m.Grund is not null)
                {
                    Setzen(new() { ["phase"] = m.Phase, ["ids"] = new JsonArray(), ["ergebnisse"] = new JsonArray(), ["text"] = m.Grund, ["ende"] = Jetzt });
                    return;
                }
                var kritisch = m.Plan.Any(s => s.Programm.Eintrag.IstCliKritisch);
                // The catalog was just refreshed: if the tool only now counts as critical, Frank gave no yes on the phone.
                if (kritisch && !bestaetigt)
                {
                    Setzen(new()
                    {
                        ["phase"] = "abgewiesen", ["ids"] = new JsonArray(), ["ergebnisse"] = new JsonArray(), ["ende"] = Jetzt,
                        ["text"] = "Das Werkzeug ist CLI-kritisch und wurde nicht bestätigt – bitte noch einmal starten und mit Ja bestätigen."
                    });
                    return;
                }
                Setzen(new() { ["ids"] = Liste(m.Plan.Select(s => s.Programm.Eintrag.Id)), ["kritisch"] = kritisch, ["text"] = name + " läuft …" });
                Laufart.Manuell = m.Manuell;
                try
                {
                    await modell.FernInstallierenAsync(m.Plan, kritisch);
                }
                finally
                {
                    Laufart.Manuell = false;
                }
                Abschliessen();
                return;
            }
            default:
                Abweisen(kennung, art, "Unbekannter Auftrag.");
                return;
        }
    }

    private static double Jetzt => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() / 1000.0;

    private static string WarteText(HauptViewModel modell)
    {
        if (modell.LaufArt == "pruefung" || !modell.ErstePruefungFertig) return "Wartet auf das Ende der laufenden Prüfung …";
        return modell.Belegt ? "Wartet auf das Ende des laufenden Vorgangs am PC …" : "Startet …";
    }

    /// <summary>One card's result of the operation, as it goes to Jarvis.</summary>
    internal sealed record Einzelergebnis(string Name, string? Id, bool Ok, string Text, bool Neustart);

    /// <summary>
    /// The verdict of one card: only a report written since the operation began counts (5 s tolerance), otherwise the
    /// update did not run.
    /// </summary>
    internal static Einzelergebnis ErgebnisFuer(string id, ProgrammViewModel? p, UpdateBericht? bericht, DateTime beginn)
    {
        if (p is null) return new(id, null, false, "nicht mehr im Katalog – Ergebnis unbekannt", false);
        return ErgebnisFuer(p.Name, p.Eintrag.Id, bericht, beginn);
    }

    internal static Einzelergebnis ErgebnisFuer(string name, string id, UpdateBericht? b, DateTime beginn)
    {
        if (b is null || b.Zeit < beginn.AddSeconds(-5))
            return new(name, id, false, "nicht gelaufen – das Programm war beschäftigt oder das Update wurde nicht gestartet", false);
        return b.Ergebnis switch
        {
            LaufErgebnis.Erfolgreich or LaufErgebnis.BereitsAktuell
                => new(name, id, true, string.IsNullOrWhiteSpace(b.VersionNachher) ? "aktualisiert" : "jetzt " + b.VersionNachher, false),
            LaufErgebnis.Ausstehend => new(name, id, true, "installiert, wird nach einem Neustart des Programms aktiv", true),
            _ => new(name, id, false, HauptViewModel.Grund(b), false)
        };
    }

    /// <summary>Phase and summary line of a finished install operation.</summary>
    internal static (string Phase, string Text) Zusammenfassen(string? art, IReadOnlyList<Einzelergebnis> ergebnisse)
    {
        var ok = ergebnisse.Count(e => e.Ok);
        var n = ergebnisse.Count;
        var phase = ok == n ? "fertig" : ok > 0 ? "teilweise" : "fehler";
        var text = art == "einzeln" && phase == "fehler"
            ? "Nicht installiert: " + (ergebnisse.FirstOrDefault()?.Text ?? "Grund unbekannt")
            : phase == "fertig"
                ? n == 1 ? "Update bestätigt installiert." : "Alle " + n + " Updates bestätigt installiert."
                : ok + " von " + n + " Updates installiert.";
        var neustart = ergebnisse.Where(e => e.Neustart).Select(e => e.Name).ToList();
        return (phase, text + (neustart.Count == 0 ? "" : " Neustart nötig: " + string.Join(", ", neustart) + "."));
    }

    /// <summary>
    /// Verdict of a finished "manuell" operation: only a report written since the operation began counts (5 s tolerance);
    /// without one it did not run, or after a restart of the app the result is unclear.
    /// </summary>
    internal static (string Phase, string Text) ManuellAbschluss((string Art, bool EigenesWerkzeug)? karte, UpdateBericht? b,
                                                                 DateTime beginn, bool nachNeustart)
    {
        if (karte is { } k && b is not null && b.Zeit >= beginn.AddSeconds(-5))
            return HauptViewModel.ManuellErgebnis(k.Art, k.EigenesWerkzeug, b);
        return nachNeustart
            ? ("unklar", "Die UpdateZentrale wurde während des Laufs beendet. Das Ergebnis ist unklar, bitte neu prüfen.")
            : ("fehler", "Nicht gelaufen – das Programm war beschäftigt oder der Lauf wurde nicht gestartet.");
    }

    /// <summary>Evaluates the cards' reports written since the operation began.</summary>
    /// <param name="nachNeustart">The app ended in the middle of the operation; without a report it is open how far the run got.</param>
    private void Abschliessen(bool nachNeustart = false)
    {
        if (_modell is not { } modell || _vorgang?["ids"] is not JsonArray idListe) return;
        var beginnSek = _vorgang["beginn"]?.GetValue<double>() ?? 0;
        var beginn = DateTimeOffset.FromUnixTimeMilliseconds((long)(beginnSek * 1000)).LocalDateTime;
        if (Text(_vorgang, "art") == "manuell")
        {
            var erste = idListe.Select(k => k?.GetValue<string>() ?? "").FirstOrDefault() ?? "";
            var p = modell.Programme.FirstOrDefault(x => x.Eintrag.Id == erste);
            var m = ManuellAbschluss(p is null ? null : (p.Eintrag.Art, p.IstEigenesWerkzeug), p?.LetzterBericht, beginn, nachNeustart);
            Setzen(new() { ["phase"] = m.Phase, ["text"] = Kurz(m.Text, 300), ["ergebnisse"] = new JsonArray(), ["ende"] = Jetzt });
            return;
        }
        var ergebnisse = idListe.Select(k => k?.GetValue<string>() ?? "").Select(id =>
        {
            var p = modell.Programme.FirstOrDefault(x => x.Eintrag.Id == id);
            return ErgebnisFuer(id, p, p?.LetzterBericht, beginn);
        }).ToList();
        var (phase, text) = Zusammenfassen(Text(_vorgang, "art"), ergebnisse);
        var liste = new JsonArray();
        foreach (var e in ergebnisse)
        {
            var o = new JsonObject { ["name"] = e.Name, ["ok"] = e.Ok, ["text"] = e.Text };
            if (e.Id is not null) o["id"] = e.Id;
            liste.Add(o);
        }
        Setzen(new()
        {
            ["phase"] = phase, ["text"] = text, ["ergebnisse"] = liste,
            ["neustart"] = Liste(ergebnisse.Where(e => e.Neustart).Select(e => e.Name)), ["ende"] = Jetzt
        });
    }

    private void Sichern()
    {
        var d = new JsonObject { ["erledigt"] = Liste(_erledigt) };
        if (_vorgang is not null) d["vorgang"] = _vorgang.DeepClone();
        Schreiben(d, VorgangDatei);
    }

    // ---------------- Stand ----------------

    internal static string Kurz(string? text, int n)
    {
        var t = (text ?? "").Trim();
        if (t.Length <= n) return t;
        var bis = char.IsHighSurrogate(t[n - 2]) ? n - 2 : n - 1;
        return t[..bis] + "…";
    }

    private string Freigabe()
    {
        if (Dialoge.OffenerTitel is { } titel) return "Fenster am PC offen: „" + titel + "“";
        if (_modell is null) return "";
        foreach (var p in _modell.Programme.Where(p => p.IstBeschaeftigt))
        {
            var text = p.Protokoll.TrimEnd('\r', '\n');
            var letzte = text[(text.LastIndexOf('\n') + 1)..];
            if (letzte.Contains("Ja/Nein")) return p.Name + ": Ja/Nein-Fenster am PC beantworten";
        }
        return "";
    }

    private void StandSchreiben(bool erzwingen)
    {
        if (_modell is not { } modell) return;
        var liste = new JsonArray();
        foreach (var p in modell.Programme)
        {
            var fehler = p.Zustand == UpdateZustand.Fehler;
            var fehlschlag = modell.LetzterFehlschlag(p);
            var erneut = !p.HatUpdate && modell.EinzelMoeglich(p);
            if (!(p.HatUpdate || fehler || p.IstBeschaeftigt || p.UebernahmeOffen || erneut)) continue;
            var e = new JsonObject
            {
                ["id"] = p.Eintrag.Id, ["name"] = p.Name, ["inst"] = p.InstallierteVersion, ["verf"] = p.VerfuegbareVersion,
                ["kritisch"] = p.Eintrag.IstCliKritisch, ["update"] = p.HatUpdate, ["fehler"] = fehler, ["laeuft"] = p.IstBeschaeftigt,
                ["hauptversion"] = p.IstHauptversionsSprung, ["neustart"] = p.UebernahmeOffen, ["status"] = Kurz(p.StatusText, 160)
            };
            if (p.Eintrag.CliKritischGrund is { } grund) e["grund"] = Kurz(grund, 140);
            // Last update failed: Jarvis shows it in its group with the reason and "Erneut versuchen".
            if (erneut) e["erneut"] = true;
            if (fehlschlag is not null && (erneut || p.HatUpdate)) e["updateFehler"] = Kurz(HauptViewModel.Grund(fehlschlag), 160);
            liste.Add(e);
        }
        // Tab „Manuelle Updates“: every card of the catalog, even without an open update.
        var werkzeuge = new JsonArray();
        foreach (var p in modell.Programme)
        {
            var e = new JsonObject
            {
                ["id"] = p.Eintrag.Id, ["name"] = p.Name, ["gruppe"] = p.Gruppe, ["text"] = Kurz(p.Beschreibung, 200),
                ["inst"] = Kurz(p.InstallierteVersion, 60), ["update"] = p.HatUpdate, ["laeuft"] = p.IstBeschaeftigt,
                ["status"] = Kurz(p.StatusText, 200), ["kritisch"] = p.Eintrag.IstCliKritisch, ["dauer"] = (int)p.ErwarteteDauerSekunden,
                // A yes/no window on the PC
                ["rueckfrage"] = p.Eintrag.Art.Equals("reposkript", StringComparison.OrdinalIgnoreCase)
            };
            if (p.Eintrag.CliKritischGrund is { } grund) e["grund"] = Kurz(grund, 140);
            if (p.ManuellHindernis is { } hindernis) e["hindernis"] = hindernis;
            if (p.LetzterBericht is { } b)
            {
                var r = HauptViewModel.ManuellErgebnis(p, b);
                e["zuletzt"] = new JsonObject
                {
                    ["zeit"] = new DateTimeOffset(b.Zeit).ToUnixTimeMilliseconds() / 1000.0, ["phase"] = r.Phase, ["text"] = Kurz(r.Text, 200)
                };
            }
            werkzeuge.Add(e);
        }
        var d = new JsonObject
        {
            ["v"] = 1, ["pid"] = Environment.ProcessId,
            ["version"] = Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "?",
            ["laeuft"] = modell.Belegt, ["art"] = modell.LaufArt ?? "", ["bereit"] = modell.ErstePruefungFertig,
            ["fortsetzung"] = modell.FortsetzungOffen,
            ["kopf"] = Kurz(modell.KopfStatus, 220), ["detail"] = Kurz(modell.LaufDetail, 220),
            ["fortschritt"] = new JsonArray(modell.PruefFertig, modell.PruefGesamt), ["freigabe"] = Freigabe(),
            ["anzahl"] = modell.Programme.Count, ["programme"] = liste, ["werkzeuge"] = werkzeuge
        };
        if (modell.PruefungEnde is { } ende) d["geprueft"] = new DateTimeOffset(ende).ToUnixTimeMilliseconds() / 1000.0;
        if (_vorgang is not null) d["vorgang"] = _vorgang.DeepClone();
        if (_abgewiesen is not null) d["abgewiesen"] = _abgewiesen.DeepClone();
        var vergleich = d.ToJsonString();
        // Unchanged only every 5 s (sign of life for the bridge), otherwise at once.
        if (!erzwingen && vergleich == _zuletztGeschrieben && DateTime.Now - _zuletztZeit < TimeSpan.FromSeconds(5)) return;
        _zuletztGeschrieben = vergleich;
        _zuletztZeit = DateTime.Now;
        d["zeit"] = Jetzt;
        Schreiben(d, StandDatei);
    }

    private static void Schreiben(JsonObject d, string pfad)
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(pfad)!);
            var zwischen = pfad + ".neu";
            File.WriteAllText(zwischen, d.ToJsonString());
            File.Move(zwischen, pfad, overwrite: true);   // the bridge never reads a half-written file
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "fern", Schwere.Debug);
        }
    }

    private static string Text(JsonObject? o, string schluessel)
    {
        try { return o?[schluessel]?.GetValue<string>() ?? ""; }
        catch (InvalidOperationException) { return ""; }   // not a string
    }

    private static JsonArray Liste(IEnumerable<string> werte)
    {
        var a = new JsonArray();
        foreach (var w in werte) a.Add(w);
        return a;
    }
}
