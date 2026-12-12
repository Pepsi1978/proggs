using System.Diagnostics;
using System.IO;
using System.Text.RegularExpressions;
using UpdateZentrale.Models;

namespace UpdateZentrale.Services;

/// <summary>
/// An installer that aborts because other processes hold its files. winget only reports
/// "Installation fehlgeschlagen mit Exitcode: 1" (0x8A150006); the names of the blockers are in
/// the installer's own log, whose path winget prints. Git for Windows 12.12.2026: 41 leftover
/// "git fsmonitor--daemon" processes, one per repo ever touched, aborted every silent update.
/// See bugs/bug-cases/2026-12-12-updatezentrale-git-installer-fsmonitor-daemons-0x8A150006.md.
/// </summary>
public static class InstallerSperre
{
    /// <summary>Start of the failure message; the update chain repeats such a run once after stopping the daemons.</summary>
    internal const string MeldungPraefix = "Dateien in Benutzung: ";

    private static readonly Regex LogPfad = new(
        @"(?:Installationsprotokoll ist verfügbar unter|Installer log is available at)\s*:?\s*(?<p>[A-Za-z]:\\[^\r\n]*?\.(?:log|txt))\s*$",
        RegexOptions.Multiline | RegexOptions.IgnoreCase);

    private static readonly Regex PidZeile = new(@"\(PID (?<pid>\d+)\)", RegexOptions.IgnoreCase);

    /// <summary>The installer log winget names in its output, or null.</summary>
    internal static string? InstallerLog(string? ausgabe)
    {
        var m = LogPfad.Match(ausgabe ?? "");
        return m.Success ? m.Groups["p"].Value.Trim() : null;
    }

    /// <summary>The PIDs an installer log lists as blocking (Inno Setup's "(PID n)" lines).</summary>
    internal static IReadOnlyList<int> BlockerPids(string logText)
        => PidZeile.Matches(logText)
                   .Select(m => int.TryParse(m.Groups["pid"].Value, out var p) ? p : 0)
                   .Where(p => p > 0).Distinct().ToList();

    /// <summary>"41× git.exe, 3× bash.exe" for the PIDs still running; ended ones are counted apart.</summary>
    internal static string Beschreiben(IReadOnlyList<int> pids, Func<int, string?>? nameVon = null)
    {
        nameVon ??= NameVon;
        var namen = pids.Select(nameVon).ToList();
        var teile = namen.Where(n => n is not null)
                         .GroupBy(n => n!, StringComparer.OrdinalIgnoreCase)
                         .OrderByDescending(g => g.Count())
                         .Select(g => g.Count() + "× " + g.Key)
                         .ToList();
        var beendet = namen.Count(n => n is null);
        if (beendet > 0) teile.Add(beendet + " inzwischen beendet");
        return string.Join(", ", teile);
    }

    private static string? NameVon(int pid)
    {
        try
        {
            using var p = Process.GetProcessById(pid);
            return p.ProcessName + ".exe";
        }
        catch
        {
            return null;
        }
    }

    /// <summary>
    /// Whether a blocker the failed run's installer log named still runs. Only a run whose blockers
    /// all ended (stopped daemons) is worth repeating -- an open Git Bash would just fail it again.
    /// </summary>
    internal static bool BlockerLaufenNoch(string? ausgabe, Func<int, string?>? nameVon = null)
    {
        if (InstallerLog(ausgabe) is not { } pfad) return true;
        try
        {
            var pids = BlockerPids(File.ReadAllText(pfad));
            nameVon ??= NameVon;
            return pids.Count == 0 || pids.Any(p => nameVon(p) is not null);
        }
        catch
        {
            return true;
        }
    }

    /// <summary>
    /// The readable message for a failed installer whose log lists blocking processes; null when the
    /// output names no log or the log names no blocker.
    /// </summary>
    public static string? Meldung(ProgrammEintrag eintrag, string? ausgabe)
    {
        if (InstallerLog(ausgabe) is not { } pfad) return null;
        string text;
        try
        {
            if (!File.Exists(pfad)) return null;
            text = File.ReadAllText(pfad);
        }
        catch
        {
            return null;
        }
        var pids = BlockerPids(text);
        if (pids.Count == 0) return null;
        return MeldungPraefix + "Der Installer von " + eintrag.Name + " brach ab, weil Programme seine Dateien nutzen: "
               + Beschreiben(pids) + ". Diese schließen (Terminals, CLI-Sitzungen) und erneut aktualisieren. Installer-Protokoll: " + pfad;
    }
}

