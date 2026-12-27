using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;

namespace UpdateZentrale.Services;

/// <summary>
/// The one HttpClient for version lookups.
///
/// .NET connects to the addresses of a host in DNS order and without a time limit per address.
/// Two kinds of dead addresses have been measured here:
/// - a network that hands out IPv6 addresses but routes none of them (curl -6 never connects),
/// - a filtering resolver on the WLAN (156.154.70.25, UltraDNS) that answers dl.deno.land with
///   sinkhole IPv4 addresses that never accept a connection, while the LAN resolver answers right.
/// Windows picks whichever resolver answers, and an unspecified-family lookup and an IPv4-only
/// lookup can come back from different ones. So the connect is done by hand: addresses from all
/// three lookups, attempts started staggered and run in parallel (the first connection wins), and
/// if none connects, the host is resolved once more over DNS-over-HTTPS (1.1.1.1) as a fallback.
/// </summary>
public static class Netzdienst
{
    private static readonly TimeSpan JeAdresse = TimeSpan.FromSeconds(4);
    private static readonly TimeSpan Staffel = TimeSpan.FromMilliseconds(250);
    /// <summary>No connection after this long: ask DNS-over-HTTPS beside the running attempts.</summary>
    private static readonly TimeSpan DohNach = TimeSpan.FromSeconds(1);
    /// <summary>Generous: the Windows DNS client itself retries for several seconds on a lossy WLAN.</summary>
    private static readonly TimeSpan DnsFrist = TimeSpan.FromSeconds(8);

    /// <summary>Once one lookup has answered, the others get only this much longer.</summary>
    private static readonly TimeSpan DnsNachzug = TimeSpan.FromMilliseconds(300);

    private const int HoechstensAdressen = 8;

    /// <summary>
    /// Above the worst case of one connect plus TLS and response: DNS 8 s + race ~6 s + DoH 3 s
    /// (both servers in parallel) + race ~6 s = ~23 s. The working path stays at well under a second.
    /// </summary>
    private static readonly TimeSpan Gesamtfrist = TimeSpan.FromSeconds(30);

    public static HttpClient Client { get; } = Erzeugen();

    /// <summary>Talks to an IP literal, so it never needs the system resolver it stands in for.</summary>
    private static readonly HttpClient DohClient = new(new SocketsHttpHandler
    {
        PooledConnectionLifetime = TimeSpan.FromMinutes(5)
    })
    {
        Timeout = TimeSpan.FromSeconds(3)
    };

    private static readonly string[] DohServer = ["1.1.1.1", "1.0.0.1"];

    /// <summary>GitHub's API (Kotlin, uv releases) refuses requests without a User-Agent.</summary>
    private static HttpClient Erzeugen()
    {
        var client = new HttpClient(new SocketsHttpHandler
        {
            ConnectCallback = VerbindenAsync,
            PooledConnectionLifetime = TimeSpan.FromMinutes(5)
        })
        {
            Timeout = Gesamtfrist
        };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("UpdateZentrale/1.0");
        return client;
    }

