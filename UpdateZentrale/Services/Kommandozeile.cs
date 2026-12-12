using System.Diagnostics;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;

namespace UpdateZentrale.Services;

/// <param name="PipeGehalten">
/// The tool exited, but a program it started still holds the inherited output pipe (the repo
/// scripts launch the freshly built app that way). The run is complete; this only says why the
/// last lines may be missing.
/// </param>
/// <param name="Abgelaufen">The internal time limit ran out and the tree was killed.</param>
/// <param name="Abgebrochen">
/// The caller cancelled. Kept apart from Abgelaufen: a user's cancel is no exceeded time limit.
/// </param>
/// <param name="BeendenProblem">
/// Set when killing the tree after a time limit or cancel did not fully work -- the run then
/// must not look as if everything had been cleaned up.
/// </param>
public sealed record BefehlErgebnis(int ExitCode, string Ausgabe, bool Abgelaufen, bool PipeGehalten = false,
                                    bool Abgebrochen = false, string? BeendenProblem = null);

/// <summary>
/// Runs console tools and returns their whole output. winget and the PowerShell update scripts
/// paint progress with control characters -- those are stripped so the log stays readable.
/// </summary>
public static partial class Kommandozeile
{
    private static readonly Regex Steuerzeichen =
        new(@"\x1B\[[0-9;?]*[ -/]*[@-~]|[\x00-\x08\x0B\x0C\x0E-\x1F]", RegexOptions.Compiled);

    /// <param name="alsAufrufer">
    /// Nur für verwaltete Programmdateien setzen. Steht eine exe in Windows auf "Als
    /// Administrator ausführen" (AppCompat-Flag RUNASADMIN, genau der Schalter dieser App),
    /// scheitert ihr Start per CreateProcess aus einer nicht erhöhten Zentrale mit Win32-Fehler
    /// 740 — ohne Shell gibt es keinen UAC-Dialog, nur den Fehler. "RunAsInvoker" hebt die
    /// Anforderung für dieses eine Kind auf; läuft die Zentrale erhöht, erbt es deren Rechte.
    /// Bewusst NICHT der Standard: winget und die Update-Skripte starten Installer weiter, die
    /// ihre Elevation selbst anfordern dürfen müssen.
    /// </param>
    /// <param name="lebenszeichen">
    /// Gesetzt, ist <paramref name="zeitlimit"/> eine Ruhezeit: abgebrochen wird erst, wenn das
    /// Lebenszeichen (etwa die Groesse des Download-Ordners) so lange nicht ueber seinen bisher hoechsten
    /// Wert gewachsen ist. Die Ausgabe zaehlt bewusst nicht: winget dreht seinen Spinner auch dann weiter,
    /// wenn der Installer haengt. Ein langsamer, aber laufender Download wird so nie abgewuergt, ein
    /// haengender schon. Hoechstens <see cref="Hoechstdauer"/> insgesamt.
    /// </param>
    /// <param name="ohneErhoehung">
    /// When the app runs elevated, the tool starts with the signed-in user's unelevated token
    /// (see Kommandozeile.OhneErhoehung.cs); no effect otherwise. <paramref name="alsAufrufer"/> and
    /// <paramref name="zusatzUmgebung"/> do not apply there: the child gets the fresh environment
    /// of the user profile.
    /// </param>
    public static Task<BefehlErgebnis> AusfuehrenAsync(
        string datei,
        string argumente,
        TimeSpan zeitlimit,
        string? arbeitsverzeichnis = null,
        CancellationToken abbruch = default,
        bool alsAufrufer = false,
        Func<long>? lebenszeichen = null,
        IReadOnlyDictionary<string, string>? zusatzUmgebung = null,
        bool ohneErhoehung = false)
        => AusfuehrenInternAsync(datei, argumente, zeitlimit, arbeitsverzeichnis, abbruch, alsAufrufer,
                                 lebenszeichen: lebenszeichen, zusatzUmgebung: zusatzUmgebung,
                                 ohneErhoehung: ohneErhoehung);

