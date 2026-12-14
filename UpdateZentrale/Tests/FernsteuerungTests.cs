using UpdateZentrale.Models;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>The pure parts of the Jarvis remote control (port of the macOS Fernsteuerung).</summary>
public sealed class FernsteuerungTests
{
    [Fact]
    public void Auftrag_wird_gelesen_auch_mit_id()
    {
        Assert.Equal(("k1", "pruefen", ""), Fernsteuerung.AuftragLesen("{\"kennung\":\"k1\",\"art\":\"pruefen\"}"));
        Assert.Equal(("k2", "einzeln", "git"), Fernsteuerung.AuftragLesen("{\"kennung\":\"k2\",\"art\":\"einzeln\",\"id\":\"git\"}"));
    }

    [Theory]
    [InlineData("")]
    [InlineData("kaputt")]
    [InlineData("[]")]
    [InlineData("{\"art\":\"pruefen\"}")]
    [InlineData("{\"kennung\":\"k\"}")]
    [InlineData("{\"kennung\":1,\"art\":\"pruefen\"}")]
    public void Unbrauchbarer_Auftrag_wird_verworfen(string json) => Assert.Null(Fernsteuerung.AuftragLesen(json));

    private static readonly DateTime Beginn = new(2026, 12, 14, 5, 0, 0);

    [Fact]
    public void Bericht_vor_dem_Vorgang_zaehlt_nicht()
    {
        var alt = new UpdateBericht { Zeit = Beginn.AddMinutes(-1), Ergebnis = LaufErgebnis.Erfolgreich };
        var e = Fernsteuerung.ErgebnisFuer("Git", "git", alt, Beginn);
        Assert.False(e.Ok);
        Assert.StartsWith("nicht gelaufen", e.Text);
    }

    [Fact]
    public void Erfolg_und_Ausstehend_sind_installiert()
    {
        var ok = Fernsteuerung.ErgebnisFuer("Git", "git",
            new UpdateBericht { Zeit = Beginn.AddMinutes(1), Ergebnis = LaufErgebnis.Erfolgreich, VersionNachher = "2.50" }, Beginn);
        Assert.True(ok.Ok);
        Assert.Equal("jetzt 2.50", ok.Text);

        var neustart = Fernsteuerung.ErgebnisFuer("Claude", "claude",
            new UpdateBericht { Zeit = Beginn.AddMinutes(1), Ergebnis = LaufErgebnis.Ausstehend }, Beginn);
        Assert.True(neustart.Ok);
        Assert.True(neustart.Neustart);
    }

    [Fact]
    public void Zusammenfassung_nennt_Teilerfolg_und_Neustart()
    {
        var liste = new List<Fernsteuerung.Einzelergebnis>
        {
            new("Git", "git", true, "jetzt 2.50", false),
            new("Claude", "claude", true, "installiert", true),
            new("Node", "node", false, "Fehlgeschlagen", false)
        };
        var (phase, text) = Fernsteuerung.Zusammenfassen("unkritisch", liste);
        Assert.Equal("teilweise", phase);
        Assert.Equal("2 von 3 Updates installiert. Neustart nötig: Claude.", text);
    }

    [Fact]
    public void Gescheitertes_Einzelupdate_nennt_den_Grund()
    {
        var (phase, text) = Fernsteuerung.Zusammenfassen("einzeln",
            new List<Fernsteuerung.Einzelergebnis> { new("Node", "node", false, "Fehlgeschlagen – Code 1", false) });
        Assert.Equal("fehler", phase);
        Assert.Equal("Nicht installiert: Fehlgeschlagen – Code 1", text);
    }

    [Fact]
    public void Alles_installiert()
    {
        var (phase, text) = Fernsteuerung.Zusammenfassen("kritisch",
            new List<Fernsteuerung.Einzelergebnis> { new("A", "a", true, "x", false), new("B", "b", true, "y", false) });
        Assert.Equal("fertig", phase);
        Assert.Equal("Alle 2 Updates bestätigt installiert.", text);
    }
}
