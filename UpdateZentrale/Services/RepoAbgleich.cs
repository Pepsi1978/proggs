using System.IO;
using System.Text;

namespace UpdateZentrale.Services;

/// <param name="GeholtOk">git fetch answered: origin/main is fresh.</param>
/// <param name="GezogenOk">The checkout is at origin's state (fast-forwarded or already there).</param>
public sealed record AbgleichErgebnis(bool GeholtOk, bool GezogenOk, string Meldung, DateTime Zeit);

/// <summary>
/// Brings ~/proggs to the state of origin before the own tools are checked: fetch, then
/// fast-forward only -- never a merge, never a rebase, never a stash. The own tools are built
/// from this checkout, so a check against an old checkout can only ever say "there are commits",
/// not which version is waiting.
///
/// One run serves every caller: four cards checking at once share a single fetch instead of
/// each starting their own, and a result stays valid for two minutes.
/// </summary>
public static class RepoAbgleich
{
    private static readonly TimeSpan Gueltig = TimeSpan.FromMinutes(2);
    private static readonly object Sperre = new();
    private static readonly Dictionary<string, Task<AbgleichErgebnis>> Laeufe = new(StringComparer.OrdinalIgnoreCase);

    public static Task<AbgleichErgebnis> AbgleichenAsync(string repoWurzel, bool erzwingen = false)
    {
        lock (Sperre)
        {
            if (Laeufe.TryGetValue(repoWurzel, out var lauf))
            {
                var nochGut = !lauf.IsCompleted
                              || (!erzwingen && lauf.Status == TaskStatus.RanToCompletion && lauf.Result.GeholtOk
                                  && DateTime.Now - lauf.Result.Zeit < Gueltig);
                if (nochGut) return lauf;
            }

            lauf = AusfuehrenAsync(repoWurzel);
            Laeufe[repoWurzel] = lauf;
            return lauf;
        }
    }

