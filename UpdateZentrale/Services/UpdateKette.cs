using System.Text.RegularExpressions;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;

namespace UpdateZentrale.Services;

/// <summary>The final verdict of one user action, plus what the card should show.</summary>
public sealed record KettenUrteil(
    LaufErgebnis Ergebnis,
    string Meldung,
    string FingerabdruckVorher,
    string FingerabdruckNachher,
    PruefErgebnis FuerKarte,
    int UpdateAufrufe,
    bool UpdateLiefDurch,
    string? AusstehendeVersion = null,
    IReadOnlyList<string>? Uebergaenge = null,
    double ArbeitSekunden = 0);

/// <summary>
/// Drives one "Aktualisieren" click to its REAL end state instead of trusting one exit code.
///
/// The old flow wrote "Erfolgreich" as soon as any fingerprint changed and only then asked the
/// provider -- whose "update still available" merely nudged the card. A partial update (one of
/// two runtimes, a staged first step) was logged as success and offered again on the next check.
///
/// Rules:
/// <list type="number">
/// <item>Before anything: fingerprint and a real provider check. Already current → no update call.</item>
/// <item>A pass = update call, bounded settle (fingerprint polled with short injected pauses, so
/// an installer child that finishes after the parent returned is waited for), then a real check.</item>
/// <item>Success only if the call did not fail, the fingerprint provably moved (both readable,
/// different) and the check says current.</item>
/// <item>Still offered: a next pass ("Folgeupdate 2 von N", hard limit N) only for a DIFFERENT,
/// readable follow-up offer together with proven progress. The same offer again, or an unreadable
/// one, ends the chain after this pass -- the same update command is never repeated.</item>
/// <item>No progress → stop at once, the same command is not repeated. Failure, cancel and a
/// staged update (ErstNachNeustart) end the chain immediately. A check that fails or is unknown
/// is never success. The one exception: a failure whose output names a foreign blocker's collision
/// (catalog: sperrFehlerMuster) runs once more after the blocker ended.</item>
/// </list>
/// The component writes no log file; the caller writes exactly one header and one footer.
/// </summary>
public sealed class UpdateKette
{
    private readonly IAktualisierer _aktualisierer;
    private readonly ProgrammEintrag _eintrag;
    private readonly IProgress<string> _protokoll;
    private readonly Action<string> _status;
    private readonly Func<TimeSpan, CancellationToken, Task> _warten;

    public int MaxDurchlaeufe { get; init; } = 3;
    public int MaxNachpruefungen { get; init; } = 4;
    public TimeSpan Pause { get; init; } = TimeSpan.FromSeconds(3);
    public TimeSpan AbschlussLesegrenze { get; init; } = TimeSpan.FromSeconds(20);

    /// <summary>
    /// Extra time for a state that is unreadable right after a run that went through, while it was
    /// readable before: the new exe may still be written, unpacked or scanned (Claude Code
    /// 28.11.2026: "nicht kompatibel mit der Windows-Version" for ~10 s after "claude update").
    /// </summary>
    public TimeSpan UnlesbarNachfrist { get; init; } = TimeSpan.FromSeconds(90);
    public TimeSpan UnlesbarPause { get; init; } = TimeSpan.FromSeconds(10);

    internal const string NichtLesbar = "(nicht lesbar)";

    /// <summary>Test seam: the blocking processes running now.</summary>
    internal Func<IReadOnlyList<string>>? SperrLaufende { get; init; }

    /// <summary>Test seam: stops Git's fsmonitor daemons (catalog: fsmonitorStoppen).</summary>
    internal Func<IProgress<string>, CancellationToken, Task<int>>? FsmonitorStoppen { get; init; }

    /// <summary>Test seam: whether a blocker named in the failed run's installer log still runs.</summary>
    internal Func<string?, bool>? BlockerLaufen { get; init; }

