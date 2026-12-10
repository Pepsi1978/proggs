using System.Net;
using System.Net.Http.Headers;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;

namespace JarvisWindows;

/// <summary>Was von der Suno-Anmeldung gespeichert bleibt: nur verschlüsselt im Tresor („suno“), nie im Gedächtnis oder Klartext.</summary>
public sealed class SunoZugang
{
    public string? ClientId { get; set; }
    public string? ClientRuecksprung { get; set; }
    public string? Access { get; set; }
    public string? Refresh { get; set; }
    public DateTime? Ablauf { get; set; }
    public string? Scope { get; set; }
    public DateTime? Seit { get; set; }

    public SunoZugang Kopie() => (SunoZugang)MemberwiseClone();
}

/// <summary>Für die Oberfläche: Stand der Suno-Verbindung (wie SunoKonto.stand/anmeldungLaeuft/meldung am Handy). Läuft auf dem Hauptfaden.</summary>
public sealed class SunoAnzeige : Beobachtbar
{
    public static SunoAnzeige Shared { get; } = new();

    private bool _verbunden;
    public bool Verbunden { get => _verbunden; set => Setze(ref _verbunden, value); }
    private bool _anmeldungLaeuft;
    public bool AnmeldungLaeuft { get => _anmeldungLaeuft; set => Setze(ref _anmeldungLaeuft, value); }
    private string? _meldung;
    public string? Meldung { get => _meldung; set => Setze(ref _meldung, value); }
    private string _scopes = "";
    public string Scopes { get => _scopes; set => Setze(ref _scopes, value); }
    private DateTime? _seit;
    public DateTime? Seit { get => _seit; set => Setze(ref _seit, value); }
    private SunoMcp.WerkzeugListe? _liste;
    public SunoMcp.WerkzeugListe? Liste { get => _liste; set => Setze(ref _liste, value); }

    private CancellationTokenSource? ablaufWecker;

    private SunoAnzeige() { }

    public void Auffrischen() => Haupt.Post(() =>
    {
        var (z, istVerbunden) = SunoKonto.Shared.Stand();
        var l = SunoMcp.Shared.Liste();
        Verbunden = istVerbunden;
        // Ohne Refresh-Token endet die Verbindung mit dem Zugangstoken: dann neu anzeigen.
        ablaufWecker?.Cancel();
        ablaufWecker = null;
        if (istVerbunden && z.Refresh == null && z.Ablauf is { } ablauf)
        {
            // Die Anzeige ist ein dauerhaftes Einzelstück (Shared): starke Bindung ist hier unbedenklich.
            var wecker = new CancellationTokenSource();
            ablaufWecker = wecker;
            // Task.Delay nimmt höchstens gut 24 Tage; ein Zugangstoken läuft weit früher ab.
            var sekunden = Math.Min(Math.Max(1, (ablauf - DateTime.Now).TotalSeconds + 1), 20 * 24 * 3600);
            _ = Wecke(sekunden, wecker.Token);
        }
        Scopes = z.Scope ?? "";
        Seit = z.Seit;
        Liste = l;
    });

    private async Task Wecke(double sekunden, CancellationToken ct)
    {
        try { await Task.Delay(TimeSpan.FromSeconds(sekunden), ct); }
        catch (OperationCanceledException) { return; }
        if (!ct.IsCancellationRequested) Auffrischen();
    }

    public void AnmeldungStarten()
    {
        if (AnmeldungLaeuft) return;
        Meldung = "Die Suno-Anmeldung ist im Browser geöffnet. Melde dich dort an und erlaube Jarvis den Zugriff (höchstens fünf Minuten).";
        AnmeldungLaeuft = true;
        Haupt.Post(async () =>
        {
            var grund = await SunoKonto.Shared.Anmelden();
            AnmeldungLaeuft = false;
            Meldung = grund ?? $"Suno ist verbunden. {SunoMcp.Shared.Beschreibung()}.";
            Auffrischen();
        });
    }

    public void AktualisierenStarten()
    {
        Meldung = "Lese das Werkzeugangebot bei Suno …";
        Haupt.Post(async () =>
        {
            try { Meldung = $"Aktuell: {(await SunoMcp.Shared.WerkzeugeAktualisieren()).Werkzeuge.Count} Suno-Werkzeuge."; }
            catch (Exception ex) { Meldung = ex.Message.Length > 0 ? ex.Message : "Das Werkzeugangebot ließ sich nicht lesen."; }
            Auffrischen();
        });
    }

    public void AnmeldungAbbrechen() => SunoKonto.Shared.AnmeldungAbbrechen();

    public void TrennenStarten()
    {
        Haupt.Post(async () =>
        {
            var widerrufen = await SunoKonto.Shared.Trennen();
            Meldung = widerrufen ? $"Suno ist getrennt. Jarvis hat die Anmeldung bei Suno widerrufen und auf diesem {AppInfo.Kurz} gelöscht."
                : $"Suno ist auf diesem {AppInfo.Kurz} getrennt und die Anmeldung gelöscht. Den Widerruf bei Suno konnte Jarvis nicht bestätigen (Netz oder Suno nicht erreichbar).";
            Auffrischen();
        });
    }
}

/// <summary>Franks Suno-Konto am offiziellen Suno-MCP (`https://api.suno.com/mcp`, Beta seit 28.10.2026), wie SunoKonto.kt am Handy (1.8.1025).
///
/// Anmeldung nach OAuth 2.1 für native Apps (RFC 8252): Jarvis registriert sich einmal selbst als öffentlicher Client
/// (Dynamic Client Registration, kein Geheimnis), öffnet die Suno-Anmeldung im Browser und nimmt den Code über eine
/// Loopback-Adresse an (`http://127.0.0.1:&lt;PORT&gt;/callback`). Suno lehnt eigene App-Schemata als Rücksprung ab, Loopback nimmt es an.
/// Die Registrierung geschieht bei jeder Anmeldung frisch: Ein von Suno abgeräumter alter Client führte sonst ins Leere.
/// Code-Tausch mit PKCE (S256), Erneuerung über das Refresh-Token (`offline_access`). Eigene Anmeldung nur für diesen Rechner: Das Handy bleibt
/// unabhängig verbunden. Alle Schlüssel liegen nur verschlüsselt im Tresor dieses Rechners.
///
/// Actor am Mac: Der Zustand steht hier unter einem Schloss, das nie über ein await gehalten wird.</summary>
public sealed class SunoKonto
{
    public const string McpURL = "https://api.suno.com/mcp";
    private const string AuthBasis = "https://studio-api-prod.suno.com/api/v2/external/oauth";
    private const string Authorize = AuthBasis + "/authorize/";
    private const string TokenAdresse = AuthBasis + "/token/";
    private const string Registrierung = AuthBasis + "/register/";
    private const string Widerruf = AuthBasis + "/revoke_token/";
    /// <summary>Fester Loopback-Port: Die Rücksprungadresse ist bei Suno genau so registriert.</summary>
    public const int Port = 38_765;
    public static readonly string Ruecksprung = $"http://127.0.0.1:{Port}/callback";
    /// <summary>Alle Berechtigungen, die der Suno-MCP laut seinen öffentlichen Metadaten anbietet: Jarvis soll alles können, was das Konto darf.</summary>
    public const string Scopes = "api:v0 credits:spend download library:read library:search library:write offline_access profile:read";
    private static readonly TimeSpan AnmeldeZeit = TimeSpan.FromMinutes(5);
    private const string TresorName = "suno";
    /// <summary>Fristen wie die URLSession am Mac: 180 s je Anfrage ohne Daten, 600 s für eine ganze Antwort.</summary>
    public const double Leerlauf = 180;
    public const double Gesamt = 600;