    private static async ValueTask<Stream> VerbindenAsync(SocketsHttpConnectionContext kontext, CancellationToken abbruch)
    {
        var ziel = kontext.DnsEndPoint;
        var adressen = await AdressenAsync(ziel.Host, abbruch);
        var versucht = new List<IPAddress>(adressen);
        Task<Socket> Wettlauf(IReadOnlyList<IPAddress> wohin, CancellationToken t)
            => WettlaufAsync(wohin, (a, t2) => SocketVerbindenAsync(a, ziel.Port, t2), JeAdresse, Staffel, t);

        // The system resolver's addresses may all be dead (or there may be none): then DoH answers. Also on "host not found" --
        // a filtering resolver may block a name that way, too. Only hosts of the catalog's version URLs come through here,
        // and TLS still checks the certificate.
        async Task<Socket> UeberDoh(CancellationToken t)
        {
            var ausweich = (await DohAsync(ziel.Host, t)).Except(adressen).Take(HoechstensAdressen).ToList();
            if (ausweich.Count == 0) throw new HttpRequestException("DNS-over-HTTPS kennt keine weitere Adresse für " + ziel.Host + ".");
            Diagnose.Ereignis(Schwere.Info, "netz", "netz.doh",
                ziel.Host + ": Systemadressen antworten nicht (" + string.Join(", ", adressen)
                + "), Ausweichweg DNS-over-HTTPS liefert " + string.Join(", ", ausweich) + ".");
            lock (versucht) versucht.AddRange(ausweich);
            return await Wettlauf(ausweich, t);
        }

        Socket socket;
        try
        {
            socket = await MitAusweichAsync(t => Wettlauf(adressen, t), UeberDoh, DohNach, abbruch);
        }
        catch (Exception ex) when (!abbruch.IsCancellationRequested)
        {
            lock (versucht) throw new HttpRequestException(KeineVerbindung(ziel.Host, versucht), ex);
        }
        return new NetworkStream(socket, ownsSocket: true);
    }

    /// <summary>
    /// The main way, and from <paramref name="nach"/> on -- or as soon as it failed -- a second one beside it; the first
    /// success wins. Waiting for every dead address first cost each affected check four seconds (deno, 12 of 94 checks).
    /// </summary>
    internal static async Task<T> MitAusweichAsync<T>(Func<CancellationToken, Task<T>> haupt, Func<CancellationToken, Task<T>> ausweich,
                                                      TimeSpan nach, CancellationToken abbruch) where T : class, IDisposable
    {
        using var rest = CancellationTokenSource.CreateLinkedTokenSource(abbruch);
        var laufend = new List<Task<T>> { haupt(rest.Token) };
        Exception? grund = null;
        try
        {
            await Task.WhenAny(laufend[0], Task.Delay(nach, rest.Token));
            abbruch.ThrowIfCancellationRequested();
            // A finished main way is taken by the loop below: it leaves the list first, else the finally disposes the winner.
            if (!laufend[0].IsCompletedSuccessfully) laufend.Add(ausweich(rest.Token));
            while (laufend.Count > 0)
            {
                var fertig = await Task.WhenAny(laufend);
                abbruch.ThrowIfCancellationRequested();
                laufend.Remove(fertig);
                if (fertig.Status == TaskStatus.RanToCompletion) return fertig.Result;
                grund ??= fertig.Exception?.GetBaseException();
            }
            throw grund ?? new HttpRequestException("Keine Verbindung.");
        }
        finally
        {
            rest.Cancel();
            foreach (var verlierer in laufend) Verwerfen(verlierer);
        }
    }

    /// <summary>Disposes a late winner and observes a late failure (else it surfaces as an unobserved exception).</summary>
    private static void Verwerfen<T>(Task<T> verlierer) where T : class, IDisposable
        => _ = verlierer.ContinueWith(t =>
        {
            if (t.Status == TaskStatus.RanToCompletion) t.Result.Dispose();
            else _ = t.Exception;
        }, CancellationToken.None, TaskContinuationOptions.None, TaskScheduler.Default);

    private static string KeineVerbindung(string host, IReadOnlyCollection<IPAddress> versucht)
        => versucht.Count == 0
            ? "Der Name " + host + " ließ sich nicht auflösen (System-DNS und DNS-over-HTTPS)."
            : "Keine Verbindung zu " + host + " (versucht: " + string.Join(", ", versucht) + ").";

    private static async Task<Socket> SocketVerbindenAsync(IPAddress adresse, int port, CancellationToken abbruch)
    {
        var socket = new Socket(adresse.AddressFamily, SocketType.Stream, ProtocolType.Tcp) { NoDelay = true };
        try
        {
            await socket.ConnectAsync(new IPEndPoint(adresse, port), abbruch);
            return socket;
        }
        catch
        {
            socket.Dispose();
            throw;
        }
    }