    /// <summary>
    /// A "files in use" failure of a daemon-stopping entry is repeated only when, after stopping the
    /// daemons again, every blocker the installer named has ended. An open Git Bash or CLI session
    /// would fail the repeat the same way -- and a second installer may end more bash sessions.
    /// </summary>
    private async Task<bool> NurGestoppteBlockerAsync(PruefErgebnis ergebnis, CancellationToken abbruch)
    {
        if (!_eintrag.FsmonitorStoppen || !(ergebnis.Meldung ?? "").StartsWith(InstallerSperre.MeldungPraefix, StringComparison.Ordinal))
            return false;
        await (FsmonitorStoppen ?? GitFsmonitor.StoppenAsync)(_protokoll, abbruch);
        return !(BlockerLaufen ?? (a => InstallerSperre.BlockerLaufenNoch(a)))(ergebnis.Protokoll);
    }

    private TimeSpan _gewartet;

    public UpdateKette(IAktualisierer aktualisierer, ProgrammEintrag eintrag, IProgress<string> protokoll,
                       Action<string>? status = null, Func<TimeSpan, CancellationToken, Task>? warten = null)
    {
        _aktualisierer = aktualisierer;
        _eintrag = eintrag;
        _protokoll = protokoll;
        _status = status ?? (_ => { });
        _warten = warten ?? ((dauer, abbruch) => Task.Delay(dauer, abbruch));
    }

    /// <summary>The pre-check (step 0). Split off so the caller can ask its kill question in between.</summary>
    public async Task<(string Fingerabdruck, PruefErgebnis Pruefung)> VorpruefenAsync(CancellationToken abbruch)
    {
        _status("Ermittelt den Stand …");
        var fingerabdruck = await _aktualisierer.FingerabdruckAsync(_eintrag, abbruch);
        var pruefung = await _aktualisierer.PruefenAsync(_eintrag, _protokoll, abbruch);
        _protokoll.Report("Vorprüfung: " + Beschreibe(pruefung) + " | Stand " + Anzeigen(fingerabdruck));
        Diagnose.Ereignis(Schwere.Info, "kette", "kette.vorpruefung", "Vorprüfung: " + Beschreibe(pruefung), "vorpruefung",
            new Dictionary<string, object?> { ["stand"] = fingerabdruck, ["zustand"] = pruefung.Zustand.ToString(), ["angebot"] = pruefung.VerfuegbareVersion });
        return (fingerabdruck, pruefung);
    }

    /// <summary>A current pre-check ends the action without any update call.</summary>
    public static KettenUrteil? BereitsAktuell(string fingerabdruck, PruefErgebnis vor)
        => vor.Zustand == UpdateZustand.Aktuell
            ? new KettenUrteil(LaufErgebnis.BereitsAktuell,
                "Bereits auf dem neuesten Stand – die Anzeige war veraltet, es wurde nichts installiert.",
                fingerabdruck, fingerabdruck, vor with { Meldung = "Auf dem neuesten Stand." }, 0, false)
            : null;

    /// <summary>
    /// "winget upgrade" on a package winget itself calls not installed can only end in 0x8A150014
    /// (Windows SDK, 12.11.2026): the chain ends before the call, with the way out in the message.
    /// Only for winget's upgrade verb -- a repo script legitimately builds what is "not built yet".
    /// </summary>
    public static KettenUrteil? WingetNichtInstalliert(ProgrammEintrag eintrag, string fingerabdruck, PruefErgebnis vor)
        => vor.Zustand == UpdateZustand.NichtInstalliert && !eintrag.WingetUpdatePerInstall
           && string.Equals(eintrag.Art, "winget", StringComparison.OrdinalIgnoreCase)
            ? Vorab(eintrag, fingerabdruck, vor,
                "Nicht installiert – winget kann nur aktualisieren, was es als installiert erkennt; es wurde nichts ausgeführt. "
                + (string.IsNullOrWhiteSpace(eintrag.ArpName)
                    ? "Ist das Programm doch installiert, im Katalog „arpName“ (Deinstallationsliste) oder „wingetName“ setzen."
                    : "Auch die Deinstallationsliste hat keinen Eintrag „" + eintrag.ArpName.Trim() + "“ – deinstalliert oder umbenannt?"))
            : null;

