using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Services;

namespace UpdateZentrale.Providers;

/// <summary>
/// Schuetzt global per npm installierte Kommandozeilen-Werkzeuge vor einem abgebrochenen Update.
/// npm raeumt das alte Paket samt Shim weg, BEVOR es das neue laedt. Endet der Lauf in dieser
/// Luecke hart (Zeitlimit, Abbruch), bleibt kein Rollback: das Werkzeug fehlt. Deshalb liegt der
/// langsame Teil vorn, wo ein Abbruch nichts zerstoert, und eine zerstoerte Installation wird
/// sofort wiederhergestellt. Siehe bugs/bug-cases/2026-11-01-updatezentrale-npm-kill-zerstoert-cli.md.
/// </summary>
internal static class NpmGlobal
{
    /// <summary>Liegt die Programmdatei direkt im globalen npm-Ordner? Native Installationen bleiben aussen vor.</summary>
    internal static bool Betrifft(ProgrammEintrag eintrag, string programmDatei, string globalOrdner)
    {
        if (string.IsNullOrWhiteSpace(eintrag.NpmPaket) || string.IsNullOrWhiteSpace(programmDatei)) return false;
        var ordner = Path.GetDirectoryName(programmDatei);
        return ordner is not null
               && string.Equals(Path.TrimEndingDirectorySeparator(ordner), Path.TrimEndingDirectorySeparator(globalOrdner),
                                StringComparison.OrdinalIgnoreCase);
    }