    /// <summary>
    /// Addresses from an unspecified, an IPv4-only and an IPv6-only lookup. They can come from
    /// different resolvers; one failing or hanging lookup must not cost the others.
    /// </summary>
    internal static async Task<List<IPAddress>> AdressenAsync(string host, CancellationToken abbruch)
    {
        if (IPAddress.TryParse(host, out var literal)) return [literal];

        using var frist = CancellationTokenSource.CreateLinkedTokenSource(abbruch);
        frist.CancelAfter(DnsFrist);

        async Task<IPAddress[]> Abfrage(AddressFamily familie)
        {
            try
            {
                return await Dns.GetHostAddressesAsync(host, familie, frist.Token);
            }
            catch (Exception) when (!abbruch.IsCancellationRequested)
            {
                return [];
            }
        }

        var abfragen = new List<Task<IPAddress[]>>
        {
            Abfrage(AddressFamily.InterNetwork), Abfrage(AddressFamily.Unspecified), Abfrage(AddressFamily.InterNetworkV6)
        };

        // Wait for the first lookup with addresses; a dropped AAAA query must not hold up the connect.
        var offen = new List<Task<IPAddress[]>>(abfragen);
        while (offen.Count > 0)
        {
            var fertig = await Task.WhenAny(offen);
            abbruch.ThrowIfCancellationRequested();
            offen.Remove(fertig);
            if (fertig.Result.Length > 0) break;
        }
        if (offen.Count > 0)
            await Task.WhenAny(Task.WhenAll(offen), Task.Delay(DnsNachzug, abbruch));
        abbruch.ThrowIfCancellationRequested();
        frist.Cancel();   // late lookups are no longer awaited

        return Ordnen(abfragen.Where(t => t.Status == TaskStatus.RanToCompletion).SelectMany(t => t.Result));
    }

    /// <summary>IPv4 first (IPv6 is often handed out but not routed), duplicates removed, bounded.</summary>
    internal static List<IPAddress> Ordnen(IEnumerable<IPAddress> adressen)
        => adressen.Distinct()
            .OrderBy(a => a.AddressFamily == AddressFamily.InterNetwork ? 0 : 1)
            .Take(HoechstensAdressen)
            .ToList();

    /// <summary>
    /// Starts one attempt per address, the next one after <paramref name="staffel"/> or as soon as
    /// an attempt fails; the first success wins. Late successes of losers are disposed.
    /// </summary>
    /// <param name="verbinden">Injectable so the race is testable without sockets.</param>
    internal static async Task<T> WettlaufAsync<T>(IReadOnlyList<IPAddress> adressen,
                                                   Func<IPAddress, CancellationToken, Task<T>> verbinden,
                                                   TimeSpan jeAdresse, TimeSpan staffel, CancellationToken abbruch)
        where T : class, IDisposable
    {
        using var rest = CancellationTokenSource.CreateLinkedTokenSource(abbruch);
        var laufend = new List<Task<T>>();
        var fehler = new List<Exception>();
        var naechste = 0;

        async Task<T> Versuch(IPAddress adresse)
        {
            using var frist = CancellationTokenSource.CreateLinkedTokenSource(rest.Token);
            frist.CancelAfter(jeAdresse);
            return await verbinden(adresse, frist.Token);
        }

        // Stays infinite while no further address is waiting; never cancelled itself, the loop ends first.
        Task takt = Task.Delay(Timeout.Infinite, rest.Token);
        void NaechsteStarten()
        {
            laufend.Add(Versuch(adressen[naechste++]));
            takt = naechste < adressen.Count ? Task.Delay(staffel, rest.Token) : Task.Delay(Timeout.Infinite, rest.Token);
        }

        try
        {
            if (adressen.Count > 0) NaechsteStarten();
            while (laufend.Count > 0)
            {
                var fertig = await Task.WhenAny(laufend.Append<Task>(takt));
                abbruch.ThrowIfCancellationRequested();
                if (fertig == takt)
                {
                    NaechsteStarten();
                    continue;
                }

                var versuch = (Task<T>)fertig;
                laufend.Remove(versuch);
                if (versuch.Status == TaskStatus.RanToCompletion) return versuch.Result;
                fehler.Add(versuch.Exception?.GetBaseException()
                           ?? new TimeoutException("Keine Antwort innerhalb von " + jeAdresse.TotalSeconds + " s."));
                if (naechste < adressen.Count) NaechsteStarten();   // a failure starts the next one at once
            }
        }
        finally
        {
            rest.Cancel();
            // Dispose late winners and observe late failures (else they surface as unobserved exceptions).
            foreach (var verlierer in laufend) Verwerfen(verlierer);
        }

        abbruch.ThrowIfCancellationRequested();
        throw new AggregateException(adressen.Count == 0 ? "Keine Adresse." : "Keine Adresse antwortete.", fehler);
    }