    /// <summary>
    /// A card updated per "winget install --force" reinstalls whatever is there: without a proven
    /// offer (the pre-check could not read the state) that is a blind forced reinstall -- for
    /// PowerShell one that ends every running pwsh session and then cannot be verified
    /// (12.12.2026: the card's name no longer matched, the state was unknown).
    /// </summary>
    public static KettenUrteil? PerInstallOhneAngebot(ProgrammEintrag eintrag, string fingerabdruck, PruefErgebnis vor)
        => eintrag.WingetUpdatePerInstall && vor.Zustand is (UpdateZustand.Unbekannt or UpdateZustand.Fehler)
           && string.Equals(eintrag.Art, "winget", StringComparison.OrdinalIgnoreCase)
            ? Vorab(eintrag, fingerabdruck, vor,
                "Stand nicht lesbar – ohne erkanntes Update läuft keine erzwungene Neuinstallation; es wurde nichts ausgeführt. "
                + (string.IsNullOrWhiteSpace(vor.Meldung) ? "" : vor.Meldung))
            : null;

    /// <summary>
    /// A verdict before any call: like every other verdict it goes to the diagnosis as kette.urteil, and
    /// the card shows its reason instead of the pre-check's message (as on the Mac, 1.0.51).
    /// </summary>
    private static KettenUrteil Vorab(ProgrammEintrag eintrag, string fingerabdruck, PruefErgebnis vor, string meldung)
    {
        Diagnose.Ereignis(Schwere.Warnung, "kette", "kette.urteil", meldung, "urteil",
            new Dictionary<string, object?> { ["programm"] = eintrag.Id, ["ergebnis"] = LaufErgebnis.Abgebrochen.ToString(),
                                               ["aufrufe"] = 0, ["standVorher"] = fingerabdruck, ["standNachher"] = fingerabdruck });
        return new KettenUrteil(LaufErgebnis.Abgebrochen, meldung, fingerabdruck, fingerabdruck, vor with { Meldung = meldung }, 0, false);
    }

    /// <summary>
    /// Waits for foreign blockers; null = free. Public so the caller can wait BEFORE it closes the
    /// program: it must not stay closed for the whole wait. One budget for the whole chain.
    /// </summary>
    public async Task<string?> SperreAbwartenAsync(CancellationToken abbruch)
    {
        var uhr = System.Diagnostics.Stopwatch.StartNew();
        try
        {
            return await FremdeSperre.AbwartenAsync(_eintrag, _protokoll, _status,
                TimeSpan.FromMinutes(_eintrag.WarteMinuten) - _gewartet,
                SperrLaufende ?? (() => FremdeSperre.Laufende(_eintrag.WarteAufProzesse, _eintrag.WarteOrdner)), _warten, abbruch);
        }
        finally
        {
            _gewartet += uhr.Elapsed;
        }
    }

