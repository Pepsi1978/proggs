using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;

namespace UpdateZentrale.Services;

/// <summary>
/// The app's yes/no and notice window. A MessageBox has no time limit: a question nobody answers (a batch started from
/// Jarvis, nobody at the PC) held the batch and the app-wide lock without end. Without an answer this one counts as "Nein",
/// like the windows of the update scripts and the Mac center. "Nein" is preselected; Enter and Esc both choose it.
/// </summary>
internal sealed class FrageFenster : Window
{
    private readonly DateTime _ende;
    private readonly TextBlock _countdown = new() { FontSize = 12, VerticalAlignment = VerticalAlignment.Center };
    private readonly DispatcherTimer _takt = new() { Interval = TimeSpan.FromMilliseconds(250) };
    private readonly bool _frage;

    /// <summary>True when the window closed itself because nobody answered.</summary>
    public bool OhneAntwort { get; private set; }

    public FrageFenster(string text, string titel, bool frage, TimeSpan frist)
    {
        _frage = frage;
        _ende = DateTime.UtcNow + frist;
        Title = titel;
        Width = 580;
        SizeToContent = SizeToContent.Height;
        MaxHeight = SystemParameters.WorkArea.Height * 0.9;
        ResizeMode = ResizeMode.NoResize;
        ShowInTaskbar = false;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        SetResourceReference(BackgroundProperty, "PinselFlaeche");

        var inhalt = new TextBlock { Text = text, TextWrapping = TextWrapping.Wrap, FontSize = 14, LineHeight = 21 };
        inhalt.SetResourceReference(TextBlock.ForegroundProperty, "PinselText");
        _countdown.SetResourceReference(TextBlock.ForegroundProperty, "PinselTextLeise");

        var knoepfe = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };
        var nein = Knopf(frage ? "Nein" : "OK", "SchalterZweit", false);
        nein.IsDefault = true;
        nein.IsCancel = true;
        if (frage) knoepfe.Children.Add(Knopf("Ja", "SchalterZweit", true));
        knoepfe.Children.Add(nein);

        var fuss = new DockPanel { Margin = new Thickness(0, 20, 0, 0) };
        DockPanel.SetDock(knoepfe, Dock.Right);
        fuss.Children.Add(knoepfe);
        fuss.Children.Add(_countdown);

        var alles = new DockPanel { Margin = new Thickness(24, 22, 24, 20) };
        DockPanel.SetDock(fuss, Dock.Bottom);
        alles.Children.Add(fuss);
        alles.Children.Add(new ScrollViewer { Content = inhalt, VerticalScrollBarVisibility = ScrollBarVisibility.Auto });
        Content = alles;

        _takt.Tick += (_, _) => Takt();
        Loaded += (_, _) => { Takt(); _takt.Start(); nein.Focus(); Activate(); };
        Closed += (_, _) => _takt.Stop();
    }

    private Button Knopf(string text, string stil, bool antwort)
    {
        var knopf = new Button { Content = text, MinWidth = 96, Margin = new Thickness(10, 0, 0, 0) };
        knopf.SetResourceReference(StyleProperty, stil);
        knopf.Click += (_, _) => DialogResult = antwort;
        return knopf;
    }

    private void Takt()
    {
        var rest = _ende - DateTime.UtcNow;
        if (rest <= TimeSpan.Zero)
        {
            _takt.Stop();
            OhneAntwort = true;
            DialogResult = false;
            return;
        }
        var zeit = ((int)rest.TotalMinutes) + ":" + rest.Seconds.ToString("00") + " min";
        _countdown.Text = _frage ? "Ohne Antwort gilt in " + zeit + " „Nein“." : "Schließt sich in " + zeit + " von selbst.";
    }
}
