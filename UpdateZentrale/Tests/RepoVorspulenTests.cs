using System.Diagnostics;
using System.IO;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>
/// Real git, throwaway repos. Rebuilds what a killed fast-forward leaves behind: the working tree
/// partly on the upstream state, HEAD and index on the old one, and an orphaned index.lock.
/// </summary>
public sealed class RepoVorspulenTests : IDisposable
{
    private const int DateienAnzahl = 60;

    private readonly string _wurzel = Path.Combine(Path.GetTempPath(), "uz-vorspulen-" + Guid.NewGuid().ToString("N"));

    public void Dispose()
    {
        try
        {
            foreach (var datei in Directory.EnumerateFiles(_wurzel, "*", SearchOption.AllDirectories))
                File.SetAttributes(datei, FileAttributes.Normal);   // git objects are read-only
            Directory.Delete(_wurzel, true);
        }
        catch { }
    }

    private static string Git(string ordner, string args)
    {
        using var p = Process.Start(new ProcessStartInfo("git", args)
        {
            WorkingDirectory = ordner, UseShellExecute = false, CreateNoWindow = true,
            RedirectStandardOutput = true, RedirectStandardError = true
        })!;
        var fehlerLesen = p.StandardError.ReadToEndAsync();
        var ausgabe = p.StandardOutput.ReadToEnd();
        var fehler = fehlerLesen.GetAwaiter().GetResult();
        p.WaitForExit();
        if (p.ExitCode != 0) throw new InvalidOperationException("git " + args + ": " + fehler);
        return ausgabe.Trim();
    }

    /// <summary>Clone one commit behind origin; arbeit holds the upstream state on disk.</summary>
    private (string klon, string arbeit) Aufbauen()
    {
        var origin = Path.Combine(_wurzel, "origin.git");
        var arbeit = Path.Combine(_wurzel, "arbeit");
        var klon = Path.Combine(_wurzel, "klon");
        Directory.CreateDirectory(origin);
        Git(origin, "init --bare -b main");
        Git(_wurzel, "clone origin.git arbeit");
        Git(arbeit, "config user.email t@t");
        Git(arbeit, "config user.name t");
        Git(arbeit, "checkout -b main");
        for (var i = 0; i < DateienAnzahl; i++) File.WriteAllText(Path.Combine(arbeit, "d" + i + ".txt"), "alt");
        File.WriteAllText(Path.Combine(arbeit, "geht-weg.txt"), "alt");
        Git(arbeit, "add -A");
        Git(arbeit, "commit -m eins");
        Git(arbeit, "push -u origin main");
        Git(_wurzel, "clone origin.git klon");
        Git(klon, "config user.email t@t");
        Git(klon, "config user.name t");
        for (var i = 0; i < DateienAnzahl; i++) File.WriteAllText(Path.Combine(arbeit, "d" + i + ".txt"), "neu");
        File.WriteAllText(Path.Combine(arbeit, "kam-an.txt"), "neu");
        File.WriteAllText(Path.Combine(arbeit, "fehlt.txt"), "neu");
        File.Delete(Path.Combine(arbeit, "geht-weg.txt"));
        Git(arbeit, "add -A");
        Git(arbeit, "commit -m zwei");
        Git(arbeit, "push");
        Git(klon, "fetch");
        return (klon, arbeit);
    }

    /// <summary>The killed run got as far as file <paramref name="bis"/>.</summary>
    private static void HalbVorspulen(string klon, string arbeit, int bis)
    {
        for (var i = 0; i < bis; i++) File.Copy(Path.Combine(arbeit, "d" + i + ".txt"), Path.Combine(klon, "d" + i + ".txt"), true);
        File.Copy(Path.Combine(arbeit, "kam-an.txt"), Path.Combine(klon, "kam-an.txt"));
    }

    private static string SperreAnlegen(string klon, TimeSpan alter)
    {
        var sperre = Path.Combine(klon, ".git", "index.lock");
        File.WriteAllBytes(sperre, []);
        File.SetLastWriteTimeUtc(sperre, DateTime.UtcNow - alter);
        return sperre;
    }

