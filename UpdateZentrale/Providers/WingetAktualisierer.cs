using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Services;

namespace UpdateZentrale.Providers;

/// <summary>
/// winget packages. The CLI has no JSON output for "list", so the table is parsed by the column
/// positions of its header row -- splitting on whitespace breaks on names like "Some App 0.4.24+1".
/// </summary>
public sealed class WingetAktualisierer : IAktualisierer
{
    /// <summary>
    /// Groesse der winget-Download-Ordner DIESES Pakets (%TEMP%\WinGet\&lt;Id&gt;.&lt;Version&gt;): waechst,
    /// solange winget den Installer laedt. Lebenszeichen fuer die Ruhezeit; andere, parallel laufende
    /// Pakete zaehlen nicht mit. Verschwindet ein Ordner waehrend der Messung, zaehlt er einfach nicht.
    /// </summary>
    internal static long DownloadGroesse(string? wingetId)
    {
        if (string.IsNullOrWhiteSpace(wingetId)) return 0;
        var wurzel = Path.Combine(Path.GetTempPath(), "WinGet");
        long summe = 0;
        try
        {
            foreach (var ordner in Directory.GetDirectories(wurzel, wingetId + "*"))
            {
                try
                {
                    foreach (var datei in Directory.GetFiles(ordner, "*", SearchOption.AllDirectories))
                    {
                        try { summe += new FileInfo(datei).Length; }
                        catch (IOException) { }
                    }
                }
                catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
        return summe;
    }

    public string Art => "winget";

    public async Task<PruefErgebnis> PruefenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        if (!File.Exists(Pfade.Winget))
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "winget wurde nicht gefunden.");

        var lauf = await ListeAsync(eintrag, protokoll, abbruch);
        var dateiVersion = DateiVersion(eintrag);
        var ergebnis = MitVersionsdatei(eintrag, ListeAuswerten(lauf, eintrag.WingetId ?? "", HierVorhanden(eintrag), dateiVersion), dateiVersion);
        var veraltet = QuelleVeraltet(lauf.Ausgabe) ? await KatalogProblemAsync(protokoll, abbruch) : null;
        if (ArpZustaendig(eintrag, ergebnis))
            return NurMitFrischemKatalog(await ArpPruefenAsync(eintrag, ergebnis, protokoll, abbruch), veraltet);
        if (ergebnis.Zustand == UpdateZustand.UpdateVerfuegbar && !string.IsNullOrWhiteSpace(eintrag.ArpName))
            ergebnis = SchonNeuerInstalliert(eintrag, ergebnis, await ArpVersionAsync(eintrag));
        if (ergebnis.Zustand != UpdateZustand.UpdateVerfuegbar || string.IsNullOrWhiteSpace(eintrag.WingetInstallerTyp))
            return NurMitFrischemKatalog(ergebnis, veraltet);
        // The type search asks winget up to three more times, and each call tries the broken source again (64 s on 24.12.2026).
        return veraltet is not null
            ? NurMitFrischemKatalog(ergebnis with { Zustand = UpdateZustand.Aktuell }, veraltet)
            : await AngebotMitInstallerTypAsync(eintrag, ergebnis, protokoll, abbruch);
    }

    // ---------------- Veralteter Katalog ----------------

    /// <summary>
    /// winget could not refresh its catalog and answers from the old one -- with exit code 0. On 24.12.2026 that turned 36
    /// cards "current" on a catalog 15 hours old. German and English text of the same winget message.
    /// </summary>
    internal static bool QuelleVeraltet(string? ausgabe)
        => (ausgabe ?? "").Contains("die Quelle zu aktualisieren", StringComparison.OrdinalIgnoreCase)
           || (ausgabe ?? "").Contains("attempting to update the source", StringComparison.OrdinalIgnoreCase);

    /// <summary>Up to this age a catalog still counts: one short hiccup must not turn every winget card red.</summary>
    internal static readonly TimeSpan QuelleHoechstalter = TimeSpan.FromHours(6);

    /// <summary>Older than this it is no outage any more but a broken source, and that a repair session can fix.</summary>
    internal static readonly TimeSpan QuelleDefektNach = TimeSpan.FromDays(3);

    /// <summary>"current" from a stale catalog is unknown; an update it does show is real and stays.</summary>
    /// <param name="problem">What <see cref="KatalogProblem"/> says about the catalog; null = fresh enough.</param>
    internal static PruefErgebnis NurMitFrischemKatalog(PruefErgebnis ergebnis, string? problem)
        => problem is not null && ergebnis.Zustand == UpdateZustand.Aktuell
            ? ergebnis with { Zustand = UpdateZustand.Fehler, VerfuegbareVersion = "", Meldung = problem }
            : ergebnis;

    /// <summary>Null while the catalog is young enough. An outage carries the network prefix: no session starts for it.</summary>
    internal static string? KatalogProblem(DateTime? stand, DateTime jetzt)
    {
        const string text = "winget konnte seinen Katalog nicht auffrischen – ob es ein Update gibt, ist unbekannt";
        if (stand is { } z && jetzt - z < QuelleHoechstalter) return null;
        return stand is { } alt && jetzt - alt < QuelleDefektNach
            ? CliAktualisierer.NetzGestoertMeldung + text + " (Stand " + alt.ToString("dd.MM. HH:mm") + ")."
            : text + " (letzter Stand: " + (stand?.ToString("dd.MM.yyyy HH:mm") ?? "unbekannt") + "). Die winget-Quelle ist wahrscheinlich defekt.";
    }

    /// <summary>The last successful refresh in "winget source list --name winget": the only line that is a timestamp.</summary>
    internal static DateTime? QuelleStand(string ausgabe)
        => System.Text.RegularExpressions.Regex.Match(ausgabe, @"\b(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})") is { Success: true } m
           && DateTime.TryParseExact(m.Groups[1].Value, "yyyy-MM-dd HH:mm:ss", System.Globalization.CultureInfo.InvariantCulture,
                                     System.Globalization.DateTimeStyles.None, out var zeit) ? zeit : null;

    private static (int Generation, string? Problem)? _katalog;

    /// <summary>Asked once per shared list: every card of the pass gets the same answer.</summary>
    private static async Task<string?> KatalogProblemAsync(IProgress<string> protokoll, CancellationToken abbruch)
    {
        await Reihe.WaitAsync(abbruch);
        try
        {
            var generation = Volatile.Read(ref _sammelLauf);
            if (_katalog is { } schon && schon.Generation == generation) return schon.Problem;
            var lauf = await WingetAsync("source list --name winget --disable-interactivity", TimeSpan.FromMinutes(1), abbruch);
            var stand = lauf.Abgelaufen || lauf.ExitCode != 0 ? null : QuelleStand(lauf.Ausgabe);
            var problem = KatalogProblem(stand, DateTime.Now);
            protokoll.Report("winget-Katalog nicht aufgefrischt, letzter Stand: " + (stand?.ToString("dd.MM.yyyy HH:mm") ?? "unbekannt")
                             + (problem is null ? " – jung genug." : " – zu alt."));
            _katalog = (generation, problem);
            return problem;
        }
        finally
        {
            Reihe.Release();
        }
    }

    /// <summary>Test seam for the read-only winget queries of a check.</summary>
    internal static Func<string, TimeSpan, CancellationToken, Task<BefehlErgebnis>> WingetAsync { get; set; }
        = (args, zeit, abbruch) => Kommandozeile.AusfuehrenAsync(Pfade.Winget, args, zeit, abbruch: abbruch);

    // ---------------- Rückfall auf die Windows-Deinstallationsliste (ARP) ----------------

    /// <summary>
    /// The registry decides whenever winget gave no package row: not found, unreadable or a
    /// failed list. A failed list must not slip through to "upgrade" (which can only end in
    /// 0x8A150014 for such a package); when ARP finds nothing either, winget's answer stays.
    /// </summary>
    private static bool ArpZustaendig(ProgrammEintrag eintrag, PruefErgebnis winget)
        => !string.IsNullOrWhiteSpace(eintrag.ArpName)
           && winget.Zustand is UpdateZustand.NichtInstalliert or UpdateZustand.Unbekannt or UpdateZustand.Fehler;

    /// <summary>Test seam: DisplayName/DisplayVersion pairs of the uninstall list whose name starts with the prefix.</summary>
    internal static Func<string, IEnumerable<(string Name, string Version)>> ArpEintraege { get; set; } = ArpAusRegistry;

    /// <summary>HKLM 64 + 32 bit and HKCU, filtered by name while walking; unreadable keys are skipped.</summary>
    private static IEnumerable<(string Name, string Version)> ArpAusRegistry(string praefix)
    {
        const string pfad = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall";
        var wurzeln = new[]
        {
            (Microsoft.Win32.RegistryHive.LocalMachine, Microsoft.Win32.RegistryView.Registry64),
            (Microsoft.Win32.RegistryHive.LocalMachine, Microsoft.Win32.RegistryView.Registry32),
            (Microsoft.Win32.RegistryHive.CurrentUser, Microsoft.Win32.RegistryView.Default),
        };
        var liste = new List<(string, string)>();
        foreach (var (hive, ansicht) in wurzeln)
        {
            try
            {
                using var basis = Microsoft.Win32.RegistryKey.OpenBaseKey(hive, ansicht);
                using var uninstall = basis.OpenSubKey(pfad);
                if (uninstall is null) continue;
                foreach (var name in uninstall.GetSubKeyNames())
                {
                    try
                    {
                        using var k = uninstall.OpenSubKey(name);
                        if (k?.GetValue("DisplayName") is string anzeige
                            && anzeige.StartsWith(praefix, StringComparison.OrdinalIgnoreCase)
                            && k.GetValue("DisplayVersion") is string version)
                            liste.Add((anzeige, version));
                    }
                    catch (Exception ex) when (ex is System.Security.SecurityException or IOException or UnauthorizedAccessException) { }
                }
            }
            catch (Exception ex) when (ex is System.Security.SecurityException or IOException or UnauthorizedAccessException) { }
        }
        return liste;
    }

