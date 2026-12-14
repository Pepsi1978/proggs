using System.Globalization;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Media3D;

namespace JarvisWindows;

/// <summary>
/// Zustand der 3D-Ansicht außerhalb der Ansicht selbst: Blickwinkel, Zoom, Maßanzeige, Auswahl und Vollbild (Handy `cad/Vorschau3D.kt`).
/// Vollbild ist nur ein zweiter Behälter für denselben Zustand; beim Zurückkehren bleibt alles erhalten. Jede Änderung meldet Geaendert
/// genau einmal, die Ansichten zeichnen daraufhin neu (keine Dauerschleife).
/// </summary>
public sealed class Blick
{
    private double gier = Raum3D.GIER_START, nick = Raum3D.NICK_START, abstand = Raum3D.ABSTAND_START;
    private bool masseAn = true, vollbild, einsZuEins, draht;
    private IReadOnlySet<int> auswahl = new HashSet<int>();

    public event Action? Geaendert;

    public double Gier { get => gier; set { gier = value; Melde(); } }
    public double Nick { get => nick; set { nick = value; Melde(); } }
    public double Abstand { get => abstand; set { abstand = value; Melde(); } }
    public bool MasseAn { get => masseAn; set { masseAn = value; Melde(); } }
    public IReadOnlySet<int> Auswahl { get => auswahl; set { auswahl = value; Melde(); } }
    public bool Vollbild { get => vollbild; set { vollbild = value; Melde(); } }
    /// <summary>Maßstab 1:1 (nur Anzeige): Abstand folgt aus der Bildschirmgröße, nicht aus Abstand.</summary>
    public bool EinsZuEins { get => einsZuEins; set { einsZuEins = value; Melde(); } }
    /// <summary>Drahtmodell: Flächen durchsichtig, alle Modelllinien sichtbar, auch die hinteren.</summary>
    public bool Draht { get => draht; set { draht = value; Melde(); } }

    /// <summary>Der zuletzt gezeigte Abstand (im 1:1 der berechnete), damit Zoomen ohne Sprung aus dem 1:1 herausführt.</summary>
    internal double GezeigterAbstand = Raum3D.ABSTAND_START;

    /// <summary>Abstand, mit dem gerade gezeichnet wird.</summary>
    public double WirksamerAbstand(float[] grenzen, double hoehePx, double pxProMm) =>
        einsZuEins ? Raum3D.AbstandEinsZuEins(grenzen, hoehePx, pxProMm) : abstand;

    public Abbildung Abbildung(float[] grenzen, double breite, double hoehe, double pxProMm) =>
        new(grenzen, gier, nick, WirksamerAbstand(grenzen, hoehe, pxProMm), breite, hoehe, einsZuEins ? Raum3D.SICHTWINKEL_EINS : Raum3D.SICHTWINKEL);

    /// <summary>Zoomen; im 1:1 vom gerade gezeigten Bild aus (gleich groß mit normalem Winkel), dann ist 1:1 aus. Eine Meldung.</summary>
    public void Zoomen(double faktor, double einsZuEinsAbstand)
    {
        if (einsZuEins) { abstand = Raum3D.AbstandNachEinsZuEins(einsZuEinsAbstand); einsZuEins = false; }
        abstand = Raum3D.Zoomen(abstand, faktor);
        Melde();
    }

    /// <summary>Schließt ein offenes Vollbild (gesetzt, solange es offen ist).</summary>
    internal Action? VollbildZu;
    /// <summary>Zeigt im offenen Vollbild einen neueren Stand (Maße aus dem Gespräch o. Ä.); gesetzt, solange es offen ist.</summary>
    internal Action<Entwurf, Geometrie>? VollbildNeu;

    /// <summary>Beide Winkel auf einmal (ein Neuzeichnen je Mausbewegung).</summary>
    public void Drehen(double neuGier, double neuNick) { gier = Raum3D.Winkel(neuGier); nick = Raum3D.Winkel(neuNick); Melde(); }

