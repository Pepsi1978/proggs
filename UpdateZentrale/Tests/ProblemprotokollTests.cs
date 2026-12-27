using System.IO;
using System.Text.Json.Nodes;
using UpdateZentrale.Models;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>The durable problem log the UpdateZentrale-Optimierer works from (27.12.2026).</summary>
public sealed class ProblemprotokollTests
{
    private static List<JsonObject> Zeilen(Func<JsonObject, bool> wahl)
        => File.Exists(Problemprotokoll.Datei)
            ? Protokollierung.LiesAlleZeilen(Problemprotokoll.Datei).Select(z => (JsonObject)JsonNode.Parse(z)!).Where(wahl).ToList()
            : new List<JsonObject>();

    [Theory]
    [InlineData(Schwere.Fehler, "vorgang.ende", "update", 10L, true)]
    [InlineData(Schwere.Warnung, "vorgang.ende", "pruefung", 10L, true)]
    [InlineData(Schwere.Info, "vorgang.ende", "pruefung", 35_900L, true)]       // slow although fine
    [InlineData(Schwere.Info, "vorgang.ende", "pruefung", 900L, false)]
    [InlineData(Schwere.Info, "vorgang.ende", "startpruefung", 66_000L, false)] // the whole pass has its own file
    [InlineData(Schwere.Warnung, "befehl.ende", "pruefung", 10L, false)]        // git merge-base: exit 1 is an answer
    [InlineData(Schwere.Fehler, "befehl.ende", "pruefung", 10L, true)]          // time limit
    [InlineData(Schwere.Fehler, "kette.urteil", "update", null, false)]         // the card's verdict follows
    [InlineData(Schwere.Warnung, "repo.abgleich", null, null, true)]
    public void Nur_echte_Probleme_kommen_ins_Protokoll(Schwere schwere, string typ, string? vorgangsart, long? dauer, bool erwartet)
        => Assert.Equal(erwartet, Problemprotokoll.IstProblem(schwere, typ, vorgangsart, dauer));

    [Fact]
    public void Ein_gescheitertes_Update_steht_mit_Befehl_Code_und_Ausgabe_im_Protokoll()
    {
        var id = "problem-" + Guid.NewGuid().ToString("N")[..8];
        void Scheitern(string version)
        {
            using var vorgang = Diagnose.VorgangBeginnen("update", new ProgrammEintrag { Id = id, Name = "T", Art = "winget" });
            Diagnose.Ereignis(Schwere.Info, "kommando", "befehl.beginn", "winget gestartet", null,
                new Dictionary<string, object?> { ["befehl"] = id + version, ["datei"] = "winget.exe", ["argumente"] = "upgrade --id X" });
            Diagnose.Schreiben(Schwere.Warnung, "kommando", "befehl.ende", "winget beendet", null, vorgang, 1200, "exit 5",
                new Dictionary<string, object?> { ["befehl"] = id + version, ["datei"] = "winget.exe", ["exitCode"] = 5, ["abgelaufen"] = false, ["ausgabe"] = "Banner\nInstaller fehlgeschlagen" });
            vorgang.Beenden("Fehlgeschlagen", "winget endete mit Code 5 bei " + version + ".", Schwere.Fehler);
        }
        Scheitern("1.2.3");
        Scheitern("1.2.4");   // the same problem, another number

        var voll = Assert.Single(Zeilen(o => (string?)o["programm"] == id));
        Assert.Equal("winget.exe upgrade --id X", (string?)voll["befehl"]);
        Assert.Equal(5, (int?)voll["exitCode"]);
        Assert.Contains("Installer fehlgeschlagen", (string?)voll["auszug"]);
        var alle = Zeilen(o => (string?)o["schluessel"] == (string?)voll["schluessel"]);
        Assert.Equal(2, alle.Count);
        Assert.True((bool?)alle[1]["wiederholt"]);
    }

    [Fact]
    public void Das_Protokoll_waechst_nicht_ohne_Grenze_und_behaelt_das_Neueste()
    {
        var datei = Path.Combine(Protokollierung.Ordner, "kuerzen-" + Guid.NewGuid().ToString("N") + ".jsonl");
        File.WriteAllLines(datei, Enumerable.Range(1, 100).Select(i => "{\"n\":" + i + "}"));
        Problemprotokoll.Kuerzen(datei, hoechstens: 100);
        var zeilen = File.ReadAllLines(datei);
        Assert.Equal(50, zeilen.Length);
        Assert.Equal("{\"n\":100}", zeilen[^1]);
        Problemprotokoll.Kuerzen(datei, hoechstens: 10_000);   // below the bound nothing happens
        Assert.Equal(50, File.ReadAllLines(datei).Length);
    }
}
