using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;

namespace DmzKarte;

public static class Program
{
    [STAThread]
    public static void Main()
    {
        var app = new Application { ShutdownMode = ShutdownMode.OnMainWindowClose };
        app.Run(new MainWindow());
    }
}

public sealed class MainWindow : Window
{
    private readonly WebView2 _web = new();

    private static string Version
    {
        get
        {
            var v = Assembly.GetExecutingAssembly().GetName().Version;
            return v == null ? "?" : $"{v.Major}.{v.Minor}.{v.Build}";
        }
    }

    private static string BuildStamp =>
        Assembly.GetExecutingAssembly().GetCustomAttributes<AssemblyMetadataAttribute>()
            .FirstOrDefault(a => a.Key == "BuildTimestamp")?.Value ?? "";

    public MainWindow()
    {
        Title = $"DMZ-Karte  ·  v{Version}";
        Width = 1600;
        Height = 1000;
        MinWidth = 900;
        MinHeight = 600;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        WindowState = WindowState.Maximized;
        Background = new SolidColorBrush(Color.FromRgb(0x0b, 0x0f, 0x12));
        _web.DefaultBackgroundColor = System.Drawing.Color.FromArgb(0x0b, 0x0f, 0x12);
        Content = _web;
        Loaded += async (_, _) => await InitAsync();
    }

