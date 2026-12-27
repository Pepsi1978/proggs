using System.IO;
using System.Windows.Threading;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using UpdateZentrale.ViewModels;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>Findings of the optimizer run of 27.12.2026 in the core: hand-over, batch order, restart after a failure.</summary>
[Collection("Prozessende")]
public sealed class KernBefundeTests
{
    private static ProgrammViewModel Karte(ProgrammEintrag e, Laufkoordination? k = null)
        => new(e, new SkriptProvider(new[] { "1" }, new[] { new PruefErgebnis(UpdateZustand.UpdateVerfuegbar, "1", "2") }), new Einstellungen(), k ?? new Laufkoordination());

    /// <summary>Runs on a thread with a message loop, like the app: the hand-over relies on that one thread.</summary>
    private static void ImUiFaden(Func<Task> arbeit)
    {
        Exception? fehler = null;
        var faden = new Thread(() =>
        {
            SynchronizationContext.SetSynchronizationContext(new DispatcherSynchronizationContext());
            var bild = new DispatcherFrame();
            _ = Lauf();
            Dispatcher.PushFrame(bild);

            async Task Lauf()
            {
                try { await arbeit(); }
                catch (Exception ex) { fehler = ex; }
                finally { bild.Continue = false; }
            }
        });
        faden.SetApartmentState(ApartmentState.STA);
        faden.IsBackground = true;
        faden.Start();
        Assert.True(faden.Join(TimeSpan.FromSeconds(30)));
        if (fehler is not null) throw new Xunit.Sdk.XunitException(fehler.ToString());
    }

    [Fact]
    public void Nachpruefung_zweier_Karten_startet_eine_gemeinsame_Sitzung()
    {
        var alt = (PruefFehlerUebergabe.Aktiv, PruefFehlerUebergabe.Ruhezeit, PruefFehlerUebergabe.Nachpruefpause, PruefFehlerUebergabe.Takt, PruefFehlerUebergabe.SitzungStarten);
        var auftraege = new List<string>();
        try
        {
            PruefFehlerUebergabe.Aktiv = true;
            PruefFehlerUebergabe.Ruhezeit = TimeSpan.FromMilliseconds(100);
            PruefFehlerUebergabe.Nachpruefpause = TimeSpan.FromMilliseconds(10);
            PruefFehlerUebergabe.Takt = TimeSpan.FromMilliseconds(20);
            PruefFehlerUebergabe.SitzungStarten = (_, _, auftrag) =>
            {
                auftraege.Add(auftrag());
                return Task.FromResult<(string?, bool)>((null, false));
            };
            ImUiFaden(async () =>
            {
                var einstellungen = new Einstellungen();
                PruefFehlerUebergabe.Fall Fall(string id)
                {
                    PruefFehlerUebergabe.Fall? f = null;
                    f = new PruefFehlerUebergabe.Fall(new ProgrammEintrag { Id = id, Name = id, Art = "cli" }, "kaputt", "", DateTime.Now, () => true, (_, _) => { },
                        async () =>
                        {
                            await Task.Delay(600);   // a slow check: longer than the quiet time
                            PruefFehlerUebergabe.Melden(f!, einstellungen);
                            return true;
                        });
                    return f;
                }
                PruefFehlerUebergabe.Melden(Fall("kern-a"), einstellungen);
                PruefFehlerUebergabe.Melden(Fall("kern-b"), einstellungen);
                for (var i = 0; i < 150 && !auftraege.Any(t => t.Contains("kern-b")); i++) await Task.Delay(50);
            });
        }
        finally
        {
            (PruefFehlerUebergabe.Aktiv, PruefFehlerUebergabe.Ruhezeit, PruefFehlerUebergabe.Nachpruefpause, PruefFehlerUebergabe.Takt, PruefFehlerUebergabe.SitzungStarten) = alt;
        }
        var auftragMitBeiden = Assert.Single(auftraege, t => t.Contains("kern-a") || t.Contains("kern-b"));
        Assert.Contains("kern-a", auftragMitBeiden);
        Assert.Contains("kern-b", auftragMitBeiden);
    }

    [Fact]
    public void Blockierter_Checkout_steht_auf_der_Karte_der_UpdateZentrale()
    {
        var gruen = new PruefErgebnis(UpdateZustand.Aktuell, "1", "1", "Gebauter Stand ist aktuell.");
        var blockiert = RepoSkriptAktualisierer.MitBlockadeHinweis(gruen, new AbgleichErgebnis(true, false, "Konflikt in models.json", DateTime.Now));
        Assert.Equal(UpdateZustand.Aktuell, blockiert.Zustand);
        Assert.Contains("auf altem Stand: Konflikt in models.json", blockiert.Meldung);
        Assert.Same(gruen, RepoSkriptAktualisierer.MitBlockadeHinweis(gruen, new AbgleichErgebnis(true, true, "ok", DateTime.Now)));
        Assert.Same(gruen, RepoSkriptAktualisierer.MitBlockadeHinweis(gruen, new AbgleichErgebnis(false, false, "offline", DateTime.Now)));   // offline says so itself
    }