    public async Task<KettenUrteil> AusfuehrenAsync(string fingerabdruckStart, PruefErgebnis vor, CancellationToken abbruch)
    {
        // Every caller of the chain, not only the card click: no upgrade on "not installed".
        if (WingetNichtInstalliert(_eintrag, fingerabdruckStart, vor) is { } nichtInstalliert) return nichtInstalliert;
        if (PerInstallOhneAngebot(_eintrag, fingerabdruckStart, vor) is { } ohneAngebot) return ohneAngebot;

        var uebergaenge = new List<string>();
        var angebot = vor.VerfuegbareVersion;
        var standVor = fingerabdruckStart;
        var aufrufe = 0;
        var liefDurch = false;
        var letztePruefung = vor;
        var standNach = fingerabdruckStart;
        var arbeitSekunden = 0.0;   // time inside the provider's update calls only

        PruefErgebnis? sperrFehler = null;

        for (var durchlauf = 1; durchlauf <= MaxDurchlaeufe; durchlauf++)
        {
            if (await SperreAbwartenAsync(abbruch) is { } gesperrt)
            {
                standNach = await StandNachAbschlussAsync();
                var meldung = sperrFehler is null ? gesperrt : gesperrt + " Vorheriger Fehler: " + sperrFehler.Meldung;
                return Ende(LaufErgebnis.Fehlgeschlagen, meldung,
                    (sperrFehler ?? new PruefErgebnis(UpdateZustand.Fehler)) with { Meldung = meldung });
            }

            if (durchlauf > 1)
            {
                var hinweis = "Folgeupdate " + durchlauf + " von " + MaxDurchlaeufe
                              + (string.Equals(_eintrag.Art, "reposkript", StringComparison.OrdinalIgnoreCase)
                                  ? " – das Skript fragt erneut nach Ja/Nein." : ".");
                _protokoll.Report(hinweis);
                _status(hinweis);
            }
            else
            {
                _status("Aktualisiert …");
            }

            aufrufe++;
            Diagnose.Ereignis(Schwere.Info, "kette", "kette.durchlauf", "Durchlauf " + durchlauf + " von " + MaxDurchlaeufe, "durchlauf",
                new Dictionary<string, object?> { ["durchlauf"] = durchlauf, ["angebot"] = angebot, ["standVor"] = standVor });
            // Right before every call, the retry included: a git command in between restarts a daemon.
            if (_eintrag.FsmonitorStoppen)
                await (FsmonitorStoppen ?? GitFsmonitor.StoppenAsync)(_protokoll, abbruch);
            var arbeit = System.Diagnostics.Stopwatch.StartNew();
            var ergebnis = await _aktualisierer.AktualisierenAsync(_eintrag, _protokoll, abbruch);
            arbeitSekunden += arbeit.Elapsed.TotalSeconds;
            // Cancelled: the caller reads the real state back, no settling or follow-up pass from here.
            abbruch.ThrowIfCancellationRequested();

            if (ergebnis.Zustand == UpdateZustand.Abgebrochen)
            {
                standNach = await StandNachAbschlussAsync();
                return Ende(LaufErgebnis.Abgebrochen, Text(ergebnis.Meldung, "Abgebrochen."), ergebnis with { Zustand = UpdateZustand.Abgebrochen });
            }
            if (ergebnis.Zustand is UpdateZustand.Fehler or UpdateZustand.NichtInstalliert)
            {
                // The blocker started while the installer was running: once more after it ended.
                // Or a daemon that restarted between stop and installer (Git's fsmonitor): once more, stopped again.
                if (sperrFehler is null && (FremdeSperre.IstSperrFehler(_eintrag, ergebnis)
                                            || await NurGestoppteBlockerAsync(ergebnis, abbruch)))
                {
                    sperrFehler = ergebnis;
                    _protokoll.Report("Das Update ist an einem sperrenden Prozess gescheitert – ein neuer Versuch, sobald er beendet ist.");
                    durchlauf--;
                    continue;
                }

                standNach = await StandNachAbschlussAsync(installerAbwarten: true);
                return Ende(LaufErgebnis.Fehlgeschlagen, Text(ergebnis.Meldung, "Das Update ist fehlgeschlagen."),
                    ergebnis with { Zustand = UpdateZustand.Fehler });
            }

            liefDurch = true;

            if (ergebnis.ErstNachNeustart)
            {
                // Staged: becomes real on the program's next start. Re-checking now would show the
                // old version, and repeating would reinstall the same package.
                return Ende(LaufErgebnis.Ausstehend, Text(ergebnis.Meldung, "Installiert – wird beim nächsten Start übernommen."),
                    ergebnis with { Zustand = UpdateZustand.Fertig }, string.IsNullOrWhiteSpace(angebot) ? null : angebot);
            }

            // Settle: wait, bounded, for the real state -- an installer child may still be working.
            _status("Prüft das Ergebnis …");
            PruefErgebnis? nach = null;
            standNach = "";
            for (var versuch = 1; versuch <= MaxNachpruefungen; versuch++)
            {
                if (versuch > 1) await _warten(Pause, abbruch);
                standNach = await _aktualisierer.FingerabdruckAsync(_eintrag, abbruch);
                // Every read that would end the loop: the last one, and the first after an "already current" run.
                if (string.IsNullOrWhiteSpace(standNach) && !string.IsNullOrWhiteSpace(standVor)
                    && (versuch == MaxNachpruefungen || ergebnis.Zustand == UpdateZustand.Aktuell))
                    standNach = await UnlesbarenStandAbwartenAsync(abbruch);
                var bewegt = Fortschritt(standVor, standNach);
                Diagnose.Ereignis(Schwere.Debug, "kette", "kette.nachpruefung", "Nachprüfung " + versuch + " von " + MaxNachpruefungen
                    + (bewegt ? ": Stand bewegt" : ": Stand unverändert"), "nachpruefung",
                    new Dictionary<string, object?> { ["versuch"] = versuch, ["stand"] = standNach, ["bewegt"] = bewegt });
                var letzterVersuch = versuch == MaxNachpruefungen;

                if (!bewegt && !letzterVersuch && ergebnis.Zustand != UpdateZustand.Aktuell) continue;   // not arrived yet

                nach = await _aktualisierer.PruefenAsync(_eintrag, _protokoll, abbruch);
                if (nach.Zustand == UpdateZustand.Aktuell) break;
                if (nach.Zustand == UpdateZustand.UpdateVerfuegbar && bewegt
                    && nach.VerfuegbareVersion == angebot && !letzterVersuch) continue;   // provider cache may lag once
                break;
            }
            letztePruefung = nach!;

            var uebergang = "Durchlauf " + durchlauf + ": " + Anzeigen(standVor) + " → " + Anzeigen(standNach)
                            + " | Prüfung: " + Beschreibe(letztePruefung);
            uebergaenge.Add(uebergang);
            _protokoll.Report(uebergang);
            Diagnose.Ereignis(Schwere.Info, "kette", "kette.uebergang", uebergang, "uebergang",
                new Dictionary<string, object?> { ["durchlauf"] = durchlauf, ["zustand"] = letztePruefung.Zustand.ToString(), ["angebot"] = letztePruefung.VerfuegbareVersion });

            if (string.IsNullOrWhiteSpace(standNach))
                return Ende(LaufErgebnis.NichtVerifiziert,
                    "Der Stand ließ sich nach dem Update nicht ermitteln – es ist nicht überprüfbar.", KarteAus(letztePruefung));

            // The check asks the outside world (catalog, GitHub), the state is read here: if the offered version has arrived, an
            // outage right after the install does not turn it into a failure. Whether there is something newer is a later check's job.
            if (letztePruefung.Zustand is UpdateZustand.Fehler or UpdateZustand.Unbekannt
                && Fortschritt(fingerabdruckStart, standNach) && ZielErreicht(standNach, angebot))
                return Ende(LaufErgebnis.Erfolgreich,
                    "Verifiziert: " + Anzeigen(fingerabdruckStart) + " → " + Anzeigen(standNach) + ". Ob es inzwischen etwas Neueres gibt, ließ sich nicht prüfen.",
                    letztePruefung with { Zustand = UpdateZustand.Aktuell, InstallierteVersion = VersionsTeil.Match(standNach).Value, VerfuegbareVersion = "" });

            if (letztePruefung.Zustand is UpdateZustand.Fehler or UpdateZustand.Unbekannt or UpdateZustand.NichtInstalliert)
                return Ende(LaufErgebnis.NichtVerifiziert,
                    "Die Nachprüfung ergab keinen belastbaren Stand (" + Beschreibe(letztePruefung) + ") – nicht als Erfolg gewertet.",
                    KarteAus(letztePruefung));

            var fortschritt = Fortschritt(standVor, standNach);

            if (letztePruefung.Zustand == UpdateZustand.Aktuell)
            {
                if (fortschritt || Fortschritt(fingerabdruckStart, standNach))
                    return Ende(LaufErgebnis.Erfolgreich,
                        "Verifiziert: " + Anzeigen(fingerabdruckStart) + " → " + Anzeigen(standNach)
                        + (durchlauf > 1 ? " (in " + durchlauf + " Durchläufen)" : ""),
                        letztePruefung with { Meldung = "Auf dem neuesten Stand." });

                if (ergebnis.Zustand == UpdateZustand.Aktuell && durchlauf == 1)
                    return Ende(LaufErgebnis.BereitsAktuell,
                        Text(ergebnis.Meldung, "War bereits aktuell.") + " Die Nachprüfung bestätigt den aktuellen Stand.",
                        letztePruefung with { Meldung = "Auf dem neuesten Stand." });

                return Ende(LaufErgebnis.NichtVerifiziert,
                    "Die Prüfung meldet jetzt „aktuell“, der Stand hat sich aber nicht verändert ("
                    + Anzeigen(standNach) + ") – nicht als Erfolg gewertet.", KarteAus(letztePruefung));
            }

            // Still offered. A follow-up pass needs a DIFFERENT concrete offer: the same target again
            // means this update did not take, whatever else moved (a rebuilt exe of the same version
            // changes only a timestamp in the repo fingerprint). An empty offer proves nothing either.
            var folgeangebot = letztePruefung.VerfuegbareVersion;
            if (string.IsNullOrWhiteSpace(folgeangebot))
                return Ende(LaufErgebnis.NichtVerifiziert,
                    "Nach dem Update ist weiter ein Update offen, das Angebot ist aber nicht lesbar (" + Beschreibe(letztePruefung)
                    + ") – kein erneuter Versuch.", KarteAus(letztePruefung));

            if (folgeangebot == angebot)
                return Ende(LaufErgebnis.NichtVerifiziert,
                    "Dasselbe Update (" + folgeangebot + ") wird weiter angeboten"
                    + (fortschritt ? ", obwohl sich der Stand geändert hat (" + Anzeigen(standVor) + " → " + Anzeigen(standNach) + ")" : ", der Stand ist unverändert")
                    + " – kein erneuter Versuch.", KarteAus(letztePruefung));

            if (!fortschritt)
                return Ende(LaufErgebnis.NichtVerifiziert,
                    "Der Stand ist unverändert (" + Anzeigen(standNach) + "), das Angebot wechselte auf " + folgeangebot
                    + " – kein erneuter Versuch.", KarteAus(letztePruefung));

            if (durchlauf == MaxDurchlaeufe)
                return Ende(LaufErgebnis.NichtVerifiziert,
                    "Nach " + MaxDurchlaeufe + " Durchläufen ist weiter ein Update offen (" + Beschreibe(letztePruefung)
                    + "). Übergänge: " + string.Join(" / ", uebergaenge), KarteAus(letztePruefung));

            standVor = standNach;
            angebot = letztePruefung.VerfuegbareVersion;
        }

        // Unreachable by construction; kept fail-closed.
        return Ende(LaufErgebnis.NichtVerifiziert, "Die Update-Kette endete ohne Urteil.", KarteAus(letztePruefung));

        KettenUrteil Ende(LaufErgebnis urteil, string meldung, PruefErgebnis karte, string? ausstehend = null)
        {
            Diagnose.Ereignis(urteil is LaufErgebnis.Fehlgeschlagen or LaufErgebnis.NichtVerifiziert ? Schwere.Fehler
                    : urteil == LaufErgebnis.Abgebrochen ? Schwere.Warnung : Schwere.Info,
                "kette", "kette.urteil", meldung, "urteil",
                new Dictionary<string, object?> { ["ergebnis"] = urteil.ToString(), ["aufrufe"] = aufrufe, ["standVorher"] = fingerabdruckStart, ["standNachher"] = standNach });
            return new(urteil, meldung, fingerabdruckStart, standNach,
                karte with { Meldung = meldung }, aufrufe, liefDurch, ausstehend, uebergaenge, Math.Round(arbeitSekunden, 1));
        }
    }