    /// <summary>Obergrenze eines Laufs mit Ruhezeit, egal wie viel er noch tut.</summary>
    public static readonly TimeSpan Hoechstdauer = TimeSpan.FromHours(8);

    /// <param name="baumBeenden">Test seam: how the tree is killed (default Kill(entireProcessTree)).</param>
    /// <param name="einzelnBeenden">Test seam: the follow-up kill of one captured survivor.</param>
    internal static async Task<BefehlErgebnis> AusfuehrenInternAsync(
        string datei,
        string argumente,
        TimeSpan zeitlimit,
        string? arbeitsverzeichnis = null,
        CancellationToken abbruch = default,
        bool alsAufrufer = false,
        Action<Process>? baumBeenden = null,
        Func<Process, bool>? einzelnBeenden = null,
        Func<long>? lebenszeichen = null,
        IReadOnlyDictionary<string, string>? zusatzUmgebung = null,
        bool ohneErhoehung = false)
    {
        // Every external command of the app passes here, so this is where it is recorded -- with
        // the ambient operation (see Diagnose), whichever provider or feature started it.
        var alsBenutzer = ohneErhoehung && Rechte.IstErhoeht;
        var befehlId = Guid.NewGuid().ToString("N")[..12];
        var uhr = Stopwatch.StartNew();
        Diagnose.Ereignis(Schwere.Info, "kommando", "befehl.beginn", Path.GetFileName(datei) + " gestartet", "befehl",
            new Dictionary<string, object?>
            {
                ["befehl"] = befehlId,
                ["datei"] = Path.GetFileName(datei),
                ["argumente"] = Bereinigung.Sicher(argumente, 1000),
                ["verzeichnis"] = arbeitsverzeichnis,
                ["zeitlimitSek"] = (long)zeitlimit.TotalSeconds,
                ["ruhezeit"] = lebenszeichen is not null,
                ["alsAufrufer"] = alsAufrufer,
                ["ohneErhoehung"] = alsBenutzer
            });
        try
        {
            var lauf = alsBenutzer
                ? await OhneErhoehungKernAsync(datei, argumente, zeitlimit, arbeitsverzeichnis, abbruch, lebenszeichen).ConfigureAwait(false)
                : await AusfuehrenKernAsync(datei, argumente, zeitlimit, arbeitsverzeichnis, abbruch, alsAufrufer,
                    baumBeenden, einzelnBeenden, lebenszeichen, zusatzUmgebung).ConfigureAwait(false);
            BefehlEnde(befehlId, datei, lauf, uhr);
            return lauf;
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "kommando", "Befehl " + Path.GetFileName(datei));
            throw;
        }
    }

    /// <summary>End event: every flag the run has, plus a masked, bounded excerpt of the output.</summary>
    private static void BefehlEnde(string befehlId, string datei, BefehlErgebnis lauf, Stopwatch uhr)
    {
        var schwere = lauf.Abgelaufen || lauf.BeendenProblem is not null ? Schwere.Fehler
            : lauf.Abgebrochen || lauf.ExitCode != 0 ? Schwere.Warnung
            : Schwere.Info;
        var ergebnis = lauf.Abgebrochen ? "abgebrochen" : lauf.Abgelaufen ? "zeitlimit" : "exit " + lauf.ExitCode;
        Diagnose.Schreiben(schwere, "kommando", "befehl.ende", Path.GetFileName(datei) + " beendet (" + ergebnis + ")", "befehl",
            Diagnose.AktuellerVorgang, (long)uhr.Elapsed.TotalMilliseconds, ergebnis,
            new Dictionary<string, object?>
            {
                ["befehl"] = befehlId,
                ["datei"] = Path.GetFileName(datei),
                ["exitCode"] = lauf.ExitCode,
                ["abgelaufen"] = lauf.Abgelaufen,
                ["abgebrochen"] = lauf.Abgebrochen,
                ["pipeGehalten"] = lauf.PipeGehalten,
                ["beendenProblem"] = lauf.BeendenProblem,
                ["ausgabeLaenge"] = lauf.Ausgabe.Length,
                ["ausgabe"] = Bereinigung.Sicher(lauf.Ausgabe, 4000)
            });
    }

    /// <summary>
    /// The app keeps the environment it was started with, but the tools it updates change it: a
    /// JDK update moves JAVA_HOME to a new folder and deletes the old one, a Node or Go update
    /// edits PATH. sdkmanager then failed with "JAVA_HOME is set to an invalid directory" until the
    /// app was restarted. Every child gets the values a freshly started program would see.
    /// </summary>
    internal static void FrischeUmgebung(IDictionary<string, string?> umgebung)
    {
        try
        {
            var javaHome = Environment.GetEnvironmentVariable("JAVA_HOME", EnvironmentVariableTarget.User)
                           ?? Environment.GetEnvironmentVariable("JAVA_HOME", EnvironmentVariableTarget.Machine);
            if (!string.IsNullOrWhiteSpace(javaHome)) umgebung["JAVA_HOME"] = javaHome;
            else umgebung.Remove("JAVA_HOME");

            // Started from pwsh 7 (update-zentrale.ps1), the app inherits a PSModulePath that lists
            // pwsh 7's own module folders first. An updater that spawns Windows PowerShell 5.1
            // (bun upgrade -> Expand-Archive) then loads pwsh 7's Archive module on .NET Framework
            // and dies with "ExtractToDirectory ... Überladung ... 3". Children get the registry value
            // a freshly started program sees; without one, each PowerShell builds its own default.
            var modulPfad = Environment.GetEnvironmentVariable("PSModulePath", EnvironmentVariableTarget.User)
                            ?? Environment.GetEnvironmentVariable("PSModulePath", EnvironmentVariableTarget.Machine);
            if (!string.IsNullOrWhiteSpace(modulPfad)) umgebung["PSModulePath"] = Environment.ExpandEnvironmentVariables(modulPfad);
            else umgebung.Remove("PSModulePath");

            var maschine = Environment.GetEnvironmentVariable("PATH", EnvironmentVariableTarget.Machine);
            var benutzer = Environment.GetEnvironmentVariable("PATH", EnvironmentVariableTarget.User);
            if (!string.IsNullOrWhiteSpace(maschine))
                umgebung["PATH"] = Environment.ExpandEnvironmentVariables(
                    string.IsNullOrWhiteSpace(benutzer) ? maschine : maschine.TrimEnd(';') + ";" + benutzer);
        }
        catch (Exception diagAusnahme)
        {
            // Registry not readable: the inherited environment is the best that is left.
            Diagnose.Gefangen(diagAusnahme, "kommandozeile", Schwere.Warnung);
        }
    }

    private static async Task<BefehlErgebnis> AusfuehrenKernAsync(
        string datei,
        string argumente,
        TimeSpan zeitlimit,
        string? arbeitsverzeichnis,
        CancellationToken abbruch,
        bool alsAufrufer,
        Action<Process>? baumBeenden,
        Func<Process, bool>? einzelnBeenden,
        Func<long>? lebenszeichen = null,
        IReadOnlyDictionary<string, string>? zusatzUmgebung = null)
    {
        // Already cancelled: never start an installer only to kill it in its first second.
        if (abbruch.IsCancellationRequested)
            return new BefehlErgebnis(-1, "[UpdateZentrale] Abgebrochen – nicht gestartet.", false, Abgebrochen: true);

        var start = new ProcessStartInfo
        {
            FileName = datei,
            Arguments = argumente,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
            StandardOutputEncoding = Encoding.UTF8,
            StandardErrorEncoding = Encoding.UTF8,
            WorkingDirectory = arbeitsverzeichnis ?? ""
        };

        if (alsAufrufer) start.Environment["__COMPAT_LAYER"] = "RunAsInvoker";

        FrischeUmgebung(start.Environment);
        if (zusatzUmgebung is not null)
            foreach (var (name, wert) in zusatzUmgebung) start.Environment[name] = wert;

        // npm shims (claude.cmd, codex.cmd) run on node, which tries a host's IPv6 addresses
        // first. On a network whose IPv6 goes nowhere their own "update" then fails to reach the
        // registry. Appended, never replaced; only for the shims, a native exe ignores it anyway.
        if (alsAufrufer && datei.EndsWith(".cmd", StringComparison.OrdinalIgnoreCase))
        {
            const string zuerstV4 = "--dns-result-order=ipv4first";
            start.Environment.TryGetValue("NODE_OPTIONS", out var bisher);
            if (bisher is null || !bisher.Contains(zuerstV4, StringComparison.OrdinalIgnoreCase))
                start.Environment["NODE_OPTIONS"] = string.IsNullOrWhiteSpace(bisher) ? zuerstV4 : bisher + " " + zuerstV4;
        }

        using var prozess = new Process { StartInfo = start, EnableRaisingEvents = true };
        var puffer = new StringBuilder();

        try
        {
            prozess.Start();
        }
        catch (System.ComponentModel.Win32Exception ex) when (ex.NativeErrorCode == 740)
        {
            return new BefehlErgebnis(-1,
                $"Start fehlgeschlagen: {Path.GetFileName(datei)} steht auf \"Als Administrator "
                + "ausführen\" und lässt sich deshalb nicht im Hintergrund starten. "
                + "Das Häkchen entfernen oder die Zentrale erhöht starten.", false);
        }
        catch (Exception ex)
        {
            return new BefehlErgebnis(-1, $"Start fehlgeschlagen: {ex.Message}", false);
        }

        // Read incrementally, never with ReadToEnd: a program the tool starts (update-launcher.ps1
        // and rebuild-overlay.ps1 start the freshly built app with UseShellExecute=$false) inherits
        // this pipe and keeps it open for as long as it runs. ReadToEnd then waits for an EOF that
        // only comes when the user closes that app -- the update run never ends.
        var fehlerPuffer = new StringBuilder();
        var lesen = new Lesezustand();
        Task ausgabe, fehler;
        try
        {
            ausgabe = MitlesenAsync(prozess.StandardOutput, puffer, lesen);
            fehler = MitlesenAsync(prozess.StandardError, fehlerPuffer, lesen);
        }
        catch
        {
            // No reader thread (out of threads/memory): never leave the started tool unsupervised.
            lesen.Aus = true;
            try { prozess.Kill(entireProcessTree: true); }
            catch (Exception diagAusnahme) { Diagnose.Gefangen(diagAusnahme, "kommandozeile", Schwere.Warnung); }
            throw;
        }

        try
        {
            // Off the UI thread: a cancel or timeout ends the whole process tree in the catch below.
            await AufEndeWartenAsync(prozess, zeitlimit, lebenszeichen, abbruch).ConfigureAwait(false);
        }
        catch (OperationCanceledException)
        {
            // The caller wins over the timer when both fired: a cancel is never reported as a
            // time limit.
            var vomAufrufer = abbruch.IsCancellationRequested;
            var problem = await BaumBeendenAsync(prozess,
                baumBeenden ?? (p => p.Kill(entireProcessTree: true)),
                einzelnBeenden ?? (p => { p.Kill(); return true; })).ConfigureAwait(false);
            if (!await AuslaufenLassenAsync(ausgabe, fehler).ConfigureAwait(false)) lesen.Aus = true;

            var text = Zusammenfuegen(puffer, fehlerPuffer)
                       + Environment.NewLine + "[UpdateZentrale] "
                       + (vomAufrufer ? "Abgebrochen" : "Zeitlimit überschritten")
                       + (problem is null ? " – Prozessbaum beendet." : " – " + problem);
            return new BefehlErgebnis(-1, Saeubern(text), Abgelaufen: !vomAufrufer, Abgebrochen: vomAufrufer,
                                      BeendenProblem: problem);
        }

        // The tool itself has exited; give the pipes a moment to drain, then stop waiting.
        var gehalten = !await AuslaufenLassenAsync(ausgabe, fehler).ConfigureAwait(false);
        if (gehalten)
        {
            // The orphaned readers end when the holding child exits (measured: nothing piles up
            // across runs). Until then they must not keep growing a buffer nobody reads.
            lesen.Aus = true;
            lock (puffer)
            {
                puffer.AppendLine().Append("[UpdateZentrale] Ausgabe-Pipe wird noch von einem gestarteten "
                    + "Kindprozess gehalten – Lauf nach Prozessende abgeschlossen.");
            }
        }

        return new BefehlErgebnis(prozess.ExitCode, Saeubern(Zusammenfuegen(puffer, fehlerPuffer)), false, gehalten);
    }

    /// <summary>
    /// Waits for the process to end. Throws OperationCanceledException on the caller's cancel, on
    /// the time limit, or -- with <paramref name="lebenszeichen"/> -- after that long without growth.
    /// </summary>
    private static async Task AufEndeWartenAsync(Process prozess, TimeSpan zeitlimit, Func<long>? lebenszeichen,
                                                 CancellationToken abbruch)
    {
        using var zeitgeber = new CancellationTokenSource(zeitlimit);
        using var deckel = new CancellationTokenSource(lebenszeichen is null ? Timeout.InfiniteTimeSpan
                                                       : (zeitlimit > Hoechstdauer ? zeitlimit : Hoechstdauer));
        using var verbund = CancellationTokenSource.CreateLinkedTokenSource(zeitgeber.Token, deckel.Token, abbruch);
        using var waechterEnde = new CancellationTokenSource();
        var waechter = lebenszeichen is null ? Task.CompletedTask : Task.Run(async () =>
        {
            // Nur echtes Wachstum stellt die Ruhezeit-Uhr zurueck: Loeschen, Messfehler (0) oder ein
            // Zurueckspringen zaehlen nicht.
            var hoechstes = SicherLesen(lebenszeichen);
            try
            {
                while (!waechterEnde.IsCancellationRequested && !verbund.IsCancellationRequested)
                {
                    await Task.Delay(TimeSpan.FromSeconds(5), waechterEnde.Token);
                    var zeichen = SicherLesen(lebenszeichen);
                    if (zeichen <= hoechstes) continue;
                    hoechstes = zeichen;
                    zeitgeber.CancelAfter(zeitlimit);
                }
            }
            catch (OperationCanceledException) { }
            catch (ObjectDisposedException) { }
        });

        try
        {
            await prozess.WaitForExitAsync(verbund.Token).ConfigureAwait(false);
        }
        finally
        {
            waechterEnde.Cancel();
            await waechter.ConfigureAwait(false);
        }
    }

    internal static readonly TimeSpan Auslaufzeit = TimeSpan.FromSeconds(2);

    private sealed class Lesezustand
    {
        public volatile bool Aus;
    }

    /// <summary>
    /// Kills the whole tree and verifies it. The descendants are captured first (handles held, so
    /// no PID reuse can fool the check); then the tree kill; then a bounded wait for the root AND
    /// exactly those captured children. A survivor is killed once more on its own -- never by
    /// name -- and whatever is still alive after that is reported, not hidden.
    /// </summary>
    /// <returns>null when everything is gone; otherwise what is known to be left over.</returns>
    private static async Task<string?> BaumBeendenAsync(Process prozess, Action<Process> baumBeenden,
                                                        Func<Process, bool> einzelnBeenden)
    {
        var kinder = Prozessbaum.Erfassen(prozess);
        try
        {
            var probleme = new List<string>();
            try
            {
                baumBeenden(prozess);
            }
            catch (InvalidOperationException)
            {
                // Exited between the cancel and the kill -- its children are checked below anyway.
            }
            catch (AggregateException ex)
            {
                // Not every member of the tree could be terminated (.NET reports it this way).
                probleme.Add("Nicht alle Kindprozesse ließen sich beenden: "
                             + string.Join("; ", ex.InnerExceptions.Select(i => i.Message)));
            }
            catch (Exception ex)
            {
                probleme.Add("Beenden fehlgeschlagen: " + ex.Message);
            }

            var frist = DateTime.UtcNow + Beendefrist;
            if (!await BeendetBisAsync(prozess, frist).ConfigureAwait(false))
                probleme.Add("Prozess " + ProzessId(prozess) + " lief " + Beendefrist.TotalSeconds + " s nach dem Beenden noch.");

            var ueberlebende = new List<Process>();
            foreach (var kind in kinder)
                if (!await BeendetBisAsync(kind, frist).ConfigureAwait(false)) ueberlebende.Add(kind);

            foreach (var kind in ueberlebende)
            {
                try { einzelnBeenden(kind); }
                catch (InvalidOperationException) { }   // gone meanwhile
                catch (Exception ex) { probleme.Add("Kindprozess " + Beschreiben(kind) + ": " + ex.Message); }
            }

            var nachfrist = DateTime.UtcNow + Nachfrist;
            var bleiben = new List<string>();
            foreach (var kind in ueberlebende)
                if (!await BeendetBisAsync(kind, nachfrist).ConfigureAwait(false)) bleiben.Add(Beschreiben(kind));
            if (bleiben.Count > 0)
                probleme.Add("Kindprozess(e) liefen nach dem Beenden weiter: " + string.Join(", ", bleiben) + ".");

            return probleme.Count == 0 ? null : string.Join(" ", probleme);
        }
        finally
        {
            foreach (var kind in kinder) kind.Dispose();
        }
    }

    private static async Task<bool> BeendetBisAsync(Process prozess, DateTime frist)
    {
        var rest = frist - DateTime.UtcNow;
        if (rest < TimeSpan.Zero) rest = TimeSpan.Zero;
        try
        {
            using var zeit = new CancellationTokenSource(rest);
            await prozess.WaitForExitAsync(zeit.Token).ConfigureAwait(false);
            return true;
        }
        catch (OperationCanceledException)
        {
            return prozess.HasExited;
        }
        catch (InvalidOperationException)
        {
            return true;   // no process associated any more: gone
        }
    }

    private static string Beschreiben(Process prozess)
    {
        try { return prozess.ProcessName + " (PID " + prozess.Id + ")"; }
        catch { return "PID " + ProzessId(prozess); }
    }

    private static readonly TimeSpan Beendefrist = TimeSpan.FromSeconds(5);
    private static readonly TimeSpan Nachfrist = TimeSpan.FromSeconds(2);

    private static string ProzessId(Process prozess)
    {
        try { return prozess.Id.ToString(); }
        catch { return "?"; }
    }

    private static int _aktiveLeser;

    /// <summary>Readers still attached to some pipe -- for tests: must return to its baseline.</summary>
    internal static int AktiveLeser => Volatile.Read(ref _aktiveLeser);

    /// <summary>
    /// A run that did not end cleanly, as a card state -- evaluated BEFORE any status line or
    /// exit code, so a line printed before a timeout ("started") can never turn it into success.
    /// </summary>
    /// <returns>null when the tool ended by itself.</returns>
    public const string BaumBleibtText = "der Prozessbaum ließ sich nicht vollständig beenden";

    public static Models.PruefErgebnis? UnsauberesEnde(BefehlErgebnis lauf)
    {
        if (!lauf.Abgelaufen && !lauf.Abgebrochen && lauf.BeendenProblem is null) return null;

        var was = lauf.Abgebrochen ? "Abgebrochen" : "Zeitlimit überschritten";
        if (lauf.BeendenProblem is not null)
            return new Models.PruefErgebnis(Models.UpdateZustand.Fehler,
                Meldung: was + " – " + BaumBleibtText + ": " + lauf.BeendenProblem,
                Protokoll: lauf.Ausgabe);

        return lauf.Abgebrochen
            ? new Models.PruefErgebnis(Models.UpdateZustand.Abgebrochen,
                Meldung: "Abgebrochen – der Prozessbaum wurde beendet.", Protokoll: lauf.Ausgabe)
            : new Models.PruefErgebnis(Models.UpdateZustand.Fehler,
                Meldung: "Zeitlimit überschritten – der Prozessbaum wurde beendet.", Protokoll: lauf.Ausgabe);
    }

    private static long SicherLesen(Func<long> lebenszeichen)
    {
        try { return lebenszeichen(); }
        catch { return 0; }
    }

    /// <summary>
    /// Reads on a dedicated thread with blocking reads -- never as async continuations. The runs
    /// are started from the UI thread; continuations used to be posted to its Dispatcher, and while
    /// it was busy starting ~40 checks the readers missed the drain time: the output was dropped as
    /// "pipe held" and claude/codex/bun showed no version (05.12.2026). Anonymous pipes are
    /// synchronous on Windows anyway, so ReadAsync only parked a pool thread per read.
    /// </summary>
    private static Task MitlesenAsync(StreamReader leser, StringBuilder ziel, Lesezustand zustand)
    {
        Interlocked.Increment(ref _aktiveLeser);
        try
        {
            return Task.Factory.StartNew(() => Mitlesen(leser, ziel, zustand), CancellationToken.None,
                TaskCreationOptions.LongRunning, TaskScheduler.Default);
        }
        catch
        {
            Interlocked.Decrement(ref _aktiveLeser);   // no thread: the reader never ran
            throw;
        }
    }

    private static void Mitlesen(StreamReader leser, StringBuilder ziel, Lesezustand zustand)
    {
        var block = new char[4096];
        try
        {
            int gelesen;
            while ((gelesen = leser.Read(block, 0, block.Length)) > 0)
            {
                if (zustand.Aus) break;
                lock (ziel) ziel.Append(block, 0, gelesen);
            }
        }
        catch (Exception ex)
        {
            // A broken pipe only ends the reading, never the run -- but it is noted.
            Diagnose.Ausnahme(ex, "kommando", "Lesen der Prozessausgabe", Schwere.Debug);
        }
        finally
        {
            Interlocked.Decrement(ref _aktiveLeser);
        }
    }

    /// <returns>false if a pipe was still open after the grace period.</returns>
    private static async Task<bool> AuslaufenLassenAsync(Task ausgabe, Task fehler)
    {
        var beide = Task.WhenAll(ausgabe, fehler);
        return await Task.WhenAny(beide, Task.Delay(Auslaufzeit)).ConfigureAwait(false) == beide;
    }

    private static string Zusammenfuegen(StringBuilder ausgabe, StringBuilder fehler)
    {
        string text, fehlertext;
        lock (ausgabe) text = ausgabe.ToString();
        lock (fehler) fehlertext = fehler.ToString();
        return string.IsNullOrWhiteSpace(fehlertext) ? text : text + Environment.NewLine + fehlertext;
    }

    private static string Saeubern(string text)
        // winget repaints its progress line with bare carriage returns even with
        // --disable-interactivity. Those must become line breaks, otherwise the table header ends
        // up glued behind spinner frames and the column parser never finds it.
        => Steuerzeichen.Replace(text ?? "", "")
            .Replace("\r\n", "\n")
            .Replace('\r', '\n')
            .Trim();
}
