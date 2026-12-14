using System.Text.Json;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using UpdateZentrale.ViewModels;
using Xunit;

namespace UpdateZentrale.Tests;

public sealed class KiModelleTests
{
    private static readonly BefehlErgebnis Lauf = new(0, "KI_MODELLE_STATUS=x", false);

    private static PruefErgebnis Einordnen(string json)
        => KiModelleAktualisierer.Einordnen(JsonDocument.Parse(json).RootElement.Clone(), Lauf);

    [Theory]
    [InlineData("aktuell", UpdateZustand.Aktuell)]
    [InlineData("neu", UpdateZustand.UpdateVerfuegbar)]
    [InlineData("laeuft", UpdateZustand.UpdateVerfuegbar)]
    [InlineData("blockiert", UpdateZustand.UpdateVerfuegbar)]
    [InlineData("gestartet", UpdateZustand.Fertig)]
    [InlineData("fehler", UpdateZustand.Fehler)]
    [InlineData("unbekannt", UpdateZustand.Unbekannt)]
    public void Zustaende_werden_abgebildet(string zustand, UpdateZustand erwartet)
        => Assert.Equal(erwartet, Einordnen("{\"zustand\":\"" + zustand + "\",\"eingebaut\":\"16 Familien\",\"text\":\"t\"}").Zustand);

    [Fact]
    public void Nie_eine_verfuegbare_Version_sonst_scheitert_die_Bestaetigung_am_Fingerabdruck()
    {
        var e = Einordnen("{\"zustand\":\"neu\",\"eingebaut\":\"16 Familien\",\"verfuegbar\":\"GPT-6.4 Astra\",\"text\":\"Neu: GPT-6.4 Astra\"}");
        Assert.Equal("", e.VerfuegbareVersion);
        Assert.Equal("16 Familien", e.InstallierteVersion);
        Assert.Contains("6.4", e.Meldung);
    }

    [Fact]
    public void Ohne_Ergebnisdatei_ist_es_ein_Fehler_nie_aktuell()
        => Assert.Equal(UpdateZustand.Fehler, KiModelleAktualisierer.Einordnen(null, Lauf).Zustand);

    [Fact]
    public void Startargumente_nehmen_das_Modell_aus_dem_Skript()
    {
        var g = JsonDocument.Parse("{\"profil\":\"minimal\",\"modus\":\"schnell\",\"effort\":\"high\"}").RootElement.Clone();
        var args = KiModelleAktualisierer.Argumente(@"C:\a\auftrag.md", "UpdateZentrale: KI-Modelle \"x\"", "claude-opus-6[1m]", g);
        Assert.Contains("--jarvis-auftrag \"C:\\a\\auftrag.md\"", args);
        Assert.Contains("--modell \"claude-opus-6[1m]\"", args);
        Assert.Contains("--modus schnell", args);
        Assert.Contains("--effort high", args);
        Assert.DoesNotContain("\"x\"", args);
    }

    [Fact]
    public void Gilt_als_Sitzungsart_und_laeuft_ueber_den_Updateweg()
    {
        Assert.True(ProgrammViewModel.IstSitzungsArt("kimodelle"));
        Assert.True(ProgrammViewModel.IstSitzungsArt("opencodesitzung"));
        Assert.False(ProgrammViewModel.IstSitzungsArt("cli"));
        Assert.Equal(Installation.Weg.UpdateWeg, Installation.WegFuer(new ProgrammEintrag { Art = "kimodelle" }));
    }

    [Fact]
    public void Cli_mit_Installbefehl_installiert_ueber_den_Herstellerbefehl()
    {
        var kimi = new ProgrammEintrag
        {
            Art = "cli", ExePfad = "%USERPROFILE%/.kimi-code/bin/kimi.exe",
            InstallExePfad = "C:/Windows/System32/WindowsPowerShell/v1.0/powershell.exe", InstallArgumente = "-NoProfile"
        };
        Assert.Equal(Installation.Weg.Befehl, Installation.WegFuer(kimi));
        Assert.Contains("powershell.exe -NoProfile", Installation.Beschreibung(kimi));
        Assert.Equal(Installation.Weg.CliSitzung, Installation.WegFuer(new ProgrammEintrag { Art = "cli", ExePfad = "%USERPROFILE%/.x/x.exe" }));
    }

    /// <summary>The install command runs without elevation, i.e. through cmd: no character cmd would reinterpret.</summary>
    [Fact]
    public void Installbefehle_im_Katalog_ohne_cmd_Sonderzeichen()
    {
        var katalog = System.Text.Json.JsonDocument.Parse(System.IO.File.ReadAllText(Pfade.KatalogDatei));
        var gefunden = 0;
        foreach (var p in katalog.RootElement.GetProperty("programme").EnumerateArray())
        {
            if (!p.TryGetProperty("installExePfad", out var exe)) continue;
            gefunden++;
            var befehl = exe.GetString() + (p.TryGetProperty("installArgumente", out var a) ? a.GetString() : "");
            Assert.True(befehl.IndexOfAny(['%', '&', '|', '<', '>', '^']) < 0, p.GetProperty("id").GetString() + ": " + befehl);
        }
        Assert.True(gefunden > 0);
    }
}
