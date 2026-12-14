using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;

namespace UpdateZentrale.Services;

/// <summary>
/// Fresh install of a program the check reported as not installed -- only on an explicit click on
/// its card, never in a batch run. winget packages go through "winget install", npm tools that live
/// in the global npm folder through their catalog npm command; repo scripts, the OpenCode fix-build
/// session and the Jarvis distribution build or install through their normal update; native CLIs with an auto-updater
/// manifest (Antigravity) are loaded from it like the vendor's install script, CLIs with an
/// "installExePfad" (Kimi Code) run the vendor's own install command. Everything else
/// (native installers such as Claude Code, Codex, Bun, whose "npmPaket" only serves the version
/// check) has no installer of its own here and goes to a CLI session.
/// </summary>
public static class Installation
{
    public enum Weg { Winget, Npm, Manifest, Befehl, UpdateWeg, CliSitzung }

    /// <summary>winget: APPINSTALLER_CLI_ERROR_PACKAGE_ALREADY_INSTALLED.</summary>
    private const int WingetSchonInstalliert = unchecked((int)0x8A150061);

    /// <summary>A DNS or connection blip fails the download only; it is retried like an update.</summary>
    private const int NetzVersuche = 3;

    public static Weg WegFuer(ProgrammEintrag eintrag) => eintrag.Art.ToLowerInvariant() switch
    {
        "winget" when !string.IsNullOrWhiteSpace(eintrag.WingetId) => Weg.Winget,
        "cli" when !string.IsNullOrWhiteSpace(eintrag.InstallExePfad) => Weg.Befehl,
        "cli" when NpmGlobal.Betrifft(eintrag, Pfade.Aufloesen(eintrag.ExePfad), NpmGlobal.GlobalOrdner) => Weg.Npm,
        "cli" when eintrag.ErsatzDownload && !string.IsNullOrWhiteSpace(eintrag.VersionsUrl) => Weg.Manifest,
        // opencodesitzung: "installed" means the own fix build, and exactly its update session builds it (as on the Mac).
        "reposkript" or "jarvisverteilung" or "kimodelle" or "flaschenhals" or "uzoptimierer" or "uzportierer"
            or "opencodesitzung" => Weg.UpdateWeg,
        _ => Weg.CliSitzung
    };

    internal static string WingetArgumente(ProgrammEintrag eintrag)
        => "install --id " + eintrag.WingetId!.Trim() + " --exact"
           + (string.IsNullOrWhiteSpace(eintrag.WingetInstallerTyp) ? "" : " --installer-type " + eintrag.WingetInstallerTyp.Trim())
           + " --silent --disable-interactivity --accept-source-agreements --accept-package-agreements"
           + (string.IsNullOrWhiteSpace(eintrag.WingetQuelle) ? "" : " --source " + eintrag.WingetQuelle.Trim());

    /// <summary>The command shown in the confirmation and in the log.</summary>
    public static string Beschreibung(ProgrammEintrag eintrag) => WegFuer(eintrag) switch
    {
        Weg.Winget => "winget " + WingetArgumente(eintrag),
        Weg.Npm => "npm " + NpmGlobal.WiederherstellArgumente(eintrag),
        Weg.Manifest => "Herstellerdatei laut Manifest laden, Prüfsumme prüfen, nach " + Pfade.Aufloesen(eintrag.ExePfad)
                        + " legen, danach \"" + Path.GetFileNameWithoutExtension(eintrag.ExePfad) + " install\" (PATH).",
        Weg.Befehl => "Installer des Herstellers: " + Path.GetFileName(Pfade.Aufloesen(eintrag.InstallExePfad!)) + " " + eintrag.InstallArgumente,
        _ => ""
    };