    /// <summary>
    /// The state after a failed or cancelled run. A script may stop after it has already replaced
    /// the program, so the start value would falsely read as "nothing happened". This reading is
    /// diagnostic only: it is bounded, ignores the possibly fired cancel token and can never
    /// replace the verdict that already stands. An unreadable state is named as such.
    /// </summary>
    private async Task<string> StandNachAbschlussAsync(bool installerAbwarten = false)
    {
        _status("Prüft das Ergebnis …");
        try
        {
            // Any provider: the tool may have failed while its MSI still installs (msiexec is a
            // service). Reading now would show the old version as "nothing happened". Not after a
            // user cancel -- that must end at once.
            if (installerAbwarten && WindowsInstaller.SicherLaeuft())
            {
                _protokoll.Report("Der Windows Installer arbeitet noch – warte vor dem Lesen des Stands …");
                await WindowsInstaller.AbwartenAsync(WindowsInstaller.HoechsteWartezeit, CancellationToken.None);
            }

            using var grenze = new CancellationTokenSource(AbschlussLesegrenze);
            var stand = await _aktualisierer.FingerabdruckAsync(_eintrag, grenze.Token).WaitAsync(grenze.Token);
            return string.IsNullOrWhiteSpace(stand) ? NichtLesbar : stand;
        }
        catch (Exception ex)
        {
            Diagnose.Gefangen(ex, "kette", Schwere.Warnung);
            return NichtLesbar;
        }
    }