    // Nach den statischen Feldern: Der Konstruktor braucht sie.
    public static SunoKonto Shared { get; } = new();

    private readonly object schloss = new();
    /// <summary>Hält Kopie und Schreiben in den Tresor zusammen: Sonst überholt ein älterer Stand einen neueren.</summary>
    private readonly object tresorSchloss = new();
    private SunoZugang zugang;

    private SunoKonto()
    {
        zugang = Tresor.Lade<SunoZugang>(TresorName) ?? new SunoZugang();
        Geheimnisse.Setzen("suno", new[] { zugang.Access ?? "", zugang.Refresh ?? "" });
    }

    /// <summary>Verbunden = erneuerbar (Refresh-Token) oder ein noch gültiges Zugangstoken.</summary>
    public bool Verbunden { get { lock (schloss) return IstVerbunden(zugang); } }

    private static bool IstVerbunden(SunoZugang z) => z.Refresh != null || (z.Access != null && (z.Ablauf ?? DateTime.MinValue) > DateTime.Now);

    /// <summary>Zugang und Verbindungsstand aus einem Zustand (für die Oberfläche).</summary>
    public (SunoZugang, bool) Stand() { lock (schloss) return (zugang.Kopie(), IstVerbunden(zugang)); }

    private void Sichern()
    {
        lock (tresorSchloss)
        {
            SunoZugang kopie;
            lock (schloss) kopie = zugang.Kopie();
            Tresor.Sichere(kopie, TresorName);
            Geheimnisse.Setzen("suno", new[] { kopie.Access ?? "", kopie.Refresh ?? "" });
        }
        SunoAnzeige.Shared.Auffrischen();
    }

    public sealed class Fehler : Exception
    {
        public Fehler(string text) : base(text) { }
    }

    /// <summary>Nicht oder nicht mehr verbunden: Frank muss sich (neu) anmelden.</summary>
    public sealed class NichtVerbunden : Exception
    {
        public string Text { get; }
        public NichtVerbunden(string text) : base($"{text} Frank kann Suno in Jarvis unter Einstellungen → Konten und APIs, Bereich Suno verbinden.") { Text = text; }
    }

    private sealed class TokenFehler : Exception
    {
        public bool Ungueltig { get; }
        /// <summary>Suno kennt die registrierte Anwendung nicht mehr: Beim nächsten Anmelden neu registrieren.</summary>
        public bool ClientUngueltig { get; }
        public TokenFehler(bool ungueltig, bool clientUngueltig, string text) : base(text) { Ungueltig = ungueltig; ClientUngueltig = clientUngueltig; }
    }

    // MARK: Anmeldung

    private bool anmeldungLaeuft;
    private SunoRuecksprung? empfaenger;
    /// <summary>Abbrechen vor dem Öffnen des Browsers (während der Registrierung): Die Anmeldung endet dann, bevor der Browser aufgeht.</summary>
    private bool abbruchGewuenscht;
    /// <summary>Zählt jedes Trennen: Eine Erneuerung, die vorher begann, speichert danach nichts mehr.</summary>
    private int generation;

    /// <summary>Bricht eine laufende Anmeldung im Browser ab (der Empfänger gibt den Port sofort frei).</summary>
    public void AnmeldungAbbrechen()
    {
        SunoRuecksprung? e;
        lock (schloss) { e = empfaenger; if (anmeldungLaeuft) abbruchGewuenscht = true; }
        e?.Abbrechen();
    }

