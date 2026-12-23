using System.Diagnostics;
using System.Text.RegularExpressions;
using System.Windows.Media.Imaging;

namespace JarvisWindows;

/// <summary>Ein Projekt des CAD Skills auf diesem Rechner (Ordner unter ~/3D-Druck mit modell.mjs).</summary>
public sealed record CadProjekt(string Ordner, string Name, string Material, DateTime Geaendert, string DruckerId = "")
{
    /// <summary>Gelesene Vorschaubilder je Datei und Stand: Die Übersicht zeichnet sich oft neu, ein Bild zu lesen dauert (nur Oberflächenfaden).</summary>
    private static readonly Dictionary<string, (DateTime Stand, BitmapSource Bild)> bilder = new();

    /// <summary>Schräge Ansicht aus vorschau.png (links oben in den acht Ansichten); null ohne Vorschau.</summary>
    public BitmapSource? Bild(int hoehe)
    {
        try
        {
            var datei = Path.Combine(Ordner, "vorschau.png");
            if (!File.Exists(datei)) return null;
            var stand = File.GetLastWriteTimeUtc(datei);
            if (bilder.TryGetValue(datei, out var gemerkt) && gemerkt.Stand == stand) return gemerkt.Bild;
            var ganz = new BitmapImage();
            ganz.BeginInit();
            ganz.CacheOption = BitmapCacheOption.OnLoad;
            ganz.CreateOptions = BitmapCreateOptions.IgnoreImageCache;
            ganz.UriSource = new Uri(datei);
            // Acht Ansichten (vier nebeneinander) ab CAD Skill 2.0, davor vier (zwei nebeneinander).
            ganz.DecodePixelHeight = hoehe * 2;
            ganz.EndInit();
            var spalten = ganz.PixelWidth > ganz.PixelHeight * 1.7 ? 4 : 2;
            var teil = new CroppedBitmap(ganz, new System.Windows.Int32Rect(0, 0, ganz.PixelWidth / spalten, ganz.PixelHeight / 2));
            teil.Freeze();
            bilder[datei] = (stand, teil);
            return teil;
        }
        catch { return null; }
    }
}

/// <summary>
/// Projekte, die der CAD Skill im CLI auf diesem Rechner angelegt hat, und der Start ihrer Maß-Seite (seite.mjs). Die Seite rechnet, gleicht mit
/// dem Drucker-Skill im Handy ab und übergibt an PrusaSlicer; Jarvis öffnet sie nur.
/// </summary>
public static class CadProjekte
{
    private static string Heim => Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
    private static string Wurzel => Environment.GetEnvironmentVariable("CAD_SKILL_PROJEKTE") is { Length: > 0 } w ? w : Path.Combine(Heim, "3D-Druck");

    /// <summary>Ein Skript des CAD Skills auf diesem Rechner; null, wenn er fehlt.</summary>
    public static string? Skript(string name) => new[]
    {
        Path.Combine(Heim, "proggs", "OpenLauncher", "Profiles", "ClaudeCode", "standard", "skills", "cad-skill", "scripts", name),
        Path.Combine(Heim, ".claude", "skills", "cad-skill", "scripts", name),
        Path.Combine(Heim, ".agents", "skills", "cad-skill", "scripts", name),
    }.FirstOrDefault(File.Exists);

    /// <summary>Alle Projekte, das zuletzt geänderte zuerst.</summary>
    public static List<CadProjekt> Alle()
    {
        try
        {
            if (!Directory.Exists(Wurzel)) return new();
            return Directory.GetDirectories(Wurzel).Where(o => File.Exists(Path.Combine(o, "modell.mjs"))).Select(Lesen).OrderByDescending(p => p.Geaendert).ToList();
        }
        catch { return new(); }
    }

    private static CadProjekt Lesen(string ordner)
    {
        string name = Path.GetFileName(ordner), material = "", id = "";
        var zeit = new[] { "modell.mjs", "auftrag.json", "werte.json" }.Select(n => Path.Combine(ordner, n)).Where(File.Exists).Max(File.GetLastWriteTime);
        try
        {
            var m = Regex.Match(File.ReadAllText(Path.Combine(ordner, "modell.mjs")), "export const name = \"((?:[^\"\\\\]|\\\\.)*)\"");
            if (m.Success) name = m.Groups[1].Value.Replace("\\\"", "\"");
        }
        catch { }
        try
        {
            var auftrag = Path.Combine(ordner, "auftrag.json");
            if (File.Exists(auftrag)) using (var d = System.Text.Json.JsonDocument.Parse(File.ReadAllText(auftrag)))
            {
                if (d.RootElement.TryGetProperty("drucker_id", out var i) && i.ValueKind == System.Text.Json.JsonValueKind.String) id = i.GetString()!.Trim();
                if (d.RootElement.TryGetProperty("material", out var w) && w.ValueKind == System.Text.Json.JsonValueKind.String) material = w.GetString()!.Split('@')[0].Trim();
            }
        }
        catch { }
        return new CadProjekt(ordner, name, material, zeit, id);
    }

    /// <summary>Startet die Maß-Seite und öffnet sie im Browser. Liefert null bei Erfolg, sonst den Grund für Frank.</summary>
    public static async Task<string?> SeiteOeffnen(CadProjekt p)
    {
        if (Skript("seite.mjs") is not { } skript) return "Der CAD Skill liegt nicht auf diesem Rechner (cad-skill/scripts/seite.mjs fehlt).";
        try
        {
            // Ausgabe nicht umleiten: Der Helfer läuft nach dem Aufruf weiter und hielte die Leitung sonst offen.
            var psi = new ProcessStartInfo("node") { UseShellExecute = false, CreateNoWindow = true, WorkingDirectory = p.Ordner };
            psi.ArgumentList.Add(skript);
            psi.ArgumentList.Add(p.Ordner);
            // Jarvis kennt die Adresse selbst; der CAD Skill sucht sie sonst in den CLI-Konfigurationen, und dort steht sie nicht auf jedem Rechner.
            if (Einstellungen.Shared.Zugang.Relay.Trim() is { Length: > 0 } adresse) psi.Environment["CAD_SKILL_JARVIS_URL"] = adresse;
            using var lauf = Process.Start(psi);
            if (lauf == null) return "Node ließ sich nicht starten.";
            // Der Aufruf wartet auch auf den ersten Abgleich mit dem Handy; der Browser öffnet sich danach. Die Frist liegt über den eigenen
            // Zeitlimits von seite.mjs (Teil anlegen 60 s, Abgleich 120 s, Start 8 s): Sonst meldete Jarvis „antwortet nicht“, kurz bevor sie aufgeht.
            using var frist = new CancellationTokenSource(TimeSpan.FromMinutes(3.5));
            try { await lauf.WaitForExitAsync(frist.Token); }
            catch (OperationCanceledException) { return "Die Maß-Seite antwortet nicht. Bitte den CAD Skill im CLI bitten, sie zu starten."; }
            return lauf.ExitCode == 0 ? null : $"Die Maß-Seite von „{p.Name}“ ließ sich nicht starten (modell.mjs fehlerhaft?). Bitte den CAD Skill im CLI bitten, das Projekt zu prüfen.";
        }
        catch (System.ComponentModel.Win32Exception) { return "Node ist auf diesem Rechner nicht installiert (oder nicht im Pfad)."; }
    }
}
