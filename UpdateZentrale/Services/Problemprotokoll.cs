using System.Globalization;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace UpdateZentrale.Services;

/// <summary>
/// logs\probleme.jsonl: everything that did not work, in one durable file (Frank, 27.12.2026) -- the base of the
/// UpdateZentrale-Optimierer's next run. The daily diagnostics hold every step, but only for 30 days, and among thousands
/// of ordinary lines nobody finds the ten that matter.
///
/// Fed from the one place every event passes (<see cref="Diagnose.Schreiben"/>), so a new provider or card is covered
/// without code of its own. Each problem carries the command that failed below it with exit code and the end of its output.
/// The same problem again within a day is one short line, so the file shows how often without growing.
/// </summary>
public static class Problemprotokoll
{
    public static string Datei => Path.Combine(Protokollierung.Ordner, "probleme.jsonl");

    /// <summary>A check of one card slower than this is recorded although it succeeded.</summary>
    internal static readonly TimeSpan LangsamAb = TimeSpan.FromSeconds(30);
    internal static readonly TimeSpan WiederholtInnerhalb = TimeSpan.FromHours(24);
    private const int AuszugZeichen = 1500;

    private sealed record Fehlbefehl(string Text, int? ExitCode, string Auszug);

    private static readonly object Schloss = new();
    private static readonly Dictionary<string, Fehlbefehl> _fehlbefehle = new();   // by operation id, bounded
    private static readonly Dictionary<string, string> _befehlszeilen = new();     // command id → what was started, bounded
    private static Dictionary<string, DateTime>? _bekannt;
    private static string? _bekanntAus;

    /// <summary>
    /// What counts. A card's or an update's own verdict ("vorgang.ende") stands for the provider and chain events before it,
    /// and a command that ends with another code than 0 is often just an answer (git merge-base): it only becomes the
    /// cause named by the verdict. Everything else from warning on is a problem.
    /// </summary>
    internal static bool IstProblem(Schwere schwere, string typ, string? vorgangsart, long? dauerMs) => typ switch
    {
        "befehl.ende" => schwere == Schwere.Fehler,
        "provider.pruefen.ende" or "provider.aktualisieren.ende" or "kette.urteil" => false,
        "vorgang.ende" when schwere < Schwere.Warnung => vorgangsart == "pruefung" && dauerMs >= LangsamAb.TotalMilliseconds,
        _ => schwere >= Schwere.Warnung
    };

    /// <summary>Called for every event; never throws and never writes a diagnostics event itself.</summary>
    internal static void Beobachten(Schwere schwere, string komponente, string typ, string meldung, Vorgang? vorgang, long? dauerMs,
                                    string? ergebnis, IReadOnlyDictionary<string, object?>? daten)
    {
        lock (Schloss)
        {
            BefehlMerken(typ, vorgang, daten);
            if (!IstProblem(schwere, typ, vorgang?.Art, dauerMs)) return;

            var langsam = typ == "vorgang.ende" && schwere < Schwere.Warnung;
            var text = langsam ? "Prüfung langsam: " + (dauerMs!.Value / 1000.0).ToString("0", CultureInfo.InvariantCulture) + " s" : meldung;
            var programm = vorgang?.ProgrammId ?? daten?.GetValueOrDefault("programm") as string;
            var schluessel = Schluessel(typ, programm, langsam ? "langsam" : text);
            var jetzt = DateTime.Now;

            var zeile = new JsonObject
            {
                ["zeit"] = new DateTimeOffset(jetzt).ToString("yyyy-MM-dd'T'HH:mm:sszzz", CultureInfo.InvariantCulture),
                ["schluessel"] = schluessel,
                ["version"] = Version
            };
            var bekannt = Bekannt();
            if (bekannt.TryGetValue(schluessel, out var zuletzt) && jetzt - zuletzt < WiederholtInnerhalb)
            {
                zeile["wiederholt"] = true;
                if (dauerMs is not null) zeile["dauerMs"] = dauerMs;
                Anhaengen(zeile);
                return;
            }
            bekannt[schluessel] = jetzt;

            zeile["schwere"] = langsam ? "langsam" : schwere.ToString().ToLowerInvariant();
            zeile["bereich"] = komponente;
            zeile["typ"] = typ;
            if (programm is not null) zeile["programm"] = programm;
            if (vorgang is not null) zeile["vorgangsart"] = vorgang.Art;
            zeile["meldung"] = Bereinigung.Sicher(text, 600);
            if (ergebnis is not null) zeile["ergebnis"] = ergebnis;
            if (dauerMs is not null) zeile["dauerMs"] = dauerMs;
            if (Ursache(vorgang) is { } f)
            {
                zeile["befehl"] = f.Text;
                zeile["exitCode"] = f.ExitCode;
                zeile["auszug"] = f.Auszug;
            }
            if (daten?.GetValueOrDefault("stack") is string { Length: > 0 } stack) zeile["stack"] = Bereinigung.Sicher(stack, 1200);
            zeile["hintergrund"] = App.Hintergrundstart;
            zeile["sitzung"] = Diagnose.SitzungId;
            if (vorgang is not null) zeile["vorgang"] = vorgang.Id;
            Anhaengen(zeile);
        }
    }