    public void Zuruecksetzen() { gier = Raum3D.GIER_START; nick = Raum3D.NICK_START; abstand = Raum3D.ABSTAND_START; Melde(); }

    public void Umschalten(int id)
    {
        var neu = new HashSet<int>(auswahl);
        if (!neu.Remove(id)) neu.Add(id);
        Auswahl = neu;
    }

    private void Melde() => Geaendert?.Invoke();
}

/// <summary>
/// Bildschirmmaß für „Maßstab 1:1“ (Handy `CadKalibrierung`): WPF-Einheiten sind 1/96 Zoll, also 96/25,4 je mm, mal Franks
/// Kalibrierfaktor. Der Faktor gilt je Bildschirm (Gerätename und DPI) und liegt in den Einstellungen der App. Ohne Kalibrierung ist
/// die Größe nur ungefähr (Windows kennt die echte Bildschirmgröße nicht sicher).
/// </summary>
public static class CadKalibrierung
{
    public const double EINHEITEN_PRO_MM = 96 / 25.4;
    public static event Action? Geaendert;

    /// <summary>Schlüssel des Bildschirms, auf dem das Element gerade liegt.</summary>
    public static string Schluessel(Visual v)
    {
        var dpi = 96.0;
        var name = "?";
        try
        {
            dpi = VisualTreeHelper.GetDpi(v).PixelsPerInchX;
            if (Window.GetWindow(v) is { } w)
            {
                var hwnd = new System.Windows.Interop.WindowInteropHelper(w).Handle;
                if (hwnd != IntPtr.Zero) name = System.Windows.Forms.Screen.FromHandle(hwnd).DeviceName;
            }
        }
        catch { }
        return "cadKalibrierung:" + name + ":" + Math.Round(dpi);
    }

    public static double Faktor(string schluessel) => Vorgaben.Zahl(schluessel, 0) is var f && f > 0 ? f : 1.0;
    public static bool Kalibriert(string schluessel) => Vorgaben.Zahl(schluessel, 0) > 0;
    public static double PxProMm(string schluessel) => EINHEITEN_PRO_MM * Faktor(schluessel);

    public static void Speichern(string schluessel, double neu) { Vorgaben.Setze(schluessel, neu); Geaendert?.Invoke(); }
    public static void Zuruecksetzen(string schluessel) { Vorgaben.Setze(schluessel, null); Geaendert?.Invoke(); }
}

/// <summary>Ein Netz, nach Merkmalen in fertige (eingefrorene) WPF-Netze geteilt: einmal je Geometrie gebaut, Farbwechsel tauschen nur das Material.</summary>
public sealed class NetzDaten
{
    private NetzDaten(Netz netz, float[] grenzen, Dictionary<int, MeshGeometry3D> teile) { Netz = netz; Grenzen = grenzen; Teile = teile; }
    public Netz Netz { get; }
    public float[] Grenzen { get; }
    /// <summary>Merkmal (-1 = keins) → Dreiecke in Modell-mm.</summary>
    public Dictionary<int, MeshGeometry3D> Teile { get; }

    /// <summary>Darf im Hintergrund laufen: die Netze sind eingefroren und damit auf jedem Faden nutzbar.</summary>
    public static NetzDaten Aus(Netz n)
    {
        var pos = new Dictionary<int, Point3DCollection>();
        var nor = new Dictionary<int, Vector3DCollection>();
        for (var t = 0; t < n.Dreiecke; t++)
        {
            var m = t < n.Merkmal.Length ? n.Merkmal[t] : -1;
            if (!pos.TryGetValue(m, out var p)) { pos[m] = p = new Point3DCollection(); nor[m] = new Vector3DCollection(); }
            var q = nor[m];
            for (var k = 0; k < 3; k++)
            {
                var i = t * 9 + k * 3;
                p.Add(new Point3D(n.Pos[i], n.Pos[i + 1], n.Pos[i + 2]));
                q.Add(new Vector3D(n.Nor[i], n.Nor[i + 1], n.Nor[i + 2]));
            }
        }
        var teile = new Dictionary<int, MeshGeometry3D>();
        foreach (var (m, p) in pos)
        {
            p.Freeze();
            nor[m].Freeze();
            // Die Dreiecke liegen der Reihe nach; WPF zieht ohne Indizes dieselbe Reihenfolge.
            var mesh = new MeshGeometry3D { Positions = p, Normals = nor[m] };
            mesh.Freeze();
            teile[m] = mesh;
        }
        return new NetzDaten(n, n.Grenzen(), teile);
    }
}