    /// <summary>
    /// IPv4 addresses of a host from Cloudflare's DNS-over-HTTPS JSON API, both servers asked in
    /// parallel (the first answer with addresses wins); empty on any failure.
    /// </summary>
    internal static async Task<List<IPAddress>> DohAsync(string host, CancellationToken abbruch)
    {
        using var rest = CancellationTokenSource.CreateLinkedTokenSource(abbruch);

        async Task<List<IPAddress>> Fragen(string server)
        {
            try
            {
                using var anfrage = new HttpRequestMessage(HttpMethod.Get,
                    $"https://{server}/dns-query?name={Uri.EscapeDataString(host)}&type=A");
                anfrage.Headers.Accept.ParseAdd("application/dns-json");
                using var antwort = await DohClient.SendAsync(anfrage, rest.Token);
                return antwort.IsSuccessStatusCode
                    ? DohAuswerten(await antwort.Content.ReadAsStringAsync(rest.Token))
                    : [];
            }
            catch (Exception ex) when (!rest.IsCancellationRequested)
            {
                Diagnose.Gefangen(new HttpRequestException("DNS-over-HTTPS " + server + " für " + host, ex), "netz", Schwere.Warnung);
                return [];
            }
            catch (Exception) when (!abbruch.IsCancellationRequested)
            {
                return [];   // the other server already answered
            }
        }

        var offen = DohServer.Select(Fragen).ToList();
        try
        {
            while (offen.Count > 0)
            {
                var fertig = await Task.WhenAny(offen);
                abbruch.ThrowIfCancellationRequested();
                offen.Remove(fertig);
                if (fertig.Result.Count > 0) return fertig.Result;
            }
            return [];
        }
        finally
        {
            rest.Cancel();
        }
    }

    /// <summary>The A records (type 1) of a DoH JSON answer; CNAME steps are skipped.</summary>
    internal static List<IPAddress> DohAuswerten(string json)
    {
        var ergebnis = new List<IPAddress>();
        try
        {
            using var dokument = System.Text.Json.JsonDocument.Parse(json);
            if (!dokument.RootElement.TryGetProperty("Answer", out var antworten)
                || antworten.ValueKind != System.Text.Json.JsonValueKind.Array)
                return ergebnis;
            foreach (var eintrag in antworten.EnumerateArray())
            {
                if (eintrag.TryGetProperty("type", out var typ) && typ.ValueKind == System.Text.Json.JsonValueKind.Number
                    && typ.GetInt32() == 1
                    && eintrag.TryGetProperty("data", out var daten) && daten.ValueKind == System.Text.Json.JsonValueKind.String
                    && IPAddress.TryParse(daten.GetString(), out var adresse)
                    && adresse.AddressFamily == AddressFamily.InterNetwork)
                    ergebnis.Add(adresse);
            }
        }
        catch (System.Text.Json.JsonException)
        {
            // not a DoH answer -- no fallback addresses
        }
        return ergebnis.Distinct().ToList();
    }

