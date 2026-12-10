using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>
/// User-scope winget packages (bat, shellcheck, 10.12.2026): the predicate that picks the
/// unelevated start path and the card badge, and the two outcome checks around the retry.
/// </summary>
public class BenutzerbereichTests
{
    private static readonly string[] Ordner =
    {
        "sharkdp.bat_Microsoft.Winget.Source_8wekyb3d8bbwe",
        "koalaman.shellcheck_Microsoft.Winget.Source_8wekyb3d8bbwe"
    };

    [Theory]
    [InlineData("sharkdp.bat", true)]
    [InlineData("SHARKDP.BAT", true)]          // winget ids are case-insensitive
    [InlineData("koalaman.shellcheck", true)]
    [InlineData("sharkdp.fd", false)]
    [InlineData("sharkdp", false)]             // prefix of another id is not a match
    [InlineData("Git.Git", false)]
    public void OrdnerEntscheidet(string id, bool erwartet)
        => Assert.Equal(erwartet, WingetAktualisierer.IstBenutzerPaket(id, gemerkt: false, erhoehungGemerkt: false, () => Ordner));

    [Fact]
    public void GemerkteAblehnungZaehltOhneOrdner()
        => Assert.True(WingetAktualisierer.IstBenutzerPaket("MoonshotAI.Kimi", gemerkt: true, erhoehungGemerkt: false,
            () => throw new InvalidOperationException("folder must not be read when the refusal decides")));

    [Fact]
    public void BrauchtRechteSchlaegtRestOrdner()
        => Assert.False(WingetAktualisierer.IstBenutzerPaket("sharkdp.bat", gemerkt: true, erhoehungGemerkt: true, () => Ordner));

    [Fact]
    public void KeineWingetIdIstNieBenutzerPaket()
        => Assert.False(WingetAktualisierer.IstBenutzerPaket(new ProgrammEintrag { Id = "x", Name = "x", Art = "winget" }));

    [Theory]
    [InlineData(unchecked((int)0x8A15007D), "", true)]
    [InlineData(1, "The requested operation is not allowed from an admin context for packages installed in user scope.", true)]
    [InlineData(1, "Der angeforderte Vorgang ist aus einem Administratorkontext für Pakete nicht zulässig, die im Benutzerbereich installiert sind.", true)]
    [InlineData(unchecked((int)0x8A150014), "Kein Paket gefunden", false)]
    [InlineData(0, "", false)]
    public void NurImBenutzerbereichErkennt(int code, string ausgabe, bool erwartet)
        => Assert.Equal(erwartet, WingetAktualisierer.NurImBenutzerbereich(new BefehlErgebnis(code, ausgabe, false)));

    [Fact]
    public void AbgelaufenerLaufIstKeineAblehnung()
        => Assert.False(WingetAktualisierer.NurImBenutzerbereich(
            new BefehlErgebnis(unchecked((int)0x8A15007D), "", true)));

    [Fact]
    public void StartfehlerOhneErhoehungWirdErkannt()
    {
        Assert.True(WingetAktualisierer.OhneErhoehungNichtGestartet(
            new BefehlErgebnis(-1, Kommandozeile.OhneErhoehungStartFehler + "keine Shell", false)));
        Assert.False(WingetAktualisierer.OhneErhoehungNichtGestartet(new BefehlErgebnis(-1, "anderer Fehler", false)));
    }
}