/// <summary>
/// Git's file system monitor: with core.fsmonitor=true every repo ever touched keeps one
/// "git fsmonitor--daemon" running, from Git's own folder, until it is stopped. They are caches
/// and restart by themselves on the next git command, so they are stopped before Git's update --
/// through each daemon's own named pipe with the IPC command "quit" (what "fsmonitor--daemon stop"
/// sends). That needs no intact repo: half-deleted temp repos, submodules, separate git dirs and
/// worktrees with relative paths are all reached. Never by killing git.exe (could hit a commit).
/// </summary>
public static class GitFsmonitor
{
    private const string PipeVorsatz = @"\\.\pipe\";
    private const string PipeEnde = @"\fsmonitor--daemon.ipc";

    /// <summary>pkt-line "quit" followed by a flush packet.</summary>
    private static readonly byte[] Quit = System.Text.Encoding.ASCII.GetBytes("0008quit0000");

    /// <summary>The pipe names (without the \\.\pipe\ prefix) of all daemons running now.</summary>
    internal static IReadOnlyList<string> Pipes(IEnumerable<string>? pipes = null)
    {
        try
        {
            pipes ??= Directory.GetFiles(PipeVorsatz);
        }
        catch
        {
            return Array.Empty<string>();
        }
        return pipes.Where(p => p.EndsWith(PipeEnde, StringComparison.OrdinalIgnoreCase))
                    .Select(p => p.StartsWith(PipeVorsatz, StringComparison.OrdinalIgnoreCase) ? p[PipeVorsatz.Length..] : p)
                    .Distinct(StringComparer.OrdinalIgnoreCase)
                    .ToList();
    }

    /// <summary>Stops every running daemon; returns how many were found.</summary>
    public static async Task<int> StoppenAsync(IProgress<string> protokoll, CancellationToken abbruch)
    {
        var pipes = Pipes();
        if (pipes.Count == 0) return 0;
        protokoll.Report("Beende " + pipes.Count + " Git-Hintergrunddienste (fsmonitor), sie halten Git-Dateien offen …");
        var fehler = 0;
        foreach (var p in pipes)
        {
            abbruch.ThrowIfCancellationRequested();
            if (!await StoppeEinenAsync(p, abbruch)) fehler++;
        }
        // A daemon closes its pipe a moment after answering.
        var rest = pipes.Count;
        for (var i = 0; i < 10 && rest > 0; i++)
        {
            await Task.Delay(300, abbruch);
            var jetzt = new HashSet<string>(Pipes(), StringComparer.OrdinalIgnoreCase);
            rest = pipes.Count(jetzt.Contains);
        }
        protokoll.Report("fsmonitor: " + (pipes.Count - rest) + " von " + pipes.Count + " beendet"
                         + (rest > 0 ? ", " + rest + " laufen noch" : "") + ".");
        Diagnose.Ereignis(rest > 0 ? Schwere.Warnung : Schwere.Info, "kette", "kette.fsmonitor_gestoppt",
            "fsmonitor-Daemons gestoppt: " + (pipes.Count - rest) + " von " + pipes.Count, null,
            new Dictionary<string, object?> { ["gefunden"] = pipes.Count, ["rest"] = rest, ["fehler"] = fehler });
        return pipes.Count;
    }

    private static async Task<bool> StoppeEinenAsync(string pipe, CancellationToken abbruch)
    {
        try
        {
            using var zeit = CancellationTokenSource.CreateLinkedTokenSource(abbruch);
            zeit.CancelAfter(TimeSpan.FromSeconds(5));
            await using var c = new System.IO.Pipes.NamedPipeClientStream(".", pipe, System.IO.Pipes.PipeDirection.InOut);
            await c.ConnectAsync(zeit.Token);
            await c.WriteAsync(Quit, zeit.Token);
            await c.FlushAsync(zeit.Token);
            var antwort = new byte[64];
            await c.ReadAsync(antwort, zeit.Token);   // "0000": acknowledged, the daemon is shutting down
            return true;
        }
        catch (Exception e) when (e is not OperationCanceledException || !abbruch.IsCancellationRequested)
        {
            return false;
        }
    }
}
