using System.IO;
using System.Text.Json;
using UpdateZentrale.Models;

namespace UpdateZentrale.Services;

/// <summary>Loads programs.json from the repo folder at runtime -- new programs need no rebuild.</summary>
public static class Katalogdienst
{
    private static readonly JsonSerializerOptions Optionen = new()
    {
        PropertyNameCaseInsensitive = true,
        ReadCommentHandling = JsonCommentHandling.Skip,
        AllowTrailingCommas = true
    };

    public static (ProgrammKatalog Katalog, string? Fehler) Laden() => Laden(mitRueckfall: true);

    private static (ProgrammKatalog Katalog, string? Fehler) Laden(bool mitRueckfall)
    {
        try
        {
            var datei = Pfade.KatalogDatei;
            if (!File.Exists(datei) && mitRueckfall)
            {
                // Fall back to the copy next to the exe so a stand-alone run still works.
                datei = Path.Combine(AppContext.BaseDirectory, "programs.json");
            }
            if (!File.Exists(datei))
            {
                return (new ProgrammKatalog(), $"Katalog nicht gefunden: {Pfade.KatalogDatei}");
            }

            var katalog = JsonSerializer.Deserialize<ProgrammKatalog>(File.ReadAllText(datei), Optionen);
            if (katalog is null || katalog.Programme.Count == 0)
            {
                return (new ProgrammKatalog(), $"Katalog ist leer: {datei}");
            }

            // Einträge, die es nur auf manchen Rechnern gibt, verschwinden hier still: derselbe
            // Katalog gilt für alle Geräte, zeigt aber nur, was hier wirklich installiert ist.
            katalog.Programme.RemoveAll(e => e.AusblendenWennFehlt && !e.AufDiesemRechnerVorhanden);

            return (katalog, null);
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "katalog", "programs.json lesen");
            return (new ProgrammKatalog(), $"Katalog konnte nicht gelesen werden: {ex.Message}");
        }
    }

    /// <summary>
    /// The catalog as programs.json holds it NOW, or null (missing, unreadable, half-saved). A repair
    /// session fixes the catalog while the app runs; without this the cards keep the entry of the
    /// app start until a restart (16.12.2026: Git's wait fix committed 06:19, the run at 06:21
    /// still used the old entry and failed the same way).
    /// Only the repo file, never the build-time copy next to the exe: a git pull replaces
    /// programs.json for a moment, and the old copy would undo a fix for the rest of the session.
    /// </summary>
    public static ProgrammKatalog? FrischerKatalog()
    {
        var (katalog, fehler) = Laden(mitRueckfall: false);
        return fehler is null ? katalog : null;
    }
}