/// <summary>
/// 3D-Ansicht mit Tiefenpuffer vor einem ruhigen Zeichenbrett mit Raster (Handy `cad/Vorschau3D.kt`, dort OpenGL ES 2): Ziehen dreht frei
/// über 360° in beide Richtungen, das Mausrad zoomt, Pfeiltasten und +/− drehen bzw. zoomen, ein Klick ohne Ziehen meldet die Stelle zur
/// Auswahl. Zeigt genau das Netz, das auch in 3MF/STL geht. Projektion, Maßlinien und Anklicken rechnen alle mit Raum3D/Abbildung.
/// </summary>
public sealed class Vorschau3D : Border
{
    private static readonly Material Rest = Material3(0.36, 0.62, 0.95);
    private static readonly Material Gewaehlt = Material3(0.98, 0.55, 0.12);
    // Drahtmodell: Flächen nur als zarter Schleier (Deckkraft 0,16 wie am Handy), vorn wie hinten.
    private static readonly Material RestDraht = Material3(0.36, 0.62, 0.95, 0.16);
    private static readonly Material GewaehltDraht = Material3(0.98, 0.55, 0.12, 0.16);

    private readonly Blick blick;
    private readonly Action<Abbildung, double, double>? tippen;
    private readonly Grid flaeche = new() { ClipToBounds = true };
    private readonly Viewport3D sicht = new() { ClipToBounds = true, IsHitTestVisible = false };
    private readonly PerspectiveCamera kamera = new()
    {
        NearPlaneDistance = Raum3D.NAH, FarPlaneDistance = Raum3D.FERN, LookDirection = new Vector3D(0, 0, -1), UpDirection = new Vector3D(0, 1, 0),
    };
    private readonly Model3DGroup modell = new();
    private readonly MatrixTransform3D lage = new();
    private readonly Malflaeche ueber;
    private readonly Dictionary<int, GeometryModel3D> teile = new();
    private NetzDaten? daten;
    private IReadOnlySet<int>? gefaerbt;
    private bool gefaerbtDraht;
    /// <summary>Bildschirm-Schlüssel der Kalibrierung; neu bestimmt beim Laden und bei jeder Größenänderung.</summary>
    private string schirm = "";
    private bool angemeldet;

    private Point start, letzt;
    private bool zieht, gezogen;
    private double richtung = 1.0;