    [Fact]
    public void Zip_Werkzeug_behaelt_den_Platz_im_PATH_und_tauscht_ganz_oder_gar_nicht()
    {
        var ordner = new DirectoryInfo(AppContext.BaseDirectory);
        while (ordner is not null && !File.Exists(Path.Combine(ordner.FullName, "UpdateZentrale.csproj"))) ordner = ordner.Parent;
        using var p = System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo("pwsh.exe")
        {
            UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            ArgumentList = { "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", Path.Combine(ordner!.FullName, "werkzeuge", "test-zip-werkzeug.ps1") }
        })!;
        var fehler = p.StandardError.ReadToEndAsync();
        var ausgabe = p.StandardOutput.ReadToEnd();
        Assert.True(p.WaitForExit(30_000));
        Assert.True(p.ExitCode == 0 && ausgabe.Contains("PASS"), ausgabe + fehler.Result);
    }

    // ---------------- Review of 27.12.2026 ----------------

    [Fact]
    public void Ein_Ausfall_der_Gegenstelle_startet_nach_der_Nachpruefung_keine_Sitzung()
    {
        var alt = (PruefFehlerUebergabe.Aktiv, PruefFehlerUebergabe.Ruhezeit, PruefFehlerUebergabe.Nachpruefpause, PruefFehlerUebergabe.Takt, PruefFehlerUebergabe.SitzungStarten);
        var auftraege = new List<string>();
        var nachgeprueft = 0;
        try
        {
            PruefFehlerUebergabe.Aktiv = true;
            PruefFehlerUebergabe.Ruhezeit = PruefFehlerUebergabe.Nachpruefpause = PruefFehlerUebergabe.Takt = TimeSpan.FromMilliseconds(20);
            PruefFehlerUebergabe.SitzungStarten = (_, _, auftrag) =>
            {
                auftraege.Add(auftrag());
                return Task.FromResult<(string?, bool)>((null, false));
            };
            ImUiFaden(async () =>
            {
                var einstellungen = new Einstellungen();
                foreach (var (id, meldung) in new[] { ("ausfall-github", CliAktualisierer.NetzGestoertMeldung + "GitHub nicht erreichbar"), ("ausfall-defekt", "Muster passt nicht") })
                {
                    PruefFehlerUebergabe.Fall? f = null;
                    f = new PruefFehlerUebergabe.Fall(new ProgrammEintrag { Id = id, Name = id, Art = "cli" }, meldung, "", DateTime.Now, () => true, (_, _) => { },
                        () => { nachgeprueft++; PruefFehlerUebergabe.Melden(f!, einstellungen); return Task.FromResult(true); });
                    PruefFehlerUebergabe.Melden(f, einstellungen);
                }
                for (var i = 0; i < 100 && auftraege.Count == 0; i++) await Task.Delay(50);
                await Task.Delay(200);
            });
        }
        finally
        {
            (PruefFehlerUebergabe.Aktiv, PruefFehlerUebergabe.Ruhezeit, PruefFehlerUebergabe.Nachpruefpause, PruefFehlerUebergabe.Takt, PruefFehlerUebergabe.SitzungStarten) = alt;
        }
        Assert.Equal(2, nachgeprueft);
        Assert.Contains(auftraege, t => t.Contains("ausfall-defekt"));
        Assert.DoesNotContain(auftraege, t => t.Contains("ausfall-github"));
    }

    [Fact]
    public void Ein_alter_winget_Katalog_ist_erst_ein_Ausfall_und_nach_Tagen_ein_Defekt()
    {
        var jetzt = new DateTime(2026, 12, 27, 18, 0, 0);
        Assert.Null(WingetAktualisierer.KatalogProblem(jetzt.AddHours(-2), jetzt));
        Assert.StartsWith(CliAktualisierer.NetzGestoertMeldung, WingetAktualisierer.KatalogProblem(jetzt.AddHours(-15), jetzt));
        foreach (var stand in new DateTime?[] { jetzt.AddDays(-4), null })
            Assert.DoesNotContain(CliAktualisierer.NetzGestoertMeldung, WingetAktualisierer.KatalogProblem(stand, jetzt)!);
    }

    [Fact]
    public void Ein_fehlender_Installertyp_gilt_nur_Stunden_ein_vorhandener_eine_Woche()
    {
        WingetAktualisierer.TypAntworten.Merken("kern|A|1|wix", false, DateTime.UtcNow.AddHours(-7));
        WingetAktualisierer.TypAntworten.Merken("kern|B|1|wix", true, DateTime.UtcNow.AddHours(-7));
        WingetAktualisierer.TypAntworten.Merken("kern|C|1|wix", false, DateTime.UtcNow.AddHours(-5));
        Assert.Null(WingetAktualisierer.TypAntworten.Lesen("kern|A|1|wix"));
        Assert.True(WingetAktualisierer.TypAntworten.Lesen("kern|B|1|wix"));
        Assert.False(WingetAktualisierer.TypAntworten.Lesen("kern|C|1|wix"));
    }

    [Theory]
    [InlineData("0.77.0", LaufErgebnis.Erfolgreich)]
    [InlineData("0.77.1 vom 2026-12-27 18:00:00", LaufErgebnis.Erfolgreich)]
    [InlineData("0.76.9", LaufErgebnis.NichtVerifiziert)]                 // moved, but not to the offered version
    [InlineData("platform-tools 0.77.0", LaufErgebnis.NichtVerifiziert)]   // a list proves nothing
    [InlineData("0.76.0", LaufErgebnis.NichtVerifiziert)]                 // unchanged
    public async Task Angekommenes_Update_bleibt_ein_Erfolg_wenn_der_Katalog_danach_ausfaellt(string danach, LaufErgebnis erwartet)
    {
        var p = new SkriptProvider(new[] { danach }, new[] { new PruefErgebnis(UpdateZustand.Fehler, Meldung: CliAktualisierer.NetzGestoertMeldung + "Katalog alt") });
        var kette = new UpdateKette(p, new ProgrammEintrag { Id = "fzf" }, new Progress<string>(), warten: (_, _) => Task.CompletedTask);
        var u = await kette.AusfuehrenAsync("0.76.0", new PruefErgebnis(UpdateZustand.UpdateVerfuegbar, "0.76.0", "0.77.0"), CancellationToken.None);
        Assert.Equal(erwartet, u.Ergebnis);
        Assert.Equal(erwartet == LaufErgebnis.Erfolgreich ? UpdateZustand.Aktuell : UpdateZustand.Fehler, u.FuerKarte.Zustand);
    }

    [Fact]
    public void Voraussetzung_und_Wartender_laufen_beide_in_der_seriellen_Bahn()
    {
        var plan = Sammelplan.Planen(new[]
        {
            Karte(new ProgrammEintrag { Id = "portierer", Name = "P", Art = "cli", Parallel = true, Nach = new() { "optimierer" } }),
            Karte(new ProgrammEintrag { Id = "optimierer", Name = "O", Art = "cli", Parallel = true }),
            Karte(new ProgrammEintrag { Id = "frei", Name = "F", Art = "cli", Parallel = true })
        });
        Assert.Equal(new[] { "frei" }, plan.Where(s => s.Parallel).Select(s => s.Programm.Eintrag.Id));
        var seriell = plan.Where(s => !s.Parallel).Select(s => s.Programm.Eintrag.Id).ToList();
        Assert.True(seriell.IndexOf("optimierer") < seriell.IndexOf("portierer"));
    }

    [Theory]
    [InlineData(true, true, "Code 1", false, false, true)]
    [InlineData(false, true, "Code 1", false, false, false)]   // was not closed by this update
    [InlineData(true, false, "Code 1", false, false, false)]   // incomplete
    [InlineData(true, true, "Code 1", true, false, false)]     // runs already
    [InlineData(true, true, "Code 1", false, true, false)]     // an installer still works
    [InlineData(true, true, Kommandozeile.BaumBleibtText, false, false, false)]
    public void Ein_vom_Update_geschlossenes_Programm_kommt_auch_nach_einem_Fehlschlag_zurueck(
        bool geschlossen, bool vollstaendig, string meldung, bool laeuft, bool installer, bool erwartet)
        => Assert.Equal(erwartet, ProgrammViewModel.WiederStarten(geschlossen, vollstaendig, meldung, () => laeuft, () => installer));

    [Fact]
    public void Was_auf_ein_gescheitertes_Update_wartet_wird_im_Sammellauf_ausgelassen()
    {
        var npm = new ProgrammEintrag { Id = "npm-npm", Name = "npm", Nach = new() { "NodeJS" } };
        var gescheitert = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        Assert.Null(Sammelplan.WartetAufGescheitertes(npm, gescheitert));
        gescheitert.Add("nodejs");
        Assert.Equal("NodeJS", Sammelplan.WartetAufGescheitertes(npm, gescheitert));
        Assert.Null(Sammelplan.WartetAufGescheitertes(new ProgrammEintrag { Id = "git", Name = "Git" }, gescheitert));
    }
}
