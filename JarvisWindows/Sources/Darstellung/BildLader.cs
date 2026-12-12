using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Windows.Media.Imaging;

namespace JarvisWindows;

/// <summary>Lädt Bilder des dynamischen Antwortdesigns: nur https, nur image/…, höchstens 8 MB, verkleinert auf Anzeigegröße.
/// Ein Download läuft je Adresse nur einmal; das Ergebnis bleibt im Speicher. Dauerhafte Fehler (4xx, kein Bild) merkt er sich,
/// Netzfehler nur zwei Minuten. Weiterleitungen folgt er höchstens dreimal und nur zu https auf öffentlichen Hosts, und kein Name,
/// der auf eine Adresse im Heim-, VPN- oder Mobilfunknetz zeigt, wird angefragt. Läuft auf dem Hauptfaden; nur das Holen im Hintergrund.</summary>
public sealed class BildLader
{
    public static BildLader Shared { get; } = new();
    private const int MaxBytes = 8 * 1024 * 1024;
    /// <summary>Längste Seite nach dem Verkleinern; Karten sind höchstens rund 400 px breit.</summary>
    private const int ZielPx = 900;
    private static readonly TimeSpan Netzfehler = TimeSpan.FromSeconds(120);
    private const long SpeicherGrenze = 32L * 1024 * 1024;

    /// <summary>Bild = fertig, Fehler = kein Bild; beides leer = lädt noch.</summary>
    public sealed record Stand(BitmapSource? Bild, bool Fehler)
    {
        public static readonly Stand Laedt = new(null, false);
        public static readonly Stand Gescheitert = new(null, true);
        public bool LaedtNoch => Bild == null && !Fehler;
    }

    private readonly Dictionary<string, (BitmapSource Bild, long Kosten)> speicher = new();
    private readonly LinkedList<string> zuletzt = new();
    private long belegt;
    /// <summary>Adresse → bis wann sie als gescheitert gilt (MaxValue = dauerhaft).</summary>
    private readonly Dictionary<string, DateTime> gescheitert = new();
    private readonly Dictionary<string, Task<(BitmapSource?, bool)>> laufend = new();

    /// <summary>Sofort bekannter Stand, ohne zu laden (für das erste Zeichnen).</summary>
    public Stand StandVon(string url)
    {
        if (speicher.TryGetValue(url, out var b))
        {
            zuletzt.Remove(url);
            zuletzt.AddLast(url);
            return new Stand(b.Bild, false);
        }
        if (gescheitert.TryGetValue(url, out var bis) && bis > DateTime.Now) return Stand.Gescheitert;
        return Stand.Laedt;
    }

    public async Task<Stand> Laden(string url)
    {
        var jetzt = StandVon(url);
        if (!jetzt.LaedtNoch) return jetzt;
        if (!laufend.TryGetValue(url, out var auftrag))
        {
            auftrag = Task.Run(() => Holen(url));
            laufend[url] = auftrag;
        }
        var (bild, dauerhaft) = await auftrag;
        laufend.Remove(url);
        if (bild != null)
        {
            Merke(url, bild);
            gescheitert.Remove(url);
            return new Stand(bild, false);
        }
        gescheitert[url] = dauerhaft ? DateTime.MaxValue : DateTime.Now + Netzfehler;
        return Stand.Gescheitert;
    }

    private void Merke(string url, BitmapSource bild)
    {
        if (speicher.ContainsKey(url)) return;
        var kosten = (long)bild.PixelWidth * bild.PixelHeight * 4;
        speicher[url] = (bild, kosten);
        zuletzt.AddLast(url);
        belegt += kosten;
        while (belegt > SpeicherGrenze && zuletzt.First is { } alt && alt.Value != url)
        {
            zuletzt.RemoveFirst();
            if (speicher.Remove(alt.Value, out var weg)) belegt -= weg.Kosten;
        }
    }