    private async Task InitAsync()
    {
        try
        {
            var dataDir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "DmzKarte", "WebView2");
            var env = await CoreWebView2Environment.CreateAsync(null, dataDir);
            await _web.EnsureCoreWebView2Async(env);

            var core = _web.CoreWebView2;
            var webDir = Path.Combine(AppContext.BaseDirectory, "web");
            core.SetVirtualHostNameToFolderMapping("dmz.karte", webDir, CoreWebView2HostResourceAccessKind.Allow);
            core.Settings.IsZoomControlEnabled = false;
            core.Settings.IsStatusBarEnabled = false;
            core.Settings.AreDefaultContextMenusEnabled = false;
            core.Settings.IsPinchZoomEnabled = false;

            // Quellen-Links öffnen im Standardbrowser, nie in der App.
            core.NewWindowRequested += (_, e) =>
            {
                e.Handled = true;
                OpenExternal(e.Uri);
            };
            core.NavigationStarting += (_, e) =>
            {
                if (!e.Uri.StartsWith("https://dmz.karte/", StringComparison.OrdinalIgnoreCase)
                    && !e.Uri.StartsWith("blob:", StringComparison.OrdinalIgnoreCase)
                    && !e.Uri.StartsWith("data:", StringComparison.OrdinalIgnoreCase))
                {
                    e.Cancel = true;
                    OpenExternal(e.Uri);
                }
            };

            // „Aus dem Spiel aufnehmen“: App kurz minimieren, dann den Bildschirm unter dem Mauszeiger fotografieren.
            // Nur ein normales Bildschirmfoto – keine Spieldateien, kein Zugriff auf den Spielprozess.
            core.WebMessageReceived += async (_, e) =>
            {
                if (!e.Source.StartsWith("https://dmz.karte/", StringComparison.OrdinalIgnoreCase)) return;
                string msg;
                try { msg = e.TryGetWebMessageAsString(); } catch { return; }
                if (msg == "fullscreen:1" || msg == "fullscreen:0") { SetVollbild(msg == "fullscreen:1"); return; }
                if (msg != null && msg.StartsWith("saveImg:", StringComparison.Ordinal))
                {
                    var j = msg.Substring(8);
                    await _sicherSperre.WaitAsync();
                    try { await Task.Run(() => KarteSichern(j)); } finally { _sicherSperre.Release(); }
                    return;
                }
                if (msg == "loadImg")
                {
                    var text = await Task.Run(KarteLaden);
                    _web.CoreWebView2?.PostWebMessageAsJson(System.Text.Json.JsonSerializer.Serialize(new { type = "savedImg", data = text }));
                    return;
                }
                if (msg == "openImgDir")
                {
                    try { Directory.CreateDirectory(KartenOrdner); Process.Start(new ProcessStartInfo("explorer.exe", $"\"{KartenOrdner}\"") { UseShellExecute = true }); }
                    catch (Exception ex) { MessageBox.Show(this, "Ordner konnte nicht geöffnet werden: " + ex.Message, "DMZ-Karte"); }
                    return;
                }
                if (msg == null || !msg.StartsWith("capture:", StringComparison.Ordinal) || _capturing) return;
                int.TryParse(msg.AsSpan(8), out var sek);
                await CaptureAsync(Math.Clamp(sek, 2, 30));
            };

            core.Navigate($"https://dmz.karte/index.html?v={Uri.EscapeDataString(Version)}&b={Uri.EscapeDataString(BuildStamp)}");
        }
        catch (Exception ex)
        {
            MessageBox.Show(this,
                "Die Karte konnte nicht geladen werden.\n\nWahrscheinlich fehlt die Microsoft-Edge-WebView2-Runtime.\n" +
                "Download: https://developer.microsoft.com/microsoft-edge/webview2/\n\nDetails: " + ex.Message,
                "DMZ-Karte", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    // Sicherung der Originalkarte auf diesem PC (nicht im Repo): JSON mit Bild + Rahmen und das Bild als Datei
    private static readonly string KartenOrdner = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "DmzKarte", "Originalkarte");

    private static void KarteSichern(string json)
    {
        try
        {
            Directory.CreateDirectory(KartenOrdner);
            var jsonPfad = Path.Combine(KartenOrdner, "originalkarte.json");
            string[] endungen = { "jpg", "png", "webp", "gif", "bmp", "img" };
            void BilderLoeschen(string ausser)
            {
                foreach (var e in endungen)
                    if (e != ausser) { var f = Path.Combine(KartenOrdner, "Originalkarte." + e); if (File.Exists(f)) File.Delete(f); }
            }
            if (string.IsNullOrWhiteSpace(json) || json == "null") { if (File.Exists(jsonPfad)) File.Delete(jsonPfad); BilderLoeschen(null); return; }
            var tmp = jsonPfad + "." + Guid.NewGuid().ToString("N") + ".tmp";
            File.WriteAllText(tmp, json);
            File.Move(tmp, jsonPfad, true);   // ersetzt atomar; die alte Sicherung bleibt bis hierhin erhalten
            using var doc = System.Text.Json.JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("url", out var u)) return;
            var url = u.GetString() ?? "";
            var komma = url.IndexOf(',');
            if (!url.StartsWith("data:image/", StringComparison.Ordinal) || komma < 0) return;
            var kopf = url.Substring(11, komma - 11);              // z. B. "webp;base64"
            if (!kopf.EndsWith(";base64", StringComparison.Ordinal)) return;
            var mime = kopf.Substring(0, kopf.Length - 7);
            var ext = mime switch { "jpeg" => "jpg", "png" => "png", "webp" => "webp", "gif" => "gif", "bmp" => "bmp", _ => "img" };
            var bildPfad = Path.Combine(KartenOrdner, "Originalkarte." + ext);
            var bildTmp = bildPfad + "." + Guid.NewGuid().ToString("N") + ".tmp";
            File.WriteAllBytes(bildTmp, Convert.FromBase64String(url.Substring(komma + 1)));
            File.Move(bildTmp, bildPfad, true);
            BilderLoeschen(ext);
        }
        catch { /* Sicherung ist nur ein Zusatz – Fehler nie an die Oberfläche */ }
    }

    private static string KarteLaden()
    {
        try
        {
            var jsonPfad = Path.Combine(KartenOrdner, "originalkarte.json");
            return File.Exists(jsonPfad) ? File.ReadAllText(jsonPfad) : null;
        }
        catch { return null; }
    }

