using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;

namespace UpdateZentrale.Services;

/// <summary>
/// Fresh install of a program the check reported as not installed -- only on an explicit click on
/// its card, never in a batch run. winget packages go through "winget install", npm tools through
/// their catalog npm command; repo scripts and the Jarvis distribution build or install through
/// their normal update. Everything else has no installer of its own here and goes to a CLI session.
/// </summary>
public static class Installation
{
    public enum Weg { Winget, Npm, UpdateWeg, CliSitzung }

    /// <summary>winget: APPINSTALLER_CLI_ERROR_PACKAGE_ALREADY_INSTALLED -- nothing to do, the check decides.</summary>
    private const int WingetSchonInstalliert = unchecked((int)0x8A15002B);

    public static Weg WegFuer(ProgrammEintrag eintrag) => eintrag.Art.ToLowerInvariant() switch
    {
        "winget" when !string.IsNullOrWhiteSpace(eintrag.WingetId) => Weg.Winget,
        "cli" when !string.IsNullOrWhiteSpace(eintrag.NpmPaket) => Weg.Npm,
        "reposkript" or "jarvisverteilung" => Weg.UpdateWeg,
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
        _ => ""
    };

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
                protokoll.Report("winget " + args);
                BefehlErgebnis lauf;
                try
                {
                    lauf = await Kommandozeile.AusfuehrenAsync(Pfade.Winget, args, zeitlimit, abbruch: abbruch);
                }
                finally
                {
                    // The cached "winget list" no longer matches the machine.
                    WingetAktualisierer.SammelVerwerfen();
                }
                protokoll.Report(lauf.Ausgabe);
                return Urteil(lauf, lauf.ExitCode == WingetSchonInstalliert);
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
                return Urteil(lauf, false);
            }
            default:
                return new PruefErgebnis(UpdateZustand.Fehler,
                    Meldung: "Für " + eintrag.Name + " gibt es hier keinen eigenen Installationsweg.");
        }
    }

    private static PruefErgebnis Urteil(BefehlErgebnis lauf, bool schonDa)
    {
        if (lauf.Abgelaufen)
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Die Installation hat das Zeitlimit überschritten.", Protokoll: lauf.Ausgabe);
        if (lauf.ExitCode == 0 || schonDa)
            return new PruefErgebnis(UpdateZustand.Fertig, Meldung: schonDa ? "War laut winget schon installiert." : "Installiert.", Protokoll: lauf.Ausgabe);
        var letzte = lauf.Ausgabe.Replace("\r", "").Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
                         .LastOrDefault() ?? "";
        return new PruefErgebnis(UpdateZustand.Fehler,
            Meldung: "Installation fehlgeschlagen (Code " + lauf.ExitCode + ")" + (letzte.Length > 0 ? ": " + letzte : "."),
            Protokoll: lauf.Ausgabe);
    }
}