    /// <summary>
    /// The regular settle reads all came back unreadable although the state was readable before the
    /// run: keep reading, bounded by rounds and by wall time (a slow dry run must not multiply it).
    /// A state that stays unreadable for good (exe path gone) costs this time once per run; the
    /// verdict is then the same "not verified" as before.
    /// </summary>
    /// <returns>The first readable state, or "" when it stays unreadable.</returns>
    private async Task<string> UnlesbarenStandAbwartenAsync(CancellationToken abbruch)
    {
        if (UnlesbarPause <= TimeSpan.Zero || UnlesbarNachfrist <= TimeSpan.Zero) return "";
        var runden = (int)Math.Ceiling(UnlesbarNachfrist / UnlesbarPause);
        _protokoll.Report("Der Stand ist gleich nach dem Update nicht lesbar – die neue Datei wird womöglich noch geschrieben oder geprüft. "
                          + "Warte bis zu " + UnlesbarNachfrist.TotalSeconds.ToString("0") + " s …");
        _status("Wartet, bis der neue Stand lesbar ist …");
        var uhr = System.Diagnostics.Stopwatch.StartNew();
        for (var runde = 1; runde <= runden; runde++)
        {
            var rest = UnlesbarNachfrist - uhr.Elapsed;
            if (rest <= TimeSpan.Zero) break;
            await _warten(rest < UnlesbarPause ? rest : UnlesbarPause, abbruch);
            var stand = await LesenBegrenztAsync(abbruch);
            if (!string.IsNullOrWhiteSpace(stand))
            {
                _protokoll.Report("Stand nach " + uhr.Elapsed.TotalSeconds.ToString("0") + " s lesbar: " + stand);
                return stand;
            }
        }
        _protokoll.Report("Der Stand blieb " + uhr.Elapsed.TotalSeconds.ToString("0") + " s lang unlesbar.");
        return "";
    }