    private static async Task<AbgleichErgebnis> AusfuehrenAsync(string repoWurzel)
    {
        try
        {
            var holen = await Kommandozeile.AusfuehrenAsync("git", "fetch --quiet", TimeSpan.FromMinutes(2), repoWurzel);
            if (holen.Abgelaufen || holen.ExitCode != 0)
                return Melden(new AbgleichErgebnis(false, false,
                    "git fetch fehlgeschlagen (" + (holen.Abgelaufen ? "Zeitlimit" : "Code " + holen.ExitCode) + "): "
                    + Kurz(holen.Ausgabe), DateTime.Now));

            // Fast-forward only: with local changes in the way or a diverged history git refuses
            // and changes nothing. The cards then still count the commits that are waiting.
            var ziehen = await VorspulenAsync(repoWurzel, nutzerStart: false);
            if (ziehen.Abgelaufen || ziehen.ExitCode != 0)
                return Melden(new AbgleichErgebnis(true, false,
                    "Repo ließ sich nicht vorspulen (" + VorspulGrund(ziehen) + "): "
                    + Kurz(ziehen.Ausgabe), DateTime.Now));

            return Melden(new AbgleichErgebnis(true, true, "Repo ist auf dem Stand von origin.", DateTime.Now));
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "repo", "Repo-Abgleich", Schwere.Warnung);
            return new AbgleichErgebnis(false, false, "Repo-Abgleich fehlgeschlagen: " + ex.Message, DateTime.Now);
        }
    }

    /// <summary>
    /// A large catch-up checks out thousands of files and fetches LFS blobs. A short limit would
    /// kill exactly that run and leave the half-finished state the steps below have to repair.
    /// </summary>
    internal static readonly TimeSpan VorspulZeitlimit = TimeSpan.FromMinutes(15);

    /// <summary>A lock younger than this may belong to a git that is only just starting.</summary>
    internal static readonly TimeSpan SperreMindestalter = TimeSpan.FromMinutes(2);

    /// <summary>
    /// Fast-forwards the checkout to its upstream. An orphaned index.lock is always removed. What
    /// touches the index or moves local changes aside runs only for an update the user started:
    /// the check before it also runs unattended, while parallel sessions have files staged.
    /// </summary>
    /// <param name="nutzerStart">
    /// A refused fast-forward may first be finished as a killed run, then retried with autostash.
    /// In that order: an autostash on a half-finished run would stash thousands of pseudo-changes.
    /// </param>
    /// <param name="gitLaeuft">Test seam: is a git process alive on this machine?</param>
    internal static async Task<BefehlErgebnis> VorspulenAsync(string repoWurzel, bool nutzerStart,
        IProgress<string>? protokoll = null, CancellationToken abbruch = default, Func<bool>? gitLaeuft = null)
    {
        await SperreFreimachenAsync(repoWurzel, protokoll, abbruch, gitLaeuft ?? GitProzessLaeuft);

        var zug = await Kommandozeile.AusfuehrenAsync("git", "merge --ff-only --quiet @{u}",
            VorspulZeitlimit, repoWurzel, abbruch);
        if (zug.ExitCode == 0 || zug.Abgelaufen || zug.Abgebrochen || !nutzerStart
            || zug.Ausgabe.Contains("index.lock", StringComparison.OrdinalIgnoreCase))
            return zug;

        if (await HalbesVorspulenVollendenAsync(repoWurzel, protokoll, abbruch) is { } repariert) return repariert;

        // A conflicting autostash leaves conflict markers in the conflicting files and parks the local
        // work in the stash: in a working tree shared with parallel sessions that is someone else's
        // unfinished file (12.12.2026). Refuse up front instead; runtime files are resolved below.
        if (await UeberschneidungAsync(repoWurzel, abbruch) is { Count: > 0 } kollidiert)
            return new BefehlErgebnis(1, Ueberschneidung + string.Join(", ", kollidiert.Take(5))
                                         + (kollidiert.Count > 5 ? " …" : "") + " – nichts vorgespult, nichts gestasht.", false);

        var mitStash = await Kommandozeile.AusfuehrenAsync("git", "merge --ff-only --quiet --autostash @{u}",
            VorspulZeitlimit, repoWurzel, abbruch);
        // git reports success here: the tree is at the upstream, the local changes wait in the stash.
        // Decided by the unmerged files, not by git's wording: git 2.56 says "applying them resulted in
        // conflicts" instead of "safe in the stash", and the conflict passed as a clean fast-forward.
        if (mitStash.ExitCode == 0 && (MeldetStashKonflikt(mitStash.Ausgabe) || (await KonfliktDateienAsync(repoWurzel, abbruch)).Count > 0))
        {
            // Only runtime files collided and they are resolved: the stash is fully applied, the
            // fast-forward succeeded and the stash entry would only be a stale duplicate (as on the Mac).
            // Dropped only when the top entry really is this autostash -- otherwise it may hold the only
            // copy of the local work, or be an older stash of someone else.
            if (await LaufzeitdateienEntkonfliktenAsync(repoWurzel, protokoll, abbruch) && await AutostashObenAsync(repoWurzel, abbruch))
            {
                // A conflicted apply leaves the cleanly merged paths staged; a clean autostash leaves them
                // unstaged. Otherwise a parallel session's `git commit` without paths takes them along.
                await Kommandozeile.AusfuehrenAsync("git", "reset --quiet", TimeSpan.FromMinutes(2), repoWurzel, abbruch);
                await Kommandozeile.AusfuehrenAsync("git", "stash drop --quiet", TimeSpan.FromMinutes(2), repoWurzel, abbruch);
                Berichten(protokoll, "repo.laufzeitdatei", "Nur Laufzeitdateien kollidierten, der Autostash ist vollständig übernommen.");
                return mitStash;
            }
            return mitStash with { ExitCode = 1 };
        }
        return mitStash;
    }

    internal const string Ueberschneidung = "Lokale Änderungen stehen im Konflikt mit den neuen Commits: ";

    /// <summary>
    /// Files where applying the local changes on top of the incoming commits would really conflict,
    /// runtime files excepted -- the autostash's own three-way merge, predicted without touching the
    /// working tree or the stash list (`git stash create` + `git merge-tree`). The same file changed
    /// at different places merges cleanly and must still fast-forward: shared files like
    /// .claude/agent-memory/shared/* are changed locally almost always. Empty when nothing conflicts
    /// or git cannot tell (then git's own answer and the conflict check after the merge decide).
    /// </summary>
    private static async Task<List<string>> UeberschneidungAsync(string repoWurzel, CancellationToken abbruch)
    {
        var limit = TimeSpan.FromMinutes(2);
        var stash = await Kommandozeile.AusfuehrenAsync("git", "stash create", limit, repoWurzel, abbruch);
        // Ausgabe carries stderr too: with core.autocrlf git adds "warning: in the working copy of …" lines.
        var lokal = GitZeilen(stash.Ausgabe).FirstOrDefault(IstObjektId);
        if (stash.ExitCode != 0 || lokal is null) return [];
        var probe = await Kommandozeile.AusfuehrenAsync("git",
            "merge-tree --write-tree --name-only --no-messages --merge-base=HEAD " + lokal + " @{u}", limit, repoWurzel, abbruch);
        if (probe.ExitCode != 1) return [];
        // Output: the tree id, then one conflicted path per line.
        return GitZeilen(probe.Ausgabe).Where(d => !IstObjektId(d) && !IstLaufzeitdatei(d))
                                       .Distinct(StringComparer.OrdinalIgnoreCase).ToList();
    }

    /// <summary>The lines of a git answer without git's own notes (warning/hint/error), which Ausgabe also carries.</summary>
    internal static IEnumerable<string> GitZeilen(string? ausgabe)
        => (ausgabe ?? "").Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
                          .Where(z => !z.StartsWith("warning:", StringComparison.OrdinalIgnoreCase)
                                      && !z.StartsWith("hint:", StringComparison.OrdinalIgnoreCase)
                                      && !z.StartsWith("error:", StringComparison.OrdinalIgnoreCase)
                                      && !z.StartsWith("fatal:", StringComparison.OrdinalIgnoreCase));

    private static bool IstObjektId(string z)
        => z.Length is 40 or 64 && z.All(c => c is >= '0' and <= '9' or >= 'a' and <= 'f');

    private static async Task<bool> AutostashObenAsync(string repoWurzel, CancellationToken abbruch)
    {
        var oben = await Kommandozeile.AusfuehrenAsync("git", "stash list -1 --format=%gs", TimeSpan.FromMinutes(2), repoWurzel, abbruch);
        return oben.ExitCode == 0 && GitZeilen(oben.Ausgabe).FirstOrDefault() is { } eintrag
               && eintrag.Contains("autostash", StringComparison.OrdinalIgnoreCase);
    }

    private static bool IstLaufzeitdatei(string pfad)
        => Laufzeitdateien.Contains(pfad.Replace('\\', '/'), StringComparer.OrdinalIgnoreCase);

    private static readonly string[] StashKonflikte = ["safe in the stash", "resulted in conflicts"];

    internal static bool MeldetStashKonflikt(string? ausgabe)
        => StashKonflikte.Any(k => (ausgabe ?? "").Contains(k, StringComparison.OrdinalIgnoreCase));

    /// <summary>The unmerged paths; empty when there are none or git cannot tell.</summary>
    private static async Task<List<string>> KonfliktDateienAsync(string repoWurzel, CancellationToken abbruch)
    {
        var offen = await Kommandozeile.AusfuehrenAsync("git", "diff --name-only --diff-filter=U", TimeSpan.FromMinutes(2), repoWurzel, abbruch);
        return offen.ExitCode == 0 ? GitZeilen(offen.Ausgabe).ToList() : [];
    }

    /// <summary>
    /// Files the OpenLauncher rewrites at runtime (models.json) and that are versioned at the same time.
    /// A collision with the autostash leaves conflict markers in them; the launcher cannot parse that,
    /// falls back to its defaults and overwrites the user's model list (hidden models, order, providers).
    /// </summary>
    /// Full path from the repo root, so a same-named file of another project is never touched (as on the Mac).
    private static readonly string[] Laufzeitdateien = ["OpenLauncher/models.json"];

    /// <summary>
    /// After a colliding autostash the user's own state of a runtime file wins: take the stash side
    /// ("theirs" while applying a stash) and unstage it. The other conflicted files keep their markers.
    /// </summary>
    /// <returns>true when no conflict is left afterwards (all of them were runtime files).</returns>
    private static async Task<bool> LaufzeitdateienEntkonfliktenAsync(string repoWurzel, IProgress<string>? protokoll,
                                                                      CancellationToken abbruch)
    {
        var limit = TimeSpan.FromMinutes(2);
        var offen = await KonfliktDateienAsync(repoWurzel, abbruch);
        // Nothing resolved is no proof the stash was applied (git may keep it after a failed apply): keep it.
        if (offen.Count == 0) return false;

        var alleGeloest = true;
        foreach (var zeile in offen)
        {
            if (!IstLaufzeitdatei(zeile)) { alleGeloest = false; continue; }

            var lokal = await Kommandozeile.AusfuehrenAsync("git", $"checkout --theirs -- \"{zeile}\"", limit, repoWurzel, abbruch);
            if (lokal.ExitCode != 0) { alleGeloest = false; continue; }
            await Kommandozeile.AusfuehrenAsync("git", $"reset --quiet -- \"{zeile}\"", limit, repoWurzel, abbruch);
            Berichten(protokoll, "repo.laufzeitdatei", $"{zeile}: Konflikt mit dem Autostash, der lokale Stand bleibt erhalten.");
        }
        return alleGeloest;
    }

    /// <summary>The real reason for a refused fast-forward, not a guess at the usual one.</summary>
    internal static string VorspulGrund(BefehlErgebnis lauf)
    {
        if (lauf.Abgebrochen) return "abgebrochen";
        if (lauf.Abgelaufen) return "Zeitlimit überschritten";
        var ausgabe = lauf.Ausgabe ?? "";
        if (ausgabe.StartsWith(Ueberschneidung, StringComparison.Ordinal))
            return "lokale Änderungen stehen im Konflikt mit den neuen Commits – nichts angefasst";
        if (MeldetStashKonflikt(ausgabe))
            return "lokale Änderungen kollidieren mit den neuen Commits, sie liegen jetzt im Git-Stash";
        return ausgabe.Contains("index.lock", StringComparison.OrdinalIgnoreCase)
            ? "Git-Sperre .git/index.lock: ein anderer Git-Prozess läuft, oder ein abgebrochener hat sie hinterlassen"
            : "lokale Änderungen oder abweichender Verlauf";
    }

    /// <summary>Git keeps its process alive as long as it holds the lock, also during a commit hook.</summary>
    internal static bool SperreVerwaist(DateTime sperreZeitUtc, DateTime jetztUtc, bool gitLaeuft)
        => !gitLaeuft && jetztUtc - sperreZeitUtc >= SperreMindestalter;

    private static bool GitProzessLaeuft()
        => Prozessdienst.LaeuftNachName("git") || Prozessdienst.LaeuftNachName("git-lfs");

    /// <summary>
    /// A running git gets a minute to finish. An orphaned lock is removed, because every later git
    /// call in this repo would otherwise fail with it. If neither applies, the caller's git call
    /// reports the lock.
    /// </summary>
    private static async Task SperreFreimachenAsync(string repoWurzel, IProgress<string>? protokoll,
        CancellationToken abbruch, Func<bool> gitLaeuft)
    {
        var sperre = Path.Combine(repoWurzel, ".git", "index.lock");
        var bis = DateTime.UtcNow.AddSeconds(60);
        while (File.Exists(sperre))
        {
            try
            {
                if (SperreVerwaist(File.GetLastWriteTimeUtc(sperre), DateTime.UtcNow, gitLaeuft()))
                {
                    File.Delete(sperre);
                    Berichten(protokoll, "repo.sperre", "Verwaiste Git-Sperre .git/index.lock entfernt.");
                    return;
                }
                if (DateTime.UtcNow >= bis) return;
                await Task.Delay(TimeSpan.FromSeconds(3), abbruch);
            }
            catch (OperationCanceledException)
            {
                return;
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                Diagnose.Gefangen(ex, "repo", Schwere.Warnung);
                return;
            }
        }
    }

    /// <summary>Below this nothing tells a killed run from ordinary local work, and autostash copes.</summary>
    private const int HalbMindestens = 10;

    /// <summary>
    /// Git writes the files first and moves HEAD last, so a run killed in between leaves files that
    /// match the upstream while differing from HEAD. Nobody produces those by hand in numbers.
    /// </summary>
    /// <param name="geschrieben">Differs from HEAD, matches the upstream: written by the killed run.</param>
    /// <param name="eigeneArbeit">Differs from both: real local work.</param>
    internal static bool IstHalbesVorspulen(int geschrieben, int eigeneArbeit)
        => geschrieben >= HalbMindestens && geschrieben > eigeneArbeit;

    /// <summary>
    /// Finishes a killed fast-forward at any point it died. Each file counts by what it holds:
    /// a file still equal to HEAD was simply not written yet and is taken from the upstream, and a
    /// file differing from both is local work and stays. HEAD moves last, so a failure on the way
    /// leaves the state in which the next run tries again.
    /// </summary>
    /// <returns>Null when this is no killed fast-forward; otherwise the outcome of the repair.</returns>
    private static async Task<BefehlErgebnis?> HalbesVorspulenVollendenAsync(string repoWurzel, IProgress<string>? protokoll,
                                                                            CancellationToken abbruch)
    {
        var limit = TimeSpan.FromMinutes(5);

        var vorfahr = await Kommandozeile.AusfuehrenAsync("git", "merge-base --is-ancestor HEAD @{u}", limit, repoWurzel, abbruch);
        if (vorfahr.ExitCode != 0) return null;

        // Something staged belongs to a parallel session, and a reset would take it out of the index.
        var vorgemerkt = await Kommandozeile.AusfuehrenAsync("git", "diff --cached --quiet", limit, repoWurzel, abbruch);
        if (vorgemerkt.ExitCode != 0) return null;

        const string nurPfade = "-c core.quotePath=false -c core.safecrlf=false diff --name-only";
        var zuHead = await Kommandozeile.AusfuehrenAsync("git", nurPfade, limit, repoWurzel, abbruch);
        if (zuHead.ExitCode != 0) return null;
        var geaendert = Pfade(zuHead.Ausgabe);
        if (geaendert.Count < HalbMindestens) return null;

        // A separate index compares the working tree with the upstream without touching the real one.
        var tempIndex = Path.Combine(Path.GetTempPath(), "updatezentrale-index-" + Guid.NewGuid().ToString("N"));
        var umgebung = new Dictionary<string, string> { ["GIT_INDEX_FILE"] = tempIndex };
        HashSet<string> zuUpstream;
        try
        {
            var lesen = await Kommandozeile.AusfuehrenAsync("git", "read-tree @{u}", limit, repoWurzel, abbruch, zusatzUmgebung: umgebung);
            if (lesen.ExitCode != 0) return null;
            var vergleich = await Kommandozeile.AusfuehrenAsync("git", nurPfade, limit, repoWurzel, abbruch, zusatzUmgebung: umgebung);
            if (vergleich.ExitCode != 0) return null;
            zuUpstream = Pfade(vergleich.Ausgabe);
        }
        finally
        {
            DateienLoeschen(tempIndex, tempIndex + ".lock");
        }

        var eigeneArbeit = geaendert.Count(zuUpstream.Contains);
        if (!IstHalbesVorspulen(geaendert.Count - eigeneArbeit, eigeneArbeit)) return null;

        var nachholen = zuUpstream
            .Where(p => !geaendert.Contains(p) || !File.Exists(Path.Combine(repoWurzel, p)))
            .ToList();
        if (nachholen.Count > 0)
        {
            var liste = Path.Combine(Path.GetTempPath(), "updatezentrale-pfade-" + Guid.NewGuid().ToString("N"));
            try
            {
                await File.WriteAllLinesAsync(liste, nachholen, new UTF8Encoding(false), abbruch);
                var holen = await Kommandozeile.AusfuehrenAsync("git", "checkout @{u} --pathspec-from-file=\"" + liste + "\"",
                    VorspulZeitlimit, repoWurzel, abbruch);
                if (holen.ExitCode != 0) return holen;
            }
            finally
            {
                DateienLoeschen(liste);
            }
        }

        // Removed upstream, untouched here: the killed run simply had not got to it yet.
        var entfernt = await Kommandozeile.AusfuehrenAsync("git", "-c core.quotePath=false diff --name-only --diff-filter=D HEAD @{u}",
            limit, repoWurzel, abbruch);
        if (entfernt.ExitCode == 0)
            DateienLoeschen(Pfade(entfernt.Ausgabe).Where(p => !geaendert.Contains(p))
                                                   .Select(p => Path.Combine(repoWurzel, p)).ToArray());

        var zurueck = await Kommandozeile.AusfuehrenAsync("git", "reset -q --mixed @{u}", VorspulZeitlimit, repoWurzel, abbruch);
        if (zurueck.ExitCode != 0) return zurueck;

        var meldung = "Abgebrochenes Vorspulen vollendet: HEAD und Index auf den Stand von origin gesetzt, "
                      + nachholen.Count + " Datei(en) nachgeholt, " + eigeneArbeit + " lokale Änderung(en) behalten.";
        Berichten(protokoll, "repo.halbes-vorspulen", meldung);
        return new BefehlErgebnis(0, meldung, false);
    }

    /// <summary>The output also carries stderr; only lines that cannot be git's own messages are paths.</summary>
    private static HashSet<string> Pfade(string ausgabe)
        => (ausgabe ?? "").Split('\n').Select(z => z.Trim().Trim('"'))
            .Where(z => z.Length > 0 && !z.StartsWith("warning: ", StringComparison.Ordinal)
                        && !z.StartsWith("hint: ", StringComparison.Ordinal))
            .ToHashSet(StringComparer.Ordinal);

    private static void DateienLoeschen(params string[] dateien)
    {
        foreach (var datei in dateien)
            try { File.Delete(datei); }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { Diagnose.Gefangen(ex, "repo", Schwere.Debug); }
    }

    private static void Berichten(IProgress<string>? protokoll, string typ, string meldung)
    {
        protokoll?.Report(meldung);
        Diagnose.Ereignis(Schwere.Warnung, "repo", typ, meldung);
    }

    private static AbgleichErgebnis Melden(AbgleichErgebnis ergebnis)
    {
        Diagnose.Ereignis(ergebnis.GezogenOk ? Schwere.Info : Schwere.Warnung, "repo", "repo.abgleich", ergebnis.Meldung);
        return ergebnis;
    }

    private static string Kurz(string text)
    {
        var zeile = (text ?? "").Replace('\n', ' ').Trim();
        return zeile.Length > 300 ? zeile[..300] + " …" : zeile;
    }
}
