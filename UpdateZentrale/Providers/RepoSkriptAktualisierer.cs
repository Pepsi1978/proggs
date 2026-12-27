using System.IO;
using System.Text.RegularExpressions;
using UpdateZentrale.Models;
using UpdateZentrale.Services;

namespace UpdateZentrale.Providers;

/// <summary>
/// Own tools in ~/proggs. Updating never reimplements the existing PowerShell scripts, it only
/// calls them -- and never with -Force, because each script opens its own yes/no window that the
/// user has to answer.
/// </summary>
public sealed class RepoSkriptAktualisierer : IAktualisierer
{
    public string Art => "reposkript";

    public async Task<PruefErgebnis> PruefenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        var installiert = InstallierteVersion(eintrag);
        var quelle = QuellVersion(eintrag);

        // First bring the checkout to origin's state (shared by all cards, see RepoAbgleich): the
        // versions compared below are then the ones that would really be built. Read the exe
        // only afterwards -- the pull may have moved the csproj.
        var abgleich = string.IsNullOrWhiteSpace(eintrag.RepoOrdner) ? null : await RepoAbgleich.AbgleichenAsync(Pfade.RepoWurzel);
        if (abgleich is not null) protokoll.Report("Repo-Abgleich: " + abgleich.Meldung);
        quelle = QuellVersion(eintrag);

        // Signal 1: does the remote carry commits for this folder's build sources that are not here yet?
        // After a successful pull this is 0; it stays the safety net when the pull was refused.
        var hinterstand = await HinterstandAsync(Pfade.RepoWurzel, eintrag.RepoOrdner, protokoll, abbruch,
            bereitsGeholt: abgleich is { GeholtOk: true }, basis: GebauterCommit(eintrag));

        // Commits are waiting although the sync ran: the checkout is blocked, HEAD still names the old version.
        // Shown and remembered as the target is what will really be built.
        if (hinterstand > 0 && QuellVersion(eintrag, "origin/main") is { Length: > 0 } wartend && CliAktualisierer.Vergleiche(wartend, quelle) > 0)
            quelle = wartend;

        // Signal 2: is the source version newer than the built exe? Compared numerically --
        // a prefix test called "1.24.5" current for an exe built from "1.24.50".
        var quellstandNeuer = !string.IsNullOrWhiteSpace(quelle)
                              && !string.IsNullOrWhiteSpace(installiert)
                              && CliAktualisierer.Vergleiche(quelle, installiert) > 0;

        protokoll.Report("gebaut: " + installiert + " | Quelle: " + quelle);