    /// <summary>One reading, bounded by AbschlussLesegrenze; a hanging query counts as unreadable, a user cancel throws.</summary>
    private async Task<string> LesenBegrenztAsync(CancellationToken abbruch)
    {
        using var grenze = CancellationTokenSource.CreateLinkedTokenSource(abbruch);
        grenze.CancelAfter(AbschlussLesegrenze);
        try
        {
            return await _aktualisierer.FingerabdruckAsync(_eintrag, grenze.Token).WaitAsync(grenze.Token);
        }
        catch (OperationCanceledException) when (!abbruch.IsCancellationRequested)
        {
            return "";
        }
    }

    /// <summary>Card state for a non-success: the provider's truth, shown as an error.</summary>
    private static PruefErgebnis KarteAus(PruefErgebnis pruefung) => pruefung with { Zustand = UpdateZustand.Fehler };

    /// <summary>Proven movement: both readings exist and differ.</summary>
    internal static bool Fortschritt(string vorher, string nachher)
        => !string.IsNullOrWhiteSpace(vorher) && !string.IsNullOrWhiteSpace(nachher) && vorher != nachher;

    private static readonly Regex VersionsTeil = new(@"\d+(\.\d+)+", RegexOptions.Compiled);

    /// <summary>The dotted number inside a version text ("v1.2.3 (stable)" → "1.2.3"); "" when there is none.</summary>
    internal static string VersionsZahl(string? text) => VersionsTeil.Match(text ?? "").Value;

