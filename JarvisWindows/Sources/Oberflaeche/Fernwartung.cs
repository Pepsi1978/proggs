using System.Buffers.Binary;
using System.Diagnostics;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;
using static JarvisWindows.Ui;

namespace JarvisWindows;

/// <summary>Rechner, die Jarvis fernbedienen kann, mit ihrer Adresse im eigenen Tunnel (WireGuard); wie Fernziel.kt am Handy.</summary>
public sealed record Fernziel(string Kennung, string Label, string Adresse, int Port, string Dativ, bool Konsole = false, string? Geraet = null)
{
    public const int PORT = 47800;
    public static readonly Fernziel Mac = new("mac", "Mac", "10.8.0.6", PORT, "dem Mac");
    public static readonly Fernziel Hp = new("hp", "HP-Laptop", "10.8.0.2", PORT, "dem HP-Laptop", Geraet: "hp");
    public static readonly Fernziel Power = new("power", "Power-PC", "10.8.0.9", PORT, "dem Power-PC", Geraet: "power");
    public static readonly Fernziel Server = new("server", "Hostinger", "10.8.0.1", 8090, "dem Hostinger-Server", Konsole: true);
    public static readonly Fernziel Strix = new("strix", "ROG Strix", "10.8.0.10", PORT, "dem ROG Strix", Geraet: "strix");

    /// <summary>Alle Ziele außer diesem Rechner selbst.</summary>
    public static IReadOnlyList<Fernziel> Alle => new[] { Mac, Server, Hp, Power, Strix }.Where(z => z.Geraet != AppInfo.Geraet).ToList();

    public static Fernziel? Aus(string? kennung)
    {
        var k = (kennung ?? "").Trim().ToLowerInvariant();
        var alle = Alle;
        if (alle.FirstOrDefault(z => z.Kennung == k || z.Label.ToLowerInvariant() == k) is { } genau) return genau;
        // Eindeutige Namen zuerst; „Laptop“ allein meint den HP erst ganz zum Schluss (der ROG Strix ist auch einer).
        Fernziel? Treffer(Fernziel z, params string[] woerter) => alle.Contains(z) && woerter.Any(k.Contains) ? z : null;
        return Treffer(Strix, "strix", "rog") ?? Treffer(Power, "power") ?? Treffer(Mac, "mac") ?? Treffer(Server, "hosting", "server", "konsole")
            ?? Treffer(Hp, "hp") ?? Treffer(Hp, "laptop");
    }
}

/// <summary>Fernwartung wie am Handy: Knopf über „Neue Session“, Auswahl der Rechner, Live-Bild mit Maus und Tastatur, Vollbild mit F11 (dort gehen zu Windows-Rechnern alle Tasten nach drüben, zurück mit Strg+Alt+F11).</summary>
public sealed class Fernwartung : Beobachtbar
{
    public static readonly Fernwartung Shared = new();

    private bool offen;
    /// <summary>Die Zielreihe neben dem Knopf ist aufgeklappt.</summary>
    public bool Offen { get => offen; set => Setze(ref offen, value); }

    private Dictionary<string, bool> erreichbar = new();
    /// <summary>Ergebnis der letzten Prüfung (fehlt ein Ziel: noch in Prüfung).</summary>
    public Dictionary<string, bool> Erreichbar { get => erreichbar; private set => Setze(ref erreichbar, value); }

    public void Umschalten()
    {
        Offen = !Offen;
        if (Offen) Starte(Pruefen);
    }

    /// <summary>Alle Ziele gleichzeitig prüfen; Port offen allein reicht nicht (die Weiterleitung nimmt auch ohne Dienst an).</summary>
    public async Task Pruefen()
    {
        Erreichbar = new();
        var ziele = Fernziel.Alle;
        var ergebnisse = await Task.WhenAll(ziele.Select(async z => (z.Kennung, ok: await Bereit(z, 6000) || await Bereit(z, 4000))));
        Erreichbar = ergebnisse.ToDictionary(e => e.Kennung, e => e.ok);
    }

    private static async Task<bool> Bereit(Fernziel z, int wartezeitMs)
    {
        try
        {
            using var c = new TcpClient();
            using var cts = new CancellationTokenSource(wartezeitMs);
            await c.ConnectAsync(z.Adresse, z.Port, cts.Token);
            if (z.Konsole) return true;
            var s = c.GetStream();
            var puffer = new byte[1];
            using var lese = new CancellationTokenSource(800);
            try { return await s.ReadAsync(puffer, lese.Token) > 0; }
            catch (OperationCanceledException) { return true; } // Dienst wartet still auf die Anmeldung
        }
        catch { return false; }
    }

    /// <summary>Gemeinsamer Zugang der Fernsteuerungsdienste (wie fernsteuerung-token.txt am Handy). Die Dienste lesen die Datei in ~/SK bei jeder Anmeldung,
    /// darum gilt sie zuerst (ein neuer Zugang wird übernommen); der Tresor ist nur der Rückfall, wenn die Datei fehlt.</summary>
    public static string Token()
    {
        var datei = "";
        try { datei = File.ReadAllText(Pfade.Sk("Jarvis/fernsteuerung-token.txt")).Trim(); } catch { }
        var tresor = Tresor.Lade<string>("fernsteuerung") ?? "";
        if (datei.Length > 0 && datei != tresor) Tresor.Sichere(datei, "fernsteuerung");
        var t = datei.Length > 0 ? datei : tresor;
        if (t.Length > 0) Geheimnisse.Setzen("fernsteuerung", new[] { t });
        return t;
    }

    /// <summary>Offene Fenster je Ziel: Die Dienste nehmen nur eine Live-Sitzung an, ein zweites Fenster würde das erste abhängen.</summary>
    private readonly Dictionary<string, Window> fenster = new();

    /// <summary>Öffnet die Fernwartung zum Ziel (Server: Konsole); ist sie schon offen, kommt das Fenster nach vorn. Gibt eine Fehlermeldung zurück oder null.</summary>
    public string? Oeffnen(Fernziel z)
    {
        Offen = false;
        if (Token().Length == 0) return $"Der Zugang zu {z.Dativ} fehlt (SK/Jarvis/fernsteuerung-token.txt).";
        Haupt.Post(() =>
        {
            if (fenster.TryGetValue(z.Kennung, out var offen))
            {
                if (offen.WindowState == WindowState.Minimized) offen.WindowState = WindowState.Normal;
                offen.Activate();
                return;
            }
            Window f = z.Konsole ? new ServerKonsoleFenster(z) : new FernFenster(z);
            fenster[z.Kennung] = f;
            f.Closed += (_, _) => { if (fenster.TryGetValue(z.Kennung, out var w) && ReferenceEquals(w, f)) fenster.Remove(z.Kennung); };
            f.Show();
            f.Activate();
        });
        return null;
    }
}

/// <summary>Live-Bild eines Rechners: TCP-Protokoll wie FernVerbindung.kt, H.264 über einen ffmpeg-Prozess dekodiert.</summary>
public sealed class FernFenster : Window
{
    private readonly Fernziel ziel;
    private readonly Image bild = new() { Stretch = Stretch.Uniform, Focusable = false };
    private readonly TextBlock status, mikroAnzeige;
    private readonly Border leiste;
    private readonly TextBlock vollbildText;
    private TcpClient? client;
    private NetworkStream? strom;
    /// <summary>Ein einziger Schreiber hält die Reihenfolge (Tippen, runter/hoch) wie der SingleThreadExecutor in FernVerbindung.kt.</summary>
    private readonly System.Threading.Channels.Channel<(byte[] Rahmen, bool Verwerfbar)> ausgang = System.Threading.Channels.Channel.CreateUnbounded<(byte[], bool)>(new() { SingleReader = true });
    private int wartend;
    private (double X, double Y) letzterPunkt = (0.5, 0.5);
    private volatile bool beendet;
    private Dekoder? dekoder;
    private int breite, hoehe;
    private bool vollbild;
    private WindowState vorherZustand;
    private DateTime letzteBewegung;
    private readonly DispatcherTimer puls;

