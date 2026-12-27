using System.IO;
using System.Text;
using System.Text.RegularExpressions;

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
            // The unattended check only waits briefly for a foreign git operation; the update itself longer.
            var ziehen = await VorspulenAsync(repoWurzel, nutzerStart: false, fremdWarten: TimeSpan.FromSeconds(20));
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
    /// <param name="fremdWarten">Test seam: how long a foreign git operation (rebase, merge) may still run.</param>
    internal static async Task<BefehlErgebnis> VorspulenAsync(string repoWurzel, bool nutzerStart,
        IProgress<string>? protokoll = null, CancellationToken abbruch = default, Func<bool>? gitLaeuft = null,
        TimeSpan? fremdWarten = null)
    {
        var gitPruefen = gitLaeuft ?? GitProzessLaeuft;
        await SperreFreimachenAsync(repoWurzel, protokoll, abbruch, gitPruefen);

        // Another process (a CLI session, a script) may be in the middle of its own stash/rebase/pop in
        // this shared checkout: HEAD is detached until it finishes, and a merge then fails with
        // "HEAD does not point to a branch" -- or worse, the autostash below runs on its half state
        // (12.12.2026). Wait for it; if it does not end, touch nothing.
        if (await FremdenVorgangAbwartenAsync(repoWurzel, fremdWarten ?? FremdWartezeit, protokoll, abbruch, gitPruefen) is { } fremd)
            return fremd;

        // Unresolved conflicts (e.g. a foreign `stash pop` that collided) are someone's open work:
        // neither a fast-forward nor an autostash may run over them.
        if (await KonfliktDateienAsync(repoWurzel, abbruch) is { Count: > 0 } offen)
            return new BefehlErgebnis(1, OffeneKonflikte + string.Join(", ", offen.Take(5))
                                         + (offen.Count > 5 ? " …" : "") + " – nichts vorgespult, nichts gestasht.", false);

        var zug = await Kommandozeile.AusfuehrenAsync("git", "merge --ff-only --quiet @{u}",
            VorspulZeitlimit, repoWurzel, abbruch);
        // Raced with a foreign operation that started after the check above: wait for it, then once more.
        if (zug.ExitCode != 0 && !zug.Abgelaufen && !zug.Abgebrochen && MeldetLosgeloestenHead(zug.Ausgabe))
        {
            if (await FremdenVorgangAbwartenAsync(repoWurzel, fremdWarten ?? FremdWartezeit, protokoll, abbruch, gitPruefen) is { } nochFremd)
                return nochFremd;
            // Its last step (stash pop, index refresh) may still hold the lock, even if it ended before the re-check.
            await SperreFreimachenAsync(repoWurzel, protokoll, abbruch, gitPruefen);
            if (await KonfliktDateienAsync(repoWurzel, abbruch) is { Count: > 0 } danachOffen)
                return new BefehlErgebnis(1, OffeneKonflikte + string.Join(", ", danachOffen.Take(5))
                                             + (danachOffen.Count > 5 ? " …" : "") + " – nichts vorgespult, nichts gestasht.", false);
            zug = await Kommandozeile.AusfuehrenAsync("git", "merge --ff-only --quiet @{u}",
                VorspulZeitlimit, repoWurzel, abbruch);
        }
        if (zug.ExitCode == 0 || zug.Abgelaufen || zug.Abgebrochen || !nutzerStart
            || zug.Ausgabe.Contains("index.lock", StringComparison.OrdinalIgnoreCase)
            || MeldetLosgeloestenHead(zug.Ausgabe))
            return zug;

        if (await HalbesVorspulenVollendenAsync(repoWurzel, protokoll, abbruch) is { } repariert) return repariert;

        // A conflicting autostash leaves conflict markers in the conflicting files and parks the local
        // work in the stash: in a working tree shared with parallel sessions that is someone else's
        // unfinished file (12.12.2026). Refuse up front instead; runtime files are resolved below.
        var kollidiert = await UeberschneidungAsync(repoWurzel, abbruch) ?? [];
        if (kollidiert.Count > 0)
        {
            // Claude's memory files restamp "modified:" in their frontmatter on every write: two machines
            // changing the same note always collide on that one line, and the uncommitted note then
            // blocked every update for good (15.12.2026). Only that line is aligned with HEAD, and only
            // when the re-check proves nothing else conflicts; otherwise the file gets its exact bytes back.
            // A file deleted here and changed upstream does not hold up a plain fast-forward -- git writes it anew. The
            // prediction calls it a conflict all the same, so one other colliding file (models.json) blocked the update
            // because of notes nobody misses. Brought back first, exactly as the fast-forward itself would do.
            var angeglichen = new List<Angeglichen>();
            var geholt = new List<string>();
            var sauber = false;
            try
            {
                geholt = await GeloeschteZurueckholenAsync(repoWurzel, kollidiert, abbruch);
                angeglichen = await StempelAngleichenAsync(repoWurzel, kollidiert, abbruch);
                if (angeglichen.Count + geholt.Count > 0 && !abbruch.IsCancellationRequested)
                {
                    // null = git could not tell (lock, timeout, cancel): no proof, so treated as a conflict.
                    var nochmal = await UeberschneidungAsync(repoWurzel, abbruch);
                    sauber = nochmal is { Count: 0 } && !abbruch.IsCancellationRequested;
                    if (nochmal is { Count: > 0 }) kollidiert = nochmal;
                }
            }
            finally
            {
                if (!sauber && angeglichen.Count > 0) StempelZuruecksetzen(repoWurzel, angeglichen);
                if (!sauber && geholt.Count > 0) DateienLoeschen(geholt.Select(p => Path.Combine(repoWurzel, p)).ToArray());
            }
            if (sauber)
            {
                if (angeglichen.Count > 0)
                    Berichten(protokoll, "repo.stempel", "Nur die Zeitstempel-Zeile „modified:“ kollidierte ("
                                                         + string.Join(", ", angeglichen.Select(a => a.Pfad)) + "): an den Stand von HEAD angeglichen, der übrige lokale Inhalt bleibt.");
                if (geholt.Count > 0)
                    Berichten(protokoll, "repo.geloescht", "Lokal gelöscht, auf origin geändert: " + string.Join(", ", geholt.Take(5))
                                                           + (geholt.Count > 5 ? " …" : "") + " – wie beim normalen Vorspulen wieder angelegt.");
                kollidiert = [];
            }
            if (kollidiert.Count > 0)
                return new BefehlErgebnis(1, Ueberschneidung + string.Join(", ", kollidiert.Take(5))
                                             + (kollidiert.Count > 5 ? " …" : "") + " – nichts vorgespult, nichts gestasht.", false);
        }

        var stashVorher = await ObersterStashAsync(repoWurzel, abbruch);
        var mitStash = await Kommandozeile.AusfuehrenAsync("git", "merge --ff-only --quiet --autostash @{u}",
            VorspulZeitlimit, repoWurzel, abbruch);
        // git reports success here: the tree is at the upstream, the local changes wait in the stash.
        // Decided by the unmerged files, not by git's wording: git 2.56 says "applying them resulted in
        // conflicts" instead of "safe in the stash", and the conflict passed as a clean fast-forward.
        if (mitStash.ExitCode == 0 && (MeldetStashKonflikt(mitStash.Ausgabe) || (await KonfliktDateienAsync(repoWurzel, abbruch)).Count > 0))
        {
            // Only runtime files collided and they are resolved: the stash is fully applied, the
            // fast-forward succeeded and the stash entry would only be a stale duplicate (as on the Mac).
            if (await LaufzeitdateienEntkonfliktenAsync(repoWurzel, protokoll, abbruch))
            {
                // A conflicted apply leaves the cleanly merged paths staged; a clean autostash leaves them
                // unstaged. Otherwise a parallel session's `git commit` without paths takes them along.
                var entmerkt = await Kommandozeile.AusfuehrenAsync("git", "reset --quiet", TimeSpan.FromMinutes(2), repoWurzel, abbruch);
                // Dropped only when the top entry is this very autostash, i.e. new since the merge began: an older
                // "autostash" (this checkout holds several) may be the only copy of someone's work.
                var stashNachher = await ObersterStashAsync(repoWurzel, abbruch);
                if (entmerkt.ExitCode == 0 && stashNachher is not null && stashNachher != stashVorher && await AutostashObenAsync(repoWurzel, abbruch))
                    await Kommandozeile.AusfuehrenAsync("git", "stash drop --quiet", TimeSpan.FromMinutes(2), repoWurzel, abbruch);
                Berichten(protokoll, "repo.laufzeitdatei", "Nur Laufzeitdateien kollidierten, der Autostash ist vollständig übernommen.");
                return mitStash;
            }
            return mitStash with { ExitCode = 1, Ausgabe = (mitStash.Ausgabe + "\n" + StashKonflikte[1]).Trim() };
        }
        return mitStash;
    }

    internal const string Ueberschneidung = "Lokale Änderungen stehen im Konflikt mit den neuen Commits: ";
    internal const string FremderVorgang = "Ein anderer Git-Vorgang läuft noch im Repo: ";
    internal const string OffeneKonflikte = "Im Arbeitsbaum stehen ungelöste Konflikte: ";

    /// <summary>A CLI session's stash → pull --rebase → pop takes seconds; a large catch-up a minute or two.</summary>
    internal static readonly TimeSpan FremdWartezeit = TimeSpan.FromMinutes(3);

    internal static bool MeldetLosgeloestenHead(string? ausgabe)
        => (ausgabe ?? "").Contains("does not point to a branch", StringComparison.OrdinalIgnoreCase);

    internal const string Losgeloest = "losgelöster HEAD (kein Branch ausgecheckt)";

    /// <summary>
    /// A detached HEAD without any operation marker may also be left on purpose (a tag checkout, a
    /// bisect). It counts as a running operation only while something moves: HEAD changes or a git
    /// holds index.lock. Quiet this long, it is refused at once instead of waiting the full time.
    /// </summary>
    internal static readonly TimeSpan LosgeloestRuhe = TimeSpan.FromSeconds(8);

    /// <summary>
    /// What git operation is half done in this checkout, read from the git directory itself (no git
    /// call, no lock): a rebase or am, a merge, cherry-pick or revert, or a detached HEAD. Null when none.
    /// </summary>
    internal static string? LaufenderGitVorgang(string gitVerzeichnis)
    {
        if (Directory.Exists(Path.Combine(gitVerzeichnis, "rebase-merge"))
            || Directory.Exists(Path.Combine(gitVerzeichnis, "rebase-apply"))) return "Rebase";
        if (File.Exists(Path.Combine(gitVerzeichnis, "MERGE_HEAD"))) return "Merge";
        if (File.Exists(Path.Combine(gitVerzeichnis, "CHERRY_PICK_HEAD"))) return "Cherry-Pick";
        if (File.Exists(Path.Combine(gitVerzeichnis, "REVERT_HEAD"))) return "Revert";
        var head = Path.Combine(gitVerzeichnis, "HEAD");
        try
        {
            if (!File.Exists(head)) return null;
            // Shared for delete: git replaces HEAD by renaming HEAD.lock over it, and on Windows an open
            // handle without FileShare.Delete makes exactly that rename -- the other git's step -- fail.
            using var strom = new FileStream(head, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var leser = new StreamReader(strom);
            return leser.ReadToEnd().TrimStart().StartsWith("ref:", StringComparison.Ordinal) ? null : Losgeloest;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            // Written right now by the other git: it is running.
            Diagnose.Gefangen(ex, "repo", Schwere.Debug);
            return "HEAD wird gerade geschrieben";
        }
    }

    private static string Dauer(TimeSpan zeit)
        => zeit < TimeSpan.FromMinutes(1) ? (int)Math.Ceiling(zeit.TotalSeconds) + " s" : (int)Math.Ceiling(zeit.TotalMinutes) + " min";

    /// <summary>Last write of HEAD plus whether index.lock exists: what changes while a git runs.</summary>
    private static (DateTime head, bool sperre) Bewegung(string gitVerzeichnis)
    {
        try
        {
            var head = Path.Combine(gitVerzeichnis, "HEAD");
            return (File.Exists(head) ? File.GetLastWriteTimeUtc(head) : default,
                    File.Exists(Path.Combine(gitVerzeichnis, "index.lock")));
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            Diagnose.Gefangen(ex, "repo", Schwere.Debug);
            return (DateTime.UtcNow, true);
        }
    }

    /// <summary>
    /// Waits while another git operation is half done in the checkout. Null when none is (left);
    /// otherwise a refusal that touches nothing. A worktree's .git file is resolved by git itself.
    /// </summary>
    private static async Task<BefehlErgebnis?> FremdenVorgangAbwartenAsync(string repoWurzel, TimeSpan warten,
        IProgress<string>? protokoll, CancellationToken abbruch, Func<bool> gitLaeuft)
    {
        var gitVerzeichnis = Path.Combine(repoWurzel, ".git");
        if (!Directory.Exists(gitVerzeichnis))
        {
            var frage = await Kommandozeile.AusfuehrenAsync("git", "rev-parse --absolute-git-dir", TimeSpan.FromMinutes(1), repoWurzel, abbruch);
            var pfad = GitZeilen(frage.Ausgabe).FirstOrDefault();
            if (frage.ExitCode != 0 || string.IsNullOrWhiteSpace(pfad) || !Directory.Exists(pfad)) return null;
            gitVerzeichnis = pfad;
        }

        var vorgang = LaufenderGitVorgang(gitVerzeichnis);
        if (vorgang is null) return null;
        Berichten(protokoll, "repo.fremder-vorgang", FremderVorgang + vorgang + " – warte bis zu " + Dauer(warten) + ", bis er fertig ist.");
        var bis = DateTime.UtcNow + warten;
        var zuletzt = Bewegung(gitVerzeichnis);
        var ruhigSeit = zuletzt.sperre ? DateTime.UtcNow + TimeSpan.FromDays(1) : DateTime.UtcNow;
        try
        {
            while (vorgang is not null && DateTime.UtcNow < bis)
            {
                await Task.Delay(TimeSpan.FromSeconds(2), abbruch);
                vorgang = LaufenderGitVorgang(gitVerzeichnis);
                var jetzt = Bewegung(gitVerzeichnis);
                if (jetzt.sperre || jetzt.head != zuletzt.head) ruhigSeit = DateTime.UtcNow;
                zuletzt = jetzt;
                if (vorgang == Losgeloest && DateTime.UtcNow - ruhigSeit >= LosgeloestRuhe)
                    return new BefehlErgebnis(1, FremderVorgang + Losgeloest + ", ohne laufenden Rebase oder Merge – "
                                                 + "ein Branch muss ausgecheckt sein, nichts vorgespult, nichts gestasht.", false);
            }
        }
        catch (OperationCanceledException)
        {
            return new BefehlErgebnis(1, FremderVorgang + vorgang + " – abgebrochen.", false, Abgebrochen: true);
        }
        if (vorgang is null)
        {
            // Its last step (stash pop, index refresh) may still hold the lock for a moment.
            await SperreFreimachenAsync(repoWurzel, protokoll, abbruch, gitLaeuft);
            return null;
        }
        return new BefehlErgebnis(1, FremderVorgang + vorgang + " – nach " + Dauer(warten)
                                     + " nicht beendet, nichts vorgespult, nichts gestasht.", false);
    }

    /// <summary>
    /// Files where applying the local changes on top of the incoming commits would really conflict,
    /// runtime files excepted -- the autostash's own three-way merge, predicted without touching the
    /// working tree or the stash list (`git stash create` + `git merge-tree`). The same file changed
    /// at different places merges cleanly and must still fast-forward: shared files like
    /// .claude/agent-memory/shared/* are changed locally almost always. Empty when nothing conflicts;
    /// null when git cannot tell (then git's own answer and the conflict check after the merge decide).
    /// </summary>
    private static async Task<List<string>?> UeberschneidungAsync(string repoWurzel, CancellationToken abbruch)
    {
        var limit = TimeSpan.FromMinutes(2);
        var stash = await Kommandozeile.AusfuehrenAsync("git", "stash create", limit, repoWurzel, abbruch);
        if (stash.ExitCode != 0 || stash.Abgelaufen || stash.Abgebrochen) return null;
        // Ausgabe carries stderr too: with core.autocrlf git adds "warning: in the working copy of …" lines.
        var lokal = GitZeilen(stash.Ausgabe).FirstOrDefault(IstObjektId);
        if (lokal is null) return [];   // no local changes at all
        // Unquoted paths: a note under a folder with an umlaut must still be found on disk.
        var probe = await Kommandozeile.AusfuehrenAsync("git",
            "-c core.quotePath=false merge-tree --write-tree --name-only --no-messages --merge-base=HEAD " + lokal + " @{u}",
            limit, repoWurzel, abbruch);
        if (probe.ExitCode == 0 && !probe.Abgelaufen && !probe.Abgebrochen) return [];
        if (probe.ExitCode != 1 || probe.Abgelaufen || probe.Abgebrochen) return null;
        // Output: the tree id, then one conflicted path per line.
        return GitZeilen(probe.Ausgabe).Where(d => !IstObjektId(d) && !IstLaufzeitdatei(d))
                                       .Distinct(StringComparer.OrdinalIgnoreCase).ToList();
    }

    /// <summary>Restores the colliding files that are merely missing on disk; returns which. All or none.</summary>
    private static async Task<List<string>> GeloeschteZurueckholenAsync(string repoWurzel, List<string> kollidiert, CancellationToken abbruch)
    {
        var fehlen = kollidiert.Where(p => !File.Exists(Path.Combine(repoWurzel, p))).ToList();
        if (fehlen.Count == 0) return [];
        var liste = Path.Combine(Path.GetTempPath(), "updatezentrale-pfade-" + Guid.NewGuid().ToString("N"));
        try
        {
            await File.WriteAllLinesAsync(liste, fehlen, new UTF8Encoding(false), abbruch);
            // From the index: a deletion someone staged is a decision, and git then refuses here.
            var holen = await Kommandozeile.AusfuehrenAsync("git", "checkout --pathspec-from-file=\"" + liste + "\"",
                TimeSpan.FromMinutes(2), repoWurzel, abbruch);
            return holen.ExitCode == 0 ? fehlen : [];
        }
        finally
        {
            DateienLoeschen(liste);
        }
    }

    /// <summary>The first "modified:" line of a leading YAML frontmatter, without its line break.</summary>
    private static readonly Regex StempelZeile =
        new(@"\A---\r?\n(?:(?!---\r?\n)[^\r\n]*\r?\n)*?(?<zeile>[ \t]*modified:[^\r\n]*)", RegexOptions.Compiled);

    private static readonly Regex StempelAllein = new(@"^[ \t]*modified:[^\r\n]*$", RegexOptions.Compiled);

    /// <summary>
    /// The local text with its frontmatter "modified:" line replaced by <paramref name="headZeile"/>;
    /// null when the text has none, the given line is no stamp line or both are equal. Nothing else changes.
    /// </summary>
    internal static string? StempelAngleichen(string lokal, string headZeile)
    {
        var ziel = headZeile.TrimEnd('\r', '\n');
        var l = StempelZeile.Match(lokal);
        if (!l.Success || !StempelAllein.IsMatch(ziel)) return null;
        var zeile = l.Groups["zeile"];
        return zeile.Value == ziel ? null : lokal[..zeile.Index] + ziel + lokal[(zeile.Index + zeile.Length)..];
    }

    internal sealed record Angeglichen(string Pfad, byte[] Vorher, byte[] Nachher);

    private static readonly UTF8Encoding StrengesUtf8 = new(false, throwOnInvalidBytes: true);

    /// <summary>Aligns the "modified:" stamp of the colliding Markdown files with HEAD; returns what it changed.</summary>
    private static async Task<List<Angeglichen>> StempelAngleichenAsync(string repoWurzel, List<string> kollidiert,
                                                                       CancellationToken abbruch)
    {
        var ergebnis = new List<Angeglichen>();
        foreach (var pfad in kollidiert)
        {
            if (abbruch.IsCancellationRequested) break;
            var datei = Path.Combine(repoWurzel, pfad);
            if (!pfad.EndsWith(".md", StringComparison.OrdinalIgnoreCase) || !File.Exists(datei)) continue;
            // Only HEAD's stamp line, not the whole note: every command's output lands in the diagnostics log.
            // -n: the line number in front keeps the line's indentation. Kommandozeile trims every output, and the notes'
            // "  modified:" (below "metadata:") came back without it -- the aligned line then never matched HEAD.
            var head = await Kommandozeile.AusfuehrenAsync("git",
                $"-c core.quotePath=false grep -h -n -m 1 -E \"^[[:blank:]]*modified:\" HEAD -- \"{pfad}\"",
                TimeSpan.FromMinutes(1), repoWurzel, abbruch);
            if (head.ExitCode != 0 || head.Abgelaufen || head.Abgebrochen) continue;
            var headZeile = (head.Ausgabe ?? "").Split('\n').Select(z => Regex.Replace(z.TrimEnd('\r'), @"^\d+:", "")).FirstOrDefault(StempelAllein.IsMatch);
            if (headZeile is null) continue;
            try
            {
                // Read, change and write in one short step, without the token: a cancel must never
                // leave a half-written note, and nothing slow runs between reading and writing.
                var vorher = File.ReadAllBytes(datei);
                var bom = vorher.Length >= 3 && vorher[0] == 0xEF && vorher[1] == 0xBB && vorher[2] == 0xBF ? 3 : 0;
                // Strict: a note that is not valid UTF-8 would come back with U+FFFD for every umlaut.
                var neu = StempelAngleichen(StrengesUtf8.GetString(vorher, bom, vorher.Length - bom), headZeile);
                if (neu is null) continue;
                var nachher = vorher.Take(bom).Concat(StrengesUtf8.GetBytes(neu)).ToArray();
                File.WriteAllBytes(datei, nachher);
                ergebnis.Add(new Angeglichen(pfad, vorher, nachher));
            }
            catch (DecoderFallbackException ex)
            {
                Diagnose.Gefangen(ex, "repo", Schwere.Debug);
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                Diagnose.Gefangen(ex, "repo", Schwere.Warnung);
            }
        }
        return ergebnis;
    }

    /// <summary>Gives the files their exact bytes back, unless someone wrote them meanwhile.</summary>
    private static void StempelZuruecksetzen(string repoWurzel, List<Angeglichen> angeglichen)
    {
        foreach (var a in angeglichen)
        {
            var datei = Path.Combine(repoWurzel, a.Pfad);
            try
            {
                if (File.ReadAllBytes(datei).AsSpan().SequenceEqual(a.Nachher)) File.WriteAllBytes(datei, a.Vorher);
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                Diagnose.Gefangen(ex, "repo", Schwere.Warnung);
            }
        }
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

    /// <summary>The commit of the topmost stash entry; null when there is none or git cannot tell.</summary>
    private static async Task<string?> ObersterStashAsync(string repoWurzel, CancellationToken abbruch)
    {
        var oben = await Kommandozeile.AusfuehrenAsync("git", "rev-parse -q --verify refs/stash", TimeSpan.FromMinutes(1), repoWurzel, abbruch);
        return oben.ExitCode == 0 ? GitZeilen(oben.Ausgabe).FirstOrDefault(IstObjektId) : null;
    }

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
    internal static async Task<List<string>> KonfliktDateienAsync(string repoWurzel, CancellationToken abbruch)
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
        if (ausgabe.StartsWith(FremderVorgang, StringComparison.Ordinal) || MeldetLosgeloestenHead(ausgabe))
            return "ein anderer Git-Vorgang (Rebase, Merge, Stash einer anderen Sitzung) lief gleichzeitig im Repo – nichts angefasst, später erneut versuchen";
        if (ausgabe.StartsWith(OffeneKonflikte, StringComparison.Ordinal))
            return "im Arbeitsbaum stehen ungelöste Konflikte einer anderen Sitzung – erst auflösen, nichts angefasst";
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

        // A killed run WRITES files. Files deleted both here and upstream prove nothing: 12 notes removed on two machines
        // passed for a half-finished run, and the reset then turned an upstream change of settings.json into a local undo.
        var geloescht = await Kommandozeile.AusfuehrenAsync("git", nurPfade + " --diff-filter=D", limit, repoWurzel, abbruch);
        if (geloescht.ExitCode != 0) return null;
        var fehlen = Pfade(geloescht.Ausgabe);

        var eigeneArbeit = geaendert.Count(zuUpstream.Contains);
        if (!IstHalbesVorspulen(geaendert.Count(p => !zuUpstream.Contains(p) && !fehlen.Contains(p)), eigeneArbeit)) return null;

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
