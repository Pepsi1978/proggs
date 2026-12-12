using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using UpdateZentrale.ViewModels;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>Findings of the UpdateZentrale-Optimierer run of 12.12.2026, each one failing without its fix.</summary>
public sealed class OptimiererBefundeTests
{
    private static BefehlErgebnis Lauf(string ausgabe) => new(0, ausgabe, false);

    private const string Kopf = "Name           Id                   Version  Available  Source\n---\n";

    [Fact]
    public void Gekuerzte_installierte_Version_ist_ohne_Versionsdatei_ein_echtes_Update()
    {
        // Git for Windows 2.56.1.windows.1 registers "2.56.1"; winget offers .windows.2 as "2.56.1.2".
        var git = WingetAktualisierer.ListeAuswerten(Lauf(Kopf + "Git Git.Git 2.56.1 2.56.1.2 winget"), "Git.Git");
        Assert.Equal(UpdateZustand.UpdateVerfuegbar, git.Zustand);
        Assert.Equal("2.56.1.2", git.VerfuegbareVersion);
    }

    [Theory]
    [InlineData("2026.2.1", "2026.2.1.8", UpdateZustand.Aktuell)]         // the case of 14.10.2026: same release
    [InlineData("2026.2.1", "2026.2.3.6", UpdateZustand.UpdateVerfuegbar)] // the hidden update of 12.12.2026
    [InlineData("2026.2.3", "2026.2.3.6", UpdateZustand.Aktuell)]
    public void Android_Studio_vergleicht_die_genaue_Version_aus_der_Versionsdatei(string datei, string angebot, UpdateZustand erwartet)
    {
        var ergebnis = WingetAktualisierer.ListeAuswerten(
            Lauf(Kopf + "Android Studio Google.AndroidStudio 2026.2 " + angebot + " winget"), "Google.AndroidStudio", dateiVersion: datei);
        Assert.Equal(erwartet, ergebnis.Zustand);
        Assert.Equal(datei, ergebnis.InstallierteVersion);
    }

    [Fact]
    public void Versionsdatei_liest_die_Gruppe_des_Katalogmusters()
    {
        var datei = Path.Combine(Path.GetTempPath(), "uz-product-info-" + Guid.NewGuid().ToString("N") + ".json");
        File.WriteAllText(datei, "{\n  \"version\": \"AI-262.9437.185.2621.16467767\",\n  \"dataDirectoryName\": \"AndroidStudio2026.2.1\"\n}");
        try
        {
            var karte = Katalog("android-studio");
            Assert.False(string.IsNullOrWhiteSpace(karte.VersionsDatei));
            karte.VersionsDatei = datei;
            Assert.Equal("2026.2.1", WingetAktualisierer.DateiVersion(karte));

            karte.VersionsDatei = datei + ".fehlt";
            Assert.Equal("", WingetAktualisierer.DateiVersion(karte));
        }
        finally
        {
            File.Delete(datei);
        }
    }

    [Fact]
    public void PowerShell_Name_trifft_den_heutigen_Anzeigenamen()
    {
        // winget shows "PowerShell 7.6.11.0-x64" since 7.6.11; "--name" matches a substring.
        var name = Katalog("powershell").WingetName ?? "";
        Assert.Contains(name, "PowerShell 7.6.11.0-x64", StringComparison.OrdinalIgnoreCase);
    }

    [Theory]
    [InlineData(UpdateZustand.Unbekannt, true)]
    [InlineData(UpdateZustand.Fehler, true)]
    [InlineData(UpdateZustand.UpdateVerfuegbar, false)]
    [InlineData(UpdateZustand.NichtInstalliert, false)]
    public void Erzwungene_Neuinstallation_nur_mit_erkanntem_Update(UpdateZustand vorpruefung, bool gesperrt)
    {
        var eintrag = new ProgrammEintrag { Id = "powershell", Art = "winget", WingetUpdatePerInstall = true };
        var urteil = UpdateKette.PerInstallOhneAngebot(eintrag, "7.6.11.0", new PruefErgebnis(vorpruefung));
        Assert.Equal(gesperrt, urteil is { Ergebnis: LaufErgebnis.Abgebrochen });
        Assert.Null(UpdateKette.PerInstallOhneAngebot(new ProgrammEintrag { Id = "x", Art = "winget" }, "", new PruefErgebnis(vorpruefung)));
    }

    [Fact]
    public void Ausstehendes_Update_geht_nicht_noch_einmal_in_den_Sammellauf()
    {
        var karte = new ProgrammViewModel(new ProgrammEintrag { Id = "test-ausstehend", Name = "T", Art = "winget" }, null,
                                          new Einstellungen(), new Laufkoordination())
        {
            Zustand = UpdateZustand.UpdateVerfuegbar
        };
        Assert.True(karte.HatUpdate);

        karte.LetzterBericht = new UpdateBericht { ProgrammId = "test-ausstehend", Ergebnis = LaufErgebnis.Ausstehend };
        Assert.False(karte.HatUpdate);

        // The same offer as the pending target stays out; a newer one goes in again (no seven-day hold).
        karte.LetzterBericht = new UpdateBericht { ProgrammId = "test-ausstehend", Ergebnis = LaufErgebnis.Ausstehend, AusstehendeVersion = "2.0" };
        karte.VerfuegbareVersion = "2.0";
        Assert.False(karte.HatUpdate);
        karte.VerfuegbareVersion = "2.1";
        Assert.True(karte.HatUpdate);
    }