    public FernFenster(Fernziel z)
    {
        ziel = z;
        Title = $"Fernwartung – {z.Label}";
        Width = 1280; Height = 860;
        Background = Brushes.Black;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        UseLayoutRounding = true;
        RenderOptions.SetBitmapScalingMode(bild, BitmapScalingMode.HighQuality);

        status = Tx($"Verbinde mit {z.Dativ} …", 15, FontWeights.Medium, Farbe.Weiss);
        status.HorizontalAlignment = HorizontalAlignment.Center; status.VerticalAlignment = VerticalAlignment.Center;
        status.IsHitTestVisible = false;

        mikroAnzeige = Tx("● Mikrofon an", 13, FontWeights.SemiBold, Farbe.Weiss);
        mikroAnzeige.HorizontalAlignment = HorizontalAlignment.Left; mikroAnzeige.VerticalAlignment = VerticalAlignment.Top;
        mikroAnzeige.Margin = new Thickness(16, 10, 0, 0); mikroAnzeige.Background = Brushes.Firebrick; mikroAnzeige.Padding = new Thickness(8, 3, 8, 3);
        mikroAnzeige.IsHitTestVisible = false; mikroAnzeige.Visibility = Visibility.Collapsed;

        vollbildText = Tx("Vollbild (F11)", 12, FontWeights.SemiBold, Farbe.Weiss);
        var vollKnopf = Knopf(vollbildText, VollbildUmschalten);
        var schluesselKnopf = Knopf(Tx("Strg+Alt+Entf", 12, FontWeights.SemiBold, Farbe.Weiss), () => Senden(Eingabe("taste", ("k", "entf"), ("m", new[] { "ctrl", "alt" }))));
        schluesselKnopf.Visibility = z == Fernziel.Mac ? Visibility.Collapsed : Visibility.Visible;
        var einfuegen = Knopf(Tx("Text einfügen", 12, FontWeights.SemiBold, Farbe.Weiss), ZwischenablageTippen);
        einfuegen.ToolTip = "Tippt den Text aus der Zwischenablage dieses Rechners drüben ein (auch Strg+Umschalt+V)";
        var schliessen = Knopf(Tx("Schließen", 12, FontWeights.SemiBold, Farbe.Weiss), Close);
        var titel = Tx(z.Label, 13, FontWeights.SemiBold, Farbe.Weiss);
        titel.VerticalAlignment = VerticalAlignment.Center;
        var reihe = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Center };
        foreach (var e in new UIElement[] { titel, einfuegen, schluesselKnopf, vollKnopf, schliessen }) reihe.Children.Add(e);
        leiste = new Border
        {
            Child = reihe, Background = new SolidColorBrush(Color.FromArgb(215, 25, 25, 25)), CornerRadius = new CornerRadius(0, 0, 12, 12),
            Padding = new Thickness(14, 5, 14, 5), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Top,
        };

        var grid = new Grid { Background = Brushes.Black, Focusable = true, FocusVisualStyle = null };
        grid.Children.Add(bild);
        grid.Children.Add(status);
        grid.Children.Add(mikroAnzeige);
        grid.Children.Add(leiste);
        Content = grid;

