using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;
using UpdateZentrale.Services;
using UpdateZentrale.ViewModels;

namespace UpdateZentrale;

public partial class HauptFenster : Window
{

    public HauptFenster()
    {
        InitializeComponent();

        SourceInitialized += (_, _) =>
        {
            // Erst die Normalgröße passend setzen (gilt beim Wiederherstellen), dann maximiert starten:
            // Die UpdateZentrale nimmt beim Start immer den ganzen Bildschirm ein.
            AnBildschirmAnpassen();
            WindowState = WindowState.Maximized;
            TitelleisteAnpassen();
        };
        Darstellung.Gewechselt += (_, _) => TitelleisteAnpassen();

        // The first check is started by App.OnStartup, not by Loaded: at Windows logon it runs
        // while this window is not shown at all.
    }

    private bool _fragtBeenden;

    /// <summary>
    /// Closing the window ends the app and with it the output pipes of a running installer: winget, npm and
    /// the build scripts then stop halfway. So a running update asks first; no answer keeps the window open.
    /// </summary>
    protected override void OnClosing(System.ComponentModel.CancelEventArgs e)
    {
        base.OnClosing(e);
        if (e.Cancel || Selbstupdate.EndetVonSelbst || DataContext is not HauptViewModel { LaufendesUpdate: { } update }) return;
        e.Cancel = true;
        if (_fragtBeenden) return;   // a second close request while the question is open
        _fragtBeenden = true;
        try
        {
            e.Cancel = !Dialoge.Fragen("Gerade läuft: " + update + ".\n\nBeim Beenden bricht das Update mittendrin ab, das Programm kann danach unvollständig sein."
                                       + "\n\nTrotzdem beenden?", "Update läuft noch");
        }
        finally
        {
            _fragtBeenden = false;
        }
    }

    /// <summary>
    /// Die Wunschgröße aus der XAML passt auf einen großen Bildschirm, nicht auf jeden. Auf einem
    /// Laptop mit 1440x852 nutzbarer Fläche (2880x1800 bei 200% Skalierung) ist das Fenster höher
    /// als der Platz: WPF zentriert dann auf einen negativen oberen Rand, und die Kopfzeile steht
    /// über dem oberen Bildschirmrand -- unerreichbar. Deshalb wird die Größe auf die Arbeitsfläche
    /// gedeckelt und das Fenster darin selbst zentriert. Auf einem großen Bildschirm greift der
    /// Deckel nicht und es bleibt bei der Wunschgröße.
    /// </summary>
    private void AnBildschirmAnpassen()
    {
        // Der Bildschirm, auf dem das Fenster tatsächlich erscheint -- SystemParameters.WorkArea
        // kennt nur den Hauptbildschirm und hätte auf einem zweiten Monitor falsch gedeckelt.
        var flaeche = ArbeitsflaecheDesMonitors() ?? SystemParameters.WorkArea;
        if (flaeche.Width <= 0 || flaeche.Height <= 0) return;

        // Schicht gegen den schwarzen Rand: Ein gesetztes MaxWidth/MaxHeight gibt WPF als größte
        // Fenstergröße an Windows weiter, maximiert bleibt dann ein schwarzer Streifen rechts und
        // unten. Hier ausdrücklich aufgehoben, damit auch ein späterer Style es nicht einschleppt.
        MaxWidth = double.PositiveInfinity;
        MaxHeight = double.PositiveInfinity;

        // Etwas Luft zum Rand: ein randloses Fenster wirkt wie ein halb misslungenes Maximieren.
        var hoechstBreite = flaeche.Width * 0.96;
        var hoechstHoehe = flaeche.Height * 0.96;

        // Die Mindestgröße zuerst, sonst hält WPF ein zu großes MinHeight gegen den Deckel.
        MinWidth = Math.Min(MinWidth, hoechstBreite);
        MinHeight = Math.Min(MinHeight, hoechstHoehe);
        // Bewusst KEIN MaxWidth/MaxHeight: WPF reicht sie als größte Fenstergröße an Windows
        // weiter. Maximiert ist das Fenster aber um den Rahmen größer als die Arbeitsfläche, und
        // auf einem zweiten, größeren Bildschirm deutlich größer als die Fläche des Hauptbildschirms
        // -- der Rest blieb als schwarzer Streifen rechts und unten stehen.

        Width = Math.Min(Width, hoechstBreite);
        Height = Math.Min(Height, hoechstHoehe);

        Left = flaeche.Left + (flaeche.Width - Width) / 2;
        Top = flaeche.Top + (flaeche.Height - Height) / 2;
    }

    /// <summary>
    /// Zweite Schicht: Wer auch immer später eine Obergrenze setzt (Style, Code, Bindung) --
    /// beim Maximieren wird sie aufgehoben, bevor Windows die Größe übernimmt.
    /// </summary>
    protected override void OnStateChanged(EventArgs e)
    {
        if (WindowState == WindowState.Maximized
            && (!double.IsPositiveInfinity(MaxWidth) || !double.IsPositiveInfinity(MaxHeight)))
        {
            MaxWidth = double.PositiveInfinity;
            MaxHeight = double.PositiveInfinity;
        }
        base.OnStateChanged(e);
    }

    /// <summary>Arbeitsfläche des Monitors unter dem Fenster, in geräteunabhängigen Einheiten.</summary>
    private Rect? ArbeitsflaecheDesMonitors()
    {
        try
        {
            var griff = new WindowInteropHelper(this).Handle;
            if (griff == IntPtr.Zero) return null;

            var monitor = MonitorFromWindow(griff, MonitorDefaultToNearest);
            var info = new MonitorInfo { Groesse = Marshal.SizeOf<MonitorInfo>() };
            if (monitor == IntPtr.Zero || !GetMonitorInfo(monitor, ref info)) return null;

            // Physische Pixel -> DIPs mit genau der Transformation, mit der WPF Left/Top/Width/
            // Height dieses Fensters auslegt. Eine pauschale Division durch die Fenster-DPI
            // verschiebt bei gemischten DPI-Werten die absoluten Koordinaten.
            if (HwndSource.FromHwnd(griff)?.CompositionTarget is not { } ziel) return null;
            var a = info.Arbeit;
            return Rect.Transform(new Rect(a.Links, a.Oben, a.Rechts - a.Links, a.Unten - a.Oben),
                ziel.TransformFromDevice);
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "fenster", Schwere.Debug);
            return null;   // Fällt auf die Fläche des Hauptbildschirms zurück.
        }
    }

    private const uint MonitorDefaultToNearest = 2;

    [StructLayout(LayoutKind.Sequential)]
    private struct Rechteck { public int Links, Oben, Rechts, Unten; }

    [StructLayout(LayoutKind.Sequential)]
    private struct MonitorInfo { public int Groesse; public Rechteck Monitor; public Rechteck Arbeit; public int Flags; }

    [DllImport("user32.dll")]
    private static extern IntPtr MonitorFromWindow(IntPtr fenster, uint flags);

    [DllImport("user32.dll")]
    private static extern bool GetMonitorInfo(IntPtr monitor, ref MonitorInfo info);

    private void TitelleisteAnpassen() => Titelleiste.Anpassen(this);
}
