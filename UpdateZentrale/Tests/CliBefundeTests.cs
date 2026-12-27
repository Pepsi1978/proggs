using System.Diagnostics;
using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>CLI, npm and network findings of the UpdateZentrale-Optimierer run of 27.12.2026, each failing without its fix.</summary>
public sealed class CliBefundeTests
{
    private static readonly ProgrammEintrag Sdk = new()
    {
        Id = "android-sdk", Art = "cli", PruefAbschnitt = "Available Updates", PruefNachweis = "Available Packages",
        PruefZeilenMuster = @"^\s*[A-Za-z][^|\s]*\s*\|\s*\d[^|]*\|\s*\d"
    };

    [Theory]
    [InlineData("Warning: IO exception while downloading manifest\nInstalled packages:\n  emulator | 36.4.10 | x", "")]   // offline, exit code 0
    [InlineData("Installed packages:\n  emulator | 36\nAvailable Packages:\n  platforms;android-37 | 1", "nichts offen")]
    [InlineData("Available Packages:\nAvailable Updates:\n  emulator | 36.4.10 | 37.2.12", "emulator | 36.4.10 | 37.2.12")]
    public void Unvollstaendige_SDK_Liste_ist_kein_leerer_Plan(string ausgabe, string erwartet)
        => Assert.Equal(erwartet, CliAktualisierer.FingerabdruckAus(null, new BefehlErgebnis(0, ausgabe, false), Sdk).Fingerabdruck);

    [Fact]
    public void Die_Karte_im_Katalog_verlangt_den_Nachweis()
    {
        var karte = Katalog().Single(p => p.Id == "android-sdk");
        Assert.True(CliAktualisierer.NachweisFehlt(karte, "Warning: Failed to download any source lists!\nInstalled packages:"));
        Assert.False(CliAktualisierer.NachweisFehlt(karte, "Installed packages:\nAvailable Packages:"));
    }

    [Theory]
    [InlineData("npm error code ETIMEDOUT", true)]
    [InlineData("Error: Unable to fetch latest version from npm registry", true)]
    [InlineData("EPERM: operation not permitted, connection of the shim failed", false)]   // a defect: a session has to see it
    public void Nur_ein_sicherer_Netzfehler_erspart_die_Reparatursitzung(string ausgabe, bool erwartet)
        => Assert.Equal(erwartet, CliAktualisierer.IstSichererNetzfehler(new BefehlErgebnis(1, ausgabe, false)));

    [Fact]
    public void Der_Updateweg_haengt_an_der_installierten_Kopie()
    {
        var ordner = Directory.CreateDirectory(Path.Combine(Path.GetTempPath(), "uz-pfadwege-" + Guid.NewGuid().ToString("N"))).FullName;
        try
        {
            var nativ = Path.Combine(ordner, "kimi.exe");
            var npm = Path.Combine(ordner, "kimi.cmd");
            var karte = new ProgrammEintrag
            {
                Id = "kimi-cli", Art = "cli", ExePfad = nativ, ExePfadAlternativen = { npm }, UpdateArgumente = "update --yes",
                PfadWege = { new PfadWeg { Pfad = npm, NpmPaket = "@moonshot-ai/kimi-code", UpdateExePfad = "npm.cmd", UpdateArgumente = "install -g x" } }
            };
            File.WriteAllText(npm, "");
            var ueberNpm = karte.FuerWirksamenPfad();
            Assert.Equal("install -g x", ueberNpm.UpdateArgumente);
            Assert.True(NpmGlobal.Betrifft(ueberNpm, npm, ordner));     // pre-download, quiet time and restore apply

            File.WriteAllText(nativ, "");
            var direkt = karte.FuerWirksamenPfad();
            Assert.Same(karte, direkt);
            Assert.True(string.IsNullOrEmpty(direkt.UpdateExePfad) && string.IsNullOrEmpty(direkt.NpmPaket));
        }
        finally
        {
            Directory.Delete(ordner, recursive: true);
        }
    }

    [Fact]
    public void Keine_Karte_verkettet_zwei_Updatewege_mit_oder()
        => Assert.DoesNotContain(Katalog(), p => (p.UpdateArgumente ?? "").Contains("||", StringComparison.Ordinal));

    private sealed class Verbindung(string name) : IDisposable
    {
        public string Name { get; } = name;
        public void Dispose() { }
    }

    [Fact]
    public async Task Der_Ausweichweg_wartet_nicht_auf_tote_Adressen()
    {
        var uhr = Stopwatch.StartNew();
        var gewonnen = await Netzdienst.MitAusweichAsync<Verbindung>(
            async t => { await Task.Delay(TimeSpan.FromSeconds(20), t); return new Verbindung("system"); },
            async t => { await Task.Delay(50, t); return new Verbindung("doh"); }, TimeSpan.FromMilliseconds(100), CancellationToken.None);
        Assert.Equal("doh", gewonnen.Name);
        Assert.True(uhr.Elapsed < TimeSpan.FromSeconds(3), uhr.Elapsed.ToString());
    }

    [Fact]
    public async Task Antwortet_die_Systemadresse_wird_der_Ausweichweg_nie_gefragt()
    {
        var gefragt = false;
        var gewonnen = await Netzdienst.MitAusweichAsync<Verbindung>(_ => Task.FromResult(new Verbindung("system")),
            _ => { gefragt = true; return Task.FromResult(new Verbindung("doh")); }, TimeSpan.FromSeconds(1), CancellationToken.None);
        Assert.Equal("system", gewonnen.Name);
        Assert.False(gefragt);
        await Assert.ThrowsAsync<InvalidOperationException>(() => Netzdienst.MitAusweichAsync<Verbindung>(
            _ => Task.FromException<Verbindung>(new InvalidOperationException("system")),
            _ => Task.FromException<Verbindung>(new IOException("doh")), TimeSpan.FromMilliseconds(10), CancellationToken.None));
    }

    [Fact]
    public async Task Die_Aufgaben_der_App_kommen_aus_einer_einzigen_Abfrage()
    {
        var namen = await Aufgabenplanung.VorhandeneAsync();
        Assert.NotNull(namen);
        Assert.All(namen, n => Assert.StartsWith(Aufgabenplanung.Praefix, n));
    }

    private static List<ProgrammEintrag> Katalog()
    {
        var ordner = new DirectoryInfo(AppContext.BaseDirectory);
        while (ordner is not null && !File.Exists(Path.Combine(ordner.FullName, "UpdateZentrale.csproj"))) ordner = ordner.Parent;
        return System.Text.Json.JsonSerializer.Deserialize<ProgrammKatalog>(File.ReadAllText(Path.Combine(ordner!.FullName, "programs.json")),
            new System.Text.Json.JsonSerializerOptions { PropertyNameCaseInsensitive = true, ReadCommentHandling = System.Text.Json.JsonCommentHandling.Skip })!.Programme;
    }
}