    /// <summary>Ganze Anmeldung: Client registrieren, Browser öffnen, auf den Rücksprung warten, Code tauschen.
    /// Gibt null zurück, wenn es geklappt hat, sonst den Grund in einem Satz.</summary>
    public async Task<string?> Anmelden()
    {
        lock (schloss)
        {
            if (anmeldungLaeuft) return "Die Suno-Anmeldung läuft schon im Browser.";
            anmeldungLaeuft = true;
            abbruchGewuenscht = false;
        }
        try
        {
            // Bei jeder Anmeldung frisch registrieren: Ein von Suno abgeräumter alter Client führte sonst ins Leere.
            var clientId = await ClientRegistrieren();
            var verifier = Zufall(48);
            var challenge = B64(SHA256.HashData(Encoding.UTF8.GetBytes(verifier)));
            var zustand = Zufall(24);
            var werte = new (string Name, string Wert)[]
            {
                ("response_type", "code"), ("client_id", clientId), ("redirect_uri", Ruecksprung), ("scope", Scopes),
                ("state", zustand), ("code_challenge", challenge), ("code_challenge_method", "S256"), ("resource", McpURL),
            };
            if (!Uri.TryCreate(Authorize + "?" + string.Join("&", werte.Select(w => w.Name + "=" + Uri.EscapeDataString(w.Wert))), UriKind.Absolute, out var adresse))
                return "Die Suno-Anmeldeadresse ließ sich nicht bilden.";
            // Erst lauschen, dann den Browser öffnen: Sonst könnte ein schneller Rücksprung (schon angemeldet) ins Leere gehen.
            var e = new SunoRuecksprung(zustand);
            await e.Starten();
            bool abgebrochen;
            lock (schloss) { empfaenger = e; abgebrochen = abbruchGewuenscht; }
            if (abgebrochen) e.Abbrechen();
            try
            {
                if (!abgebrochen) Haupt.Post(() => Bau.Oeffne(adresse));
                var code = await e.Warte(AnmeldeZeit);
                await CodeTauschen(clientId, code, verifier);
                string scope;
                lock (schloss) scope = zugang.Scope ?? "";
                Log("werkzeug", $"Suno: Konto verbunden (Berechtigungen: {scope})", wo: "Suno");
                // Neue Anmeldung, neue Sitzung; gleich danach das tatsächliche Werkzeugangebot holen: erst dann weiß Jarvis, was dieses Konto kann.
                SunoMcp.Shared.SitzungZuruecksetzen();
                try { await SunoMcp.Shared.WerkzeugeAktualisieren(); }
                catch (Exception ex) { Log("fehler", $"Suno Werkzeugliste: {ex.Message}", wo: "Suno", ursache: ex); }
                AppSteuerung.Shared.FensterZeigen();
                return null;
            }
            finally
            {
                e.Beenden();
                lock (schloss) empfaenger = null;
            }
        }
        catch (SunoRuecksprung.Fehler f)
        {
            return f.Art switch
            {
                SunoRuecksprung.FehlerArt.Belegt => $"Der Anmelde-Empfänger auf diesem {AppInfo.Kurz} ist belegt (Port {Port}). Bitte gleich noch einmal versuchen.",
                SunoRuecksprung.FehlerArt.Zeit => "Die Suno-Anmeldung wurde nicht innerhalb von fünf Minuten abgeschlossen.",
                SunoRuecksprung.FehlerArt.Abgelehnt => $"Suno hat die Anmeldung abgelehnt ({f.Grund}).",
                _ => "Die Suno-Anmeldung ist abgebrochen.",
            };
        }
        catch (TokenFehler f) when (f.ClientUngueltig)
        {
            // Betrifft nur den eben registrierten Client; der nächste Versuch registriert ohnehin neu.
            return $"{f.Message} Bitte noch einmal verbinden; Jarvis meldet sich dabei neu bei Suno an.";
        }
        catch (Exception ex)
        {
            Log("fehler", $"Suno Anmeldung: {ex.Message}", wo: "Suno", ursache: ex);
            return ex.Message.Length == 0 ? "Die Suno-Anmeldung ist gescheitert." : ex.Message;
        }
        finally
        {
            lock (schloss) anmeldungLaeuft = false;
        }
    }

    /// <summary>Selbstregistrierung bei Suno als öffentlicher Client mit Loopback-Rücksprung; gespeichert wird die Kennung erst mit den Tokens.</summary>
    private static async Task<string> ClientRegistrieren()
    {
        var koerper = new JSONObjekt
        {
            ["client_name"] = "Jarvis", ["redirect_uris"] = new List<object?> { Ruecksprung }, ["grant_types"] = new List<object?> { "authorization_code", "refresh_token" },
            ["response_types"] = new List<object?> { "code" }, ["token_endpoint_auth_method"] = "none", ["scope"] = Scopes,
        };
        using var r = new HttpRequestMessage(HttpMethod.Post, Registrierung) { Content = GehirnNetz.JsonInhalt(koerper) };
        var (code, d) = await GehirnNetz.Anfrage(r, Leerlauf);
        var j = JSON.Objekt(d);
        var id = j?.Text("client_id");
        if (code < 200 || code >= 300 || string.IsNullOrEmpty(id))
        {
            var beschreibung = j?.Text("error_description");
            var grund = string.IsNullOrEmpty(beschreibung) ? Encoding.UTF8.GetString(d).Kappe(120) : beschreibung;
            throw new Fehler($"Suno hat Jarvis nicht als Anwendung registriert ({code}: {grund}).");
        }
        return id;
    }

    private async Task CodeTauschen(string clientId, string code, string verifier)
    {
        var j = await TokenAnfrage(new Dictionary<string, string>
        {
            ["grant_type"] = "authorization_code", ["code"] = code, ["redirect_uri"] = Ruecksprung,
            ["client_id"] = clientId, ["code_verifier"] = verifier, ["resource"] = McpURL,
        });
        lock (schloss)
        {
            // Neue Anmeldung: alles Alte ersetzen, die frisch registrierte Kennung gehört zu diesen Tokens.
            generation += 1;
            zugang = new SunoZugang { ClientId = clientId, ClientRuecksprung = Ruecksprung };
            UebernimmTokens(j, neu: true);
        }
        Sichern();
    }

    /// <summary>Formular-Kodierung nur mit den nicht reservierten Zeichen (A–Z, a–z, 0–9, - . _ ~), wie am Mac.</summary>
    private static string Formular(Dictionary<string, string> werte)
        => string.Join("&", werte.Select(w => Uri.EscapeDataString(w.Key) + "=" + Uri.EscapeDataString(w.Value)));

    private static HttpRequestMessage FormularAnfrage(string adresse, Dictionary<string, string> werte)
    {
        var r = new HttpRequestMessage(HttpMethod.Post, adresse) { Content = new StringContent(Formular(werte), new UTF8Encoding(false)) };
        r.Content.Headers.ContentType = new MediaTypeHeaderValue("application/x-www-form-urlencoded");
        return r;
    }

    private static async Task<JSONObjekt> TokenAnfrage(Dictionary<string, string> werte)
    {
        using var r = FormularAnfrage(TokenAdresse, werte);
        r.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
        var (code, d) = await GehirnNetz.Anfrage(r, Leerlauf);
        var j = JSON.Objekt(d);
        if (code < 200 || code >= 300 || j == null || string.IsNullOrEmpty(j.Text("access_token")))
        {
            var art = j?.Text("error");
            var beschreibung = j?.Text("error_description");
            var grund = !string.IsNullOrEmpty(beschreibung) ? beschreibung : !string.IsNullOrEmpty(art) ? art : $"HTTP {code}";
            // invalid_grant (Token widerrufen) und invalid_client/unauthorized_client (Client von Suno abgeräumt): neu anmelden.
            var clientWeg = art == "invalid_client" || art == "unauthorized_client";
            throw new TokenFehler(art == "invalid_grant" || clientWeg, clientWeg, $"Suno hat die Anmeldung nicht angenommen ({grund}).");
        }
        return j;
    }

    /// <summary>Nur unter dem Schloss aufrufen; danach Sichern().</summary>
    private void UebernimmTokens(JSONObjekt j, bool neu)
    {
        var dauer = Math.Max(j.Zahl("expires_in") ?? 3600, 60);
        zugang.Access = j.Text("access_token");
        zugang.Ablauf = DateTime.Now.AddSeconds(dauer);
        // Manche Server drehen das Refresh-Token bei jeder Erneuerung; ohne neues bleibt das alte gültig.
        if (j.Text("refresh_token") is { Length: > 0 } r) zugang.Refresh = r;
        if (j.Text("scope") is { Length: > 0 } s) zugang.Scope = s; else if (neu) zugang.Scope = Scopes;
        if (neu) zugang.Seit = DateTime.Now;
    }