    /// <summary>Verbindet nur zu Adressen, die gerade eben als öffentlich geprüft wurden: Zeigt der Name zwischen Prüfung und Abruf
    /// auf ein Gerät im Heimnetz (DNS-Rebinding), kommt die Verbindung gar nicht erst zustande. Keine Weiterleitung, kein Cookie, kein Proxy.</summary>
    private static readonly HttpClient Netz = NeuerKlient();
    private static HttpClient NeuerKlient()
    {
        var h = new SocketsHttpHandler
        {
            AllowAutoRedirect = false, UseCookies = false, UseProxy = false, ConnectTimeout = TimeSpan.FromSeconds(12),
            AutomaticDecompression = DecompressionMethods.None,
            ConnectCallback = async (kontext, ct) =>
            {
                var adressen = await Dns.GetHostAddressesAsync(kontext.DnsEndPoint.Host, ct);
                if (adressen.Length == 0 || !adressen.All(AdresseOeffentlich)) throw new HttpRequestException("Adresse nicht öffentlich");
                var s = new Socket(SocketType.Stream, ProtocolType.Tcp) { NoDelay = true };
                try
                {
                    await s.ConnectAsync(adressen, kontext.DnsEndPoint.Port, ct);
                    return new NetworkStream(s, ownsSocket: true);
                }
                catch { s.Dispose(); throw; }
            },
        };
        var k = new HttpClient(h) { Timeout = TimeSpan.FromSeconds(20) };
        k.DefaultRequestHeaders.UserAgent.ParseAdd($"JarvisWindows/{AppInfo.Version}");
        return k;
    }

    /// <summary>(Bild, dauerhaft gescheitert?)</summary>
    private static async Task<(BitmapSource?, bool)> Holen(string url)
    {
        var ziel = url;
        for (var sprung = 0; sprung < 4; sprung++)
        {
            if (!Uri.TryCreate(ziel, UriKind.Absolute, out var u) || u.Scheme != Uri.UriSchemeHttps || u.Host.Length == 0 || u.UserInfo.Length > 0
                || !A2uiLayout.Oeffentlich(u.Host)) return (null, true);
            if (!await NurOeffentlich(u.DnsSafeHost)) return (null, true);
            using var anfrage = new HttpRequestMessage(HttpMethod.Get, u);
            anfrage.Headers.Accept.ParseAdd("image/*");
            HttpResponseMessage antwort;
            try { antwort = await Netz.SendAsync(anfrage, HttpCompletionOption.ResponseHeadersRead); }
            catch { return (null, false); }
            using (antwort)
            {
                var code = (int)antwort.StatusCode;
                if (code is >= 300 and < 400)
                {
                    if (antwort.Headers.Location is not { } ort) return (null, true);
                    ziel = (ort.IsAbsoluteUri ? ort : new Uri(u, ort)).AbsoluteUri;
                    continue;
                }
                if (code >= 500) return (null, false);
                var typ = antwort.Content.Headers.ContentType?.MediaType ?? "";
                if (code is < 200 or >= 300 || !typ.StartsWith("image/", StringComparison.OrdinalIgnoreCase)) return (null, true);
                if (antwort.Content.Headers.ContentLength > MaxBytes) return (null, true);
                var daten = new MemoryStream();
                try
                {
                    await using var strom = await antwort.Content.ReadAsStreamAsync();
                    var puffer = new byte[81920];
                    int n;
                    while ((n = await strom.ReadAsync(puffer)) > 0)
                    {
                        daten.Write(puffer, 0, n);
                        if (daten.Length > MaxBytes) return (null, true);
                    }
                }
                catch { return (null, false); }
                return (Verkleinert(daten.ToArray()), true);
            }
        }
        return (null, true);
    }

    /// <summary>Löst den Namen auf und lehnt ihn ab, sobald eine Adresse aus Loopback, privaten, link-lokalen, CGNAT- (100.64/10) oder ULA-Netzen (fc00::/7) dabei ist.</summary>
    private static async Task<bool> NurOeffentlich(string host)
    {
        try
        {
            var adressen = await Dns.GetHostAddressesAsync(host);
            return adressen.Length > 0 && adressen.All(AdresseOeffentlich);
        }
        catch { return false; }
    }