    /// <param name="ueber">Zeichnet über das Modell in Bildpunkten mit der Abbildung des aktuellen Blicks (Maßlinien, Schnittgrenzen).</param>
    public Vorschau3D(bool dunkel, Blick blick, Action<Abbildung, double, double>? tippen = null, Action<DrawingContext, Abbildung, double>? ueber = null)
    {
        this.blick = blick;
        this.tippen = tippen;
        ClipToBounds = true;
        Focusable = true;
        FocusVisualStyle = null;
        // Fokus beim Klick darf den umgebenden Scroller nicht verschieben (sonst zählt das als Zug und der Blick springt).
        RequestBringIntoView += (_, e) => e.Handled = true;
        AutomationProperties.SetName(this, "Drehbare 3D-Ansicht des Teils");
        flaeche.Background = Raster(dunkel);
        flaeche.Cursor = Cursors.SizeAll;
        sicht.Camera = kamera;
        // Licht wie im Shader am Handy: Grundlicht 0,28, Hauptlicht 0,62 aus (0,35 | 0,55 | 0,75), Aufhellung 0,12 aus (−0,4 | −0,2 | 0,5).
        var licht = new Model3DGroup();
        licht.Children.Add(new AmbientLight(Grau(0.28)));
        licht.Children.Add(new DirectionalLight(Grau(0.62), new Vector3D(-0.35, -0.55, -0.75)));
        licht.Children.Add(new DirectionalLight(Grau(0.12), new Vector3D(0.4, 0.2, -0.5)));
        sicht.Children.Add(new ModelVisual3D { Content = licht });
        modell.Transform = lage;
        sicht.Children.Add(new ModelVisual3D { Content = modell });
        this.ueber = new Malflaeche(dc =>
        {
            if (ueber != null && Abbildung() is { } abb) ueber(dc, abb, VisualTreeHelper.GetDpi(this).PixelsPerDip);
        });
        flaeche.Children.Add(sicht);
        flaeche.Children.Add(this.ueber);
        Child = flaeche;

        flaeche.SizeChanged += (_, _) => { schirm = CadKalibrierung.Schluessel(this); Aktualisieren(); };
        Loaded += (_, _) =>
        {
            schirm = CadKalibrierung.Schluessel(this);
            if (!angemeldet) { angemeldet = true; blick.Geaendert += Aktualisieren; CadKalibrierung.Geaendert += Aktualisieren; }
            Aktualisieren();
        };
        Unloaded += (_, _) => { if (angemeldet) { angemeldet = false; blick.Geaendert -= Aktualisieren; CadKalibrierung.Geaendert -= Aktualisieren; } };

        flaeche.MouseLeftButtonDown += (_, e) =>
        {
            Focus();
            start = letzt = e.GetPosition(flaeche);
            gezogen = false;
            zieht = true;
            // Kopfüber dreht die Waagrechte spiegelverkehrt; die Richtung gilt für den ganzen Zug.
            richtung = Raum3D.GierRichtung(blick.Nick);
            flaeche.CaptureMouse();
            e.Handled = true;
        };
        flaeche.MouseMove += (_, e) =>
        {
            if (!zieht || e.LeftButton != MouseButtonState.Pressed) return;
            var p = e.GetPosition(flaeche);
            if (!gezogen && (p - start).Length > 4) gezogen = true;
            if (gezogen) blick.Drehen(blick.Gier + richtung * (p.X - letzt.X) * Raum3D.ZUG, blick.Nick + (p.Y - letzt.Y) * Raum3D.ZUG);
            letzt = p;
        };
        flaeche.MouseLeftButtonUp += (_, e) =>
        {
            if (!zieht) return;
            zieht = false;
            flaeche.ReleaseMouseCapture();
            var p = e.GetPosition(flaeche);
            if (!gezogen && Abbildung() is { } abb) tippen?.Invoke(abb, p.X, p.Y);
            e.Handled = true;
        };
        flaeche.LostMouseCapture += (_, _) => zieht = false;
        flaeche.MouseWheel += (_, e) => { Zoomen(e.Delta > 0); e.Handled = true; };
        KeyDown += (_, e) =>
        {
            switch (e.Key)
            {
                case Key.Up: Schritt(0, -1); break;
                case Key.Down: Schritt(0, 1); break;
                case Key.Left: Schritt(-1, 0); break;
                case Key.Right: Schritt(1, 0); break;
                case Key.Add or Key.OemPlus: Zoomen(true); break;
                case Key.Subtract or Key.OemMinus: Zoomen(false); break;
                default: return;
            }
            e.Handled = true;
        };
    }

    /// <summary>Ein 15°-Schritt (Pfeiltasten, Steuerkreuz): hoch = nick −15, runter = nick +15, links/rechts = gier ∓/±15 · GierRichtung.</summary>
    public static void Schritt(Blick b, int waagrecht, int senkrecht) =>
        b.Drehen(b.Gier + waagrecht * Raum3D.SCHRITT * Raum3D.GierRichtung(b.Nick), b.Nick + senkrecht * Raum3D.SCHRITT);

