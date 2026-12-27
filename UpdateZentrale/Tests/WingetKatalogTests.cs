using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>
/// The winget check end to end with a scripted winget (UpdateZentrale-Optimierer, 27.12.2026): stale catalog, failed shared
/// list, PowerShell from the shared table, Android Studio patches. Each case fails without its fix.
/// </summary>
[Collection("Prozessende")]
public sealed class WingetKatalogTests : IDisposable
{
    private const string Kopf = "Name  ID  Version  Verfügbar\n-----\n";
    private const string Warnung = "Fehler beim Versuch, die Quelle zu aktualisieren: winget\n";
    private readonly List<string> _aufrufe = new();
    private readonly Func<string, TimeSpan, CancellationToken, Task<BefehlErgebnis>> _echt = WingetAktualisierer.WingetAsync;
    private readonly Func<string, IEnumerable<(string Name, string Version)>> _arp = WingetAktualisierer.ArpEintraege;

    public WingetKatalogTests() => WingetAktualisierer.SammelVerwerfen();

    public void Dispose()
    {
        WingetAktualisierer.WingetAsync = _echt;
        WingetAktualisierer.ArpEintraege = _arp;
        WingetAktualisierer.SammelVerwerfen();
    }

    private void Winget(Func<string, BefehlErgebnis> antwort)
        => WingetAktualisierer.WingetAsync = (args, _, _) =>
        {
            _aufrufe.Add(args);
            return Task.FromResult(antwort(args));
        };

    private static BefehlErgebnis Ok(string text) => new(0, text, false);

    private static Task<PruefErgebnis> Pruefen(ProgrammEintrag eintrag)
        => new WingetAktualisierer().PruefenAsync(eintrag, new Progress<string>(_ => { }), CancellationToken.None);

    private static ProgrammEintrag Karte(string id, string wingetId) => new() { Id = id, Name = id, Art = "winget", WingetId = wingetId };

    [Theory]
    [InlineData("Fehler beim Versuch, die Quelle zu aktualisieren: winget", true)]
    [InlineData("Failed when attempting to update the source: winget", true)]
    [InlineData("Name  ID  Version", false)]
    public void Veralteter_Katalog_wird_am_Text_erkannt(string ausgabe, bool erwartet)
        => Assert.Equal(erwartet, WingetAktualisierer.QuelleVeraltet(ausgabe));

    [Fact]
    public async Task Mit_altem_Katalog_gilt_nichts_als_aktuell_ein_gefundenes_Update_bleibt()
    {
        // 24.12.2026, 09:45: exit code 0, catalog 15 h old, 36 cards "aktuell".
        Winget(a => a.StartsWith("source list", StringComparison.Ordinal)
            ? Ok("Aktualisiert    " + DateTime.Now.AddHours(-15).ToString("yyyy-MM-dd HH:mm:ss") + ".000")
            : Ok(Warnung + Kopf + "Git  Git.Git  2.56.1.2\nfzf  junegunn.fzf  0.76.0  0.77.0"));
        var git = await Pruefen(Karte("git", "Git.Git"));
        Assert.Equal(UpdateZustand.Fehler, git.Zustand);
        Assert.Contains("Katalog", git.Meldung);
        Assert.Equal(UpdateZustand.UpdateVerfuegbar, (await Pruefen(Karte("fzf", "junegunn.fzf"))).Zustand);
        Assert.Single(_aufrufe, a => a.StartsWith("source list", StringComparison.Ordinal));   // asked once per pass
    }

    [Fact]
    public async Task Ein_kurzer_Aussetzer_macht_die_Karten_nicht_rot()
    {
        Winget(a => a.StartsWith("source list", StringComparison.Ordinal)
            ? Ok("Aktualisiert    " + DateTime.Now.AddMinutes(-40).ToString("yyyy-MM-dd HH:mm:ss") + ".000")
            : Ok(Warnung + Kopf + "Git  Git.Git  2.56.1.2"));
        Assert.Equal(UpdateZustand.Aktuell, (await Pruefen(Karte("git", "Git.Git"))).Zustand);
    }

    [Fact]
    public async Task Zeitlimit_der_gemeinsamen_Liste_wird_nicht_je_Karte_wiederholt()
    {
        Winget(_ => new BefehlErgebnis(-1, "", true));
        Assert.Equal(UpdateZustand.Fehler, (await Pruefen(Karte("git", "Git.Git"))).Zustand);
        Assert.Equal(UpdateZustand.Fehler, (await Pruefen(Karte("fzf", "junegunn.fzf"))).Zustand);
        Assert.Single(_aufrufe);
    }

