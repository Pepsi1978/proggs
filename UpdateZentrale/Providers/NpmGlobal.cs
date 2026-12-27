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
    internal static async Task<PruefErgebnis?> VorabLadenAsync(ProgrammEintrag eintrag, string ziel, IProgress<string> protokoll, CancellationToken abbruch)
    {
        var npm = NpmDatei();
        if (npm is null) return null;

        Directory.CreateDirectory(ziel);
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

    internal static string VorabOrdner() => Path.Combine(Path.GetTempPath(), VorabPraefix + Guid.NewGuid().ToString("N")[..8]);
    private const string VorabPraefix = "uz-npmvorab-";

    /// <summary>
    /// Raeumt den Vorab-Ordner nach dem Update weg, ohne darauf zu warten: Tausende kleine Dateien brauchten bis zu
    /// 28 Sekunden, und so lange begann die Installation nicht. Reste abgebrochener Laeufe gehen nach einem Tag mit.
    /// </summary>
    internal static Task VorabAufraeumen(string ziel) => Task.Run(() =>
    {
        var alte = Directory.EnumerateDirectories(Path.GetTempPath(), VorabPraefix + "*")
            .Where(o => Directory.GetCreationTimeUtc(o) < DateTime.UtcNow.AddDays(-1));
        foreach (var ordner in alte.Prepend(ziel).Distinct(StringComparer.OrdinalIgnoreCase).ToList())
        {
            try { if (Directory.Exists(ordner)) Directory.Delete(ordner, recursive: true); }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { Diagnose.Gefangen(ex, "provider", Schwere.Info); }
        }
    });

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
            : "install -g " + eintrag.NpmPaket + "@latest --no-audit --no-fund";   // Skripte holt PlatzhalterReparierenAsync gezielt nach
    }

    private static List<string> SkriptPakete(ProgrammEintrag eintrag)
        => (eintrag.NpmSkripte ?? new()).Where(paket => !string.IsNullOrWhiteSpace(paket)).Select(paket => paket.Trim()).ToList();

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

    /// <summary>Fingerabdruck der npmSkripte-Pakete (Schreibzeit ihrer package.json): merkt sich, wofuer das Nachholen schon scheiterte.</summary>
    internal static string PaketStand(ProgrammEintrag eintrag, string globalOrdner)
        => string.Join("|", SkriptPakete(eintrag).Select(paket =>
        {
            var datei = Path.Combine(PaketOrdner(globalOrdner, paket), "package.json");
            return File.Exists(datei) ? File.GetLastWriteTimeUtc(datei).Ticks.ToString() : "-";
        }));

    internal static string PaketStand(ProgrammEintrag eintrag) => PaketStand(eintrag, GlobalOrdner);

    /// <summary>
    /// Alte Schnittstelle (Neuinstallation in Services/Installation.cs): holt die Skripte nach, wenn ein
    /// Platzhalter vorliegt. standVorher wird nicht mehr gebraucht, die Platzhalter-Erkennung ersetzt ihn.
    /// </summary>
    /// <returns>Null bei Erfolg oder ohne Platzhalter, sonst die Fehlermeldung.</returns>
    internal static async Task<string?> SkripteNachholenAsync(ProgrammEintrag eintrag, string? standVorher, IProgress<string> protokoll,
                                                              CancellationToken abbruch)
        => (await PlatzhalterReparierenAsync(eintrag, protokoll, abbruch))?.Fehler;

    private static string PaketOrdner(string globalOrdner, string paket)
        => Path.Combine(globalOrdner, "node_modules", paket.Replace('/', Path.DirectorySeparatorChar));

    /// <summary>
    /// Die .exe-Dateien aus "bin" der npmSkripte-Pakete, die kein vollstaendiges Windows-Programm sind.
    /// Das ist der Platzhalter, den ein ausgelassener postinstall zuruecklaesst (Windows: "nicht kompatibel"),
    /// oder eine abgeschnittene Kopie. Strukturell geprueft, nicht am lokalisierten, oft verstuemmelten
    /// Fehlertext. Erfasst auch Updates, die nicht ueber die Zentrale liefen (Claude-Hintergrund-Update, npm von Hand).
    /// </summary>
    internal static List<string> Platzhalter(ProgrammEintrag eintrag, string globalOrdner)
    {
        var treffer = new List<string>();
        foreach (var paket in SkriptPakete(eintrag))
            foreach (var datei in BinDateien(PaketOrdner(globalOrdner, paket)))
                if (string.Equals(Path.GetExtension(datei), ".exe", StringComparison.OrdinalIgnoreCase) && KeinProgramm(datei))
                    treffer.Add(datei);
        return treffer;
    }

    /// <summary>
    /// Die Ziele des "bin"-Felds (Text oder Objekt) als volle Pfade, nur innerhalb des Paketordners;
    /// leer, wenn die package.json fehlt oder kaputt ist.
    /// </summary>
    private static List<string> BinDateien(string paketOrdner)
    {
        var manifest = Path.Combine(paketOrdner, "package.json");
        if (!File.Exists(manifest)) return new List<string>();
        try
        {
            using var dokument = System.Text.Json.JsonDocument.Parse(File.ReadAllText(manifest));
            if (dokument.RootElement.ValueKind != System.Text.Json.JsonValueKind.Object
                || !dokument.RootElement.TryGetProperty("bin", out var bin)) return new List<string>();
            var ziele = bin.ValueKind switch
            {
                System.Text.Json.JsonValueKind.String => new[] { bin.GetString() },
                System.Text.Json.JsonValueKind.Object => bin.EnumerateObject()
                    .Where(eigenschaft => eigenschaft.Value.ValueKind == System.Text.Json.JsonValueKind.String)
                    .Select(eigenschaft => eigenschaft.Value.GetString()).ToArray(),
                _ => Array.Empty<string?>()
            };
            var wurzel = Path.TrimEndingDirectorySeparator(Path.GetFullPath(paketOrdner)) + Path.DirectorySeparatorChar;
            return ziele.Where(ziel => !string.IsNullOrWhiteSpace(ziel))
                        .Select(ziel => Path.GetFullPath(Path.Combine(paketOrdner, ziel!.Replace('/', Path.DirectorySeparatorChar))))
                        .Where(pfad => pfad.StartsWith(wurzel, StringComparison.OrdinalIgnoreCase))
                        .ToList();
        }
        catch (Exception ex) when (ex is System.Text.Json.JsonException or IOException or UnauthorizedAccessException or ArgumentException)
        {
            return new List<string>();
        }
    }

    /// <summary>
    /// Vorhanden, aber kein vollstaendiges PE-Programm: kein "MZ", keine "PE"-Signatur, oder ein Abschnitt
    /// reicht ueber das Dateiende (abgebrochene Kopie). Eine fehlende oder gesperrte Datei zaehlt nicht.
    /// </summary>
    internal static bool KeinProgramm(string datei)
    {
        try
        {
            if (!File.Exists(datei)) return false;
            using var strom = new FileStream(datei, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var leser = new BinaryReader(strom);
            var laenge = strom.Length;
            if (laenge < 0x40 || leser.ReadUInt16() != 0x5A4D) return true;                  // "MZ"
            strom.Position = 0x3C;
            long pe = leser.ReadInt32();
            if (pe <= 0 || pe + 24 > laenge) return true;
            strom.Position = pe;
            if (leser.ReadUInt32() != 0x00004550) return true;                                  // "PE\0\0"
            strom.Position = pe + 6;
            int abschnitte = leser.ReadUInt16();
            strom.Position = pe + 20;
            int optional = leser.ReadUInt16();
            var tabelle = pe + 24 + optional;
            if (tabelle + abschnitte * 40L > laenge) return true;
            for (var i = 0; i < abschnitte; i++)
            {
                strom.Position = tabelle + i * 40L + 16;
                long roh = leser.ReadUInt32();
                long zeiger = leser.ReadUInt32();
                if (roh > 0 && zeiger + roh > laenge) return true;
            }
            return false;
        }
        catch (EndOfStreamException)
        {
            return true;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            return false;
        }
    }

    /// <summary>Ergebnis einer Platzhalter-Reparatur: Fehler null = repariert; Ausgabe = was npm dazu schrieb.</summary>
    internal sealed record Reparatur(string? Fehler, string Ausgabe);

    private static readonly SemaphoreSlim ReparaturSperre = new(1, 1);
    private static readonly Dictionary<string, string> Erfolglos = new();

    /// <summary>So lange darf sich im Paketordner nichts mehr aendern, bevor nachgeholt wird: npm entpackt sonst evtl. noch.</summary>
    internal static TimeSpan Ruhezeit { get; set; } = TimeSpan.FromSeconds(20);

    /// <summary>
    /// Holt die Installationsskripte der npmSkripte-Pakete nach, wenn ihre Programmdatei nur ein Platzhalter
    /// ist. Ein Werkzeug, das sich selbst ueber npm aktualisiert (claude update, Claudes Hintergrund-Update),
    /// laesst sie wegen ignore-scripts=true in ~/.npmrc aus: claude-code behielt dann statt claude.exe nur
    /// seinen 500-Byte-Platzhalter. Abbruchfest wie WiederherstellenAsync (ein halber Lauf hinterliesse eine
    /// abgeschnittene exe); der Token gilt nur fuers Warten auf Ruhe. Scheitert es fuer einen Paketstand,
    /// wird es fuer denselben Stand nicht wiederholt, bis npm das Paket neu anlegt.
    /// </summary>
    /// <returns>null, wenn nichts zu tun war; sonst das Ergebnis.</returns>
    internal static Task<Reparatur?> PlatzhalterReparierenAsync(ProgrammEintrag eintrag, string programmDatei,
                                                               IProgress<string> protokoll, CancellationToken abbruch)
        => Betrifft(eintrag, programmDatei, GlobalOrdner)
            ? PlatzhalterReparierenAsync(eintrag, protokoll, abbruch)
            : Task.FromResult<Reparatur?>(null);

    /// <summary>Wie oben, fuer Aufrufer, die schon wissen, dass das Werkzeug im globalen npm-Ordner liegt (Neuinstallation).</summary>
    internal static async Task<Reparatur?> PlatzhalterReparierenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll,
                                                                     CancellationToken abbruch)
    {
        if (Platzhalter(eintrag, GlobalOrdner).Count == 0) return null;
        // Nobody watches the hidden check at logon, and it ends the app right afterwards: report only, the next opening repairs.
        if (App.Hintergrundstart && !App.FensterSichtbar)
            return new Reparatur("Die Installationsskripte von " + string.Join(", ", SkriptPakete(eintrag))
                                 + " fehlen – die UpdateZentrale holt sie beim nächsten Öffnen nach.", "");

        await ReparaturSperre.WaitAsync(abbruch);
        try
        {
            var platzhalter = Platzhalter(eintrag, GlobalOrdner);
            if (platzhalter.Count == 0) return null;   // a parallel run repaired it meanwhile
            var pakete = string.Join(", ", SkriptPakete(eintrag));

            var stand = PaketStand(eintrag, GlobalOrdner);
            lock (Erfolglos)
                if (Erfolglos.TryGetValue(eintrag.Id, out var gescheitert) && gescheitert == stand)
                    return new Reparatur("Die Installationsskripte von " + pakete + " ließen sich schon einmal nicht nachholen. "
                                         + "Erst nach einem neuen Update wird es erneut versucht.", "");

            if (!await RuheAbwartenAsync(eintrag, protokoll, abbruch))
                return new Reparatur(pakete + " wird gerade noch geschrieben (läuft ein npm-Update?) – später erneut prüfen.", "");

            var npm = NpmDatei();
            if (npm is null) return Gescheitert("npm.cmd wurde nicht gefunden, die Installationsskripte von " + pakete + " fehlen.", "");
            var argumente = NachholArgumente(eintrag)!;

            protokoll.Report(string.Join(", ", platzhalter.Select(Path.GetFileName)) + " ist nur ein Platzhalter – das Installationsskript "
                             + "lief nicht (~/.npmrc: ignore-scripts=true). npm " + argumente);
            var lauf = await Kommandozeile.AusfuehrenAsync(npm, argumente, TimeSpan.FromMinutes(5), Path.GetDirectoryName(npm),
                abbruch: CancellationToken.None, alsAufrufer: true);
            protokoll.Report(lauf.Ausgabe);

            if (lauf.BeendenProblem is not null)
                return Gescheitert("Das Nachholen der Installationsskripte von " + pakete + " ließ sich nicht sauber beenden: "
                                   + lauf.BeendenProblem, lauf.Ausgabe);
            if (lauf.Abgelaufen || lauf.Abgebrochen || lauf.ExitCode != 0)
                return Gescheitert("Die Installationsskripte von " + pakete + " ließen sich nicht nachholen ("
                                   + (lauf.Abgelaufen ? "Zeitlimit" : lauf.Abgebrochen ? "abgebrochen" : "Code " + lauf.ExitCode) + ").",
                                   lauf.Ausgabe);
            if (Platzhalter(eintrag, GlobalOrdner).Count > 0)
                return Gescheitert("npm rebuild lief ohne Fehler, aber " + pakete + " hat weiter nur den Platzhalter "
                                   + "(Nachholen ohne Wirkung).", lauf.Ausgabe);

            lock (Erfolglos) Erfolglos.Remove(eintrag.Id);
            return new Reparatur(null, lauf.Ausgabe);

            Reparatur Gescheitert(string fehler, string ausgabe)
            {
                lock (Erfolglos) Erfolglos[eintrag.Id] = PaketStand(eintrag, GlobalOrdner);
                return new Reparatur(fehler, ausgabe);
            }
        }
        finally
        {
            ReparaturSperre.Release();
        }
    }

    /// <summary>Wartet, bis im Paketordner Ruhezeit lang keine Datei mehr geschrieben wurde; hoechstens dreimal so lange.</summary>
    private static async Task<bool> RuheAbwartenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        var uhr = System.Diagnostics.Stopwatch.StartNew();
        var gemeldet = false;
        while (true)
        {
            var alter = DateTime.UtcNow - JuengsteAenderung(eintrag);
            if (alter >= Ruhezeit) return true;
            if (uhr.Elapsed >= Ruhezeit * 3) return false;
            if (!gemeldet)
            {
                protokoll.Report("Paketordner wurde gerade geschrieben – warte, bis npm fertig ist …");
                gemeldet = true;
            }
            await Task.Delay(TimeSpan.FromSeconds(2), abbruch);
        }
    }

    private static DateTime JuengsteAenderung(ProgrammEintrag eintrag)
    {
        var juengste = DateTime.MinValue;
        foreach (var paket in SkriptPakete(eintrag))
        {
            var ordner = PaketOrdner(GlobalOrdner, paket);
            if (!Directory.Exists(ordner)) continue;
            try
            {
                foreach (var datei in new DirectoryInfo(ordner).EnumerateFiles("*", SearchOption.AllDirectories))
                    if (datei.LastWriteTimeUtc > juengste) juengste = datei.LastWriteTimeUtc;
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                return DateTime.UtcNow;   // still being moved around: not quiet
            }
        }
        return juengste;
    }
}