    /// <summary>Same problem = same kind, same program, same text without its numbers and hashes.</summary>
    internal static string Schluessel(string typ, string? programm, string text)
    {
        var kern = Regex.Replace(Regex.Replace(text.ToLowerInvariant(), @"\b[0-9a-f]{7,40}\b", "#"), @"\d+", "#");
        return Convert.ToHexString(SHA1.HashData(Encoding.UTF8.GetBytes(typ + "|" + programm + "|" + (kern.Length > 200 ? kern[..200] : kern))))[..10].ToLowerInvariant();
    }

    private static void BefehlMerken(string typ, Vorgang? vorgang, IReadOnlyDictionary<string, object?>? daten)
    {
        if (daten is null || daten.GetValueOrDefault("befehl") is not string id) return;
        if (typ == "befehl.beginn")
        {
            if (_befehlszeilen.Count > 200) _befehlszeilen.Clear();
            _befehlszeilen[id] = Bereinigung.Sicher(daten.GetValueOrDefault("datei") + " " + daten.GetValueOrDefault("argumente"), 300);
        }
        else if (typ == "befehl.ende")
        {
            _befehlszeilen.Remove(id, out var zeile);
            var code = daten.GetValueOrDefault("exitCode") as int?;
            if (vorgang is null || (code == 0 && daten.GetValueOrDefault("abgelaufen") is not true)) return;
            var ausgabe = (daten.GetValueOrDefault("ausgabe") as string ?? "").Trim();
            if (_fehlbefehle.Count > 200) _fehlbefehle.Clear();
            // The end of the output names the reason; the beginning is the tool's banner.
            _fehlbefehle[vorgang.Id] = new Fehlbefehl(zeile ?? daten.GetValueOrDefault("datei") as string ?? "", code,
                ausgabe.Length > AuszugZeichen ? "…" + ausgabe[^AuszugZeichen..] : ausgabe);
        }
    }

    private static Fehlbefehl? Ursache(Vorgang? vorgang)
        => vorgang is not null && _fehlbefehle.TryGetValue(vorgang.Id, out var f) ? f : null;

    private static string Version { get; } = System.Reflection.Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "?";

    /// <summary>The keys written in full within the last day, read once from the file (a restart must not repeat them all).</summary>
    private static Dictionary<string, DateTime> Bekannt()
    {
        var datei = Datei;
        if (_bekannt is not null && _bekanntAus == datei) return _bekannt;
        _bekannt = new Dictionary<string, DateTime>();
        _bekanntAus = datei;
        if (!File.Exists(datei)) return _bekannt;
        foreach (var zeile in Protokollierung.LiesAlleZeilen(datei))
        {
            try
            {
                if (JsonNode.Parse(zeile) is JsonObject o && o["wiederholt"] is null && (string?)o["schluessel"] is { } s
                    && DateTimeOffset.TryParse((string?)o["zeit"], CultureInfo.InvariantCulture, DateTimeStyles.None, out var z)
                    && DateTime.Now - z.LocalDateTime < WiederholtInnerhalb)
                    _bekannt[s] = z.LocalDateTime;
            }
            catch (Exception ex) when (ex is JsonException or InvalidOperationException) { /* one broken line costs one repeated entry */ }
        }
        return _bekannt;
    }

    private static readonly JsonSerializerOptions Lesbar = new() { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    private static void Anhaengen(JsonObject zeile)
    {
        Directory.CreateDirectory(Protokollierung.Ordner);
        var bytes = Encoding.UTF8.GetBytes(zeile.ToJsonString(Lesbar) + "\n");
        using var strom = new FileStream(Datei, FileMode.Append, FileAccess.Write, FileShare.ReadWrite | FileShare.Delete);
        strom.Write(bytes, 0, bytes.Length);
    }

    internal const long HoechstensBytes = 5 * 1024 * 1024;

    /// <summary>
    /// Kept across the 30 days of the daily logs, but not without bound: above <paramref name="hoechstens"/> bytes only the
    /// newer half stays. For this file and prueflaeufe.jsonl.
    /// </summary>
    internal static void Kuerzen(string datei, long hoechstens = HoechstensBytes)
    {
        lock (Schloss)
        {
            if (!File.Exists(datei) || new FileInfo(datei).Length <= hoechstens) return;
            var zeilen = Protokollierung.LiesAlleZeilen(datei).ToList();
            Dateien.Austauschen(datei, string.Join("\n", zeilen.Skip(zeilen.Count / 2)) + "\n");
        }
    }
}
