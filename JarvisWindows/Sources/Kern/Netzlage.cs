using System.IO;
using System.Net.Http;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Text.RegularExpressions;
using Microsoft.Win32;
using WinNetz = Windows.Networking.Connectivity;

namespace JarvisWindows;

/// <summary>
/// Reine Einordnung einer Verbindungsstörung (wie NetzEinordnung.kt am Handy ab 1.8.1021/1.8.1022 und Netzlage.swift am Mac ab 1.0.88),
/// genutzt von <see cref="Netzlage"/> und Log("fehler", …).
///
/// Nur ein echter Transportfehler (Zeitüberschreitung, Namensauflösung, Verbindungsabbruch) wird überhaupt eingeordnet. Anmelde-, Rechte-,
/// Konfigurations- und Programmfehler bleiben unangetastet Fehler mit Meldung, ebenso Störungen bei Geräten im Heimnetz (Kaffeemaschine, Lampe,
/// Tenda, Tunnel), denn die hängen nicht am Internet. Als Netzunterbrechung gilt ein Transportfehler nur mit einem Beleg aus der Netzlage;
/// sonst ist der Anbieter gestört und die Meldung bleibt.
/// Unter Windows zählt zuerst die Ausnahmekette (HttpRequestException.HttpRequestError, SocketException.SocketErrorCode, TimeoutException);
/// ein Abbruch durch Frank (TaskCanceledException ohne TimeoutException) zählt nie. Ohne Ausnahme entscheidet der Text (deutsch oder englisch).
/// </summary>
public static class NetzEinordnung
{
    public enum Ursache
    {
        /// <summary>Kein Transportfehler: Anmeldung, Rechte, Konfiguration oder Programm. Bisheriger Weg mit Meldung.</summary>
        KeinTransport,
        /// <summary>Transportfehler gegen ein Gerät im Heimnetz oder im Tunnel: hat mit dem Internet nichts zu tun. Bisheriger Weg mit Meldung.</summary>
        LokalesGeraet,
        NetzFehlt,
        NetzInstabil,
        /// <summary>Internet nachweislich erreichbar (Probe gelungen), nur dieser Dienst nicht: echte Störung, Meldung bleibt.</summary>
        Anbieter,
        /// <summary>Netz vom System gemeldet, Probe aber nicht gelaufen (Sprachgespräch): Ursache offen, Meldung bleibt, ohne etwas zu behaupten.</summary>
        Ungeprueft,
    }

    public static string Text(this Ursache u) => u switch
    {
        Ursache.NetzFehlt => "Kein nutzbares Internet zum Störungszeitpunkt",
        Ursache.NetzInstabil => "Instabile oder schwache Internetverbindung zum Störungszeitpunkt",
        Ursache.Anbieter => "Internet zum Störungszeitpunkt erreichbar, nur dieser Dienst antwortete nicht",
        Ursache.Ungeprueft => "Netz vom System als verbunden gemeldet, Internetprobe nicht gelaufen; Ursache offen",
        _ => "",
    };

    public static bool Netzbedingt(this Ursache u) => u is Ursache.NetzFehlt or Ursache.NetzInstabil;

    /// <summary>
    /// Netzlage rund um den Störungszeitpunkt. Nutzbar: aktives Netz, vom System gemeldet, und keine gescheiterte Probe der letzten Minute.
    /// AbbruchImFenster: Das Netz war kurz vor oder nach der Störung unbrauchbar (Abbruch, Wechsel, Ruhezustand, Wiederverbindung).
    /// Sonde: Ergebnis der kurzen Internetprobe an zwei unabhängige Ziele; null = nicht geprüft.
    /// AndereGestoert: Zahl anderer Funktionen mit Transportfehlern kurz davor oder danach.
    /// SignalSchwach: Empfang gemessen schwach (am PC nicht messbar, darum immer false).
    /// </summary>
    public sealed record Lage(bool Nutzbar, bool AbbruchImFenster = false, bool? Sonde = null, int AndereGestoert = 0, bool SignalSchwach = false);

