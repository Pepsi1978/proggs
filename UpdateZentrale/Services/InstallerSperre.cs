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
/// and restart by themselves on the next git command, so they are stopped before Git's update
/// -- per repo through git itself, never by killing git.exe (that could hit a running commit).
/// </summary>
public static class GitFsmonitor
{
    private const string PipeEnde = @"\fsmonitor--daemon.ipc";

    /// <summary>The work trees whose daemons run now, read from their named pipes.</summary>
    internal static IReadOnlyList<string> Arbeitsordner(IEnumerable<string>? pipes = null)
    {
        try
        {
            pipes ??= Directory.GetFiles(@"\\.\pipe\");
        }
        catch
        {
            return Array.Empty<string>();
        }
        return pipes.Where(p => p.EndsWith(PipeEnde, StringComparison.OrdinalIgnoreCase))
                    .Select(GitDirVonPipe)
                    .Select(ArbeitsordnerVonGitDir)
                    .Where(a => a is not null)
                    .Select(a => a!)
                    .Distinct(StringComparer.OrdinalIgnoreCase)
                    .ToList();
    }

    /// <summary>\\.\pipe\C_\Users\x\repo\.git\fsmonitor--daemon.ipc → C:\Users\x\repo\.git</summary>
    internal static string GitDirVonPipe(string pipe)
    {
        var rest = pipe;
        const string vorsatz = @"\\.\pipe\";
        if (rest.StartsWith(vorsatz, StringComparison.OrdinalIgnoreCase)) rest = rest[vorsatz.Length..];
        rest = rest[..^PipeEnde.Length];
        if (rest.Length >= 2 && rest[1] == '_' && char.IsLetter(rest[0])) rest = rest[0] + ":" + rest[2..];
        return rest;
    }

    /// <summary>The work tree of a git dir: its parent for "...\.git", the path in "gitdir" for a linked worktree.</summary>
    internal static string? ArbeitsordnerVonGitDir(string gitDir)
    {
        if (gitDir.EndsWith(@"\.git", StringComparison.OrdinalIgnoreCase)) return Path.GetDirectoryName(gitDir);
        try
        {
            var verweis = Path.Combine(gitDir, "gitdir");   // linked worktree: points to "<worktree>\.git"
            if (!File.Exists(verweis)) return null;
            var ziel = File.ReadAllText(verweis).Trim().Replace('/', '\\');
            return Path.GetDirectoryName(ziel);
        }
        catch
        {
            return null;
        }
    }

    /// <summary>Stops every running daemon; returns how many were asked to stop.</summary>
    public static async Task<int> StoppenAsync(IProgress<string> protokoll, CancellationToken abbruch)
    {
        var ordner = Arbeitsordner();
        if (ordner.Count == 0) return 0;
        protokoll.Report("Beende " + ordner.Count + " Git-Hintergrunddienste (fsmonitor), sie halten Git-Dateien offen …");
        var fehler = 0;
        foreach (var o in ordner)
        {
            abbruch.ThrowIfCancellationRequested();
            if (!await StoppeEinenAsync(o, abbruch)) fehler++;
        }
        var rest = Arbeitsordner().Count;
        protokoll.Report("fsmonitor: " + (ordner.Count - rest) + " von " + ordner.Count + " beendet"
                         + (rest > 0 ? ", " + rest + " laufen noch (neu gestartet oder nicht stoppbar)" : "") + ".");
        Diagnose.Ereignis(rest > 0 ? Schwere.Warnung : Schwere.Info, "kette", "kette.fsmonitor_gestoppt",
            "fsmonitor-Daemons gestoppt: " + (ordner.Count - rest) + " von " + ordner.Count, null,
            new Dictionary<string, object?> { ["gefunden"] = ordner.Count, ["rest"] = rest, ["fehler"] = fehler });
        return ordner.Count;
    }

    private static async Task<bool> StoppeEinenAsync(string arbeitsordner, CancellationToken abbruch)
    {
        try
        {
            var start = new ProcessStartInfo("git")
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
            };
            foreach (var a in new[] { "-c", "safe.directory=*", "-C", arbeitsordner, "fsmonitor--daemon", "stop" }) start.ArgumentList.Add(a);
            using var p = Process.Start(start);
            if (p is null) return false;
            using var zeit = CancellationTokenSource.CreateLinkedTokenSource(abbruch);
            zeit.CancelAfter(TimeSpan.FromSeconds(15));
            var aus = p.StandardOutput.ReadToEndAsync(zeit.Token);
            var err = p.StandardError.ReadToEndAsync(zeit.Token);
            try
            {
                await p.WaitForExitAsync(zeit.Token);
                await Task.WhenAll(aus, err);
            }
            catch (OperationCanceledException)
            {
                try { p.Kill(true); } catch { /* already gone */ }
                throw;
            }
            return p.ExitCode == 0;
        }
        catch (OperationCanceledException) when (!abbruch.IsCancellationRequested)
        {
            return false;
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            return false;
        }
    }
}