    /// <summary>Zoomt um einen Schritt (Rad, Plus/Minus, Tasten); im 1:1 vom gerade gezeigten Bild aus, kein Sprung.</summary>
    public static void Zoomen(Blick b, bool naeher) =>
        b.Zoomen(naeher ? Raum3D.ZOOM_SCHRITT : 1 / Raum3D.ZOOM_SCHRITT, b.GezeigterAbstand);

    /// <summary>Schlüssel der Kalibrierung für den Bildschirm dieser Ansicht.</summary>
    public string Bildschirm => schirm.Length > 0 ? schirm : schirm = CadKalibrierung.Schluessel(this);

    public float[]? Grenzen => daten?.Grenzen;

    private void Schritt(int waagrecht, int senkrecht) => Schritt(blick, waagrecht, senkrecht);
    private void Zoomen(bool naeher) => Zoomen(blick, naeher);

    /// <summary>Setzt das Netz (null = leer). Die Teile kommen in Modell-mm; Mitte und Maßstab macht die Matrix aus der Abbildung.</summary>
    public void SetzeNetz(NetzDaten? d)
    {
        daten = d;
        modell.Children.Clear();
        teile.Clear();
        gefaerbt = null;
        if (d != null)
            foreach (var (m, mesh) in d.Teile)
            {
                var g = new GeometryModel3D(mesh, Rest) { BackMaterial = Rest };
                teile[m] = g;
                modell.Children.Add(g);
            }
        Aktualisieren();
    }

    /// <summary>Die Abbildung des aktuellen Blicks für diese Fläche; null ohne Netz oder ohne Größe.</summary>
    public Abbildung? Abbildung()
    {
        var w = flaeche.ActualWidth; var h = flaeche.ActualHeight;
        if (daten == null || w <= 0 || h <= 0) return null;
        return blick.Abbildung(daten.Grenzen, w, h, CadKalibrierung.PxProMm(Bildschirm));
    }

    private void Aktualisieren()
    {
        var w = flaeche.ActualWidth; var h = flaeche.ActualHeight;
        var abb = Abbildung();
        var winkel = abb?.Sichtwinkel ?? Raum3D.SICHTWINKEL;
        if (w > 0 && h > 0)
        {
            // WPF misst FieldOfView waagrecht; Raum3D rechnet senkrecht (35°, im 1:1 SICHTWINKEL_EINS).
            kamera.FieldOfView = 2 * Math.Atan(Math.Tan(winkel * Math.PI / 360) * w / h) * 180 / Math.PI;
        }
        var abstandJetzt = abb?.Abstand ?? blick.Abstand;
        kamera.Position = new Point3D(0, 0, abstandJetzt);
        kamera.NearPlaneDistance = Raum3D.Nah(abstandJetzt, winkel);
        kamera.FarPlaneDistance = Raum3D.Fern(abstandJetzt);
        if (abb != null)
        {
            // Ungeklemmt: Zoomen aus dem 1:1 rechnet vom wirklich gezeigten Abstand aus.
            blick.GezeigterAbstand = abb.Abstand;
            var m = abb.Modell();
            // Zeilenvektoren: x' = x·M11 + y·M21 + z·M31 + OffsetX; die Werte von Modell() stehen genau in dieser Reihenfolge.
            lage.Matrix = new Matrix3D(m[0], m[1], m[2], m[3], m[4], m[5], m[6], m[7], m[8], m[9], m[10], m[11], m[12], m[13], m[14], m[15]);
        }
        if (!ReferenceEquals(gefaerbt, blick.Auswahl) || gefaerbtDraht != blick.Draht)
        {
            gefaerbt = blick.Auswahl;
            gefaerbtDraht = blick.Draht;
            foreach (var (id, g) in teile)
            {
                var gew = id >= 0 && blick.Auswahl.Contains(id);
                var mat = blick.Draht ? (gew ? GewaehltDraht : RestDraht) : (gew ? Gewaehlt : Rest);
                if (!ReferenceEquals(g.Material, mat)) { g.Material = mat; g.BackMaterial = mat; }
            }
        }
        ueber.InvalidateVisual();
    }