    private readonly SemaphoreSlim _sicherSperre = new(1, 1);
    private bool _capturing, _vollbild;
    private WindowState _vorVollbild = WindowState.Maximized;

    // Vollbild ohne Titelleiste: rahmenloses, maximiertes Fenster deckt auch die Windows-Taskleiste ab.
    private void SetVollbild(bool an)
    {
        if (an == _vollbild) return;
        _vollbild = an;
        if (an)
        {
            _vorVollbild = WindowState == WindowState.Minimized ? WindowState.Maximized : WindowState;
            WindowStyle = WindowStyle.None;
            ResizeMode = ResizeMode.NoResize;
            WindowState = WindowState.Normal;   // erst Normal, sonst übernimmt Windows die alte Maximiert-Fläche ohne Taskleiste
            WindowState = WindowState.Maximized;
        }
        else
        {
            WindowStyle = WindowStyle.SingleBorderWindow;
            ResizeMode = ResizeMode.CanResize;
            WindowState = WindowState.Normal;
            WindowState = _vorVollbild;
        }
    }

    private async Task CaptureAsync(int sekunden)
    {
        _capturing = true;
        string url = null, err = null;
        var vorher = WindowState == WindowState.Minimized ? WindowState.Normal : WindowState;
        try
        {
            WindowState = WindowState.Minimized;
            await Task.Delay(sekunden * 1000);
            if (WindowState != WindowState.Minimized)
                err = "Aufnahme abgebrochen – die DMZ-Karte war wieder im Vordergrund. Bitte während der 6 Sekunden ins Spiel wechseln.";
            else
            {
                try { url = BildschirmAlsDataUrl(); }
                catch (Exception ex) { err = ex.Message; }
            }
        }
        finally
        {
            WindowState = vorher;
            Activate();
            _capturing = false;
        }
        var json = System.Text.Json.JsonSerializer.Serialize(new { type = "capture", url, err });
        _web.CoreWebView2?.PostWebMessageAsJson(json);
    }

    // Monitor unter dem Mauszeiger in echten Pixeln aufnehmen (DPI-unabhängig).
    private static string BildschirmAlsDataUrl()
    {
        var alt = SetThreadDpiAwarenessContext(new IntPtr(-4)); // PER_MONITOR_AWARE_V2
        try
        {
            GetCursorPos(out var pt);
            var mon = MonitorFromPoint(pt, 2);
            var mi = new MONITORINFO { cbSize = Marshal.SizeOf<MONITORINFO>() };
            if (!GetMonitorInfo(mon, ref mi)) throw new InvalidOperationException("Monitor nicht gefunden");
            int x = mi.rcMonitor.Left, y = mi.rcMonitor.Top, w = mi.rcMonitor.Right - x, h = mi.rcMonitor.Bottom - y;
            IntPtr screen = GetDC(IntPtr.Zero), mem = CreateCompatibleDC(screen), bmp = CreateCompatibleBitmap(screen, w, h);
            var old = SelectObject(mem, bmp);
            try
            {
                var ok = BitBlt(mem, 0, 0, w, h, screen, x, y, 0x00CC0020 | 0x40000000);
                SelectObject(mem, old);
                old = IntPtr.Zero;
                if (!ok) throw new InvalidOperationException("Bildschirm konnte nicht gelesen werden");
                var src = Imaging.CreateBitmapSourceFromHBitmap(bmp, IntPtr.Zero, Int32Rect.Empty, BitmapSizeOptions.FromEmptyOptions());
                if (IstEinfarbig(src))
                    throw new InvalidOperationException("Das Bild ist schwarz bzw. einfarbig – das Spiel läuft vermutlich im exklusiven Vollbild. Bitte im Spiel den Anzeigemodus „Randlos“ wählen.");
                var enc = new JpegBitmapEncoder { QualityLevel = 92 };
                enc.Frames.Add(BitmapFrame.Create(src));
                using var ms = new MemoryStream();
                enc.Save(ms);
                return "data:image/jpeg;base64," + Convert.ToBase64String(ms.ToArray());
            }
            finally { if (old != IntPtr.Zero) SelectObject(mem, old); DeleteObject(bmp); DeleteDC(mem); ReleaseDC(IntPtr.Zero, screen); }
        }
        finally { if (alt != IntPtr.Zero) SetThreadDpiAwarenessContext(alt); }
    }