    [Theory]
    [InlineData(DateienAnzahl)]
    [InlineData(25)]    // killed early: most files still hold the old content
    public async Task Abgebrochenes_Vorspulen_wird_vollendet_und_lokale_Aenderungen_bleiben(int bis)
    {
        var (klon, arbeit) = Aufbauen();
        HalbVorspulen(klon, arbeit, bis);
        File.WriteAllText(Path.Combine(klon, "d0.txt"), "lokal");
        File.WriteAllText(Path.Combine(klon, "eigen.txt"), "lokal");
        var sperre = SperreAnlegen(klon, TimeSpan.FromMinutes(30));

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.Equal(0, lauf.ExitCode);
        Assert.False(File.Exists(sperre));
        Assert.Equal(Git(klon, "rev-parse origin/main"), Git(klon, "rev-parse HEAD"));
        Assert.Equal("lokal", File.ReadAllText(Path.Combine(klon, "d0.txt")));
        Assert.Equal("lokal", File.ReadAllText(Path.Combine(klon, "eigen.txt")));
        Assert.Equal("neu", File.ReadAllText(Path.Combine(klon, "fehlt.txt")));
        Assert.Equal("neu", File.ReadAllText(Path.Combine(klon, "d" + (DateienAnzahl - 1) + ".txt")));
        Assert.False(File.Exists(Path.Combine(klon, "geht-weg.txt")));
        Assert.Equal("M d0.txt", Git(klon, "status --porcelain -uno"));
        Assert.Empty(Git(klon, "stash list"));
    }

    [Fact]
    public async Task Die_Pruefung_setzt_nichts_zurueck_und_nimmt_nur_die_Sperre_weg()
    {
        var (klon, arbeit) = Aufbauen();
        var vorher = Git(klon, "rev-parse HEAD");
        HalbVorspulen(klon, arbeit, DateienAnzahl);
        var sperre = SperreAnlegen(klon, TimeSpan.FromMinutes(30));

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: false, gitLaeuft: () => false);