    /// <summary>
    /// The highest ARP version whose DisplayName starts with the entry's arpName, ranked with the
    /// same compare as the check (<see cref="ProgrammEintrag.ArpVergleichAb"/>); "" when none.
    /// </summary>
    internal static string ArpVersion(ProgrammEintrag eintrag)
    {
        var praefix = eintrag.ArpName?.Trim() ?? "";
        if (praefix.Length == 0) return "";
        return ArpEintraege(praefix)
            .Where(e => e.Name.StartsWith(praefix, StringComparison.OrdinalIgnoreCase) && VersionsZeile.IsMatch(e.Version.Trim()))
            .Select(e => e.Version.Trim())
            .OrderByDescending(v => v, Comparer<string>.Create((a, b) => ArpVergleiche(a, b, eintrag.ArpVergleichAb)))
            .FirstOrDefault() ?? "";
    }

    /// <summary>
    /// winget correlates only one of several side-by-side installs (Windows SDK: 7705), Visual Studio may have brought a
    /// newer one (9457). An offer up to that one is no update: the fingerprint is the newest install and would not move,
    /// so installing it ended as "not verified".
    /// </summary>
    internal static PruefErgebnis SchonNeuerInstalliert(ProgrammEintrag eintrag, PruefErgebnis ergebnis, string arp)
        => arp.Length > 0 && ArpVergleiche(arp, ergebnis.VerfuegbareVersion, eintrag.ArpVergleichAb) >= 0
            ? ergebnis with
            {
                Zustand = UpdateZustand.Aktuell, InstallierteVersion = arp, VerfuegbareVersion = "",
                Meldung = "Auf dem neuesten Stand (" + arp + " ist schon installiert, winget bietet " + ergebnis.VerfuegbareVersion + ")."
            }
            : ergebnis;

    /// <summary>The registry walk off the calling (UI) thread.</summary>
    private static Task<string> ArpVersionAsync(ProgrammEintrag eintrag) => Task.Run(() => ArpVersion(eintrag));

    /// <summary>
    /// Compares from component <paramref name="ab"/> on (see <see cref="ProgrammEintrag.ArpVergleichAb"/>).
    /// When either side is too short to cut, both are compared whole -- never two different positions.
    /// </summary>
    internal static int ArpVergleiche(string installiert, string angebot, int ab)
    {
        if (ab <= 0 || installiert.Split('.').Length <= ab || angebot.Split('.').Length <= ab)
            return CliAktualisierer.Vergleiche(installiert, angebot);
        return CliAktualisierer.Vergleiche(VersionAb(installiert, ab), VersionAb(angebot, ab));
    }

    /// <summary>The version from component <paramref name="ab"/> on; unchanged for 0 or when too short.</summary>
    internal static string VersionAb(string version, int ab)
    {
        var teile = version.Split('.');
        return ab <= 0 || ab >= teile.Length ? version : string.Join(".", teile.Skip(ab));
    }

    private static readonly System.Text.RegularExpressions.Regex ShowVersion =
        new(@"^Version:\s*(\d+(?:\.\d+)+)\s*$", System.Text.RegularExpressions.RegexOptions.Multiline);

    /// <summary>The newest version "winget show" names ("Version:" in German and English); null when unreadable.</summary>
    internal static string? NeuesteVersion(string? showAusgabe)
        => showAusgabe is null ? null : ShowVersion.Match(showAusgabe) is { Success: true } m ? m.Groups[1].Value : null;

    /// <summary>
    /// winget cannot correlate the package: the registry says what is installed, "winget show"
    /// what is offered. Unreadable answers never become "current" -- they stay "unknown".
    /// </summary>
    private static async Task<PruefErgebnis> ArpPruefenAsync(ProgrammEintrag eintrag, PruefErgebnis winget,
                                                            IProgress<string> protokoll, CancellationToken abbruch)
    {
        var installiert = await ArpVersionAsync(eintrag);
        if (installiert.Length == 0)
        {
            protokoll.Report("Kein Eintrag „" + eintrag.ArpName!.Trim() + "“ in der Deinstallationsliste.");
            return winget;
        }
        protokoll.Report("winget ordnet das Paket nicht zu – Deinstallationsliste: „" + eintrag.ArpName!.Trim() + "“ " + installiert);

        var angebot = NeuesteVersion(await ShowAsync(eintrag, "", protokoll, abbruch));
        if (angebot is null)
            return new PruefErgebnis(UpdateZustand.Unbekannt, installiert,
                Meldung: "Installiert (" + installiert + "), die winget-Version war nicht lesbar – siehe Protokoll.", Protokoll: winget.Protokoll);

        return ArpVergleiche(installiert, angebot, eintrag.ArpVergleichAb) >= 0
            ? new PruefErgebnis(UpdateZustand.Aktuell, installiert, "",
                "Auf dem neuesten Stand (" + installiert + ", winget bietet " + angebot + ").", winget.Protokoll)
            : new PruefErgebnis(UpdateZustand.UpdateVerfuegbar, installiert, angebot,
                $"Neue Version {angebot} verfügbar (installiert {installiert}).", winget.Protokoll);
    }

    // ---------------- Festgelegter Installer-Typ ----------------

    /// <summary>
    /// Upper bound of the walk below the offer. Each version costs one "winget show" the first
    /// time only (cached), so the bound is generous: a whole release line without the pinned type
    /// (PowerShell 7.7.x as MSIX only) must not bring back the endless offer.
    /// </summary>
    internal const int TypSucheTiefe = 25;

    /// <summary>How long a "winget show" answer counts -- a manifest may be republished with an added installer.</summary>
    internal static TimeSpan TypCacheGueltig { get; set; } = TimeSpan.FromHours(6);

    /// <summary>(source|id|what) -> answer and time. Holds the type probes and the version lists.</summary>
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<string, (string Ausgabe, DateTime Zeit)> _showCache
        = new(StringComparer.OrdinalIgnoreCase);

    /// <summary>
    /// "winget list" offers the newest version whatever its installer types. With a pinned type
    /// (PowerShell: wix) winget installs the newest version that HAS that type -- PowerShell 7.7.0
    /// ships only as MSIX, so the install brought 7.6.10 and the list still offered 7.7.0: an
    /// endless "update available" that every pass would force-reinstall. The offer becomes the
    /// newest version with the pinned type (walking down from the offer to the installed version);
    /// when that is the installed one, the card is current. Any unreadable answer keeps the
    /// list's offer -- an error never turns into "current". See bugs/bug-cases/2026-11-11-*.
    /// </summary>
    private static async Task<PruefErgebnis> AngebotMitInstallerTypAsync(ProgrammEintrag eintrag, PruefErgebnis ergebnis,
                                                                        IProgress<string> protokoll, CancellationToken abbruch)
    {
        var typ = eintrag.WingetInstallerTyp!.Trim();
        var installiert = OhneOperator(ergebnis.InstallierteVersion);
        var angebot = ergebnis.VerfuegbareVersion;

        var hatTyp = await HatInstallerTypAsync(eintrag, angebot, typ, protokoll, abbruch);
        if (hatTyp != false) return ergebnis;

        var versionen = await ShowAsync(eintrag, "--versions", protokoll, abbruch);
        if (versionen is null) return ergebnis;

        var dazwischen = VersionenLesen(versionen)
            .Where(v => CliAktualisierer.Vergleiche(v, angebot) < 0 && CliAktualisierer.Vergleiche(v, installiert) > 0)
            .OrderByDescending(v => v, Comparer<string>.Create(CliAktualisierer.Vergleiche))
            .ToList();
        // "Current" needs every version in between checked; past the bound the list's offer stays.
        if (dazwischen.Count > TypSucheTiefe) return ergebnis;

        foreach (var v in dazwischen)
        {
            var treffer = await HatInstallerTypAsync(eintrag, v, typ, protokoll, abbruch);
            if (treffer is null) return ergebnis;
            if (treffer == true)
                return ergebnis with
                {
                    VerfuegbareVersion = v,
                    Meldung = $"Neue Version {v} verfügbar ({angebot} gibt es nicht als {typ})."
                };
        }

        protokoll.Report($"{angebot} hat keinen Installer vom Typ {typ} – {installiert} ist die neueste Fassung dieses Typs.");
        return ergebnis with
        {
            Zustand = UpdateZustand.Aktuell,
            VerfuegbareVersion = "",
            Meldung = $"Auf dem neuesten Stand ({angebot} gibt es nur ohne {typ}-Installer)."
        };
    }

    /// <summary>True/false from a readable "winget show"; null when the answer is not trustworthy.</summary>
    private static async Task<bool?> HatInstallerTypAsync(ProgrammEintrag eintrag, string version, string typ,
                                                         IProgress<string> protokoll, CancellationToken abbruch)
    {
        var schluessel = eintrag.WingetQuelle?.Trim() + "|" + eintrag.WingetId + "|" + version + "|" + typ;
        if (TypAntworten.Lesen(schluessel) is { } gemerkt) return gemerkt;
        if (await ShowAsync(eintrag, "--version " + version + " --installer-type " + typ, protokoll, abbruch) is not { } ausgabe) return null;
        var hat = HatInstaller(ausgabe);
        if (!QuelleVeraltet(ausgabe)) TypAntworten.Merken(schluessel, hat);
        return hat;
    }