    [Fact]
    public void Sitzungskarte_mit_eigener_Sperre_bleibt_trotz_ausstehendem_Lauf_planbar()
    {
        var karte = new ProgrammViewModel(new ProgrammEintrag { Id = "test-sitzung", Name = "T", Art = "opencodesitzung" }, null,
                                          new Einstellungen(), new Laufkoordination())
        {
            Zustand = UpdateZustand.UpdateVerfuegbar,
            LetzterBericht = new UpdateBericht { ProgrammId = "test-sitzung", Ergebnis = LaufErgebnis.Ausstehend }
        };
        Assert.True(karte.HatUpdate);
    }

    [Fact]
    public void Unlesbare_Versionsdatei_ergibt_unbekannt_statt_ewigem_Update()
    {
        var karte = new ProgrammEintrag { Id = "android-studio", Art = "winget", VersionsDatei = "C:/fehlt/product-info.json", VersionsDateiMuster = "(x)" };
        var grob = WingetAktualisierer.ListeAuswerten(Lauf(Kopf + "Android Studio Google.AndroidStudio 2026.2 2026.2.1.8 winget"), "Google.AndroidStudio");
        Assert.Equal(UpdateZustand.UpdateVerfuegbar, grob.Zustand);
        Assert.Equal(UpdateZustand.Unbekannt, WingetAktualisierer.MitVersionsdatei(karte, grob, "").Zustand);
        Assert.Equal(UpdateZustand.UpdateVerfuegbar, WingetAktualisierer.MitVersionsdatei(new ProgrammEintrag { Id = "git" }, grob, "").Zustand);
        // and the chain then refuses the forced reinstall
        Assert.NotNull(UpdateKette.PerInstallOhneAngebot(new ProgrammEintrag { Art = "winget", WingetUpdatePerInstall = true }, "",
            WingetAktualisierer.MitVersionsdatei(karte, grob, "")));
    }

    [Fact]
    public void Jeder_unbeaufsichtigte_Auftrag_traegt_eine_REVIEW_Zeile()
    {
        // Without it a session that changed code asks for the review and waits (profile rule 22).
        var eintrag = new ProgrammEintrag { Id = "bat", Name = "bat", Art = "winget", WingetId = "sharkdp.bat" };
        Assert.Contains("\nREVIEW: ", "\n" + ClaudeUebergabe.InstallationAuftragText(eintrag));
        Assert.Contains("\nREVIEW: ", "\n" + ClaudeUebergabe.UpdateAuftragText(eintrag, "1", "2", "winget upgrade", false, false));
        Assert.Contains("\nREVIEW: ", "\n" + OpenCodeSitzungAktualisierer.Auftrag("1.19.7", "1.19.6-windowsfix.23"));
        var pruef = PruefFehlerUebergabe.AuftragText([new PruefFehlerUebergabe.Fall(eintrag, "kaputt", "", DateTime.Now, () => true, (_, _) => { })]);
        Assert.Contains("\nREVIEW: ", "\n" + pruef);
    }

    [Fact]
    public void Pruefauftrag_committet_und_pusht_vor_dem_Review_und_baut_zuletzt()
    {
        var eintrag = new ProgrammEintrag { Id = "bat", Name = "bat", Art = "winget", WingetId = "sharkdp.bat" };
        var text = PruefFehlerUebergabe.AuftragText([new PruefFehlerUebergabe.Fall(eintrag, "kaputt", "", DateTime.Now, () => true, (_, _) => { })]);
        var push = text.IndexOf("committen, pushen", StringComparison.Ordinal);
        var review = text.IndexOf("Code-Review", StringComparison.Ordinal);
        var bau = text.IndexOf("update-zentrale.ps1", StringComparison.Ordinal);
        Assert.True(push > 0 && push < review && review < bau, $"push {push}, review {review}, bau {bau}");
    }

    private static ProgrammEintrag Katalog(string id)
    {
        // The repo's catalog, not a copy in the build output: walk up to UpdateZentrale.csproj.
        var ordner = new DirectoryInfo(AppContext.BaseDirectory);
        while (ordner is not null && !File.Exists(Path.Combine(ordner.FullName, "UpdateZentrale.csproj"))) ordner = ordner.Parent;
        var pfad = Path.Combine(ordner?.FullName ?? throw new FileNotFoundException("UpdateZentrale.csproj"), "programs.json");
        var katalog = System.Text.Json.JsonSerializer.Deserialize<ProgrammKatalog>(File.ReadAllText(pfad),
            new System.Text.Json.JsonSerializerOptions { PropertyNameCaseInsensitive = true, ReadCommentHandling = System.Text.Json.JsonCommentHandling.Skip })!;
        return katalog.Programme.Single(p => p.Id == id);
    }
}
