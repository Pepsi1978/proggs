using System.IO;
using System.Text.Json;

namespace UpdateZentrale.Services;

public sealed class ProgrammEinstellung
{
    public bool AlsAdministrator { get; set; }
    public bool Ausgeblendet { get; set; }

    /// <summary>
    /// The Run entry that was replaced by a scheduled task. Kept so switching the elevated
    /// autostart off can put the original entry back exactly as it was.
    /// </summary>
    public string? GesicherterRunName { get; set; }

    public string? GesicherterRunWert { get; set; }

    /// <summary>
    /// Bis hierher wurden Fehlermeldungen weggeklickt. Das rote Band einer Karte bleibt so lange
    /// stehen, bis es quittiert wird -- und ein spaeterer Fehler taucht wieder auf, weil sein
    /// Zeitstempel jenseits dieser Marke liegt. Das Protokoll bleibt davon unberuehrt: quittiert
    /// wird nur die Anzeige, nichts wird geloescht.
    /// </summary>
    public DateTime? FehlerQuittiertBis { get; set; }

    /// <summary>
    /// Wann zuletzt ein Fehler dieses Programms automatisch an Claude Code ging -- die Sperrfrist
    /// uebersteht so Neustarts. Schon vor dem Start gesetzt; scheitert er sicher, wird es zurueckgenommen.
    /// </summary>
    public DateTime? AutomatischUebergebenAm { get; set; }

    /// <summary>
    /// When a CHECK failure of this program last went to Claude Code automatically -- its own
    /// lock, separate from the update failures.
    /// </summary>
    public DateTime? PruefFehlerUebergebenAm { get; set; }

    /// <summary>
    /// Wann das anstehende Update per Knopf an eine CLI-Sitzung ging. Solange das frisch ist, bietet die
    /// Karte es nicht erneut an und der Sammellauf laesst es aus; eine Pruefung mit "aktuell" loescht es.
    /// </summary>
    public DateTime? UpdateUebergebenAm { get; set; }
}

public sealed class SammelFortsetzung
{
    public string SammelId { get; set; } = "";
    public DateTime Zeit { get; set; }
    public List<string> ProgrammIds { get; set; } = new();

    /// <summary>Steps of the original plan already done -- positions continue from there.</summary>
    public int Versatz { get; set; }

    public int PlanGroesse { get; set; }

    /// <summary>
    /// The run came from the CLI-critical button: the user already confirmed it, so the continuation does not
    /// ask again. Since the cautious classification (1.3.134) the self-update is CLI-critical too.
    /// </summary>
    public bool CliBestaetigt { get; set; }
}

/// <summary>
/// User state lives outside the repo (%LOCALAPPDATA%\UpdateZentrale\settings.json) so the catalog
/// stays a clean, committable file even after toggling things in the UI.
/// </summary>
public sealed class Einstellungen
{
    private static readonly JsonSerializerOptions Optionen = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true
    };

    public Dictionary<string, ProgrammEinstellung> Programme { get; set; } = new();

    /// <summary>Light mode; dark stays the default because the app is usually opened briefly.</summary>
    public bool HellModus { get; set; }

    /// <summary>
    /// Remembers that the "always run elevated" flag was applied once, so switching it off stays
    /// switched off instead of being re-applied on the next start.
    /// </summary>
    public bool AdminStartGesetzt { get; set; }

    /// <summary>Check hidden at Windows logon; on unless switched off in the footer.</summary>
    public bool HintergrundPruefung { get; set; } = true;

    /// <summary>
    /// How and for which exe the logon start was set up ("aufgabe-p4:&lt;exe&gt;", older "aufgabe:&lt;exe&gt;", or "run:&lt;exe&gt;"),
    /// so a moved program folder is noticed and the start is set up again.
    /// </summary>
    public string? HintergrundEingerichtetFuer { get; set; }

    /// <summary>Cards sorted by expected update duration (shortest first) within each group.</summary>
    public bool NachDauerSortieren { get; set; }

    /// <summary>
    /// "Install all" updated the UpdateZentrale first, which closes and restarts the app. The rest
    /// of the batch is kept here and continued by the new instance right after its start check.
    /// </summary>
    public SammelFortsetzung? SammelFortsetzen { get; set; }

    public static Einstellungen Laden()
    {
        try
        {
            if (File.Exists(Pfade.EinstellungsDatei))
            {
                var text = File.ReadAllText(Pfade.EinstellungsDatei);
                return JsonSerializer.Deserialize<Einstellungen>(text, Optionen) ?? new Einstellungen();
            }
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "einstellungen", Schwere.Warnung);
            // A corrupt settings file must never block the app; defaults are always usable.
        }
        return new Einstellungen();
    }

    public void Speichern()
    {
        try
        {
            // Swapped in, never overwritten in place: a broken file would make the next start fall back to defaults, and the
            // saved autostart entries would be lost with it.
            Dateien.Austauschen(Pfade.EinstellungsDatei, JsonSerializer.Serialize(this, Optionen));
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "einstellungen", Schwere.Warnung);
        }
    }

    public ProgrammEinstellung Fuer(string id)
    {
        if (!Programme.TryGetValue(id, out var wert))
        {
            wert = new ProgrammEinstellung();
            Programme[id] = wert;
        }
        return wert;
    }
}