    /// <summary>
    /// "Version V of the package has an installer of type T", kept across app starts: the memory cache died with every start,
    /// and the PowerShell card asked the same two questions each time. A yes stays true for a week; a no only as long as in
    /// memory (<see cref="TypCacheGueltig"/>), because a manifest may be republished with the installer added.
    /// </summary>
    internal static class TypAntworten
    {
        internal sealed record Antwort(bool Hat, DateTime Zeit);
        private static bool Gilt(Antwort a, DateTime jetzt) => jetzt - a.Zeit < (a.Hat ? TimeSpan.FromDays(7) : TypCacheGueltig);
        private static Dictionary<string, Antwort>? _alle;
        private static string Datei => Path.Combine(Pfade.BenutzerOrdner, "winget-typen.json");

        internal static bool? Lesen(string schluessel)
        {
            lock (Gueltigkeit) return Alle().TryGetValue(schluessel, out var a) && Gilt(a, DateTime.UtcNow) ? a.Hat : null;
        }

        internal static void Merken(string schluessel, bool hat, DateTime? zeit = null)
        {
            lock (Gueltigkeit)
            {
                var alle = Alle();
                foreach (var alt in alle.Where(p => !Gilt(p.Value, DateTime.UtcNow)).Select(p => p.Key).ToList()) alle.Remove(alt);
                alle[schluessel] = new Antwort(hat, zeit ?? DateTime.UtcNow);
                try { Dateien.Austauschen(Datei, System.Text.Json.JsonSerializer.Serialize(alle)); }
                catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { Diagnose.Gefangen(ex, "winget", Schwere.Debug); }
            }
        }

        /// <summary>Test seam: read the file again.</summary>
        internal static void Vergessen() { lock (Gueltigkeit) _alle = null; }

        private static readonly object Gueltigkeit = new();

        private static Dictionary<string, Antwort> Alle()
        {
            if (_alle is not null) return _alle;
            try
            {
                if (File.Exists(Datei)) _alle = System.Text.Json.JsonSerializer.Deserialize<Dictionary<string, Antwort>>(File.ReadAllText(Datei));
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or System.Text.Json.JsonException)
            {
                Diagnose.Gefangen(ex, "winget", Schwere.Debug);
            }
            return _alle ??= new Dictionary<string, Antwort>(StringComparer.OrdinalIgnoreCase);
        }
    }

    /// <summary>
    /// "winget show" for the package, cached for <see cref="TypCacheGueltig"/>; null on timeout,
    /// failure or a missing "[Id]" header (never cached). Runs inside <see cref="Reihe"/>.
    /// </summary>
    private static async Task<string?> ShowAsync(ProgrammEintrag eintrag, string zusatz, IProgress<string> protokoll, CancellationToken abbruch)
    {
        var args = $"show --id {eintrag.WingetId} --exact {zusatz} --disable-interactivity --accept-source-agreements" + QuellArgument(eintrag);
        if (_showCache.TryGetValue(args, out var alt) && DateTime.UtcNow - alt.Zeit < TypCacheGueltig) return alt.Ausgabe;

        await Reihe.WaitAsync(abbruch);
        try
        {
            protokoll.Report("winget " + args);
            var lauf = await WingetAsync(args, TimeSpan.FromMinutes(2), abbruch);
            protokoll.Report(lauf.Ausgabe);
            if (lauf.Abgelaufen || lauf.ExitCode != 0
                || !lauf.Ausgabe.Contains("[" + eintrag.WingetId + "]", StringComparison.OrdinalIgnoreCase))
                return null;
            if (!QuelleVeraltet(lauf.Ausgabe)) _showCache[args] = (lauf.Ausgabe, DateTime.UtcNow);
            return lauf.Ausgabe;
        }
        finally
        {
            Reihe.Release();
        }
    }

    private static readonly System.Text.RegularExpressions.Regex HashZeile =
        new(@"^\s+[^:\r\n]+:\s*[0-9a-f]{64}\s*$",
            System.Text.RegularExpressions.RegexOptions.IgnoreCase | System.Text.RegularExpressions.RegexOptions.Multiline);

    private static readonly System.Text.RegularExpressions.Regex Abschnitt =
        new(@"^\S[^\r\n]*:\s*$", System.Text.RegularExpressions.RegexOptions.Multiline);

    private static readonly System.Text.RegularExpressions.Regex VersionsZeile = new(@"^\d+(\.\d+)+$");

    /// <summary>
    /// Language-neutral: a selected installer prints "  &lt;label&gt;: &lt;sha256&gt;" in the installer
    /// section, the last top-level heading of "winget show"; "no applicable installer" is localized
    /// text with exit code 0 (measured, winget 1.29). Only that last section counts, so a hash in
    /// the release notes cannot pass for an installer.
    /// </summary>
    internal static bool HatInstaller(string showAusgabe)
    {
        var abschnitte = Abschnitt.Matches(showAusgabe);
        if (abschnitte.Count == 0) return false;
        return HashZeile.IsMatch(showAusgabe[abschnitte[^1].Index..]);
    }

    /// <summary>The version rows of "winget show --versions": lines that are a version number and nothing else.</summary>
    internal static List<string> VersionenLesen(string ausgabe)
        => ausgabe.Replace("\r", "").Split('\n').Select(z => z.Trim()).Where(z => VersionsZeile.IsMatch(z)).ToList();

    /// <summary>
    /// How winget is told which package: by id, or -- for packages winget only correlates by
    /// display name -- by name. See <see cref="ProgrammEintrag.WingetName"/>.
    /// </summary>
    internal static string Auswahl(ProgrammEintrag eintrag)
        => string.IsNullOrWhiteSpace(eintrag.WingetName)
            ? $"--id {eintrag.WingetId} --exact"
            : $"--name \"{eintrag.WingetName.Trim()}\"";

    /// <summary>Verb and package selection of the update run -- see <see cref="ProgrammEintrag.WingetUpdatePerInstall"/>.</summary>
    internal static string UpdateBefehl(ProgrammEintrag eintrag, bool perArp = false)
        => (eintrag.WingetUpdatePerInstall
               ? $"install --id {eintrag.WingetId} --exact --force"
               : perArp
                   ? $"install --id {eintrag.WingetId} --exact"
                   : "upgrade " + Auswahl(eintrag))
           + (string.IsNullOrWhiteSpace(eintrag.WingetInstallerTyp) ? "" : " --installer-type " + eintrag.WingetInstallerTyp.Trim());

    /// <summary>Something on this machine says the program is there, whatever winget answers.</summary>
    private static bool HierVorhanden(ProgrammEintrag eintrag)
        => eintrag.IstPaketApp || eintrag.AufDiesemRechnerVorhanden;

    /// <summary>
    /// winget keeps one lock on its sources; several runs at once only queue up inside it and
    /// can time out there. All checks share this one lane, everything else runs beside it.
    /// </summary>
    internal static readonly SemaphoreSlim Reihe = new(1, 1);

    private static string QuellArgument(ProgrammEintrag eintrag)
        => string.IsNullOrWhiteSpace(eintrag.WingetQuelle) ? "" : " --source " + eintrag.WingetQuelle.Trim();

    /// <summary>
    /// "winget list" for one package, limited to its source. Without a source winget also asks
    /// the Store for every query (measured: 46 s against 1 s). Should the package not be found
    /// in the named source after all, the slow query over all sources decides -- the fast path
    /// must never turn an installed program into "not installed".
    /// </summary>
    /// <param name="sammelNutzen">
    /// False for the fingerprint: the settle loop after an install polls it several times to wait
    /// for an installer child that is still working -- a cached list would answer all polls with
    /// the same snapshot and turn a late-finishing update into "not verified".
    /// </param>
    private static async Task<BefehlErgebnis> ListeAsync(ProgrammEintrag eintrag, IProgress<string>? protokoll, CancellationToken abbruch,
                                                        bool sammelNutzen = true)
    {
        var basis = $"list {Auswahl(eintrag)} --disable-interactivity --accept-source-agreements";
        var quelle = QuellArgument(eintrag);

        await Reihe.WaitAsync(abbruch);
        try
        {
            // Fast path: one shared "winget list --source winget" answers every card of a pass.
            if (sammelNutzen && await AusSammelabfrageAsync(eintrag, protokoll, abbruch) is { } schnell) return schnell;

            protokoll?.Report("winget " + basis + quelle);
            var lauf = await WingetAsync(basis + quelle, TimeSpan.FromMinutes(2), abbruch);
            protokoll?.Report(lauf.Ausgabe);

            var gefunden = !lauf.Abgelaufen && lauf.ExitCode == 0 && !MeldetKeinPaket(lauf.Ausgabe)
                           && TabellenZeile(lauf.Ausgabe, eintrag.WingetId ?? "") is not null;
            if (quelle.Length == 0 || gefunden) return lauf;

            // A failed run is a failed run -- asking again more slowly does not repair it. And
            // "not found" is believed when nothing on this machine says otherwise.
            var keinPaket = lauf.ExitCode == KeinPaketGefunden || (lauf.ExitCode == 0 && !lauf.Abgelaufen);
            if (!keinPaket || !HierVorhanden(eintrag)) return lauf;

            protokoll?.Report("In der Quelle „" + eintrag.WingetQuelle + "“ nicht eindeutig – Abfrage über alle Quellen: winget " + basis);
            lauf = await WingetAsync(basis, TimeSpan.FromMinutes(3), abbruch);
            protokoll?.Report(lauf.Ausgabe);
            return lauf;
        }
        finally
        {
            Reihe.Release();
        }
    }