        bild.MouseDown += MausRunter;
        bild.MouseUp += MausHoch;
        bild.MouseMove += MausBewegt;
        nachzug = new DispatcherTimer(DispatcherPriority.Input) { Interval = TimeSpan.FromMilliseconds(10) };
        nachzug.Tick += (_, _) => { if (gefangen) RelativSenden(); else BewegungSenden(); };
        // Geht der Fang verloren (Alt+Tab, Windows-Taste, UAC mitten im Ziehen), bleibt die Taste drüben sonst gedrückt.
        bild.LostMouseCapture += (_, _) => { TasteLoslassen(); FangSetzen(false); };
        Deactivated += (_, _) => { HakenPruefen(); TasteLoslassen(); TastenLoslassen(); FangSetzen(false); };
        Activated += (_, _) => HakenPruefen();
        hakenWache.Tick += (_, _) => HakenPruefen();
        // Beim Zurückkommen fängt erst ein Klick ins Bild den Zeiger wieder: So bleiben Titelleiste und „Schließen“ erreichbar.
        LocationChanged += (_, _) => { if (gefangen) Zentrieren(); };
        bild.SizeChanged += (_, _) => { if (gefangen) Zentrieren(); };
        PreviewKeyUp += TasteHoch;
        tastenWache.Tick += (_, _) => TastenPruefen();
        bild.MouseWheel += (_, e) =>
        {
            // 120 = eine Rastung, etwa 50 Bildpunkte; positiv = nach oben wie am Handy.
            var weg = (int)Math.Round(e.Delta / 120.0 * 50);
            var quer = Keyboard.Modifiers == ModifierKeys.Shift;
            Rollen(gefangen ? letzterPunkt : Punkt(e), quer ? weg : 0, quer ? 0 : weg);
            e.Handled = true;
        };
        // Seitlich kippendes Rad: WPF kennt dafür kein Ereignis.
        SourceInitialized += (_, _) => HwndSource.FromHwnd(new WindowInteropHelper(this).Handle)?.AddHook((IntPtr h, int msg, IntPtr w, IntPtr l, ref bool erledigt) =>
        {
            if (msg != 0x020E || !bild.IsMouseOver) return IntPtr.Zero; // WM_MOUSEHWHEEL
            Rollen(letzterPunkt, (int)Math.Round((short)((w.ToInt64() >> 16) & 0xFFFF) / -120.0 * 50), 0);
            erledigt = true;
            return 1;
        });
        grid.MouseMove += (_, e) =>
        {
            // Im Vollbild erscheint die Leiste nur, wenn die Maus oben an den Rand fährt.
            if (vollbild) leiste.Visibility = e.GetPosition(grid).Y < 6 || leiste.IsMouseOver ? Visibility.Visible : Visibility.Collapsed;
        };
        PreviewKeyDown += TasteRunter;
        PreviewTextInput += (_, e) =>
        {
            if (string.IsNullOrEmpty(e.Text) || e.Text == "\b" || e.Text == "\r" || e.Text == "\t" || e.Text == "\u001b") return;
            Senden(Eingabe("text", ("s", e.Text)));
            e.Handled = true;
        };
        Loaded += (_, _) => { Keyboard.Focus(grid); Verbinden(); };
        Closed += (_, _) => Beenden();
        puls = new DispatcherTimer { Interval = TimeSpan.FromSeconds(3) };
        puls.Tick += (_, _) => Senden(Eingabe("puls"));
    }

    // --- Maus: Der Dienst drüben bekommt jede Taste einzeln gedrückt und losgelassen, als hinge die Maus dort. ---

    /// <summary>Der Dienst kennt „knopf“, „relativ“ und meldet den Zeiger (Info maus=2); ältere Dienste und der Mac bekommen die einfachen Klicks.</summary>
    private volatile bool echteMaus;
    private readonly List<MouseButton> gedrueckt = new();
    /// <summary>So weit darf die Maus beim Klicken zittern (Bildpunkte hier). Das Bild ist verkleinert: Zwei Punkte hier sind drüben schnell sechs,
    /// und Windows machte aus dem Klick ein Ziehen (Schwelle 4), aus dem Doppelklick zwei einzelne.</summary>
    private const double Totbereich = 4;
    private bool imTotbereich;
    private Point druckOrt;
    private (double X, double Y) druckPunkt;
    private MouseButton druckTaste;
    private DateTime druckZeit;
    private string gesendeteMods = "";
    private bool fangHinweis;
    private string zeigerForm = "pfeil";
    private readonly DispatcherTimer nachzug;
    /// <summary>Ein Programm drüben hat den Zeiger versteckt und liest nur die Bewegung (Unreal-Ansicht, Spiele): Der Zeiger hier steht dann fest.</summary>
    private bool gefangen, fangGewuenscht;
    private PunktPx rueckkehr, mitte;

    [StructLayout(LayoutKind.Sequential)] private struct PunktPx { public int X, Y; }
    [DllImport("user32.dll")] private static extern bool GetCursorPos(out PunktPx p);
    [DllImport("user32.dll")] private static extern bool SetCursorPos(int x, int y);

    private static string Tastenname(MouseButton b) => b switch
    {
        MouseButton.Left => "links", MouseButton.Right => "rechts", MouseButton.Middle => "mitte", MouseButton.XButton1 => "x1", _ => "x2",
    };

    private string[] Zusatztasten()
    {
        var k = Keyboard.Modifiers;
        var m = new List<string>();
        if (k.HasFlag(ModifierKeys.Control)) m.Add(ziel == Fernziel.Mac ? "cmd" : "ctrl");
        if (k.HasFlag(ModifierKeys.Alt)) m.Add("alt");
        if (k.HasFlag(ModifierKeys.Shift)) m.Add("shift");
        return m.ToArray();
    }

    private void KnopfSenden(MouseButton b, bool an, (double X, double Y) p)
    {
        nachzug.Stop();
        if (gefangen) RelativSenden(sofort: true);
        if (echteMaus)
        {
            var m = an ? Zusatztasten() : Array.Empty<string>();
            if (an) gesendeteMods = string.Join("+", m);
            Senden(Eingabe("knopf", ("b", Tastenname(b)), ("an", an), ("x", p.X), ("y", p.Y), ("m", m)));
        }
        else if (b == MouseButton.Left) Senden(Eingabe(an ? "runter" : "hoch", ("x", p.X), ("y", p.Y)));
        else if (b == MouseButton.Right && !an) Senden(Eingabe("rechtsklick", ("x", p.X), ("y", p.Y)));
    }

    /// <summary>Strg, Umschalt oder Alt mitten im Ziehen gedrückt oder losgelassen: drüben nachziehen (Kopieren statt Verschieben).</summary>
    private void ModsAngleichen()
    {
        if (!echteMaus) return;
        // Auch bei gefangenem Zeiger ohne Maustaste (Umschalt zum Rennen, AltGr, Alt+Eingabe); sonst ist drüben nichts zu halten.
        var m = gedrueckt.Count > 0 || gefangen ? Zusatztasten() : Array.Empty<string>();
        var t = string.Join("+", m);
        if (t == gesendeteMods) return;
        gesendeteMods = t;
        Senden(Eingabe("mods", ("m", m)));
    }

    private void MausRunter(object sender, MouseButtonEventArgs e)
    {
        e.Handled = true;
        if (Content is UIElement flaeche) Keyboard.Focus(flaeche);
        if (fangGewuenscht && !gefangen) { letzterPunkt = Punkt(e); FangSetzen(true); }
        if (gefangen)
        {
            // Der Zeiger hier steht fest in der Bildmitte; es gilt die Stelle von vor dem Fang.
            if (!gedrueckt.Contains(e.ChangedButton)) gedrueckt.Add(e.ChangedButton);
            imTotbereich = false;
            KnopfSenden(e.ChangedButton, true, letzterPunkt);
            return;
        }
        // Der zweite Klick trifft genau dieselbe Stelle wie der erste, sonst erkennt Windows drüben keinen Doppelklick.
        var p = e.ClickCount >= 2 && e.ChangedButton == druckTaste ? druckPunkt : Punkt(e);
        druckPunkt = p; druckTaste = e.ChangedButton; druckOrt = e.GetPosition(bild); druckZeit = DateTime.UtcNow;
        letzterPunkt = p;
        if (!echteMaus && e.ChangedButton == MouseButton.Left && e.ClickCount == 2)
        {
            Senden(Eingabe("klick", ("x", p.X), ("y", p.Y), ("doppel", true)));
            return;
        }
        imTotbereich = gedrueckt.Count == 0;
        if (!gedrueckt.Contains(e.ChangedButton)) gedrueckt.Add(e.ChangedButton);
        KnopfSenden(e.ChangedButton, true, p);
        bild.CaptureMouse();
    }

    private void MausHoch(object sender, MouseButtonEventArgs e)
    {
        e.Handled = true;
        if (!gedrueckt.Remove(e.ChangedButton)) return;
        if (!gefangen) letzterPunkt = imTotbereich ? druckPunkt : Punkt(e);
        KnopfSenden(e.ChangedButton, false, letzterPunkt);
        if (gedrueckt.Count > 0) return;
        ModsAngleichen();
        imTotbereich = false;
        if (!gefangen) bild.ReleaseMouseCapture();
    }

    private void MausBewegt(object sender, MouseEventArgs e)
    {
        if (gefangen)
        {
            RelativSenden();
            return;
        }
        if (imTotbereich && gedrueckt.Count > 0)
        {
            var weg = e.GetPosition(bild) - druckOrt;
            // Wer länger hält, will ziehen: Dann zählt auch die kleinste Bewegung (ein Zeichen markieren, Regler fein stellen).
            if (Math.Abs(weg.X) < Totbereich && Math.Abs(weg.Y) < Totbereich && (DateTime.UtcNow - druckZeit).TotalMilliseconds < 500) return;
            imTotbereich = false;
        }
        letzterPunkt = Punkt(e);
        // Höchstens rund 100-mal je Sekunde; die letzte Stelle kommt über den Nachzug immer an.
        if ((DateTime.UtcNow - letzteBewegung).TotalMilliseconds >= 10) BewegungSenden();
        else if (!nachzug.IsEnabled) nachzug.Start();
    }

    private void BewegungSenden()
    {
        nachzug.Stop();
        letzteBewegung = DateTime.UtcNow;
        var ok = Senden(Eingabe(gedrueckt.Contains(MouseButton.Left) ? "ziehen" : "bewegen", ("x", letzterPunkt.X), ("y", letzterPunkt.Y)), verwerfbar: true);
        if (!ok && strom != null && !beendet) nachzug.Start(); // Rückstau: die Endlage später nachreichen
    }

    /// <summary>Weg seit der Bildmitte senden und den Zeiger dorthin zurücksetzen; bei Rückstau bleibt er stehen, der Weg geht also nicht verloren.</summary>
    private void RelativSenden(bool sofort = false)
    {
        nachzug.Stop();
        if (!GetCursorPos(out var jetzt)) return;
        int dx = jetzt.X - mitte.X, dy = jetzt.Y - mitte.Y;
        if (dx == 0 && dy == 0) return;
        if (sofort || (DateTime.UtcNow - letzteBewegung).TotalMilliseconds >= 8)
        {
            letzteBewegung = DateTime.UtcNow;
            if (Senden(Eingabe("relativ", ("dx", dx), ("dy", dy)), verwerfbar: true)) { SetCursorPos(mitte.X, mitte.Y); return; }
        }
        if (strom != null && !beendet) nachzug.Start();
    }

    private void Zentrieren()
    {
        var m = bild.PointToScreen(new Point(bild.ActualWidth / 2, bild.ActualHeight / 2));
        mitte = new PunktPx { X = (int)m.X, Y = (int)m.Y };
        SetCursorPos(mitte.X, mitte.Y);
    }

    private void Rollen((double X, double Y) p, int dx, int dy)
    {
        if (dx == 0 && dy == 0) return;
        Senden(Eingabe("scrollen", ("x", p.X), ("y", p.Y), ("dx", dx), ("dy", dy), ("m", dx != 0 ? Array.Empty<string>() : Zusatztasten())));
    }

    private void TasteLoslassen()
    {
        if (gedrueckt.Count == 0) return;
        var tasten = gedrueckt.ToArray();
        gedrueckt.Clear();
        imTotbereich = false;
        foreach (var b in tasten)
            if (echteMaus || b == MouseButton.Left) KnopfSenden(b, false, letzterPunkt);
        ModsAngleichen();
        if (!gefangen && bild.IsMouseCaptured) bild.ReleaseMouseCapture();
    }

    private void FangSetzen(bool an)
    {
        an = an && IsActive && bild.IsVisible && !beendet && (gedrueckt.Count > 0 || bild.IsMouseOver);
        if (an == gefangen) return;
        if (an)
        {
            nachzug.Stop();
            // Beim Ziehen setzt das Programm drüben den Zeiger an die Druckstelle zurück, also auch hier.
            if (gedrueckt.Count > 0)
            {
                var d = bild.PointToScreen(druckOrt);
                rueckkehr = new PunktPx { X = (int)d.X, Y = (int)d.Y };
                letzterPunkt = druckPunkt;
            }
            else
            {
                GetCursorPos(out rueckkehr);
                if (!fangHinweis) { fangHinweis = true; Meldung($"Das Programm drüben steuert jetzt mit der Maus. {(haken?.Aktiv == true ? "Strg+Alt+F11" : "Alt+Tab")} gibt sie frei."); }
            }
            gefangen = true;
            ModsAngleichen();
            Zentrieren();
            // Sonst verließe eine schnelle Bewegung das Bild, und nichts holte den Zeiger zurück.
            bild.CaptureMouse();
        }
        else
        {
            gefangen = false;
            ModsAngleichen();
            SetCursorPos(rueckkehr.X, rueckkehr.Y);
            if (gedrueckt.Count == 0 && bild.IsMouseCaptured) bild.ReleaseMouseCapture();
        }
        ZeigerZeigen();
    }

    private void ZeigerSetzen(string form, bool fang)
    {
        zeigerForm = form;
        // Nur ein neuer Fang greift von selbst; nach Alt+Tab erst wieder ein Klick ins Bild.
        var neu = fang != fangGewuenscht;
        fangGewuenscht = fang;
        if (neu) FangSetzen(fang);
        ZeigerZeigen();
    }

    private void ZeigerZeigen()
    {
        bild.Cursor = zeigerForm switch
        {
            "text" => Cursors.IBeam, "warten" => Cursors.Wait, "kreuz" => Cursors.Cross, "nwse" => Cursors.SizeNWSE, "nesw" => Cursors.SizeNESW,
            "we" => Cursors.SizeWE, "ns" => Cursors.SizeNS, "alle" => Cursors.SizeAll, "nein" => Cursors.No, "hand" => Cursors.Hand,
            "start" => Cursors.AppStarting, "weg" => fangGewuenscht && !gefangen ? Cursors.Arrow : Cursors.None, _ => Cursors.Arrow,
        };
    }

    private static Border Knopf(UIElement inhalt, Action aktion)
    {
        var b = new Border { Child = inhalt, Padding = new Thickness(10, 4, 10, 4), Margin = new Thickness(8, 0, 0, 0), CornerRadius = new CornerRadius(8), Background = new SolidColorBrush(Color.FromArgb(60, 255, 255, 255)), Cursor = Cursors.Hand };
        b.MouseLeftButtonUp += (_, e) => { aktion(); e.Handled = true; };
        return b;
    }

    private (double X, double Y) Punkt(MouseEventArgs e)
    {
        var p = e.GetPosition(bild);
        var w = Math.Max(1, bild.ActualWidth); var h = Math.Max(1, bild.ActualHeight);
        return (Math.Round(Math.Clamp(p.X / w, 0, 0.9999), 5), Math.Round(Math.Clamp(p.Y / h, 0, 0.9999), 5));
    }

    private static Dictionary<string, object?> Eingabe(string t, params (string, object?)[] felder)
    {
        var j = new Dictionary<string, object?> { ["t"] = t };
        foreach (var (k, v) in felder) j[k] = v;
        return j;
    }

    // --- Echte Tasten: gehalten wie hier, statt nur kurz getippt ---

    private volatile bool echteTasten;
    private readonly HashSet<int> tastenUnten = new();

    /// <summary>Solange eine Maustaste gedrückt oder der Zeiger gefangen ist, wird jede Taste drüben wirklich gehalten (rechte Maustaste + WASD fliegt in
    /// Unreal). F9 immer: Das Sprachfenster nimmt auf, solange die Taste unten ist. Sonst bleibt es beim Text, damit Umlaute und Akzente stimmen.</summary>
    private bool TasteHalten(Key key)
    {
        if (!echteTasten || key is Key.LeftShift or Key.RightShift or Key.LeftCtrl or Key.RightCtrl or Key.LeftAlt or Key.RightAlt or Key.LWin or Key.RWin or Key.None or Key.DeadCharProcessed or Key.ImeProcessed) return false;
        var vk = KeyInterop.VirtualKeyFromKey(key);
        if (vk is < 8 or > 254) return false;
        if (tastenUnten.Contains(vk))
        {
            // Beim Halten wiederholt Windows die Taste nur hier; F9 braucht das nicht.
            if (key != Key.F9) Senden(Eingabe("tastung", ("vk", vk), ("an", true)), verwerfbar: true);
            return true;
        }
        // Strg, Umschalt und Alt hält ModsAngleichen.
        var halten = gefangen || gedrueckt.Count > 0 || (key == Key.F9 && Keyboard.Modifiers == ModifierKeys.None);
        if (!halten) return false;
        tastenUnten.Add(vk);
        tastenWache.Start();
        if (key == Key.F9 && fernMikro) { f9Zeit = DateTime.UtcNow; MikroStarten(); }
        Senden(Eingabe("tastung", ("vk", vk), ("an", true)));
        return true;
    }

    private void TasteHoch(object sender, KeyEventArgs e)
    {
        ModsAngleichen();
        var vk = KeyInterop.VirtualKeyFromKey(e.Key == Key.System ? e.SystemKey : e.Key);
        // Ziffernblock mit Umschalt: gedrückt als „8“, losgelassen als „Pfeil hoch“.
        if (!tastenUnten.Contains(vk) && Ziffernblock.TryGetValue(vk, out var ziffer)) vk = ziffer;
        if (!tastenUnten.Remove(vk)) return;
        Senden(Eingabe("tastung", ("vk", vk), ("an", false)));
        e.Handled = true;
    }

    /// <summary>Taste ohne Num bzw. mit Umschalt → Ziffer oder Komma des Ziffernblocks.</summary>
    private static readonly Dictionary<int, int> Ziffernblock = new()
    {
        [0x2D] = 0x60, [0x23] = 0x61, [0x28] = 0x62, [0x22] = 0x63, [0x25] = 0x64, [0x0C] = 0x65, [0x27] = 0x66, [0x24] = 0x67, [0x26] = 0x68, [0x21] = 0x69, [0x2E] = 0x6E,
    };
    private readonly DispatcherTimer tastenWache = new() { Interval = TimeSpan.FromMilliseconds(150) };
    [DllImport("user32.dll")] private static extern short GetAsyncKeyState(int vk);

    /// <summary>Ging das Loslassen hier verloren (Sperrbildschirm, UAC, Fenstermenü), bliebe die Taste drüben unten.</summary>
    private void TastenPruefen()
    {
        foreach (var vk in tastenUnten.Where(v => (GetAsyncKeyState(v) & 0x8000) == 0).ToList())
        {
            tastenUnten.Remove(vk);
            Senden(Eingabe("tastung", ("vk", vk), ("an", false)));
        }
        if (tastenUnten.Count == 0) tastenWache.Stop();
    }

    private void TastenLoslassen()
    {
        foreach (var (vk, lage) in hakenUnten) Senden(Eingabe("tastung", ("vk", vk), ("an", false), ("lage", lage)));
        hakenUnten.Clear();
        foreach (var vk in tastenUnten) Senden(Eingabe("tastung", ("vk", vk), ("an", false)));
        tastenUnten.Clear();
    }

    // --- Vollbild zu einem Windows-Rechner: jede Taste wirkt nur drüben, gedrückt und losgelassen wie hier ---

    private TastenHaken? haken;
    private readonly Dictionary<int, int> hakenUnten = new();
    private bool hakenHinweis, hakenBaut;
    private readonly DispatcherTimer hakenWache = new() { Interval = TimeSpan.FromMilliseconds(250) };

    /// <summary>Setzt oder löst den Haken; im Vollbild alle 250 ms, denn Sperrbildschirm und UAC melden sich hier nicht.</summary>
    private void HakenPruefen()
    {
        if (hakenBaut) return; // sonst entstünde ein zweiter Haken, den niemand mehr löst
        if (vollbild && !beendet) hakenWache.Start(); else hakenWache.Stop();
        var soll = vollbild && !beendet && IsActive && echteTasten && ziel != Fernziel.Mac && TastenHaken.SchreibtischDa();
        if (soll == (haken != null)) return;
        if (soll)
        {
            // Bisher einzeln gehaltene Tasten zuerst lösen, ab jetzt zählt nur der Haken.
            TastenLoslassen();
            hakenBaut = true;
            try
            {
                haken = new TastenHaken(new WindowInteropHelper(this).Handle,
                    (h, vk, lage, an, wdh) => Dispatcher.BeginInvoke(DispatcherPriority.Send, () => HakenTaste(h, vk, lage, an, wdh)),
                    h => Dispatcher.BeginInvoke(DispatcherPriority.Send, () => { if (ReferenceEquals(h, haken) && vollbild) VollbildUmschalten(); }));
            }
            finally { hakenBaut = false; }
            if (!haken.Aktiv) Log("fernwartung", "Tasten lassen sich im Vollbild nicht abfangen", wo: "Fernwartung");
            else if (!hakenHinweis && bildDa)
            {
                hakenHinweis = true;
                Meldung($"Alle Tasten gehen jetzt an: {ziel.Label}. Zurück mit Strg+Alt+F11 oder der Maus am oberen Rand.");
            }
        }
        else
        {
            haken!.Dispose();
            haken = null;
            TastenLoslassen();
        }
        VollbildText();
    }

    private void HakenTaste(TastenHaken h, int vk, int lage, bool an, bool wiederholt)
    {
        if (!ReferenceEquals(h, haken)) return;
        if (!an)
        {
            if (hakenUnten.Remove(vk)) Senden(Eingabe("tastung", ("vk", vk), ("an", false), ("lage", lage)));
            return;
        }
        // Umschalt, Strg, Alt, Win und F9 (Sprachfenster) brauchen keine Wiederholung.
        if (wiederholt && vk is (>= 0xA0 and <= 0xA5) or 0x5B or 0x5C or 0x78) return;
        if (vk == 0x78 && fernMikro && !hakenUnten.Keys.Any(v => v is (>= 0xA0 and <= 0xA5) or 0x5B or 0x5C)) { f9Zeit = DateTime.UtcNow; MikroStarten(); }
        hakenUnten[vk] = lage;
        Senden(Eingabe("tastung", ("vk", vk), ("an", true), ("lage", lage)), verwerfbar: wiederholt);
    }

    private void VollbildText() =>
        vollbildText.Text = !vollbild ? "Vollbild (F11)" : haken?.Aktiv == true ? "Vollbild beenden (Strg+Alt+F11)" : "Vollbild beenden (F11)";

    // --- Mikrofon dieses Rechners für ein Programm drüben (Sprachfenster mit F9) ---

    private volatile bool fernMikro;
    private readonly object mikroSperre = new();
    private Mikrofon? mikro;
    private bool mikroGewollt;
    /// <summary>Gesprochenes, bis das Programm drüben zuhört: So fehlt die erste Silbe nicht.</summary>
    private readonly Queue<byte[]> mikroPuffer = new();
    private int mikroLauf;
    /// <summary>Letztes F9 hier: Nur dann darf der Rechner drüben das Mikrofon anfordern.</summary>
    private DateTime f9Zeit;

    /// <summary>F9 gedrückt oder drüben angefordert: aufnehmen. Fordert binnen 10 s niemand den Ton an, geht das Mikrofon wieder aus und nichts wurde gesendet.</summary>
    private void MikroStarten()
    {
        Mikrofon m;
        int lauf;
        lock (mikroSperre)
        {
            if (beendet || (mikro != null && mikroGewollt)) return;
            // Ein früheres F9 blieb ungenutzt: dessen Ton wegwerfen, die Frist neu beginnen.
            mikroPuffer.Clear();
            lauf = ++mikroLauf;
            if (mikro != null) { MikroFrist(lauf); return; }
            m = mikro = new Mikrofon();
            mikroGewollt = false;
        }
        MikroFrist(lauf);
        var wandler = new Umwandler(16000);
        m.BeiPuffer = p =>
        {
            if (wandler.Wandle(p) is not { Length: > 0 } w) return;
            var d = new byte[w.Length * 2];
            for (var i = 0; i < w.Length; i++) BinaryPrimitives.WriteInt16LittleEndian(d.AsSpan(i * 2), (short)(Math.Clamp(w[i], -1f, 1f) * 32767));
            lock (mikroSperre)
            {
                if (!ReferenceEquals(mikro, m)) return;
                mikroPuffer.Enqueue(d);
                if (mikroGewollt) while (mikroPuffer.TryDequeue(out var t)) RahmenSenden(0x13, t);
            }
        };
        Task.Run(() =>
        {
            try { m.Starten(); }
            catch (Exception ex)
            {
                Log("fernwartung", "Mikrofon für die Fernwartung nicht nutzbar", wo: "Fernwartung", fehler: ex.Message);
                Meldung($"Das Mikrofon an diesem Rechner geht nicht: {ex.Message}");
                MikroStoppen();
                RahmenSenden(0x13, Array.Empty<byte>()); // drüben gilt dann das eigene Mikrofon
                return;
            }
            // Wurde inzwischen gestoppt, bliebe das eben gestartete Mikrofon sonst offen.
            bool weg;
            lock (mikroSperre) weg = !ReferenceEquals(mikro, m);
            if (weg) m.Stoppen();
        });
    }

    private void MikroFrist(int lauf) => Task.Run(async () =>
    {
        await Task.Delay(10_000);
        bool gewollt;
        lock (mikroSperre) gewollt = mikroGewollt && lauf == mikroLauf;
        if (gewollt) await Task.Delay(100_000); // das Sprachfenster nimmt höchstens 90 s auf
        MikroStoppen(lauf);
    });

    private void MikroAngefordert(bool an)
    {
        if (!an) { MikroStoppen(); return; }
        if ((DateTime.UtcNow - f9Zeit).TotalSeconds > 15) { RahmenSenden(0x13, Array.Empty<byte>()); return; }
        bool laeuft;
        lock (mikroSperre) { laeuft = mikro != null; if (laeuft) mikroGewollt = true; }
        if (!laeuft)
        {
            MikroStarten();
            lock (mikroSperre) mikroGewollt = mikro != null;
        }
        Haupt.Post(() => { bool an2; lock (mikroSperre) an2 = mikroGewollt; mikroAnzeige.Visibility = an2 ? Visibility.Visible : Visibility.Collapsed; });
    }

    /// <summary>[lauf]: nur diese Aufnahme beenden, nicht eine inzwischen neu begonnene.</summary>
    private void MikroStoppen(int? lauf = null)
    {
        Mikrofon? m;
        lock (mikroSperre)
        {
            if (lauf != null && lauf != mikroLauf) return;
            m = mikro;
            mikro = null;
            mikroGewollt = false;
            mikroPuffer.Clear();
        }
        if (m == null) return;
        _ = m.StoppenImHintergrund();
        Haupt.Post(() => mikroAnzeige.Visibility = Visibility.Collapsed);
    }

    private static readonly Dictionary<Key, string> Sondertasten = new()
    {
        [Key.Enter] = "enter", [Key.Tab] = "tab", [Key.Back] = "zurueck", [Key.Escape] = "esc", [Key.Delete] = "entf",
        [Key.Left] = "links", [Key.Right] = "rechts", [Key.Up] = "hoch", [Key.Down] = "runter",
        [Key.Home] = "pos1", [Key.End] = "ende", [Key.PageUp] = "bildhoch", [Key.PageDown] = "bildrunter",
        [Key.F1] = "f1", [Key.F2] = "f2", [Key.F3] = "f3", [Key.F4] = "f4", [Key.F5] = "f5", [Key.F6] = "f6",
        [Key.F7] = "f7", [Key.F8] = "f8", [Key.F9] = "f9", [Key.F10] = "f10", [Key.F12] = "f12",
    };

    private void TasteRunter(object sender, KeyEventArgs e)
    {
        var key = e.Key == Key.System ? e.SystemKey : e.Key;
        var mods = Keyboard.Modifiers;
        ModsAngleichen();
        if (key == Key.F11) { if (!e.IsRepeat) VollbildUmschalten(); e.Handled = true; return; }
        if (key == Key.NumLock && haken?.Aktiv == true) { e.Handled = true; return; } // hat der Haken schon gemeldet
        if (key == Key.V && mods == (ModifierKeys.Control | ModifierKeys.Shift)) { ZwischenablageTippen(); e.Handled = true; return; }
        if (TasteHalten(key)) { e.Handled = true; return; }
        // AltGr (Strg+Alt) liefert Zeichen wie @ oder €: die kommen als Text.
        var altGr = mods.HasFlag(ModifierKeys.Control) && mods.HasFlag(ModifierKeys.Alt);
        var m = new List<string>();
        // Strg heißt am Mac Befehlstaste (Kopieren, Einfügen …); der Windows-Dienst macht daraus wieder Strg.
        if (mods.HasFlag(ModifierKeys.Control) && !altGr) m.Add(ziel == Fernziel.Mac ? "cmd" : "ctrl");
        if (mods.HasFlag(ModifierKeys.Alt) && !altGr) m.Add("alt");
        if (mods.HasFlag(ModifierKeys.Shift)) m.Add("shift");
        if (Sondertasten.TryGetValue(key, out var name))
        {
            Senden(Eingabe("taste", ("k", name), ("m", m.ToArray())));
            e.Handled = true;
            return;
        }
        var mitBefehl = m.Contains("cmd") || m.Contains("ctrl") || m.Contains("alt");
        if (!mitBefehl) return; // normale Zeichen kommen über TextInput
        string? zeichen = key switch
        {
            >= Key.A and <= Key.Z => ((char)('a' + (key - Key.A))).ToString(),
            >= Key.D0 and <= Key.D9 => ((char)('0' + (key - Key.D0))).ToString(),
            >= Key.NumPad0 and <= Key.NumPad9 => ((char)('0' + (key - Key.NumPad0))).ToString(),
            Key.Space => "leer",
            Key.OemComma => "komma",
            Key.OemPlus => "+", Key.OemMinus => "-", Key.OemPeriod => ".",
            _ => null,
        };
        if (zeichen == null) return;
        Senden(Eingabe("taste", ("k", zeichen), ("m", m.ToArray())));
        e.Handled = true;
    }

    /// <summary>Höchstens so viele Zeichen auf einmal: Größere Texte sprengen den Rahmen der Dienste oder tippen minutenlang.</summary>
    private const int MaxEinfuegen = 10_000;

    private void ZwischenablageTippen()
    {
        try
        {
            if (!Clipboard.ContainsText()) return;
            var t = Clipboard.GetText().Replace("\r\n", "\n");
            if (t.Length == 0) return;
            if (t.Length > MaxEinfuegen)
            {
                Meldung($"Die Zwischenablage ist zu lang ({t.Length:N0} Zeichen, höchstens {MaxEinfuegen:N0}). Nichts eingetippt.");
                return;
            }
            // Gehaltene Tasten machten aus dem Text sonst lauter Tastenkürzel.
            TastenLoslassen();
            if (gesendeteMods.Length > 0) { gesendeteMods = ""; Senden(Eingabe("mods", ("m", Array.Empty<string>()))); }
            Senden(Eingabe("text", ("s", t)));
        }
        catch { }
    }

    private void VollbildUmschalten()
    {
        vollbild = !vollbild;
        if (vollbild)
        {
            vorherZustand = WindowState;
            WindowState = WindowState.Normal; // sonst behält Windows die Taskleiste frei
            WindowStyle = WindowStyle.None;
            ResizeMode = ResizeMode.NoResize;
            WindowState = WindowState.Maximized;
            leiste.Visibility = Visibility.Collapsed;
        }
        else
        {
            WindowStyle = WindowStyle.SingleBorderWindow;
            ResizeMode = ResizeMode.CanResize;
            WindowState = vorherZustand == WindowState.Maximized ? WindowState.Maximized : WindowState.Normal;
            leiste.Visibility = Visibility.Visible;
            FangSetzen(false); // sonst bliebe der Zeiger gefangen und die Leiste unerreichbar
        }
        VollbildText();
        HakenPruefen();
    }

    private void Zeige(string? text) => Haupt.Post(() =>
    {
        status.Text = text ?? "";
        status.Visibility = string.IsNullOrEmpty(text) ? Visibility.Collapsed : Visibility.Visible;
    });

    /// <summary>Kurze Meldung über dem Bild; verschwindet nach 4 s, aber nur, wenn inzwischen nichts anderes (etwa ein Verbindungsfehler) dort steht.</summary>
    private void Meldung(string t)
    {
        Zeige(t);
        _ = Task.Delay(4000).ContinueWith(_ => Haupt.Post(() =>
        {
            if (bildDa && !verbindungWeg && status.Text == t) Zeige(null);
        }));
    }

    private volatile bool verbindungWeg;
    private volatile bool infoErhalten;

    private void Verbinden()
    {
        var token = Fernwartung.Token();
        if (Dekoder.FfmpegFehlt())
        {
            Zeige("ffmpeg fehlt auf diesem Rechner (winget install Gyan.FFmpeg). Ohne ffmpeg kann Jarvis das Bild nicht anzeigen.");
            return;
        }
        Task.Run(async () =>
        {
            var verbunden = false;
            var c = new TcpClient { NoDelay = true, ReceiveBufferSize = 1 << 20 };
            // Stockt der Tunnel, bricht das Senden nach 5 s ab und beendet die Sitzung, statt Fäden zu blockieren.
            c.Client.SendTimeout = 5000;
            client = c;
            try
            {
                using (var cts = new CancellationTokenSource(8000)) await c.ConnectAsync(ziel.Adresse, ziel.Port, cts.Token);
                verbunden = true;
                var s = c.GetStream();
                strom = s;
                _ = Task.Run(() => Schreiben(s));
                Senden(new Dictionary<string, object?> { ["token"] = token, ["maus"] = 2, ["mikro"] = 1 }, 0x10);
                Senden(Eingabe("schluesselbild"));
                Haupt.Post(() => { if (!beendet) puls.Start(); });
                Log("fernwartung", $"Fernwartung zu {ziel.Label} verbunden", wo: "Fernwartung");
                await Lesen(s);
            }
            catch (Exception ex)
            {
                if (beendet) return;
                verbindungWeg = true;
                Log("fernwartung", $"Fernwartung zu {ziel.Label} beendet", wo: "Fernwartung", fehler: ex.Message);
                Zeige(!verbunden ? $"{ziel.Label} ist nicht erreichbar (Tunnel, Rechner aus oder Fernsteuerungsdienst aus)."
                    : ex is EndOfStreamException && !infoErhalten ? $"{ziel.Label} hat die Anmeldung abgelehnt oder die Verbindung sofort beendet (Zugang in SK/Jarvis/fernsteuerung-token.txt prüfen)."
                    : ex is EndOfStreamException ? $"{ziel.Label} hat die Verbindung beendet."
                    : $"Verbindung zu {ziel.Dativ} unterbrochen: {ex.Message}");
            }
            finally
            {
                // Sonst hielte drüben eine tote Sitzung den Rechner wach und sperrte das Handy aus.
                ausgang.Writer.TryComplete();
                echteTasten = false; fernMikro = false; // sonst öffnete F9 nach dem Ende weiter das Mikrofon
                MikroStoppen();
                Haupt.Post(() => { puls.Stop(); tastenUnten.Clear(); hakenUnten.Clear(); HakenPruefen(); ZeigerSetzen("pfeil", false); });
                try { c.Close(); } catch { }
                lock (dekoderSperre) { dekoder?.Dispose(); dekoder = null; }
            }
        });
    }

    /// <summary>Der eine Schreiber: Rahmen in Reihenfolge; Mausbewegungen fallen bei Rückstau weg.</summary>
    private async Task Schreiben(NetworkStream s)
    {
        try
        {
            await foreach (var (rahmen, _) in ausgang.Reader.ReadAllAsync())
            {
                Interlocked.Decrement(ref wartend);
                s.Write(rahmen);
            }
        }
        catch
        {
            // Senden stockt (Zeitlimit) oder die Verbindung ist zu: Lesen endet mit, die Sitzung wird sauber beendet.
            try { client?.Close(); } catch { }
        }
    }

    private readonly object dekoderSperre = new();

    private async Task Lesen(NetworkStream s)
    {
        var kopf = new byte[5];
        while (!beendet)
        {
            await s.ReadExactlyAsync(kopf);
            var typ = kopf[0];
            var n = BinaryPrimitives.ReadInt32BigEndian(kopf.AsSpan(1));
            if (n < 0 || n > 20_000_000) throw new IOException($"Rahmen zu groß: {n}");
            var daten = new byte[n];
            await s.ReadExactlyAsync(daten);
            try { Verarbeiten(typ, daten); }
            catch (Exception ex) when (ex is JsonException or InvalidOperationException or FormatException)
            {
                // Ein unlesbarer Zustand oder eine Meldung beendet die Sitzung nicht.
                Log("fernwartung", "Unlesbarer Rahmen übersprungen", wo: "Fernwartung", fehler: ex.Message);
            }
        }
    }

    private static int Zahl(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number && v.TryGetDouble(out var d) ? (int)Math.Round(d) : 0;

    private void Verarbeiten(byte typ, byte[] daten)
    {
        switch (typ)
        {
            case 0x01:
                {
                    infoErhalten = true;
                    using var d = JsonDocument.Parse(daten);
                    echteMaus = Zahl(d.RootElement, "maus") >= 2;
                    echteTasten = Zahl(d.RootElement, "tasten") >= 1;
                    fernMikro = Zahl(d.RootElement, "mikro") >= 1;
                    Haupt.Post(HakenPruefen);
                    var w = Zahl(d.RootElement, "w");
                    var h = Zahl(d.RootElement, "h");
                    var ok = !d.RootElement.TryGetProperty("ok", out var oe) || oe.ValueKind != JsonValueKind.False;
                    if (!ok)
                    {
                        // Das nächste Bild blendet den Hinweis wieder aus.
                        bildDa = false;
                        Zeige($"{ziel.Label}: Bildschirm aus oder nicht aufnehmbar – wird geweckt …");
                    }
                    if (w > 0 && h > 0 && w <= 8192 && h <= 8192 && (w != breite || h != hoehe))
                    {
                        breite = w; hoehe = h;
                        lock (dekoderSperre)
                        {
                            dekoder?.Dispose();
                            dekoder = beendet ? null : new Dekoder(w, h, BildZeigen, () => Senden(Eingabe("schluesselbild")), Zeige);
                        }
                    }
                    break;
                }
            case 0x02:
                lock (dekoderSperre) dekoder?.Bild(daten);
                break;
            case 0x03:
                {
                    using var d = JsonDocument.Parse(daten);
                    var gesperrt = d.RootElement.TryGetProperty("gesperrt", out var g) && g.ValueKind == JsonValueKind.True;
                    Haupt.Post(() => Title = $"Fernwartung – {ziel.Label}{(gesperrt ? " (gesperrt)" : "")}");
                    break;
                }
            case 0x08:
                {
                    using var d = JsonDocument.Parse(daten);
                    MikroAngefordert(d.RootElement.TryGetProperty("mikro", out var an) && an.ValueKind == JsonValueKind.True);
                    break;
                }
            case 0x07:
                {
                    using var d = JsonDocument.Parse(daten);
                    var form = d.RootElement.TryGetProperty("zeiger", out var z) && z.ValueKind == JsonValueKind.String ? z.GetString() ?? "" : "";
                    var fang = d.RootElement.TryGetProperty("gefangen", out var f) && f.ValueKind == JsonValueKind.True;
                    Haupt.Post(() => ZeigerSetzen(form, fang));
                    break;
                }
            case 0x04:
                {
                    using var d = JsonDocument.Parse(daten);
                    if (d.RootElement.TryGetProperty("meldung", out var m) && m.ValueKind == JsonValueKind.String && m.GetString() is { Length: > 0 } t)
                        Meldung(t);
                    break;
                }
        }
    }

    private WriteableBitmap? wb;
    private volatile bool bildDa;
    private int zeichnetGerade;

    /// <summary>Vom Dekoderfaden: nur das neueste Bild zeichnen, ältere fallen weg, wenn die Oberfläche hinterherhinkt.
    /// true = angenommen; der Puffer gehört dann bis zum Ende des Zeichnens der Oberfläche.</summary>
    private bool BildZeigen(byte[] bgra, int w, int h)
    {
        if (Interlocked.Exchange(ref zeichnetGerade, 1) == 1) return false;
        var d = Haupt.D;
        if (d == null) { Interlocked.Exchange(ref zeichnetGerade, 0); return false; }
        d.BeginInvoke(() =>
        {
            try
            {
                if (beendet) return;
                if (wb == null || wb.PixelWidth != w || wb.PixelHeight != h)
                {
                    wb = new WriteableBitmap(w, h, 96, 96, PixelFormats.Bgr32, null);
                    bild.Source = wb;
                }
                wb.WritePixels(new Int32Rect(0, 0, w, h), bgra, w * 4, 0);
                if (!bildDa) { bildDa = true; if (!verbindungWeg) Zeige(null); }
            }
            finally { Interlocked.Exchange(ref zeichnetGerade, 0); }
        }, DispatcherPriority.Render);
        return true;
    }

    /// <summary>false = nicht angenommen (keine Verbindung oder verwerfbar bei Rückstau).</summary>
    private bool Senden(Dictionary<string, object?> j, byte typ = 0x11, bool verwerfbar = false)
    {
        if (strom == null || beendet) return false;
        // Rückstau (Tunnel stockt): Mausbewegungen verwerfen, Klicks und Tasten behalten.
        if (verwerfbar && Volatile.Read(ref wartend) > 20) return false;
        return RahmenSenden(typ, JsonSerializer.SerializeToUtf8Bytes(j), verwerfbar);
    }

    private bool RahmenSenden(byte typ, byte[] nutz, bool verwerfbar = false)
    {
        if (strom == null || beendet) return false;
        var rahmen = new byte[5 + nutz.Length];
        rahmen[0] = typ;
        BinaryPrimitives.WriteInt32BigEndian(rahmen.AsSpan(1), nutz.Length);
        nutz.CopyTo(rahmen, 5);
        if (!ausgang.Writer.TryWrite((rahmen, verwerfbar))) return false;
        Interlocked.Increment(ref wartend);
        return true;
    }

    private void Beenden()
    {
        TastenLoslassen();
        beendet = true;
        HakenPruefen();
        MikroStoppen();
        puls.Stop();
        ausgang.Writer.TryComplete();
        // Das Schließen beendet das Lesen; dessen finally räumt den Dekoder im Hintergrund weg (nie auf dem Oberflächenfaden auf die Sperre warten).
        try { client?.Close(); } catch { }
    }

    /// <summary>H.264 (Annex B) → ffmpeg → rohe BGRA-Bilder. Startet erst mit einem Schlüsselbild; bei Fehlern frisch und mit neuem Schlüsselbild.
    /// Alle Aufrufe kommen unter der dekoderSperre des Fensters, Starten und Beenden können sich also nicht überholen.</summary>
    private sealed class Dekoder : IDisposable
    {
        private readonly int w, h;
        private readonly Func<byte[], int, int, bool> ausgabe;
        private readonly Action schluesselbildHolen;
        private readonly Action<string?> zeige;
        private Process? ffmpeg;
        private bool wartetAufSchluessel = true;
        private int fehlstarts;
        private volatile bool aus;
        /// <summary>Access Unit Delimiter: schließt das Bild im h264-Zerleger von ffmpeg sofort ab. Ohne ihn hinge das letzte Bild fest,
        /// bis das nächste kommt; der Mac schickt bei ruhigem Bildschirm aber keins.</summary>
        private static readonly byte[] Trenner = { 0, 0, 0, 1, 9, 0xF0 };

        public Dekoder(int w, int h, Func<byte[], int, int, bool> ausgabe, Action schluesselbildHolen, Action<string?> zeige)
        {
            this.w = w; this.h = h; this.ausgabe = ausgabe; this.schluesselbildHolen = schluesselbildHolen; this.zeige = zeige;
            schluesselbildHolen();
        }

        private static string Ffmpeg()
        {
            var e = Environment.GetEnvironmentVariable("FERNSTEUERUNG_FFMPEG");
            if (!string.IsNullOrEmpty(e)) return e;
            var winget = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Microsoft", "WinGet", "Links", "ffmpeg.exe");
            if (File.Exists(winget)) return winget;
            foreach (var ordner in (Environment.GetEnvironmentVariable("PATH") ?? "").Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries))
            {
                try { var p = Path.Combine(ordner.Trim('"'), "ffmpeg.exe"); if (File.Exists(p)) return p; } catch { }
            }
            return "";
        }

        public static bool FfmpegFehlt() => Ffmpeg().Length == 0;

        private Process Starten()
        {
            // Kleine Probe und feste Bildrate, sonst wartet ffmpeg Sekunden auf Daten; nobuffer/low_delay liefern bei diesem Strom gar nichts.
            var psi = new ProcessStartInfo(Ffmpeg(),
                $"-hide_banner -loglevel error -nostats -threads 1 -probesize 32768 -analyzeduration 0 -f h264 -framerate 30 -i pipe:0 -fps_mode passthrough -vf scale={w}:{h} -pix_fmt bgra -f rawvideo pipe:1")
            {
                UseShellExecute = false, CreateNoWindow = true, RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true,
            };
            var p = Process.Start(psi) ?? throw new IOException("ffmpeg startet nicht");
            p.ErrorDataReceived += (_, _) => { };
            p.BeginErrorReadLine();
            var t = new Thread(() => AusgabeLesen(p)) { IsBackground = true, Name = "Fernwartung-Bilder" };
            t.Start();
            return p;
        }

        private void AusgabeLesen(Process p)
        {
            // Zwei Puffer im Wechsel statt eines neuen je Bild (je Bild mehrere MB auf dem Large Object Heap):
            // Die Oberfläche hält höchstens einen, der andere wird gefüllt.
            var groesse = w * h * 4;
            var puffer = new[] { new byte[groesse], new byte[groesse] };
            var i = 0;
            try
            {
                var s = p.StandardOutput.BaseStream;
                while (!aus)
                {
                    s.ReadExactly(puffer[i]);
                    if (ausgabe(puffer[i], w, h)) i ^= 1;
                }
            }
            catch { }
        }

        public void Bild(byte[] d)
        {
            if (aus) return;
            if (ffmpeg != null && ffmpeg.HasExited)
            {
                // Ein frischer Dekoder braucht SPS/PPS und ein Schlüsselbild, sonst bleibt das Bild lange grau.
                Neustart("ffmpeg beendet");
                return;
            }
            if (wartetAufSchluessel)
            {
                if (!HatSchluesselbild(d)) return;
                wartetAufSchluessel = false;
            }
            try
            {
                ffmpeg ??= Starten();
                var ein = ffmpeg.StandardInput.BaseStream;
                ein.Write(d);
                ein.Write(Trenner);
                ein.Flush();
                fehlstarts = 0;
            }
            catch (Exception ex) { Neustart(ex.Message); }
        }

        private void Neustart(string grund)
        {
            Stoppen();
            wartetAufSchluessel = true;
            if (++fehlstarts > 3)
            {
                aus = true;
                Log("fernwartung", "Dekoder aufgegeben", wo: "Fernwartung", fehler: grund);
                zeige($"Das Bild lässt sich nicht dekodieren (ffmpeg: {grund}). Fenster schließen und neu öffnen.");
                return;
            }
            Log("fernwartung", "Dekoder neu gestartet", wo: "Fernwartung", fehler: grund);
            schluesselbildHolen();
        }

        /// <summary>NAL-Typ 5 (IDR) im Anfang des Rahmens; SPS/PPS stehen davor.</summary>
        private static bool HatSchluesselbild(byte[] d)
        {
            var ende = Math.Min(d.Length - 4, 512);
            for (var i = 0; i < ende; i++)
                if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 0 && d[i + 3] == 1 && (d[i + 4] & 0x1f) == 5) return true;
            return false;
        }

        private void Stoppen()
        {
            var p = ffmpeg; ffmpeg = null;
            if (p == null) return;
            try { p.StandardInput.Close(); } catch { }
            try { if (!p.HasExited) p.Kill(); } catch { }
            p.Dispose();
        }

        public void Dispose() { aus = true; Stoppen(); }
    }
}

