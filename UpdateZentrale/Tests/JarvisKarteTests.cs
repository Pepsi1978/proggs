using System.Text.Json;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>Karte „Jarvis“: Abbildung der JSON-Ausgabe von jarvis_verteilung.py auf den Kartenzustand.</summary>
public sealed class JarvisKarteTests
{
    private static readonly BefehlErgebnis Lauf = new(0, "JARVIS_VERTEILUNG_STATUS=x", false);

    private static PruefErgebnis Einordnen(string zustand, string kurz, bool nachInstallation, string online = "true")
        => JarvisVerteilungAktualisierer.Einordnen(JsonDocument.Parse(
            "{\"online\":" + online + ",\"kurz\":\"" + kurz + "\",\"text\":\"Stand\",\"ziele\":[{\"lokal\":false,\"installiert\":\"1.0.55\",\"bereitgestellt\":\"1.0.90\",\"zustand\":\"wartet\"},"
            + "{\"lokal\":true,\"installiert\":\"1.0.90\",\"bereitgestellt\":\"1.0.90\",\"zustand\":\"" + zustand + "\"}]}").RootElement.Clone(), Lauf, nachInstallation);

    [Fact]
    public void Offline_gilt_nie_als_aktuell_und_startet_keine_Reparatursitzung()
    {
        var e = Einordnen("aktuell", "geprueft", nachInstallation: false, online: "false");
        Assert.Equal(UpdateZustand.Fehler, e.Zustand);
        Assert.StartsWith(CliAktualisierer.NetzGestoertMeldung, e.Meldung);
        Assert.Equal("1.0.90", e.InstallierteVersion);
    }

    [Theory]
    [InlineData("true")]
    [InlineData("null")] // „status --ohne-holen“: nicht versucht
    public void Online_oder_ohne_Abruf_bleibt_aktuell(string online)
        => Assert.Equal(UpdateZustand.Aktuell, Einordnen("aktuell", "geprueft", nachInstallation: false, online).Zustand);

    [Fact]
    public void Offline_bekanntes_Update_bleibt_sichtbar()
        => Assert.Equal(UpdateZustand.UpdateVerfuegbar, Einordnen("bereitgestellt", "geprueft", nachInstallation: false, online: "false").Zustand);

    [Theory]
    [InlineData("aktuell", "installiert", UpdateZustand.Fertig)]
    [InlineData("aktuell", "aktuell", UpdateZustand.Aktuell)] // ein anderer Lauf war schneller
    [InlineData("aktuell", "uebergeben", UpdateZustand.Abgebrochen)]
    [InlineData("wartet", "wartet", UpdateZustand.Abgebrochen)]
    [InlineData("blockiert", "blockiert", UpdateZustand.Abgebrochen)]
    [InlineData("bereitgestellt", "fehlgeschlagen", UpdateZustand.Fehler)]
    public void Ergebnis_einer_Installation(string zustand, string kurz, UpdateZustand erwartet)
        => Assert.Equal(erwartet, Einordnen(zustand, kurz, nachInstallation: true).Zustand);

    [Theory]
    [InlineData(false, false, false, false)] // versteckter Anmeldestart liest nur
    [InlineData(false, false, true, true)]
    [InlineData(false, true, false, true)]   // „Manuell starten“ aus Jarvis bei verstecktem Fenster
    [InlineData(true, false, true, false)]
    public void Aufgabe_wird_nie_im_versteckten_Start_eingerichtet(bool eingerichtet, bool manuell, bool sichtbar, bool erwartet)
        => Assert.Equal(erwartet, JarvisVerteilungAktualisierer.MussEinrichten(eingerichtet, manuell, sichtbar));
}