    private Task<string>? erneuerung;

    /// <summary>Ein gültiges Zugangstoken, bei Bedarf erneuert. `erzwingen` nach einer 401-Antwort des Servers.
    /// Eine abgelaufene, nicht erneuerbare Anmeldung wird gelöscht und meldet `NichtVerbunden`.</summary>
    public async Task<string> Token(bool erzwingen = false, CancellationToken ct = default)
    {
        Task<string> t;
        lock (schloss)
        {
            if (!erzwingen && zugang.Access is { } a && zugang.Ablauf is { } ablauf && ablauf.AddSeconds(-60) > DateTime.Now) return a;
            // Nur eine Erneuerung zugleich (wie die tokenSperre am Handy): ein gedrehtes Refresh-Token gilt nur einmal.
            // Eigene Aufgabe ohne ct: Ein Abbruch darf ein schon gedrehtes Refresh-Token nicht verlieren.
            if (erneuerung == null)
            {
                var neu = Task.Run(Erneuern);
                erneuerung = neu;
                _ = neu.ContinueWith(x => { _ = x.Exception; lock (schloss) if (erneuerung == neu) erneuerung = null; }, TaskScheduler.Default);
            }
            t = erneuerung;
        }
        return await t.WaitAsync(ct);
    }

    private async Task<string> Erneuern()
    {
        string refresh = "", clientId = "";
        var start = 0;
        string? grund = null;
        var geleert = false;
        lock (schloss)
        {
            if (zugang.Refresh == null)
            {
                var warDa = zugang.Access != null;
                // Nicht erneuerbar: als getrennt zeigen, damit Oberfläche und Anweisung wieder „nicht verbunden“ sagen.
                if (warDa) { Leeren(); geleert = true; }
                grund = warDa ? "Die Suno-Anmeldung ist abgelaufen." : "Suno ist nicht verbunden.";
            }
            else if (zugang.ClientId == null)
            {
                Leeren();
                geleert = true;
                grund = "Suno ist nicht verbunden.";
            }
            else
            {
                refresh = zugang.Refresh;
                clientId = zugang.ClientId;
                start = generation;
            }
        }
        if (grund != null)
        {
            if (geleert) Sichern();
            throw new NichtVerbunden(grund);
        }
        JSONObjekt j;
        try
        {
            j = await TokenAnfrage(new Dictionary<string, string> { ["grant_type"] = "refresh_token", ["refresh_token"] = refresh, ["client_id"] = clientId, ["resource"] = McpURL });
        }
        catch (TokenFehler f)
        {
            // Inzwischen getrennt und neu angemeldet: Die Ablehnung betrifft das alte Token, die neue Anmeldung bleibt.
            bool gleicheAnmeldung;
            lock (schloss) gleicheAnmeldung = start == generation;
            if (!gleicheAnmeldung) throw new NichtVerbunden("Suno ist nicht verbunden.");
            if (f.ClientUngueltig) ClientVergessen();
            if (f.Ungueltig) { Loeschen(); throw new NichtVerbunden("Die Suno-Anmeldung ist abgelaufen oder wurde widerrufen."); }
            throw;
        }
        bool gleich;
        string? access = null;
        lock (schloss)
        {
            gleich = start == generation;
            if (gleich)
            {
                UebernimmTokens(j, neu: false);
                access = zugang.Access;
            }
        }
        // Während der Anfrage getrennt: nichts mehr speichern, das neue Token gleich widerrufen.
        if (!gleich)
        {
            if (j.Text("refresh_token") is { } neu) await Widerrufen(new List<(string, string)> { (neu, "refresh_token") });
            throw new NichtVerbunden("Suno ist nicht verbunden.");
        }
        Sichern();
        if (access == null) throw new NichtVerbunden("Suno ist nicht verbunden.");
        return access;
    }

    /// <summary>Trennen: erst alles Gespeicherte löschen (laufende Erneuerungen speichern danach nichts mehr), dann die Token bei Suno widerrufen,
    /// soweit erreichbar. true = Widerruf bestätigt.</summary>
    public async Task<bool> Trennen()
    {
        var paare = new List<(string, string)>();
        string? clientId;
        lock (schloss)
        {
            if (zugang.Refresh != null) paare.Add((zugang.Refresh, "refresh_token"));
            if (zugang.Access != null) paare.Add((zugang.Access, "access_token"));
            clientId = zugang.ClientId;
            generation += 1;
            Leeren();
        }
        Sichern();
        SunoMcp.Shared.Vergessen();
        var ok = await Widerrufen(paare, clientId);
        Log("werkzeug", $"Suno: Konto getrennt{(ok ? "" : " (Widerruf bei Suno nicht bestätigt)")}", wo: "Suno");
        return ok;
    }

    private async Task<bool> Widerrufen(List<(string Token, string Art)> paare, string? clientId = null)
    {
        var alle = paare.Count > 0;
        foreach (var (token, art) in paare)
        {
            var werte = new Dictionary<string, string> { ["token"] = token, ["token_type_hint"] = art };
            string? c;
            lock (schloss) c = clientId ?? zugang.ClientId;
            if (c != null) werte["client_id"] = c;
            int code;
            try
            {
                using var r = FormularAnfrage(Widerruf, werte);
                (code, _) = await GehirnNetz.Anfrage(r, 20);
            }
            catch (Exception) { code = 0; }
            if (code < 200 || code >= 300) alle = false;
        }
        return alle;
    }

    /// <summary>Nach `NichtVerbunden` vom Server (zweite 401): als getrennt zeigen.</summary>
    public void Abgelaufen()
    {
        bool geaendert;
        lock (schloss)
        {
            geaendert = zugang.Access != null || zugang.Refresh != null;
            if (geaendert) Leeren();
        }
        if (geaendert) Sichern();
    }

    private void ClientVergessen()
    {
        lock (schloss)
        {
            zugang.ClientId = null;
            zugang.ClientRuecksprung = null;
        }
        Sichern();
    }

    private void Loeschen()
    {
        lock (schloss) Leeren();
        Sichern();
    }

    /// <summary>Nur unter dem Schloss aufrufen.</summary>
    private void Leeren()
    {
        zugang.Access = null; zugang.Refresh = null; zugang.Ablauf = null; zugang.Scope = null; zugang.Seit = null;
    }