    /// <summary>
    /// A staged update, re-checked later. Confirmed only when the expected target is reached (if
    /// known) AND the provider says current; any other fingerprint change is not enough.
    /// </summary>
    /// <returns>null: keep waiting. Otherwise the verdict to record.</returns>
    public static (LaufErgebnis Ergebnis, string Meldung)? StagedUrteil(UpdateBericht offen, string jetzt,
                                                                       PruefErgebnis pruefung, DateTime zeitpunkt)
    {
        // A session that reported "fehler", "später" or "übersprungen" after this run moves the fingerprint as well. That
        // ends the run, but it is no success. An error counts before a model that was merely postponed.
        var danach = (pruefung.OhneEinbau ?? Array.Empty<OhneEinbau>()).Where(o => o.Zeit.LocalDateTime > offen.Zeit).ToList();
        if ((danach.FirstOrDefault(o => o.IstFehler) ?? danach.FirstOrDefault()) is { } ende)
            return (ende.IstFehler ? LaufErgebnis.Fehlgeschlagen : LaufErgebnis.Abgebrochen,
                    "Die Sitzung vom " + offen.Zeit.ToString("dd.MM.yyyy") + " endete ohne Einbau. " + ende.Text);

        var zielErreicht = true;
        if (!string.IsNullOrWhiteSpace(offen.AusstehendeVersion))
        {
            var ziel = VersionsTeil.Match(offen.AusstehendeVersion).Value;
            var ist = VersionsTeil.Match(jetzt ?? "").Value;
            zielErreicht = ziel.Length > 0 && ist.Length > 0 && CliAktualisierer.Vergleiche(ist, ziel) >= 0;
        }

        if (pruefung.Zustand == UpdateZustand.Aktuell && zielErreicht && Fortschritt(offen.VersionNachher, jetzt ?? ""))
            return (LaufErgebnis.Erfolgreich, "Nachträglich bestätigt: das Update vom " + offen.Zeit.ToString("dd.MM.yyyy")
                                              + " ist inzwischen aktiv (" + jetzt + ").");

        if ((zeitpunkt - offen.Zeit).TotalDays >= 7)
            return (LaufErgebnis.NichtVerifiziert, "Das Update vom " + offen.Zeit.ToString("dd.MM.yyyy")
                                                   + " ist bis heute nicht nachweislich übernommen ("
                                                   + (string.IsNullOrWhiteSpace(jetzt) ? "Stand unbekannt" : "Stand " + jetzt)
                                                   + ", Prüfung: " + Beschreibe(pruefung) + ").");
        return null;
    }

    /// <summary>
    /// The read state BEGINS with a version at or above the target ("0.77.0", "1.3.186 vom …"). A plan or a list of packages
    /// (sdkmanager, rustup) names versions somewhere inside and proves nothing.
    /// </summary>
    internal static bool ZielErreicht(string stand, string ziel)
    {
        var ist = VersionsTeil.Match(stand);
        var soll = VersionsTeil.Match(ziel ?? "");
        return ist.Success && soll.Success && stand[..ist.Index].Trim() is "" or "v"
               && CliAktualisierer.Vergleiche(ist.Value, soll.Value) >= 0;
    }

    private static string Text(string meldung, string ersatz) => string.IsNullOrWhiteSpace(meldung) ? ersatz : meldung;

    private static string Anzeigen(string fingerabdruck) => string.IsNullOrWhiteSpace(fingerabdruck) ? "(unbekannt)" : fingerabdruck;

    private static string Beschreibe(PruefErgebnis p) => p.Zustand switch
    {
        UpdateZustand.Aktuell => "aktuell",
        UpdateZustand.UpdateVerfuegbar => "Update offen" + (string.IsNullOrWhiteSpace(p.VerfuegbareVersion) ? "" : " (" + p.VerfuegbareVersion + ")"),
        UpdateZustand.Fehler => "Fehler" + (string.IsNullOrWhiteSpace(p.Meldung) ? "" : ": " + p.Meldung),
        UpdateZustand.Unbekannt => "unbekannt" + (string.IsNullOrWhiteSpace(p.Meldung) ? "" : ": " + p.Meldung),
        UpdateZustand.NichtInstalliert => "nicht installiert",
        _ => p.Zustand.ToString()
    };
}