    /// <summary>Ab so vielen anderen gleichzeitig gestörten Funktionen gilt die Verbindung als instabil (drei unabhängige Dienste zusammen).</summary>
    public const int AndereFuerInstabil = 2;

    public static Ursache Einordnen(string text, Exception? ursache, Lage lage)
    {
        if (!Transportfehler(text, ursache)) return Ursache.KeinTransport;
        if (LokalesZiel(text, ursache)) return Ursache.LokalesGeraet;
        return Einordnen(lage);
    }

    /// <summary>Transportfehler ins Internet (nicht ins Heimnetz): nur solche ordnet <see cref="Netzlage"/> ein.</summary>
    public static bool InternetTransport(string text, Exception? ursache) => Transportfehler(text, ursache) && !LokalesZiel(text, ursache);

    /// <summary>Für einen bereits als Transportfehler ins Internet erkannten Fehler.</summary>
    public static Ursache Einordnen(Lage lage)
    {
        if (!lage.Nutzbar) return Ursache.NetzFehlt;
        if (lage.AbbruchImFenster) return Ursache.NetzInstabil;
        if (lage.Sonde == false) return Ursache.NetzFehlt;
        if (lage.SignalSchwach) return Ursache.NetzInstabil;
        // Die gelungene Probe schlägt die Zählung: Mehrere Funktionen können denselben ausgefallenen Anbieter treffen.
        if (lage.Sonde == true) return Ursache.Anbieter;
        if (lage.AndereGestoert >= AndereFuerInstabil) return Ursache.NetzInstabil;
        return Ursache.Ungeprueft;
    }

    /// <summary>Socket-Fehler eines Transportproblems (Zeitüberschreitung, Namensauflösung, keine Verbindung, Abbruch).</summary>
    private static readonly HashSet<SocketError> TransportSocket = new()
    {
        SocketError.TimedOut, SocketError.HostNotFound, SocketError.TryAgain, SocketError.NoData, SocketError.ConnectionReset,
        SocketError.ConnectionRefused, SocketError.NetworkUnreachable, SocketError.HostUnreachable, SocketError.NetworkDown,
        SocketError.ConnectionAborted, SocketError.NotConnected, SocketError.Shutdown, SocketError.NetworkReset, SocketError.HostDown,
    };

    /// <summary>Die Ursachenkette (InnerException, bei AggregateException alle inneren) ohne Schleifen, höchstens 12 Glieder.</summary>
    public static List<Exception> Kette(Exception e)
    {
        var liste = new List<Exception>();
        var offen = new Queue<Exception>();
        offen.Enqueue(e);
        while (offen.Count > 0 && liste.Count < 12)
        {
            var n = offen.Dequeue();
            if (liste.Any(x => ReferenceEquals(x, n))) continue;
            liste.Add(n);
            if (n is AggregateException a) foreach (var i in a.InnerExceptions) offen.Enqueue(i);
            else if (n.InnerException != null) offen.Enqueue(n.InnerException);
        }
        return liste;
    }