        var urteil = Einordnen(installiert, quelle, hinterstand, quellstandNeuer, !string.IsNullOrWhiteSpace(eintrag.RepoOrdner));
        return eintrag.Id.Equals(ViewModels.Sammelplan.SelbstId, StringComparison.OrdinalIgnoreCase) ? MitBlockadeHinweis(urteil, abgleich) : urteil;
    }

    /// <summary>
    /// The app builds itself past a blocked checkout, but reads programs.json and the helper scripts from it: fixes there do
    /// not arrive while the card says "current". Said on this one card, with the files that block.
    /// </summary>
    internal static PruefErgebnis MitBlockadeHinweis(PruefErgebnis urteil, AbgleichErgebnis? abgleich)
        => abgleich is not { GeholtOk: true, GezogenOk: false } ? urteil
            : urteil with { Meldung = (urteil.Meldung + " ⚠ Programmkatalog und Hilfsskripte sind auf altem Stand: " + abgleich.Meldung).Trim() };

    /// <summary>
    /// The verdict of a check. A git query that failed is "unknown", never "current": the card
    /// then keeps the update button instead of hiding a pending build behind a green pill.
    /// </summary>
    internal static PruefErgebnis Einordnen(string installiert, string quelle, int? hinterstand,
                                            bool quellstandNeuer, bool hatRepoOrdner)
    {
        if (string.IsNullOrWhiteSpace(installiert))
            return new PruefErgebnis(UpdateZustand.NichtInstalliert, "", quelle, "Noch nicht gebaut.");

        if (hinterstand > 0 || quellstandNeuer)
        {
            var grund = hinterstand > 0
                ? hinterstand + " neue Commit(s) mit Quellcode auf origin/main"
                : "Quellstand " + quelle + " neuer als der gebaute Stand";
            return new PruefErgebnis(UpdateZustand.UpdateVerfuegbar, installiert, quelle, grund + ".");
        }

        if (hatRepoOrdner && hinterstand is null)
            return new PruefErgebnis(UpdateZustand.Unbekannt, installiert, quelle,
                "Der Git-Stand ließ sich nicht abfragen – ob neue Commits vorliegen, ist unbekannt.");

        // Built from origin/main past a blocked checkout: HEAD still names an older version, and the card read "1.0.114 → 1.0.110".
        return new PruefErgebnis(UpdateZustand.Aktuell, installiert,
            CliAktualisierer.Vergleiche(quelle, installiert) < 0 ? installiert : quelle, "Gebauter Stand ist aktuell.");
    }

    public async Task<PruefErgebnis> AktualisierenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch)
    {
        var skript = Path.Combine(Pfade.RepoWurzel, (eintrag.Skript ?? "").Replace('/', Path.DirectorySeparatorChar));
        if (!File.Exists(skript))
            return new PruefErgebnis(UpdateZustand.Fehler, Meldung: "Skript fehlt: " + skript);

        // The check reports "update available" as soon as origin/main carries commits for this
        // folder, but the scripts only build what is on disk. Without pulling first they answer
        // "already current", the next check finds the same commits again, and the card asks for
        // the same update over and over. Same fast-forward-only pull the launcher itself does.
        var (hinterstand, gebautVoraus) = await HinterstandMitBasisAsync(Pfade.RepoWurzel, eintrag.RepoOrdner, protokoll, abbruch,
            basis: GebauterCommit(eintrag));
        var quellArg = "";
        // Building origin/main past the checkout is only right while HEAD carries nothing of its own: with
        // unpushed local commits (diverged history) that build would silently leave them out.
        var ausGitMoeglich = !string.IsNullOrWhiteSpace(eintrag.QuellArgument)
                             && await IstVorfahrAsync(Pfade.RepoWurzel, "HEAD", "origin/main", abbruch);
        // "0 behind" does not mean clean: a collided stash pop leaves conflict markers after HEAD has moved. On 22.12.2026 the
        // launcher was built and started that way, could not read models.json and fell back to its default model list.
        // A script that builds a commit from git is not affected.
        if (string.IsNullOrWhiteSpace(eintrag.QuellArgument) && KonflikteImOrdner(await RepoAbgleich.KonfliktDateienAsync(Pfade.RepoWurzel, abbruch), eintrag.RepoOrdner) is { Count: > 0 } konflikte)
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: "Ungelöste Git-Konflikte in " + string.Join(", ", konflikte.Take(5)) + (konflikte.Count > 5 ? " …" : "")
                         + " – nichts gebaut, nichts beendet. Erst die Konflikte auflösen.");
        // Off the UI thread: the folder of the launcher carries thousands of profile files.
        var lokalNeuer = await Task.Run(() => LokaleQuelleNeuer(eintrag, protokoll), abbruch);
        if (!DarfSkriptStarten(hinterstand, !string.IsNullOrWhiteSpace(eintrag.RepoOrdner), lokalNeuer))
            return new PruefErgebnis(UpdateZustand.Fehler,
                // Offline is no defect of the tool: with the prefix no repair session starts for it.
                Meldung: (await Netzdienst.InternetErreichbarAsync() ? "" : CliAktualisierer.NetzGestoertMeldung)
                         + "Der Git-Stand ließ sich nicht abfragen, und lokal liegt kein neuerer Quellcode als im "
                         + "gebauten Programm. Das Update-Skript wurde nicht gestartet – es würde nur den "
                         + "unveränderten Stand bauen. Netz und Repo prüfen, dann erneut versuchen.");
        if (hinterstand is null && !string.IsNullOrWhiteSpace(eintrag.RepoOrdner))
            protokoll.Report("Git-Stand unbekannt, aber lokal liegt neuerer Quellcode – das Skript baut den vorhandenen Checkout.");
        if (hinterstand > 0)
        {
            // HinterstandAsync has just fetched, so a merge is all a pull would still do. Unlike a
            // pull it does not depend on the machine's pull.rebase setting.
            protokoll.Report("git merge --ff-only (" + hinterstand + " neue Commit(s) für " + eintrag.RepoOrdner + ")");
            var zug = await RepoAbgleich.VorspulenAsync(Pfade.RepoWurzel, nutzerStart: true, protokoll, abbruch);
            protokoll.Report(zug.Ausgabe);
            if (Kommandozeile.UnsauberesEnde(zug) is { } unsauber) return unsauber;
            if (zug.ExitCode != 0)
            {
                // Foreign work in the shared checkout (a collided stash pop, overlapping changes) blocked the
                // fast-forward for days and with it every update (20.–24.12.2026). A script that can build a
                // commit straight from git builds origin/main instead; the working tree stays untouched.
                var ziel = ausGitMoeglich ? await UpstreamCommitAsync(Pfade.RepoWurzel, abbruch) : null;
                if (ziel is null)
                    return new PruefErgebnis(UpdateZustand.Fehler,
                        Meldung: "Das Repo ließ sich nicht vorspulen (" + RepoAbgleich.VorspulGrund(zug) + "). "
                                 + "Das Update-Skript wurde nicht gestartet.",
                        Protokoll: zug.Ausgabe);
                protokoll.Report("Arbeitsbaum blockiert das Vorspulen (" + RepoAbgleich.VorspulGrund(zug) + ") – das Skript baut origin/main "
                                 + ziel[..Math.Min(9, ziel.Length)] + " direkt aus Git, der Arbeitsbaum bleibt unberührt.");
                quellArg = " " + eintrag.QuellArgument!.Trim() + " " + ziel;
            }
        }
        // The exe was built from a commit ahead of the still-blocked HEAD: a plain run would build HEAD and
        // install an older version than the one running. Build origin/main from git again instead.
        if (quellArg.Length == 0 && gebautVoraus && ausGitMoeglich && await UpstreamCommitAsync(Pfade.RepoWurzel, abbruch) is { } oben)
        {
            protokoll.Report("Der gebaute Stand liegt vor HEAD (Checkout blockiert) – das Skript baut origin/main "
                             + oben[..9] + " direkt aus Git statt des älteren HEAD.");
            quellArg = " " + eintrag.QuellArgument!.Trim() + " " + oben;
        }

        var args = ("-NoProfile -ExecutionPolicy Bypass -File \"" + skript + "\" " + eintrag.SkriptArgumente).TrimEnd() + quellArg;
        protokoll.Report("pwsh " + args);
        protokoll.Report("Das Skript zeigt gleich ein Ja/Nein-Fenster, sofern seine Vorprüfung nichts beanstandet. Ohne Klick auf 'Ja' passiert nichts.");

        // The scripts wait up to 240 s for the click, so the timeout must sit clearly above that.
        var zeitlimit = TimeSpan.FromSeconds(Math.Max(eintrag.DialogWartezeitSekunden, 300) + eintrag.ZeitlimitMinuten * 60);
        var selbst = eintrag.Id.Equals(ViewModels.Sammelplan.SelbstId, StringComparison.OrdinalIgnoreCase);
        // The script's helper then waits for this very process to end (the app ends itself once
        // its report is written) instead of closing it from outside.
        if (selbst) args += Selbstupdate.PidArgument;

        var exeVorher = await FingerabdruckAsync(eintrag, abbruch);
        var lauf = await Kommandozeile.AusfuehrenAsync(PwshPfad(), args, zeitlimit, Pfade.RepoWurzel, abbruch);
        protokoll.Report(lauf.Ausgabe);
        var exeNachher = await FingerabdruckAsync(eintrag, abbruch);

        return Auswerten(lauf, eintrag.StatusPraefix, !string.IsNullOrWhiteSpace(exeVorher) && exeVorher == exeNachher, selbst);
    }

    internal static List<string> KonflikteImOrdner(IEnumerable<string> konflikte, string? ordner)
        => string.IsNullOrWhiteSpace(ordner) ? []
            : konflikte.Where(d => d.Replace('\\', '/').StartsWith(ordner.Trim('/', '\\').Replace('\\', '/') + "/", StringComparison.OrdinalIgnoreCase)).ToList();

    /// <summary>
    /// Without a git answer the script would build whatever is on disk. That is only worth a run
    /// when the disk demonstrably holds newer build sources than the built exe -- otherwise it
    /// reproduces exactly the "same update again" loop.
    /// </summary>
    internal static bool DarfSkriptStarten(int? hinterstand, bool hatRepoOrdner, bool lokaleQuelleNeuer)
        => !hatRepoOrdner || hinterstand is not null || lokaleQuelleNeuer;

    /// <summary>
    /// Independent of git: is the source version newer than the exe, or is any build source file
    /// newer than it? The second test is the one update-launcher.ps1 itself uses.
    /// </summary>
    private static bool LokaleQuelleNeuer(ProgrammEintrag eintrag, IProgress<string> protokoll)
    {
        var exe = Pfade.Aufloesen(eintrag.ExePfadWirksam);
        var installiert = InstallierteVersion(eintrag);
        var quelle = QuellVersion(eintrag);
        if (!string.IsNullOrWhiteSpace(quelle) && !string.IsNullOrWhiteSpace(installiert)
            && CliAktualisierer.Vergleiche(quelle, installiert) > 0)
            return true;

        if (string.IsNullOrWhiteSpace(exe) || !File.Exists(exe) || string.IsNullOrWhiteSpace(eintrag.RepoOrdner))
            return false;
        try
        {
            var ordner = Path.Combine(Pfade.RepoWurzel, eintrag.RepoOrdner.Replace('/', Path.DirectorySeparatorChar));
            return QuelleNeuerAlsBuild(ordner, File.GetLastWriteTimeUtc(exe));
        }
        catch (Exception ex)
        {
            protokoll.Report("Lokaler Quellstand nicht lesbar: " + ex.Message);
            return false;
        }
    }

    /// <summary>True if a build source below the folder (bin/obj excluded) is newer than the build.</summary>
    internal static bool QuelleNeuerAlsBuild(string ordner, DateTime buildZeitUtc)
    {
        if (!Directory.Exists(ordner)) return false;
        var trenner = Path.DirectorySeparatorChar;
        return BauQuellen
            .SelectMany(m => Directory.EnumerateFiles(ordner, m, SearchOption.AllDirectories))
            .Where(d => !d.Contains(trenner + "bin" + trenner, StringComparison.OrdinalIgnoreCase)
                        && !d.Contains(trenner + "obj" + trenner, StringComparison.OrdinalIgnoreCase))
            .Any(d => File.GetLastWriteTimeUtc(d) > buildZeitUtc);
    }

    /// <summary>
    /// Maps the script's status line onto a card state. "started" alone is not proof of an update:
    /// update-launcher.ps1 also says "started" when the build was already current and it only
    /// launched the existing exe. Reported as a finished update, the unchanged fingerprint then
    /// turned it into "not verified", the card offered the same update again -- the endless loop.
    /// </summary>
    /// <param name="selbst">
    /// The UpdateZentrale itself: its script builds into a side folder and copies the new build in
    /// only after this process has ended. "started" is therefore a pending update, confirmed by the
    /// new instance at its start -- never "the build was already current".
    /// </param>
    internal static PruefErgebnis Auswerten(BefehlErgebnis lauf, string? statusPraefix, bool buildUnveraendert, bool selbst = false)
    {
        // How the process ended outranks what it printed: a "started" written before a timeout,
        // a cancel or a tree that could not be ended fully is never a finished update.
        if (Kommandozeile.UnsauberesEnde(lauf) is { } unsauber) return unsauber;

        var status = StatusLesen(lauf.Ausgabe, statusPraefix);
        if (status == "cancelled")
            return new PruefErgebnis(UpdateZustand.Abgebrochen,
                Meldung: "Du hast im Ja/Nein-Fenster auf 'Nein' geklickt – es wurde nichts geändert.", Protokoll: lauf.Ausgabe);
        if (status == "no-answer")
            return new PruefErgebnis(UpdateZustand.Abgebrochen,
                Meldung: "Kein Klick im Zeitfenster – es wurde nichts geändert.", Protokoll: lauf.Ausgabe);
        if (status is "failed" or "refused")
            return new PruefErgebnis(UpdateZustand.Fehler,
                Meldung: status == "refused" ? "Das Skript hat das Update verweigert – siehe Protokoll." : "Das Skript meldet einen Fehler beim Bauen oder Starten – siehe Protokoll.",
                Protokoll: lauf.Ausgabe);
        if (status == "already-current")
            return new PruefErgebnis(UpdateZustand.Aktuell, Meldung: "War bereits aktuell.", Protokoll: lauf.Ausgabe);
        if (status == "started" && selbst)
            return new PruefErgebnis(UpdateZustand.Fertig,
                Meldung: "Neu gebaut – die UpdateZentrale startet in der neuen Fassung neu und bestätigt das Update dann selbst.",
                Protokoll: lauf.Ausgabe, ErstNachNeustart: true);
        if (status == "built")
            return new PruefErgebnis(UpdateZustand.Fertig, Meldung: "Neu gebaut, aber nicht gestartet (-NoStart).", Protokoll: lauf.Ausgabe);
        if (status == "started")
            return buildUnveraendert
                ? new PruefErgebnis(UpdateZustand.Aktuell,
                    Meldung: "Der Build war bereits aktuell – das Skript hat ihn nur gestartet.", Protokoll: lauf.Ausgabe)
                : new PruefErgebnis(UpdateZustand.Fertig, Meldung: "Neue Version gebaut und gestartet.", Protokoll: lauf.Ausgabe);
        if (lauf.ExitCode == 0 && string.IsNullOrWhiteSpace(statusPraefix))
            return new PruefErgebnis(UpdateZustand.Fertig, Meldung: "Skript erfolgreich durchgelaufen.", Protokoll: lauf.Ausgabe);
        if (lauf.ExitCode == 0)
            // The script promises a status line; without it the outcome is unknown, whatever the
            // exit code says. The fingerprint comparison afterwards decides, never this guess.
            return new PruefErgebnis(UpdateZustand.Fertig,
                Meldung: "Skript endete ohne Statuszeile – das Ergebnis wird am Build-Stand geprüft.", Protokoll: lauf.Ausgabe);

        return new PruefErgebnis(UpdateZustand.Fehler,
            Meldung: "Das Skript endete mit Code " + lauf.ExitCode + ".", Protokoll: lauf.Ausgabe);
    }

    /// <summary>
    /// The csproj version only moves when someone bumps it, so it alone would report a false
    /// failure after a rebuild. The write time of the built exe is what actually changes here.
    /// </summary>
    public Task<string> FingerabdruckAsync(ProgrammEintrag eintrag, CancellationToken abbruch)
    {
        var exe = Pfade.Aufloesen(eintrag.ExePfadWirksam);
        if (string.IsNullOrWhiteSpace(exe) || !File.Exists(exe)) return Task.FromResult("");

        try
        {
            var zeit = File.GetLastWriteTimeUtc(exe).ToString("yyyy-MM-dd HH:mm:ss");
            var version = InstallierteVersion(eintrag);
            return Task.FromResult((string.IsNullOrWhiteSpace(version) ? "" : version + " vom ") + zeit);
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "provider", Schwere.Debug);
            return Task.FromResult("");
        }
    }

    /// <summary>
    /// Only files that end up in the build count. The folders also carry runtime and profile data
    /// (OpenLauncher/models.json, Profiles/**) that other machines commit all day; counted as
    /// "new commits", they announced an update the script then rightly refused to build -- and
    /// the card asked for the same update again. Same file kinds update-launcher.ps1 checks
    /// against the exe, plus the MSBuild companions that change a build just as much.
    /// </summary>
    internal static readonly string[] BauQuellen =
        { "*.cs", "*.xaml", "*.csproj", "*.props", "*.targets", "*.resx", "*.manifest" };

    /// <returns>
    /// Commits on origin/main that touch build sources of the folder; 0 without a folder; null
    /// when git could not answer -- never a silent 0, which would read as "current".
    /// </returns>
    /// <param name="bereitsGeholt">A fetch that just succeeded (RepoAbgleich) is not repeated per card.</param>
    /// <param name="basis">
    /// The commit the exe was built from (<see cref="GebauterCommit"/>), else HEAD. A build of origin/main
    /// past a blocked checkout leaves HEAD behind; counted from HEAD, the card would ask for the same update forever.
    /// </param>
    internal static async Task<int?> HinterstandAsync(string repoWurzel, string? ordner,
                                                      IProgress<string>? protokoll, CancellationToken abbruch,
                                                      bool bereitsGeholt = false, string? basis = null)
        => (await HinterstandMitBasisAsync(repoWurzel, ordner, protokoll, abbruch, bereitsGeholt, basis)).Anzahl;

    /// <returns>The count, and whether it was counted from a recorded build commit ahead of HEAD.</returns>
    internal static async Task<(int? Anzahl, bool GebautVoraus)> HinterstandMitBasisAsync(string repoWurzel, string? ordner,
        IProgress<string>? protokoll, CancellationToken abbruch, bool bereitsGeholt = false, string? basis = null)
    {
        if (string.IsNullOrWhiteSpace(ordner)) return (0, false);

        var holen = bereitsGeholt
            ? new BefehlErgebnis(0, "", false)
            : await Kommandozeile.AusfuehrenAsync("git", "fetch --quiet", TimeSpan.FromMinutes(3), repoWurzel, abbruch);
        if (holen.Abgelaufen || holen.ExitCode != 0)
        {
            // A stale origin/main can answer "0 behind" while the real remote is ahead -- that
            // would read as "current". Without a fresh fetch the state is unknown, full stop.
            protokoll?.Report("git fetch fehlgeschlagen (" + (holen.Abgelaufen ? "Zeitlimit" : "Code " + holen.ExitCode)
                              + ") – Remote-Stand unbekannt: " + holen.Ausgabe);
            return (null, false);
        }

        // The recorded commit only counts while it lies between HEAD and origin/main. Anything else is stale: a
        // later build of HEAD by hand or a working-copy build left it behind (HEAD not its ancestor), or a rebased
        // push rewrote it (not an ancestor of origin/main). Then HEAD is the basis again.
        if (!string.IsNullOrWhiteSpace(basis)
            && !(await IstVorfahrAsync(repoWurzel, "HEAD", basis, abbruch) && await IstVorfahrAsync(repoWurzel, basis, "origin/main", abbruch)
                 && !await IstVorfahrAsync(repoWurzel, basis, "HEAD", abbruch)))
            basis = null;

        var muster = string.Join(" ", BauQuellen.Select(m => "\":(glob)" + ordner.Trim('/', '\\') + "/**/" + m + "\""));
        var von = string.IsNullOrWhiteSpace(basis) ? "HEAD" : basis;
        var zaehl = await Kommandozeile.AusfuehrenAsync("git",
            "rev-list --count " + von + "..origin/main -- " + muster,
            TimeSpan.FromMinutes(2), repoWurzel, abbruch);
        // An unknown recorded commit (history rewritten, shallow clone) falls back to HEAD, never to "unknown".
        if (von != "HEAD" && !zaehl.Abgelaufen && !zaehl.Abgebrochen && zaehl.ExitCode != 0)
        {
            von = "HEAD";
            zaehl = await Kommandozeile.AusfuehrenAsync("git", "rev-list --count HEAD..origin/main -- " + muster,
                TimeSpan.FromMinutes(2), repoWurzel, abbruch);
        }

        int? anzahl = !zaehl.Abgelaufen && zaehl.ExitCode == 0 && int.TryParse(zaehl.Ausgabe.Trim(), out var z) ? z : null;
        protokoll?.Report("git rev-list " + (von == "HEAD" ? "HEAD" : von[..9]) + "..origin/main -- " + ordner + " (Quellcode) -> "
                          + (anzahl?.ToString() ?? "FEHLER Code " + zaehl.ExitCode + ": " + zaehl.Ausgabe));
        return (anzahl, von != "HEAD" && anzahl is not null);
    }

    /// <summary>git merge-base --is-ancestor: true only when git answers yes (exit 0).</summary>
    private static async Task<bool> IstVorfahrAsync(string repoWurzel, string vorfahr, string nachfahr, CancellationToken abbruch)
    {
        var lauf = await Kommandozeile.AusfuehrenAsync("git", "merge-base --is-ancestor " + vorfahr + " " + nachfahr,
            TimeSpan.FromSeconds(30), repoWurzel, abbruch);
        return !lauf.Abgelaufen && !lauf.Abgebrochen && lauf.ExitCode == 0;
    }

    /// <summary>Written by a script with <see cref="ProgrammEintrag.QuellArgument"/> next to the exe: the full commit it built.</summary>
    internal const string GebautAusDatei = "quelle-commit.txt";

    /// <summary>The commit recorded next to the exe, or null (no file, not a full hash, other tools).</summary>
    internal static string? GebauterCommit(ProgrammEintrag eintrag)
    {
        if (string.IsNullOrWhiteSpace(eintrag.QuellArgument)) return null;
        try
        {
            var exe = Pfade.Aufloesen(eintrag.ExePfadWirksam);
            if (string.IsNullOrWhiteSpace(exe)) return null;
            var datei = Path.Combine(Path.GetDirectoryName(exe) ?? "", GebautAusDatei);
            return LiesCommit(datei);
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "provider", Schwere.Debug);
            return null;
        }
    }

    internal static string? LiesCommit(string datei)
    {
        if (!File.Exists(datei)) return null;
        var text = File.ReadAllText(datei).Trim();
        return Regex.IsMatch(text, "^[0-9a-fA-F]{40}$") ? text.ToLowerInvariant() : null;
    }

    /// <summary>The full hash of origin/main (just fetched by <see cref="HinterstandAsync"/>), or null.</summary>
    private static async Task<string?> UpstreamCommitAsync(string repoWurzel, CancellationToken abbruch)
    {
        var lauf = await Kommandozeile.AusfuehrenAsync("git", "rev-parse --verify --quiet origin/main^{commit}",
            TimeSpan.FromSeconds(30), repoWurzel, abbruch);
        var sha = lauf.Ausgabe.Trim();
        return !lauf.Abgelaufen && lauf.ExitCode == 0 && Regex.IsMatch(sha, "^[0-9a-fA-F]{40}$") ? sha : null;
    }

    /// <summary>rebuild-overlay.ps1 requires PowerShell 7; fall back only if pwsh is missing.</summary>
    private static string PwshPfad()
    {
        var kandidaten = new[]
        {
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "PowerShell", "7", "pwsh.exe"),
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Microsoft", "WindowsApps", "pwsh.exe")
        };
        return kandidaten.FirstOrDefault(File.Exists) ?? "powershell.exe";
    }

    /// <summary>
    /// The LAST line that starts with the prefix. Only line starts count: rebuild-overlay.ps1 once
    /// printed its own source (an uninvoked script block), and the first line merely containing
    /// "OVERLAY_UPDATE_STATUS=no-answer" inside a Write-Host call read as the script's answer.
    /// </summary>
    internal static string StatusLesen(string ausgabe, string? praefix)
    {
        if (string.IsNullOrWhiteSpace(praefix)) return "";
        var status = "";
        foreach (var zeile in ausgabe.Split('\n'))
        {
            var text = zeile.Trim();
            if (!text.StartsWith(praefix, StringComparison.OrdinalIgnoreCase)) continue;
            status = text.Substring(praefix.Length).Trim().Split(' ', StringSplitOptions.RemoveEmptyEntries).FirstOrDefault() ?? "";
        }
        return status;
    }

    /// <summary>
    /// The built version. The exe of a .NET app is only its host, the code sits in the dll beside it: a copy run that
    /// stumbled over a locked dll left a new exe with the old code, and the card called that "current". The older of the two counts.
    /// </summary>
    internal static string GebauteVersion(string exe)
    {
        static string Lesen(string datei)
        {
            var info = System.Diagnostics.FileVersionInfo.GetVersionInfo(datei);
            return info.FileVersion ?? info.ProductVersion ?? "";
        }
        var version = Lesen(exe);
        var dll = Path.ChangeExtension(exe, ".dll");
        if (!File.Exists(dll)) return version;
        var code = Lesen(dll);
        return code.Length > 0 && CliAktualisierer.Vergleiche(code, version) < 0 ? code : version;
    }

    private static string InstallierteVersion(ProgrammEintrag eintrag)
    {
        var exe = Pfade.Aufloesen(eintrag.ExePfadWirksam);
        if (string.IsNullOrWhiteSpace(exe) || !File.Exists(exe)) return "";
        try
        {
            return GebauteVersion(exe);
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "provider", Schwere.Debug);
            return "";
        }
    }

    /// <summary>
    /// Reads the csproj Version element -- the single source of truth for these tools -- from the
    /// committed state (HEAD), not the working copy: update-zentrale.ps1 builds HEAD, and an
    /// uncommitted bump of a parallel session would otherwise offer an update that never arrives.
    /// Falls back to the working copy when git cannot answer.
    /// See bugs/bug-cases/2026-12-08-updatezentrale-selbstupdate-baut-fremde-arbeitskopie.md.
    /// </summary>
    private static string QuellVersion(ProgrammEintrag eintrag, string stand = "HEAD")
    {
        if (string.IsNullOrWhiteSpace(eintrag.ProjektDatei)) return "";
        var datei = Path.Combine(Pfade.RepoWurzel, eintrag.ProjektDatei.Replace('/', Path.DirectorySeparatorChar));
        try
        {
            var text = CommitteterInhalt(Pfade.RepoWurzel, eintrag.ProjektDatei.Replace('\\', '/'), stand)
                       ?? (stand == "HEAD" && File.Exists(datei) ? File.ReadAllText(datei) : "");
            var treffer = Regex.Match(text, @"<Version>\s*([^<\s]+)\s*</Version>");
            return treffer.Success ? treffer.Groups[1].Value : "";
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "provider", Schwere.Debug);
            return "";
        }
    }

    /// <summary>The file's content at HEAD (git show), or null when git fails or takes over 10 s.</summary>
    private static string? CommitteterInhalt(string repoWurzel, string relativ, string stand)
    {
        try
        {
            var start = new System.Diagnostics.ProcessStartInfo("git")
            {
                WorkingDirectory = repoWurzel,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                UseShellExecute = false,
                CreateNoWindow = true,
                StandardOutputEncoding = System.Text.Encoding.UTF8,
            };
            start.ArgumentList.Add("show");
            start.ArgumentList.Add(stand + ":" + relativ);
            using var prozess = System.Diagnostics.Process.Start(start);
            if (prozess is null) return null;
            var ausgabe = prozess.StandardOutput.ReadToEndAsync();
            _ = prozess.StandardError.ReadToEndAsync();
            if (!prozess.WaitForExit(10_000))
            {
                try { prozess.Kill(true); } catch (Exception diagAusnahme) { Diagnose.Gefangen(diagAusnahme, "provider", Schwere.Debug); }
                return null;
            }
            return prozess.ExitCode == 0 ? ausgabe.GetAwaiter().GetResult() : null;
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "provider", Schwere.Debug);
            return null;
        }
    }
}
