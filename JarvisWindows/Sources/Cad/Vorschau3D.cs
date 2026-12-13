using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Media3D;

namespace JarvisWindows;

/// <summary>Drehbare 3D-Vorschau mit Tiefenpuffer (Handy `cad/Vorschau3D.kt`, dort OpenGL ES 2): Ziehen mit der Maus dreht, das Mausrad zoomt,
/// Doppelklick setzt zurück. Zeigt genau das Netz, das auch in 3MF/STL geht.</summary>
public sealed class Vorschau3D : Border
{
    private readonly Viewport3D sicht = new() { ClipToBounds = true, IsHitTestVisible = false };
    private readonly PerspectiveCamera kamera = new() { FieldOfView = 40, NearPlaneDistance = 0.01, FarPlaneDistance = 100 };
    private readonly ModelVisual3D modell = new();
    private readonly AxisAngleRotation3D drehX = new(new Vector3D(1, 0, 0), 25);
    private readonly AxisAngleRotation3D drehY = new(new Vector3D(0, 1, 0), -35);
    private double abstand = 2.6;
    private Point? letzt;

    public Vorschau3D(bool dunkel)
    {
        Background = dunkel ? new SolidColorBrush(Color.FromRgb(0x1A, 0x1A, 0x1C)) : new SolidColorBrush(Color.FromRgb(0xF2, 0xEF, 0xEA));
        CornerRadius = new CornerRadius(14);
        ClipToBounds = true;
        AutomationProperties.SetName(this, "Drehbare 3D-Vorschau des Teils");
        sicht.Camera = kamera;
        var licht = new Model3DGroup();
        licht.Children.Add(new AmbientLight(Color.FromRgb(70, 70, 70)));
        licht.Children.Add(new DirectionalLight(Color.FromRgb(200, 200, 200), new Vector3D(-0.4, -0.6, -1)));
        licht.Children.Add(new DirectionalLight(Color.FromRgb(90, 90, 90), new Vector3D(0.6, 0.3, 0.8)));
        sicht.Children.Add(new ModelVisual3D { Content = licht });
        var gruppe = new Transform3DGroup();
        gruppe.Children.Add(new RotateTransform3D(drehY));
        gruppe.Children.Add(new RotateTransform3D(drehX));
        modell.Transform = gruppe;
        sicht.Children.Add(modell);
        // Eine durchsichtige Fläche nimmt die Maus an: Viewport3D selbst trifft nur das Modell.
        var flaeche = new Grid { Background = Brushes.Transparent, Cursor = Cursors.SizeAll };
        flaeche.Children.Add(sicht);
        Child = flaeche;
        KameraSetzen();
        flaeche.MouseLeftButtonDown += (_, e) =>
        {
            if (e.ClickCount == 2) { drehY.Angle = -35; drehX.Angle = 25; abstand = 2.6; KameraSetzen(); return; }
            letzt = e.GetPosition(flaeche);
            flaeche.CaptureMouse();
        };
        flaeche.MouseMove += (_, e) =>
        {
            if (letzt is not { } l || e.LeftButton != MouseButtonState.Pressed) return;
            var p = e.GetPosition(flaeche);
            drehY.Angle += (p.X - l.X) * 0.45;
            drehX.Angle = Math.Clamp(drehX.Angle + (p.Y - l.Y) * 0.45, -89, 89);
            letzt = p;
        };
        flaeche.MouseLeftButtonUp += (_, _) => { letzt = null; flaeche.ReleaseMouseCapture(); };
        flaeche.MouseWheel += (_, e) => { abstand = Math.Clamp(abstand * (e.Delta > 0 ? 0.9 : 1.1), 1.2, 8); KameraSetzen(); e.Handled = true; };
    }

    private void KameraSetzen()
    {
        kamera.Position = new Point3D(0, 0, abstand);
        kamera.LookDirection = new Vector3D(0, 0, -abstand);
        kamera.UpDirection = new Vector3D(0, 1, 0);
    }

    /// <summary>Setzt das Netz (null = leer). Wird auf die Einheitsgröße gebracht und mittig gestellt; z (Teilachse) zeigt nach oben.</summary>
    public void SetzeNetz(Netz? n)
    {
        if (n == null || n.Dreiecke == 0) { modell.Content = null; return; }
        var g = n.Grenzen(); // minX, minY, minZ, maxX, maxY, maxZ
        double cx = (g[0] + g[3]) / 2, cy = (g[1] + g[4]) / 2, cz = (g[2] + g[5]) / 2;
        var gross = Math.Max(g[3] - g[0], Math.Max(g[4] - g[1], g[5] - g[2]));
        var f = gross > 0 ? 1.0 / gross : 1;
        var mesh = new MeshGeometry3D();
        var pos = new Point3DCollection(n.Dreiecke * 3);
        var nor = new Vector3DCollection(n.Dreiecke * 3);
        for (var i = 0; i + 2 < n.Pos.Length; i += 3)
        {
            // Teil steht auf z: in WPF ist y oben.
            pos.Add(new Point3D((n.Pos[i] - cx) * f, (n.Pos[i + 2] - cz) * f, -(n.Pos[i + 1] - cy) * f));
            nor.Add(new Vector3D(n.Nor[i], n.Nor[i + 2], -n.Nor[i + 1]));
        }
        mesh.Positions = pos;
        mesh.Normals = nor;
        // Die Dreiecke liegen der Reihe nach; WPF zieht ohne Indizes dieselbe Reihenfolge.
        mesh.Freeze();
        var material = new MaterialGroup();
        material.Children.Add(new DiffuseMaterial(new SolidColorBrush(Color.FromRgb(0xE0, 0x8A, 0x1E))));
        material.Children.Add(new SpecularMaterial(new SolidColorBrush(Color.FromArgb(60, 255, 255, 255)), 30));
        modell.Content = new GeometryModel3D(mesh, material) { BackMaterial = new DiffuseMaterial(new SolidColorBrush(Color.FromRgb(0x80, 0x50, 0x14))) };
    }
}
