using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Windows;
using System.Windows.Media;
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

    private static void OpenExternal(string uri)
    {
        if (!Uri.TryCreate(uri, UriKind.Absolute, out var u)) return;
        if (u.Scheme != Uri.UriSchemeHttp && u.Scheme != Uri.UriSchemeHttps) return;
        try { Process.Start(new ProcessStartInfo(u.AbsoluteUri) { UseShellExecute = true }); }
        catch { /* kein Standardbrowser – ignorieren */ }
    }
}