    private static string Zufall(int bytes) => B64(RandomNumberGenerator.GetBytes(bytes));

    private static string B64(byte[] d) => Convert.ToBase64String(d).Replace("+", "-").Replace("/", "_").Replace("=", "");
}

/// <summary>Nimmt den Rücksprung des Browsers auf 127.0.0.1 an, antwortet mit einer kleinen Seite und liefert den Code. Fremde oder leere
/// Verbindungen (Browser öffnen gern Sockets auf Vorrat) werden übergangen; nur die Gesamtfrist beendet das Warten.
/// TcpListener statt HttpListener: Der bräuchte unter Windows eine URL-Freigabe (netsh http add urlacl).</summary>
public sealed class SunoRuecksprung
{
    public enum FehlerArt { Belegt, Zeit, Abgelehnt, Abgebrochen }

    public sealed class Fehler : Exception
    {
        public FehlerArt Art { get; }
        public string Grund { get; }
        public Fehler(FehlerArt art, string grund = "") : base(art == FehlerArt.Abgelehnt ? $"Suno hat die Anmeldung abgelehnt ({grund})." : art.ToString()) { Art = art; Grund = grund; }
    }

    private readonly string zustand;
    private readonly TaskCompletionSource<string> ergebnis = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly CancellationTokenSource ende = new();
    private TcpListener? listener;

    public SunoRuecksprung(string zustand) { this.zustand = zustand; }

    public Task Starten()
    {
        // Kein ReuseAddress: Unter Windows teilte das den Port mit fremden Programmen, die den Rücksprung abfangen könnten.
        var l = new TcpListener(IPAddress.Loopback, SunoKonto.Port);
        try { l.Start(); }
        catch (SocketException) { throw new Fehler(FehlerArt.Belegt); }
        listener = l;
        _ = Annehmen(l);
        return Task.CompletedTask;
    }

    public void Beenden()
    {
        ende.Cancel();
        try { listener?.Stop(); } catch (Exception) { }
        listener = null;
        ergebnis.TrySetCanceled();
    }

    public void Abbrechen() => ergebnis.TrySetException(new Fehler(FehlerArt.Abgebrochen));

    public async Task<string> Warte(TimeSpan frist, CancellationToken ct = default)
    {
        using var zeitgeber = new CancellationTokenSource();
        _ = Task.Delay(frist, zeitgeber.Token).ContinueWith(t => { if (!t.IsCanceled) ergebnis.TrySetException(new Fehler(FehlerArt.Zeit)); }, TaskScheduler.Default);
        using var abbruch = ct.Register(Abbrechen);
        try { return await ergebnis.Task; }
        finally { zeitgeber.Cancel(); }
    }

    private async Task Annehmen(TcpListener l)
    {
        while (!ende.IsCancellationRequested)
        {
            TcpClient c;
            try { c = await l.AcceptTcpClientAsync(ende.Token); }
            // Stop() beim Beenden lässt das wartende Annehmen werfen: dann ist Schluss.
            catch (Exception) when (ende.IsCancellationRequested) { return; }
            catch (ObjectDisposedException) { return; }
            catch (Exception)
            {
                // Ein vom Browser schon zurückgesetzter Vorrats-Socket lässt das Annehmen werfen: übergehen, weiter lauschen.
                try { await Task.Delay(50, ende.Token); } catch (OperationCanceledException) { return; }
                continue;
            }
            // Jede Verbindung für sich: Ein leerer Vorrats-Socket hält sonst die echte Anfrage auf.
            _ = Task.Run(() => Bearbeite(c));
        }
    }

    private static int Leerzeile(List<byte> d)
    {
        for (var i = 0; i + 3 < d.Count; i++)
            if (d[i] == 13 && d[i + 1] == 10 && d[i + 2] == 13 && d[i + 3] == 10) return i;
        return -1;
    }

    private async Task Bearbeite(TcpClient c)
    {
        using (c)
        {
            try
            {
                var s = c.GetStream();
                var puffer = new List<byte>();
                var stueck = new byte[16_384];
                using var frist = CancellationTokenSource.CreateLinkedTokenSource(ende.Token);
                while (true)
                {
                    int n;
                    try { n = await s.ReadAsync(stueck, frist.Token); }
                    catch (Exception) { n = 0; }
                    if (n > 0)
                    {
                        // Ab dem ersten Byte höchstens drei Sekunden bis zur Leerzeile; ein stiller Vorrats-Socket wartet bis zum Ende der Anmeldung.
                        if (puffer.Count == 0) frist.CancelAfter(TimeSpan.FromSeconds(3));
                        puffer.AddRange(stueck.AsSpan(0, n).ToArray());
                    }
                    // Kopf bis zur Leerzeile lesen, sonst setzt das Schließen die Verbindung zurück, bevor die Seite ankommt.
                    if (Leerzeile(puffer) >= 0 || n <= 0 || puffer.Count > 65_536) break;
                }
                await Antworte(c, Encoding.UTF8.GetString(puffer.ToArray()));
            }
            catch (Exception) { }
        }
    }

    private static Dictionary<string, string> Abfrage(string pfad)
    {
        var werte = new Dictionary<string, string>();
        var frage = pfad.IndexOf('?');
        if (frage < 0) return werte;
        var teil = pfad[(frage + 1)..];
        var raute = teil.IndexOf('#');
        if (raute >= 0) teil = teil[..raute];
        foreach (var paar in teil.Split('&'))
        {
            var gleich = paar.IndexOf('=');
            // Wie URLQueryItem ohne Wert: übergehen.
            if (gleich < 0) continue;
            var name = Uri.UnescapeDataString(paar[..gleich]);
            if (!werte.ContainsKey(name)) werte[name] = Uri.UnescapeDataString(paar[(gleich + 1)..]);
        }
        return werte;
    }