    private static Color Grau(double a) { var k = (byte)Math.Round(a * 255); return Color.FromRgb(k, k, k); }

    private static Color Rgb(double r, double g, double b) => Color.FromRgb((byte)Math.Round(r * 255), (byte)Math.Round(g * 255), (byte)Math.Round(b * 255));

    private static Material Material3(double r, double g, double b, double deckkraft = 1)
    {
        var m = new DiffuseMaterial(new SolidColorBrush(Rgb(r, g, b)) { Opacity = deckkraft });
        m.Freeze();
        return m;
    }

    /// <summary>Zeichenbrett: feine Linien alle 12 px, kräftiger alle 60 px; Farben wie im Raster-Shader am Handy.</summary>
    public static Brush Raster(bool dunkel)
    {
        var grund = dunkel ? Rgb(0.09, 0.10, 0.13) : Rgb(0.95, 0.96, 0.97);
        var fein = dunkel ? Rgb(0.12, 0.135, 0.17) : Rgb(0.90, 0.915, 0.935);
        var grob = dunkel ? Rgb(0.16, 0.18, 0.23) : Rgb(0.83, 0.855, 0.89);
        var g = new DrawingGroup();
        g.Children.Add(new GeometryDrawing(new SolidColorBrush(grund), null, new RectangleGeometry(new Rect(0, 0, 60, 60))));
        var b = new SolidColorBrush(fein);
        for (var i = 12; i < 60; i += 12)
        {
            g.Children.Add(new GeometryDrawing(b, null, new RectangleGeometry(new Rect(i, 0, 1, 60))));
            g.Children.Add(new GeometryDrawing(b, null, new RectangleGeometry(new Rect(0, i, 60, 1))));
        }
        var k = new SolidColorBrush(grob);
        g.Children.Add(new GeometryDrawing(k, null, new RectangleGeometry(new Rect(0, 0, 1.5, 60))));
        g.Children.Add(new GeometryDrawing(k, null, new RectangleGeometry(new Rect(0, 0, 60, 1.5))));
        var pinsel = new DrawingBrush(g) { TileMode = TileMode.Tile, Viewport = new Rect(0, 0, 60, 60), ViewportUnits = BrushMappingMode.Absolute, Stretch = Stretch.None };
        pinsel.Freeze();
        return pinsel;
    }

    // ---- Überlagerungen (Maßlinien, Schnittgrenzen)

    public static readonly Color GEMESSEN = Color.FromRgb(0x2E, 0x9E, 0x5B);
    public static readonly Color GESCHAETZT = Color.FromRgb(0xE0, 0x8A, 0x1E);
    public static readonly Color OFFEN = Color.FromRgb(0xD6, 0x45, 0x45);
    public static readonly Color SCHNITT = Color.FromRgb(0xD6, 0x45, 0x45);