        Assert.NotEqual(0, lauf.ExitCode);
        Assert.False(File.Exists(sperre));
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
    }

    [Fact]
    public async Task Vorgemerkte_Dateien_verhindern_die_Reparatur()
    {
        var (klon, arbeit) = Aufbauen();
        HalbVorspulen(klon, arbeit, DateienAnzahl);
        File.WriteAllText(Path.Combine(klon, "vorgemerkt.txt"), "lokal");
        Git(klon, "add vorgemerkt.txt");
        // Blocks the autostash fallback too, so the test sees only what the repair decided.
        File.WriteAllText(Path.Combine(klon, "fehlt.txt"), "lokal");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.Contains("vorgemerkt.txt", Git(klon, "diff --cached --name-only"));
        Assert.DoesNotContain("Abgebrochenes Vorspulen", lauf.Ausgabe);
    }

    [Fact]
    public async Task Echte_lokale_Aenderung_wird_nicht_als_halbes_Vorspulen_behandelt()
    {
        var (klon, _) = Aufbauen();
        var vorher = Git(klon, "rev-parse HEAD");
        File.WriteAllText(Path.Combine(klon, "d0.txt"), "lokal");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: false, gitLaeuft: () => false);

        Assert.NotEqual(0, lauf.ExitCode);
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
        Assert.Equal("lokal", File.ReadAllText(Path.Combine(klon, "d0.txt")));
    }

    [Fact]
    public async Task Nutzerstart_spult_mit_Autostash_trotz_lokaler_Aenderung_vor()
    {
        var (klon, _) = Aufbauen();
        File.WriteAllText(Path.Combine(klon, "eigen.txt"), "lokal");
        Git(klon, "add eigen.txt");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.Equal(0, lauf.ExitCode);
        Assert.Equal(Git(klon, "rev-parse origin/main"), Git(klon, "rev-parse HEAD"));
        Assert.Equal("lokal", File.ReadAllText(Path.Combine(klon, "eigen.txt")));
    }

    [Fact]
    public async Task Kollidierende_lokale_Aenderung_wird_nie_gestasht_und_bekommt_keine_Konfliktmarker()
    {
        // Before 12.12.2026 the autostash ran, git 2.56 answered 0 with new wording, and d0.txt -- a
        // parallel session's unfinished file -- was left with conflict markers, its content in the stash.
        var (klon, _) = Aufbauen();
        File.WriteAllText(Path.Combine(klon, "d0.txt"), "lokal");
        var vorher = Git(klon, "rev-parse HEAD");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.NotEqual(0, lauf.ExitCode);
        Assert.Contains("nichts angefasst", RepoAbgleich.VorspulGrund(lauf));
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
        Assert.Equal("lokal", File.ReadAllText(Path.Combine(klon, "d0.txt")));
        Assert.Empty(Git(klon, "stash list"));
    }

    /// <summary>origin with <paramref name="eins"/>, a clone of it, then <paramref name="zwei"/> pushed and fetched.</summary>
    private string KleinAufbauen(Dictionary<string, string> eins, Dictionary<string, string> zwei)
    {
        var origin = Path.Combine(_wurzel, "origin.git");
        var arbeit = Path.Combine(_wurzel, "arbeit");
        var klon = Path.Combine(_wurzel, "klon");
        Directory.CreateDirectory(origin);
        Git(origin, "init --bare -b main");
        Git(_wurzel, "clone origin.git arbeit");
        Git(arbeit, "config user.email t@t");
        Git(arbeit, "config user.name t");
        Git(arbeit, "checkout -b main");
        void Schreiben(Dictionary<string, string> dateien)
        {
            foreach (var (name, inhalt) in dateien)
            {
                var pfad = Path.Combine(arbeit, name);
                Directory.CreateDirectory(Path.GetDirectoryName(pfad)!);
                File.WriteAllText(pfad, inhalt);
            }
        }
        Schreiben(eins);
        Git(arbeit, "add -A");
        Git(arbeit, "commit -m eins");
        Git(arbeit, "push -u origin main");
        Git(_wurzel, "clone origin.git klon");
        Git(klon, "config user.email t@t");
        Git(klon, "config user.name t");
        Schreiben(zwei);
        Git(arbeit, "add -A");
        Git(arbeit, "commit -m zwei");
        Git(arbeit, "push");
        Git(klon, "fetch");
        return klon;
    }

    [Fact]
    public async Task Gleiche_Datei_an_anderer_Stelle_spult_weiter_mit_Autostash_vor()
    {
        // ~/proggs always has shared files changed locally (.claude/agent-memory/shared/*): a clean
        // three-way merge must keep fast-forwarding, only a real conflict is refused.
        var klon = KleinAufbauen(new() { ["geteilt.md"] = "a\nb\nc\nd\ne\nf\ng\n" },
                                 new() { ["geteilt.md"] = "A-oben\nb\nc\nd\ne\nf\ng\n", ["kam-an.txt"] = "neu" });
        File.WriteAllText(Path.Combine(klon, "geteilt.md"), "a\nb\nc\nd\ne\nf\nG-lokal\n");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.True(lauf.ExitCode == 0, lauf.Ausgabe);
        Assert.Equal(Git(klon, "rev-parse origin/main"), Git(klon, "rev-parse HEAD"));
        var inhalt = File.ReadAllText(Path.Combine(klon, "geteilt.md"));
        Assert.Contains("A-oben", inhalt);
        Assert.Contains("G-lokal", inhalt);
        Assert.Empty(Git(klon, "stash list"));
    }

    [Fact]
    public async Task Kollidiert_nur_die_Laufzeitdatei_spult_es_vor_und_der_lokale_Stand_bleibt()
    {
        var klon = KleinAufbauen(new() { ["OpenLauncher/models.json"] = "alt\n", ["fremd.md"] = "a\nb\nc\nd\ne\n" },
                                 new() { ["OpenLauncher/models.json"] = "neu\n", ["fremd.md"] = "A\nb\nc\nd\ne\n", ["kam-an.txt"] = "neu" });
        File.WriteAllText(Path.Combine(klon, "OpenLauncher", "models.json"), "lokal\n");
        File.WriteAllText(Path.Combine(klon, "fremd.md"), "a\nb\nc\nd\nE-lokal\n");   // a parallel session's unstaged work

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.Equal(0, lauf.ExitCode);
        Assert.Equal(Git(klon, "rev-parse origin/main"), Git(klon, "rev-parse HEAD"));
        Assert.Equal("lokal", File.ReadAllText(Path.Combine(klon, "OpenLauncher", "models.json")).Trim());
        Assert.Empty(Git(klon, "stash list"));
        Assert.Empty(Git(klon, "diff --name-only --diff-filter=U"));
        // The conflicted apply staged fremd.md; left staged, a `git commit` without paths would take it along.
        Assert.Empty(Git(klon, "diff --cached --name-only"));
        Assert.Contains("E-lokal", File.ReadAllText(Path.Combine(klon, "fremd.md")));
    }

    [Fact]
    public async Task Kollidiert_nur_der_modified_Stempel_einer_Notiz_spult_es_vor_und_behaelt_den_Inhalt()
    {
        // 15.12.2026: an uncommitted memory note and an incoming commit both restamped "modified:".
        var kopf = "---\nname: n\nmetadata:\n  modified: {0}\n---\n";
        var klon = KleinAufbauen(new() { ["notiz.md"] = string.Format(kopf, "alt") + "a\nb\nc\nd\ne\nf\n" },
                                 new() { ["notiz.md"] = string.Format(kopf, "origin") + "a\nb\nc\nd\ne\nf\nANHANG\n" });
        File.WriteAllText(Path.Combine(klon, "notiz.md"), string.Format(kopf, "lokal") + "a\nB-lokal\nc\nd\ne\nf\n");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.True(lauf.ExitCode == 0, lauf.Ausgabe);
        Assert.Equal(Git(klon, "rev-parse origin/main"), Git(klon, "rev-parse HEAD"));
        var inhalt = File.ReadAllText(Path.Combine(klon, "notiz.md"));
        Assert.Contains("B-lokal", inhalt);
        Assert.Contains("ANHANG", inhalt);
        Assert.DoesNotContain("<<<<<<<", inhalt);
        Assert.Empty(Git(klon, "stash list"));
    }

    [Fact]
    public async Task Beiderseits_geloeschte_Notizen_sind_kein_halbes_Vorspulen()
    {
        // 27.12.2026: 12 notes deleted here and upstream passed for a killed fast-forward. The reset that "finished" it
        // left the upstream change of settings.json as a local undo -- the next commit would have reverted it.
        var alt = Enumerable.Range(0, 12).ToDictionary(i => "notiz" + i + ".md", _ => "n\n");
        alt["settings.json"] = "a\nb\nc\nd\ne\nf\ng\n";
        var klon = KleinAufbauen(alt, new() { ["settings.json"] = "a\nb\nc\nd\ne\nf\nG-origin\n" });
        var arbeit = Path.Combine(_wurzel, "arbeit");
        for (var i = 0; i < 12; i++) { File.Delete(Path.Combine(arbeit, "notiz" + i + ".md")); File.Delete(Path.Combine(klon, "notiz" + i + ".md")); }
        Git(arbeit, "add -A");
        Git(arbeit, "commit -m aufgeraeumt");
        Git(arbeit, "push");
        Git(klon, "fetch");
        File.WriteAllText(Path.Combine(klon, "settings.json"), "A-lokal\nb\nc\nd\ne\nf\ng\n");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.True(lauf.ExitCode == 0, lauf.Ausgabe);
        var inhalt = File.ReadAllText(Path.Combine(klon, "settings.json"));
        Assert.Contains("A-lokal", inhalt);
        Assert.Contains("G-origin", inhalt);
    }

    [Fact]
    public async Task Eine_lokal_geloeschte_Notiz_blockiert_das_Vorspulen_nicht()
    {
        var klon = KleinAufbauen(new() { ["notiz.md"] = "alt\n", ["OpenLauncher/models.json"] = "alt\n" },
                                 new() { ["notiz.md"] = "neu\n", ["OpenLauncher/models.json"] = "origin\n" });
        File.Delete(Path.Combine(klon, "notiz.md"));
        File.WriteAllText(Path.Combine(klon, "OpenLauncher", "models.json"), "lokal\n");   // a runtime file: resolved by the app itself

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.True(lauf.ExitCode == 0, lauf.Ausgabe);
        Assert.Equal(Git(klon, "rev-parse origin/main"), Git(klon, "rev-parse HEAD"));
        Assert.Equal("neu", File.ReadAllText(Path.Combine(klon, "notiz.md")).Trim());
        Assert.Equal("lokal", File.ReadAllText(Path.Combine(klon, "OpenLauncher", "models.json")).Trim());
    }

    [Fact]
    public async Task Ein_alter_Autostash_ueberlebt_den_Konflikt_einer_Laufzeitdatei()
    {
        var klon = KleinAufbauen(new() { ["OpenLauncher/models.json"] = "alt\n", ["x.txt"] = "x\n" }, new() { ["OpenLauncher/models.json"] = "origin\n" });
        File.WriteAllText(Path.Combine(klon, "x.txt"), "fremde Arbeit\n");
        Git(klon, "stash store -m autostash " + Git(klon, "stash create"));   // someone's leftover, named like ours
        Git(klon, "checkout -- x.txt");
        File.WriteAllText(Path.Combine(klon, "OpenLauncher", "models.json"), "lokal\n");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.True(lauf.ExitCode == 0, lauf.Ausgabe);
        Assert.Single(Git(klon, "stash list").Split('\n'));
        Assert.Contains("fremde Arbeit", Git(klon, "show stash@{0}:x.txt"));
        Assert.Empty(Git(klon, "diff --cached --name-only"));
    }

    [Fact]
    public async Task Echter_Inhaltskonflikt_neben_dem_Stempel_bleibt_abgelehnt_und_die_Datei_unveraendert()
    {
        var kopf = "---\nmodified: {0}\n---\n";
        var klon = KleinAufbauen(new() { ["notiz.md"] = string.Format(kopf, "alt") + "x\n" },
                                 new() { ["notiz.md"] = string.Format(kopf, "origin") + "y\n" });
        var lokal = string.Format(kopf, "lokal") + "z\n";
        File.WriteAllText(Path.Combine(klon, "notiz.md"), lokal);
        var vorher = Git(klon, "rev-parse HEAD");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.NotEqual(0, lauf.ExitCode);
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
        Assert.Equal(lokal, File.ReadAllText(Path.Combine(klon, "notiz.md")));
        Assert.Empty(Git(klon, "stash list"));
    }

    [Fact]
    public async Task Konflikt_wird_auch_mit_autocrlf_Warnungen_vorhergesagt()
    {
        // This checkout runs with core.autocrlf=true: git adds "warning: in the working copy of ..." to the
        // answer of `git stash create`, which made the prediction give up and the autostash run anyway.
        var klon = KleinAufbauen(new() { ["d.txt"] = "alt\n" }, new() { ["d.txt"] = "neu\n" });
        Git(klon, "config core.autocrlf true");
        File.WriteAllText(Path.Combine(klon, "d.txt"), "lokal\n");
        var vorher = Git(klon, "rev-parse HEAD");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false);

        Assert.NotEqual(0, lauf.ExitCode);
        Assert.Contains("nichts angefasst", RepoAbgleich.VorspulGrund(lauf));
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
        Assert.Equal("lokal\n", File.ReadAllText(Path.Combine(klon, "d.txt")));
        Assert.Empty(Git(klon, "stash list"));
    }

    // 12.12.2026: a foreign stash → pull --rebase → pop ran while the update fast-forwarded; HEAD was
    // detached and git answered "HEAD does not point to a branch", read as "local changes".
    [Fact]
    public async Task Fremder_Rebase_wird_abgewartet_und_danach_vorgespult()
    {
        var (klon, _) = Aufbauen();
        Git(klon, "checkout --quiet --detach");
        var fremd = Task.Run(async () => { await Task.Delay(1500); Git(klon, "checkout --quiet main"); });

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false,
            fremdWarten: TimeSpan.FromSeconds(30));
        await fremd;

        Assert.Equal(0, lauf.ExitCode);
        Assert.Equal("refs/heads/main", Git(klon, "symbolic-ref HEAD"));
        Assert.Equal(Git(klon, "rev-parse origin/main"), Git(klon, "rev-parse HEAD"));
    }

    [Fact]
    public async Task Bewusst_losgeloester_HEAD_wird_ohne_volle_Wartezeit_verweigert()
    {
        var (klon, _) = Aufbauen();
        Git(klon, "checkout --quiet --detach");
        var vorher = Git(klon, "rev-parse HEAD");
        var uhr = Stopwatch.StartNew();

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false,
            fremdWarten: TimeSpan.FromMinutes(3));

        Assert.True(uhr.Elapsed < TimeSpan.FromSeconds(30), "wartete " + uhr.Elapsed);
        Assert.Equal(1, lauf.ExitCode);
        Assert.Contains("Branch muss ausgecheckt sein", lauf.Ausgabe);
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
        Assert.Empty(Git(klon, "stash list"));
    }

    [Fact]
    public async Task Nicht_endender_fremder_Rebase_bleibt_unangetastet()
    {
        var (klon, _) = Aufbauen();
        var vorher = Git(klon, "rev-parse HEAD");
        Directory.CreateDirectory(Path.Combine(klon, ".git", "rebase-merge"));
        File.WriteAllText(Path.Combine(klon, "eigen.txt"), "lokal");

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false,
            fremdWarten: TimeSpan.Zero);

        Assert.Equal(1, lauf.ExitCode);
        Assert.StartsWith(RepoAbgleich.FremderVorgang + "Rebase", lauf.Ausgabe);
        Assert.Contains("anderer Git-Vorgang", RepoAbgleich.VorspulGrund(lauf));
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
        Assert.Empty(Git(klon, "stash list"));
    }

    [Fact]
    public async Task Ungeloeste_Konflikte_einer_anderen_Sitzung_werden_nie_ueberrollt()
    {
        var (klon, arbeit) = Aufbauen();
        // The other session: stash, catch up, pop -- d0 collides and stays unmerged, the stash stays.
        File.WriteAllText(Path.Combine(klon, "d0.txt"), "lokal");
        Git(klon, "stash");
        Git(klon, "merge --ff-only --quiet @{u}");
        try { Git(klon, "stash pop"); } catch (InvalidOperationException) { }
        File.WriteAllText(Path.Combine(arbeit, "drei.txt"), "neu");
        Git(arbeit, "add -A");
        Git(arbeit, "commit -m drei");
        Git(arbeit, "push");
        Git(klon, "fetch");
        var vorher = Git(klon, "rev-parse HEAD");
        var markiert = File.ReadAllText(Path.Combine(klon, "d0.txt"));

        var lauf = await RepoAbgleich.VorspulenAsync(klon, nutzerStart: true, gitLaeuft: () => false,
            fremdWarten: TimeSpan.Zero);

        Assert.Equal(1, lauf.ExitCode);
        Assert.StartsWith(RepoAbgleich.OffeneKonflikte + "d0.txt", lauf.Ausgabe);
        Assert.Contains("ungelöste Konflikte", RepoAbgleich.VorspulGrund(lauf));
        Assert.Equal(vorher, Git(klon, "rev-parse HEAD"));
        Assert.Equal(markiert, File.ReadAllText(Path.Combine(klon, "d0.txt")));
        Assert.Single(Git(klon, "stash list").Split('\n', StringSplitOptions.RemoveEmptyEntries));
    }

    [Fact]
    public void Git_Hinweise_zaehlen_nie_als_Dateien()
        => Assert.Equal(new[] { "abc", "OpenLauncher/models.json" },
            RepoAbgleich.GitZeilen("warning: in the working copy of 'x', LF will be replaced by CRLF\nabc\nhint: y\nOpenLauncher/models.json\n").ToArray());

    [Theory]
    [InlineData("Your local changes are stashed, however applying them\nresulted in conflicts.", true)] // git 2.56, wrapped as printed
    [InlineData("Your local changes are stashed, however applying them resulted in conflicts.", true)]
    [InlineData("Applying autostash resulted in conflicts.\nYour changes are safe in the stash.", true)]
    public void Beide_git_Fassungen_der_Stash_Konfliktmeldung(string ausgabe, bool erkannt)
        => Assert.Equal(erkannt, RepoAbgleich.MeldetStashKonflikt(ausgabe));

    [Theory]
    [InlineData(false, 30, true)]
    [InlineData(true, 30, false)]   // a running git may own the lock, whatever its age
    [InlineData(false, 1, false)]   // a young lock may belong to a git that is just starting
    public void Sperre_gilt_nur_ohne_Git_und_mit_Mindestalter_als_verwaist(bool gitLaeuft, int alterMinuten, bool erwartet)
    {
        var jetzt = DateTime.UtcNow;
        Assert.Equal(erwartet, RepoAbgleich.SperreVerwaist(jetzt.AddMinutes(-alterMinuten), jetzt, gitLaeuft));
    }

    [Theory]
    [InlineData(3307, 6, true)]     // the real case of 02.11.2026
    [InlineData(9, 0, false)]       // too little to tell it from ordinary local work
    [InlineData(100, 100, false)]   // as much own work as written files: leave it to a human
    public void Halbes_Vorspulen_verlangt_eine_klare_Mehrheit(int geschrieben, int eigeneArbeit, bool erwartet)
        => Assert.Equal(erwartet, RepoAbgleich.IstHalbesVorspulen(geschrieben, eigeneArbeit));

    [Theory]
    [InlineData("error: Unable to create '.git/index.lock': File exists.", false, false, "index.lock")]
    [InlineData("error: Your local changes would be overwritten", false, false, "lokale Änderungen")]
    [InlineData("error: Your local changes would be overwritten", true, false, "Zeitlimit")]
    [InlineData("error: Your local changes would be overwritten", false, true, "abgebrochen")]
    [InlineData("fatal: HEAD does not point to a branch", false, false, "anderer Git-Vorgang")]
    public void Der_Grund_nennt_die_wahre_Ursache(string ausgabe, bool abgelaufen, bool abgebrochen, string erwartet)
        => Assert.Contains(erwartet, RepoAbgleich.VorspulGrund(new BefehlErgebnis(1, ausgabe, abgelaufen, Abgebrochen: abgebrochen)));
}
