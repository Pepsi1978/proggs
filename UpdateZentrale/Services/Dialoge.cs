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

    public static bool Fragen(string text, string titel)
    {
        var app = Application.Current;
        if (app is null) return false;

        return app.Dispatcher.Invoke(() => Zeigen(titel, () => MessageBox.Show(
            app.MainWindow,
            text,
            titel,
            MessageBoxButton.YesNo,
            MessageBoxImage.Question,
            MessageBoxResult.No)) == MessageBoxResult.Yes);
    }

    public static void Hinweis(string text, string titel = "UpdateZentrale")
    {
        var app = Application.Current;
        app?.Dispatcher.Invoke(() => Zeigen(titel, () => MessageBox.Show(app.MainWindow, text, titel,
            MessageBoxButton.OK, MessageBoxImage.Information)));
    }
}