    /// <summary>
    /// Anchors of the internet probe: well-known anycast resolvers, reached by IP so the probe does
    /// not depend on the DNS it judges. Port 443 is open on all of them.
    /// </summary>
    private static readonly IPAddress[] Anker =
        [IPAddress.Parse("1.1.1.1"), IPAddress.Parse("8.8.8.8"), IPAddress.Parse("9.9.9.9")];

    /// <summary>
    /// Replaceable in tests. True as soon as one anchor accepts a TCP connection. A name lookup is no
    /// proof: the DNS cache or a router's forwarder answers without an uplink.
    /// NetworkInterface.GetIsNetworkAvailable() is no substitute either: it is true as soon as
    /// any adapter is up, also on a WLAN without internet (24.12.2026: 13 cards red, all DNS failures).
    /// </summary>
    internal static Func<CancellationToken, Task<bool>> InternetPruefer { get; set; } = InternetDirektAsync;

    private static readonly object SondeSchloss = new();
    private static (DateTime Zeit, Task<bool> Ergebnis)? _letzteSonde;

    /// <summary>One shared probe result for a few seconds: many cards ask at the same moment.</summary>
    public static Task<bool> InternetErreichbarAsync()
    {
        lock (SondeSchloss)
        {
            if (_letzteSonde is { } s && DateTime.UtcNow - s.Zeit < TimeSpan.FromSeconds(5)) return s.Ergebnis;
            var neu = Sicher(InternetPruefer(CancellationToken.None));
            _letzteSonde = (DateTime.UtcNow, neu);
            return neu;
        }

        static async Task<bool> Sicher(Task<bool> sonde)
        {
            try { return await sonde; }
            catch (Exception) { return false; }
        }
    }

    /// <summary>
    /// Waits until the internet answers, probing every <paramref name="takt"/>; false if it is still
    /// gone after <paramref name="hoechstens"/>.
    /// </summary>
    public static async Task<bool> AufInternetWartenAsync(TimeSpan hoechstens, TimeSpan takt, CancellationToken abbruch = default)
    {
        var ende = DateTime.UtcNow + hoechstens;
        while (true)
        {
            if (await InternetErreichbarAsync()) return true;
            if (DateTime.UtcNow + takt > ende) return false;
            await Task.Delay(takt, abbruch);
        }
    }

    private static async Task<bool> InternetDirektAsync(CancellationToken abbruch)
    {
        using var rest = CancellationTokenSource.CreateLinkedTokenSource(abbruch);
        rest.CancelAfter(TimeSpan.FromSeconds(5));

        async Task<bool> Tcp(IPAddress adresse)
        {
            try
            {
                using var socket = await SocketVerbindenAsync(adresse, 443, rest.Token);
                return true;
            }
            catch (Exception) { return false; }
        }

        var offen = Anker.Select(Tcp).ToList();
        try
        {
            while (offen.Count > 0)
            {
                var fertig = await Task.WhenAny(offen);
                offen.Remove(fertig);
                if (fertig.Result) return true;
            }
            return false;
        }
        finally
        {
            rest.Cancel();
        }
    }

    /// <summary>
    /// One repeat for a GET that failed on the transport: a single dropped connection must not
    /// turn a card red. An HTTP status is an answer and is returned as it is.
    /// </summary>
    public static async Task<HttpResponseMessage> HolenAsync(HttpClient netz, string adresse, CancellationToken abbruch)
    {
        try
        {
            return await netz.GetAsync(adresse, abbruch);
        }
        catch (Exception ex) when (!abbruch.IsCancellationRequested)
        {
            Diagnose.Gefangen(ex, "netz", Schwere.Warnung);
            await Task.Delay(TimeSpan.FromMilliseconds(600), abbruch);
            return await netz.GetAsync(adresse, abbruch);
        }
    }
}
