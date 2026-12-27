using System.Globalization;
using System.IO;
namespace UpdateZentrale.Services;

/// <summary>
/// The app's part of its own update. update-zentrale.ps1 gets this process's id (-AppPid); its
/// helper waits for exactly this process to end, then copies the new build in and starts it. So
/// the app ends ITSELF -- but only once everything of the run is written: the report and history,
/// the card's state, and in a batch the restart line of sammellaeufe.jsonl. A fixed pause in the
/// helper (20 s, silent) made the update look dead; a marker file could go stale.
/// </summary>
public static class Selbstupdate
{
    /// <summary>The argument that tells the script who started it.</summary>
    public static string PidArgument => " -AppPid " + Environment.ProcessId;

    /// <summary>The app ends on purpose (self-update, Windows shutting down): closing then asks nothing.</summary>
    public static bool EndetVonSelbst { get; set; }

    /// <summary>
    /// Ends the app after a short moment, so queued UI updates and log lines still run. The helper
    /// sees the process go and takes over.
    /// </summary>
    public static async Task AppBeendenAsync()
    {
        Diagnose.Ereignis(Schwere.Info, "selbstupdate", "selbstupdate.beenden", "Selbst-Update: die App beendet sich für den Helfer.");
        EndetVonSelbst = true;
        await Task.Delay(TimeSpan.FromMilliseconds(500));
        System.Windows.Application.Current?.Dispatcher.Invoke(() => System.Windows.Application.Current.Shutdown());
    }

    /// <summary>
    /// Why the helper could not swap in the new build after <paramref name="seit"/>; null when it did, or has not run. Read
    /// from its log: without this the self-update stayed "pending" for seven days, and the button with it.
    /// </summary>
    internal static string? HelferFehler(string logDatei, DateTime seit)
    {
        if (!File.Exists(logDatei)) return null;
        string? fehler = null;
        try
        {
            foreach (var zeile in Protokollierung.LiesAlleZeilen(logDatei))
            {
                if (zeile.Length < 21 || !DateTime.TryParseExact(zeile[..19], "dd.MM.yyyy HH:mm:ss", CultureInfo.InvariantCulture, DateTimeStyles.None, out var zeit)
                    || zeit < seit.AddSeconds(-1)) continue;
                var text = zeile[19..].Trim();
                if (text.StartsWith("FEHLER:", StringComparison.Ordinal)) fehler = text["FEHLER:".Length..].Trim();
                else if (text.StartsWith("Neue Fassung gestartet", StringComparison.Ordinal)) fehler = null;
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            Diagnose.Gefangen(ex, "selbstupdate", Schwere.Info);
        }
        return fehler;
    }

    internal static string LogDatei => Path.Combine(Protokollierung.Ordner, "selbstupdate.log");
}
