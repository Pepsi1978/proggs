using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;

namespace UpdateZentrale.Services;

/// <summary>
/// Dark or light caption bar to match the app. Without it a window keeps the light Windows caption above a dark
/// surface -- and the other way round after switching to light mode.
/// </summary>
internal static class Titelleiste
{
    private const int DwmwaImmersiveDarkMode = 20;

    public static void Anpassen(Window fenster)
    {
        try
        {
            var griff = new WindowInteropHelper(fenster).Handle;
            if (griff == IntPtr.Zero) return;

            var dunkel = Darstellung.IstHell ? 0 : 1;
            DwmSetWindowAttribute(griff, DwmwaImmersiveDarkMode, ref dunkel, sizeof(int));
        }
        catch (Exception diagAusnahme)
        {
            Diagnose.Gefangen(diagAusnahme, "fenster", Schwere.Debug);
            // Older Windows builds simply keep the light caption -- never worth an error.
        }
    }

    [DllImport("dwmapi.dll", PreserveSig = true)]
    private static extern int DwmSetWindowAttribute(IntPtr fenster, int attribut, ref int wert, int groesse);
}