    private static bool AdresseOeffentlich(IPAddress a)
    {
        var b = a.GetAddressBytes();
        return a.AddressFamily switch
        {
            AddressFamily.InterNetwork => V4Oeffentlich(b),
            AddressFamily.InterNetworkV6 => V6Oeffentlich(b),
            _ => false,
        };
    }

    /// <summary>Keine Adressen aus Loopback, privaten, link-lokalen, CGNAT- (100.64/10), IETF- (192.0.0/24), Benchmark- (198.18/15) oder Multicast-Netzen.</summary>
    internal static bool V4Oeffentlich(byte[] b)
    {
        if (b.Length != 4) return false;
        var privat = b[0] == 0 || b[0] == 10 || b[0] == 127 || (b[0] == 169 && b[1] == 254) || (b[0] == 172 && (b[1] & 0xF0) == 16)
            || (b[0] == 192 && b[1] == 168) || (b[0] == 100 && (b[1] & 0xC0) == 64) || (b[0] == 192 && b[1] == 0 && b[2] == 0)
            || (b[0] == 198 && (b[1] & 0xFE) == 18) || b[0] >= 224;
        return !privat;
    }

    /// <summary>Keine Loopback-, unbestimmten, ULA- (fc00::/7), link- oder site-lokalen (fe80::/10, fec0::/10), Teredo- (2001::/32) oder
    /// Multicast-Adressen; eingebettete IPv4-Adressen (::ffff:0:0/96, IPv4-kompatibel ::/96, NAT64 64:ff9b::/96, 6to4 2002::/16) zählen nach ihrer IPv4-Adresse.</summary>
    internal static bool V6Oeffentlich(byte[] b)
    {
        if (b.Length != 16) return false;
        if (b.Take(15).All(x => x == 0)) return false;   // :: und ::1
        if (b.Take(10).All(x => x == 0) && b[10] == 0xFF && b[11] == 0xFF) return V4Oeffentlich(b[12..16]);
        if (b.Take(12).All(x => x == 0)) return V4Oeffentlich(b[12..16]);   // IPv4-kompatibel (::a.b.c.d)
        if (b[0] == 0x00 && b[1] == 0x64 && b[2] == 0xFF && b[3] == 0x9B && b.Skip(4).Take(8).All(x => x == 0)) return V4Oeffentlich(b[12..16]);
        if (b[0] == 0x20 && b[1] == 0x02) return V4Oeffentlich(b[2..6]);
        if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x00 && b[3] == 0x00) return false;   // Teredo: Ziel steckt verschleiert darin
        return !((b[0] & 0xFE) == 0xFC || (b[0] == 0xFE && (b[1] & 0x80) == 0x80) || b[0] == 0xFF);
    }

    /// <summary>Dekodiert schon verkleinert (längste Seite ZielPx) und friert ein, damit der Hauptfaden es zeichnen darf.</summary>
    private static BitmapSource? Verkleinert(byte[] daten)
    {
        try
        {
            var kopf = BitmapDecoder.Create(new MemoryStream(daten), BitmapCreateOptions.DelayCreation | BitmapCreateOptions.IgnoreColorProfile, BitmapCacheOption.None);
            var rahmen = kopf.Frames[0];
            var b = new BitmapImage();
            b.BeginInit();
            b.CacheOption = BitmapCacheOption.OnLoad;
            b.CreateOptions = BitmapCreateOptions.IgnoreColorProfile;
            b.StreamSource = new MemoryStream(daten);
            if (rahmen.PixelWidth >= rahmen.PixelHeight) { if (rahmen.PixelWidth > ZielPx) b.DecodePixelWidth = ZielPx; }
            else if (rahmen.PixelHeight > ZielPx) b.DecodePixelHeight = ZielPx;
            b.EndInit();
            b.Freeze();
            return b.PixelWidth > 0 && b.PixelHeight > 0 ? b : null;
        }
        catch { return null; }
    }
}
