using System.Windows;
using UpdateZentrale.Services;

namespace UpdateZentrale;

public partial class App : Application
{
    protected override void OnStartup(StartupEventArgs e)
    {
        // Registered first: whatever fails from here on is recorded, also during startup.
        AppDomain.CurrentDomain.UnhandledException += (_, args) =>
            Diagnose.UnbehandelteAusnahme("appdomain", args.ExceptionObject as Exception, args.IsTerminating);
        TaskScheduler.UnobservedTaskException += (_, args) =>
        {
            // Same semantics as before (the runtime ignores it), but no longer silently.
            Diagnose.UnbehandelteAusnahme("task", args.Exception, beendetApp: false);
            args.SetObserved();
        };

        // Only one window: two instances would write the same settings and log files, and two
        // update runs could meet on the same installer.
        // e.Args carries the handoff PID when this is the elevated successor of a running instance.
        var hintergrund = e.Args.Any(a => a.Equals(HintergrundSchalter, StringComparison.OrdinalIgnoreCase));
        Hintergrundstart = hintergrund;
        if (!Einzelstart.Beanspruchen(e.Args) && !ZweiterStartUebernimmt(hintergrund))
        {
            Shutdown();
            return;
        }

        Diagnose.AppGestartet();

        // Listening for "show yourself" right after the lock, before the window exists: a start by hand during the
        // first seconds of the hidden logon check is not lost any more (macOS 1.0.79). The request is queued on the
        // dispatcher and runs after OnStartup, when MainWindow is set.
        Einzelstart.ZeigenAbonnieren(() => Dispatcher.BeginInvoke(() =>
        {
            // Never once the hidden check decided to end: the window would flash up and the process exit under it.
            if (!_endet && MainWindow is HauptFenster f) FensterZeigen(f);
        }));
        Exit += (_, args) =>
        {
            Diagnose.AppBeendet(args.ApplicationExitCode);
            Einzelstart.Freigeben();
        };

        // Retention runs in the background; its own failures are recorded inside.
        _ = Task.Run(() =>
        {
            try { Diagnose.Aufraeumen(Protokollierung.Ordner, DateTime.Now); }
            catch (Exception ex) { Diagnose.Ausnahme(ex, "diagnose", "Aufräumen beim Start", Schwere.Warnung); }
        });

        // A crash in a background update task must not take the window with it -- but it is
        // recorded with type, stack and context before the message box appears.
        DispatcherUnhandledException += (_, args) =>
        {
            Diagnose.UnbehandelteAusnahme("ui", args.Exception, beendetApp: false);
            MessageBox.Show(args.Exception.Message, "UpdateZentrale - unerwarteter Fehler",
                MessageBoxButton.OK, MessageBoxImage.Warning);
            args.Handled = true;
        };

        base.OnStartup(e);

        // The window is created here instead of through StartupUri, because the logon start
        // must not show it: it checks hidden and leaves again. A start by hand meanwhile makes
        // it visible -- with the check still running and its progress in the footer.
        var fenster = new HauptFenster();
        MainWindow = fenster;
        if (!hintergrund) FensterZeigen(fenster);

        _ = StartpruefungAsync(fenster, hintergrund);
    }

    public const string HintergrundSchalter = "--hintergrund";

    /// <summary>This process is the hidden check at logon -- noted in the logs, whose times are not those of a start by hand.</summary>
    public static bool Hintergrundstart { get; private set; }

    /// <summary>
    /// Another instance holds the lock. A start by hand asks it to show its window and waits for the confirmation.
    /// Without one the running instance may be the hidden logon check that is just ending (it shuts down without
    /// showing anything) -- then this start waits briefly for the lock and goes on as the only instance.
    /// </summary>
    /// <returns>true when this start continues as the only instance.</returns>
    private static bool ZweiterStartUebernimmt(bool hintergrund)
    {
        Diagnose.Ereignis(Schwere.Info, "app", "app.zweite_instanz",
            "Eine UpdateZentrale läuft bereits – dieser Start zeigt nur ihr Fenster.", daten: Diagnose.Laufzeitinfo());
        if (hintergrund) return false;
        if (!Einzelstart.ZeigenAnfordern(TimeSpan.FromSeconds(3))
            && Einzelstart.Beanspruchen(wartezeit: TimeSpan.FromSeconds(3)))
        {
            Diagnose.Ereignis(Schwere.Info, "app", "app.uebernommen",
                "Die laufende Instanz zeigte kein Fenster und endete – dieser Start übernimmt.");
            return true;
        }
        Einzelstart.VorhandenesFensterZeigen();
        return false;
    }

    private bool _gezeigt;

    /// <summary>Set (UI thread) when the hidden logon check shuts down: a later request to show is not answered.</summary>
    private bool _endet;

    protected override void OnSessionEnding(SessionEndingCancelEventArgs e)
    {
        Selbstupdate.EndetVonSelbst = true;   // a question would only hold up the shutdown
        base.OnSessionEnding(e);
    }

    /// <summary>
    /// True once the window was shown (start by hand, or the hidden logon check made visible). Until then the hidden
    /// logon check must not start anything on its own -- e.g. no Jarvis porting sessions.
    /// </summary>
    public static volatile bool FensterSichtbar;

    private void FensterZeigen(Window fenster)
    {
        _gezeigt = true;
        FensterSichtbar = true;
        fenster.Show();
        if (fenster.WindowState == WindowState.Minimized) fenster.WindowState = WindowState.Maximized;
        fenster.Activate();
        // A window shown from the background does not get the foreground by Activate alone.
        fenster.Topmost = true;
        fenster.Topmost = false;
        Einzelstart.ZeigenBestaetigen();
        // Jarvis: check and install from afar (Services/Fernsteuerung.cs), from the first visible window on.
        if (fenster.DataContext is ViewModels.HauptViewModel modell) Fernsteuerung.Instanz.Starten(modell);
    }

    private async Task StartpruefungAsync(Window fenster, bool hintergrund)
    {
        try
        {
            if (fenster.DataContext is ViewModels.HauptViewModel modell) await modell.ErstePruefungAsync(hintergrund);
        }
        catch (Exception ex)
        {
            Diagnose.Ausnahme(ex, "app", "Anfangsprüfung");
            if (_gezeigt)
                MessageBox.Show(ex.Message, "UpdateZentrale - unerwarteter Fehler", MessageBoxButton.OK, MessageBoxImage.Warning);
        }

        // Nobody asked for the window during the hidden check: the answers are stored, done.
        if (hintergrund && !_gezeigt)
        {
            _endet = true;
            Shutdown();
        }
    }
}