    /// <summary>Typische Texte von HttpClient, Winsock und URLSession, deutsch und englisch (viele Fehler stehen nur als Text im Logbuch).</summary>
    private static readonly Regex TransportText = new(
        "the request timed out|zeitüberschreitung bei der anforderung|" +
        "httpclient\\.timeout|the operation has timed out|der vorgang hat das zeitlimit überschritten|operation timed out|" +
        "no such host is known|der angegebene host ist unbekannt|dieser host ist unbekannt|name or service not known|" +
        "a server with the specified hostname could not be found|es wurde kein server mit dem angegebenen hostnamen gefunden|" +
        "a connection attempt failed because the connected party did not properly respond|ein verbindungsversuch ist fehlgeschlagen|" +
        "an existing connection was forcibly closed|eine vorhandene verbindung wurde vom remotehost geschlossen|" +
        "no connection could be made because the target machine actively refused|da der zielcomputer die verbindung verweigerte|" +
        "a socket operation was attempted to an unreachable|ein socketvorgang bezog sich auf ein nicht (verfügbares|erreichbares)|" +
        "unable to read data from the transport connection|unable to write data to the transport connection|" +
        "daten können nicht aus der transportverbindung gelesen werden|the response ended prematurely|" +
        "could not connect to the server|verbindung zum server konnte nicht hergestellt werden|es konnte keine verbindung zum server hergestellt werden|" +
        "the network connection was lost|die netzwerkverbindung wurde unterbrochen|" +
        "the internet connection appears to be offline|die internetverbindung scheint offline zu sein|" +
        "dns lookup failed|die dns-suche ist fehlgeschlagen|" +
        "connection reset by peer|broken pipe|software caused connection abort|network is unreachable|network is down|socket is not connected",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    /// <summary>Anmelde-, Rechte- und Zertifikatsfehler zählen nie als Transportfehler.</summary>
    private static readonly Regex KeinTransportText = new(
        "certificate|zertifikat|trust|unauthori[sz]ed|forbidden|invalid credentials|authenticat|anmeldung|\\b(http|code|status|fehler)\\s*:?\\s*(401|403)\\b",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    /// <summary>Ist der Fehler (Ausnahme oder Text) ein Transportfehler? Anmelde- und Zertifikatsfehler zählen nie dazu.</summary>
    public static bool Transportfehler(string text, Exception? ursache)
    {
        if (ursache != null)
        {
            var k = Kette(ursache);
            if (k.Any(e => e is AuthenticationException || e is UnauthorizedAccessException)) return false;
            foreach (var e in k)
            {
                if (e is TimeoutException) return true;
                if (e is SocketException s && TransportSocket.Contains(s.SocketErrorCode)) return true;
                if (e is HttpRequestException h && h.HttpRequestError is HttpRequestError.NameResolutionError or HttpRequestError.ConnectionError
                        or HttpRequestError.ResponseEnded) return true;
            }
            // Ein gescheiterter TLS-Aufbau zählt nur, wenn darunter ein Abbruch liegt (IOException der Transportverbindung).
            if (k.Any(e => e is HttpRequestException { HttpRequestError: HttpRequestError.SecureConnectionError })
                && k.Any(e => e is IOException && e is not FileNotFoundException && e is not DirectoryNotFoundException)) return true;
        }
        var t = text + " " + string.Join(" ", ursache == null ? Array.Empty<string>() : Kette(ursache).Select(e => e.Message));
        if (KeinTransportText.IsMatch(t)) return false;
        return TransportText.IsMatch(t);
    }

    private static readonly Regex Lokal = new(
        "(^|[^0-9.])(10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}|127\\.0\\.0\\.1)([^0-9]|$)|" +
        "localhost|\\.lan\\b|\\.local\\b|fritz\\.box|tendawifi",
        RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    /// <summary>Die eigene Adresse des Geräts („… from /192.168.178.20 (port 39548)“) ist nie das Ziel.</summary>
    private static readonly Regex EigeneAdresse = new("\\bfrom\\s+/?[0-9a-fA-F:.%\\w-]+(\\s*\\(port\\s*\\d+\\))?", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);

    /// <summary>Ziel im Heimnetz oder Tunnel (private Adresse, .lan, .local …): im Text oder in den Fehlertexten der Kette.</summary>
    public static bool LokalesZiel(string text, Exception? ursache)
    {
        var texte = new List<string> { text };
        if (ursache != null) texte.AddRange(Kette(ursache).Select(e => e.Message));
        return texte.Any(t => Lokal.IsMatch(EigeneAdresse.Replace(t, " ")));
    }
}

/// <summary>
/// Die tatsächliche Internetlage für ganz Jarvis am PC (wie Netzlage.kt am Handy ab 1.8.1021 und Netzlage.swift am Mac): ob gerade nutzbares
/// Internet da ist und wie eine Verbindungsstörung einzuordnen ist, bevor sie als Jarvis-Fehler gemeldet wird.
///
/// - Nutzbar: Internetprofil laut Windows (NetworkInformation, Verbindungsstufe nicht „keine“) und keine gescheiterte Probe der letzten Minute.
///   Gemeldetes Netz entscheidet im Zweifel die Probe.
/// - Netzwechsel meldet Windows selbst (NetworkStatusChanged, kostet weder Akku noch Daten); Ruhezustand zählt als Abbruch. So fallen auch
///   kurze Abbrüche und Wiederverbindungen auf.
/// - Eine kurze Probe an zwei unabhängige Ziele (Google und Cloudflare, je 204 ohne Inhalt) nur bei einem Transportfehler trotz gemeldetem
///   Netz, höchstens einmal je Minute und nie während eines Sprachgesprächs oder Diktats.
/// - Einordnen entscheidet im Hintergrund: Netzunterbrechung (Logbuch-Art „netz“, keine Meldung) oder echte Störung (bisheriger Weg:
///   Logbuch-Fehler mit Meldung, ergänzt um die Netzlage). Ist das Netz in Ordnung, wartet die Entscheidung eine kurze Nachfrist ab, damit
///   ein schwaches Netz, das mehrere Dienste zugleich trifft, nicht als Störung eines einzelnen Anbieters gemeldet wird.
/// </summary>
public sealed class Netzlage
{
    public static Netzlage Shared { get; } = new();
    /// <summary>So lange vor (und während der Nachfrist nach) einer Störung zählt ein Netzabbruch als ihr Grund.</summary>
    public static readonly TimeSpan Fenster = TimeSpan.FromSeconds(60);
    public static readonly TimeSpan Nachfrist = TimeSpan.FromSeconds(90);
    public static readonly TimeSpan AndereZeitraum = TimeSpan.FromMinutes(5);
    public static readonly TimeSpan SondeGilt = TimeSpan.FromSeconds(60);
    public static readonly TimeSpan SondeZeitlimit = TimeSpan.FromSeconds(4);
    public static readonly string[] Sonden = { "https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204" };

    /// <summary>Netzweg laut Windows: Vorhanden = Internetprofil da und Verbindungsstufe nicht „keine“. OhneInternet: Windows meldet nur
    /// lokalen oder eingeschränkten Zugang (Router ohne Verbindung nach außen, Anmeldeseite); dann entscheidet die Probe, ohne Probe gilt das Netz
    /// als nicht nutzbar. Profil: Name des Netzes, damit ein Wechsel (WLAN zu Hotspot) als Abbruch zählt.</summary>
    private sealed record Pfad(bool Vorhanden, string Art, bool Getaktet, bool Datensparmodus, bool OhneInternet = false, string Profil = "");
    private static readonly Pfad KeinNetz = new(false, "", false, false);
    /// <summary>Zählt jede Abfrage des Netzwegs und jeden Ruhezustand: Ein älteres Ergebnis überschreibt nie ein neueres.</summary>
    private int pruefStand;

    private readonly object schloss = new();
    private bool gestartet;
    private Pfad? pfad;
    private bool? zuletztNutzbar;
    private DateTime sondeZeit = DateTime.MinValue;
    private bool? sondeOk;
    private Task<bool?>? sondeLaeuft;
    /// <summary>Zählt jeden vom System gemeldeten Wechsel: Eine Probe, die vorher begann, gilt danach nicht mehr.</summary>
    private int generation;
    private int sondeGeneration;
    /// <summary>Läuft, solange zurückgestellte Aufgaben auf die Wiederkehr warten und das System nichts meldet.</summary>
    private Task? nachholPruefung;
    /// <summary>Wechsel der Nutzbarkeit (Zeit, nutzbar), höchstens 40.</summary>
    private readonly List<(DateTime Zeit, bool Nutzbar)> wechsel = new();
    /// <summary>Transportfehler je Funktion (Zeit, Funktion), höchstens 60.</summary>
    private readonly List<(DateTime Zeit, string Funktion)> stoerungen = new();
    /// <summary>Zurückgestellte Aufgaben, die bei Wiederkehr des Internets nachgeholt werden.</summary>
    private readonly List<Action> nachholen = new();

    private static readonly HttpClient Sitzung = new(new SocketsHttpHandler { ConnectTimeout = SondeZeitlimit, UseCookies = false })
    {
        Timeout = SondeZeitlimit,
    };

    private Netzlage() { }

    public bool Bereit { get { lock (schloss) return gestartet; } }

    public void Starte()
    {
        lock (schloss)
        {
            if (gestartet) return;
            gestartet = true;
        }
        try { WinNetz.NetworkInformation.NetworkStatusChanged += _ => Task.Run(Pruefen); }
        catch (Exception ex) { System.Diagnostics.Debug.WriteLine("Netzlage: Netzwechsel nicht beobachtbar: " + ex.Message); }
        try
        {
            SystemEvents.PowerModeChanged += (_, a) =>
            {
                // Ruhezustand: Das Netz ist weg, bis Windows nach dem Aufwachen wieder ein Profil meldet.
                if (a.Mode == PowerModes.Suspend) Merke(KeinNetz, ausSystem: true, Interlocked.Increment(ref pruefStand));
                else if (a.Mode == PowerModes.Resume) Task.Run(Pruefen);
            };
        }
        catch (Exception ex) { System.Diagnostics.Debug.WriteLine("Netzlage: Ruhezustand nicht beobachtbar: " + ex.Message); }
        Task.Run(Pruefen);
    }

    /// <summary>Liest den Netzweg bei Windows (Internetprofil, Art, Kosten). Scheitert die Abfrage, bleibt der alte Stand.</summary>
    private void Pruefen()
    {
        var nr = Interlocked.Increment(ref pruefStand);
        try
        {
            var p = WinNetz.NetworkInformation.GetInternetConnectionProfile();
            var stufe = p?.GetNetworkConnectivityLevel() ?? WinNetz.NetworkConnectivityLevel.None;
            if (p == null || stufe == WinNetz.NetworkConnectivityLevel.None) { Merke(KeinNetz, ausSystem: true, nr); return; }
            var art = p.IsWlanConnectionProfile ? "WLAN" : p.IsWwanConnectionProfile ? "Mobilfunk"
                : p.NetworkAdapter?.IanaInterfaceType == 6 ? "Kabel" : "anderes Netz";
            var kosten = p.GetConnectionCost();
            var getaktet = kosten.NetworkCostType is WinNetz.NetworkCostType.Fixed or WinNetz.NetworkCostType.Variable;
            Merke(new Pfad(true, art, getaktet, kosten.BackgroundDataUsageRestricted, stufe != WinNetz.NetworkConnectivityLevel.InternetAccess,
                p.ProfileName ?? ""), ausSystem: true, nr);
        }
        catch (Exception ex) { System.Diagnostics.Debug.WriteLine("Netzlage: Netzweg nicht lesbar: " + ex.Message); }
    }

    /// <summary>ausSystem: Wechsel vom System gemeldet (dann gilt eine alte Probe nicht mehr); sonst aus einer Probe beobachtet.</summary>
    private void Merke(Pfad neu, bool ausSystem, int nr)
    {
        var nutzbar = neu.Vorhanden;
        List<Action> faellig = new();
        bool erster;
        lock (schloss)
        {
            // Eine ältere Abfrage, die erst nach einem neueren Stand (etwa dem Ruhezustand) fertig wird, ändert nichts mehr.
            if (nr != Volatile.Read(ref pruefStand)) return;
            var alt = pfad;
            pfad = neu;
            erster = zuletztNutzbar == null;
            if (zuletztNutzbar == nutzbar)
            {
                // Netzwechsel ohne Lücke (WLAN zu Hotspot oder Kabel): zählt als kurzer Abbruch, eine alte Probe gilt nicht mehr.
                if (nutzbar && alt is { Vorhanden: true } && (alt.Art != neu.Art || alt.Profil != neu.Profil))
                {
                    wechsel.Add((DateTime.Now, false));
                    if (wechsel.Count > 40) wechsel.RemoveRange(0, wechsel.Count - 40);
                    sondeZeit = DateTime.MinValue;
                    generation++;
                }
                return;
            }
            zuletztNutzbar = nutzbar;
            if (ausSystem) { sondeZeit = DateTime.MinValue; generation++; }
            if (!erster)
            {
                wechsel.Add((DateTime.Now, nutzbar));
                if (wechsel.Count > 40) wechsel.RemoveRange(0, wechsel.Count - 40);
            }
            if (nutzbar) { faellig = new List<Action>(nachholen); nachholen.Clear(); }
        }
        if (!erster) Log("netz", nutzbar ? "Internet wieder nutzbar" : "Internet nicht nutzbar", wo: "Netzlage", ergebnis: ZustandText());
        foreach (var a in faellig) Ausfuehren(a);
    }

    private static void Ausfuehren(Action a)
    {
        try { a(); } catch (Exception ex) { System.Diagnostics.Debug.WriteLine("Netzlage: Nachholen gescheitert: " + ex.Message); }
    }

    private bool SondeGescheitertFrisch() => sondeOk == false && DateTime.Now - sondeZeit < SondeGilt;

    /// <summary>Ist gerade nutzbares Internet da? Ohne gestarteten Beobachter im Zweifel true, damit nichts grundlos liegen bleibt.
    /// Eine gescheiterte Probe der letzten Minute zählt mit: verbunden ohne Internetzugang.</summary>
    public bool Nutzbar
    {
        get
        {
            lock (schloss)
            {
                if (!gestartet || pfad == null) return true;
                if (!pfad.Vorhanden) return false;
                return !SondeGescheitertFrisch();
            }
        }
    }

    /// <summary>Windows meldet nur lokalen oder eingeschränkten Zugang.</summary>
    private bool OhneInternetLautWindows { get { lock (schloss) return pfad is { Vorhanden: true, OhneInternet: true }; } }

    /// <summary>Vor einer internetabhängigen Hintergrundaufgabe: nutzbar? Gemeldetes Netz entscheidet die Probe (nie im Sprachgespräch,
    /// dann zählt, ob Windows Internetzugang meldet).</summary>
    public async Task<bool> NutzbarGeprueft()
    {
        if (!Nutzbar) return false;
        var s = await Sonde().ConfigureAwait(false);
        return s ?? !OhneInternetLautWindows;
    }

    /// <summary>Stellt eine Aufgabe zurück, bis das Internet wieder nutzbar ist (einmalig; ist es schon da, sofort).</summary>
    public void BeiWiederkehr(Action aktion)
    {
        lock (schloss)
        {
            if (gestartet && (pfad is { Vorhanden: false } || SondeGescheitertFrisch()))
            {
                nachholen.Add(aktion);
                if (nachholen.Count > 20) nachholen.RemoveRange(0, nachholen.Count - 20);
                // Hängt es nur an einer gescheiterten Probe (Netz gemeldet), kommt kein Systemwechsel: jede Minute erneut prüfen, bis
                // das Internet wieder da ist (eine gelungene Probe holt alles nach) oder nichts mehr wartet, höchstens 6 Stunden.
                nachholPruefung ??= Task.Run(async () =>
                {
                    for (var i = 0; i < 360; i++)
                    {
                        await Task.Delay(SondeGilt + TimeSpan.FromSeconds(1)).ConfigureAwait(false);
                        bool netz;
                        lock (schloss)
                        {
                            // Im selben Schritt freigeben: Ein BeiWiederkehr direkt danach startet sonst keine neue Prüfung.
                            if (nachholen.Count == 0) { nachholPruefung = null; return; }
                            netz = pfad is not { Vorhanden: false };
                        }
                        if (netz) await Sonde().ConfigureAwait(false);
                    }
                    lock (schloss) nachholPruefung = null;
                });
                return;
            }
        }
        Ausfuehren(aktion);
    }

    private void NachholenAusfuehren()
    {
        List<Action> faellig;
        lock (schloss) { faellig = new List<Action>(nachholen); nachholen.Clear(); }
        foreach (var a in faellig) Ausfuehren(a);
    }

    /// <summary>Kurzer Zustand fürs Logbuch, ohne Adressen: Netzart, Status, letzte Probe.</summary>
    public string ZustandText()
    {
        Pfad? p; bool? ok; DateTime zeit;
        lock (schloss) { p = pfad; ok = sondeOk; zeit = sondeZeit; }
        if (p == null) return "unbekannt";
        if (!p.Vorhanden) return "kein aktives Netz";
        var t = p.Art + (p.Getaktet ? " (getaktet, etwa Handy-Hotspot)" : "") + (p.Datensparmodus ? ", Datensparmodus" : "");
        if (DateTime.Now - zeit < SondeGilt && ok != null) t += ok == true ? ", Internetprobe gelungen" : ", Internetprobe gescheitert";
        else t += ", Netz gemeldet";
        return t;
    }

    /// <summary>Kurze Internetprobe an zwei unabhängige Ziele; eine Minute gemerkt, nie im Sprachgespräch oder Diktat (dann null). Läuft nie doppelt.</summary>
    public async Task<bool?> Sonde()
    {
        Task<bool?> aufgabe;
        lock (schloss)
        {
            if (DateTime.Now - sondeZeit < SondeGilt && sondeOk != null) return sondeOk;
            if (sondeLaeuft == null)
            {
                sondeLaeuft = Task.Run(Probe);
                sondeGeneration = generation;
            }
            aufgabe = sondeLaeuft;
        }
        var ergebnis = await aufgabe.ConfigureAwait(false);
        bool gueltig;
        lock (schloss)
        {
            if (ReferenceEquals(sondeLaeuft, aufgabe)) sondeLaeuft = null;
            // Hat das System inzwischen einen Wechsel gemeldet, beschreibt das Ergebnis die alte Lage: nicht merken.
            gueltig = sondeGeneration == generation;
            if (gueltig && ergebnis != null) { sondeOk = ergebnis; sondeZeit = DateTime.Now; }
        }
        // Internet nachweislich da: zurückgestellte Aufgaben nachholen, auch ohne Systemwechsel (etwa WLAN blieb, Uplink kam zurück).
        if (gueltig && ergebnis == true) NachholenAusfuehren();
        return ergebnis;
    }

    private static async Task<bool?> Probe()
    {
        // Nie während eines Sprachgesprächs oder Diktats: Die Probe soll kein laufendes Gespräch stören.
        var imGespraech = Haupt.Wert(() => SprachSchleife.Shared.Zustand != SprachZustand.Aus || Diktat.Shared.Aktiv);
        if (imGespraech) return null;
        foreach (var adresse in Sonden)
        {
            try
            {
                using var r = new HttpRequestMessage(HttpMethod.Get, adresse);
                r.Headers.CacheControl = new System.Net.Http.Headers.CacheControlHeaderValue { NoCache = true, NoStore = true };
                using var a = await Sitzung.SendAsync(r).ConfigureAwait(false);
                if ((int)a.StatusCode == 204) return true;
            }
            catch { }
        }
        return false;
    }

    /// <summary>Netzlage für eine Störung um zeit: Abbruch zwischen zeit − Fenster und jetzt, andere gestörte Funktionen im Umkreis.
    /// mitZaehlung = false: ohne andere gestörte Funktionen (vor der Probe, denn die gelungene Probe schlägt die Zählung).</summary>
    private NetzEinordnung.Lage Lage(string funktion, DateTime zeit, bool? sonde, bool mitZaehlung = true)
    {
        var jetzt = DateTime.Now;
        var start = zeit - Fenster;
        var anderStart = zeit - AndereZeitraum;
        bool abbruch; int andere;
        lock (schloss)
        {
            abbruch = wechsel.Any(w => !w.Nutzbar && w.Zeit >= start && w.Zeit <= jetzt);
            andere = stoerungen.Where(s => s.Funktion != funktion && s.Zeit >= anderStart && s.Zeit <= jetzt).Select(s => s.Funktion).Distinct().Count();
        }
        // Ohne Probe (Sprachgespräch) entscheidet Windows' eigene Internetprüfung: nur lokaler Zugang = nicht nutzbar.
        var nutzbar = Nutzbar && !(sonde == null && OhneInternetLautWindows);
        return new NetzEinordnung.Lage(nutzbar, abbruch, sonde, mitZaehlung ? andere : 0, false);
    }

    private bool? FrischeSonde()
    {
        lock (schloss) return DateTime.Now - sondeZeit < SondeGilt ? sondeOk : null;
    }

    /// <summary>Ordnet einen Transportfehler ins Internet ein. Netzbedingt: Logbuch-Eintrag der Art „netz“ ohne Meldung.
    /// Sonst über weiter der bisherige Fehlerweg, ergänzt um die Netzlage („Netzlage: …“).</summary>
    public void Einordnen(string text, string funktion, string? fehler, DateTime zeit, Action<string> weiter)
    {
        lock (schloss)
        {
            stoerungen.Add((zeit, funktion));
            if (stoerungen.Count > 60) stoerungen.RemoveRange(0, stoerungen.Count - 60);
        }
        var zustand = ZustandText();
        Task.Run(async () =>
        {
            try
            {
                // Erst ohne Zählung: Kein Netz, Abbruch oder eine frische gescheiterte Probe entscheiden sofort. Sonst entscheidet die Probe;
                // die Zahl anderer gestörter Funktionen zählt nur, wenn keine Probe laufen durfte (Sprachgespräch).
                var ursache = NetzEinordnung.Einordnen(Lage(funktion, zeit, FrischeSonde() == false ? false : null, mitZaehlung: false));
                if (!ursache.Netzbedingt()) ursache = NetzEinordnung.Einordnen(Lage(funktion, zeit, await Sonde().ConfigureAwait(false)));
                if (ursache.Netzbedingt()) { Abschliessen(text, fehler, zeit, ursache, zustand, weiter); return; }
                // Netz sieht gut aus: kurze Nachfrist, ob andere Dienste mitbetroffen sind oder das Netz doch wegbricht. Vorläufiger
                // Eintrag sofort, damit die Störung auch bei einem Beenden in der Nachfrist im Logbuch steht.
                Log("netz", $"Verbindungsstörung, Einordnung folgt (Netzunterbrechung oder Fehler): {text}", wo: "Netzlage",
                    ergebnis: (fehler ?? text).Schnitt(300) + $" ({zustand})", zeit: zeit);
                await Task.Delay(Nachfrist).ConfigureAwait(false);
                var spaeter = FrischeSonde() ?? await Sonde().ConfigureAwait(false);
                Abschliessen(text, fehler, zeit, NetzEinordnung.Einordnen(Lage(funktion, zeit, spaeter)), zustand, weiter);
            }
            catch (Exception ex)
            {
                // Die Einordnung selbst darf keinen Fehler verschlucken: dann der bisherige Weg ohne Zusatz.
                System.Diagnostics.Debug.WriteLine("Netzlage: Einordnung gescheitert: " + ex.Message);
                weiter("");
            }
        });
    }

    private static void Abschliessen(string text, string? fehler, DateTime zeit, NetzEinordnung.Ursache ursache, string zustand, Action<string> weiter)
    {
        var netzText = $"Netzlage: {ursache.Text()} ({zustand})";
        if (ursache.Netzbedingt())
            Log("netz", $"Netzunterbrechung: {text}", wo: "Netzlage", ergebnis: string.Join(" | ", new[] { netzText, fehler }.Where(x => x != null)), zeit: zeit);
        else weiter(netzText);
    }

    /// <summary>Wie Log("fehler", …), aber die Mitteilung baut der Aufrufer selbst (melde mit dem Netzlage-Zusatz, etwa mit Vorrang und Stimme).
    /// Ein Transportfehler ins Internet wird vorher eingeordnet: Netzunterbrechung = nur Logbuch, sonst melde.
    /// zeit: Zeitpunkt des Fehlers; der Aufrufer reicht ihn an FehlerMelder.Melde weiter (auch nach der Nachfrist).</summary>
    public static void MeldeEingeordnet(string text, Exception? ursache, DateTime zeit, Action<string> melde)
    {
        var fehlerText = ursache?.Message;
        if (!Shared.Bereit || !NetzEinordnung.InternetTransport(text + " " + (fehlerText ?? ""), ursache)) { melde(""); return; }
        Shared.Einordnen(text, FehlerMelder.Bereich(text), fehlerText, zeit, melde);
    }
}