/// <summary>Die Server-Konsole (OpenLauncherServer/web) wie ServerKonsoleActivity.kt: Anmeldung per POST mit dem Fernsteuerungs-Zugang.</summary>
public sealed class ServerKonsoleFenster : Window
{
    private readonly WebView2 web = new() { CreationProperties = new CoreWebView2CreationProperties { UserDataFolder = Path.Combine(Pfade.Unterstuetzung, "WebView2") } };
    private bool vollbild;
    private WindowState vorher;

    public ServerKonsoleFenster(Fernziel z)
    {
        Title = $"Fernwartung – {z.Label}";
        Width = 1200; Height = 820;
        Background = Brushes.Black;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        Content = web;
        var adresse = $"http://{z.Adresse}:{z.Port}";
        Loaded += async (_, _) =>
        {
            try
            {
                await web.EnsureCoreWebView2Async();
                var koerper = Encoding.UTF8.GetBytes("token=" + Uri.EscapeDataString(Fernwartung.Token()));
                var anfrage = web.CoreWebView2.Environment.CreateWebResourceRequest($"{adresse}/anmelden", "POST", new MemoryStream(koerper), "Content-Type: application/x-www-form-urlencoded");
                web.CoreWebView2.NavigateWithWebResourceRequest(anfrage);
            }
            catch (Exception ex)
            {
                Content = Tx($"Die Server-Konsole lässt sich nicht öffnen: {ex.Message}", 14, null, Farbe.Weiss);
            }
        };
        PreviewKeyDown += (_, e) =>
        {
            if (e.Key != Key.F11) return;
            e.Handled = true;
            vollbild = !vollbild;
            if (vollbild) { vorher = WindowState; WindowState = WindowState.Normal; WindowStyle = WindowStyle.None; WindowState = WindowState.Maximized; }
            else { WindowStyle = WindowStyle.SingleBorderWindow; WindowState = vorher; }
        };
        Closed += (_, _) => { try { web.Dispose(); } catch { } };
    }
}