    private async Task Antworte(TcpClient c, string anfrage)
    {
        var zeile = anfrage.Split("\r\n", 2)[0];
        var teile = zeile.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        var pfad = teile.Length > 1 ? teile[1] : "";
        if (!pfad.StartsWith("/callback", StringComparison.Ordinal)) { await Seite(c, 404, "Nicht gefunden."); return; }
        Dictionary<string, string> werte;
        try { werte = Abfrage(pfad); }
        catch (Exception) { await Seite(c, 400, "Ungültige Anfrage."); return; }
        werte.TryGetValue("state", out var state);
        // Das Ergebnis steht fest, bevor die Seite geschrieben wird.
        // Auch eine Ablehnung zählt nur mit unserem state: Sonst könnte jede Webseite die Anmeldung über 127.0.0.1 abbrechen.
        if (werte.TryGetValue("error", out var f) && state == zustand)
        {
            var grund = werte.TryGetValue("error_description", out var b) ? b : f;
            ergebnis.TrySetException(new Fehler(FehlerArt.Abgelehnt, grund));
            await Seite(c, 400, $"Suno hat die Anmeldung abgelehnt: {grund}. Du kannst dieses Fenster schließen.");
            return;
        }
        if (state != zustand) { await Seite(c, 400, "Diese Anmeldung gehört nicht zu Jarvis. Bitte in Jarvis neu starten."); return; }
        if (!werte.TryGetValue("code", out var code) || code.Length == 0) { await Seite(c, 400, "Suno hat keinen Anmeldecode geschickt."); return; }
        ergebnis.TrySetResult(code);
        await Seite(c, 200, "Suno ist jetzt mit Jarvis verbunden. Du kannst dieses Fenster schließen und zu Jarvis zurückkehren.");
    }

    private static async Task Seite(TcpClient c, int code, string text)
    {
        var html = "<!doctype html><html lang=\"de\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Jarvis · Suno</title></head>" +
            $"<body style=\"font-family:sans-serif;padding:32px;font-size:18px;line-height:1.5\"><h2>Jarvis · Suno</h2><p>{text.Replace("&", "&amp;").Replace("<", "&lt;")}</p></body></html>";
        var rumpf = Encoding.UTF8.GetBytes(html);
        var status = code == 200 ? "200 OK" : (code == 404 ? "404 Not Found" : "400 Bad Request");
        var kopf = Encoding.UTF8.GetBytes($"HTTP/1.1 {status}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {rumpf.Length}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n");
        try
        {
            using var frist = new CancellationTokenSource(TimeSpan.FromSeconds(5));
            var s = c.GetStream();
            await s.WriteAsync(kopf, frist.Token);
            await s.WriteAsync(rumpf, frist.Token);
            await s.FlushAsync(frist.Token);
            // Erst die Senderichtung schließen: Sonst kommt beim Browser ein Reset statt der Seite an.
            c.Client.Shutdown(SocketShutdown.Send);
        }
        catch (Exception) { }
    }
}

/// <summary>MCP-Client für den offiziellen Suno-Server (Streamable HTTP, JSON-RPC 2.0), wie SunoMcp.kt am Handy. Jarvis kennt die Suno-Werkzeuge
/// nicht fest, sondern liest nach der Anmeldung das tatsächliche Angebot des Kontos (`tools/list`, alle Seiten) und ruft sie über
/// `tools/call` auf. So kommen neue oder geänderte Werkzeuge von Suno ohne App-Update an.
/// Actor am Mac: Der Zustand steht hier unter einem Schloss, das nie über ein await gehalten wird.</summary>
public sealed class SunoMcp
{
    private const string ProtokollVorgabe = "2025-06-18";
    /// <summary>Nach dieser Zeit liest Jarvis das Werkzeugangebot im Hintergrund neu.</summary>
    private static readonly TimeSpan Frisch = TimeSpan.FromHours(12);
    private static string Datei => Path.Combine(Pfade.Unterstuetzung, "suno_werkzeuge.json");
    /// <summary>Nach einem gescheiterten Hintergrundabruf so lange nicht erneut versuchen.</summary>
    private static readonly TimeSpan PauseNachFehler = TimeSpan.FromMinutes(30);

    public static SunoMcp Shared { get; } = new();

    /// <summary>Das zuletzt gelesene Werkzeugangebot samt Server-Hinweisen (`Liste` am Mac).</summary>
    public sealed record WerkzeugListe(List<JSONObjekt> Werkzeuge, string Anleitung, string Server, DateTime Stand);

    public sealed class Fehler : Exception
    {
        /// <summary>Die Anfrage war schon bei Suno (Serverfehler 5xx oder Antwort fehlt): Ein kostender Auftrag kann trotzdem angekommen sein.</summary>
        public bool AusgangUnklar { get; }
        public Fehler(string text, bool ausgangUnklar = false) : base(text) { AusgangUnklar = ausgangUnklar; }
    }

    private sealed class SitzungWeg : Exception
    {
        public SitzungWeg() : base("Die Sitzung beim Suno-Server ist abgelaufen.") { }
    }

    private readonly object schloss = new();
    private string? sitzung;
    private string protokoll = ProtokollVorgabe;
    private bool initialisiert;
    private Task? initialisierung;
    private int naechsteId = 1;
    private WerkzeugListe? zwischenspeicher;
    private string anleitung = "";
    private string serverName = "";
    private string letzteSitzungsAngabe = "";
    private bool hintergrundLaeuft;
    private DateTime letzterFehlschlag = DateTime.MinValue;
    /// <summary>Zählt jedes Vergessen: Ein Lesen, das vorher begann, schreibt danach nichts mehr.</summary>
    private int generation;

    private SunoMcp() { }

    // MARK: Werkzeugangebot

    /// <summary>Gespeichertes Angebot (ohne Netz), null = noch nie gelesen.</summary>
    public WerkzeugListe? Liste()
    {
        int stand0;
        lock (schloss) { if (zwischenspeicher != null) return zwischenspeicher; stand0 = generation; }
        JSONObjekt? j;
        try { j = File.Exists(Datei) ? JSON.Objekt(File.ReadAllBytes(Datei)) : null; } catch (Exception) { return null; }
        if (j?.Liste("werkzeuge") is not { } roh) return null;
        var stand = DateTimeOffset.FromUnixTimeMilliseconds((long)((j.Zahl("stand") ?? 0) * 1000)).LocalDateTime;
        var l = new WerkzeugListe(roh.OfType<JSONObjekt>().ToList(), j.Text("anleitung") ?? "", j.Text("server") ?? "", stand);
        // Inzwischen getrennt (Vergessen): das alte Angebot nicht zurück in den Zwischenspeicher legen.
        lock (schloss) return generation == stand0 ? zwischenspeicher ??= l : zwischenspeicher;
    }

    public bool Veraltet() => Liste() is { } l ? DateTime.Now - l.Stand > Frisch : true;

