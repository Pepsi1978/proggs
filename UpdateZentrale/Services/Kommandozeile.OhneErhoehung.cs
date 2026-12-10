using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Text;

namespace UpdateZentrale.Services;

/// <summary>
/// Runs a console tool with the signed-in user's own UNELEVATED token while the app itself runs
/// elevated ("Immer als Administrator"). winget refuses to touch packages installed in user scope
/// (portable CLIs: bat, fd, ripgrep, shellcheck ...) from an administrator context and answers
/// 0x8A15007D -- the same command from the plain user context just works (10.12.2026).
/// The token comes from the desktop shell (Explorer); the child is started suspended, attached to
/// a Process object, then resumed. Its output goes through a cmd redirection into a file: whether
/// CreateProcessWithTokenW passes inheritable pipe handles is not documented reliably.
/// </summary>
public static partial class Kommandozeile
{
    private static async Task<BefehlErgebnis> OhneErhoehungKernAsync(
        string datei, string argumente, TimeSpan zeitlimit, string? arbeitsverzeichnis,
        CancellationToken abbruch, Func<long>? lebenszeichen)
    {
        if (abbruch.IsCancellationRequested)
            return new BefehlErgebnis(-1, "[UpdateZentrale] Abgebrochen – nicht gestartet.", false, Abgebrochen: true);

        // cmd would expand %VAR% and split on & | < > ^ -- the normal path passes them literally.
        if ((datei + argumente).IndexOfAny(CmdSonderzeichen) >= 0)
            return new BefehlErgebnis(-1, OhneErhoehungStartFehler + "der Befehl enthält Zeichen, die cmd umdeuten würde ("
                                          + new string(CmdSonderzeichen) + ").", false);

        AlteAusgabenLoeschen();
        var ausgabeDatei = Path.Combine(Path.GetTempPath(), AusgabePraefix + Guid.NewGuid().ToString("N") + ".log");
        // chcp 65001: cmd's own messages (e.g. 9009 "not found") are UTF-8 too, like winget's output.
        var befehlszeile = "\"" + Path.Combine(Environment.SystemDirectory, "cmd.exe") + "\" /d /s /c \"chcp 65001>nul & \""
                           + datei + "\" " + argumente + " > \"" + ausgabeDatei + "\" 2>&1\"";

        var (prozess, nativ, problem) = BenutzerProzessStarten(befehlszeile, arbeitsverzeichnis);
        if (prozess is null)
            return new BefehlErgebnis(-1, OhneErhoehungStartFehler + problem, false);

        try
        {
            try
            {
                await AufEndeWartenAsync(prozess, zeitlimit, lebenszeichen, abbruch).ConfigureAwait(false);
            }
            catch (Exception ex) when (ex is not OperationCanceledException)
            {
                // Never leave the started tool running unsupervised.
                await BaumBeendenAsync(prozess, p => p.Kill(entireProcessTree: true),
                    p => { p.Kill(); return true; }).ConfigureAwait(false);
                throw;
            }
            catch (OperationCanceledException)
            {
                var vomAufrufer = abbruch.IsCancellationRequested;
                var beendenProblem = await BaumBeendenAsync(prozess, p => p.Kill(entireProcessTree: true),
                    p => { p.Kill(); return true; }).ConfigureAwait(false);
                var text = AusgabeLesen(ausgabeDatei) + Environment.NewLine + "[UpdateZentrale] "
                           + (vomAufrufer ? "Abgebrochen" : "Zeitlimit überschritten")
                           + (beendenProblem is null ? " – Prozessbaum beendet." : " – " + beendenProblem);
                return new BefehlErgebnis(-1, Saeubern(text), Abgelaufen: !vomAufrufer, Abgebrochen: vomAufrufer,
                                          BeendenProblem: beendenProblem);
            }

            // cmd /c hands the tool's own 32-bit exit code through (winget's 0x8A15xxxx included).
            var code = GetExitCodeProcess(nativ, out var exit) ? unchecked((int)exit) : -1;
            return new BefehlErgebnis(code, Saeubern(AusgabeLesen(ausgabeDatei)), false);
        }
        finally
        {
            CloseHandle(nativ);
            prozess.Dispose();
            try { File.Delete(ausgabeDatei); }
            catch (Exception diagAusnahme) { Diagnose.Gefangen(diagAusnahme, "kommandozeile", Schwere.Debug); }
        }
    }

    /// <summary>Start of the output when the unelevated child could not be started at all.</summary>
    public const string OhneErhoehungStartFehler = "[UpdateZentrale] Start ohne Administratorrechte fehlgeschlagen: ";

