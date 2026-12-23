using System.Net;
using System.Net.Sockets;

namespace JarvisWindows;

/// <summary>Verbindet mit der ersten Adresse eines Servers, die antwortet. Nacheinander probiert, kosteten zwei Sperradressen des
/// WLAN-Namensdienstes (nehmen nie eine Verbindung an) je 10 Sekunden: zusammen genau die 20 Sekunden Frist von `initialize`
/// („Handy-Jarvis nicht erreichbar“, 23.12.2026). Darum startet die nächste Adresse nach kurzem Abstand, ohne auf die vorige zu warten.</summary>
public static class Verbindungswettlauf
{
    public static readonly TimeSpan JeAdresse = TimeSpan.FromSeconds(10);
    public static readonly TimeSpan Staffel = TimeSpan.FromMilliseconds(250);

    private const string ZeitlimitMarke = "JarvisWindows.Zeitlimits";

    /// <summary>Mindestens zwei Adressen blieben stumm. Nacheinander lief dabei die Frist der Anfrage ab („Zeitüberschreitung der Anfrage.“);
    /// der Wettlauf ist vorher fertig, und ohne dies stünde im Logbuch stattdessen „The operation was canceled“.</summary>
    public static bool MehrereStumm(Exception? ex) => ex?.Data[ZeitlimitMarke] is int n && n >= 2;

    /// <summary>IPv4 zuerst: IPv6 ist hier oft vergeben, aber tot.</summary>
    public static List<IPAddress> Ordnen(IEnumerable<IPAddress> adressen)
        => adressen.Distinct().OrderBy(a => a.AddressFamily == AddressFamily.InterNetwork ? 0 : 1).ToList();

    public static async Task<Socket> Verbinde(IReadOnlyList<IPAddress> adressen, int port, CancellationToken ct, TimeSpan? jeAdresse = null)
        => await Lauf(adressen, (a, t) => VerbindeEine(a, port, t), jeAdresse ?? JeAdresse, Staffel, ct).ConfigureAwait(false);

    private static async Task<Socket> VerbindeEine(IPAddress a, int port, CancellationToken ct)
    {
        var s = new Socket(a.AddressFamily, SocketType.Stream, ProtocolType.Tcp) { NoDelay = true };
        try
        {
            s.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.KeepAlive, true);
            await s.ConnectAsync(a, port, ct).ConfigureAwait(false);
            return s;
        }
        catch { s.Dispose(); throw; }
    }

    /// <summary>Die erste gelungene Verbindung gewinnt, die übrigen werden geschlossen. Scheitern alle, kommt wie bisher der Fehler der letzten
    /// Adresse (daran hängt die Einordnung der Störung). [verbinden] ist austauschbar, damit sich der Ablauf ohne Netz prüfen lässt.</summary>
    public static async Task<T> Lauf<T>(IReadOnlyList<IPAddress> adressen, Func<IPAddress, CancellationToken, Task<T>> verbinden,
        TimeSpan jeAdresse, TimeSpan staffel, CancellationToken ct) where T : class, IDisposable
    {
        if (adressen.Count == 0) throw new SocketException((int)SocketError.HostNotFound);
        using var ende = CancellationTokenSource.CreateLinkedTokenSource(ct);
        var alle = new List<Task<T>>();
        T? sieger = null;

        async Task<T> Versuch(IPAddress a)
        {
            using var frist = CancellationTokenSource.CreateLinkedTokenSource(ende.Token);
            frist.CancelAfter(jeAdresse);
            return await verbinden(a, frist.Token).ConfigureAwait(false);
        }

        try
        {
            while (true)
            {
                if (alle.Count < adressen.Count) alle.Add(Versuch(adressen[alle.Count]));
                var letzte = alle.Count == adressen.Count;
                var takt = letzte ? null : Task.Delay(staffel, ende.Token);
                while (true)
                {
                    ct.ThrowIfCancellationRequested();
                    // Erst die offenen, dann der Sieger: Andersherum ginge eine Verbindung verloren, die genau dazwischen gelingt.
                    var offen = alle.Where(t => !t.IsCompleted).Cast<Task>().ToList();
                    sieger = alle.FirstOrDefault(t => t.IsCompletedSuccessfully)?.Result;
                    if (sieger != null) return sieger;
                    if (offen.Count == 0) break;   // alle bisherigen gescheitert: sofort die nächste
                    if (takt != null) offen.Add(takt);
                    if (await Task.WhenAny(offen).ConfigureAwait(false) == takt) break;
                }
                if (!letzte) continue;
                // Hier sind alle gescheitert: wirft den Fehler der letzten Adresse.
                try { return await alle[^1].ConfigureAwait(false); }
                catch (Exception ex) { ex.Data[ZeitlimitMarke] = alle.Count(t => t.IsCanceled); throw; }
            }
        }
        finally
        {
            ende.Cancel();
            // Späte Sieger schließen und späte Fehler ansehen (sonst gälten sie als unbeobachtet).
            foreach (var t in alle)
                _ = t.ContinueWith(v =>
                {
                    if (v.IsCompletedSuccessfully) { if (!ReferenceEquals(v.Result, sieger)) v.Result.Dispose(); }
                    else _ = v.Exception;
                }, CancellationToken.None, TaskContinuationOptions.ExecuteSynchronously, TaskScheduler.Default);
        }
    }
}