    /// <summary>Eine Maßlinie mit Endpunkten und Beschriftung in der Statusfarbe.</summary>
    /// <param name="beschriften">false: nur Linie mit Endpunkten; true: nur die Beschriftung (erst alle Linien, dann alle Beschriftungen zeichnen).</param>
    public static void Masslinie(DrawingContext dc, Abbildung abb, Masslinie3D l, MassText t, double pixelsPerDip, bool beschriften)
    {
        if (abb.Bild(l.A[0], l.A[1], l.A[2]) is not { } a || abb.Bild(l.B[0], l.B[1], l.B[2]) is not { } b) return;
        var farbe = new SolidColorBrush(t.Status switch { MassStatus.Gemessen => GEMESSEN, MassStatus.Geschaetzt => GESCHAETZT, _ => OFFEN });
        var pa = new Point(a[0], a[1]); var pb = new Point(b[0], b[1]);
        if (!beschriften)
        {
            dc.DrawLine(new Pen(farbe, 2), pa, pb);
            dc.DrawEllipse(farbe, null, pa, 3, 3);
            dc.DrawEllipse(farbe, null, pb, 3, 3);
            return;
        }
        var text = new FormattedText(t.Text, CultureInfo.GetCultureInfo("de-DE"), FlowDirection.LeftToRight,
            new Typeface(new FontFamily("Segoe UI Variable, Segoe UI"), FontStyles.Normal, FontWeights.Bold, FontStretches.Normal), 13, Brushes.White, pixelsPerDip);
        const double hoehe = 20, pad = 6;
        var w = text.Width;
        // Kurze Linien und Durchmesser (Beschriftung läge über der Bohrung): Wert seitlich neben die Linie, nach oben.
        var dx = pb.X - pa.X; var dy = pb.Y - pa.Y;
        var laenge = double.Hypot(dx, dy);
        double nx = 0, ny = -1;
        if (laenge > 1) { nx = -dy / laenge; ny = dx / laenge; if (ny > 0) { nx = -nx; ny = -ny; } }
        var versatz = l.Durchmesser || laenge < w + 2 * pad + 12 ? hoehe * 0.5 + 6 + Math.Abs(nx) * (w / 2 + pad) : 0;
        var mitte = new Point((pa.X + pb.X) / 2 + nx * versatz, (pa.Y + pb.Y) / 2 + ny * versatz);
        dc.DrawRoundedRectangle(farbe, null, new Rect(mitte.X - text.Width / 2 - pad, mitte.Y - hoehe / 2, text.Width + 2 * pad, hoehe), hoehe / 2, hoehe / 2);
        dc.DrawText(text, new Point(mitte.X - text.Width / 2, mitte.Y - text.Height / 2));
    }

    private static readonly Pen DrahtHell = FesterStift(Color.FromRgb(0x1E, 0x5F, 0xB8));
    private static readonly Pen DrahtDunkel = FesterStift(Color.FromRgb(0x8A, 0xDF, 0xFF));
    private static Pen FesterStift(Color c) { var p = new Pen(new SolidColorBrush(c), 1.2); p.Freeze(); return p; }

    /// <summary>Drahtmodell: alle Linien vorn wie hinten als eine einzige StreamGeometry (flüssig auch bei Tausenden Linien).</summary>
    public static void Draht(DrawingContext dc, Abbildung abb, float[] l, bool dunkel)
    {
        var geo = new StreamGeometry();
        using (var z = geo.Open())
        {
            for (var i = 0; i + 5 < l.Length; i += 6)
            {
                if (abb.Bild(l[i], l[i + 1], l[i + 2]) is not { } a || abb.Bild(l[i + 3], l[i + 4], l[i + 5]) is not { } b) continue;
                z.BeginFigure(new Point(a[0], a[1]), false, false);
                z.LineTo(new Point(b[0], b[1]), true, false);
            }
        }
        geo.Freeze();
        dc.DrawGeometry(null, dunkel ? DrahtDunkel : DrahtHell, geo);
    }

    /// <summary>Schnittgrenzen einer Passprobe als gestrichelte rote Linien.</summary>
    public static void Grenzlinien(DrawingContext dc, Abbildung abb, IEnumerable<double[]> linien)
    {
        // DashStyle zählt in Strichbreiten: 2 px Strich → 8 px Strich, 5 px Lücke.
        var stift = new Pen(new SolidColorBrush(SCHNITT), 2) { DashStyle = new DashStyle(new[] { 4.0, 2.5 }, 0) };
        stift.Freeze();
        foreach (var s in linien)
        {
            if (abb.Bild(s[0], s[1], s[2]) is not { } a || abb.Bild(s[3], s[4], s[5]) is not { } b) continue;
            dc.DrawLine(stift, new Point(a[0], a[1]), new Point(b[0], b[1]));
        }
    }

    /// <summary>Durchsichtige Fläche, die nur bei InvalidateVisual neu zeichnet.</summary>
    private sealed class Malflaeche : FrameworkElement
    {
        private readonly Action<DrawingContext> malen;
        public Malflaeche(Action<DrawingContext> malen) { this.malen = malen; IsHitTestVisible = false; }
        protected override void OnRender(DrawingContext dc) => malen(dc);
    }
}
