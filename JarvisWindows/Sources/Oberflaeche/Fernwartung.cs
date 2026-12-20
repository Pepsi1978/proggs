using System.Buffers.Binary;
using System.Diagnostics;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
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

/// <summary>Fernwartung wie am Handy: Knopf über „Neue Session“, Auswahl der Rechner, Live-Bild mit Maus und Tastatur, Vollbild mit F11.</summary>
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
    private readonly TextBlock status;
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
    private bool linksGedrueckt;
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
        grid.Children.Add(leiste);
        Content = grid;

        bild.MouseLeftButtonDown += (_, e) =>
        {
            Keyboard.Focus(grid);
            var (x, y) = Punkt(e);
            letzterPunkt = (x, y);
            if (e.ClickCount == 2) { Senden(Eingabe("klick", ("x", x), ("y", y), ("doppel", true))); e.Handled = true; return; }
            linksGedrueckt = true;
            bild.CaptureMouse();
            Senden(Eingabe("runter", ("x", x), ("y", y)));
            e.Handled = true;
        };
        bild.MouseLeftButtonUp += (_, e) =>
        {
            if (!linksGedrueckt) return;
            linksGedrueckt = false;
            bild.ReleaseMouseCapture();
            var (x, y) = Punkt(e);
            Senden(Eingabe("hoch", ("x", x), ("y", y)));
        };
        bild.MouseRightButtonUp += (_, e) => { var (x, y) = Punkt(e); Senden(Eingabe("rechtsklick", ("x", x), ("y", y))); e.Handled = true; };
        bild.MouseMove += (_, e) =>
        {
            if ((DateTime.UtcNow - letzteBewegung).TotalMilliseconds < 25) return;
            letzteBewegung = DateTime.UtcNow;
            var (x, y) = Punkt(e);
            letzterPunkt = (x, y);
            Senden(Eingabe(linksGedrueckt ? "ziehen" : "bewegen", ("x", x), ("y", y)), verwerfbar: true);
        };
        // Geht der Fang verloren (Alt+Tab, Windows-Taste, UAC mitten im Ziehen), bleibt die Taste drüben sonst gedrückt.
        bild.LostMouseCapture += (_, _) => TasteLoslassen();
        Deactivated += (_, _) => TasteLoslassen();
        bild.MouseWheel += (_, e) =>
        {
            var (x, y) = Punkt(e);
            // 120 = eine Rastung, etwa 50 Bildpunkte; positiv = nach oben wie am Handy.
            var weg = (int)Math.Round(e.Delta / 120.0 * 50);
            Senden(Keyboard.Modifiers.HasFlag(ModifierKeys.Shift) ? Eingabe("scrollen", ("x", x), ("y", y), ("dx", weg), ("dy", 0)) : Eingabe("scrollen", ("x", x), ("y", y), ("dx", 0), ("dy", weg)));
            e.Handled = true;
        };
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

    private void TasteLoslassen()
    {
        if (!linksGedrueckt) return;
        linksGedrueckt = false;
        Senden(Eingabe("hoch", ("x", letzterPunkt.X), ("y", letzterPunkt.Y)));
    }

    private static Border Knopf(UIElement inhalt, Action aktion)
    {
        var b = new Border { Child = inhalt, Padding = new Thickness(10, 4, 10, 4), Margin = new Thickness(8, 0, 0, 0), CornerRadius = new CornerRadius(8), Background = new SolidColorBrush(Color.FromArgb(60, 255, 255, 255)), Cursor = Cursors.Hand };
        b.MouseLeftButtonUp += (_, e) => { aktion(); e.Handled = true; };
        return b;
    }

    private (double, double) Punkt(MouseEventArgs e)
    {
        var p = e.GetPosition(bild);
        var w = Math.Max(1, bild.ActualWidth); var h = Math.Max(1, bild.ActualHeight);
        return (Math.Round(Math.Clamp(p.X / w, 0, 0.9999), 4), Math.Round(Math.Clamp(p.Y / h, 0, 0.9999), 4));
    }

    private static Dictionary<string, object?> Eingabe(string t, params (string, object?)[] felder)
    {
        var j = new Dictionary<string, object?> { ["t"] = t };
        foreach (var (k, v) in felder) j[k] = v;
        return j;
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
        if (key == Key.F11) { VollbildUmschalten(); e.Handled = true; return; }
        if (key == Key.V && mods == (ModifierKeys.Control | ModifierKeys.Shift)) { ZwischenablageTippen(); e.Handled = true; return; }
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
            vollbildText.Text = "Vollbild beenden (F11)";
        }
        else
        {
            WindowStyle = WindowStyle.SingleBorderWindow;
            ResizeMode = ResizeMode.CanResize;
            WindowState = vorherZustand == WindowState.Maximized ? WindowState.Maximized : WindowState.Normal;
            leiste.Visibility = Visibility.Visible;
            vollbildText.Text = "Vollbild (F11)";
        }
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
                Senden(new Dictionary<string, object?> { ["token"] = token }, 0x10);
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
                Haupt.Post(() => puls.Stop());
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

    private void Senden(Dictionary<string, object?> j, byte typ = 0x11, bool verwerfbar = false)
    {
        if (strom == null || beendet) return;
        // Rückstau (Tunnel stockt): Mausbewegungen verwerfen, Klicks und Tasten behalten.
        if (verwerfbar && Volatile.Read(ref wartend) > 20) return;
        var nutz = JsonSerializer.SerializeToUtf8Bytes(j);
        var rahmen = new byte[5 + nutz.Length];
        rahmen[0] = typ;
        BinaryPrimitives.WriteInt32BigEndian(rahmen.AsSpan(1), nutz.Length);
        nutz.CopyTo(rahmen, 5);
        if (ausgang.Writer.TryWrite((rahmen, verwerfbar))) Interlocked.Increment(ref wartend);
    }

    private void Beenden()
    {
        beendet = true;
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