    // ---------------- Sammelabfrage ----------------

    /// <summary>How long one shared list answers the cards of a check pass.</summary>
    internal static TimeSpan SammelGueltig { get; set; } = TimeSpan.FromSeconds(90);

    private static BefehlErgebnis? _sammel;
    private static DateTime _sammelZeit;
    private static int _generation;
    private static int _sammelGeneration = -1;

    /// <summary>Counts the shared lists really fetched; the catalog's age is asked once for each.</summary>
    private static int _sammelLauf;

    /// <summary>A failed shared list is not asked again by every card behind it: 35 cards × 3 min time limit would block winget for hours.</summary>
    private static (BefehlErgebnis Lauf, DateTime Zeit, int Generation)? _sammelFehler;
    internal static TimeSpan SammelFehlerGueltig { get; set; } = TimeSpan.FromSeconds(60);

    /// <summary>Every winget install makes the shared list void -- the re-check must see the new version.</summary>
    internal static void SammelVerwerfen() => Interlocked.Increment(ref _generation);

    /// <summary>
    /// Thirty single "winget list --id" calls in a row took most of a check pass (each one opens
    /// winget's source index anew). One "winget list --source winget" holds every correlated
    /// package; each card picks its own rows from it. Only entries with the default source use it; a
    /// package missing from the table, or a failed list, falls back to the single query, so the fast
    /// path can never turn "installed" into anything else. After a time limit the cards behind it get
    /// that answer ("unknown") instead of running into the same limit one by one. Runs inside <see cref="Reihe"/>.
    /// </summary>
    private static async Task<BefehlErgebnis?> AusSammelabfrageAsync(ProgrammEintrag eintrag, IProgress<string>? protokoll,
                                                                     CancellationToken abbruch)
    {
        if (string.IsNullOrWhiteSpace(eintrag.WingetId)
            || !string.Equals(eintrag.WingetQuelle?.Trim(), "winget", StringComparison.OrdinalIgnoreCase))
            return null;

        var generation = Volatile.Read(ref _generation);
        if (_sammel is null || _sammelGeneration != generation || DateTime.UtcNow - _sammelZeit > SammelGueltig)
        {
            if (_sammelFehler is { } fehler && fehler.Generation == generation && DateTime.UtcNow - fehler.Zeit < SammelFehlerGueltig)
                return fehler.Lauf.Abgelaufen ? fehler.Lauf : null;

            var args = "list --source winget --disable-interactivity --accept-source-agreements";
            var lauf = await WingetAsync(args, TimeSpan.FromMinutes(3), abbruch);
            Protokollierung.Schreiben("winget", "Sammelabfrage winget " + args + " -> Code " + Code(lauf.ExitCode)
                                                + (lauf.Abgelaufen ? " (Zeitlimit)" : "")
                                                + (QuelleVeraltet(lauf.Ausgabe) ? " – Katalog nicht aufgefrischt" : ""));
            if (lauf.Abgelaufen || lauf.ExitCode != 0)
            {
                _sammel = null;
                if (!lauf.Abgebrochen) _sammelFehler = (lauf, DateTime.UtcNow, generation);
                return lauf.Abgelaufen ? lauf : null;
            }
            _sammelFehler = null;
            _sammelLauf++;
            _sammel = lauf;
            _sammelZeit = DateTime.UtcNow;
            _sammelGeneration = generation;
        }

        var zeilen = SammelZeilen(_sammel.Ausgabe, eintrag.WingetId, eintrag.WingetName);
        if (zeilen.Length == 0)
        {
            // Counted in the log, so a later look can tell whether the fast path really carries.
            Protokollierung.Schreiben("winget", "Sammelabfrage ohne Zeile für " + eintrag.WingetId + " – Einzelabfrage.");
            return null;
        }
        if (QuelleVeraltet(_sammel.Ausgabe))   // carried along: the card must not read "current" from an old catalog
            zeilen = _sammel.Ausgabe.Replace("\r", "").Split('\n').First(QuelleVeraltet).Trim() + "\n" + zeilen;
        protokoll?.Report("winget list (Sammelabfrage) " + eintrag.WingetId + ":\n" + zeilen);
        return new BefehlErgebnis(0, zeilen, false);
    }

    /// <summary>
    /// The rows of one package from the shared table; empty when it is not in it. With a display name only rows that carry
    /// it: an MSIX "PowerShell" beside the MSI has the same id, and its 7.7 would pass for the installed MSI version.
    /// </summary>
    internal static string SammelZeilen(string ausgabe, string id, string? name = null)
    {
        var treffer = ausgabe.Replace("\r", "").Split('\n').Where(z => ZeileLesen(z, id) is not null
            && (string.IsNullOrWhiteSpace(name) || z[..z.IndexOf(id, StringComparison.OrdinalIgnoreCase)].Contains(name.Trim(), StringComparison.OrdinalIgnoreCase)))
            .ToList();
        return treffer.Count == 0 ? "" : string.Join("\n", treffer);
    }

    /// <summary>winget's exit code for "no installed package matches" (measured with v1.29).</summary>
    internal const int KeinPaketGefunden = unchecked((int)0x8A150014);

    /// <summary>winget's exit code for "installed, no applicable upgrade".</summary>
    internal const int KeinAnwendbaresUpgrade = unchecked((int)0x8A15002B);

    /// <summary>
    /// Process failures first: a timed-out or failed run has no package row either, and used to
    /// read as "not installed". Only winget's own "no package found" answer means that.
    /// </summary>
    internal static PruefErgebnis ListeAuswerten(BefehlErgebnis lauf, string id, bool hierVorhanden = false, string? dateiVersion = null)
    {
        if (lauf.Abgelaufen)
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: "winget hat das Zeitlimit überschritten – der Stand ist unbekannt.", Protokoll: lauf.Ausgabe);

        var keinPaket = lauf.ExitCode == KeinPaketGefunden || (lauf.ExitCode == 0 && MeldetKeinPaket(lauf.Ausgabe));

        // The program file is right there: winget merely cannot correlate it. "Not installed"
        // would be a plain lie on the card -- exactly what the PowerShell card used to say.
        if (keinPaket && hierVorhanden)
            return new PruefErgebnis(UpdateZustand.Unbekannt,
                Meldung: "Installiert, aber winget ordnet es dem Paket nicht zu – im Katalog „wingetName“ setzen.",
                Protokoll: lauf.Ausgabe);

        if (keinPaket)
            return new PruefErgebnis(UpdateZustand.NichtInstalliert,
                Meldung: "Nicht über winget installiert.", Protokoll: lauf.Ausgabe);