    internal static string GlobalOrdner
        => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "npm");

    /// <summary>Der npm-Start selbst: der global aktualisierte, sonst der von Node.js mitgebrachte.</summary>
    private static string? NpmDatei()
    {
        var kandidaten = new[]
        {
            Path.Combine(GlobalOrdner, "npm.cmd"),
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "nodejs", "npm.cmd")
        };
        return kandidaten.FirstOrDefault(File.Exists);
    }

    /// <summary>
    /// Fehlt das Werkzeug oder sein Paketordner? Ein Shim kann das verschobene Paket ueberleben und
    /// scheitert dann erst beim Start. Liegt es inzwischen an einem anderen Katalog-Pfad (Umzug auf den
    /// nativen Installer), ist nichts zerstoert und die npm-Kopie darf nicht zurueckkommen.
    /// </summary>
    internal static bool Zerstoert(ProgrammEintrag eintrag, string programmDatei, string globalOrdner)
    {
        if (File.Exists(programmDatei) && Directory.Exists(Path.Combine(globalOrdner, "node_modules", eintrag.NpmPaket ?? "")))
            return false;
        return !new[] { eintrag.ExePfad }.Concat(eintrag.ExePfadAlternativen)
            .Where(kandidat => !string.IsNullOrWhiteSpace(kandidat))
            .Select(Pfade.Aufloesen)
            .Any(pfad => !string.Equals(pfad, programmDatei, StringComparison.OrdinalIgnoreCase) && File.Exists(pfad));
    }

    private static long TmpGroesse()
    {
        var ordner = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "npm-cache", "_cacache", "tmp");
        return Directory.Exists(ordner)
            ? new DirectoryInfo(ordner).EnumerateFiles("*", SearchOption.AllDirectories).Sum(datei => datei.Length)
            : 0;
    }

    /// <summary>
    /// Macht das Zeitlimit zur Ruhezeit: cacache schreibt laufend nach _cacache\tmp und verschiebt
    /// fertige Tarballs von dort. Die Groesse selbst faellt also immer wieder; gezaehlt wird deshalb
    /// jede Aenderung, weil nur ein steigender Wert die Ruhezeit-Uhr zuruecksetzt.
    /// </summary>
    internal static Func<long> DownloadLebenszeichen()
    {
        long? letzte = null;
        long aenderungen = 0;
        return () =>
        {
            var aktuell = TmpGroesse();
            if (letzte is not null && letzte != aktuell) aenderungen++;
            letzte = aktuell;
            return aenderungen;
        };
    }

    /// <summary>Argumente des Vorab-Downloads: nur in den npm-Cache, die globale Installation bleibt unberuehrt.</summary>
    internal static string VorabArgumente(string paket, string zielOrdner)
        => "install --prefix \"" + zielOrdner + "\" " + paket + "@latest"
           + " --ignore-scripts --no-audit --no-fund --no-package-lock --no-bin-links --loglevel=error";

    /// <summary>
    /// Laedt die neue Version in den npm-Cache, solange die alte noch unangetastet ist.
    /// Null = weiter mit dem Update; sonst das Ergebnis, das den Lauf beendet.
    /// </summary>
    internal static async Task<PruefErgebnis?> VorabLadenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        var npm = NpmDatei();
        if (npm is null) return null;

        var ziel = Path.Combine(Path.GetTempPath(), "uz-npmvorab-" + Guid.NewGuid().ToString("N")[..8]);
        Directory.CreateDirectory(ziel);
        try
        {
            protokoll.Report("Lädt " + eintrag.NpmPaket + " vorab in den npm-Cache, die installierte Version bleibt dabei unberührt …");
            Task<BefehlErgebnis> Starten() => Kommandozeile.AusfuehrenAsync(npm, VorabArgumente(eintrag.NpmPaket!, ziel),
                TimeSpan.FromMinutes(eintrag.ZeitlimitMinuten), Path.GetDirectoryName(npm), abbruch: abbruch, alsAufrufer: true,
                lebenszeichen: DownloadLebenszeichen());

            var lauf = await Starten();
            // Wie beim Update selbst: ein kurzer Netzfehler geht beim naechsten Versuch meist durch.
            for (var versuch = 2; versuch <= 3 && CliAktualisierer.IstNetzfehler(lauf); versuch++)
            {
                protokoll.Report("Netzfehler beim Vorab-Download – Versuch " + versuch + " von 3 …");
                await Task.Delay(TimeSpan.FromSeconds(3), abbruch);
                lauf = await Starten();
            }

            if (lauf.Abgebrochen || lauf.BeendenProblem is not null) return Kommandozeile.UnsauberesEnde(lauf);
            if (lauf.Abgelaufen || CliAktualisierer.IstNetzfehler(lauf))
            {
                protokoll.Report(lauf.Ausgabe);
                return new PruefErgebnis(UpdateZustand.Fehler,
                    Meldung: CliAktualisierer.LangsamesNetzMeldung + eintrag.Name + " ließ sich nicht vorab laden. "
                             + "Die Verbindung ist gerade zu langsam oder gestört – später erneut versuchen. "
                             + "Die installierte Version bleibt unverändert nutzbar.",
                    Protokoll: lauf.Ausgabe);
            }
            if (lauf.ExitCode != 0)
                protokoll.Report("Vorab-Download endete mit Code " + lauf.ExitCode + ", das Update läuft ohne ihn weiter: " + lauf.Ausgabe);
            return null;
        }
        finally
        {
            try { await Task.Run(() => Directory.Delete(ziel, recursive: true)); }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                Diagnose.Gefangen(ex, "provider", Schwere.Info);
            }
        }
    }

    /// <summary>
    /// Stellt ein vom abgebrochenen Update zerstoertes Werkzeug wieder her. Laeuft auch nach einem
    /// Klick auf Abbrechen zu Ende: ein fehlendes Werkzeug ist schlimmer als die kurze Wartezeit.
    /// </summary>
    /// <returns>True, wenn die Programmdatei danach wieder da ist.</returns>
    internal static async Task<bool> WiederherstellenAsync(ProgrammEintrag eintrag, string programmDatei, IProgress<string> protokoll)
    {
        var npm = NpmDatei();
        if (npm is null)
        {
            protokoll.Report("Wiederherstellung nicht möglich: npm.cmd wurde nicht gefunden.");
            return false;
        }

        protokoll.Report(Path.GetFileName(programmDatei) + " fehlt nach dem abgebrochenen npm-Lauf – stelle " + eintrag.NpmPaket + " wieder her …");
        var lauf = await Kommandozeile.AusfuehrenAsync(npm, WiederherstellArgumente(eintrag),
            TimeSpan.FromMinutes(eintrag.ZeitlimitMinuten), Path.GetDirectoryName(npm), abbruch: CancellationToken.None, alsAufrufer: true,
            lebenszeichen: DownloadLebenszeichen());
        protokoll.Report(lauf.Ausgabe);
        return !lauf.Abgelaufen && lauf.ExitCode == 0 && !Zerstoert(eintrag, programmDatei, GlobalOrdner);
    }

    /// <summary>Ein npm-Befehl aus dem Katalog gilt unveraendert: er traegt z. B. --allow-scripts fuer native Module.</summary>
    internal static string WiederherstellArgumente(ProgrammEintrag eintrag)
    {
        var katalog = Environment.ExpandEnvironmentVariables(eintrag.UpdateArgumente ?? "");
        return katalog.StartsWith("install ", StringComparison.OrdinalIgnoreCase)
            ? katalog
            : "install -g " + SkriptFreigabe(eintrag) + eintrag.NpmPaket + "@latest --no-audit --no-fund";
    }

    private static List<string> SkriptPakete(ProgrammEintrag eintrag)
        => eintrag.NpmSkripte.Where(paket => !string.IsNullOrWhiteSpace(paket)).Select(paket => paket.Trim()).ToList();

    /// <summary>
    /// Die Freigabe fuer die Installationsskripte der Katalog-Pakete (npmSkripte), sonst leer.
    /// ~/.npmrc setzt ignore-scripts=true; npm 12 fuehrt ein Skript nur mit BEIDEN Schaltern aus,
    /// --allow-scripts allein bleibt wirkungslos (am 08.12.2026 nachgestellt).
    /// </summary>
    internal static string SkriptFreigabe(ProgrammEintrag eintrag)
    {
        var pakete = SkriptPakete(eintrag);
        return pakete.Count == 0 ? "" : "--ignore-scripts=false --allow-scripts=" + string.Join(",", pakete) + " ";
    }

    /// <summary>Argumente fuer das Nachholen der Installationsskripte (npm rebuild), null ohne npmSkripte.</summary>
    internal static string? NachholArgumente(ProgrammEintrag eintrag)
    {
        var pakete = SkriptPakete(eintrag);
        return pakete.Count == 0 ? null : "rebuild -g " + SkriptFreigabe(eintrag) + string.Join(" ", pakete);
    }

    /// <summary>
    /// Holt nach einem Update die Installationsskripte der Pakete aus npmSkripte nach. Ein Werkzeug,
    /// das sich selbst ueber npm aktualisiert (claude update), laesst sie wegen ignore-scripts=true aus:
    /// claude-code behielt dann statt claude.exe nur seinen 500-Byte-Platzhalter ("nicht kompatibel").
    /// </summary>
    /// <summary>
    /// Fingerabdruck der npmSkripte-Pakete (Schreibzeit ihrer package.json). Nur wenn npm sie beim
    /// Update neu angelegt hat, fehlen ihre Skripte: ein Nachholen ohne Aenderung wuerde die laufende
    /// claude.exe ersetzen wollen und an EPERM scheitern.
    /// </summary>
    internal static string PaketStand(ProgrammEintrag eintrag)
        => string.Join("|", SkriptPakete(eintrag).Select(paket =>
        {
            var datei = Path.Combine(GlobalOrdner, "node_modules", paket.Replace('/', Path.DirectorySeparatorChar), "package.json");
            return File.Exists(datei) ? File.GetLastWriteTimeUtc(datei).Ticks.ToString() : "-";
        }));

    /// <returns>Null bei Erfolg, ohne npmSkripte oder ohne Aenderung, sonst die Fehlermeldung.</returns>
    internal static async Task<string?> SkripteNachholenAsync(ProgrammEintrag eintrag, string standVorher, IProgress<string> protokoll,
                                                              CancellationToken abbruch)
    {
        if (NachholArgumente(eintrag) is not { } argumente) return null;
        if (PaketStand(eintrag) == standVorher) return null;
        var npm = NpmDatei();
        if (npm is null) return "npm.cmd wurde nicht gefunden, die Installationsskripte von " + string.Join(", ", SkriptPakete(eintrag)) + " fehlen.";

        protokoll.Report("npm " + argumente + "  (Installationsskripte nachholen, ~/.npmrc setzt ignore-scripts=true)");
        var lauf = await Kommandozeile.AusfuehrenAsync(npm, argumente, TimeSpan.FromMinutes(5), Path.GetDirectoryName(npm),
            abbruch: abbruch, alsAufrufer: true);
        protokoll.Report(lauf.Ausgabe);
        if (lauf.Abgelaufen || lauf.Abgebrochen || lauf.ExitCode != 0)
            return "Die Installationsskripte von " + string.Join(", ", SkriptPakete(eintrag)) + " ließen sich nicht nachholen ("
                   + (lauf.Abgelaufen ? "Zeitlimit" : lauf.Abgebrochen ? "abgebrochen" : "Code " + lauf.ExitCode) + ").";
        return null;
    }
}
