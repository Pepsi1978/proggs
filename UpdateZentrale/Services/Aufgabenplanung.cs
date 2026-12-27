using System.IO;

namespace UpdateZentrale.Services;

/// <summary>
/// Autostart with administrator rights.
///
/// The compatibility flag RUNASADMIN makes Windows elevate a program from every shortcut, from
/// the start menu and from a double click -- but the HKCU Run key silently skips programs that
/// would need elevation. The only supported way to still start them at logon is a scheduled task
/// with "run with highest privileges", which is exactly what this creates.
/// </summary>
public static class Aufgabenplanung
{
    /// <summary>Prefix keeps every task this app creates recognisable in the Task Scheduler.</summary>
    public const string Praefix = "UpdateZentrale - ";

    public static string AufgabenName(string id) => Praefix + id;

    public static async Task<bool> ExistiertAsync(string id, CancellationToken abbruch = default)
    {
        var lauf = await Kommandozeile.AusfuehrenAsync("schtasks.exe",
            "/Query /TN \"" + AufgabenName(id) + "\"", TimeSpan.FromSeconds(30), abbruch: abbruch);
        return lauf.ExitCode == 0;
    }

    /// <summary>
    /// The names of all tasks this app created, in one call to the scheduler's COM interface (25 ms). One "schtasks /Query"
    /// per card stood before the first check of every start: 58 processes, 0.5 s warm and up to 7 s cold. Null when the
    /// interface does not answer -- then each card asks by itself as before.
    /// </summary>
    public static Task<HashSet<string>?> VorhandeneAsync() => Task.Run(() =>
    {
        try
        {
            dynamic dienst = Activator.CreateInstance(Type.GetTypeFromProgID("Schedule.Service", throwOnError: true)!)!;
            dienst.Connect();
            var namen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            foreach (dynamic aufgabe in dienst.GetFolder("\\").GetTasks(1))   // 1 = hidden ones as well
            {
                string name = aufgabe.Name;
                if (name.StartsWith(Praefix, StringComparison.OrdinalIgnoreCase)) namen.Add(name);
            }
            return namen;
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "aufgaben", Schwere.Warnung);
            return (HashSet<string>?)null;
        }
    });

    /// <summary>
    /// Creates a logon task that starts the program elevated and without a UAC prompt.
    /// Requires the app itself to run elevated -- otherwise schtasks refuses /RL HIGHEST.
    /// </summary>
    /// <param name="befehlszeile">
    /// The exact command the autostart used before. It must be taken over verbatim: CVO for
    /// example starts through wscript.exe with its watcher script, and launching the exe directly
    /// would bypass the watchdog that rebuild-overlay.ps1 relies on.
    /// </param>
    public static async Task<(bool Erfolg, string Ausgabe)> AnlegenAsync(
        string id, string befehlszeile, CancellationToken abbruch = default)
    {
        if (string.IsNullOrWhiteSpace(befehlszeile)) return (false, "Kein Startbefehl bekannt.");

        // schtasks passes /TR through a second parser, so inner quotes need escaping.
        var befehl = befehlszeile.Replace("\"", "\\\"");

        var args = "/Create /F /SC ONLOGON /RL HIGHEST"
                 + " /TN \"" + AufgabenName(id) + "\""
                 + " /TR \"" + befehl + "\"";

        var lauf = await Kommandozeile.AusfuehrenAsync("schtasks.exe", args, TimeSpan.FromMinutes(1), abbruch: abbruch);
        return (lauf.ExitCode == 0, lauf.Ausgabe);
    }

    /// <summary>The id of the task that starts the hidden check at logon.</summary>
    public const string HintergrundId = "Hintergrund";

    /// <summary>
    /// Marker in the settings for a logon task registered with the current settings. A new marker makes every
    /// PC register its task once more (1.3.136: normal priority instead of the throttling default).
    /// </summary>
    public const string HintergrundMarke = "aufgabe-p4:";

    /// <summary>Any marker of a logon task, current or older.</summary>
    public static bool IstAufgabenMarke(string? marke, string exe)
        => marke == HintergrundMarke + exe || marke == "aufgabe:" + exe;

    /// <summary>
    /// Logon task for the hidden check: 45 s after logon (the network is up by then), elevated
    /// without a prompt, and -- unlike a task made by schtasks -- also on battery and without the
    /// three-day kill. Registered through PowerShell because schtasks cannot set those.
    /// Priority 4 (normal): the default 7 runs the whole process below normal, with low I/O priority,
    /// and winget, git and npm inherit it -- even after the window was opened by hand (as on the Mac,
    /// 1.0.79: no throttled background start).
    /// </summary>
    public static async Task<(bool Erfolg, string Ausgabe)> HintergrundAnlegenAsync(string exe, CancellationToken abbruch = default)
    {
        static string Q(string text) => "'" + text.Replace("'", "''") + "'";

        var skript =
            "$ErrorActionPreference='Stop';"
            + "$ich=[Security.Principal.WindowsIdentity]::GetCurrent().Name;"
            + "$a=New-ScheduledTaskAction -Execute " + Q(exe) + " -Argument " + Q(App.HintergrundSchalter) + ";"
            + "$t=New-ScheduledTaskTrigger -AtLogOn -User $ich;$t.Delay='PT45S';"
            + "$s=New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -Priority 4 "
            + "-ExecutionTimeLimit (New-TimeSpan -Seconds 0);"
            + "$p=New-ScheduledTaskPrincipal -UserId $ich -LogonType Interactive -RunLevel Highest;"
            + "Register-ScheduledTask -TaskName " + Q(AufgabenName(HintergrundId))
            + " -Action $a -Trigger $t -Settings $s -Principal $p -Force | Out-Null";

        var kodiert = Convert.ToBase64String(System.Text.Encoding.Unicode.GetBytes(skript));
        var lauf = await Kommandozeile.AusfuehrenAsync("powershell.exe",
            "-NoProfile -NonInteractive -ExecutionPolicy Bypass -EncodedCommand " + kodiert,
            TimeSpan.FromMinutes(1), abbruch: abbruch);
        return (lauf.ExitCode == 0, lauf.Ausgabe);
    }

    public static async Task<(bool Erfolg, string Ausgabe)> EntfernenAsync(string id, CancellationToken abbruch = default)
    {
        var lauf = await Kommandozeile.AusfuehrenAsync("schtasks.exe",
            "/Delete /F /TN \"" + AufgabenName(id) + "\"", TimeSpan.FromSeconds(30), abbruch: abbruch);
        return (lauf.ExitCode == 0, lauf.Ausgabe);
    }
}