        if (lauf.ExitCode != 0)
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: "winget endete mit Code " + Code(lauf.ExitCode) + " – der Stand ist unbekannt.", Protokoll: lauf.Ausgabe);

        var zeile = TabellenZeile(lauf.Ausgabe, id);
        if (zeile is null)
            // A clean run without the package row means the output shape changed, not that the
            // program is missing -- saying "not installed" there would be a lie.
            return new PruefErgebnis(UpdateZustand.Unbekannt,
                Meldung: "winget-Ausgabe war nicht lesbar – siehe Protokoll.", Protokoll: lauf.Ausgabe);

        var (installiert, verfuegbar) = zeile.Value;
        if (string.IsNullOrWhiteSpace(installiert))
            return new PruefErgebnis(UpdateZustand.Unbekannt,
                Meldung: "winget nannte keine installierte Version – siehe Protokoll.", Protokoll: lauf.Ausgabe);

        // The table is compared as is: Git's "2.56.1" against "2.56.1.2" is a real update (the
        // former shortcut "a shortened installed version is the offered one" hid it, and Android
        // Studio 2026.2.1 against 2026.2.3.6, from 14.10. to 12.12.2026). Only an exact version
        // file (Android Studio: "2026.2.1" where the table says "2026.2") lets the offer's extra
        // build digits ("2026.2.1.8") count as the same release.
        var genau = !string.IsNullOrWhiteSpace(dateiVersion);
        if (genau) installiert = Genauer(dateiVersion!, OhneOperator(installiert));
        var zustand = string.IsNullOrWhiteSpace(verfuegbar) || verfuegbar == installiert
                      || (genau && verfuegbar.StartsWith(installiert + ".", StringComparison.Ordinal))
            ? UpdateZustand.Aktuell
            : UpdateZustand.UpdateVerfuegbar;

        return new PruefErgebnis(zustand, installiert, verfuegbar,
            zustand == UpdateZustand.Aktuell ? "Auf dem neuesten Stand." : $"Neue Version {verfuegbar} verfügbar.",
            lauf.Ausgabe);
    }

    /// <summary>
    /// The more exact of version file and winget table: the file for "2026.2" → "2026.2.1", the table for "2026.2.3" →
    /// "2026.2.3.6". Android Studio registers the patch since December 2026; reading only the file hid 2026.2.3.7.
    /// </summary>
    internal static string Genauer(string datei, string tabelle)
        => tabelle.StartsWith(datei + ".", StringComparison.Ordinal) ? tabelle : datei;

    public async Task<PruefErgebnis> AktualisierenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        if (!File.Exists(Pfade.Winget))
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "winget wurde nicht gefunden.");

        // "upgrade" can only answer 0x8A150014 for a package winget does not correlate. With an ARP
        // name the registry decides: current = nothing to do, older = "install", unreadable = stop.
        var perArp = false;
        if (!string.IsNullOrWhiteSpace(eintrag.ArpName))
        {
            var winget = ListeAuswerten(await ListeAsync(eintrag, protokoll, abbruch), eintrag.WingetId ?? "", HierVorhanden(eintrag), DateiVersion(eintrag));
            if (ArpZustaendig(eintrag, winget))
            {
                var arp = await ArpPruefenAsync(eintrag, winget, protokoll, abbruch);
                if (arp.Zustand == UpdateZustand.Aktuell)
                    return arp with { Meldung = "War bereits aktuell – kein Update nötig. " + arp.Meldung };
                if (arp.Zustand != UpdateZustand.UpdateVerfuegbar)
                    return arp with { Zustand = UpdateZustand.Fehler, Meldung = "Installierte Version nicht sicher lesbar – nichts installiert. " + arp.Meldung };
                perArp = true;
            }
        }

        var args = UpdateBefehl(eintrag, perArp) + " --silent --disable-interactivity "
                 + "--accept-source-agreements --accept-package-agreements" + QuellArgument(eintrag);
        protokoll.Report($"winget {args}");

        SammelVerwerfen();
        BefehlErgebnis lauf;
        // winget refuses user-scope packages from an elevated app (0x8A15007D): those run with the
        // user's own unelevated token. See bugs/bug-cases/2026-12-10-*-0x8A15007D-*.
        var ohneErhoehung = Rechte.IstErhoeht && IstBenutzerPaket(eintrag);
        if (ohneErhoehung) protokoll.Report("Paket liegt im Benutzerbereich – winget läuft ohne Administratorrechte.");
        try
        {
            Task<BefehlErgebnis> Starten() => Kommandozeile.AusfuehrenAsync(
                Pfade.Winget, args, TimeSpan.FromMinutes(eintrag.ZeitlimitMinuten), abbruch: abbruch,
                lebenszeichen: () => DownloadGroesse(eintrag.WingetId), ohneErhoehung: ohneErhoehung);

            lauf = await Starten();
            protokoll.Report(lauf.Ausgabe);

            // Exactly one switch, never a loop: a second refusal ends with a plain message below.
            if (!ohneErhoehung && Rechte.IstErhoeht && NurImBenutzerbereich(lauf))
            {
                protokoll.Report("winget lehnt das Benutzer-Paket aus dem Administratorkontext ab – wiederhole ohne Administratorrechte …");
                ohneErhoehung = true;
                if (!string.IsNullOrWhiteSpace(eintrag.WingetId))
                {
                    BenutzerbereichGemerkt.TryAdd(eintrag.WingetId, true);
                    ErhoehungGemerkt.TryRemove(eintrag.WingetId, out _);
                }
                lauf = await Starten();
                protokoll.Report(lauf.Ausgabe);
            }
            // The other direction: a leftover Packages folder made a machine-scope package run
            // unelevated, or the unelevated start itself failed -- the elevated run is tried once.
            else if (ohneErhoehung && (OhneErhoehungNichtGestartet(lauf)
                                       || (Kommandozeile.UnsauberesEnde(lauf) is null && StoreAktualisierer.BrauchtRechte(lauf.Ausgabe))))
            {
                protokoll.Report("Ohne Administratorrechte ging es nicht – wiederhole mit Administratorrechten …");
                // Only a real "needs rights" answer says something about the package; a start
                // failure (no shell) does not, so it must not pin the package to the elevated path.
                var brauchtRechte = !OhneErhoehungNichtGestartet(lauf);
                ohneErhoehung = false;
                if (!string.IsNullOrWhiteSpace(eintrag.WingetId))
                {
                    BenutzerbereichGemerkt.TryRemove(eintrag.WingetId, out _);
                    if (brauchtRechte) ErhoehungGemerkt.TryAdd(eintrag.WingetId, true);
                }
                lauf = await Starten();
                protokoll.Report(lauf.Ausgabe);
            }

            // A failed download changed nothing yet; a DNS or connection blip (hotel WLAN, VPN
            // switching over) is usually gone a little later. See bugs/bug-cases/2026-11-02-*.
            for (var versuch = 2; versuch <= NetzVersuche && IstNetzfehler(lauf); versuch++)
            {
                var pause = NetzPause(versuch);
                protokoll.Report("Netzfehler beim Download (" + Code(lauf.ExitCode) + ") – Versuch " + versuch + " von "
                                 + NetzVersuche + " in " + (int)pause.TotalSeconds + " s …");
                await Task.Delay(pause, abbruch);
                await InstallerInDenCacheLadenAsync(eintrag, lauf.Ausgabe, protokoll, abbruch);
                abbruch.ThrowIfCancellationRequested();
                lauf = await Starten();
                protokoll.Report(lauf.Ausgabe);
            }
        }
        finally
        {
            // Also after: a list taken while the installer ran would still show the old version.
            SammelVerwerfen();
        }

        if (Kommandozeile.UnsauberesEnde(lauf) is { } unsauber) return unsauber;

        // winget itself was torn down after it had handed the package to Windows Installer
        // (PowerShell 7.6.10, 18.11.2026: 0xC000013A while the MSI replaced pwsh). msiexec runs on
        // as a service and finished 16 s later -- reading the version at once reported a false
        // failure. Wait for the installer, then the chain's own re-check decides (fail-closed).
        if (WaehrendInstallationBeendet(lauf, WindowsInstaller.SicherLaeuft()))
        {
            protokoll.Report("winget wurde während der Installation beendet (" + Code(lauf.ExitCode)
                             + ") – warte, bis der Windows Installer fertig ist …");
            var fertig = await WindowsInstaller.AbwartenAsync(TimeSpan.FromMinutes(eintrag.ZeitlimitMinuten), abbruch);
            // A list taken during the wait still shows the old version.
            SammelVerwerfen();
            if (!fertig)
                return new PruefErgebnis(UpdateZustand.Fehler,
                    Meldung: "winget wurde während der Installation beendet (" + Code(lauf.ExitCode) + "), der Windows Installer arbeitet nach "
                             + (int)WindowsInstaller.HoechsteWartezeit.TotalMinutes + " min noch – nicht erneut starten, später prüfen.",
                    Protokoll: lauf.Ausgabe);
            protokoll.Report("Windows Installer ist fertig – die Nachprüfung entscheidet.");
            return new PruefErgebnis(UpdateZustand.Fertig,
                Meldung: "winget wurde während der Installation beendet (" + Code(lauf.ExitCode) + "); das Ergebnis zeigt die Nachprüfung.",
                Protokoll: lauf.Ausgabe);
        }

        // A manifest that names one version but downloads another installs the old one again.
        // Only checked where a vendor installer is configured: other packages may legitimately
        // name their installer files differently (dependencies, own numbering).
        if (!string.IsNullOrWhiteSpace(eintrag.HerstellerInstallerUrl)
            && FalscherInstaller(lauf.Ausgabe, eintrag.WingetId ?? "") is { } falsch)
        {
            protokoll.Report("winget-Manifest " + falsch.Angeboten + " liefert den Installer von " + falsch.Geladen + ".");
            return await HerstellerInstallerAsync(eintrag, falsch.Angeboten, protokoll, abbruch);
        }

        // Nothing to do is not a failure: the card must say "current", not show a red band.
        if (IstNichtsZuTun(lauf))
            return new PruefErgebnis(UpdateZustand.Aktuell, Meldung: "War bereits aktuell – kein Upgrade nötig.", Protokoll: lauf.Ausgabe);

        // Files in use (pwsh, node): the installer replaced what it could and finishes on reboot.
        // That is a pending update, not a failure.
        if (BrauchtNeustart(lauf))
        {
            return new PruefErgebnis(UpdateZustand.Fertig,
                Meldung: "Installiert – wird nach dem nächsten Neustart des PCs vollständig übernommen.",
                Protokoll: lauf.Ausgabe, ErstNachNeustart: true);
        }

        // Some manifests forbid upgrades through winget (Android Studio). Saying so beats a hex code.
        if (NurUeberHersteller(lauf))
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: eintrag.Name + " lässt sich nicht über winget aktualisieren – das Update im Programm selbst starten.",
                Protokoll: lauf.Ausgabe);

        if (lauf.ExitCode is InstallationInBenutzung or DateiInBenutzung)
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: eintrag.Name + " ist gerade in Benutzung – schließen und erneut aktualisieren.",
                Protokoll: lauf.Ausgabe);

        if (IstNetzfehler(lauf))
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: CliAktualisierer.NetzGestoertMeldung + eintrag.Name + " ließ sich nicht laden (" + Code(lauf.ExitCode) + ", "
                         + NetzVersuche + " Versuche). Die installierte Version bleibt unverändert – später oder in einem anderen Netz erneut versuchen.",
                Protokoll: lauf.Ausgabe);

        // Before BrauchtRechte: its "Administratorrechte" would match and wrongly advise elevating.
        if (OhneErhoehungNichtGestartet(lauf))
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: "winget ließ sich nicht ohne Administratorrechte starten: "
                         + lauf.Ausgabe[Kommandozeile.OhneErhoehungStartFehler.Length..].Trim()
                         + " Die Zentrale ohne „Immer als Administrator“ starten oder winget im normalen Terminal ausführen.",
                Protokoll: lauf.Ausgabe);

        if (NurImBenutzerbereich(lauf))
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: eintrag.Name + " liegt im Benutzerbereich, und winget lehnte das Update aus dem Administratorkontext ab ("
                         + Code(lauf.ExitCode) + "), auch nach dem Wechsel des Startwegs – die Zentrale ohne "
                         + "„Immer als Administrator“ starten oder winget im normalen Terminal ausführen.",
                Protokoll: lauf.Ausgabe);

        // The installer's own log names who holds its files -- far more useful than the hex code.
        if (lauf.ExitCode != 0 && InstallerSperre.Meldung(eintrag, lauf.Ausgabe) is { } sperre)
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: sperre, Protokoll: lauf.Ausgabe);

        if (lauf.ExitCode != 0)
        {
            var grund = StoreAktualisierer.BrauchtRechte(lauf.Ausgabe)
                ? "Dafür fehlen Administratorrechte – oben auf „Als Administrator neu starten“ klicken."
                : "winget endete mit Code " + Code(lauf.ExitCode) + ".";
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: grund, Protokoll: lauf.Ausgabe);
        }

        // Some installers (Claude Desktop) only stage the update and swap it in on next launch.
        if (lauf.Ausgabe.Contains("Restart the application", StringComparison.OrdinalIgnoreCase)
            || lauf.Ausgabe.Contains("Starten Sie die Anwendung neu", StringComparison.OrdinalIgnoreCase))
        {
            return new PruefErgebnis(UpdateZustand.Fertig,
                Meldung: "Installiert – wird beim nächsten Start von " + eintrag.Name + " übernommen.",
                Protokoll: lauf.Ausgabe, ErstNachNeustart: true);
        }

        return new PruefErgebnis(UpdateZustand.Fertig, Meldung: "Update installiert.", Protokoll: lauf.Ausgabe);
    }

    // Language-neutral: "Found …/Gefunden … [Id] Version x" and any installer URL in the output.
    private static readonly System.Text.RegularExpressions.Regex DownloadMuster =
        new(@"https?://\S*?[-_](\d+\.\d+\.\d+)\.(?:exe|msi|msix|zip)\b",
            System.Text.RegularExpressions.RegexOptions.IgnoreCase);

    /// <summary>The offered and the downloaded version, when the installer file name contradicts the offer.</summary>
    internal static (string Angeboten, string Geladen)? FalscherInstaller(string ausgabe, string wingetId)
    {
        var angebot = System.Text.RegularExpressions.Regex.Match(ausgabe,
            @"\[" + System.Text.RegularExpressions.Regex.Escape(wingetId) + @"\]\s+\S+\s+(\d+\.\d+\.\d+)",
            System.Text.RegularExpressions.RegexOptions.IgnoreCase);
        var download = DownloadMuster.Match(ausgabe);
        if (!angebot.Success || !download.Success) return null;
        var (a, d) = (angebot.Groups[1].Value, download.Groups[1].Value);
        return a == d ? null : (a, d);
    }

    /// <summary>Downloads the vendor installer for the offered version and runs it silently.</summary>
    private static async Task<PruefErgebnis> HerstellerInstallerAsync(ProgrammEintrag eintrag, string version,
                                                                      IProgress<string> protokoll, CancellationToken abbruch)
    {
        var url = eintrag.HerstellerInstallerUrl!.Replace("{version}", version);
        var ordner = Directory.CreateDirectory(Path.Combine(Pfade.BenutzerOrdner, "downloads", Guid.NewGuid().ToString("N")));
        var ziel = Path.Combine(ordner.FullName, eintrag.Id + "-" + version + ".exe");
        protokoll.Report("Lade den Installer direkt vom Hersteller: " + url);

        var laden = await CurlLadenAsync(url, ziel, eintrag, abbruch);
        if (Kommandozeile.UnsauberesEnde(laden) is { } unsauber) return unsauber;
        if (laden.ExitCode != 0 || !File.Exists(ziel))
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: "Der Hersteller-Download ist fehlgeschlagen (curl Code " + laden.ExitCode + ").", Protokoll: laden.Ausgabe);

        // Never run an unverified download: a valid Authenticode signature is required.
        var signatur = await Kommandozeile.AusfuehrenAsync("powershell.exe",
            "-NoProfile -Command \"$s = Get-AuthenticodeSignature -LiteralPath '" + ziel + "'; $s.Status; $s.SignerCertificate.Subject\"",
            TimeSpan.FromMinutes(2), abbruch: abbruch);
        protokoll.Report("Signatur: " + signatur.Ausgabe.Trim());
        if (!signatur.Ausgabe.TrimStart().StartsWith("Valid", StringComparison.OrdinalIgnoreCase))
        {
            try { ordner.Delete(true); } catch { /* best effort */ }
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: "Der Hersteller-Installer hat keine gültige Signatur – nicht ausgeführt.", Protokoll: signatur.Ausgabe);
        }

        protokoll.Report(Path.GetFileName(ziel) + " " + eintrag.HerstellerInstallerArgumente);
        var lauf = await Kommandozeile.AusfuehrenAsync(ziel, eintrag.HerstellerInstallerArgumente ?? "",
            TimeSpan.FromMinutes(eintrag.ZeitlimitMinuten), abbruch: abbruch);
        protokoll.Report(lauf.Ausgabe);
        try { ordner.Delete(true); } catch { /* one-off folder, harmless if left behind */ }
        SammelVerwerfen();

        if (Kommandozeile.UnsauberesEnde(lauf) is { } abbruchEnde) return abbruchEnde;
        if (lauf.ExitCode != 0)
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: "Der Hersteller-Installer endete mit Code " + lauf.ExitCode + ".", Protokoll: lauf.Ausgabe);
        return new PruefErgebnis(UpdateZustand.Fertig,
            Meldung: "Über den Hersteller-Installer aktualisiert (der winget-Eintrag war fehlerhaft).", Protokoll: lauf.Ausgabe);
    }

    /// <summary>
    /// The installed version. For packaged apps Get-AppxPackage is both faster and more truthful
    /// than the winget table, because it reads the registration rather than a correlation.
    /// </summary>
    public async Task<string> FingerabdruckAsync(ProgrammEintrag eintrag, CancellationToken abbruch)
    {
        if (!string.IsNullOrWhiteSpace(eintrag.AppxName))
        {
            var appx = StoreAktualisierer.AppxAuswerten(
                await Kommandozeile.AusfuehrenAsync("powershell.exe", StoreAktualisierer.AppxBefehl(eintrag.AppxName),
                    TimeSpan.FromMinutes(2), abbruch: abbruch));
            if (!appx.Erfolg) Protokollierung.Schreiben(eintrag.Id, "Fingerabdruck unbekannt: " + appx.Problem);
            return appx.Version;
        }

        // One scheme for every fingerprint of the chain: ARP writes 10.1.x where winget writes
        // 10.0.x, so mixing the two would look like movement although nothing changed.
        if (!string.IsNullOrWhiteSpace(eintrag.ArpName) && await ArpVersionAsync(eintrag) is { Length: > 0 } arp)
            return arp;

        if (!File.Exists(Pfade.Winget)) return "";

        // A fingerprint marks a moment of an update chain (before, settle polls): the check that
        // follows it must see that same moment too, not a shared list from before.
        SammelVerwerfen();
        var lauf = await ListeAsync(eintrag, null, abbruch, sammelNutzen: false);
        var (wert, problem) = ListenFingerabdruck(lauf, eintrag.WingetId ?? "");
        if (problem is not null) Protokollierung.Schreiben(eintrag.Id, "Fingerabdruck unbekannt: " + problem);
        // The exact version file moves on an update the coarse table does not show ("2026.2" stays), the table on a patch
        // the file does not name. Same choice as the check, so both always speak of the same state.
        return DateiVersion(eintrag) is { Length: > 0 } datei ? (wert.Length == 0 ? "" : Genauer(datei, OhneOperator(wert))) : wert;
    }

    /// <summary>
    /// The installed version from the card's exact version file (<see cref="ProgrammEintrag.VersionsDatei"/>);
    /// "" when the card has none or the file is missing or unreadable -- then the winget table decides.
    /// </summary>
    internal static string DateiVersion(ProgrammEintrag eintrag)
    {
        if (string.IsNullOrWhiteSpace(eintrag.VersionsDatei) || string.IsNullOrWhiteSpace(eintrag.VersionsDateiMuster)) return "";
        try
        {
            var pfad = Environment.ExpandEnvironmentVariables(eintrag.VersionsDatei);
            if (!File.Exists(pfad)) return "";
            var treffer = System.Text.RegularExpressions.Regex.Match(File.ReadAllText(pfad), eintrag.VersionsDateiMuster);
            return treffer.Success && treffer.Groups.Count > 1 ? treffer.Groups[1].Value.Trim() : "";
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or ArgumentException or System.Text.RegularExpressions.RegexMatchTimeoutException)
        {
            Protokollierung.Schreiben(eintrag.Id, "Versionsdatei nicht lesbar: " + e.Message);
            return "";
        }
    }

    /// <summary>
    /// A card that names a version file but cannot read it has no exact state: falling back to the
    /// coarse table would offer Android Studio's "2026.2" against "2026.2.1.8" as an update forever,
    /// with an "install --force" in every batch run. Unknown instead -- that also blocks the forced
    /// reinstall (<see cref="UpdateKette.PerInstallOhneAngebot"/>).
    /// </summary>
    internal static PruefErgebnis MitVersionsdatei(ProgrammEintrag eintrag, PruefErgebnis ergebnis, string dateiVersion)
        => !string.IsNullOrWhiteSpace(eintrag.VersionsDatei) && string.IsNullOrWhiteSpace(dateiVersion)
           && ergebnis.Zustand is (UpdateZustand.Aktuell or UpdateZustand.UpdateVerfuegbar)
            ? ergebnis with
            {
                Zustand = UpdateZustand.Unbekannt,
                Meldung = "Versionsdatei " + eintrag.VersionsDatei + " nicht lesbar – der genaue Stand ist unbekannt, es wird nichts installiert."
            }
            : ergebnis;

    /// <summary>The installed version from a list run -- only from a clean run, never a guess.</summary>
    internal static (string Fingerabdruck, string? Problem) ListenFingerabdruck(BefehlErgebnis lauf, string id)
    {
        if (lauf.Abgelaufen) return ("", "winget list hat das Zeitlimit überschritten.");
        if (lauf.ExitCode == KeinPaketGefunden) return ("", "winget findet das Paket nicht.");
        if (lauf.ExitCode != 0) return ("", "winget list endete mit Code " + Code(lauf.ExitCode) + ".");
        var installiert = TabellenZeile(lauf.Ausgabe, id)?.Installiert ?? "";
        return string.IsNullOrWhiteSpace(installiert) ? ("", "winget list lieferte keine lesbare Version.") : (installiert, null);
    }

    /// <summary>
    /// winget: "The requested operation is not allowed from an admin context for packages installed
    /// in user scope" -- an elevated app touching a user-scope package (bat, shellcheck, 10.12.2026).
    /// </summary>
    internal const int AdminKontextBenutzerbereich = unchecked((int)0x8A15007D);

    /// <summary>Packages winget refused from the admin context -- start unelevated for the rest of this app run.</summary>
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<string, bool> BenutzerbereichGemerkt
        = new(StringComparer.OrdinalIgnoreCase);

    /// <summary>The run was refused only because it ran elevated on a user-scope package (code or words, EN/DE).</summary>
    internal static bool NurImBenutzerbereich(BefehlErgebnis lauf)
        => !lauf.Abgelaufen && !lauf.Abgebrochen && lauf.BeendenProblem is null
           && (lauf.ExitCode == AdminKontextBenutzerbereich
               || lauf.Ausgabe.Contains("admin context for packages installed in user scope", StringComparison.OrdinalIgnoreCase)
               || lauf.Ausgabe.Contains("Administratorkontext für Pakete nicht zulässig", StringComparison.OrdinalIgnoreCase));

    /// <summary>The unelevated child never started (no shell, seclogon off, cmd-sensitive arguments).</summary>
    internal static bool OhneErhoehungNichtGestartet(BefehlErgebnis lauf)
        => lauf.ExitCode == -1 && lauf.Ausgabe.StartsWith(Kommandozeile.OhneErhoehungStartFehler, StringComparison.Ordinal);

    /// <summary>
    /// Installed in user scope: refused once before, or a portable package winget unpacked into
    /// %LOCALAPPDATA%\Microsoft\WinGet\Packages\&lt;Id&gt;_&lt;Source&gt;.
    /// </summary>
    /// <remarks>
    /// The same predicate decides the start path and the card badge. <paramref name="frisch"/>
    /// re-reads the folder (start decision); the cards may use a listing up to
    /// <see cref="OrdnerCacheDauer"/> old and are refreshed after each check and run.
    /// </remarks>
    internal static bool IstBenutzerPaket(ProgrammEintrag eintrag, bool frisch = true)
        => !string.IsNullOrWhiteSpace(eintrag.WingetId)
           && IstBenutzerPaket(eintrag.WingetId,
                               BenutzerbereichGemerkt.ContainsKey(eintrag.WingetId),
                               ErhoehungGemerkt.ContainsKey(eintrag.WingetId),
                               () => PaketOrdner(frisch));

    /// <summary>
    /// Pure decision: a remembered "needs elevation" beats everything (a leftover folder of a
    /// machine-scope package); then a remembered refusal; only then the folder listing, read lazily.
    /// </summary>
    internal static bool IstBenutzerPaket(string wingetId, bool gemerkt, bool erhoehungGemerkt,
                                          Func<IEnumerable<string>> ordnerNamen)
        => !erhoehungGemerkt
           && (gemerkt || ordnerNamen().Any(n => n.StartsWith(wingetId + "_", StringComparison.OrdinalIgnoreCase)));

    /// <summary>Packages that failed unelevated with "needs rights" and then ran elevated -- for the rest of this app run.</summary>
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<string, bool> ErhoehungGemerkt
        = new(StringComparer.OrdinalIgnoreCase);

    private static readonly TimeSpan OrdnerCacheDauer = TimeSpan.FromSeconds(30);
    private static readonly object OrdnerSperre = new();
    private static string[] _ordnerNamen = Array.Empty<string>();
    private static DateTime _ordnerGelesen = DateTime.MinValue;

    /// <summary>Folder names under %LOCALAPPDATA%\Microsoft\WinGet\Packages; empty when unreadable.</summary>
    private static string[] PaketOrdner(bool frisch)
    {
        lock (OrdnerSperre)
        {
            if (!frisch && DateTime.UtcNow - _ordnerGelesen < OrdnerCacheDauer) return _ordnerNamen;
            try
            {
                var pakete = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                                          "Microsoft", "WinGet", "Packages");
                _ordnerNamen = Directory.Exists(pakete)
                    ? Directory.EnumerateDirectories(pakete).Select(Path.GetFileName).OfType<string>().ToArray()
                    : Array.Empty<string>();
            }
            catch (Exception diagAusnahme)
            {
                Diagnose.Gefangen(diagAusnahme, "winget", Schwere.Debug);
                _ordnerNamen = Array.Empty<string>();   // the refusal still triggers the unelevated retry
            }
            _ordnerGelesen = DateTime.UtcNow;
            return _ordnerNamen;
        }
    }

    /// <summary>winget: the install finished but needs a reboot to complete (MSI 3010).</summary>
    internal const int NeustartZumAbschluss = unchecked((int)0x8A150109);

    /// <summary>winget: the package or one of its files is in use.</summary>
    internal const int InstallationInBenutzung = unchecked((int)0x8A150101);
    internal const int DateiInBenutzung = unchecked((int)0x8A150103);

    internal static bool BrauchtNeustart(BefehlErgebnis lauf)
        => !lauf.Abgelaufen && !lauf.Abgebrochen && lauf.BeendenProblem is null
           && (lauf.ExitCode is NeustartZumAbschluss or 3010
               || lauf.Ausgabe.Contains("Restart your PC to finish installation", StringComparison.OrdinalIgnoreCase)
               || lauf.Ausgabe.Contains("um die Installation abzuschließen", StringComparison.OrdinalIgnoreCase));

    /// <summary>
    /// winget ended by itself with an NTSTATUS error (0xC0000000 range: 0xC000013A console closed /
    /// Ctrl+C, a crash) AFTER the installer started: announced in the output (English/German) or,
    /// language-neutral, an MSI transaction still running right now. Its own errors are 0x8A15xxxx
    /// or the installer's code, so this range means winget died, not that the installer failed.
    /// </summary>
    internal static bool WaehrendInstallationBeendet(BefehlErgebnis lauf, bool installerLaeuft = false)
        => !lauf.Abgelaufen && !lauf.Abgebrochen && lauf.BeendenProblem is null
           && (unchecked((uint)lauf.ExitCode) & 0xF0000000) == 0xC0000000
           && (installerLaeuft
               || lauf.Ausgabe.Contains("Starting package install", StringComparison.OrdinalIgnoreCase)
               || lauf.Ausgabe.Contains("Paketinstallation wird gestartet", StringComparison.OrdinalIgnoreCase));

    /// <summary>The manifest denies upgrades through winget; only the publisher's own updater may.</summary>
    internal static bool NurUeberHersteller(BefehlErgebnis lauf)
        => lauf.Ausgabe.Contains("cannot be upgraded using WinGet", StringComparison.OrdinalIgnoreCase)
           || lauf.Ausgabe.Contains("nicht mit WinGet aktualisiert werden", StringComparison.OrdinalIgnoreCase);

    // A line ending in a URL, not behind a label such as "License: https://...".
    private static readonly System.Text.RegularExpressions.Regex DownloadZeile =
        new(@"(?<!:)\s(https?://\S+)\s*$", System.Text.RegularExpressions.RegexOptions.IgnoreCase);

    private static readonly System.Text.RegularExpressions.Regex Sha256Name =
        new("^[0-9a-f]{64}$", System.Text.RegularExpressions.RegexOptions.IgnoreCase);

    /// <summary>
    /// What this package's failed run tried to fetch, language-neutral: the version behind "[Id] Version x"
    /// and the first download line after it. Dependencies have their own "[Id]" line before it, so
    /// their installers do not count. Null when the run ended before the download.
    /// </summary>
    internal static (string Version, string Url)? DownloadAngaben(string ausgabe, string? wingetId)
    {
        if (string.IsNullOrWhiteSpace(wingetId)) return null;
        var kopf = new System.Text.RegularExpressions.Regex(
            @"\[" + System.Text.RegularExpressions.Regex.Escape(wingetId) + @"\]\s+\S+\s+(\S+)",
            System.Text.RegularExpressions.RegexOptions.IgnoreCase);

        string? version = null;
        foreach (var zeile in ausgabe.Replace("\r", "").Split('\n'))
        {
            if (version is null)
            {
                var treffer = kopf.Match(zeile);
                if (treffer.Success) version = treffer.Groups[1].Value;
                continue;
            }
            var download = DownloadZeile.Match(zeile);
            if (download.Success) return (version, download.Groups[1].Value);
        }
        return null;
    }

    /// <summary>
    /// The cache file a failed winget run leaves behind: %TEMP%\WinGet\&lt;Id&gt;.&lt;Version&gt;\&lt;sha256&gt;,
    /// the name being the hash from the manifest. Exactly this folder: a wildcard would also match
    /// other packages ("Foo.Bar" and "Foo.Bar.Insiders").
    /// </summary>
    internal static string? CacheDatei(string wurzel, string wingetId, string version)
    {
        var ordner = Path.Combine(wurzel, wingetId + "." + version);
        if (!Directory.Exists(ordner)) return null;
        try
        {
            return Directory.GetFiles(ordner)
                .Where(d => Sha256Name.IsMatch(Path.GetFileName(d)))
                .OrderByDescending(File.GetLastWriteTimeUtc)
                .FirstOrDefault();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            return null;
        }
    }

    /// <summary>
    /// On some networks winget's two downloaders (Delivery Optimization and WinINet) both report
    /// "name not resolved" for a host that curl reaches fine (see bugs/bug-cases/2026-11-02-*).
    /// winget reuses a file at its cache path and checks it against the manifest hash before running
    /// it ("Found existing installer file ... Verifying file hash"), so curl fills that path and
    /// winget stays the one that verifies and installs. A wrong file is deleted by winget, never run.
    /// Best effort: if this fails too, the next winget attempt simply tries by itself.
    /// </summary>
    private static async Task InstallerInDenCacheLadenAsync(ProgrammEintrag eintrag, string ausgabe,
                                                            IProgress<string> protokoll, CancellationToken abbruch)
    {
        var angaben = DownloadAngaben(ausgabe, eintrag.WingetId);
        var ziel = angaben is { } a ? CacheDatei(Path.Combine(Path.GetTempPath(), "WinGet"), eintrag.WingetId!, a.Version) : null;
        if (angaben is null || ziel is null)
        {
            protokoll.Report("Kein Download per curl möglich: winget nannte keine Adresse oder keine Cache-Datei.");
            return;
        }

        var teil = ziel + ".part";
        var url = angaben.Value.Url;
        protokoll.Report("Lade den Installer per curl in den winget-Cache: " + url);
        var laden = await CurlLadenAsync(url, teil, eintrag, abbruch);
        try
        {
            if (laden.ExitCode == 0 && !laden.Abgelaufen && !laden.Abgebrochen && laden.BeendenProblem is null)
            {
                File.Move(teil, ziel, overwrite: true);
                protokoll.Report("Download fertig, winget prüft die Prüfsumme.");
                return;
            }
            protokoll.Report("curl konnte den Installer auch nicht laden (Code " + laden.ExitCode + "): " + laden.Ausgabe);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            protokoll.Report("Installer ließ sich nicht in den winget-Cache legen: " + ex.Message);
        }
        try { File.Delete(teil); } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { /* next run overwrites it */ }
    }

    /// <summary>curl: IPv4 first (see Netzdienst) and no 15-second client timeout for a 100 MB download.</summary>
    internal static Task<BefehlErgebnis> CurlLadenAsync(string url, string ziel, ProgrammEintrag eintrag, CancellationToken abbruch)
        => Kommandozeile.AusfuehrenAsync("curl.exe", "-4 -sS -fL --retry 2 -o \"" + ziel + "\" \"" + url + "\"",
            TimeSpan.FromMinutes(eintrag.ZeitlimitMinuten), abbruch: abbruch,
            lebenszeichen: () => File.Exists(ziel) ? new FileInfo(ziel).Length : 0);

    /// <summary>Attempts of one winget run when only the network failed.</summary>
    internal const int NetzVersuche = 3;

    /// <summary>Pause before an attempt: DNS blips outlast a few seconds, so the second pause is longer.</summary>
    internal static Func<int, TimeSpan> NetzPause { get; set; } = versuch => TimeSpan.FromSeconds(versuch == 2 ? 15 : 60);

    /// <summary>
    /// A failed run that ended by itself with a WinINet error: HRESULT 0x8007xxxx around Win32 12001-12175
    /// (0x80072EE7 name not resolved, 0x80072EE2 timeout, 0x80072EFD cannot connect, 0x80072EFE aborted).
    /// Only the exit code counts (measured: winget ends with the HRESULT itself): the same words in the
    /// output may come from a source refresh that winget survived, before an installer failed differently.
    /// </summary>
    internal static bool IstNetzfehler(BefehlErgebnis lauf)
    {
        if (lauf.Abgelaufen || lauf.Abgebrochen || lauf.BeendenProblem is not null) return false;
        var code = unchecked((uint)lauf.ExitCode);
        return code >= 0x80072EE1 && code <= 0x80072F8F;
    }

    /// <summary>winget's "installed, nothing newer" answer to an upgrade, in code or in words.</summary>
    internal static bool IstNichtsZuTun(BefehlErgebnis lauf)
        => !lauf.Abgelaufen && !lauf.Abgebrochen && lauf.BeendenProblem is null
           && (lauf.ExitCode == KeinAnwendbaresUpgrade
               || lauf.Ausgabe.Contains("No applicable upgrade", StringComparison.OrdinalIgnoreCase)
               || lauf.Ausgabe.Contains("No available upgrade", StringComparison.OrdinalIgnoreCase)
               || lauf.Ausgabe.Contains("Kein anwendbares Upgrade", StringComparison.OrdinalIgnoreCase));

    private static bool MeldetKeinPaket(string ausgabe)
        => ausgabe.Contains("No installed package found", StringComparison.OrdinalIgnoreCase)
           || ausgabe.Contains("Es wurde kein installiertes Paket", StringComparison.OrdinalIgnoreCase);

    /// <summary>winget codes are HRESULTs; hex is what its documentation and issues use.</summary>
    internal static string Code(int exitCode) => exitCode < 0 ? "0x" + exitCode.ToString("X8") : exitCode.ToString();

    /// <summary>
    /// Finds the package row and returns (installed, available).
    ///
    /// Header column offsets are not usable: winget pads columns by display width, and a name
    /// that is itself version-like ("Some App 0.4.24+1") pushes the row out of alignment.
    /// Anchoring on the exact package id and reading the fields behind it survives that, and
    /// works regardless of the display language.
    /// </summary>
    internal static (string Installiert, string Verfuegbar)? TabellenZeile(string ausgabe, string id)
    {
        if (string.IsNullOrWhiteSpace(id)) return null;

        // Side-by-side installs (.NET SDK 10.0.204 next to 10.0.402) give one row each. The newest
        // install is the one that matters -- the first row would keep an updated SDK "outdated"
        // and its unchanged version would fail the before/after verification.
        (string Installiert, string Verfuegbar)? beste = null;
        foreach (var zeile in ausgabe.Split('\n'))
        {
            var kandidat = ZeileLesen(zeile, id);
            if (kandidat is null) continue;
            if (beste is null || CliAktualisierer.Vergleiche(OhneOperator(kandidat.Value.Installiert),
                                                             OhneOperator(beste.Value.Installiert)) > 0)
                beste = kandidat;
        }
        return beste;
    }

    private static string OhneOperator(string version) => version.TrimStart('<', '>', ' ');

    private static (string Installiert, string Verfuegbar)? ZeileLesen(string zeile, string id)
    {
        {
            if (zeile.TrimStart().StartsWith("Name", StringComparison.OrdinalIgnoreCase)) return null;

            // The id must stand alone on both sides: "Microsoft.PowerShell" also occurs in
            // "Microsoft.PowerShell.Preview", and in the shared table of all packages "Foo.Bar" also
            // ends "Vendor.Foo.Bar" -- a single "--id --exact" query never showed such a row.
            var treffer = System.Text.RegularExpressions.Regex.Match(zeile,
                @"(?<!\S)" + System.Text.RegularExpressions.Regex.Escape(id) + @"(?!\S)",
                System.Text.RegularExpressions.RegexOptions.IgnoreCase);
            if (!treffer.Success) return null;
            var ende = treffer.Index + treffer.Length;

            var rest = zeile[ende..]
                .Split(' ', StringSplitOptions.RemoveEmptyEntries)
                .ToList();

            // winget writes an unknown exact version as "< 3.14.7" or "> 17.14.41" -- operator and
            // number are one field, not an installed "<" and an available "3.14.7".
            for (var i = 0; i < rest.Count - 1; i++)
            {
                if (rest[i] is "<" or ">")
                {
                    rest[i] = rest[i] + " " + rest[i + 1];
                    rest.RemoveAt(i + 1);
                }
            }

            // Trailing source column ("winget", "msstore", "MSIX\..."): not a version.
            while (rest.Count > 0 && !SiehtNachVersionAus(rest[^1])) rest.RemoveAt(rest.Count - 1);

            return rest.Count switch
            {
                0 => ("", ""),
                1 => (rest[0], ""),
                _ => (rest[0], rest[1])
            };
        }
    }

    /// <summary>A version field always starts with a digit; "winget" and "Unknown" do not.</summary>
    private static bool SiehtNachVersionAus(string feld)
        => feld.Length > 0 && (char.IsDigit(feld[0]) || feld.StartsWith("< ") || feld.StartsWith("> "));
}