    private const string AusgabePraefix = "UpdateZentrale-ohne-admin-";
    private static readonly char[] CmdSonderzeichen = ['%', '&', '|', '<', '>', '^'];

    /// <summary>
    /// A grandchild (installer) can inherit the redirected handle and keep the file locked past the
    /// run's own cleanup; files older than a day are removed on the next unelevated run.
    /// </summary>
    private static void AlteAusgabenLoeschen()
    {
        try
        {
            foreach (var alt in Directory.EnumerateFiles(Path.GetTempPath(), AusgabePraefix + "*.log"))
            {
                try { if (File.GetLastWriteTimeUtc(alt) < DateTime.UtcNow.AddDays(-1)) File.Delete(alt); }
                catch (IOException) { }                    // still held: next time
                catch (UnauthorizedAccessException) { }
            }
        }
        catch (Exception diagAusnahme) { Diagnose.Gefangen(diagAusnahme, "kommandozeile", Schwere.Debug); }
    }

    /// <summary>The redirected output; a grandchild may still hold the file, so it is shared.</summary>
    private static string AusgabeLesen(string pfad)
    {
        try
        {
            if (!File.Exists(pfad)) return "";
            using var strom = new FileStream(pfad, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var leser = new StreamReader(strom, Encoding.UTF8);
            return leser.ReadToEnd();
        }
        catch (Exception ex)
        {
            Diagnose.Gefangen(ex, "kommandozeile", Schwere.Warnung);
            return "[UpdateZentrale] Ausgabe nicht lesbar: " + ex.Message;
        }
    }

    /// <returns>The running child (Process plus its native handle), or why it could not start.</returns>
    private static (Process? Prozess, IntPtr Handle, string? Problem) BenutzerProzessStarten(string befehlszeile, string? verzeichnis)
    {
        IntPtr shell = IntPtr.Zero, shellToken = IntPtr.Zero, token = IntPtr.Zero;
        try
        {
            var shellPid = ShellProzessId();
            if (shellPid == 0) return (null, IntPtr.Zero, "keine Windows-Shell (Explorer) in dieser Sitzung gefunden.");

            shell = OpenProcess(ProcessQueryLimitedInformation, false, shellPid);
            if (shell == IntPtr.Zero) return (null, IntPtr.Zero, "Explorer-Prozess nicht zugreifbar (Win32 " + Marshal.GetLastWin32Error() + ").");
            if (!OpenProcessToken(shell, TokenDuplicate | TokenQuery, out shellToken))
                return (null, IntPtr.Zero, "Explorer-Token nicht lesbar (Win32 " + Marshal.GetLastWin32Error() + ").");
            if (!DuplicateTokenEx(shellToken, PrimaerTokenRechte, IntPtr.Zero, SecurityImpersonation, TokenPrimary, out token))
                return (null, IntPtr.Zero, "Explorer-Token nicht kopierbar (Win32 " + Marshal.GetLastWin32Error() + ").");

            // Never run the tool for another account (over-the-shoulder UAC) or still elevated --
            // the latter would only repeat the very refusal this path exists for.
            using (var identitaet = new WindowsIdentity(token))
            using (var ich = WindowsIdentity.GetCurrent())
            {
                if (identitaet.User is null || ich.User is null || !identitaet.User.Equals(ich.User))
                    return (null, IntPtr.Zero, "die Windows-Shell gehört einem anderen Benutzerkonto.");
            }
            if (!GetTokenInformation(token, TokenElevation, out var erhoeht, sizeof(int), out _))
                return (null, IntPtr.Zero, "Erhöhung des Shell-Tokens nicht prüfbar (Win32 " + Marshal.GetLastWin32Error() + ").");
            if (erhoeht != 0)
                return (null, IntPtr.Zero, "auch die Windows-Shell läuft mit Administratorrechten (Benutzerkontensteuerung aus?).");

            var start = new Startinfo
            {
                cb = Marshal.SizeOf<Startinfo>(),
                dwFlags = StartfUseShowWindow,
                wShowWindow = 0   // SW_HIDE: the new console stays invisible
            };
            var zeile = new StringBuilder(befehlszeile);
            if (!CreateProcessWithTokenW(token, LogonWithProfile, null, zeile,
                    CreateSuspended | CreateNewConsole | CreateUnicodeEnvironment, IntPtr.Zero,
                    string.IsNullOrWhiteSpace(verzeichnis) ? Path.GetTempPath() : verzeichnis,
                    ref start, out var info))
                return (null, IntPtr.Zero, "CreateProcessWithTokenW scheiterte (Win32 " + Marshal.GetLastWin32Error() + ").");

            Process? prozess = null;
            try
            {
                prozess = Process.GetProcessById(info.dwProcessId);
                _ = prozess.Handle;   // opened while suspended: exit code and wait stay readable
                if (ResumeThread(info.hThread) == uint.MaxValue)
                    throw new InvalidOperationException("ResumeThread scheiterte (Win32 " + Marshal.GetLastWin32Error() + ").");
                return (prozess, info.hProcess, null);
            }
            catch (Exception ex)
            {
                TerminateProcess(info.hProcess, 1);
                CloseHandle(info.hProcess);
                prozess?.Dispose();
                return (null, IntPtr.Zero, "Prozess nicht überwachbar: " + ex.Message);
            }
            finally
            {
                CloseHandle(info.hThread);
            }
        }
        catch (Exception ex)
        {
            Diagnose.Gefangen(ex, "kommandozeile", Schwere.Warnung);
            return (null, IntPtr.Zero, ex.Message);
        }
        finally
        {
            if (token != IntPtr.Zero) CloseHandle(token);
            if (shellToken != IntPtr.Zero) CloseHandle(shellToken);
            if (shell != IntPtr.Zero) CloseHandle(shell);
        }
    }

    /// <summary>The desktop shell of this session; Explorer of this session as fallback.</summary>
    private static uint ShellProzessId()
    {
        var fenster = GetShellWindow();
        if (fenster != IntPtr.Zero && GetWindowThreadProcessId(fenster, out var pid) != 0 && pid != 0) return pid;

        var sitzung = Process.GetCurrentProcess().SessionId;
        foreach (var explorer in Process.GetProcessesByName("explorer"))
        {
            using (explorer)
                if (explorer.SessionId == sitzung) return (uint)explorer.Id;
        }
        return 0;
    }

    private const uint ProcessQueryLimitedInformation = 0x1000;
    private const uint TokenAssignPrimary = 0x0001, TokenDuplicate = 0x0002, TokenQuery = 0x0008,
                       TokenAdjustDefault = 0x0080, TokenAdjustSessionId = 0x0100;
    private const uint PrimaerTokenRechte = TokenAssignPrimary | TokenDuplicate | TokenQuery | TokenAdjustDefault | TokenAdjustSessionId;
    private const int SecurityImpersonation = 2, TokenPrimary = 1, TokenElevation = 20;
    private const uint LogonWithProfile = 1;
    private const uint CreateSuspended = 0x4, CreateNewConsole = 0x10, CreateUnicodeEnvironment = 0x400;
    private const int StartfUseShowWindow = 0x1;

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct Startinfo
    {
        public int cb;
        public string? lpReserved, lpDesktop, lpTitle;
        public int dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
        public short wShowWindow, cbReserved2;
        public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Prozessinfo
    {
        public IntPtr hProcess, hThread;
        public int dwProcessId, dwThreadId;
    }

    [DllImport("user32.dll")] private static extern IntPtr GetShellWindow();
    [DllImport("user32.dll", SetLastError = true)] private static extern uint GetWindowThreadProcessId(IntPtr fenster, out uint pid);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern IntPtr OpenProcess(uint zugriff, bool erben, uint pid);
    [DllImport("advapi32.dll", SetLastError = true)] private static extern bool OpenProcessToken(IntPtr prozess, uint zugriff, out IntPtr token);
    [DllImport("advapi32.dll", SetLastError = true)]
    private static extern bool DuplicateTokenEx(IntPtr token, uint zugriff, IntPtr attribute, int stufe, int art, out IntPtr neu);
    [DllImport("advapi32.dll", SetLastError = true)]
    private static extern bool GetTokenInformation(IntPtr token, int klasse, out int wert, int laenge, out int gelesen);
    [DllImport("advapi32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    private static extern bool CreateProcessWithTokenW(IntPtr token, uint anmeldung, string? anwendung, StringBuilder befehlszeile,
        uint flags, IntPtr umgebung, string? verzeichnis, ref Startinfo start, out Prozessinfo info);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern uint ResumeThread(IntPtr thread);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern bool GetExitCodeProcess(IntPtr prozess, out uint code);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern bool TerminateProcess(IntPtr prozess, uint code);
    [DllImport("kernel32.dll", SetLastError = true)] private static extern bool CloseHandle(IntPtr handle);
}
