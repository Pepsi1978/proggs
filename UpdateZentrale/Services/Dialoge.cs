using System.Windows;

namespace UpdateZentrale.Services;

/// <summary>
/// Thin wrapper so view models can ask a yes/no question without referencing a window. Marshals
/// onto the UI thread because update runs happen on background tasks.
/// </summary>
public static class Dialoge
{
    /// <summary>Open windows, innermost last (UI thread only). The Jarvis remote control reports them as "waits for approval on the PC".</summary>
    private static readonly List<string> OffeneTitel = new();

    /// <summary>Title of the window open right now; with nested windows the innermost one.</summary>
    public static string? OffenerTitel => OffeneTitel.Count == 0 ? null : OffeneTitel[^1];

    private static T Zeigen<T>(string titel, Func<T> zeigen)
    {
        OffeneTitel.Add(titel);
        Fernsteuerung.Instanz.SofortMelden();
        try
        {
            return zeigen();
        }
        finally
        {
            OffeneTitel.RemoveAt(OffeneTitel.Count - 1);
            Fernsteuerung.Instanz.SofortMelden();
        }
    }

    /// <summary>Like the yes/no windows of the update scripts and the Mac center: no answer within four minutes is "Nein".</summary>
    internal static readonly TimeSpan FrageFrist = TimeSpan.FromMinutes(4);
    private static readonly TimeSpan HinweisFrist = TimeSpan.FromMinutes(10);

    public static bool Fragen(string text, string titel)
        => Application.Current?.Dispatcher.Invoke(() => Zeigen(titel, () => Oeffnen(text, titel, frage: true, FrageFrist))) ?? false;

    public static void Hinweis(string text, string titel = "UpdateZentrale")
        => Application.Current?.Dispatcher.Invoke(() => Zeigen(titel, () => Oeffnen(text, titel, frage: false, HinweisFrist)));

    private static bool Oeffnen(string text, string titel, bool frage, TimeSpan frist)
    {
        var fenster = new FrageFenster(text, titel, frage, frist);
        fenster.SourceInitialized += (_, _) => Titelleiste.Anpassen(fenster);
        // Only a window that is on screen can own another one; otherwise centered on the screen and on top.
        if (Application.Current?.MainWindow is { IsVisible: true, WindowState: not WindowState.Minimized } besitzer)
        {
            fenster.Owner = besitzer;
            fenster.WindowStartupLocation = WindowStartupLocation.CenterOwner;
        }
        else
        {
            fenster.Topmost = true;
        }
        var uhr = System.Diagnostics.Stopwatch.StartNew();
        var antwort = fenster.ShowDialog() == true;
        if (frage && !fenster.OhneAntwort)
            Diagnose.Ereignis(Schwere.Info, "dialog", "dialog.antwort", titel + " → " + (antwort ? "Ja" : "Nein"), null,
                              new Dictionary<string, object?> { ["sekunden"] = Math.Round(uhr.Elapsed.TotalSeconds, 1) });
        if (fenster.OhneAntwort)
            Diagnose.Ereignis(Schwere.Warnung, "dialog", "dialog.ohne-antwort", "Keine Antwort in " + (int)frist.TotalSeconds + " s: " + titel);
        return antwort;
    }
}