    [Fact]
    public async Task PowerShell_kommt_aus_der_gemeinsamen_Tabelle_und_nie_aus_dem_MSIX_daneben()
    {
        Winget(_ => Ok(Kopf + "PowerShell  Microsoft.PowerShell  7.7.1.0\nPowerShell 7.6.11.0-x64  Microsoft.PowerShell  7.6.11.0"));
        var karte = Karte("powershell", "Microsoft.PowerShell");
        karte.WingetName = "PowerShell 7";
        var ergebnis = await Pruefen(karte);
        Assert.Equal("7.6.11.0", ergebnis.InstallierteVersion);
        Assert.DoesNotContain(_aufrufe, a => a.Contains("--name", StringComparison.Ordinal));

        // Without a row that carries the name the single query decides as before.
        WingetAktualisierer.SammelVerwerfen();
        Winget(a => a.Contains("--name", StringComparison.Ordinal) ? Ok(Kopf + "PowerShell 7-x64  Microsoft.PowerShell  7.6.9.0") : Ok(Kopf + "PowerShell  Microsoft.PowerShell  7.7.1.0"));
        Assert.Equal("7.6.9.0", (await Pruefen(karte)).InstallierteVersion);
    }

    [Fact]
    public async Task Android_Studio_zeigt_den_Patch_den_nur_die_Tabelle_nennt()
    {
        var datei = Path.Combine(Path.GetTempPath(), "uz-product-info-" + Guid.NewGuid().ToString("N") + ".json");
        File.WriteAllText(datei, "\"AndroidStudio2026.2.3\"");
        try
        {
            var karte = Karte("android-studio", "Google.AndroidStudio");
            karte.VersionsDatei = datei;
            karte.VersionsDateiMuster = "AndroidStudio([0-9.]+)";
            Winget(_ => Ok(Kopf + "Android Studio  Google.AndroidStudio  2026.2.3.6  2026.2.3.7"));
            var ergebnis = await Pruefen(karte);
            Assert.Equal(UpdateZustand.UpdateVerfuegbar, ergebnis.Zustand);
            Assert.Equal("2026.2.3.6", ergebnis.InstallierteVersion);
            // The fingerprint has to speak of the same state, or the patch would end as "not verified".
            Assert.Equal("2026.2.3.6", await new WingetAktualisierer().FingerabdruckAsync(karte, CancellationToken.None));
        }
        finally
        {
            File.Delete(datei);
        }
    }

    [Theory]
    [InlineData("2026.2.1", "2026.2", "2026.2.1")]
    [InlineData("2026.2.3", "2026.2.3.6", "2026.2.3.6")]
    [InlineData("2026.2.3", "2026.2.30.1", "2026.2.3")]
    public void Die_genauere_der_beiden_Quellen_zaehlt(string datei, string tabelle, string erwartet)
        => Assert.Equal(erwartet, WingetAktualisierer.Genauer(datei, tabelle));

    [Theory]
    [InlineData("10.0.26100.9457", UpdateZustand.Aktuell)]            // Visual Studio already brought exactly this one
    [InlineData("10.0.26100.9999", UpdateZustand.UpdateVerfuegbar)]
    public async Task Ein_Angebot_das_nicht_neuer_ist_als_das_installierte_SDK_ist_kein_Update(string angebot, UpdateZustand erwartet)
    {
        WingetAktualisierer.ArpEintraege = _ => new[] { ("Windows Software Development Kit", "10.1.26100.7705"), ("Windows Software Development Kit", "10.1.26100.9457") };
        Winget(_ => Ok(Kopf + "Windows SDK  Microsoft.WindowsSDK.10.0.26100  10.0.26100.7705  " + angebot));
        var karte = Karte("windows-sdk", "Microsoft.WindowsSDK.10.0.26100");
        karte.ArpName = "Windows Software Development Kit";
        karte.ArpVergleichAb = 2;
        Assert.Equal(erwartet, (await Pruefen(karte)).Zustand);
    }

    [Fact]
    public void Typ_Antworten_ueberleben_den_Neustart_der_App()
    {
        WingetAktualisierer.TypAntworten.Merken("winget|Test.Paket|7.7.1.0|wix", false);
        WingetAktualisierer.TypAntworten.Vergessen();   // a new app start knows only the file
        Assert.False(WingetAktualisierer.TypAntworten.Lesen("winget|Test.Paket|7.7.1.0|wix"));
        Assert.Null(WingetAktualisierer.TypAntworten.Lesen("winget|Test.Paket|7.7.2.0|wix"));
    }

    [Fact]
    public async Task Abgelaufene_Wartezeit_sagt_was_zu_tun_ist()
    {
        var git = Karte("git", "Git.Git");
        git.WarteMinuten = 3;
        git.WarteHinweis = "Offene Claude-Code-Fenster schließen.";
        var text = await FremdeSperre.AbwartenAsync(git, new Progress<string>(_ => { }), _ => { }, TimeSpan.Zero, () => new[] { "bash" },
                                                    (_, _) => Task.CompletedTask, CancellationToken.None);
        Assert.StartsWith(FremdeSperre.LimitMeldungPraefix, text);
        Assert.Contains("Claude-Code-Fenster schließen", text);
        Assert.Equal(TimeSpan.FromSeconds(5), FremdeSperre.Takt(git));
    }
}
