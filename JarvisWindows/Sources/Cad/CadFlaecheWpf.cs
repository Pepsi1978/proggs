using System.Globalization;
using System.Windows;
using System.Windows.Media;

namespace JarvisWindows;

/// <summary>
/// WPF-Zeichenfläche (Bildschirm) für den ZeichnungMaler, Gegenstück zur CanvasFlaeche am Handy. Koordinaten in geräteunabhängigen
/// Pixeln, y nach unten, Text-y ist die Grundlinie. pixelsPerDip aus VisualTreeHelper.GetDpi(visual).PixelsPerDip.
/// </summary>
public sealed class CadFlaecheWpf : Zeichenflaeche
{
    private static readonly FontFamily Schrift = new("Segoe UI Variable Text, Segoe UI");
    private static readonly Typeface Normal = new(Schrift, FontStyles.Normal, FontWeights.Normal, FontStretches.Normal);
    private static readonly Typeface Fett = new(Schrift, FontStyles.Normal, FontWeights.Bold, FontStretches.Normal);
    private static readonly CultureInfo Kultur = CultureInfo.GetCultureInfo("de-DE");

    private readonly DrawingContext dc;
    private readonly double pixelsPerDip;
    private readonly Dictionary<int, SolidColorBrush> pinsel = new();

    public CadFlaecheWpf(DrawingContext dc, double pixelsPerDip = 1.0)
    {
        this.dc = dc;
        this.pixelsPerDip = pixelsPerDip > 0 ? pixelsPerDip : 1.0;
    }

    /// <summary>ARGB-int (wie am Handy) als WPF-Farbe.</summary>
    public static Color Farbe(int argb) => Color.FromArgb((byte)((argb >> 24) & 0xFF), (byte)((argb >> 16) & 0xFF), (byte)((argb >> 8) & 0xFF), (byte)(argb & 0xFF));

    private SolidColorBrush Pinsel(int argb)
    {
        if (pinsel.TryGetValue(argb, out var p)) return p;
        p = new SolidColorBrush(Farbe(argb));
        p.Freeze();
        pinsel[argb] = p;
        return p;
    }

    private Pen Stift(int farbe, float breite, float[]? strich, bool rund)
    {
        var pen = new Pen(Pinsel(farbe), breite);
        if (rund) { pen.StartLineCap = PenLineCap.Round; pen.EndLineCap = PenLineCap.Round; pen.DashCap = PenLineCap.Round; }
        if (strich != null && strich.Length > 0)
        {
            // WPF rechnet Strichlängen in Vielfachen der Stiftbreite, das Handy in Pixeln.
            var b = breite > 0 ? breite : 1f;
            pen.DashStyle = new DashStyle(strich.Select(s => (double)s / b), 0);
        }
        pen.Freeze();
        return pen;
    }

    public void Linie(float x1, float y1, float x2, float y2, int farbe, float breite, float[]? strich = null) =>
        dc.DrawLine(Stift(farbe, breite, strich, true), new Point(x1, y1), new Point(x2, y2));

    public void Kreis(float cx, float cy, float r, int farbe, float breite, float[]? strich = null) =>
        dc.DrawEllipse(null, Stift(farbe, breite, strich, false), new Point(cx, cy), r, r);

    public void Schraffur(IReadOnlyList<(float X, float Y)> punkte, int farbe, float abstand)
    {
        if (punkte.Count < 3) return;
        var pfad = new StreamGeometry();
        using (var g = pfad.Open())
        {
            g.BeginFigure(new Point(punkte[0].X, punkte[0].Y), true, true);
            g.PolyLineTo(punkte.Skip(1).Select(p => new Point(p.X, p.Y)).ToList(), true, false);
        }
        pfad.Freeze();
        dc.PushClip(pfad);
        var minX = punkte.Min(p => p.X); var maxX = punkte.Max(p => p.X);
        var minY = punkte.Min(p => p.Y); var maxY = punkte.Max(p => p.Y);
        var stift = Stift(farbe, Math.Max(0.8f, abstand / 8), null, false);
        if (abstand > 0)
        {
            var x = minX - (maxY - minY);
            while (x < maxX) { dc.DrawLine(stift, new Point(x, maxY), new Point(x + (maxY - minY), minY)); x += abstand; }
        }
        dc.Pop();
    }

    public void Flaeche(float x, float y, float w, float h, int farbe) =>
        dc.DrawRectangle(Pinsel(farbe), null, new Rect(new Point(x, y), new Point(x + w, y + h)));

    private FormattedText Satz(string text, float groesse, bool fett, int farbe) =>
        new(text, Kultur, FlowDirection.LeftToRight, fett ? Fett : Normal, groesse > 0 ? groesse : 0.1, Pinsel(farbe), pixelsPerDip);

    public void Text(float x, float y, string text, float groesse, bool fett, int farbe)
    {
        var t = Satz(text, groesse, fett, farbe);
        dc.DrawText(t, new Point(x, y - t.Baseline));
    }

    public float TextBreite(string text, float groesse, bool fett) => (float)Satz(text, groesse, fett, ZeichnungMaler.KANTE).WidthIncludingTrailingWhitespace;
}