    /// <summary>Liest das vollständige Angebot frisch (alle Seiten von `tools/list`) und speichert es.</summary>
    public async Task<WerkzeugListe> WerkzeugeAktualisieren(CancellationToken ct = default)
    {
        int start;
        lock (schloss) start = generation;
        await SicherInitialisiert(ct);
        var alle = new List<JSONObjekt>();
        string? cursor = null;
        var seiten = 0;
        do
        {
            var p = new JSONObjekt();
            if (cursor != null) p["cursor"] = cursor;
            var e = await Anfrage("tools/list", p, ct);
            alle.AddRange(e.Objekte("tools"));
            var naechster = e.Text("nextCursor");
            cursor = string.IsNullOrEmpty(naechster) || naechster == "null" ? null : naechster;
            seiten += 1;
        } while (cursor != null && seiten < 50);
        WerkzeugListe neu;
        lock (schloss)
        {
            neu = new WerkzeugListe(alle, anleitung, serverName, DateTime.Now);
            // Inzwischen getrennt: nichts zurückschreiben.
            if (start != generation) throw new SunoKonto.NichtVerbunden("Suno ist nicht verbunden.");
            var j = new JSONObjekt
            {
                ["werkzeuge"] = alle, ["anleitung"] = neu.Anleitung, ["server"] = neu.Server,
                ["stand"] = new DateTimeOffset(neu.Stand).ToUnixTimeMilliseconds() / 1000.0,
            };
            try
            {
                var teil = Datei + ".teil";
                File.WriteAllBytes(teil, JSON.Daten(j));
                File.Move(teil, Datei, true);
            }
            catch (Exception) { }
            zwischenspeicher = neu;
        }
        Log("werkzeug", $"Suno Werkzeuge: {alle.Count} Werkzeuge: {string.Join(", ", alle.Select(w => w.Text("name") ?? ""))}", wo: "Suno");
        SunoAnzeige.Shared.Auffrischen();
        return neu;
    }

    /// <summary>Beim Trennen: Angebot und Sitzung vergessen.</summary>
    public void Vergessen()
    {
        lock (schloss)
        {
            try { File.Delete(Datei); } catch (Exception) { }
            zwischenspeicher = null;
            generation += 1;
        }
        SitzungZuruecksetzen();
    }

    /// <summary>Nach neuer oder verlorener Anmeldung: nächste Anfrage baut die MCP-Sitzung neu auf.</summary>
    public void SitzungZuruecksetzen()
    {
        lock (schloss) { sitzung = null; initialisiert = false; }
    }

    /// <summary>Anmeldung und MCP-Sitzung sicherstellen, ohne etwas aufzurufen.</summary>
    public async Task Bereit(CancellationToken ct = default)
    {
        _ = await SunoKonto.Shared.Token(ct: ct);
        await SicherInitialisiert(ct);
    }

    /// <summary>Ruft ein Suno-Werkzeug auf und liefert das rohe MCP-Ergebnis (`content`, `structuredContent`, `isError`).</summary>
    public async Task<JSONObjekt> Aufrufen(string name, JSONObjekt argumente, CancellationToken ct = default)
    {
        await SicherInitialisiert(ct);
        return await Anfrage("tools/call", new JSONObjekt { ["name"] = name, ["arguments"] = argumente }, ct);
    }

    /// <summary>Kurzer Status für die Oberfläche.</summary>
    public string Beschreibung()
    {
        if (Liste() is not { } l) return "Werkzeugangebot noch nicht gelesen";
        return $"{l.Werkzeuge.Count} Suno-Werkzeuge" + (l.Server.Length == 0 ? "" : $" · {l.Server}");
    }

    /// <summary>Liest das Angebot neu, wenn es älter als 12 Stunden ist: höchstens ein Lauf gleichzeitig, nach Fehlern 30 Minuten Pause.</summary>
    public async Task BeiBedarfAktualisieren()
    {
        var veraltet = Veraltet();
        lock (schloss)
        {
            if (hintergrundLaeuft || !veraltet || DateTime.Now - letzterFehlschlag < PauseNachFehler) return;
            hintergrundLaeuft = true;
        }
        try
        {
            if (!SunoKonto.Shared.Verbunden) return;
            try { await WerkzeugeAktualisieren(); }
            catch (Exception ex)
            {
                lock (schloss) letzterFehlschlag = DateTime.Now;
                Log("fehler", $"Suno Werkzeugliste: {ex.Message}", wo: "Suno", ursache: ex, melden: false);
            }
        }
        finally
        {
            lock (schloss) hintergrundLaeuft = false;
        }
    }

    // MARK: Sitzung

    private async Task SicherInitialisiert(CancellationToken ct)
    {
        Task t;
        lock (schloss)
        {
            if (initialisiert) return;
            if (initialisierung == null)
            {
                // Eigene Aufgabe ohne ct, wie Task {} am Mac: Wer wartet, kann aufhören; der Aufbau läuft für die anderen weiter.
                var neu = Task.Run(Initialisieren);
                initialisierung = neu;
                _ = neu.ContinueWith(x => { _ = x.Exception; lock (schloss) if (initialisierung == neu) initialisierung = null; }, TaskScheduler.Default);
            }
            t = initialisierung;
        }
        await t.WaitAsync(ct);
    }

    private async Task Initialisieren()
    {
        lock (schloss) sitzung = null;
        var r = await Senden("initialize", new JSONObjekt
        {
            ["protocolVersion"] = ProtokollVorgabe, ["capabilities"] = new JSONObjekt(),
            ["clientInfo"] = new JSONObjekt { ["name"] = "Jarvis", ["version"] = AppInfo.Version },
        }, mitId: true, imInit: true, default);
        if (r == null) throw new Fehler("Der Suno-Server hat die Verbindung nicht bestätigt.");
        string angabe;
        bool neu;
        lock (schloss)
        {
            var version = r.Text("protocolVersion");
            protokoll = string.IsNullOrEmpty(version) ? ProtokollVorgabe : version;
            anleitung = r.Text("instructions") ?? "";
            if (r.Obj("serverInfo") is { } s) serverName = $"{s.Text("name") ?? ""} {s.Text("version") ?? ""}".Trim();
            angabe = $"Server {serverName}, Protokoll {protokoll}, Fähigkeiten {JSON.Text(r.Obj("capabilities") ?? new JSONObjekt())}";
            // Nur wenn sich Server, Protokoll oder Fähigkeiten ändern: sonst stünde es bei jedem Start im Logbuch.
            neu = angabe != letzteSitzungsAngabe;
            if (neu) letzteSitzungsAngabe = angabe;
        }
        if (neu) Log("werkzeug", $"Suno-Sitzung: {angabe}", wo: "Suno");
        _ = await Senden("notifications/initialized", null, mitId: false, imInit: true, default);
        lock (schloss) initialisiert = true;
    }