    // Fast alle Stichproben (99 %) gleichfarbig → schwarzer/leerer Bildschirm
    private static bool IstEinfarbig(BitmapSource src)
    {
        var bgra = new FormatConvertedBitmap(src, PixelFormats.Bgra32, null, 0);
        int w = bgra.PixelWidth, h = bgra.PixelHeight, stride = w * 4;
        var zeile = new byte[stride];
        int gleich = 0, gesamt = 0; int r0 = -1, g0 = -1, b0 = -1;
        for (int y = h / 20; y < h; y += Math.Max(1, h / 24))
        {
            bgra.CopyPixels(new Int32Rect(0, y, w, 1), zeile, stride, 0);
            for (int x = w / 20; x < w; x += Math.Max(1, w / 32))
            {
                int b = zeile[x * 4], g = zeile[x * 4 + 1], r = zeile[x * 4 + 2];
                if (r0 < 0) { r0 = r; g0 = g; b0 = b; }
                gesamt++;
                if (Math.Abs(r - r0) + Math.Abs(g - g0) + Math.Abs(b - b0) < 24) gleich++;
            }
        }
        return gesamt > 0 && gleich >= gesamt * 0.99;
    }

    [StructLayout(LayoutKind.Sequential)] private struct POINT { public int X, Y; }
    [StructLayout(LayoutKind.Sequential)] private struct RECT { public int Left, Top, Right, Bottom; }
    [StructLayout(LayoutKind.Sequential)] private struct MONITORINFO { public int cbSize; public RECT rcMonitor, rcWork; public uint dwFlags; }
    [DllImport("user32.dll")] private static extern bool GetCursorPos(out POINT p);
    [DllImport("user32.dll")] private static extern IntPtr MonitorFromPoint(POINT p, uint flags);
    [DllImport("user32.dll")] private static extern bool GetMonitorInfo(IntPtr mon, ref MONITORINFO mi);
    [DllImport("user32.dll")] private static extern IntPtr SetThreadDpiAwarenessContext(IntPtr ctx);
    [DllImport("user32.dll")] private static extern IntPtr GetDC(IntPtr hwnd);
    [DllImport("user32.dll")] private static extern int ReleaseDC(IntPtr hwnd, IntPtr dc);
    [DllImport("gdi32.dll")] private static extern IntPtr CreateCompatibleDC(IntPtr dc);
    [DllImport("gdi32.dll")] private static extern IntPtr CreateCompatibleBitmap(IntPtr dc, int w, int h);
    [DllImport("gdi32.dll")] private static extern IntPtr SelectObject(IntPtr dc, IntPtr obj);
    [DllImport("gdi32.dll")] private static extern bool BitBlt(IntPtr dst, int x, int y, int w, int h, IntPtr src, int sx, int sy, int rop);
    [DllImport("gdi32.dll")] private static extern bool DeleteObject(IntPtr obj);
    [DllImport("gdi32.dll")] private static extern bool DeleteDC(IntPtr dc);

    private static void OpenExternal(string uri)
    {
        if (!Uri.TryCreate(uri, UriKind.Absolute, out var u)) return;
        if (u.Scheme != Uri.UriSchemeHttp && u.Scheme != Uri.UriSchemeHttps) return;
        try { Process.Start(new ProcessStartInfo(u.AbsoluteUri) { UseShellExecute = true }); }
        catch { /* kein Standardbrowser – ignorieren */ }
    }
}
