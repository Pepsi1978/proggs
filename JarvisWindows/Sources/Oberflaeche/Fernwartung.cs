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
        return Alle.FirstOrDefault(z => z.Kennung == k || z.Label.ToLowerInvariant() == k
            || (k.Contains("mac") && z == Mac) || ((k.Contains("hosting") || k.Contains("server")) && z == Server)
            || (k.Contains("power") && z == Power) || ((k.Contains("rog") || k.Contains("strix")) && z == Strix) || ((k.Contains("hp") || k.Contains("laptop")) && z == Hp));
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

    /// <summary>Gemeinsamer Zugang der Fernsteuerungsdienste (wie fernsteuerung-token.txt am Handy); einmal aus ~/SK übernommen, danach aus dem Tresor.</summary>
    public static string Token()
    {
        var t = Tresor.Lade<string>("fernsteuerung") ?? "";
        if (t.Length == 0)
        {
            try { t = File.ReadAllText(Pfade.Sk("Jarvis/fernsteuerung-token.txt")).Trim(); } catch { }
            if (t.Length > 0) Tresor.Sichere(t, "fernsteuerung");
        }
        if (t.Length > 0) Geheimnisse.Setzen("fernsteuerung", new[] { t });
        return t;
    }

    /// <summary>Öffnet die Fernwartung zum Ziel (Server: Konsole). Gibt eine Fehlermeldung zurück oder null.</summary>
    public string? Oeffnen(Fernziel z)
    {
        Offen = false;
        if (Token().Length == 0) return $"Der Zugang zu {z.Dativ} fehlt (SK/Jarvis/fernsteuerung-token.txt).";
        Haupt.Post(() =>
        {
            Window f = z.Konsole ? new ServerKonsoleFenster(z) : new FernFenster(z);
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
    private readonly object sendeSperre = new();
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
            Senden(Eingabe(linksGedrueckt ? "ziehen" : "bewegen", ("x", x), ("y", y)));
        };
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

    private void ZwischenablageTippen()
    {
        try
        {
            if (!Clipboard.ContainsText()) return;
            var t = Clipboard.GetText();
            if (t.Length > 0) Senden(Eingabe("text", ("s", t.Replace("\r\n", "\n"))));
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

    private void Verbinden()
    {
        var token = Fernwartung.Token();
        Task.Run(async () =>
        {
            var verbunden = false;
            try
            {
                var c = new TcpClient { NoDelay = true, ReceiveBufferSize = 1 << 20 };
                client = c;
                using (var cts = new CancellationTokenSource(8000)) await c.ConnectAsync(ziel.Adresse, ziel.Port, cts.Token);
                verbunden = true;
                strom = c.GetStream();
                Senden(new Dictionary<string, object?> { ["token"] = token }, 0x10);
                Senden(Eingabe("schluesselbild"));
                Haupt.Post(() => puls.Start());
                Log("fernwartung", $"Fernwartung zu {ziel.Label} verbunden", wo: "Fernwartung");
                await Lesen(strom);
                if (!beendet) Zeige($"{ziel.Label} hat die Verbindung beendet.");
            }
            catch (Exception ex)
            {
                if (beendet) return;
                Log("fernwartung", $"Fernwartung zu {ziel.Label} beendet", wo: "Fernwartung", fehler: ex.Message);
                Zeige(verbunden ? $"Verbindung zu {ziel.Dativ} unterbrochen: {ex.Message}" : $"{ziel.Label} ist nicht erreichbar (Tunnel, Rechner aus oder Fernsteuerungsdienst aus).");
            }
        });
    }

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
            switch (typ)
            {
                case 0x01:
                    {
                        using var d = JsonDocument.Parse(daten);
                        var w = d.RootElement.TryGetProperty("w", out var we) ? we.GetInt32() : 0;
                        var h = d.RootElement.TryGetProperty("h", out var he) ? he.GetInt32() : 0;
                        var ok = !d.RootElement.TryGetProperty("ok", out var oe) || oe.ValueKind != JsonValueKind.False;
                        if (!ok) Zeige($"{ziel.Label}: Bildschirm aus oder nicht aufnehmbar – wird geweckt …");
                        if (w > 0 && h > 0 && (w != breite || h != hoehe))
                        {
                            breite = w; hoehe = h;
                            dekoder?.Dispose();
                            dekoder = new Dekoder(w, h, BildZeigen, () => Senden(Eingabe("schluesselbild")));
                        }
                        break;
                    }
                case 0x02:
                    dekoder?.Bild(daten);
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
                        if (d.RootElement.TryGetProperty("meldung", out var m) && m.GetString() is { Length: > 0 } t)
                        {
                            Zeige(t);
                            _ = Task.Delay(4000).ContinueWith(_ => { if (bildDa) Zeige(null); });
                        }
                        break;
                    }
            }
        }
    }

    private WriteableBitmap? wb;
    private volatile bool bildDa;
    private int zeichnetGerade;

    /// <summary>Vom Dekoderfaden: nur das neueste Bild zeichnen, ältere fallen weg, wenn die Oberfläche hinterherhinkt.</summary>
    private void BildZeigen(byte[] bgra, int w, int h)
    {
        if (Interlocked.Exchange(ref zeichnetGerade, 1) == 1) return;
        Haupt.D?.BeginInvoke(() =>
        {
            try
            {
                if (wb == null || wb.PixelWidth != w || wb.PixelHeight != h)
                {
                    wb = new WriteableBitmap(w, h, 96, 96, PixelFormats.Bgr32, null);
                    bild.Source = wb;
                }
                wb.WritePixels(new Int32Rect(0, 0, w, h), bgra, w * 4, 0);
                if (!bildDa) { bildDa = true; Zeige(null); }
            }
            finally { Interlocked.Exchange(ref zeichnetGerade, 0); }
        }, DispatcherPriority.Render);
    }

    private void Senden(Dictionary<string, object?> j, byte typ = 0x11)
    {
        var s = strom;
        if (s == null || beendet) return;
        var nutz = JsonSerializer.SerializeToUtf8Bytes(j);
        var rahmen = new byte[5 + nutz.Length];
        rahmen[0] = typ;
        BinaryPrimitives.WriteInt32BigEndian(rahmen.AsSpan(1), nutz.Length);
        nutz.CopyTo(rahmen, 5);
        Task.Run(() =>
        {
            try { lock (sendeSperre) s.Write(rahmen); } catch { }
        });
    }

    private void Beenden()
    {
        beendet = true;
        puls.Stop();
        try { client?.Close(); } catch { }
        dekoder?.Dispose();
    }

    /// <summary>H.264 (Annex B) → ffmpeg → rohe BGRA-Bilder. Startet erst mit einem Schlüsselbild; bei Fehlern frisch und mit neuem Schlüsselbild.</summary>
    private sealed class Dekoder : IDisposable
    {
        private readonly int w, h;
        private readonly Action<byte[], int, int> ausgabe;
        private readonly Action schluesselbildHolen;
        private Process? ffmpeg;
        private bool wartetAufSchluessel = true;
        private volatile bool aus;

        public Dekoder(int w, int h, Action<byte[], int, int> ausgabe, Action schluesselbildHolen)
        {
            this.w = w; this.h = h; this.ausgabe = ausgabe; this.schluesselbildHolen = schluesselbildHolen;
            schluesselbildHolen();
        }

        private static string Ffmpeg()
        {
            var e = Environment.GetEnvironmentVariable("FERNSTEUERUNG_FFMPEG");
            if (!string.IsNullOrEmpty(e)) return e;
            var winget = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Microsoft", "WinGet", "Links", "ffmpeg.exe");
            return File.Exists(winget) ? winget : "ffmpeg";
        }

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
            var groesse = w * h * 4;
            try
            {
                var s = p.StandardOutput.BaseStream;
                while (!aus)
                {
                    var puffer = new byte[groesse];
                    s.ReadExactly(puffer);
                    ausgabe(puffer, w, h);
                }
            }
            catch { }
        }

        public void Bild(byte[] d)
        {
            if (aus) return;
            if (wartetAufSchluessel)
            {
                if (!HatSchluesselbild(d)) return;
                wartetAufSchluessel = false;
            }
            try
            {
                if (ffmpeg == null || ffmpeg.HasExited) ffmpeg = Starten();
                ffmpeg.StandardInput.BaseStream.Write(d);
                ffmpeg.StandardInput.BaseStream.Flush();
            }
            catch (Exception ex)
            {
                Log("fernwartung", "Dekoder neu gestartet", wo: "Fernwartung", fehler: ex.Message);
                Stoppen();
                wartetAufSchluessel = true;
                schluesselbildHolen();
            }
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