    /// <summary>Same candidates and order as NpmGlobal's own lookup (global npm first, then the one Node.js ships).</summary>
    private static string? NpmDatei()
        => new[]
        {
            Path.Combine(NpmGlobal.GlobalOrdner, "npm.cmd"),
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "nodejs", "npm.cmd")
        }.FirstOrDefault(File.Exists);

    /// <summary>
    /// Runs the installer. Fertig = the installer reported success; the caller confirms it with a
    /// real check, because an exit code of 0 is only the installer's own claim.
    /// </summary>
    public static async Task<PruefErgebnis> AusfuehrenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        var zeitlimit = TimeSpan.FromMinutes(Math.Max(5, eintrag.ZeitlimitMinuten));
        switch (WegFuer(eintrag))
        {
            case Weg.Winget:
            {
                if (!File.Exists(Pfade.Winget))
                    return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "winget wurde nicht gefunden.");
                var args = WingetArgumente(eintrag);
                BefehlErgebnis lauf;
                // winget refuses user-scope packages (portable zips like FFmpeg) from an elevated app
                // (0x8A15007D) -- exactly like the update path, such a run is repeated once unelevated.
                var ohneErhoehung = false;
                try
                {
                    var versuch = 1;
                    while (true)
                    {
                        protokoll.Report("winget " + args + (versuch > 1 ? "  (Versuch " + versuch + ")" : ""));
                        lauf = await Kommandozeile.AusfuehrenAsync(Pfade.Winget, args, zeitlimit, abbruch: abbruch, ohneErhoehung: ohneErhoehung);
                        protokoll.Report(lauf.Ausgabe);
                        if (!ohneErhoehung && Rechte.IstErhoeht && WingetAktualisierer.NurImBenutzerbereich(lauf))
                        {
                            protokoll.Report("winget lehnt das Benutzer-Paket aus dem Administratorkontext ab – wiederhole ohne Administratorrechte …");
                            ohneErhoehung = true;
                            continue;
                        }
                        if (versuch >= NetzVersuche || abbruch.IsCancellationRequested || !WingetAktualisierer.IstNetzfehler(lauf)) break;
                        protokoll.Report("Netzfehler beim Laden – neuer Versuch in 10 Sekunden.");
                        await Task.Delay(TimeSpan.FromSeconds(10), abbruch);
                        versuch++;
                    }
                }
                finally
                {
                    // The cached "winget list" no longer matches the machine.
                    WingetAktualisierer.SammelVerwerfen();
                }
                if (WingetAktualisierer.BrauchtNeustart(lauf))
                    return new PruefErgebnis(UpdateZustand.Fertig, Meldung: "Installiert – wird nach einem Neustart von Windows vollständig.",
                                             Protokoll: lauf.Ausgabe, ErstNachNeustart: true);
                var schonDa = lauf.ExitCode == WingetSchonInstalliert || WingetAktualisierer.IstNichtsZuTun(lauf);
                return Urteil(lauf, schonDa, WingetAktualisierer.Code(lauf.ExitCode));
            }
            case Weg.Npm:
            {
                var npm = NpmDatei();
                if (npm is null)
                    return new PruefErgebnis(UpdateZustand.Fehler,
                        Meldung: "npm.cmd wurde nicht gefunden – zuerst Node.js installieren.");
                var args = NpmGlobal.WiederherstellArgumente(eintrag);
                protokoll.Report("npm " + args);
                var lauf = await Kommandozeile.AusfuehrenAsync(npm, args, zeitlimit, Path.GetDirectoryName(npm), abbruch,
                                                               alsAufrufer: true, lebenszeichen: NpmGlobal.DownloadLebenszeichen());
                protokoll.Report(lauf.Ausgabe);
                var urteil = Urteil(lauf, false, lauf.ExitCode.ToString());
                if (urteil.Zustand == UpdateZustand.Fehler) return urteil;

                // ~/.npmrc sets ignore-scripts=true: without its install scripts claude-code stays a placeholder exe.
                // Not cancellable -- a half-done rebuild must not leave the tool broken.
                if ((await NpmGlobal.PlatzhalterReparierenAsync(eintrag, protokoll, CancellationToken.None))?.Fehler is { } problem)
                    return new PruefErgebnis(UpdateZustand.Fehler, Meldung: problem, Protokoll: lauf.Ausgabe);
                return urteil;
            }
            case Weg.Manifest:
                return await CliAktualisierer.ManifestInstallierenAsync(eintrag, protokoll, abbruch);
            case Weg.Befehl:
            {
                var datei = Pfade.Aufloesen(eintrag.InstallExePfad!);
                if (!File.Exists(datei))
                    return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Installer-Programm nicht gefunden: " + datei);
                var args = eintrag.InstallArgumente ?? "";
                protokoll.Report(Path.GetFileName(datei) + " " + args);
                // A per-user install (~ folder, user PATH) never needs admin rights.
                var lauf = await Kommandozeile.AusfuehrenAsync(datei, args, zeitlimit, abbruch: abbruch, ohneErhoehung: true);
                protokoll.Report(lauf.Ausgabe);
                return Urteil(lauf, false, lauf.ExitCode.ToString());
            }
            default:
                return new PruefErgebnis(UpdateZustand.Fehler,
                    Meldung: "Für " + eintrag.Name + " gibt es hier keinen eigenen Installationsweg.");
        }
    }

    private static PruefErgebnis Urteil(BefehlErgebnis lauf, bool schonDa, string code)
    {
        if (lauf.Abgebrochen)
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Installation abgebrochen.", Protokoll: lauf.Ausgabe);
        if (lauf.Abgelaufen)
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Die Installation hat das Zeitlimit überschritten.", Protokoll: lauf.Ausgabe);
        if (lauf.ExitCode == 0 || schonDa)
            return new PruefErgebnis(UpdateZustand.Fertig, Meldung: schonDa ? "War laut winget schon installiert." : "Installiert.", Protokoll: lauf.Ausgabe);
        var letzte = lauf.Ausgabe.Replace("\r", "").Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
                         .LastOrDefault() ?? "";
        return new PruefErgebnis(UpdateZustand.Fehler,
            Meldung: "Installation fehlgeschlagen (Code " + code + ")" + (letzte.Length > 0 ? ": " + letzte : "."),
            Protokoll: lauf.Ausgabe);
    }
}