    /// <summary>Eine Anfrage mit einer Erneuerung der Anmeldung (401) und einem Neuaufbau der Sitzung (404) als Wiederholung.</summary>
    private async Task<JSONObjekt> Anfrage(string methode, JSONObjekt parameter, CancellationToken ct)
    {
        try
        {
            return await Senden(methode, parameter, mitId: true, imInit: false, ct) ?? new JSONObjekt();
        }
        catch (SitzungWeg)
        {
            // Auch eine eben beendete Initialisierung verwerfen: Sonst nähme der Neuaufbau die tote Sitzung wieder auf.
            lock (schloss) { initialisiert = false; initialisierung = null; }
            await SicherInitialisiert(ct);
            try { return await Senden(methode, parameter, mitId: true, imInit: false, ct) ?? new JSONObjekt(); }
            catch (SitzungWeg) { throw new Fehler("Der Suno-Server hat die Sitzung zweimal hintereinander verworfen. Bitte gleich noch einmal versuchen."); }
        }
    }

    private async Task<JSONObjekt?> Senden(string methode, JSONObjekt? parameter, bool mitId, bool imInit, CancellationToken ct)
    {
        var erneuert = false;
        while (true)
        {
            var token = await SunoKonto.Shared.Token(erneuert, ct);
            int? id = null;
            string? sitz;
            string prot;
            lock (schloss)
            {
                if (mitId) { id = naechsteId; naechsteId += 1; }
                sitz = sitzung;
                prot = protokoll;
            }
            var koerper = new JSONObjekt { ["jsonrpc"] = "2.0", ["method"] = methode };
            if (id != null) koerper["id"] = id.Value;
            if (parameter != null) koerper["params"] = parameter;
            using var r = new HttpRequestMessage(HttpMethod.Post, SunoKonto.McpURL) { Content = GehirnNetz.JsonInhalt(koerper) };
            r.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
            r.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
            r.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("text/event-stream"));
            if (sitz != null) r.Headers.TryAddWithoutValidation("Mcp-Session-Id", sitz);
            if (!imInit || methode != "initialize") r.Headers.TryAddWithoutValidation("MCP-Protocol-Version", prot);
            // 180 s ohne Daten (GehirnNetz) und 600 s für die ganze Antwort, wie die URLSession am Mac.
            using var gesamt = CancellationTokenSource.CreateLinkedTokenSource(ct);
            gesamt.CancelAfter(TimeSpan.FromSeconds(SunoKonto.Gesamt));
            try
            {
                using var antwort = await GehirnNetz.Strom(r, SunoKonto.Leerlauf, gesamt.Token);
                var code = (int)antwort.StatusCode;
                if (code == 401 && !erneuert) { erneuert = true; continue; }
                if (code == 404 && sitz != null && !imInit) throw new SitzungWeg();
                if (methode == "initialize" && antwort.Headers.TryGetValues("Mcp-Session-Id", out var werte) && werte.FirstOrDefault() is { } neueSitzung)
                    lock (schloss) sitzung = neueSitzung;
                if (code == 401)
                {
                    SunoKonto.Shared.Abgelaufen();
                    throw new SunoKonto.NichtVerbunden("Suno nimmt die Anmeldung nicht mehr an.");
                }
                if (code == 403) throw new Fehler("Suno verweigert diesen Zugriff (403). Vermutlich fehlt dem Konto die Berechtigung oder der Tarif.");
                if (code == 202 || id == null) return null;
                if (code < 200 || code >= 300)
                {
                    var text = await GehirnNetz.FehlerText(antwort, gesamt.Token);
                    throw new Fehler($"Der Suno-Server antwortet mit HTTP {code}: {text.Kappe(300)}", ausgangUnklar: code >= 500);
                }
                var art = antwort.Content.Headers.ContentType?.MediaType ?? "";
                var nachricht = await Lies(antwort, art, id.Value, gesamt.Token);
                if (nachricht == null) throw new Fehler($"Der Suno-Server hat auf {methode} keine Antwort geschickt.", ausgangUnklar: true);
                if (nachricht.Obj("error") is { } f)
                {
                    var daten = f.TryGetValue("data", out var d) && d != null ? $" · {(d as string ?? JSON.Text(d))}" : "";
                    throw new Fehler($"Suno meldet einen Fehler ({f.Ganz("code") ?? 0}): {f.Text("message") ?? ""}{daten}");
                }
                return nachricht.Obj("result") ?? new JSONObjekt();
            }
            catch (OperationCanceledException) when (!ct.IsCancellationRequested)
            {
                throw new TimeoutException("Zeitüberschreitung der Anfrage an Suno.");
            }
        }
    }

    private static bool GleicheId(JSONObjekt j, int id) => j.Ganz("id") == id;

    /// <summary>Antwort als JSON oder als Server-Sent-Events: die Nachricht mit unserer Kennung.</summary>
    private static async Task<JSONObjekt?> Lies(HttpResponseMessage antwort, string art, int id, CancellationToken ct)
    {
        if (!art.Contains("text/event-stream", StringComparison.OrdinalIgnoreCase))
        {
            var alles = new StringBuilder();
            await foreach (var z in GehirnNetz.Zeilen(antwort, SunoKonto.Leerlauf, ct)) alles.Append(z).Append('\n');
            var roh = alles.ToString().Trim();
            if (roh.Length == 0) return null;
            if (roh.StartsWith('[') && JSON.Wert(Encoding.UTF8.GetBytes(roh)) is List<object?> a) return a.OfType<JSONObjekt>().FirstOrDefault(x => GleicheId(x, id));
            return JSON.Objekt(roh);
        }
        var daten = new StringBuilder();
        JSONObjekt? Ereignis()
        {
            var text = daten.ToString().Trim();
            daten.Clear();
            if (JSON.Objekt(text) is not { } j) return null;
            // Anfragen des Servers an den Client (Rückfragen, Sampling) unterstützt Jarvis nicht; Hinweise und Fortschritt überspringen.
            return j.ContainsKey("id") && !j.ContainsKey("method") && GleicheId(j, id) ? j : null;
        }
        await foreach (var zeile in GehirnNetz.Zeilen(antwort, SunoKonto.Leerlauf, ct))
        {
            if (zeile.StartsWith("data:", StringComparison.Ordinal))
                daten.Append(zeile[5..].TrimStart(' ')).Append('\n');
            else if (zeile.Length == 0 && daten.Length > 0)
            {
                if (Ereignis() is { } j) return j;
            }
        }
        return daten.Length == 0 ? null : Ereignis();
    }
}
