using System.Diagnostics;
using System.IO;
using UpdateZentrale.Models;
using UpdateZentrale.Providers;
using UpdateZentrale.Services;
using Xunit;

namespace UpdateZentrale.Tests;

/// <summary>The self-update helper and what the card makes of a failed swap (27.12.2026).</summary>
public sealed class SelbstupdateTests : IDisposable
{
    private readonly string _wurzel = Directory.CreateDirectory(Path.Combine(Path.GetTempPath(), "uz-selbst-" + Guid.NewGuid().ToString("N"))).FullName;

    public void Dispose() => TestOrdner.Loeschen(_wurzel);

    private static string ProjektOrdner()
    {
        var ordner = new DirectoryInfo(AppContext.BaseDirectory);
        while (ordner is not null && !File.Exists(Path.Combine(ordner.FullName, "UpdateZentrale.csproj"))) ordner = ordner.Parent;
        return ordner!.FullName;
    }

    /// <summary>Runs the real helper on two throwaway folders; the process name is a stranger's, so the running app is never touched.</summary>
    private (int Code, string Log) Helfer()
    {
        var log = Path.Combine(_wurzel, "selbstupdate.log");
        // "Starts" a harmless system tool in place of the app.
        var exe = Path.Combine(_wurzel, "ziel", "app.exe");
        using var p = Process.Start(new ProcessStartInfo("pwsh.exe")
        {
            UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            ArgumentList =
            {
                "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", Path.Combine(ProjektOrdner(), "werkzeuge", "selbstupdate-helfer.ps1"),
                "-Zwischen", Path.Combine(_wurzel, "neu"), "-Ziel", Path.Combine(_wurzel, "ziel"), "-Exe", exe, "-Log", log,
                "-Prozess", "uz-test-" + Guid.NewGuid().ToString("N")[..8], "-Versuche", "1", "-QuellCommit", new string('a', 40)
            }
        })!;
        p.StandardOutput.ReadToEndAsync();
        p.StandardError.ReadToEndAsync();
        Assert.True(p.WaitForExit(50_000));
        return (p.ExitCode, File.ReadAllText(log));
    }

    private string Datei(string ordner, string name, string inhalt)
    {
        var pfad = Path.Combine(_wurzel, ordner, name);
        Directory.CreateDirectory(Path.GetDirectoryName(pfad)!);
        File.WriteAllText(pfad, inhalt);
        return pfad;
    }

    private static string Werkzeug => Path.Combine(Environment.SystemDirectory, "where.exe");

    [Fact]
    public void Scheitert_das_Kopieren_an_einer_gesperrten_dll_kommt_die_ganze_alte_Fassung_zurueck()
    {
        var dll = Datei("ziel", "app.dll", "ALT");
        var daten = Datei("ziel", "a-daten.json", "ALT");
        File.Copy(Werkzeug, Path.Combine(_wurzel, "ziel", "app.exe"));
        Datei("neu", "app.dll", "NEUE FASSUNG");
        Datei("neu", "a-daten.json", "NEUE FASSUNG");
        File.Copy(Werkzeug, Path.Combine(_wurzel, "neu", "app.exe"));

        int code;
        string log;
        using (new FileStream(dll, FileMode.Open, FileAccess.Read, FileShare.Read))   // a virus scanner: readable, not replaceable
            (code, log) = Helfer();

        Assert.Equal(1, code);
        Assert.Equal("ALT", File.ReadAllText(dll));
        Assert.Equal("ALT", File.ReadAllText(daten));   // was already replaced when the dll failed
        Assert.Contains("vollstaendig zurueck", log);
        Assert.NotNull(Selbstupdate.HelferFehler(Path.Combine(_wurzel, "selbstupdate.log"), DateTime.Now.AddMinutes(-5)));
        Assert.Null(Selbstupdate.HelferFehler(Path.Combine(_wurzel, "selbstupdate.log"), DateTime.Now.AddMinutes(5)));
    }

    [Fact]
    public void Der_gelungene_Tausch_raeumt_auf_und_merkt_den_Commit()
    {
        Datei("ziel", "app.dll", "ALT");
        File.Copy(Werkzeug, Path.Combine(_wurzel, "ziel", "app.exe"));
        Datei("neu", "app.dll", "NEUE FASSUNG");
        File.Copy(Werkzeug, Path.Combine(_wurzel, "neu", "app.exe"));
        var (code, _) = Helfer();
        Assert.Equal(0, code);
        Assert.Equal("NEUE FASSUNG", File.ReadAllText(Path.Combine(_wurzel, "ziel", "app.dll")));
        Assert.Equal(new string('a', 40), File.ReadAllText(Path.Combine(_wurzel, "ziel", "quelle-commit.txt")));
        Assert.False(Directory.Exists(Path.Combine(_wurzel, "ziel.alt")) || Directory.Exists(Path.Combine(_wurzel, "neu")));
        Assert.Null(Selbstupdate.HelferFehler(Path.Combine(_wurzel, "selbstupdate.log"), DateTime.Now.AddMinutes(-5)));
    }

    [Fact]
    public void Neue_exe_mit_alter_dll_gilt_als_alte_Fassung()
    {
        var exe = Path.Combine(_wurzel, "App.exe");
        File.Copy(Werkzeug, exe);   // 10.0.…
        var nurExe = RepoSkriptAktualisierer.GebauteVersion(exe);
        File.Copy(typeof(FactAttribute).Assembly.Location, Path.Combine(_wurzel, "App.dll"));   // 2.9.…
        var gemischt = RepoSkriptAktualisierer.GebauteVersion(exe);
        Assert.StartsWith("10.", nurExe);
        Assert.StartsWith("2.", gemischt);
    }

    [Fact]
    public void Konflikte_zaehlen_nur_im_eigenen_Ordner()
        => Assert.Equal(new[] { "OpenLauncher/models.json" },
            RepoSkriptAktualisierer.KonflikteImOrdner(new[] { "OpenLauncher/models.json", "OpenLauncherMac/x.swift", "README.md" }, "OpenLauncher"));

    [Fact]
    public void Ein_vor_HEAD_gebauter_Stand_zeigt_keinen_Rueckschritt_an()
    {
        var karte = RepoSkriptAktualisierer.Einordnen("1.3.178.0", "1.3.164", 0, false, true);
        Assert.Equal(UpdateZustand.Aktuell, karte.Zustand);
        Assert.Equal("1.3.178.0", karte.VerfuegbareVersion);
    }
}
