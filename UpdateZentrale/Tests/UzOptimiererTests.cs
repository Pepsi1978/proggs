using System.IO;
using System.Text.Json;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using UpdateZentrale.ViewModels;
using Xunit;

namespace UpdateZentrale.Tests;

public sealed class UzOptimiererTests
{
    private static readonly BefehlErgebnis Lauf = new(0, "UZOPT_STATUS=x", false);

    private static PruefErgebnis Einordnen(string json)
        => UzOptimiererAktualisierer.Einordnen(JsonDocument.Parse(json).RootElement.Clone(), Lauf);

    [Theory]
    [InlineData("aktuell", UpdateZustand.Aktuell)]
    [InlineData("faellig", UpdateZustand.UpdateVerfuegbar)]
    [InlineData("laeuft", UpdateZustand.Aktuell)]
    [InlineData("blockiert", UpdateZustand.Aktuell)]
    [InlineData("gestartet", UpdateZustand.Fertig)]
    [InlineData("fehler", UpdateZustand.Fehler)]
    [InlineData("unbekannt", UpdateZustand.Unbekannt)]
    public void Zustaende_werden_abgebildet(string zustand, UpdateZustand erwartet)
        => Assert.Equal(erwartet, Einordnen("{\"zustand\":\"" + zustand + "\",\"eingebaut\":\"Sa 05.12.2026\",\"text\":\"t\"}").Zustand);

    [Fact]
    public void Karte_zeigt_letzte_und_naechste_Pruefung_aber_nie_eine_verfuegbare_Version()
    {
        var e = Einordnen("{\"zustand\":\"aktuell\",\"eingebaut\":\"Sa 05.12.2026\",\"fingerabdruck\":\"2026-12-05T13:10:00+01:00\","
                          + "\"text\":\"Letzte Prüfung: Sa 05.12.2026 13:10 Uhr auf POWERPC (vor 2 Tagen) · nächste ab Sa 12.12.2026\"}");
        Assert.Equal("", e.VerfuegbareVersion);
        Assert.Equal("Sa 05.12.2026", e.InstallierteVersion);
        Assert.Contains("nächste ab", e.Meldung);
    }

    [Fact]
    public void Ohne_Ergebnisdatei_ist_es_ein_Fehler_nie_aktuell()
        => Assert.Equal(UpdateZustand.Fehler, UzOptimiererAktualisierer.Einordnen(null, Lauf).Zustand);

    [Fact]
    public void Startargumente_tragen_Effort_xhigh_aus_dem_Skript()
    {
        var g = JsonDocument.Parse("{\"profil\":\"minimal\",\"modus\":\"schnell\",\"effort\":\"xhigh\"}").RootElement.Clone();
        var args = UzOptimiererAktualisierer.Argumente(@"C:\a\uzoptimierer.md", "UpdateZentrale-Optimierer", "claude-opus-5-6[1m]", g);
        Assert.Contains("--effort xhigh", args);
        Assert.Contains("--profil minimal", args);
        Assert.Contains("--modus schnell", args);
        Assert.Contains("--modell \"claude-opus-5-6[1m]\"", args);
        var ohne = UzOptimiererAktualisierer.Argumente(@"C:\a\f.md", "n \"x\"", "m", JsonDocument.Parse("{}").RootElement.Clone());
        Assert.Contains("--effort xhigh", ohne);   // the same effort even without the field
        Assert.DoesNotContain("\"x\"", ohne);
    }

    [Fact]
    public void Gilt_als_Sitzungsart_und_laeuft_ueber_den_Updateweg()
    {
        Assert.True(ProgrammViewModel.IstSitzungsArt("uzoptimierer"));
        Assert.Equal(Installation.Weg.UpdateWeg, Installation.WegFuer(new ProgrammEintrag { Art = "uzoptimierer" }));
    }

    [Fact]
    public void Katalog_fuehrt_die_Karte_mit_eigener_Art()
    {
        var katalog = JsonDocument.Parse(File.ReadAllText(Pfade.KatalogDatei));
        var treffer = katalog.RootElement.GetProperty("programme").EnumerateArray()
            .Where(p => p.GetProperty("art").GetString() == "uzoptimierer").ToList();
        Assert.Single(treffer);
        Assert.Equal("updatezentrale-optimierer", treffer[0].GetProperty("id").GetString());
    }
}
